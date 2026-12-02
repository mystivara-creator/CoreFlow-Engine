use crate::bridge::ffi::PreloadPrediction;

const MAX_SLOTS: usize = 16;
const TIME_BUCKETS: usize = 4; // 0=night(00-05), 1=morning(06-11), 2=afternoon(12-17), 3=evening(18-23)
const MIN_TRANSITIONS_FOR_PREDICTION: u32 = 3;
const MIN_CONFIDENCE: f64 = 0.45;

/// Fixed-capacity, zero-allocation Time-Bucketed Markov + recency app transition predictor (~3 KB RAM).
/// Learns both time-of-day specific habits (Night/Morning/Afternoon/Evening) and global fallback habits
/// using 64-bit package hashes for bounded kernel page-cache warm-up (`posix_fadvise`).
pub struct AppPreloader {
    hashes: [u64; MAX_SLOTS],
    recency: [u64; MAX_SLOTS],
    transitions: [[u16; MAX_SLOTS]; MAX_SLOTS],
    bucket_transitions: [[[u16; MAX_SLOTS]; MAX_SLOTS]; TIME_BUCKETS],
    last_slot: Option<usize>,
    tick: u64,
}

pub fn new_app_preloader() -> Box<AppPreloader> {
    Box::new(AppPreloader {
        hashes: [0; MAX_SLOTS],
        recency: [0; MAX_SLOTS],
        transitions: [[0; MAX_SLOTS]; MAX_SLOTS],
        bucket_transitions: [[[0; MAX_SLOTS]; MAX_SLOTS]; TIME_BUCKETS],
        last_slot: None,
        tick: 0,
    })
}

impl AppPreloader {
    pub fn reset(&mut self) {
        self.hashes = [0; MAX_SLOTS];
        self.recency = [0; MAX_SLOTS];
        self.transitions = [[0; MAX_SLOTS]; MAX_SLOTS];
        self.bucket_transitions = [[[0; MAX_SLOTS]; MAX_SLOTS]; TIME_BUCKETS];
        self.last_slot = None;
        self.tick = 0;
    }

    fn find_slot(&self, pkg_hash: u64) -> Option<usize> {
        if pkg_hash == 0 {
            return None;
        }
        self.hashes.iter().position(|&h| h == pkg_hash)
    }

    fn intern_slot(&mut self, pkg_hash: u64) -> Option<usize> {
        if pkg_hash == 0 {
            return None;
        }
        if let Some(idx) = self.find_slot(pkg_hash) {
            self.tick = self.tick.saturating_add(1);
            self.recency[idx] = self.tick;
            return Some(idx);
        }
        // Pick an empty slot or evict the least-recently used slot (never evicting last_slot).
        let slot = if let Some(empty) = self.hashes.iter().position(|&h| h == 0) {
            empty
        } else {
            let mut lru_idx = 0usize;
            let mut lru_val = u64::MAX;
            for i in 0..MAX_SLOTS {
                if self.last_slot == Some(i) {
                    continue;
                }
                if self.recency[i] < lru_val {
                    lru_val = self.recency[i];
                    lru_idx = i;
                }
            }
            lru_idx
        };

        // Clear stale transition counts for the evicted slot across global & all time buckets.
        self.hashes[slot] = pkg_hash;
        self.tick = self.tick.saturating_add(1);
        self.recency[slot] = self.tick;
        for i in 0..MAX_SLOTS {
            self.transitions[slot][i] = 0;
            self.transitions[i][slot] = 0;
            for bucket in &mut self.bucket_transitions {
                bucket[slot][i] = 0;
                bucket[i][slot] = 0;
            }
        }
        Some(slot)
    }

    fn record_edge(matrix: &mut [[u16; MAX_SLOTS]; MAX_SLOTS], prev: usize, curr: usize) {
        let cell = &mut matrix[prev][curr];
        *cell = cell.saturating_add(1);
        // Gentle halving decay keeps weights responsive to changing daily habits.
        if *cell >= 32 {
            for count in &mut matrix[prev] {
                *count /= 2;
            }
        }
    }

    pub fn record_launch(&mut self, pkg_hash: u64) {
        let Some(curr) = self.intern_slot(pkg_hash) else {
            return;
        };
        if let Some(prev) = self.last_slot {
            if prev != curr {
                Self::record_edge(&mut self.transitions, prev, curr);
            }
        }
        self.last_slot = Some(curr);
    }

    pub fn record_launch_bucketed(&mut self, pkg_hash: u64, time_bucket: u8) {
        let Some(curr) = self.intern_slot(pkg_hash) else {
            return;
        };
        let b = usize::from(time_bucket) % TIME_BUCKETS;
        if let Some(prev) = self.last_slot {
            if prev != curr {
                Self::record_edge(&mut self.transitions, prev, curr);
                Self::record_edge(&mut self.bucket_transitions[b], prev, curr);
            }
        }
        self.last_slot = Some(curr);
    }

    fn evaluate_row(&self, row: &[u16; MAX_SLOTS], curr: usize) -> PreloadPrediction {
        let mut total: u32 = 0;
        let mut best_idx: usize = 0;
        let mut best_count: u16 = 0;
        for (idx, &count) in row.iter().enumerate() {
            if idx == curr || self.hashes[idx] == 0 {
                continue;
            }
            total += u32::from(count);
            if count > best_count
                || (count == best_count
                    && count > 0
                    && self.recency[idx] > self.recency[best_idx])
            {
                best_count = count;
                best_idx = idx;
            }
        }

        if total < MIN_TRANSITIONS_FOR_PREDICTION || best_count == 0 {
            return PreloadPrediction {
                has_prediction: false,
                target_hash: 0,
                confidence: 0.0,
            };
        }

        let confidence = f64::from(best_count) / f64::from(total);
        if confidence < MIN_CONFIDENCE {
            return PreloadPrediction {
                has_prediction: false,
                target_hash: 0,
                confidence,
            };
        }

        PreloadPrediction {
            has_prediction: true,
            target_hash: self.hashes[best_idx],
            confidence,
        }
    }

    pub fn predict_next(&self, current_pkg_hash: u64) -> PreloadPrediction {
        let Some(curr) = self.find_slot(current_pkg_hash) else {
            return PreloadPrediction {
                has_prediction: false,
                target_hash: 0,
                confidence: 0.0,
            };
        };
        self.evaluate_row(&self.transitions[curr], curr)
    }

    /// Predicts using the current time-of-day bucket first, seamlessly falling back
    /// to global transitions when the current bucket has insufficient observations.
    pub fn predict_next_bucketed(
        &self,
        current_pkg_hash: u64,
        time_bucket: u8,
    ) -> PreloadPrediction {
        let Some(curr) = self.find_slot(current_pkg_hash) else {
            return PreloadPrediction {
                has_prediction: false,
                target_hash: 0,
                confidence: 0.0,
            };
        };
        let b = usize::from(time_bucket) % TIME_BUCKETS;
        let bucket_pred = self.evaluate_row(&self.bucket_transitions[b][curr], curr);
        if bucket_pred.has_prediction {
            return bucket_pred;
        }
        self.evaluate_row(&self.transitions[curr], curr)
    }

    /// Exports the compact 16-slot global + time-bucketed Markov state (CFM2) for atomic persistence.
    pub fn export_state(&self) -> String {
        use std::fmt::Write;
        let mut out = String::with_capacity(1024);
        let _ = writeln!(out, "CFM2 {}", self.tick);
        for i in 0..MAX_SLOTS {
            if self.hashes[i] != 0 {
                let _ = writeln!(out, "S {} {} {}", i, self.hashes[i], self.recency[i]);
            }
        }
        for from in 0..MAX_SLOTS {
            if self.hashes[from] == 0 {
                continue;
            }
            for to in 0..MAX_SLOTS {
                if self.hashes[to] == 0 {
                    continue;
                }
                let cnt = self.transitions[from][to];
                if cnt > 0 {
                    let _ = writeln!(out, "E {} {} {}", from, to, cnt);
                }
                for (b, bucket) in self.bucket_transitions.iter().enumerate() {
                    let bcnt = bucket[from][to];
                    if bcnt > 0 {
                        let _ = writeln!(out, "B {} {} {} {}", b, from, to, bcnt);
                    }
                }
            }
        }
        out
    }

    /// Restores a previously exported Markov state (CFM2 or legacy CFM1). Rejects malformed payloads safely.
    pub fn import_state(&mut self, payload: &str) -> bool {
        let mut lines = payload.lines();
        let Some(header) = lines.next() else {
            return false;
        };
        let mut h_parts = header.split_whitespace();
        let magic = h_parts.next();
        if magic != Some("CFM2") && magic != Some("CFM1") {
            return false;
        }
        let Ok(parsed_tick) = h_parts.next().unwrap_or("0").parse::<u64>() else {
            return false;
        };

        let mut next_hashes = [0u64; MAX_SLOTS];
        let mut next_recency = [0u64; MAX_SLOTS];
        let mut next_trans = [[0u16; MAX_SLOTS]; MAX_SLOTS];
        let mut next_buckets = [[[0u16; MAX_SLOTS]; MAX_SLOTS]; TIME_BUCKETS];

        for line in lines {
            let trimmed = line.trim();
            if trimmed.is_empty() {
                continue;
            }
            let parts: Vec<&str> = trimmed.split_whitespace().collect();
            match parts.as_slice() {
                ["S", idx_s, hash_s, rec_s] => {
                    let (Ok(idx), Ok(hash), Ok(rec)) = (
                        idx_s.parse::<usize>(),
                        hash_s.parse::<u64>(),
                        rec_s.parse::<u64>(),
                    ) else {
                        continue;
                    };
                    if idx < MAX_SLOTS && hash != 0 {
                        next_hashes[idx] = hash;
                        next_recency[idx] = rec;
                    }
                }
                ["E", from_s, to_s, cnt_s] => {
                    let (Ok(from), Ok(to), Ok(cnt)) = (
                        from_s.parse::<usize>(),
                        to_s.parse::<usize>(),
                        cnt_s.parse::<u16>(),
                    ) else {
                        continue;
                    };
                    if from < MAX_SLOTS && to < MAX_SLOTS && from != to {
                        next_trans[from][to] = cnt.min(64);
                    }
                }
                ["B", b_s, from_s, to_s, cnt_s] => {
                    let (Ok(b), Ok(from), Ok(to), Ok(cnt)) = (
                        b_s.parse::<usize>(),
                        from_s.parse::<usize>(),
                        to_s.parse::<usize>(),
                        cnt_s.parse::<u16>(),
                    ) else {
                        continue;
                    };
                    if b < TIME_BUCKETS && from < MAX_SLOTS && to < MAX_SLOTS && from != to {
                        next_buckets[b][from][to] = cnt.min(64);
                    }
                }
                _ => {}
            }
        }

        self.hashes = next_hashes;
        self.recency = next_recency;
        self.transitions = next_trans;
        self.bucket_transitions = next_buckets;
        self.last_slot = None;
        self.tick = parsed_tick;
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn learns_markov_transition_and_respects_confidence_threshold() {
        let mut p = new_app_preloader();
        // Before 3 transitions, prediction stays silent.
        p.record_launch(100);
        p.record_launch(200);
        assert!(!p.predict_next(100).has_prediction);

        // Repeat 100 -> 200 habit 3 times.
        for _ in 0..3 {
            p.record_launch(100);
            p.record_launch(200);
        }
        let pred = p.predict_next(100);
        assert!(pred.has_prediction);
        assert_eq!(pred.target_hash, 200);
        assert!(pred.confidence >= 0.99);
    }

    #[test]
    fn time_bucketed_habits_differentiate_morning_and_evening_with_global_fallback() {
        let mut p = new_app_preloader();
        // Morning (bucket 1): Telegram (100) -> Browser (200)
        for _ in 0..4 {
            p.record_launch_bucketed(100, 1);
            p.record_launch_bucketed(200, 1);
        }
        // Evening (bucket 3): Telegram (100) -> YouTube (300)
        for _ in 0..4 {
            p.record_launch_bucketed(100, 3);
            p.record_launch_bucketed(300, 3);
        }

        let morning = p.predict_next_bucketed(100, 1);
        assert!(morning.has_prediction);
        assert_eq!(morning.target_hash, 200);

        let evening = p.predict_next_bucketed(100, 3);
        assert!(evening.has_prediction);
        assert_eq!(evening.target_hash, 300);

        // Export CFM2 -> import into fresh preloader preserves bucketed predictions!
        let exported = p.export_state();
        assert!(exported.starts_with("CFM2 "));
        let mut restored = new_app_preloader();
        assert!(restored.import_state(&exported));
        assert_eq!(restored.predict_next_bucketed(100, 1).target_hash, 200);
        assert_eq!(restored.predict_next_bucketed(100, 3).target_hash, 300);
    }

    #[test]
    fn lru_eviction_and_decay_stay_bounded_and_panic_free() {
        let mut p = new_app_preloader();
        for i in 1u64..=64 {
            p.record_launch(i);
        }
        // Repeated launches trigger halving decay without overflow.
        for _ in 0..40 {
            p.record_launch(1000);
            p.record_launch(2000);
        }
        let pred = p.predict_next(1000);
        assert!(pred.has_prediction);
        assert_eq!(pred.target_hash, 2000);
    }

    #[test]
    fn export_and_import_preserves_markov_predictions_across_reboot() {
        let mut p = new_app_preloader();
        for _ in 0..4 {
            p.record_launch(111);
            p.record_launch(222);
        }
        let exported = p.export_state();
        let mut restored = new_app_preloader();
        assert!(restored.import_state(&exported));
        let pred = restored.predict_next(111);
        assert!(pred.has_prediction);
        assert_eq!(pred.target_hash, 222);
        assert!(!restored.import_state("INVALID_HEADER"));
    }
}
