pub mod model;
pub mod db;
pub mod session;

pub use model::{DriftError, EngineStatus, SessionRow, SessionSummary};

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

uniffi::setup_scaffolding!();
