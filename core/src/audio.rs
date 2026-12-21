/// Platform-agnostic ring buffer for 16k mono i16 samples.
/// Audio capture is provided by the platform (Android AudioRecord) which pushes PCM chunks
/// into the engine via `feed_pcm`. This keeps the hard logic in Rust while avoiding
/// NDK audio build complexity. The callback/feeder must run on a dedicated thread.
use std::collections::VecDeque;

#[derive(Debug)]
pub struct RingBuffer {
    buf: VecDeque<i16>,
    cap: usize,
}

impl RingBuffer {
    pub fn new(capacity_samples: usize) -> Self {
        Self { buf: VecDeque::with_capacity(capacity_samples.min(192000)), cap: capacity_samples }
    }

    pub fn push_samples(&mut self, samples: &[i16]) {
        if samples.is_empty() { return; }
        if samples.len() >= self.cap {
            self.buf.clear();
            self.buf.extend(samples[samples.len() - self.cap..].iter().copied());
            return;
        }
        let overflow = (self.buf.len() + samples.len()).saturating_sub(self.cap);
        for _ in 0..overflow { self.buf.pop_front(); }
        self.buf.extend(samples.iter().copied());
    }

    pub fn len(&self) -> usize { self.buf.len() }

    pub fn is_empty(&self) -> bool { self.buf.is_empty() }

    /// Copy the last `n` samples (or all if fewer).
    pub fn tail(&self, n: usize) -> Vec<i16> {
        let take = n.min(self.buf.len());
        let start = self.buf.len() - take;
        self.buf.iter().skip(start).copied().collect()
    }

    /// Get a contiguous window ending at `end_from_start` (index from buffer start) of length `len`.
    pub fn slice_from_start(&self, start: usize, len: usize) -> Vec<i16> {
        if start >= self.buf.len() { return Vec::new(); }
        let end = (start + len).min(self.buf.len());
        self.buf.iter().skip(start).take(end - start).copied().collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn ring_keeps_last_cap() {
        let mut r = RingBuffer::new(4);
        r.push_samples(&[1,2,3]);
        r.push_samples(&[4,5]);
        assert_eq!(r.tail(10), vec![2,3,4,5]);
    }
}
