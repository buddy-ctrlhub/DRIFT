use std::fs::{self, File};
use std::io::BufWriter;
use std::path::{Path, PathBuf};
use hound::{WavSpec, WavWriter};

#[derive(Debug, Clone)]
pub struct ClipSpec {
    pub sample_rate: u32,
    pub channels: u16,
}

impl Default for ClipSpec {
    fn default() -> Self { Self { sample_rate: 16000, channels: 1 } }
}

pub fn clip_path(clips_dir: &Path, session_id: &str, event_id: &str) -> PathBuf {
    clips_dir.join(session_id).join(format!("{}.wav", event_id))
}

pub fn write_wav(path: &Path, spec: &ClipSpec, samples: &[i16]) -> Result<(), String> {
    if let Some(parent) = path.parent() { fs::create_dir_all(parent).map_err(|e| e.to_string())?; }
    let file = File::create(path).map_err(|e| e.to_string())?;
    let mut writer = WavWriter::new(BufWriter::new(file), WavSpec {
        channels: spec.channels,
        sample_rate: spec.sample_rate,
        bits_per_sample: 16,
        sample_format: hound::SampleFormat::Int,
    }).map_err(|e| e.to_string())?;
    for &s in samples {
        writer.write_sample(s).map_err(|e| e.to_string())?;
    }
    writer.finalize().map_err(|e| e.to_string())?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clip_writer_writes_readable_wav() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("s1").join("e1.wav");
        let samples: Vec<i16> = (0..16000).map(|i| if i % 2 == 0 { 1000 } else { -1000 }).collect();
        write_wav(&path, &ClipSpec::default(), &samples).unwrap();
        let mut reader = hound::WavReader::open(&path).unwrap();
        let spec = reader.spec();
        assert_eq!(spec.sample_rate, 16000);
        assert_eq!(spec.channels, 1);
        assert_eq!(spec.bits_per_sample, 16);
        let read: Vec<i16> = reader.samples::<i16>().map(|s| s.unwrap()).collect();
        assert_eq!(read.len(), 16000);
        assert_eq!(read[0], 1000);
    }
}
