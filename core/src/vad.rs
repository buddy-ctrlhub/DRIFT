/// Simple energy-based VAD gate for M1.
/// Input: 16 kHz mono i16 frames (20 ms = 320 samples).
/// Returns whether frame is "active" (speech/sound) based on RMS threshold.
/// Swappable for Silero/whisper-vad later (M2+).
#[derive(Debug, Clone)]
pub struct VadConfig {
    pub sample_rate: u32,
    pub frame_samples: usize,
    pub onset_rms: f32,   // start active when rms >= this
    pub offset_rms: f32,  // end active when rms < this (hysteresis)
    pub hangover_frames: usize, // keep active this many silent frames after offset
    pub preroll_frames: usize,
    pub max_segment_frames: usize,
    pub min_segment_frames: usize,
}

impl Default for VadConfig {
    fn default() -> Self {
        // 20ms frames at 16kHz = 320 samples
        let frame = 320usize;
        Self {
            sample_rate: 16000,
            frame_samples: frame,
            onset_rms: 500.0,     // conservative; tune on device
            offset_rms: 300.0,
            hangover_frames: 25,  // 500ms
            preroll_frames: 50,   // 1s preroll kept in ring logic outside
            max_segment_frames: 1500, // 30s
            min_segment_frames: 15,   // 300ms
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum VadEvent {
    /// Segment finished: (start_frame_index, end_frame_index_exclusive)
    Segment { start_frame: usize, end_frame: usize },
}

#[derive(Debug, Clone)]
pub struct VadState {
    cfg: VadConfig,
    active: bool,
    active_start_frame: usize,
    silent_run: usize,
    current_frame: usize,
}

impl VadState {
    pub fn new(cfg: VadConfig) -> Self {
        Self { cfg, active: false, active_start_frame: 0, silent_run: 0, current_frame: 0 }
    }
    pub fn cfg_ref(&self) -> &VadConfig { &self.cfg }

    pub fn reset(&mut self) {
        self.active = false;
        self.active_start_frame = 0;
        self.silent_run = 0;
        self.current_frame = 0;
    }

    pub fn is_active(&self) -> bool { self.active }

    /// Feed one frame of i16 samples. Returns Some(Segment) when a segment closes.
    pub fn push_frame(&mut self, samples: &[i16]) -> Option<VadEvent> {
        let rms = rms_i16(samples);
        let frame_idx = self.current_frame;
        self.current_frame += 1;

        if !self.active {
            if rms >= self.cfg.onset_rms {
                self.active = true;
                self.active_start_frame = frame_idx;
                self.silent_run = 0;
            }
            return None;
        }

        // active
        if rms < self.cfg.offset_rms {
            self.silent_run += 1;
        } else {
            self.silent_run = 0;
        }

        let too_long = (frame_idx + 1 - self.active_start_frame) >= self.cfg.max_segment_frames;
        let hangover_done = self.silent_run >= self.cfg.hangover_frames;

        if too_long || hangover_done {
            let end = frame_idx + 1;
            let start = self.active_start_frame;
            // The hangover tail is not activity: a single blip must not become a
            // segment just because the hangover pads it to the minimum length.
            let active_len = end.saturating_sub(start).saturating_sub(self.silent_run);
            self.active = false;
            self.silent_run = 0;
            if active_len >= self.cfg.min_segment_frames {
                return Some(VadEvent::Segment { start_frame: start, end_frame: end });
            }
        }
        None
    }

    /// Force-close an active segment (e.g. on stop). Returns segment if long enough.
    pub fn flush(&mut self) -> Option<VadEvent> {
        if !self.active { return None; }
        let end = self.current_frame;
        let start = self.active_start_frame;
        let active_len = end.saturating_sub(start).saturating_sub(self.silent_run);
        self.active = false;
        self.silent_run = 0;
        if active_len >= self.cfg.min_segment_frames {
            Some(VadEvent::Segment { start_frame: start, end_frame: end })
        } else {
            None
        }
    }
}

pub fn rms_i16(samples: &[i16]) -> f32 {
    if samples.is_empty() { return 0.0; }
    let sum: f64 = samples.iter().map(|&s| {
        let v = s as f64;
        v * v
    }).sum();
    ((sum / samples.len() as f64).sqrt()) as f32
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame(amplitude: i16, n: usize) -> Vec<i16> {
        // simple alternating square-ish wave to have energy
        (0..n).map(|i| if i % 2 == 0 { amplitude } else { -amplitude }).collect()
    }
    fn silence(n: usize) -> Vec<i16> { vec![0i16; n] }

    #[test]
    fn detects_active_region_and_closes_after_hangover() {
        let cfg = VadConfig {
            frame_samples: 320,
            onset_rms: 100.0,
            offset_rms: 50.0,
            hangover_frames: 3,
            min_segment_frames: 2,
            max_segment_frames: 1000,
            ..Default::default()
        };
        let mut vad = VadState::new(cfg);

        // silence
        for _ in 0..5 { assert!(vad.push_frame(&silence(320)).is_none()); }
        assert!(!vad.is_active());
        // sound
        for _ in 0..5 { assert!(vad.push_frame(&frame(1000, 320)).is_none()); }
        assert!(vad.is_active());
        // silence to trigger hangover close
        let mut seg = None;
        for _ in 0..5 {
            if let Some(e) = vad.push_frame(&silence(320)) { seg = Some(e); break; }
        }
        let seg = seg.expect("segment should close");
        match seg {
            VadEvent::Segment { start_frame, end_frame } => {
                assert_eq!(start_frame, 5);
                assert!(end_frame > start_frame);
                assert!(end_frame >= 13); // 5 silence + 5 sound + 3 hangover
            }
        }
    }

    #[test]
    fn flush_closes_active_segment() {
        let cfg = VadConfig { onset_rms: 100.0, offset_rms: 50.0, hangover_frames: 99, min_segment_frames: 2, ..Default::default() };
        let mut vad = VadState::new(cfg);
        for _ in 0..10 { vad.push_frame(&frame(1000, 320)); }
        let seg = vad.flush().expect("flush should emit");
        match seg { VadEvent::Segment { start_frame, end_frame } => { assert_eq!(start_frame, 0); assert_eq!(end_frame, 10); } }
    }

    #[test]
    fn a_single_loud_frame_is_not_a_segment() {
        // One blip opens the gate; the hangover alone must not reach min length.
        let mut vad = VadState::new(VadConfig::default());
        assert!(vad.push_frame(&frame(1000, 320)).is_none());
        for _ in 0..VadConfig::default().hangover_frames {
            assert!(vad.push_frame(&silence(320)).is_none());
        }
    }

    #[test]
    fn silence_produces_no_segment() {
        let mut vad = VadState::new(VadConfig::default());
        for _ in 0..100 { assert!(vad.push_frame(&silence(320)).is_none()); }
        assert!(vad.flush().is_none());
    }
}
