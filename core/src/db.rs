use rusqlite::{params, Connection, OptionalExtension};
use std::path::Path;
use crate::model::{EventRow, SessionOverview, SessionRow, SessionSummary};

pub struct EventInfo {
    pub event_type: String,
    pub clip_path: String,
}

/// Schema version in SQLite's user_version. Bump it and add an `if version < N` block
/// when the schema changes; never edit a block that already shipped.
const SCHEMA_VERSION: i64 = 2;

pub fn open(path: &Path) -> Result<Connection, rusqlite::Error> {
    let mut conn = Connection::open(path)?;
    // App and :whisper process share this DB; wait instead of losing a write on busy.
    conn.execute_batch("PRAGMA busy_timeout=5000; PRAGMA journal_mode=WAL;")?;
    migrate(&mut conn)?;
    // Enforced for every normal connection; the migration turns it off while it
    // rebuilds tables.
    conn.execute_batch("PRAGMA foreign_keys=ON;")?;
    Ok(conn)
}

fn migrate(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    let version: i64 = conn.query_row("PRAGMA user_version", [], |r| r.get(0))?;
    if version < 1 {
        // v1 is the original schema. IF NOT EXISTS keeps databases from before the
        // versioning (user_version 0, tables already there) fully compatible; the
        // transaction means a crash mid-migration retries instead of half-applying.
        let tx = conn.unchecked_transaction()?;
        tx.execute_batch(
            "CREATE TABLE IF NOT EXISTS session (
                id TEXT PRIMARY KEY,
                started_at_ms INTEGER NOT NULL,
                ended_at_ms INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                notes TEXT NOT NULL DEFAULT ''
             );
             CREATE TABLE IF NOT EXISTS event (
                id TEXT PRIMARY KEY,
                session_id TEXT NOT NULL,
                type TEXT NOT NULL,
                t_start_ms INTEGER NOT NULL,
                t_end_ms INTEGER NOT NULL,
                confidence REAL NOT NULL DEFAULT 0,
                intensity REAL NOT NULL DEFAULT 0,
                clip_path TEXT
             );
             CREATE TABLE IF NOT EXISTS transcript (
                event_id TEXT PRIMARY KEY,
                text TEXT NOT NULL,
                lang TEXT NOT NULL,
                confidence REAL NOT NULL,
                status TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
             );
             CREATE INDEX IF NOT EXISTS event_session ON event(session_id);",
        )?;
        tx.pragma_update(None, "user_version", 1)?;
        tx.commit()?;
    }
    if version < SCHEMA_VERSION {
        // v2: real foreign keys with ON DELETE CASCADE instead of only manual guards.
        // The rebuild must run with enforcement off (a legacy orphan row must not
        // abort the migration); open() turns it back on afterwards.
        conn.execute_batch("PRAGMA foreign_keys=OFF;")?;
        // IMMEDIATE: the app and the :whisper process may migrate at the same time.
        let tx = conn.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        // Another process may have migrated while this one waited for the lock.
        let current: i64 = tx.query_row("PRAGMA user_version", [], |r| r.get(0))?;
        if current < SCHEMA_VERSION {
            tx.execute_batch(
                "CREATE TABLE event_new (
                    id TEXT PRIMARY KEY,
                    session_id TEXT NOT NULL REFERENCES session(id) ON DELETE CASCADE,
                    type TEXT NOT NULL,
                    t_start_ms INTEGER NOT NULL,
                    t_end_ms INTEGER NOT NULL,
                    confidence REAL NOT NULL DEFAULT 0,
                    intensity REAL NOT NULL DEFAULT 0,
                    clip_path TEXT
                 );
                 INSERT INTO event_new (id, session_id, type, t_start_ms, t_end_ms, confidence, intensity, clip_path)
                     SELECT id, session_id, type, t_start_ms, t_end_ms, confidence, intensity, clip_path FROM event;
                 DROP TABLE event;
                 ALTER TABLE event_new RENAME TO event;
                 CREATE INDEX IF NOT EXISTS event_session ON event(session_id);
                 CREATE TABLE transcript_new (
                    event_id TEXT PRIMARY KEY REFERENCES event(id) ON DELETE CASCADE,
                    text TEXT NOT NULL,
                    lang TEXT NOT NULL,
                    confidence REAL NOT NULL,
                    status TEXT NOT NULL
                 );
                 INSERT INTO transcript_new (event_id, text, lang, confidence, status)
                     SELECT event_id, text, lang, confidence, status FROM transcript;
                 DROP TABLE transcript;
                 ALTER TABLE transcript_new RENAME TO transcript;",
            )?;
            tx.pragma_update(None, "user_version", SCHEMA_VERSION)?;
        }
        tx.commit()?;
    }
    Ok(())
}

pub fn insert_session(conn: &Connection, id: &str, started_at_ms: i64) -> Result<(), rusqlite::Error> {
    conn.execute(
        "INSERT INTO session (id, started_at_ms, status) VALUES (?1, ?2, 'recording')",
        params![id, started_at_ms],
    )?;
    Ok(())
}

pub fn finalize_session(conn: &Connection, id: &str, ended_at_ms: i64) -> Result<SessionSummary, rusqlite::Error> {
    conn.execute(
        "UPDATE session SET ended_at_ms=?2, status='done' WHERE id=?1",
        params![id, ended_at_ms],
    )?;
    let started_at_ms: i64 = conn.query_row(
        "SELECT started_at_ms FROM session WHERE id=?1", params![id], |r| r.get(0)
    )?;
    let snore_events: u32 = conn.query_row(
        "SELECT COUNT(*) FROM event WHERE session_id=?1 AND type='snore'", params![id], |r| r.get(0)
    ).unwrap_or(0);
    let speech_events: u32 = conn.query_row(
        "SELECT COUNT(*) FROM event WHERE session_id=?1 AND type='speech'", params![id], |r| r.get(0)
    ).unwrap_or(0);
    Ok(SessionSummary { session_id: id.to_string(), started_at_ms, ended_at_ms, snore_events, speech_events })
}

pub fn list_sessions(conn: &Connection) -> Result<Vec<SessionRow>, rusqlite::Error> {
    let mut stmt = conn.prepare("SELECT id, started_at_ms, ended_at_ms, status FROM session ORDER BY started_at_ms DESC")?;
    let rows = stmt.query_map([], |r| Ok(SessionRow {
        id: r.get(0)?, started_at_ms: r.get(1)?, ended_at_ms: r.get(2)?, status: r.get(3)?
    }))?;
    rows.collect()
}

pub fn list_overviews(conn: &Connection) -> Result<Vec<SessionOverview>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT s.id, s.started_at_ms, s.ended_at_ms, s.status, s.notes,
                COALESCE(SUM(CASE WHEN e.type='snore' THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN e.type='speech' THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN e.type NOT IN ('snore','speech') THEN 1 ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN e.type='snore' THEN e.t_end_ms - e.t_start_ms ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN e.type='speech' THEN e.t_end_ms - e.t_start_ms ELSE 0 END), 0),
                (SELECT COUNT(*) FROM transcript t JOIN event e2 ON e2.id = t.event_id
                   WHERE e2.session_id = s.id AND t.status = 'ok')
         FROM session s LEFT JOIN event e ON e.session_id = s.id
         GROUP BY s.id
         ORDER BY s.started_at_ms DESC"
    )?;
    let mut rows: Vec<SessionOverview> = stmt.query_map([], |r| Ok(SessionOverview {
        id: r.get(0)?,
        started_at_ms: r.get(1)?,
        ended_at_ms: r.get(2)?,
        status: r.get(3)?,
        notes: r.get(4)?,
        snore_count: r.get::<_, i64>(5)? as u32,
        speech_count: r.get::<_, i64>(6)? as u32,
        noise_count: r.get::<_, i64>(7)? as u32,
        snore_ms: r.get(8)?,
        speech_ms: r.get(9)?,
        transcripts_ok: r.get::<_, i64>(10)? as u32,
        snore_episodes: 0,
        speech_episodes: 0,
        snore_episode_ms: 0,
    }))?.collect::<Result<_, _>>()?;
    drop(stmt);
    // Events for every night in one query; loading them per session was N+1.
    let all_events = events_by_session(conn)?;
    // Episodes are built from the stored events, never written back: the raw
    // rows stay the source of truth for detail views and transcripts.
    for row in &mut rows {
        let events = all_events.get(&row.id).map(Vec::as_slice).unwrap_or(&[]);
        for ep in crate::episode::build_episodes(events) {
            match ep.event_type.as_str() {
                "snore" => {
                    row.snore_episodes += 1;
                    row.snore_episode_ms += ep.span_ms();
                }
                "speech" => row.speech_episodes += 1,
                _ => {}
            }
        }
    }
    Ok(rows)
}

// Mirrors the event table's columns 1:1; a struct here would only add mapping noise.
#[allow(clippy::too_many_arguments)]
pub fn insert_event(conn: &Connection, id: &str, session_id: &str, event_type: &str, t_start_ms: i64, t_end_ms: i64, confidence: f64, intensity: f64, clip_path: Option<&str>) -> Result<(), rusqlite::Error> {
    conn.execute(
        "INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms, confidence, intensity, clip_path) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
        params![id, session_id, event_type, t_start_ms, t_end_ms, confidence, intensity, clip_path],
    )?;
    Ok(())
}

fn event_from_row(r: &rusqlite::Row<'_>) -> rusqlite::Result<EventRow> {
    Ok(EventRow {
        id: r.get(0)?,
        session_id: r.get(1)?,
        event_type: r.get(2)?,
        t_start_ms: r.get(3)?,
        t_end_ms: r.get(4)?,
        confidence: r.get(5)?,
        intensity: r.get(6)?,
        clip_path: r.get(7)?,
        transcript_text: r.get(8)?,
        transcript_status: r.get(9)?,
        transcript_lang: r.get(10)?,
    })
}

const EVENT_COLUMNS: &str =
    "e.id, e.session_id, e.type, e.t_start_ms, e.t_end_ms, e.confidence, e.intensity,
     COALESCE(e.clip_path,''), t.text, COALESCE(t.status,''), COALESCE(t.lang,'')";

pub fn list_events(conn: &Connection, session_id: &str) -> Result<Vec<EventRow>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!(
        "SELECT {EVENT_COLUMNS} FROM event e LEFT JOIN transcript t ON t.event_id = e.id
         WHERE e.session_id=?1 ORDER BY e.t_start_ms ASC"
    ))?;
    let rows = stmt.query_map(params![session_id], event_from_row)?;
    rows.collect()
}

/// Every event of every night, grouped by session, in one query.
fn events_by_session(conn: &Connection) -> Result<std::collections::HashMap<String, Vec<EventRow>>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!(
        "SELECT {EVENT_COLUMNS} FROM event e LEFT JOIN transcript t ON t.event_id = e.id
         ORDER BY e.session_id, e.t_start_ms ASC"
    ))?;
    let rows = stmt.query_map([], event_from_row)?;
    let mut by_session: std::collections::HashMap<String, Vec<EventRow>> = std::collections::HashMap::new();
    for row in rows {
        let row = row?;
        by_session.entry(row.session_id.clone()).or_default().push(row);
    }
    Ok(by_session)
}

pub fn get_event_info(conn: &Connection, event_id: &str) -> Result<Option<EventInfo>, rusqlite::Error> {
    conn.query_row(
        "SELECT type, COALESCE(clip_path,'') FROM event WHERE id=?1",
        params![event_id],
        |r| Ok(EventInfo { event_type: r.get(0)?, clip_path: r.get(1)? }),
    ).optional()
}

pub fn upsert_transcript(conn: &Connection, event_id: &str, text: &str, lang: &str, confidence: f64, status: &str) -> Result<(), rusqlite::Error> {
    // One statement: the event check and the write cannot be split by a delete
    // from another process, so no transcript outlives its event.
    conn.execute(
        "INSERT INTO transcript (event_id, text, lang, confidence, status)
         SELECT ?1,?2,?3,?4,?5 WHERE EXISTS (SELECT 1 FROM event WHERE id=?1)
         ON CONFLICT(event_id) DO UPDATE SET text=excluded.text, lang=excluded.lang, confidence=excluded.confidence, status=excluded.status",
        params![event_id, text, lang, confidence, status],
    )?;
    Ok(())
}

pub fn update_notes(conn: &Connection, session_id: &str, notes: &str) -> Result<bool, rusqlite::Error> {
    let n = conn.execute("UPDATE session SET notes=?2 WHERE id=?1", params![session_id, notes])?;
    Ok(n > 0)
}

pub fn delete_session(conn: &Connection, clips_dir: &Path, session_id: &str) -> Result<(), rusqlite::Error> {
    // One transaction: a half-deleted night (events without session or vice versa) must not exist.
    let tx = conn.unchecked_transaction()?;
    tx.execute("DELETE FROM transcript WHERE event_id IN (SELECT id FROM event WHERE session_id=?1)", params![session_id])?;
    tx.execute("DELETE FROM event WHERE session_id=?1", params![session_id])?;
    tx.execute("DELETE FROM session WHERE id=?1", params![session_id])?;
    tx.commit()?;
    // Remove the audio only after the commit: a rollback keeps the rows, and
    // rows without their clips would be silent data loss.
    let dir = clips_dir.join(session_id);
    if dir.exists() { let _ = std::fs::remove_dir_all(dir); }
    Ok(())
}

pub fn delete_all(conn: &Connection, clips_dir: &Path) -> Result<(), rusqlite::Error> {
    // One transaction: a killed delete must not leave half the store behind.
    let tx = conn.unchecked_transaction()?;
    tx.execute("DELETE FROM transcript", [])?;
    tx.execute("DELETE FROM event", [])?;
    tx.execute("DELETE FROM session", [])?;
    tx.execute("DELETE FROM settings", [])?;
    // Remove the audio before the commit: afterwards no row points at it and
    // nothing would ever clean it up.
    if clips_dir.exists() {
        let _ = std::fs::remove_dir_all(clips_dir);
        let _ = std::fs::create_dir_all(clips_dir);
    }
    tx.commit()?;
    Ok(())
}

pub fn enforce_retention(conn: &Connection, clips_dir: &Path, keep_days: i64) -> Result<usize, rusqlite::Error> {
    // 0 or negative would delete every finished night at once; the UI has no
    // "keep nothing" option, so one day is the floor.
    let keep_days = keep_days.max(1);
    let cutoff = (std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_millis() as i64) - keep_days * 24 * 60 * 60 * 1000;
    let mut stmt = conn.prepare("SELECT id FROM session WHERE started_at_ms < ?1 AND status != 'recording'")?;
    let ids: Vec<String> = stmt.query_map(params![cutoff], |r| r.get(0))?.filter_map(|r| r.ok()).collect();
    drop(stmt);
    for id in &ids {
        // Same transactional delete as an explicit one: no half-deleted night on a crash.
        delete_session(conn, clips_dir, id)?;
    }
    Ok(ids.len())
}

pub fn get_setting(conn: &Connection, key: &str) -> Result<Option<String>, rusqlite::Error> {
    conn.query_row("SELECT value FROM settings WHERE key=?1", params![key], |r| r.get(0)).optional()
}

pub fn set_setting(conn: &Connection, key: &str, value: &str) -> Result<(), rusqlite::Error> {
    conn.execute(
        "INSERT INTO settings (key, value) VALUES (?1, ?2) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
        params![key, value],
    )?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn connection_waits_instead_of_failing_on_busy() {
        let conn = open(Path::new(":memory:")).unwrap();
        let timeout: i64 = conn.query_row("PRAGMA busy_timeout", [], |r| r.get(0)).unwrap();
        assert_eq!(timeout, 5000);
    }

    #[test]
    fn upsert_transcript_ignores_a_missing_event() {
        let conn = open(Path::new(":memory:")).unwrap();
        upsert_transcript(&conn, "ghost", "hallo", "de", 0.9, "ok").unwrap();
        let n: i64 = conn.query_row("SELECT COUNT(*) FROM transcript", [], |r| r.get(0)).unwrap();
        assert_eq!(n, 0, "a transcript without its event would survive every delete");
    }

    #[test]
    fn upsert_transcript_writes_and_updates_for_an_existing_event() {
        let conn = open(Path::new(":memory:")).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('s', 1, 'done')", []).unwrap();
        conn.execute("INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e', 's', 'speech', 0, 1)", []).unwrap();
        upsert_transcript(&conn, "e", "hallo", "de", 0.9, "ok").unwrap();
        upsert_transcript(&conn, "e", "hallo2", "de", 0.8, "ok").unwrap();
        let text: String = conn.query_row("SELECT text FROM transcript WHERE event_id='e'", [], |r| r.get(0)).unwrap();
        let n: i64 = conn.query_row("SELECT COUNT(*) FROM transcript", [], |r| r.get(0)).unwrap();
        assert_eq!("hallo2", text);
        assert_eq!(1, n);
    }

    #[test]
    fn retention_keeps_a_running_session() {
        let conn = open(Path::new(":memory:")).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('live', 1, 'recording')", []).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('old', 1, 'done')", []).unwrap();
        let clips = tempfile::tempdir().unwrap();
        assert_eq!(enforce_retention(&conn, clips.path(), 1).unwrap(), 1);
        let left: String = conn.query_row("SELECT id FROM session", [], |r| r.get(0)).unwrap();
        assert_eq!("live", left, "a clock jump must never delete the night being recorded");
    }

    #[test]
    fn retention_deletes_a_night_with_events_and_transcripts() {
        let conn = open(Path::new(":memory:")).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('old', 1, 'done')", []).unwrap();
        conn.execute("INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e1', 'old', 'snore', 0, 1)", []).unwrap();
        conn.execute("INSERT INTO transcript (event_id, text, lang, confidence, status) VALUES ('e1', 'x', 'de', 0.5, 'ok')", []).unwrap();
        let clips = tempfile::tempdir().unwrap();
        assert_eq!(enforce_retention(&conn, clips.path(), 1).unwrap(), 1);
        for table in ["session", "event", "transcript"] {
            let n: i64 = conn.query_row(&format!("SELECT COUNT(*) FROM {table}"), [], |r| r.get(0)).unwrap();
            assert_eq!(n, 0, "{table} not empty");
        }
    }

    #[test]
    fn retention_treats_zero_days_as_one_instead_of_deleting_everything() {
        let conn = open(Path::new(":memory:")).unwrap();
        let hour_ago = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis() as i64 - 3_600_000;
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('recent', ?1, 'done')", params![hour_ago]).unwrap();
        let clips = tempfile::tempdir().unwrap();
        // Without the floor, a cutoff of "now" would delete a night from an hour ago.
        assert_eq!(enforce_retention(&conn, clips.path(), 0).unwrap(), 0);
        let n: i64 = conn.query_row("SELECT COUNT(*) FROM session", [], |r| r.get(0)).unwrap();
        assert_eq!(n, 1);
    }

    #[test]
    fn overviews_aggregate_events_into_episodes() {
        let conn = open(Path::new(":memory:")).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('s', 0, 'done')", []).unwrap();
        for (id, ty, start, end) in [
            ("e1", "snore", 0, 10_000),
            ("e2", "snore", 20_000, 30_000), // 10 s gap: same episode
            ("e3", "speech", 40_000, 45_000),
        ] {
            conn.execute(
                "INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES (?1,'s',?2,?3,?4)",
                params![id, ty, start, end],
            ).unwrap();
        }
        let rows = list_overviews(&conn).unwrap();
        assert_eq!(rows[0].snore_count, 2, "raw counts stay available");
        assert_eq!(rows[0].snore_episodes, 1);
        assert_eq!(rows[0].snore_episode_ms, 30_000);
        assert_eq!(rows[0].speech_episodes, 1);
    }

    #[test]
    fn delete_all_clears_every_table() {
        let conn = open(Path::new(":memory:")).unwrap();
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('s', 1, 'done')", []).unwrap();
        conn.execute("INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e', 's', 'snore', 0, 1)", []).unwrap();
        conn.execute("INSERT INTO transcript (event_id, text, lang, confidence, status) VALUES ('e', 'x', 'de', 0.5, 'ok')", []).unwrap();
        conn.execute("INSERT INTO settings (key, value) VALUES ('k', 'v')", []).unwrap();
        let clips = tempfile::tempdir().unwrap();
        delete_all(&conn, clips.path()).unwrap();
        for table in ["session", "event", "transcript", "settings"] {
            let n: i64 = conn.query_row(&format!("SELECT COUNT(*) FROM {table}"), [], |r| r.get(0)).unwrap();
            assert_eq!(n, 0, "{table} not empty");
        }
    }

    #[test]
    fn open_stamps_the_schema_version() {
        let conn = open(Path::new(":memory:")).unwrap();
        let v: i64 = conn.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
        assert_eq!(v, SCHEMA_VERSION);
    }

    #[test]
    fn foreign_keys_cascade_and_reject_orphans() {
        let conn = open(Path::new(":memory:")).unwrap();
        let fk: i64 = conn.query_row("PRAGMA foreign_keys", [], |r| r.get(0)).unwrap();
        assert_eq!(fk, 1);
        // An event without its session is refused instead of silently orphaned.
        assert!(conn.execute(
            "INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e0', 'ghost', 'snore', 0, 1)", []
        ).is_err());
        conn.execute("INSERT INTO session (id, started_at_ms, status) VALUES ('s', 1, 'done')", []).unwrap();
        conn.execute("INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e', 's', 'snore', 0, 1)", []).unwrap();
        conn.execute("INSERT INTO transcript (event_id, text, lang, confidence, status) VALUES ('e', 'x', 'de', 0.5, 'ok')", []).unwrap();
        conn.execute("DELETE FROM session WHERE id='s'", []).unwrap();
        for table in ["event", "transcript"] {
            let n: i64 = conn.query_row(&format!("SELECT COUNT(*) FROM {table}"), [], |r| r.get(0)).unwrap();
            assert_eq!(n, 0, "{table} should be cascaded");
        }
    }

    #[test]
    fn migration_to_foreign_keys_keeps_events_and_transcripts() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("drift.db");
        {
            // A v1 database: the schema before foreign keys existed.
            let old = Connection::open(&path).unwrap();
            old.execute_batch(
                "CREATE TABLE session (id TEXT PRIMARY KEY, started_at_ms INTEGER NOT NULL,
                    ended_at_ms INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '');
                 CREATE TABLE event (id TEXT PRIMARY KEY, session_id TEXT NOT NULL, type TEXT NOT NULL,
                    t_start_ms INTEGER NOT NULL, t_end_ms INTEGER NOT NULL,
                    confidence REAL NOT NULL DEFAULT 0, intensity REAL NOT NULL DEFAULT 0, clip_path TEXT);
                 CREATE TABLE transcript (event_id TEXT PRIMARY KEY, text TEXT NOT NULL, lang TEXT NOT NULL,
                    confidence REAL NOT NULL, status TEXT NOT NULL);
                 CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                 INSERT INTO session (id, started_at_ms, status) VALUES ('s', 1, 'done');
                 INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms) VALUES ('e', 's', 'snore', 0, 1);
                 INSERT INTO transcript (event_id, text, lang, confidence, status) VALUES ('e', 'hallo', 'de', 0.9, 'ok');
                 PRAGMA user_version = 1;",
            ).unwrap();
        }
        let conn = open(&path).unwrap();
        let v: i64 = conn.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
        assert_eq!(v, SCHEMA_VERSION);
        let text: String = conn.query_row("SELECT text FROM transcript WHERE event_id='e'", [], |r| r.get(0)).unwrap();
        assert_eq!(text, "hallo", "an upgrade must never drop stored transcripts");
        let fk: i64 = conn.query_row("PRAGMA foreign_keys", [], |r| r.get(0)).unwrap();
        assert_eq!(fk, 1);
    }

    #[test]
    fn a_pre_versioning_database_keeps_its_data() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("drift.db");
        {
            // Written before user_version existed: tables and data, version 0.
            let old = Connection::open(&path).unwrap();
            old.execute_batch(
                "CREATE TABLE session (id TEXT PRIMARY KEY, started_at_ms INTEGER NOT NULL,
                    ended_at_ms INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '');
                 INSERT INTO session (id, started_at_ms, status) VALUES ('old', 1, 'done');",
            ).unwrap();
            let v: i64 = old.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
            assert_eq!(v, 0);
        }
        let conn = open(&path).unwrap();
        let v: i64 = conn.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
        assert_eq!(v, SCHEMA_VERSION);
        let id: String = conn.query_row("SELECT id FROM session", [], |r| r.get(0)).unwrap();
        assert_eq!(id, "old", "an upgrade must never drop the stored nights");
    }
}
