use std::path::Path;

pub const MODEL_FILE_NAME: &str = "ggml-small-q5_1.bin";

#[derive(Debug, Clone, PartialEq)]
pub struct Transcription {
    pub text: String,
    pub lang: String,
    pub confidence: f32,
    /// "ok" when the text is plausible, "unclear" when empty or low confidence.
    pub status: &'static str,
}

pub const CONFIDENCE_FLOOR: f32 = 0.35;

/// Stored transcription language: nothing stored means German, "" means auto-detect.
pub fn language_or_default(raw: Option<String>) -> String {
    raw.unwrap_or_else(|| "de".to_string())
}

pub fn finalize(text: String, confidence: f32) -> (&'static str, String) {
    let cleaned = text.trim().to_string();
    if cleaned.is_empty() || confidence < CONFIDENCE_FLOOR {
        ("unclear", cleaned)
    } else {
        ("ok", cleaned)
    }
}


#[cfg(target_os = "android")]
mod imp {
    use super::*;
    use std::ffi::{CStr, CString};
    use std::os::raw::{c_char, c_float, c_int};

    extern "C" {
        fn dw_open(model_path: *const c_char) -> c_int;
        fn dw_transcribe(
            samples: *const c_float,
            n_samples: c_int,
            out_text: *mut c_char,
            out_cap: c_int,
            out_conf: *mut c_float,
            out_lang_id: *mut c_int,
            language: *const c_char,
        ) -> c_int;
        fn dw_lang(lang_id: c_int) -> *const c_char;
    }

    pub fn transcribe_wav(model_path: &Path, clip_path: &Path, language: &str) -> Result<Transcription, String> {
        let mut reader = hound::WavReader::open(clip_path).map_err(|e| format!("Clip nicht lesbar: {e}"))?;
        let spec = reader.spec();
        if spec.sample_rate != 16000 || spec.channels != 1 {
            return Err("Clip hat unerwartetes Format".into());
        }
        let samples: Vec<f32> = reader
            .samples::<i16>()
            .map(|s| s.map(|v| v as f32 / 32768.0).map_err(|e| e.to_string()))
            .collect::<Result<_, _>>()?;
        if samples.is_empty() {
            return Err("Clip ist leer".into());
        }
        let model_c = CString::new(model_path.to_string_lossy().as_bytes()).map_err(|_| "Modellpfad ungültig".to_string())?;
        let language_c = CString::new(language).map_err(|_| "Sprachcode ungültig".to_string())?;
        if unsafe { dw_open(model_c.as_ptr()) } != 1 {
            return Err("Sprachmodell konnte nicht geladen werden".into());
        }
        let mut buf = vec![0u8; 8192];
        let mut conf = 0f32;
        let mut lang_id = 0i32;
        let rc = unsafe {
            dw_transcribe(
                samples.as_ptr(),
                samples.len() as c_int,
                buf.as_mut_ptr() as *mut c_char,
                buf.len() as c_int,
                &mut conf,
                &mut lang_id,
                language_c.as_ptr(),
            )
        };
        if rc != 0 {
            return Err("Transkription fehlgeschlagen".into());
        }
        let text = unsafe { CStr::from_ptr(buf.as_ptr() as *const c_char) }.to_string_lossy().trim().to_string();
        let lang_ptr = unsafe { dw_lang(lang_id) };
        let lang = if lang_ptr.is_null() {
            "und".to_string()
        } else {
            unsafe { CStr::from_ptr(lang_ptr) }.to_string_lossy().to_string()
        };
        let conf = conf.clamp(0.0, 1.0);
        let (status, text) = super::finalize(text, conf);
        Ok(Transcription { text, lang, confidence: conf, status })
    }
}

#[cfg(not(target_os = "android"))]
mod imp {
    use super::*;
    pub fn transcribe_wav(_model_path: &Path, _clip_path: &Path, _language: &str) -> Result<Transcription, String> {
        Err("Transkription ist nur auf Android verfügbar".into())
    }
}

pub fn transcribe_wav(model_path: &Path, clip_path: &Path, language: &str) -> Result<Transcription, String> {
    imp::transcribe_wav(model_path, clip_path, language)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_or_low_confidence_is_unclear() {
        assert_eq!(finalize("".into(), 0.9).0, "unclear");
        assert_eq!(finalize("hallo".into(), 0.2).0, "unclear");
        assert_eq!(finalize(" hallo ".into(), 0.8), ("ok", "hallo".to_string()));
    }

    #[test]
    fn language_defaults_to_german_and_empty_means_auto() {
        assert_eq!(language_or_default(None), "de");
        assert_eq!(language_or_default(Some("".into())), "");
        assert_eq!(language_or_default(Some("tr".into())), "tr");
    }
}
