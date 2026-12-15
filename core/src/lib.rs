pub mod model;
pub mod db;
pub mod session;
pub mod audio;
pub mod vad;
pub mod clip;

pub use model::{DriftError, EngineStatus, EventRow, SessionRow, SessionSummary};

#[uniffi::export]
pub fn drift_init(data_dir: String) -> Result<(), DriftError> {
    session::drift_init(data_dir)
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
pub fn feed_pcm(samples: Vec<i16>) -> Result<(), DriftError> {
    session::feed_pcm(samples)
}

#[uniffi::export]
pub fn list_events(session_id: String) -> Result<Vec<EventRow>, DriftError> {
    session::list_events(session_id)
}

#[uniffi::export]
pub fn delete_all_data() -> Result<(), DriftError> {
    session::delete_all_data()
}

#[uniffi::export]
pub fn enforce_retention(keep_days: i64) -> Result<u32, DriftError> {
    session::enforce_retention(keep_days)
}

uniffi::setup_scaffolding!();
