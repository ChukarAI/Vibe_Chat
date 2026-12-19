//! Model residency on one device.
//!
//! A weak device cannot keep every model in RAM: it loads a model on
//! request, keeps **one** on-demand model resident at a time (loading
//! another evicts the previous), and unloads it after a configurable
//! idle period. Models the user marked always-ready are exempt — they
//! stay resident, do not count against the one-on-demand slot, and are
//! never idle-unloaded.
//!
//! This tracks residency state only; actually loading/unloading weights
//! is the engine's job, driven by the eviction lists returned here.

use std::collections::BTreeMap;
use std::time::{Duration, Instant};

use crate::proto::GridModelInfo;

/// Default idle time before an on-demand model is unloaded.
pub const DEFAULT_IDLE_UNLOAD_MINUTES: u64 = 10;

#[derive(Debug, Clone)]
struct Resident {
    always_ready: bool,
    last_used: Instant,
}

/// Residency state for one device's models.
#[derive(Debug, Clone)]
pub struct ModelResidency {
    idle_timeout: Duration,
    loaded: BTreeMap<String, Resident>,
}

impl Default for ModelResidency {
    fn default() -> Self {
        Self::new(DEFAULT_IDLE_UNLOAD_MINUTES)
    }
}

impl ModelResidency {
    pub fn new(idle_unload_minutes: u64) -> Self {
        // Saturating: an absurd configured value must not overflow-panic.
        Self::with_timeout(Duration::from_secs(idle_unload_minutes.saturating_mul(60)))
    }

    pub fn with_timeout(idle_timeout: Duration) -> Self {
        ModelResidency {
            idle_timeout,
            loaded: BTreeMap::new(),
        }
    }

    pub fn idle_timeout(&self) -> Duration {
        self.idle_timeout
    }

    pub fn set_idle_timeout(&mut self, idle_timeout: Duration) {
        self.idle_timeout = idle_timeout;
    }

    /// Request that `name` be resident (loading it if needed) as of
    /// `now`. Returns the models evicted to make room — the previous
    /// on-demand model, if any. Always-ready models are never evicted
    /// and never cause an eviction.
    pub fn request_load_at(&mut self, name: &str, always_ready: bool, now: Instant) -> Vec<String> {
        self.loaded.insert(
            name.to_string(),
            Resident {
                always_ready,
                last_used: now,
            },
        );
        if always_ready {
            return Vec::new();
        }
        // Enforce one on-demand model: everything else non-always-ready
        // goes. (In steady state that is at most the previous model; a
        // model just un-pinned from always-ready can make it two.)
        let evicted: Vec<String> = self
            .loaded
            .iter()
            .filter(|(other, r)| other.as_str() != name && !r.always_ready)
            .map(|(other, _)| other.clone())
            .collect();
        for other in &evicted {
            self.loaded.remove(other);
        }
        evicted
    }

    pub fn request_load(&mut self, name: &str, always_ready: bool) -> Vec<String> {
        self.request_load_at(name, always_ready, Instant::now())
    }

    /// Mark a resident model as just used, restarting its idle clock.
    /// Returns whether it was resident.
    pub fn touch_at(&mut self, name: &str, now: Instant) -> bool {
        match self.loaded.get_mut(name) {
            Some(r) => {
                r.last_used = now;
                true
            }
            None => false,
        }
    }

    pub fn touch(&mut self, name: &str) -> bool {
        self.touch_at(name, Instant::now())
    }

    /// Explicitly unload a model. Returns whether it was resident.
    pub fn unload(&mut self, name: &str) -> bool {
        self.loaded.remove(name).is_some()
    }

    pub fn is_loaded(&self, name: &str) -> bool {
        self.loaded.contains_key(name)
    }

    /// All resident model names, sorted.
    pub fn loaded_models(&self) -> Vec<String> {
        self.loaded.keys().cloned().collect()
    }

    /// The resident on-demand (non-always-ready) model, if any.
    pub fn on_demand_model(&self) -> Option<&str> {
        self.loaded
            .iter()
            .find(|(_, r)| !r.always_ready)
            .map(|(name, _)| name.as_str())
    }

    /// Unload on-demand models idle for at least the idle timeout as of
    /// `now`. Returns what was unloaded. Always-ready models are exempt
    /// however long they sit unused.
    pub fn expire_idle_at(&mut self, now: Instant) -> Vec<String> {
        let timeout = self.idle_timeout;
        let expired: Vec<String> = self
            .loaded
            .iter()
            .filter(|(_, r)| {
                // checked_duration_since: `now` before last_used (clock
                // step, synthetic instants in tests) means "not idle",
                // never a panic.
                !r.always_ready
                    && now
                        .checked_duration_since(r.last_used)
                        .is_some_and(|idle| idle >= timeout)
            })
            .map(|(name, _)| name.clone())
            .collect();
        for name in &expired {
            self.loaded.remove(name);
        }
        expired
    }

    pub fn expire_idle(&mut self) -> Vec<String> {
        self.expire_idle_at(Instant::now())
    }

    /// Reflect residency into advertised [`GridModelInfo`]s (e.g. before
    /// sending `Caps`), so peers see accurate `loaded` flags.
    pub fn apply_to(&self, models: &mut [GridModelInfo]) {
        for m in models.iter_mut() {
            m.loaded = self.is_loaded(&m.name);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn t0() -> Instant {
        Instant::now()
    }

    #[test]
    fn one_on_demand_model_at_a_time() {
        let mut r = ModelResidency::new(10);
        let now = t0();
        assert!(r.request_load_at("stt-small", false, now).is_empty());
        assert_eq!(r.on_demand_model(), Some("stt-small"));
        // Loading vision evicts STT: weak device, one slot.
        let evicted = r.request_load_at("vision-2b", false, now);
        assert_eq!(evicted, vec!["stt-small".to_string()]);
        assert!(!r.is_loaded("stt-small"));
        assert!(r.is_loaded("vision-2b"));
        // Re-requesting the resident model evicts nothing.
        assert!(r.request_load_at("vision-2b", false, now).is_empty());
        assert_eq!(r.loaded_models(), vec!["vision-2b".to_string()]);
    }

    #[test]
    fn always_ready_models_are_exempt() {
        let mut r = ModelResidency::new(10);
        let now = t0();
        // Two always-ready models coexist...
        assert!(r.request_load_at("llm-2b", true, now).is_empty());
        assert!(r.request_load_at("tts-small", true, now).is_empty());
        // ...an on-demand load does not evict them...
        assert!(r.request_load_at("stt-small", false, now).is_empty());
        // ...and loading another always-ready model does not evict the
        // on-demand one.
        assert!(r.request_load_at("embed-small", true, now).is_empty());
        assert_eq!(r.on_demand_model(), Some("stt-small"));
        // Next on-demand load evicts only the previous on-demand model.
        let evicted = r.request_load_at("vision-2b", false, now);
        assert_eq!(evicted, vec!["stt-small".to_string()]);
        assert_eq!(
            r.loaded_models(),
            vec![
                "embed-small".to_string(),
                "llm-2b".to_string(),
                "tts-small".to_string(),
                "vision-2b".to_string()
            ]
        );
    }

    #[test]
    fn idle_unload_after_configurable_minutes() {
        let mut r = ModelResidency::new(5);
        let start = t0();
        r.request_load_at("stt-small", false, start);
        r.request_load_at("llm-2b", true, start);
        // Just under the timeout: nothing expires.
        assert!(
            r.expire_idle_at(start + Duration::from_secs(5 * 60 - 1))
                .is_empty()
        );
        // At the timeout the on-demand model goes; always-ready stays
        // however long it idles.
        let expired = r.expire_idle_at(start + Duration::from_secs(5 * 60));
        assert_eq!(expired, vec!["stt-small".to_string()]);
        assert!(r.is_loaded("llm-2b"));
        assert!(
            r.expire_idle_at(start + Duration::from_secs(60 * 60))
                .is_empty()
        );
        assert!(r.is_loaded("llm-2b"));
    }

    #[test]
    fn touch_restarts_idle_clock() {
        let mut r = ModelResidency::with_timeout(Duration::from_secs(60));
        let start = t0();
        r.request_load_at("stt-small", false, start);
        assert!(r.touch_at("stt-small", start + Duration::from_secs(50)));
        assert!(!r.touch_at("not-loaded", start));
        // 100s after load but only 50s after last use: still resident.
        assert!(
            r.expire_idle_at(start + Duration::from_secs(100))
                .is_empty()
        );
        // 61s after last use: expired.
        assert_eq!(
            r.expire_idle_at(start + Duration::from_secs(111)),
            vec!["stt-small".to_string()]
        );
    }

    #[test]
    fn unpinning_always_ready_reclaims_the_on_demand_slot() {
        let mut r = ModelResidency::new(10);
        let now = t0();
        r.request_load_at("llm-2b", true, now);
        r.request_load_at("stt-small", false, now);
        // User turns always-ready off for the LLM and uses it: it takes
        // the single on-demand slot, evicting STT.
        let evicted = r.request_load_at("llm-2b", false, now);
        assert_eq!(evicted, vec!["stt-small".to_string()]);
        assert_eq!(r.on_demand_model(), Some("llm-2b"));
    }

    #[test]
    fn absurd_timeout_and_backwards_clock_do_not_panic() {
        // Overflow-sized idle minutes saturate instead of panicking.
        let mut r = ModelResidency::new(u64::MAX);
        assert_eq!(r.idle_timeout(), Duration::from_secs(u64::MAX));
        let start = t0();
        r.request_load_at("stt-small", false, start + Duration::from_secs(3600));
        // `now` before last_used: nothing expires, no panic.
        assert!(r.expire_idle_at(start).is_empty());
        assert!(r.is_loaded("stt-small"));
    }

    #[test]
    fn apply_to_updates_advertised_loaded_flags() {
        let mut r = ModelResidency::new(10);
        r.request_load("llm-2b", true);
        let mut models = vec![
            GridModelInfo {
                name: "llm-2b".into(),
                task: "llm".into(),
                loaded: false,
                always_ready: true,
            },
            GridModelInfo {
                name: "stt-small".into(),
                task: "stt".into(),
                loaded: true,
                always_ready: false,
            },
        ];
        r.apply_to(&mut models);
        assert!(models[0].loaded);
        assert!(!models[1].loaded);
    }
}
