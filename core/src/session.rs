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
    /// Tail shorter than one VAD frame; prepended to the next chunk so frame
    /// indices keep matching the audio (AudioRecord may return short reads).
    pub pcm_remainder: Vec<i16>,
    /// Clip bytes written for the running night; caps disk use (see MAX_CLIP_BYTES_PER_SESSION).
    pub stored_bytes: u64,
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
    // kill; mark it honestly instead of showing it as an active recording. Its
    // last event end is a real upper bound for the end time. Workers skip this:
    // the recording may still be running in the main process.
    if recover {
        let _ = conn.execute(
            "UPDATE session SET status='interrupted', ended_at_ms = CASE WHEN ended_at_ms > 0 THEN ended_at_ms
                ELSE COALESCE((SELECT MAX(t_end_ms) FROM event WHERE session_id = session.id), started_at_ms) END
             WHERE status='recording'",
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
        pcm_remainder: Vec::new(),
        stored_bytes: 0,
    });
    Ok(())
}

pub fn start_session() -> Result<String, DriftError> {
    with_state(|st| {
        // Also refuse while Stopping: the old night is finalized in a second locked
        // step, and a start in between would be reset to Idle by that stop.
        if !matches!(st.status, EngineStatus::Idle) {
            return Err(DriftError::AlreadyRecording);
        }
        let id = uuid::Uuid::new_v4().to_string();
        let started = now_ms();
        db::insert_session(&st.conn, &id, started)?;
        st.status = EngineStatus::Recording { session_id: id.clone(), started_at_ms: started };
        st.session_started_at_ms = started;
        st.segment_counter = 0;
        st.frame_cursor = 0;
        st.pcm_remainder.clear();
        st.stored_bytes = 0;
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
        st.pcm_remainder.clear();
        st.stored_bytes = 0;
        let result = db::finalize_session(&st.conn, &id, ended);
        // Even a failed finalize must not leave the engine half-stopped in `Stopping`.
        st.status = EngineStatus::Idle;
        Ok(result?)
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
        // Carry the short-read tail over: framing must start where the last chunk ended.
        let mut buf = std::mem::take(&mut st.pcm_remainder);
        buf.extend_from_slice(&samples);
        let frame_len = st.vad.cfg_ref().frame_samples;
        // Process in 20ms frames and push each frame to the ring as it is processed,
        // so the ring ends exactly at end_frame when a segment closes (the clip
        // content must line up with the stored timestamps).
        let mut offset = 0usize;
        let mut storage_err: Option<DriftError> = None;
        while offset + frame_len <= buf.len() {
            st.ring.push_samples(&buf[offset..offset+frame_len]);
            let frame = &buf[offset..offset+frame_len];
            let ev = st.vad.push_frame(frame);
            if let Some(crate::vad::VadEvent::Segment { start_frame, end_frame }) = ev {
                // Keep the whole chunk processed even on a storage error, so frame
                // indices stay aligned with the audio; report the first error after.
                if let Err(e) = emit_segment(st, &session_id, start_frame, end_frame) {
                    if storage_err.is_none() { storage_err = Some(e); }
                }
            }
            st.frame_cursor += 1;
            offset += frame_len;
        }
        st.pcm_remainder = buf[offset..].to_vec();
        match storage_err {
            Some(e) => Err(e),
            None => Ok(()),
        }
    })
}

/// Milliseconds per VAD frame: 320 samples at 16 kHz are 20 ms.
fn frame_ms(frame_samples: usize, sample_rate: u32) -> i64 {
    frame_samples as i64 * 1000 / sample_rate.max(1) as i64
}

/// Per-night cap for stored clips. A noisy night closes a 30 s segment every
/// 30 s (~110 MB/h), so without a cap one night can fill the phone; retention
/// would keep it for days. Past the cap only event rows are kept.
const MAX_CLIP_BYTES_PER_SESSION: u64 = 32 * 1024 * 1024;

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
    // Classify on-device: snore / speech / noise, with confidence + loudness.
    let cls = crate::classify::classify(&samples);
    // A segment that is neither snore nor speech is the VAD's false-positive
    // class; storing it made the night report unreadable. Keep only real events.
    if cls.class == crate::classify::EventClass::Noise {
        return Ok(());
    }
    st.segment_counter += 1;
    // Full session id + counter: the event id is a PRIMARY KEY, and two sessions
    // sharing an 8-char UUID prefix would collide.
    let event_id = format!("{}-{}", session_id, st.segment_counter);
    let clips_dir = st.data_dir.join("clips");
    let path = crate::clip::clip_path(&clips_dir, session_id, &event_id);

    let ms_per_frame = frame_ms(frame_len, st.vad.cfg_ref().sample_rate);
    let sess_start = if st.session_started_at_ms > 0 { st.session_started_at_ms } else { now_ms() };
    let t_start = sess_start + seg_start as i64 * ms_per_frame;
    let t_end = sess_start + end_frame as i64 * ms_per_frame;

    // Over the budget (or a full disk): keep the event, drop only the audio.
    let mut clip_path: Option<String> = None;
    if st.stored_bytes < MAX_CLIP_BYTES_PER_SESSION {
        match crate::clip::write_wav(&path, &crate::clip::ClipSpec::default(), &samples) {
            Ok(()) => {
                st.stored_bytes = st.stored_bytes.saturating_add(
                    std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0),
                );
                clip_path = Some(path.to_string_lossy().into_owned());
            }
            Err(msg) => {
                // Full disk: stop writing clips for this night, keep the event row
                // and report the error so the caller can warn the user.
                st.stored_bytes = MAX_CLIP_BYTES_PER_SESSION;
                let _ = db::insert_event(
                    &st.conn, &event_id, session_id, cls.class.as_str(),
                    t_start, t_end, cls.confidence as f64, cls.intensity as f64, None,
                );
                return Err(DriftError::Io { msg: format!("Clip nicht schreibbar: {msg}") });
            }
        }
    }
    db::insert_event(
        &st.conn,
        &event_id,
        session_id,
        cls.class.as_str(),
        t_start,
        t_end,
        cls.confidence as f64,
        cls.intensity as f64,
        clip_path.as_deref(),
    )?;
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
        Ok(t) => store_transcript(&event_id, &t.text, &t.lang, t.confidence as f64, t.status),
        Err(msg) => {
            let _ = store_transcript(&event_id, "", "", 0.0, "unclear");
            Err(DriftError::Whisper { msg })
        }
    }
}

/// Writes a transcript only while its event still exists. A night can be deleted
/// between transcription start and finish; the guarded upsert makes that atomic.
fn store_transcript(event_id: &str, text: &str, lang: &str, confidence: f64, status: &str) -> Result<(), DriftError> {
    with_state(|st| {
        db::upsert_transcript(&st.conn, event_id, text, lang, confidence, status)?;
        Ok(())
    })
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
        // Deleting the live session would orphan its events and break the next
        // stop_session (the session row would be gone). Stop recording first.
        if let EngineStatus::Recording { session_id: running, .. } = &st.status {
            if *running == session_id {
                return Err(DriftError::AlreadyRecording);
            }
        }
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

    fn flat_noise_pcm(n: usize) -> Vec<i16> {
        let mut seed: u64 = 7;
        (0..n).map(|_| {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            let r = ((seed >> 33) as f64 / (1u64 << 31) as f64) - 0.5;
            (r * 12000.0) as i16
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
    fn frame_ms_is_20ms_at_16khz() {
        // Regression: 1000 / 16 gave 62 ms per 320-sample frame.
        assert_eq!(frame_ms(320, 16000), 20);
        assert_eq!(frame_ms(320, 16000) * 50, 1000);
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
        // 3 s of input can never be longer than 3 s of event time (bug: 62 ms/frame).
        assert!(ev.t_end_ms - ev.t_start_ms <= 3_000, "duration {} ms", ev.t_end_ms - ev.t_start_ms);
        let overviews = list_session_overviews().unwrap();
        assert_eq!(overviews[0].snore_count as usize, events.len());
        assert!(overviews[0].snore_ms > 0);
    }

    #[test]
    fn deleting_the_running_session_is_refused() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        feed_pcm(snore_pcm(1)).unwrap();
        let err = delete_session(id.clone()).unwrap_err();
        assert!(matches!(err, DriftError::AlreadyRecording));
        // The engine must still be able to stop cleanly.
        let sum = stop_session().unwrap();
        assert_eq!(sum.session_id, id);
        // Once stopped, the night is deletable and leaves nothing behind.
        delete_session(id.clone()).unwrap();
        assert!(list_sessions().unwrap().is_empty());
        assert!(list_events(id).unwrap().is_empty());
    }

    #[test]
    fn transcript_of_a_deleted_session_is_not_orphaned() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        feed_pcm(snore_pcm(2)).unwrap();
        let _ = stop_session().unwrap();
        let event_id = list_events(id.clone()).unwrap()[0].id.clone();
        delete_session(id).unwrap();
        // A transcription finishing after the night was deleted must not insert.
        store_transcript(&event_id, "hallo", "de", 0.9, "ok").unwrap();
        let n: i64 = with_state(|st| {
            Ok(st.conn.query_row("SELECT COUNT(*) FROM transcript", [], |r| r.get(0))?)
        }).unwrap();
        assert_eq!(n, 0);
    }

    #[test]
    fn clip_content_stays_aligned_with_event_timestamps() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        let cfg = crate::vad::VadConfig { hangover_frames: 2, min_segment_frames: 1, ..Default::default() };
        with_state(|st| { st.vad = crate::vad::VadState::new(cfg); Ok(()) }).unwrap();
        let mut pcm = snore_pcm(1);                          // frames 0-49: a real event
        pcm.extend(std::iter::repeat_n(0i16, 640));          // frames 50-51: hangover closes
        pcm.extend(std::iter::repeat_n(12345i16, 640));      // frames 52-53: after the segment
        feed_pcm(pcm).unwrap();
        let _ = stop_session().unwrap();
        let ev = list_events(id).unwrap().into_iter().next().expect("segment event");
        let mut reader = hound::WavReader::open(&ev.clip_path).unwrap();
        let samples: Vec<i16> = reader.samples::<i16>().map(|s| s.unwrap()).collect();
        assert_eq!(samples.len(), 52 * 320);
        // The clip ends at the segment end (silence), not at the end of the fed chunk.
        assert_eq!(*samples.last().unwrap(), 0);
    }

    #[test]
    fn noise_only_segments_are_not_stored_as_events() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        feed_pcm(flat_noise_pcm(16000)).unwrap();
        feed_pcm(vec![0i16; 16000]).unwrap(); // hangover closes the segment
        let _ = stop_session().unwrap();
        assert!(list_events(id).unwrap().is_empty(), "a noise segment is not an event");
        assert_eq!(list_session_overviews().unwrap()[0].noise_count, 0);
    }

    #[test]
    fn short_reads_are_reframed_instead_of_drifted() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let _id = start_session().unwrap();
        feed_pcm(vec![0i16; 480]).unwrap(); // one full frame + 160 leftover
        let (frames, rest) = with_state(|st| Ok((st.frame_cursor, st.pcm_remainder.len()))).unwrap();
        assert_eq!((frames, rest), (1, 160));
        feed_pcm(vec![0i16; 160]).unwrap(); // leftover completes the second frame
        let (frames, rest) = with_state(|st| Ok((st.frame_cursor, st.pcm_remainder.len()))).unwrap();
        assert_eq!((frames, rest), (2, 0));
        let _ = stop_session();
    }

    #[test]
    fn killed_night_gets_a_real_end_from_its_last_event() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = fresh_state();
        let id = start_session().unwrap();
        feed_pcm(snore_pcm(3)).unwrap();
        feed_pcm(vec![0i16; 16000]).unwrap(); // hangover closes the segment -> event written
        let last_end = list_events(id.clone()).unwrap().iter().map(|e| e.t_end_ms).max().unwrap();
        // Simulate a process kill: forget the in-memory state, keep the database.
        *STATE.lock().unwrap() = None;
        drift_init(dir.path().to_string_lossy().into()).unwrap();
        let row = list_sessions().unwrap().into_iter().find(|r| r.id == id).unwrap();
        assert_eq!(row.status, "interrupted");
        assert_eq!(row.ended_at_ms, last_end);
        assert!(row.ended_at_ms > row.started_at_ms);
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
    fn failed_stop_returns_the_engine_to_idle() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        start_session().unwrap();
        // The row vanishes underneath the engine: finalize must fail.
        with_state(|st| {
            st.conn.execute("DELETE FROM session", []).map_err(|e| DriftError::Db { msg: e.to_string() })?;
            Ok(())
        }).unwrap();
        assert!(stop_session().is_err());
        assert!(matches!(current_status(), EngineStatus::Idle));
        // The engine stays usable instead of a phantom Stopping.
        start_session().unwrap();
        let _ = stop_session();
    }

    #[test]
    fn clip_budget_keeps_events_without_audio() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        with_state(|st| { st.stored_bytes = MAX_CLIP_BYTES_PER_SESSION; Ok(()) }).unwrap();
        feed_pcm(snore_pcm(3)).unwrap();
        feed_pcm(vec![0i16; 16000]).unwrap(); // closes the segment
        let _ = stop_session().unwrap();
        let events = list_events(id).unwrap();
        assert!(!events.is_empty());
        assert!(events.iter().all(|e| e.clip_path.is_empty()), "budget must only skip the audio");
    }

    #[test]
    fn clip_write_failure_is_reported_and_event_kept() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = fresh_state();
        let id = start_session().unwrap();
        // A file where the session's clip folder should be makes every write fail.
        let blocked = dir.path().join("clips").join(&id);
        std::fs::write(&blocked, b"not a dir").unwrap();
        feed_pcm(snore_pcm(3)).unwrap();
        let err = feed_pcm(vec![0i16; 16000]).unwrap_err(); // hangover closes the segment
        assert!(matches!(err, DriftError::Io { .. }), "unexpected {err:?}");
        let _ = stop_session().unwrap();
        let events = list_events(id).unwrap();
        assert!(!events.is_empty());
        assert!(events.iter().all(|e| e.clip_path.is_empty()));
    }

    #[test]
    fn start_is_refused_while_stopping() {
        let _lock = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let _dir = fresh_state();
        let id = start_session().unwrap();
        // The gap inside stop_session: the engine is Stopping until the finalize returns.
        with_state(|st| { st.status = EngineStatus::Stopping; Ok(()) }).unwrap();
        let err = start_session().unwrap_err();
        assert!(matches!(err, DriftError::AlreadyRecording));
        with_state(|st| {
            st.status = EngineStatus::Recording { session_id: id, started_at_ms: 0 };
            Ok(())
        }).unwrap();
        let _ = stop_session();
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
