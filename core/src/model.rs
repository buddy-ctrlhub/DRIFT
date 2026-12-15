use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, uniffi::Enum)]
pub enum EngineStatus {
    Idle,
    Recording { session_id: String, started_at_ms: i64 },
    Stopping,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, uniffi::Record)]
pub struct SessionSummary {
    pub session_id: String,
    pub started_at_ms: i64,
    pub ended_at_ms: i64,
    pub snore_events: u32,
    pub speech_events: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, uniffi::Record)]
pub struct SessionRow {
    pub id: String,
    pub started_at_ms: i64,
    pub ended_at_ms: i64,
    pub status: String,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum DriftError {
    #[error("not initialized")]
    NotInitialized,
    #[error("already recording")]
    AlreadyRecording,
    #[error("not recording")]
    NotRecording,
    #[error("db error: {msg}")]
    Db { msg: String },
    #[error("io error: {msg}")]
    Io { msg: String },
}

impl From<rusqlite::Error> for DriftError {
    fn from(e: rusqlite::Error) -> Self { DriftError::Db { msg: e.to_string() } }
}
impl From<std::io::Error> for DriftError {
    fn from(e: std::io::Error) -> Self { DriftError::Io { msg: e.to_string() } }
}
