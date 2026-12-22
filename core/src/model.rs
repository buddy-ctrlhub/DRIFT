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

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, uniffi::Record)]
pub struct SessionOverview {
    pub id: String,
    pub started_at_ms: i64,
    pub ended_at_ms: i64,
    pub status: String,
    pub notes: String,
    pub snore_count: u32,
    pub speech_count: u32,
    pub noise_count: u32,
    pub snore_ms: i64,
    pub speech_ms: i64,
    pub transcripts_ok: u32,
    /// Episodes instead of raw events: one entry per connected burst, the
    /// span between first start and last end, so the list stays readable.
    pub snore_episodes: u32,
    pub speech_episodes: u32,
    pub snore_episode_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, uniffi::Record)]
pub struct EventRow {
    pub id: String,
    pub session_id: String,
    pub event_type: String,
    pub t_start_ms: i64,
    pub t_end_ms: i64,
    pub confidence: f64,
    pub intensity: f64,
    pub clip_path: String,
    pub transcript_text: Option<String>,
    pub transcript_status: String,
    pub transcript_lang: String,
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
    #[error("not found: {msg}")]
    NotFound { msg: String },
    #[error("whisper: {msg}")]
    Whisper { msg: String },
}

impl From<rusqlite::Error> for DriftError {
    fn from(e: rusqlite::Error) -> Self { DriftError::Db { msg: e.to_string() } }
}
impl From<std::io::Error> for DriftError {
    fn from(e: std::io::Error) -> Self { DriftError::Io { msg: e.to_string() } }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn engine_status_roundtrips_through_serde() {
        let recording = EngineStatus::Recording { session_id: "abc".into(), started_at_ms: 42 };
        let back: EngineStatus = serde_json::from_str(&serde_json::to_string(&recording).unwrap()).unwrap();
        assert_eq!(recording, back);
        assert_eq!(EngineStatus::Idle, serde_json::from_str("\"Idle\"").unwrap());
    }

    #[test]
    fn error_messages_keep_their_context() {
        // The rusqlite text is stored in msg by From<rusqlite::Error>; uniffi
        // requires flat, FFI-safe fields, so the message is the only carrier.
        assert_eq!(DriftError::AlreadyRecording.to_string(), "already recording");
        assert!(DriftError::Db { msg: "disk I/O error".into() }.to_string().contains("disk I/O error"));
    }
}
