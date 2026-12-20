/// On-device classifier for VAD-gated event clips (16 kHz mono i16).
/// Heuristics: snoring is low-frequency, periodic and narrowband; speech is
/// broadband with syllabic envelope movement; everything else is noise.
/// No allocation in the audio callback: this only runs once per event segment.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EventClass {
    Snore,
    Speech,
    Noise,
}

impl EventClass {
    pub fn as_str(self) -> &'static str {
        match self {
            EventClass::Snore => "snore",
            EventClass::Speech => "speech",
            EventClass::Noise => "noise",
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct Classification {
    pub class: EventClass,
    pub confidence: f32,
    pub intensity: f32,
}

fn frame_rms(samples: &[i16]) -> f64 {
    if samples.is_empty() { return 0.0; }
    let sum: f64 = samples.iter().map(|&s| (s as f64) * (s as f64)).sum();
    (sum / samples.len() as f64).sqrt()
}

pub fn classify(samples: &[i16]) -> Classification {
    const FRAME: usize = 320; // 20 ms @ 16 kHz
    let mut first: Option<usize> = None;
    let mut last = 0usize;
    let mut idx = 0usize;
    while idx + FRAME <= samples.len() {
        if frame_rms(&samples[idx..idx + FRAME]) > 150.0 {
            if first.is_none() { first = Some(idx); }
            last = idx + FRAME;
        }
        idx += FRAME;
    }
    let (start, end) = match first {
        Some(s) if last > s => (s, last),
        _ => return Classification { class: EventClass::Noise, confidence: 0.3, intensity: 0.0 },
    };
    let s = &samples[start..end];
    let n = s.len();
    if n < FRAME * 5 {
        return Classification { class: EventClass::Noise, confidence: 0.3, intensity: 0.0 };
    }

    let rms_all = frame_rms(s);
    let intensity = (rms_all / 6000.0).clamp(0.0, 1.0) as f32;
    let mean: f64 = s.iter().map(|&x| x as f64).sum::<f64>() / n as f64;

    // Zero-crossing rate (DC removed).
    let mut crossings = 0u32;
    let mut prev = 0i8;
    for &x in s {
        let v = x as f64 - mean;
        let sign = if v > 0.0 { 1i8 } else if v < 0.0 { -1i8 } else { 0i8 };
        if sign != 0 {
            if prev != 0 && sign != prev { crossings += 1; }
            prev = sign;
        }
    }
    let zcr = crossings as f64 / n as f64;

    // One-pole low-pass at 350 Hz: fraction of energy below the snore band edge.
    let alpha = 1.0 - (-2.0 * std::f64::consts::PI * 350.0 / 16000.0).exp();
    let mut lp = 0.0f64;
    let mut lp_energy = 0.0f64;
    let mut total_energy = 0.0f64;
    for &x in s {
        let v = x as f64 - mean;
        lp += alpha * (v - lp);
        lp_energy += lp * lp;
        total_energy += v * v;
    }
    let low_ratio = if total_energy > 0.0 { lp_energy / total_energy } else { 0.0 };

    // Peak 20 ms level of the active region: is anything actually audible?
    let mut peak_rms = 0.0f64;
    for f in s.chunks(FRAME) {
        if f.len() == FRAME {
            let r = frame_rms(f);
            if r > peak_rms { peak_rms = r; }
        }
    }

    // Energy share above ~1 kHz (one-pole high-pass). Speech has formants and
    // fricatives there; rumbles, snores and bed noise do not.
    let alpha_hi = 1.0 - (-2.0 * std::f64::consts::PI * 1000.0 / 16000.0).exp();
    let mut lp_hi = 0.0f64;
    let mut hi_energy = 0.0f64;
    for &x in s {
        let v = x as f64 - mean;
        lp_hi += alpha_hi * (v - lp_hi);
        let hp = v - lp_hi;
        hi_energy += hp * hp;
    }
    let hi_ratio = if total_energy > 0.0 { hi_energy / total_energy } else { 0.0 };

    // Periodicity: best normalized autocorrelation for 66-400 Hz over up to 12 windows.
    const WIN: usize = 1024;
    const MIN_LAG: usize = 40;
    const MAX_LAG: usize = 240;
    let mut per_sum = 0.0f64;
    let mut per_cnt = 0usize;
    if n >= WIN + MAX_LAG {
        let max_windows = 12usize;
        let step = ((n - WIN) / max_windows).max(1);
        let mut w_start = 0usize;
        let mut used = 0usize;
        while w_start + WIN <= n && used < max_windows {
            let w = &s[w_start..w_start + WIN];
            let w_mean: f64 = w.iter().map(|&x| x as f64).sum::<f64>() / WIN as f64;
            let w_vec: Vec<f64> = w.iter().map(|&x| x as f64 - w_mean).collect();
            let e0: f64 = w_vec.iter().map(|v| v * v).sum();
            if e0 > 1e6 {
                let mut best = 0.0f64;
                for lag in MIN_LAG..=MAX_LAG {
                    let mut acc = 0.0f64;
                    for i in 0..(WIN - lag) { acc += w_vec[i] * w_vec[i + lag]; }
                    let r = acc / e0;
                    if r > best { best = r; }
                }
                per_sum += best.clamp(0.0, 1.0);
                per_cnt += 1;
            }
            w_start += step;
            used += 1;
        }
    }
    let periodicity = if per_cnt > 0 { (per_sum / per_cnt as f64).clamp(0.0, 1.0) } else { 0.0 };

    // Envelope movement: RMS over 50 ms blocks, coefficient of variation.
    let mut env_cv = 0.0f64;
    let env: Vec<f64> = s.chunks(800).filter(|c| c.len() == 800).map(frame_rms).collect();
    if env.len() >= 2 {
        let em: f64 = env.iter().sum::<f64>() / env.len() as f64;
        if em > 0.0 {
            let var: f64 = env.iter().map(|v| (v - em) * (v - em)).sum::<f64>() / env.len() as f64;
            env_cv = (var.sqrt() / em).clamp(0.0, 1.5);
        }
    }

    let low_score = ((low_ratio - 0.35) / 0.45).clamp(0.0, 1.0);
    let zcr_low = ((0.06 - zcr) / 0.04).clamp(0.0, 1.0);
    let mut snore = 0.45 * periodicity + 0.35 * low_score + 0.20 * zcr_low;
    if periodicity < 0.25 { snore = snore.min(0.45); }

    let zcr_speech = ((zcr - 0.03) / 0.04).clamp(0.0, 1.0) * ((0.22 - zcr) / 0.06).clamp(0.0, 1.0);
    let non_low = ((0.65 - low_ratio) / 0.40).clamp(0.0, 1.0);
    let env_score = ((env_cv - 0.15) / 0.35).clamp(0.0, 1.0);
    let speech = 0.45 * zcr_speech + 0.25 * non_low + 0.20 * env_score + 0.10 * (1.0 - periodicity);

    let (class, confidence) = if snore >= 0.60 && snore >= speech + 0.05 {
        (EventClass::Snore, snore)
    } else if speech >= 0.50 && speech_evidence(n, peak_rms, hi_ratio, low_ratio) {
        (EventClass::Speech, speech)
    } else {
        (EventClass::Noise, (0.60 - snore.max(speech)).clamp(0.25, 0.6))
    };
    Classification { class, confidence: confidence as f32, intensity }
}

/// Speech must be sustained, audible and broadband. Without these gates room
/// tone, breathing and rumbles counted as speech (512 speech events over seven
/// nights, 12 of them in 90 s without anybody speaking).
fn speech_evidence(n: usize, peak_rms: f64, hi_ratio: f64, low_ratio: f64) -> bool {
    const MIN_FRAMES: usize = 25; // 500 ms of active audio
    const MIN_PEAK_RMS: f64 = 1200.0; // at least one clearly audible 20 ms frame
    const MIN_HI_RATIO: f64 = 0.08; // formant/fricative energy above ~1 kHz
    const MAX_LOW_RATIO: f64 = 0.75; // not a pure sub-350 Hz rumble
    n >= MIN_FRAMES * 320 && peak_rms >= MIN_PEAK_RMS && hi_ratio >= MIN_HI_RATIO && low_ratio <= MAX_LOW_RATIO
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(amp: f64, freq: f64, n: usize, phase: f64) -> i16 {
        ((amp * (2.0 * std::f64::consts::PI * freq * (n as f64) / 16000.0 + phase).sin()) as i16)
    }

    fn lcg_noise(amp: f64, n: usize, seed: u64) -> Vec<i16> {
        let mut seed = seed;
        (0..n).map(|_| {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            let r = ((seed >> 33) as f64 / (1u64 << 31) as f64) - 0.5;
            (r * amp) as i16
        }).collect()
    }

    /// Changing formant-ish tones with a 4 Hz syllabic envelope plus a little noise.
    fn speech_like(n: usize) -> Vec<i16> {
        let mut out = Vec::new();
        let mut seed: u64 = 0x1234_5678;
        let mut rnd = || { seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407); ((seed >> 33) as f64 / (1u64 << 31) as f64) - 0.5 };
        for i in 0..n {
            let t = i as f64 / 16000.0;
            let env = 0.25 + 0.75 * ((2.0 * std::f64::consts::PI * 4.0 * t).sin()).abs();
            let block = (i / 1280) % 4;
            let (f1, f2, f3) = match block {
                0 => (500.0, 1400.0, 2500.0),
                1 => (700.0, 1100.0, 2300.0),
                2 => (400.0, 1900.0, 2700.0),
                _ => (600.0, 1500.0, 2100.0),
            };
            let v = 3200.0 * env * ((2.0 * std::f64::consts::PI * f1 * t).sin()
                + (2.0 * std::f64::consts::PI * f2 * t + 0.4).sin()
                + 0.7 * (2.0 * std::f64::consts::PI * f3 * t + 1.1).sin())
                + 900.0 * rnd();
            out.push(v.clamp(-32000.0, 32000.0) as i16);
        }
        out
    }

    #[test]
    fn snore_like_low_periodic_burst_is_snore() {
        // 110 Hz with two harmonics and a slow 0.7 Hz breathing envelope, 4 s
        let mut out = Vec::new();
        for i in 0..64000usize {
            let env = 0.75 + 0.25 * (2.0 * std::f64::consts::PI * 0.7 * i as f64 / 16000.0).sin();
            let mut v = tone(5000.0 * env, 110.0, i, 0.0) as f64
                + tone(2200.0 * env, 220.0, i, 0.3) as f64
                + tone(1000.0 * env, 330.0, i, 0.7) as f64;
            v = v.clamp(-32000.0, 32000.0);
            out.push(v as i16);
        }
        let c = classify(&out);
        assert_eq!(c.class, EventClass::Snore, "confidence {}", c.confidence);
        assert!(c.confidence > 0.6);
        assert!(c.intensity > 0.2);
    }

    #[test]
    fn speech_like_modulated_broadband_is_speech() {
        let c = classify(&speech_like(64000));
        assert_eq!(c.class, EventClass::Speech, "confidence {}", c.confidence);
        assert!(c.confidence > 0.5);
    }

    #[test]
    fn short_speech_like_burst_is_not_speech() {
        // 300 ms: a cough or a click, below the minimum speech duration.
        let c = classify(&speech_like(4800));
        assert_ne!(c.class, EventClass::Speech, "confidence {}", c.confidence);
    }

    #[test]
    fn quiet_room_noise_is_not_speech() {
        // Phone-mic room tone: low-level broadband noise with a slowly drifting level.
        let mut out = Vec::new();
        for k in 0..8u64 {
            let amp = 900.0 + 300.0 * (k as f64 * 0.7).sin();
            out.extend(lcg_noise(amp, 8000, 100 + k));
        }
        let c = classify(&out);
        assert_ne!(c.class, EventClass::Speech, "confidence {}", c.confidence);
    }

    #[test]
    fn breathing_like_rumble_is_not_speech() {
        // 0.3 Hz breathing envelope over a low 90 Hz rumble: typical bed noise.
        let mut out = Vec::new();
        for i in 0..96000usize {
            let t = i as f64 / 16000.0;
            let env = 0.2 + 0.8 * (2.0 * std::f64::consts::PI * 0.3 * t).sin().max(0.0).powi(2);
            let v = env * (2500.0 * (2.0 * std::f64::consts::PI * 90.0 * t).sin()
                + 1200.0 * (2.0 * std::f64::consts::PI * 180.0 * t + 0.5).sin());
            out.push(v as i16);
        }
        let c = classify(&out);
        assert_ne!(c.class, EventClass::Speech, "confidence {}", c.confidence);
    }

    #[test]
    fn loud_low_frequency_rumble_is_not_speech() {
        // Loud but almost all energy below 350 Hz, like a lorry outside.
        let out: Vec<i16> = (0..32000).map(|i| {
            let t = i as f64 / 16000.0;
            (6000.0 * (2.0 * std::f64::consts::PI * 60.0 * t).sin()
                + 2000.0 * (2.0 * std::f64::consts::PI * 120.0 * t).sin()) as i16
        }).collect();
        let c = classify(&out);
        assert_ne!(c.class, EventClass::Speech, "confidence {}", c.confidence);
    }

    #[test]
    fn flat_noise_is_noise() {
        let mut seed: u64 = 42;
        let mut out = Vec::new();
        for _ in 0..32000 {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            let r = ((seed >> 33) as f64 / (1u64 << 31) as f64) - 0.5;
            out.push((r * 12000.0) as i16);
        }
        let c = classify(&out);
        assert_eq!(c.class, EventClass::Noise, "confidence {}", c.confidence);
    }

    #[test]
    fn silence_is_noise() {
        let c = classify(&vec![0i16; 16000]);
        assert_eq!(c.class, EventClass::Noise);
        assert_eq!(c.intensity, 0.0);
    }
}
