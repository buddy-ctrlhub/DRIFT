use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};
use rusqlite::Connection;
use crate::db;
use crate::model::{DriftError, EngineStatus, SessionRow, SessionSummary};

pub struct EngineState {
    pub data_dir: PathBuf,
    pub conn: Connection,
    pub status: EngineStatus,
}

static STATE: Mutex<Option<EngineState>> = Mutex::new(None);

fn now_ms() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as i64
}

fn with_state<T>(f: impl FnOnce(&mut EngineState) -> Result<T, DriftError>) -> Result<T, DriftError> {
    let mut g = STATE.lock().map_err(|_| DriftError::Db { msg: "mutex poisoned".into() })?;
    let st = g.as_mut().ok_or(DriftError::NotInitialized)?;
    f(st)
}

pub fn drift_init(data_dir: String) -> Result<(), DriftError> {
    let dir = PathBuf::from(&data_dir);
    std::fs::create_dir_all(&dir)?;
    std::fs::create_dir_all(dir.join("clips"))?;
    let conn = db::open(&dir.join("drift.db"))?;
    let mut g = STATE.lock().map_err(|_| DriftError::Db { msg: "mutex poisoned".into() })?;
    *g = Some(EngineState { data_dir: dir, conn, status: EngineStatus::Idle });
    Ok(())
}

pub fn start_session() -> Result<String, DriftError> {
    with_state(|st| {
        if matches!(st.status, EngineStatus::Recording { .. }) {
            return Err(DriftError::AlreadyRecording);
        }
        let id = uuid::Uuid::new_v4().to_string();
        let started = now_ms();
        db::insert_session(&st.conn, &id, started)?;
        st.status = EngineStatus::Recording { session_id: id.clone(), started_at_ms: started };
        Ok(id)
    })
}

pub fn stop_session() -> Result<SessionSummary, DriftError> {
    let (id, _started) = with_state(|st| {
        match &st.status {
            EngineStatus::Recording { session_id, started_at_ms } => {
                let id = session_id.clone();
                let started = *started_at_ms;
                st.status = EngineStatus::Stopping;
                Ok((id, started))
            }
            _ => Err(DriftError::NotRecording),
        }
    })?;
    let ended = now_ms();
    let summary = with_state(|st| {
        let sum = db::finalize_session(&st.conn, &id, ended)?;
        st.status = EngineStatus::Idle;
        Ok(sum)
    })?;
    Ok(summary)
}

pub fn current_status() -> EngineStatus {
    let g = STATE.lock();
    match g {
        Ok(guard) => guard.as_ref().map(|s| s.status.clone()).unwrap_or(EngineStatus::Idle),
        Err(_) => EngineStatus::Idle,
    }
}

pub fn list_sessions() -> Result<Vec<SessionRow>, DriftError> {
    with_state(|st| Ok(db::list_sessions(&st.conn)?))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn start_then_stop_creates_session() {
        // use a unique temp dir; global state means this test stands alone
        let dir = tempfile::tempdir().unwrap();
        drift_init(dir.path().to_string_lossy().into()).unwrap();
        let id = start_session().unwrap();
        assert!(!id.is_empty());
        let st = current_status();
        assert!(matches!(st, EngineStatus::Recording { .. }));
        let sum = stop_session().unwrap();
        assert_eq!(sum.session_id, id);
        assert!(sum.ended_at_ms >= sum.started_at_ms);
        assert!(matches!(current_status(), EngineStatus::Idle));
        let rows = list_sessions().unwrap();
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].id, id);
        assert_eq!(rows[0].status, "done");
    }
}
