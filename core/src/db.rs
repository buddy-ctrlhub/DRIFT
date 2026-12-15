use rusqlite::{params, Connection};
use std::path::Path;
use crate::model::{SessionRow, SessionSummary};

pub fn open(path: &Path) -> Result<Connection, rusqlite::Error> {
    let conn = Connection::open(path)?;
    conn.execute_batch(
        "PRAGMA journal_mode=WAL;
         CREATE TABLE IF NOT EXISTS session (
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
         CREATE TABLE IF NOT EXISTS settings (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
         );"
    )?;
    Ok(conn)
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

pub fn insert_event(conn: &Connection, id: &str, session_id: &str, event_type: &str, t_start_ms: i64, t_end_ms: i64, confidence: f64, intensity: f64, clip_path: Option<&str>) -> Result<(), rusqlite::Error> {
    conn.execute(
        "INSERT INTO event (id, session_id, type, t_start_ms, t_end_ms, confidence, intensity, clip_path) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
        params![id, session_id, event_type, t_start_ms, t_end_ms, confidence, intensity, clip_path],
    )?;
    Ok(())
}

pub fn list_events(conn: &Connection, session_id: &str) -> Result<Vec<crate::model::EventRow>, rusqlite::Error> {
    let mut stmt = conn.prepare("SELECT id, session_id, type, t_start_ms, t_end_ms, confidence, COALESCE(clip_path,'') FROM event WHERE session_id=?1 ORDER BY t_start_ms ASC")?;
    let rows = stmt.query_map(params![session_id], |r| Ok(crate::model::EventRow {
        id: r.get(0)?, session_id: r.get(1)?, event_type: r.get(2)?, t_start_ms: r.get(3)?, t_end_ms: r.get(4)?, confidence: r.get(5)?, clip_path: r.get(6)?
    }))?;
    rows.collect()
}

pub fn delete_all(conn: &Connection, clips_dir: &Path) -> Result<(), rusqlite::Error> {
    conn.execute("DELETE FROM event", [])?;
    conn.execute("DELETE FROM session", [])?;
    if clips_dir.exists() {
        let _ = std::fs::remove_dir_all(clips_dir);
        let _ = std::fs::create_dir_all(clips_dir);
    }
    Ok(())
}

pub fn enforce_retention(conn: &Connection, clips_dir: &Path, keep_days: i64) -> Result<usize, rusqlite::Error> {
    let cutoff = (std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_millis() as i64) - keep_days * 24 * 60 * 60 * 1000;
    let mut stmt = conn.prepare("SELECT id FROM session WHERE started_at_ms < ?1")?;
    let ids: Vec<String> = stmt.query_map(params![cutoff], |r| r.get(0))?.filter_map(|r| r.ok()).collect();
    for id in &ids {
        conn.execute("DELETE FROM event WHERE session_id=?1", params![id])?;
        conn.execute("DELETE FROM session WHERE id=?1", params![id])?;
        let dir = clips_dir.join(id);
        if dir.exists() { let _ = std::fs::remove_dir_all(dir); }
    }
    Ok(ids.len())
}

