pub mod model;
pub mod db;
pub mod session;
pub mod audio;
pub mod vad;
pub mod clip;
pub mod classify;
pub mod episode;
pub mod transcribe;

pub use model::{DriftError, EngineStatus, EventRow, SessionOverview, SessionRow, SessionSummary};

#[uniffi::export]
pub fn drift_init(data_dir: String) -> Result<(), DriftError> {
    session::drift_init(data_dir)
}

/// Worker-process init (:whisper): opens the shared DB without marking a live
/// recording as interrupted.
#[uniffi::export]
pub fn drift_init_worker(data_dir: String) -> Result<(), DriftError> {
    session::drift_init_worker(data_dir)
}

#[uniffi::export]
pub fn start_session() -> Result<String, DriftError> {
    session::start_session()
}

#[uniffi::export]
pub fn stop_session() -> Result<SessionSummary, DriftError> {
    session::stop_session()
}

#[uniffi::export]
pub fn current_status() -> EngineStatus {
    session::current_status()
}

#[uniffi::export]
pub fn list_sessions() -> Result<Vec<SessionRow>, DriftError> {
    session::list_sessions()
}

#[uniffi::export]
pub fn list_session_overviews() -> Result<Vec<SessionOverview>, DriftError> {
    session::list_session_overviews()
}

#[uniffi::export]
pub fn feed_pcm(samples: Vec<i16>) -> Result<(), DriftError> {
    session::feed_pcm(samples)
}

#[uniffi::export]
pub fn list_events(session_id: String) -> Result<Vec<EventRow>, DriftError> {
    session::list_events(session_id)
}

#[uniffi::export]
pub fn transcribe_event(event_id: String) -> Result<(), DriftError> {
    session::transcribe_event(event_id)
}

#[uniffi::export]
pub fn update_session_notes(session_id: String, notes: String) -> Result<(), DriftError> {
    session::update_session_notes(session_id, notes)
}

#[uniffi::export]
pub fn delete_session(session_id: String) -> Result<(), DriftError> {
    session::delete_session(session_id)
}

#[uniffi::export]
pub fn delete_all_data() -> Result<(), DriftError> {
    session::delete_all_data()
}

#[uniffi::export]
pub fn enforce_retention(keep_days: i64) -> Result<u32, DriftError> {
    session::enforce_retention(keep_days)
}

#[uniffi::export]
pub fn get_setting(key: String) -> Result<Option<String>, DriftError> {
    session::get_setting(key)
}

#[uniffi::export]
pub fn set_setting(key: String, value: String) -> Result<(), DriftError> {
    session::set_setting(key, value)
}

uniffi::setup_scaffolding!();
