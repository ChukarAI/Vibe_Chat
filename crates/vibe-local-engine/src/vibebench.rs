//! Vibe Bench: the 15-second speed benchmark measuring Prefill tok/s,
//! Decode tok/s, TTFT ms and Peak RAM MB. All numbers are measured from
//! real inference probes against the loaded engine (llama-server timings
//! or the built-in micro-eval workload) — never synthesized.

use std::time::Instant;

use serde::{Deserialize, Serialize};

/// Locked context window for every benchmark run, all tiers and
/// backends. A run must never inherit the user's model/chat context
/// setting (or the RAM-based auto pick): runs at different ctx are
/// incomparable on the leaderboard. The model is loaded explicitly
/// with this ctx; a model trained on a shorter window is still
/// capped at its trained length by the loader, and the result
/// reports the window actually used, never this constant blindly.
pub const BENCHMARK_CTX_SIZE: u32 = 8192;

/// GPU layer fractions the benchmark Hybrid selector offers.
pub const BENCHMARK_HYBRID_FRACTIONS: [f64; 3] = [0.25, 0.5, 0.75];

/// Draft lengths the Pro speculative selector/sweep offers.
pub const SPECULATIVE_DRAFT_LENGTHS: [u32; 5] = [2, 4, 6, 8, 15];

pub fn validate_speculative_draft_length(n: u32) -> anyhow::Result<u32> {
    anyhow::ensure!(
        SPECULATIVE_DRAFT_LENGTHS.contains(&n),
        "speculative draft length must be 2, 4, 6, 8 or 15, got {n}"
    );
    Ok(n)
}

/// A hybrid benchmark choice must carry one of the selector
/// fractions; anything else (missing, 0, 1, arbitrary) is an
/// error before the engine is touched, never a silent CPU or
/// full-GPU run under a hybrid label.
pub fn validate_benchmark_hybrid_fraction(fraction: Option<f64>) -> anyhow::Result<f64> {
    match fraction {
        Some(f)
            if BENCHMARK_HYBRID_FRACTIONS
                .iter()
                .any(|v| (v - f).abs() < 1e-9) =>
        {
            Ok(f)
        }
        _ => anyhow::bail!("hybrid benchmark requires gpu_offload_fraction 0.25, 0.5 or 0.75"),
    }
}

#[derive(Debug, Clone)]
pub struct ProbeOutcome {
    pub prompt_tokens: u64,
    pub prompt_ms: f64,
    pub predicted_tokens: u64,
    pub predicted_ms: f64,
    pub ttft_ms: Option<f64>,
    pub text: String,
    /// Speculative stats for this probe (llama-server timings);
    /// None when not reported.
    pub draft_tokens: Option<u64>,
    pub draft_accepted: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VibeBenchResult {
    pub model: String,
    pub backend: String,
    pub engine: String,
    pub prefill_tps: f64,
    pub decode_tps: f64,
    pub ttft_ms: f64,
    pub peak_ram_mb: f64,
    pub duration_s: f64,
    pub provenance: String,
    /// Sample sizes behind the rates (validity gate: decode >= 32,
    /// prefill >= 128 tokens, else the run is not submittable).
    #[serde(default)]
    pub decode_tokens: u64,
    #[serde(default)]
    pub prefill_tokens: u64,
    #[serde(default)]
    pub complete: bool,
    /// Context window the loaded model actually ran with (the
    /// locked benchmark `-c`, capped at the trained length).
    /// None when the caller did not capture it — never the model's
    /// trained context length, which is a different number.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ctx_size: Option<u32>,
    /// Measured GPU layer fraction for a hybrid run (offloaded
    /// N/M from the llama-server log). None for CPU/full-GPU/NPU
    /// runs and whenever the fraction was not proven.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_offload_fraction: Option<f64>,
    /// Actual GPU layers offloaded / total (hybrid/GPU runs).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_layers_offloaded: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_layers_total: Option<u32>,
    /// CPU decode threads the run loaded with, when explicitly
    /// chosen (Auto-tune thread stage). None = engine default.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads: Option<u32>,
    /// Speculative decoding run identity + measured acceptance.
    /// speculative=false/absent for plain runs; acceptance counts
    /// only when the server reported them.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub speculative: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_model: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_max: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_backend: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_tokens: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_accepted: Option<u64>,
}

/// Fixed prefill workload (deterministic, reproducible).
pub fn prefill_prompt() -> String {
    prefill_prompt_for(false)
}

fn prefill_prompt_for(small_probe: bool) -> String {
    let sentence =
        "The local inference engine evaluates prompt tokens in parallel before decoding begins. ";
    // Auto-tune probes rank setups, they are not the submitted
    // sustained measurement. Slow hybrid prefill (~6 tok/s on a
    // Mali-G610) spent the whole probe/re-probe budget on the
    // standard prompt and the long decode prompt, so every GPU
    // point was skipped with no measured decode window. The
    // probe prompt is roughly one third the size; the sustained
    // winner still runs the standard workload.
    sentence.repeat(if small_probe { 4 } else { 12 })
}

const DECODE_PROMPT: &str = "Write a detailed technical explanation of how sparse mixture-of-experts language models reduce decode latency on bandwidth-constrained hardware, covering routing, expert parallelism and memory residency.";
const SMALL_PROBE_DECODE_PROMPT: &str = "Explain quantization briefly.";

/// Run the benchmark within `budget_secs` (default 15).
pub fn run<F, S>(
    budget_secs: u64,
    model: &str,
    backend: &str,
    engine: &str,
    probe: F,
    sample_ram: S,
) -> anyhow::Result<VibeBenchResult>
where
    F: FnMut(&str, u32, bool) -> anyhow::Result<ProbeOutcome>,
    S: FnMut() -> Option<f64>,
{
    run_with_workload(
        budget_secs,
        model,
        backend,
        engine,
        false,
        probe,
        sample_ram,
    )
}

/// Benchmark with an optional small Auto-tune probe workload:
/// shorter prefill prompt, 1-token TTFT completion and 16-token
/// decode chunks from a short fixed prompt. A probe always
/// collects its minimum measured decode sample (16 tokens) even
/// when slow prefill consumed the nominal budget; otherwise a
/// slow-but-valid hybrid setup is indistinguishable from a
/// failed one. Standard/sustained runs keep the original
/// workload and minimum sample (128 prefill / 32 decode).
#[allow(clippy::too_many_arguments)]
pub fn run_with_workload<F, S>(
    budget_secs: u64,
    model: &str,
    backend: &str,
    engine: &str,
    small_probe: bool,
    mut probe: F,
    mut sample_ram: S,
) -> anyhow::Result<VibeBenchResult>
where
    F: FnMut(&str, u32, bool) -> anyhow::Result<ProbeOutcome>,
    S: FnMut() -> Option<f64>,
{
    let budget = budget_secs.clamp(5, 240);
    let start = Instant::now();
    let mut peak_ram: f64 = 0.0;
    let sample = |peak: &mut f64, s: &mut S| {
        if let Some(mb) = s() {
            *peak = peak.max(mb);
        }
    };

    // 0) Discarded CPU warmup: prefill is a single-shot first
    // compute after a fresh model load (and, in Auto-tune, after
    // an idle cooldown), while decode is a median of chunks after
    // a discarded warmup chunk. Without this, frequency ramp /
    // threadpool wake / first-touch page faults land entirely in
    // the one prefill sample — measured on the Nothing Phone (2a)
    // as 15.4 tok/s prefill beside a best-in-sweep 11.1 decode at
    // 2 threads, which flipped the Auto-tune winner to 6 threads.
    // One sentence touches every layer once; CPU only, because a
    // hybrid/GPU point's prefill is slow enough that the warmup
    // itself would eat the probe budget (the sweep already runs
    // a discarded shader warmup for those).
    if backend == "cpu" {
        let _ = probe(
            "The local inference engine evaluates prompt tokens in parallel before decoding begins.",
            1,
            false,
        );
    }

    // 1) Prefill probe: long prompt, single generated token.
    let nonce = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let prefill = probe(
        &format!("[run {nonce}] {}", prefill_prompt_for(small_probe)),
        1,
        false,
    )?;
    sample(&mut peak_ram, &mut sample_ram);
    let prefill_tps = prefill.prompt_tokens as f64 / (prefill.prompt_ms / 1000.0);

    // 2) TTFT probe: streaming, time to first content chunk.
    let ttft_probe = probe(
        "Explain quantization in one sentence.",
        if small_probe { 1 } else { 8 },
        true,
    )?;
    sample(&mut peak_ram, &mut sample_ram);
    let ttft_ms = ttft_probe.ttft_ms.unwrap_or(ttft_probe.prompt_ms);

    // 3) Decode probe: hard wall-clock deadline (design section 13.1).
    // Fixed token counts overrun slow phones, so decode runs in small
    // chunks until the deadline; the first chunk is warmup and is
    // discarded, the reported rate is the median chunk rate.
    let deadline = start + std::time::Duration::from_secs(budget);
    let mut decode_tokens = 0u64;
    let mut draft_tokens: Option<u64> = None;
    let mut draft_accepted: Option<u64> = None;
    let mut window_rates: Vec<f64> = Vec::new();
    let mut prompt = if small_probe {
        SMALL_PROBE_DECODE_PROMPT.to_string()
    } else {
        DECODE_PROMPT.to_string()
    };
    let decode_chunk = if small_probe { 16 } else { 32 };
    let minimum_decode_tokens = if small_probe { 16 } else { 32 };
    let mut first = true;
    // Small probes guarantee token completion: slow prefill may
    // already have consumed the budget before decode starts, and
    // stopping there reports decode 0 for a setup that merely
    // needed a few more seconds to measure.
    while Instant::now() < deadline || (small_probe && decode_tokens < minimum_decode_tokens) {
        let out = probe(&prompt, decode_chunk, false)?;
        sample(&mut peak_ram, &mut sample_ram);
        if !first && out.predicted_tokens > 0 && out.predicted_ms > 0.0 {
            decode_tokens += out.predicted_tokens;
            if let (Some(p), Some(a)) = (out.draft_tokens, out.draft_accepted) {
                *draft_tokens.get_or_insert(0) += p;
                *draft_accepted.get_or_insert(0) += a;
            }
            window_rates.push(out.predicted_tokens as f64 / (out.predicted_ms / 1000.0));
        }
        first = false;
        if out.text.is_empty() {
            break;
        }
        if !small_probe {
            prompt = out.text;
        }
        // A single chunk must not be able to blow the budget by much:
        // 32 tokens at even 1 tok/s is bounded, and the loop re-checks
        // the deadline before every chunk.
        if decode_tokens >= minimum_decode_tokens && Instant::now() >= deadline {
            break;
        }
    }
    window_rates.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
    let decode_tps = if window_rates.is_empty() {
        0.0
    } else {
        window_rates[window_rates.len() / 2]
    };
    sample(&mut peak_ram, &mut sample_ram);

    Ok(VibeBenchResult {
        model: model.to_string(),
        backend: backend.to_string(),
        engine: engine.to_string(),
        prefill_tps,
        decode_tps,
        ttft_ms,
        peak_ram_mb: peak_ram,
        duration_s: start.elapsed().as_secs_f64(),
        provenance: "measured".into(),
        decode_tokens,
        prefill_tokens: prefill.prompt_tokens,
        // Submittable only from real inference: a builtin-microeval
        // run is never complete, however many tokens it timed.
        complete: engine != "builtin-microeval"
            && decode_tokens >= minimum_decode_tokens
            && prefill.prompt_tokens >= if small_probe { 48 } else { 128 },
        ctx_size: None,
        gpu_offload_fraction: None,
        gpu_layers_offloaded: None,
        gpu_layers_total: None,
        n_threads: None,
        speculative: false,
        draft_model: None,
        draft_max: None,
        draft_backend: None,
        draft_tokens,
        draft_accepted,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::microeval::MicroEval;

    #[test]
    fn vibebench_builtin_measures_real_work() {
        let micro = MicroEval::default();
        let result = run(
            5,
            "test-model",
            "cpu",
            "builtin-microeval",
            |prompt, n, _stream| {
                let t0 = Instant::now();
                let prompt_tokens = micro.ingest(prompt) as u64;
                let prompt_ms = t0.elapsed().as_secs_f64() * 1000.0;
                let t1 = Instant::now();
                let tokens = micro.generate(prompt, n as usize);
                let predicted_ms = t1.elapsed().as_secs_f64() * 1000.0;
                Ok(ProbeOutcome {
                    prompt_tokens,
                    prompt_ms: prompt_ms.max(0.001),
                    predicted_tokens: tokens.len() as u64,
                    predicted_ms: predicted_ms.max(0.001),
                    ttft_ms: Some(prompt_ms),
                    text: tokens.join(" "),
                    draft_tokens: None,
                    draft_accepted: None,
                })
            },
            || Some(123.0),
        )
        .unwrap();
        assert!(result.prefill_tps > 0.0);
        assert!(result.decode_tps > 0.0);
        assert!(result.ttft_ms > 0.0);
        assert_eq!(result.peak_ram_mb, 123.0);
        assert_eq!(result.provenance, "measured");
        assert!(
            !result.complete,
            "builtin-microeval numbers are never submittable"
        );
        assert!(
            result.duration_s <= 8.0,
            "budget overrun: {}",
            result.duration_s
        );
        assert!(result.duration_s >= 4.0, "should use most of the budget");
    }

    #[test]
    fn hybrid_fraction_selector_values_only() {
        for ok in [0.25, 0.5, 0.75] {
            assert_eq!(validate_benchmark_hybrid_fraction(Some(ok)).unwrap(), ok);
        }
        for bad in [None, Some(0.0), Some(1.0), Some(0.3), Some(f64::NAN)] {
            assert!(validate_benchmark_hybrid_fraction(bad).is_err(), "{bad:?}");
        }
        assert_eq!(BENCHMARK_CTX_SIZE, 8192);
    }

    #[test]
    fn small_probe_uses_shorter_completion_and_guarantees_decode() {
        let mut calls: Vec<(usize, u32)> = Vec::new();
        let result = run_with_workload(
            5,
            "test-model",
            "hybrid",
            "llama-server",
            true,
            |prompt, n, _stream| {
                calls.push((prompt.len(), n));
                if calls.len() == 1 {
                    // Slow hybrid prefill consumes the whole
                    // nominal budget before decode starts.
                    std::thread::sleep(std::time::Duration::from_millis(5_100));
                }
                Ok(ProbeOutcome {
                    prompt_tokens: if calls.len() == 1 { 56 } else { 5 },
                    prompt_ms: 1_000.0,
                    predicted_tokens: u64::from(n),
                    predicted_ms: 1_000.0,
                    ttft_ms: Some(10.0),
                    text: "answer".into(),
                    draft_tokens: None,
                    draft_accepted: None,
                })
            },
            || Some(123.0),
        )
        .unwrap();
        assert!(result.complete);
        assert_eq!(result.decode_tokens, 16);
        assert_eq!(calls[1].1, 1, "TTFT completion is one token");
        assert!(calls[2..].iter().all(|(_, n)| *n == 16));
        assert!(prefill_prompt_for(true).len() < prefill_prompt().len() / 2);
    }

    #[test]
    fn cpu_prefill_gets_discarded_warmup_first() {
        // Single-shot prefill must not absorb frequency ramp /
        // threadpool wake after a fresh load + idle cooldown:
        // a discarded one-sentence probe runs first on CPU, and
        // the measured prefill is the second call. Hybrid keeps
        // measuring prefill first (warmup would eat its budget).
        let mut prompts: Vec<String> = Vec::new();
        let result = run_with_workload(
            5,
            "test-model",
            "cpu",
            "llama-server",
            true,
            |prompt, n, _stream| {
                prompts.push(prompt.to_string());
                Ok(ProbeOutcome {
                    prompt_tokens: 56,
                    prompt_ms: 1_000.0,
                    predicted_tokens: u64::from(n),
                    predicted_ms: 100.0,
                    ttft_ms: Some(10.0),
                    text: "answer".into(),
                    draft_tokens: None,
                    draft_accepted: None,
                })
            },
            || Some(123.0),
        )
        .unwrap();
        assert!(result.complete);
        assert!(
            prompts[0].starts_with("The local inference engine") && !prompts[0].contains("[run "),
            "first call is the discarded warmup: {}",
            prompts[0]
        );
        assert!(
            prompts[1].contains("[run "),
            "second call is the measured prefill: {}",
            prompts[1]
        );
    }

    #[test]
    fn prefill_prompt_is_long() {
        let tokens = crate::microeval::tokenize(&prefill_prompt());
        assert!(
            tokens.len() >= 100,
            "prefill prompt too short: {}",
            tokens.len()
        );
    }
}
