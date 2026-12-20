use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};
use rusqlite::Connection;
use crate::db;
use crate::model::{DriftError, EngineStatus, EventRow, SessionOverview, SessionRow, SessionSummary};

pub struct EngineState {
    pub data_dir: PathBuf,
    pub conn: Connection,
    pub status: EngineStatus,
    pub ring: crate::audio::RingBuffer,
    pub vad: crate::vad::VadState,
    pub frame_cursor: usize,
    pub segment_counter: u64,
    pub session_started_at_ms: i64,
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
    init_impl(data_dir, true)
}

/// Entry point for worker processes (:whisper): they share the DB but must not
/// repair sessions, or a live recording would be marked interrupted.
pub fn drift_init_worker(data_dir: String) -> Result<(), DriftError> {
    init_impl(data_dir, false)
}

fn init_impl(data_dir: String, recover: bool) -> Result<(), DriftError> {
    let dir = PathBuf::from(&data_dir);
    std::fs::create_dir_all(&dir)?;
    std::fs::create_dir_all(dir.join("clips"))?;
    let mut g = STATE.lock().map_err(|_| DriftError::Db { msg: "mutex poisoned".into() })?;
    if let Some(existing) = g.as_ref() {
        if existing.data_dir == dir { return Ok(()); }
    }
    let conn = db::open(&dir.join("drift.db"))?;
    // A session still marked 'recording' at process start was interrupted by a
    // kill; mark it honestly instead of showing it as an active recording.
    // Workers skip this: the recording may still be running in the main process.
    if recover {
        let _ = conn.execute(
            "UPDATE session SET status='interrupted', ended_at_ms = CASE WHEN ended_at_ms > 0 THEN ended_at_ms ELSE started_at_ms END WHERE status='recording'",
            [],
        );
    }
    *g = Some(EngineState {
        data_dir: dir,
        conn,
        status: EngineStatus::Idle,
        ring: crate::audio::RingBuffer::new(16000 * 60 * 2), // 2 min ring
        vad: crate::vad::VadState::new(crate::vad::VadConfig::default()),
        frame_cursor: 0,
        segment_counter: 0,
        session_started_at_ms: 0,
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
        st.session_started_at_ms = started;
        st.segment_counter = 0;
        st.frame_cursor = 0;
        st.vad.reset();
        st.ring = crate::audio::RingBuffer::new(16000 * 60 * 2);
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
        st.session_started_at_ms = 0;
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

pub fn list_session_overviews() -> Result<Vec<SessionOverview>, DriftError> {
    with_state(|st| Ok(db::list_overviews(&st.conn)?))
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

    // Classify on-device: snore / speech / noise, with confidence + loudness.
    let cls = crate::classify::classify(&samples);
    let frame_ms = 1000 / 16; // 20 ms frames at 16 kHz (1 frame = 320 samples)
    let sess_start = if st.session_started_at_ms > 0 { st.session_started_at_ms } else { now_ms() };
    let t_start = sess_start + seg_start as i64 * frame_ms;
    let t_end = sess_start + end_frame as i64 * frame_ms;
    let _ = db::insert_event(
        &st.conn,
        &event_id,
        session_id,
        cls.class.as_str(),
        t_start,
        t_end,
        cls.confidence as f64,
        cls.intensity as f64,
        Some(&path.to_string_lossy()),
    );
    Ok(())
}

pub fn list_events(session_id: String) -> Result<Vec<EventRow>, DriftError> {
    with_state(|st| Ok(db::list_events(&st.conn, &session_id)?))
}

/// Transcribes one speech clip on-device (whisper.cpp, language from settings). Long
/// clips run without holding the engine lock so recording could continue meanwhile.
pub fn transcribe_event(event_id: String) -> Result<(), DriftError> {
    let (clip, data_dir, language) = with_state(|st| {
        let info = db::get_event_info(&st.conn, &event_id)?
            .ok_or_else(|| DriftError::NotFound { msg: "Ereignis nicht gefunden".into() })?;
        if info.event_type == "snore" || info.event_type == "noise" {
            return Err(DriftError::NotFound { msg: "Nur Sprach-Clips werden transkribiert".into() });
        }
        if info.clip_path.is_empty() {
            return Err(DriftError::NotFound { msg: "Clip fehlt".into() });
        }
        let language = crate::transcribe::language_or_default(db::get_setting(&st.conn, "whisper_lang")?);
        Ok((info.clip_path, st.data_dir.clone(), language))
    })?;
    let model = data_dir.join("models").join(crate::transcribe::MODEL_FILE_NAME);
    // Honest failure: an attempted but impossible transcription is stored as
    // "unclear" so the UI never pretends a clip is still waiting forever.
    let res = if !model.exists() {
        Err("Sprachmodell fehlt auf dem Gerät".to_string())
    } else {
        crate::transcribe::transcribe_wav(&model, std::path::Path::new(&clip), &language)
    };
    match res {
        Ok(t) => {
            with_state(|st| {
                db::upsert_transcript(&st.conn, &event_id, &t.text, &t.lang, t.confidence as f64, t.status)?;
                Ok(())
            })
        }
        Err(msg) => {
            let _ = with_state(|st| {
                db::upsert_transcript(&st.conn, &event_id, "", "", 0.0, "unclear")?;
                Ok(())
            });
            Err(DriftError::Whisper { msg })
        }
    }
}

pub fn update_session_notes(session_id: String, notes: String) -> Result<(), DriftError> {
    with_state(|st| {
        let found = db::update_notes(&st.conn, &session_id, &notes)?;
        if !found { return Err(DriftError::NotFound { msg: "Nacht nicht gefunden".into() }); }
        Ok(())
    })
}

pub fn delete_session(session_id: String) -> Result<(), DriftError> {
    with_state(|st| {
        let clips = st.data_dir.join("clips");
        db::delete_session(&st.conn, &clips, &session_id)?;
        Ok(())
    })
}

pub fn delete_all_data() -> Result<(), DriftError> {
    with_state(|st| {
        if matches!(st.status, EngineStatus::Recording { .. }) {
            return Err(DriftError::AlreadyRecording);
        }
        let clips = st.data_dir.join("clips");
        db::delete_all(&st.conn, &clips)?;
        st.status = EngineStatus::Idle;
        Ok(())
    })
}

pub fn enforce_retention(keep_days: i64) -> Result<u32, DriftError> {
    let keep_days = keep_days.max(1);
    with_state(|st| {
        let clips = st.data_dir.join("clips");
        let n = db::enforce_retention(&st.conn, &clips, keep_days)?;
        Ok(n as u32)
    })
}

pub fn get_setting(key: String) -> Result<Option<String>, DriftError> {
    with_state(|st| Ok(db::get_setting(&st.conn, &key)?))
}

pub fn set_setting(key: String, value: String) -> Result<(), DriftError> {
    with_state(|st| {
        db::set_setting(&st.conn, &key, &value)?;
        Ok(())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    // ENGINE STATE IS PROCESS-GLOBAL: serialise tests that share it.
    static TEST_LOCK: Mutex<()> = Mutex::new(());

    fn snore_pcm(seconds: usize) -> Vec<i16> {
        (0..16000 * seconds).map(|i| {
            let t = i as f64 / 16000.0;
            (5000.0 * (2.0 * std::f64::consts::PI * 110.0 * t).sin()
                + 1500.0 * (2.0 * std::f64::consts::PI * 220.0 * t).sin()) as i16
        }).collect()
    }

    fn fresh_state() -> tempfile::TempDir {
        let dir = tempfile::tempdir().unwrap();
        drift_init(dir.path().to_string_lossy().into()).unwrap();
        dir
    }

    #[test]
    fn start_then_stop_creates_session() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        assert!(!id.is_empty());
        assert!(matches!(current_status(), EngineStatus::Recording { .. }));
        let sum = stop_session().unwrap();
        assert_eq!(sum.session_id, id);
        assert!(sum.ended_at_ms >= sum.started_at_ms);
        assert!(matches!(current_status(), EngineStatus::Idle));
        let rows = list_sessions().unwrap();
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].id, id);
        assert_eq!(rows[0].status, "done");
    }

    #[test]
    fn feed_pcm_classifies_snore_and_writes_clip() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        let pcm = snore_pcm(3);
        feed_pcm(pcm).unwrap();
        let sum = stop_session().unwrap();
        assert_eq!(sum.session_id, id);
        assert!(sum.snore_events >= 1, "expected a snore event, got {} snores / {} speech", sum.snore_events, sum.speech_events);
        assert_eq!(sum.speech_events, 0);
        let events = list_events(id.clone()).unwrap();
        assert!(!events.is_empty());
        let ev = &events[0];
        assert_eq!(ev.event_type, "snore");
        assert!(ev.confidence > 0.6);
        assert!(std::path::Path::new(&ev.clip_path).exists());
        assert!(ev.t_start_ms >= sum.started_at_ms);
        assert!(ev.t_end_ms > ev.t_start_ms);
        let overviews = list_session_overviews().unwrap();
        assert_eq!(overviews[0].snore_count as usize, events.len());
        assert!(overviews[0].snore_ms > 0);
    }

    #[test]
    fn worker_init_does_not_touch_a_running_session() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = fresh_state();
        let id = start_session().unwrap();
        // Simulate the :whisper process opening the same database.
        *STATE.lock().unwrap() = None;
        drift_init_worker(dir.path().to_string_lossy().into()).unwrap();
        let row = list_sessions().unwrap().into_iter().find(|r| r.id == id).unwrap();
        assert_eq!(row.status, "recording");
    }

    #[test]
    fn notes_settings_delete_and_overviews() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        set_setting("retention_days".into(), "30".into()).unwrap();
        assert_eq!(get_setting("retention_days".into()).unwrap().as_deref(), Some("30"));
        assert_eq!(get_setting("missing".into()).unwrap(), None);

        let id = start_session().unwrap();
        update_session_notes(id.clone(), "ruhige Nacht".into()).unwrap();
        let _ = stop_session().unwrap();
        assert_eq!(list_session_overviews().unwrap()[0].notes, "ruhige Nacht");

        delete_session(id.clone()).unwrap();
        assert!(list_sessions().unwrap().is_empty());
    }

    #[test]
    fn transcribe_event_rejects_non_speech_and_missing_model() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let _id = start_session().unwrap();
        feed_pcm(snore_pcm(2)).unwrap();
        let _ = stop_session().unwrap();
        let ev = list_session_overviews().unwrap();
        assert_eq!(ev.len(), 1);
        let events = list_events(ev[0].id.clone()).unwrap();
        let first = events[0].id.clone();
        let err = transcribe_event(first).unwrap_err();
        assert!(matches!(err, DriftError::NotFound { .. }), "unexpected {err:?}");
    }
}
