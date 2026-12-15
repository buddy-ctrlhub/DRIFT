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
