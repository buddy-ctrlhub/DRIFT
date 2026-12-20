//! Episodes: consecutive events of the same type that lie close together
//! collapse into one readable entry. The raw events stay in the database;
//! an episode is only an aggregation for display.

use crate::model::EventRow;

/// Two events of the same type still belong to one episode while the gap
/// between them is at most this long.
pub const EPISODE_GAP_MS: i64 = 2 * 60 * 1000;

/// A lone event shorter than this is a click, not an episode worth a row.
pub const MIN_SINGLE_EVENT_MS: i64 = 3_000;

#[derive(Debug, Clone, PartialEq)]
pub struct Episode {
    pub event_type: String,
    pub t_start_ms: i64,
    pub t_end_ms: i64,
    pub event_count: u32,
    /// Summed duration of the events; span (`t_end - t_start`) includes the gaps.
    pub duration_ms: i64,
    pub max_intensity: f64,
    pub max_confidence: f64,
}

impl Episode {
    pub fn span_ms(&self) -> i64 {
        (self.t_end_ms - self.t_start_ms).max(0)
    }
}

/// Builds episodes from events ordered by `t_start_ms` (as the DB returns them).
pub fn build_episodes(events: &[EventRow]) -> Vec<Episode> {
    let mut episodes: Vec<Episode> = Vec::new();
    for e in events {
        let duration = (e.t_end_ms - e.t_start_ms).max(0);
        let merges = episodes.last().is_some_and(|ep| {
            ep.event_type == e.event_type && e.t_start_ms - ep.t_end_ms <= EPISODE_GAP_MS
        });
        match episodes.last_mut() {
            Some(ep) if merges => {
                ep.t_end_ms = ep.t_end_ms.max(e.t_end_ms);
                ep.event_count += 1;
                ep.duration_ms += duration;
                ep.max_intensity = ep.max_intensity.max(e.intensity);
                ep.max_confidence = ep.max_confidence.max(e.confidence);
            }
            _ => episodes.push(Episode {
                event_type: e.event_type.clone(),
                t_start_ms: e.t_start_ms,
                t_end_ms: e.t_end_ms,
                event_count: 1,
                duration_ms: duration,
                max_intensity: e.intensity,
                max_confidence: e.confidence,
            }),
        }
    }
    // A lone short event is a click; inside a chain it was absorbed above.
    episodes.retain(|ep| ep.event_count > 1 || ep.duration_ms >= MIN_SINGLE_EVENT_MS);
    episodes
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ev(event_type: &str, start: i64, end: i64) -> EventRow {
        ev_full(event_type, start, end, 0.5, 0.5)
    }

    fn ev_full(event_type: &str, start: i64, end: i64, confidence: f64, intensity: f64) -> EventRow {
        EventRow {
            id: format!("{event_type}-{start}"),
            session_id: "session".into(),
            event_type: event_type.into(),
            t_start_ms: start,
            t_end_ms: end,
            confidence,
            intensity,
            clip_path: String::new(),
            transcript_text: None,
            transcript_status: String::new(),
            transcript_lang: String::new(),
        }
    }

    #[test]
    fn empty_list_has_no_episodes() {
        assert!(build_episodes(&[]).is_empty());
    }

    #[test]
    fn single_long_event_is_its_own_episode() {
        let episodes = build_episodes(&[ev_full("snore", 1_000, 4_000, 0.8, 0.3)]);
        assert_eq!(episodes.len(), 1);
        let ep = &episodes[0];
        assert_eq!(ep.event_type, "snore");
        assert_eq!((ep.t_start_ms, ep.t_end_ms), (1_000, 4_000));
        assert_eq!(ep.event_count, 1);
        assert_eq!(ep.duration_ms, 3_000);
        assert_eq!(ep.max_confidence, 0.8);
        assert_eq!(ep.max_intensity, 0.3);
    }

    #[test]
    fn single_short_event_is_dropped() {
        // 2.9 s: a click, not worth a row.
        assert!(build_episodes(&[ev("speech", 0, 2_999)]).is_empty());
    }

    #[test]
    fn gap_exactly_at_the_limit_merges() {
        let episodes = build_episodes(&[
            ev("snore", 0, 10_000),
            ev("snore", 10_000 + EPISODE_GAP_MS, 10_000 + EPISODE_GAP_MS + 10_000),
        ]);
        assert_eq!(episodes.len(), 1, "a gap of exactly the limit still belongs together");
        assert_eq!(episodes[0].event_count, 2);
    }

    #[test]
    fn gap_over_the_limit_splits() {
        let episodes = build_episodes(&[
            ev("snore", 0, 10_000),
            ev("snore", 10_001 + EPISODE_GAP_MS, 20_001 + EPISODE_GAP_MS),
        ]);
        assert_eq!(episodes.len(), 2);
        assert_eq!(episodes[0].t_end_ms, 10_000);
        assert_eq!(episodes[1].t_start_ms, 10_001 + EPISODE_GAP_MS);
    }

    #[test]
    fn type_change_splits_even_without_a_gap() {
        let episodes = build_episodes(&[
            ev("snore", 0, 4_000),
            ev("speech", 4_000, 8_000),
            ev("snore", 8_000, 12_000),
        ]);
        assert_eq!(episodes.len(), 3);
        assert_eq!(episodes[0].event_type, "snore");
        assert_eq!(episodes[1].event_type, "speech");
        assert_eq!(episodes[2].event_type, "snore");
    }

    #[test]
    fn chain_merges_and_keeps_first_start_last_end_and_maxima() {
        let episodes = build_episodes(&[
            ev_full("snore", 0, 10_000, 0.5, 0.2),
            ev_full("snore", 50_000, 70_000, 0.9, 0.4),
            ev_full("snore", 100_000, 130_000, 0.7, 0.8),
        ]);
        assert_eq!(episodes.len(), 1);
        let ep = &episodes[0];
        assert_eq!((ep.t_start_ms, ep.t_end_ms), (0, 130_000));
        assert_eq!(ep.event_count, 3);
        assert_eq!(ep.duration_ms, 60_000);
        assert_eq!(ep.max_confidence, 0.9);
        assert_eq!(ep.max_intensity, 0.8);
        assert_eq!(ep.span_ms(), 130_000);
    }

    #[test]
    fn short_event_between_long_ones_is_absorbed_not_dropped() {
        let episodes = build_episodes(&[
            ev("speech", 0, 10_000),
            ev("speech", 11_000, 11_500), // 0.5 s in between
            ev("speech", 12_000, 20_000),
        ]);
        assert_eq!(episodes.len(), 1);
        assert_eq!(episodes[0].event_count, 3);
    }

    #[test]
    fn short_single_event_next_to_an_episode_stays_out() {
        let episodes = build_episodes(&[
            ev("snore", 0, 10_000),
            // 10 min later: far outside the limit, and too short on its own.
            ev("snore", 610_000, 611_000),
        ]);
        assert_eq!(episodes.len(), 1);
        assert_eq!(episodes[0].event_count, 1);
    }
}
