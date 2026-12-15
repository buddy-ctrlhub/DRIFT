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
    pub ring: crate::audio::RingBuffer,
    pub vad: crate::vad::VadState,
    pub frame_cursor: usize,
    pub segment_counter: u64,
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
    let mut g = STATE.lock().map_err(|_| DriftError::Db { msg: "mutex poisoned".into() })?;
    if let Some(existing) = g.as_ref() {
        if existing.data_dir == dir { return Ok(()); }
    }
    let conn = db::open(&dir.join("drift.db"))?;
    *g = Some(EngineState {
        data_dir: dir,
        conn,
        status: EngineStatus::Idle,
        ring: crate::audio::RingBuffer::new(16000 * 60 * 2), // 2 min ring
        vad: crate::vad::VadState::new(crate::vad::VadConfig::default()),
        frame_cursor: 0,
        segment_counter: 0,
    });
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
        // flush open vad segment
        if let Some(crate::vad::VadEvent::Segment { start_frame, end_frame }) = st.vad.flush() {
            let _ = emit_segment(st, &id, start_frame, end_frame);
        }
        st.vad.reset();
        st.frame_cursor = 0;
        st.segment_counter = 0;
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

pub fn feed_pcm(samples: Vec<i16>) -> Result<(), DriftError> {
    // Feed PCM from platform recorder. Runs on caller thread; keeps work small.
    // Frame size 320 samples = 20ms @16kHz.
    with_state(|st| {
        if !matches!(st.status, EngineStatus::Recording { .. }) {
            return Ok(()); // ignore when not recording
        }
        let session_id = match &st.status { EngineStatus::Recording { session_id, .. } => session_id.clone(), _ => return Ok(()) };
        st.ring.push_samples(&samples);
        let frame_len = st.vad.cfg_ref().frame_samples;
        // process in 20ms frames
        let mut offset = 0usize;
        while offset + frame_len <= samples.len() {
            let frame = &samples[offset..offset+frame_len];
            let ev = st.vad.push_frame(frame);
            if let Some(crate::vad::VadEvent::Segment { start_frame, end_frame }) = ev {
                emit_segment(st, &session_id, start_frame, end_frame)?;
            }
            st.frame_cursor += 1;
            offset += frame_len;
        }
        Ok(())
    })
}

fn emit_segment(st: &mut EngineState, session_id: &str, start_frame: usize, end_frame: usize) -> Result<(), DriftError> {
    let frame_len = st.vad.cfg_ref().frame_samples;
    // preroll: include up to preroll_frames before start_frame, but we only have ring tail
    let preroll = st.vad.cfg_ref().preroll_frames;
    let seg_start = start_frame.saturating_sub(preroll);
    let total_frames = end_frame.saturating_sub(seg_start);
    let total_samples = total_frames * frame_len;
    // best-effort: take from ring tail (ring holds last ~2 min)
    let samples = st.ring.tail(total_samples);
    if samples.is_empty() { return Ok(()); }
    st.segment_counter += 1;
    let event_id = format!("{}-{}", &session_id[..8.min(session_id.len())], st.segment_counter);
    let clips_dir = st.data_dir.join("clips");
    let path = crate::clip::clip_path(&clips_dir, session_id, &event_id);
    let _ = crate::clip::write_wav(&path, &crate::clip::ClipSpec::default(), &samples);
    let now = now_ms();
    let duration_ms = ((samples.len() as i64) * 1000) / 16000;
    let t_end = now;
    let t_start = now - duration_ms;
    let _ = db::insert_event(&st.conn, &event_id, session_id, "sound", t_start, t_end, 0.5, 0.0, Some(&path.to_string_lossy()));
    Ok(())
}

pub fn list_events(session_id: String) -> Result<Vec<crate::model::EventRow>, DriftError> {
    with_state(|st| Ok(db::list_events(&st.conn, &session_id)?))
}

pub fn delete_all_data() -> Result<(), DriftError> {
    with_state(|st| {
        let clips = st.data_dir.join("clips");
        db::delete_all(&st.conn, &clips)?;
        st.status = EngineStatus::Idle;
        Ok(())
    })
}

pub fn enforce_retention(keep_days: i64) -> Result<u32, DriftError> {
    with_state(|st| {
        let clips = st.data_dir.join("clips");
        let n = db::enforce_retention(&st.conn, &clips, keep_days)?;
        Ok(n as u32)
    })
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
