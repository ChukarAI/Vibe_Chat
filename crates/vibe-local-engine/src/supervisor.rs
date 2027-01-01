//! Inference engine supervisor: manages a `llama-server` child process with
//! backend selection (Vulkan / CUDA / CPU), falls back to the deterministic
//! built-in micro-eval engine when the binary is absent, enforces the idle
//! auto-unload timer (default 300s) and the thermal governor. All commands
//! flow through a bounded channel (capacity 16).

use std::collections::VecDeque;
use std::io::{BufRead, BufReader, Read};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::sync::mpsc::{RecvTimeoutError, SyncSender, sync_channel};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use vibe_local_core::gguf::{ModalCapabilities, probe_capabilities};
use vibe_local_core::util;
use vibe_local_sampling::{default_parameters, with_recommended_sampling};
use vibe_local_types::{
    ChatCompletionMessage, ChatCompletionMessageContent, ChatCompletionMessageContentPart,
    ChatCompletionRole,
};

use crate::backend::BackendKind;
use crate::microeval::{
    MicroEval, strip_think, think_text, think_tokens, tokenize, truncate_to_tokens,
};
use crate::thermal::{ThermalGovernor, ThermalState};
use crate::vibebench::{self, ProbeOutcome, VibeBenchResult};

pub const DEFAULT_IDLE_SECS: u64 = 300;

/// Load cancellation, settable from any thread while a load is
/// blocked in the health poll (the engine worker owns the child
/// process, so a queued Unload command cannot interrupt it).
/// Generation-scoped: each load takes a generation number and a
/// cancel targets the generation active at request time, so a
/// cancel can never leak into a later load. One engine per
/// process in the app, so process-wide state is the honest shape.
static LOAD_ACTIVE_GEN: AtomicU64 = AtomicU64::new(0);
static LOAD_CANCELLED_GEN: AtomicU64 = AtomicU64::new(0);

thread_local! {
    /// Generation of the load running on this thread, if any.
    static CURRENT_LOAD_GEN: std::cell::Cell<u64> = const { std::cell::Cell::new(0) };
}

/// Ask the in-flight model load (if any) to abort: the health
/// poll notices within one tick, kills the sidecar child and
/// the load returns [`LOAD_CANCELLED_MSG`]. No-op when idle.
pub fn request_load_cancel() {
    LOAD_CANCELLED_GEN.store(LOAD_ACTIVE_GEN.load(Ordering::SeqCst), Ordering::SeqCst);
}

/// Error text a cancelled load returns; callers match on it to
/// tell a user cancel apart from a real load failure.
pub const LOAD_CANCELLED_MSG: &str = "load cancelled by user";

fn load_cancelled() -> bool {
    let generation = CURRENT_LOAD_GEN.with(|g| g.get());
    generation != 0 && LOAD_CANCELLED_GEN.load(Ordering::SeqCst) == generation
}

fn check_load_cancelled() -> anyhow::Result<()> {
    if load_cancelled() {
        anyhow::bail!(LOAD_CANCELLED_MSG);
    }
    Ok(())
}
/// PID of the loaded sidecar server, for force-kill from any
/// thread. Unload must not queue behind an in-flight generation
/// (the worker is serial and BitNet chat has no total cap, so a
/// queued unload once spun for five minutes — user report
/// 2026-12-14): killing the server breaks the generation's HTTP
/// connection, the chat call errors out, and the queued unload
/// then lands at once. 0 = no sidecar loaded.
static SERVER_PID: AtomicU32 = AtomicU32::new(0);

/// Force-kill the loaded sidecar server now, without taking any
/// lock or queueing on the worker. No-op when nothing is loaded.
/// The worker still owns reaping and clearing the loaded state.
pub fn request_force_kill_server() {
    let pid = SERVER_PID.load(Ordering::SeqCst);
    if pid != 0 {
        kill_pid(pid);
    }
}

#[cfg(unix)]
fn kill_pid(pid: u32) {
    // SAFETY: plain libc call; a stale pid just returns ESRCH.
    unsafe {
        libc::kill(pid as libc::pid_t, libc::SIGKILL);
    }
}
#[cfg(not(unix))]
fn kill_pid(_pid: u32) {}

pub const DEFAULT_INTERNAL_PORT: u16 = 20130;
const COMMAND_CHANNEL_CAPACITY: usize = 16;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct LoadRequest {
    pub path: String,
    /// Requested backend: "" (omitted) = auto, else one of
    /// [`LOAD_BACKENDS`]. Normalized/validated in `load_model`;
    /// the stored loaded request always carries the backend that
    /// actually ran.
    #[serde(default = "default_backend")]
    pub backend: String,
    #[serde(default = "default_ngl")]
    pub ngl: u32,
    /// 0 = auto-size from the GGUF RAM estimates against live VRAM/RAM,
    /// preserving a 512MB safety margin.
    #[serde(default)]
    pub ctx: u32,
    /// Small draft GGUF for native speculative decoding (`--spec-draft-model`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_model_path: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_ngl: Option<i32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_max: Option<u32>,
    /// Draft compute backend (Pro speculative decoding):
    /// "cpu" | "vulkan" (GPU) | "hybrid" (half the draft layers
    /// on GPU) | "hexagon"/"npu" (Snapdragon Hexagon NPU).
    /// None = CPU draft, the historical behaviour. A GPU/hybrid
    /// draft only engages with a GPU main backend and a Hexagon
    /// draft only when Hexagon routing actually engages;
    /// otherwise normalization/routing honestly rewrites it to
    /// "cpu" instead of labelling a CPU draft GPU/NPU.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_backend: Option<String>,
    /// llama.cpp speculative type (`--spec-type`), e.g.
    /// "draft-dflash2" for Liquid DFlash2 drafters. None = let
    /// llama.cpp detect it; load_model_inner also detects a
    /// DFlash2 draft GGUF (architecture "dflash" + selector
    /// tensors / DFlash2 name) and fills this in, because older
    /// detection cannot be relied on for the selector head.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub spec_type: Option<String>,
    /// Benchmark speculative runs set this: a draft that cannot
    /// load is an error, never a silent non-speculative run
    /// under a speculative label. Chat loads leave it false and
    /// fall back to the main model alone with a device_note.
    #[serde(default, skip_serializing_if = "is_false")]
    pub draft_required: bool,
    /// Multimodal projector GGUF for vision models (`--mmproj`). Validated
    /// like the draft model: the file must exist and carry a GGUF header.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mmproj_path: Option<String>,
    /// Load the model in embedding mode (`--embedding`): llama-server then
    /// serves `POST /v1/embeddings` with real model embeddings. The builtin
    /// fallback serves deterministic hash embeddings either way (labeled
    /// `builtin-microeval`), so this flag is a no-op without llama-server.
    #[serde(default, skip_serializing_if = "is_false")]
    pub embedding: bool,
    /// Pooling for embedding loads (`--pooling`): "mean" | "cls" | "last".
    /// None = the model's own pooling (llama-server default). Set only by
    /// the embedding activation (`crate::embedding::load_request`); chat
    /// loads never set it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub pooling: Option<String>,
    /// Which runtime serves this model. `None` (default) = auto-route
    /// from the GGUF (BitNet models to bitnet.cpp, everything else to
    /// llama.cpp — see `crate::bitnet::route_backend`). An explicit
    /// `Bitnet`/`Llama` forces that engine; other kinds are rejected
    /// honestly until their execution is wired.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub backend_kind: Option<BackendKind>,
    /// Prompt batch size (`--batch-size`, 1..=4096). None = llama-server
    /// default. A larger batch uses more memory but speeds up prompt
    /// processing.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_batch: Option<u32>,
    /// Physical (micro) batch size (`--ubatch-size`, 1..=4096). Must not
    /// exceed `n_batch` when both are set. None = llama-server default.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_ubatch: Option<u32>,
    /// CPU threads for decode (`--threads`, 1..=256). None = half
    /// the cores (2..=6), reserving the rest for the UI; an explicit
    /// value is capped at cores-1. See `resolve_threads`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads: Option<u32>,
    /// Lock the model in RAM (`--mlock`). None = llama-server default
    /// (off). Locking can fail on memory-constrained devices; the load
    /// then fails honestly instead of silently paging.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub use_mlock: Option<bool>,
    /// Memory-map the model file (`--no-mmap` when false). None =
    /// llama-server default (mmap on). Disabling mmap loads slower but
    /// avoids mmap failures on some filesystems.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub use_mmap: Option<bool>,
    /// Flash attention (`--flash-attn`): "auto" | "on" | "off".
    /// None = llama-server default.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub flash_attn: Option<String>,
    /// KV cache quantization (`--cache-type-k` / `--cache-type-v`).
    /// None = llama-server default (f16).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cache_type_k: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cache_type_v: Option<String>,
    /// Snapdragon Hexagon NPU use (Settings toggle). None/true = use
    /// the NPU when detected and the quant is supported; false =
    /// always CPU. No Hexagon detected = CPU either way, unchanged.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub use_npu: Option<bool>,
    /// Requested GPU layer fraction for backend "hybrid"
    /// (0 < fraction < 1; benchmark selector offers
    /// 0.25/0.50/0.75). The engine converts it to a partial
    /// `-ngl` from the GGUF block count; the fraction actually
    /// offloaded is reported separately in status from the
    /// llama-server log, never assumed from this request.
    /// None with backend "hybrid" means an explicit partial
    /// `ngl` if one was set, else half the layers.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_offload_fraction: Option<f64>,
}

/// Load backends the engine can actually route. Anything else is a
/// configuration error, never a silent CPU run under the requested
/// label: an unknown string (typo, "opencl", "bitnet" — bitnet is a
/// `backend_kind`, not a load backend) must fail the load honestly.
/// "npu" is the benchmark selector's name for the Hexagon path and
/// normalizes to "hexagon".
pub const LOAD_BACKENDS: &[&str] = &["cpu", "vulkan", "hybrid", "cuda", "metal", "hexagon", "npu"];

/// Normalize a requested load backend: trim + lowercase, map the
/// "npu" alias to "hexagon", reject everything not in
/// [`LOAD_BACKENDS`]. The empty string is the unspecified/auto
/// request (the serde default when the caller omits `backend`):
/// it normalizes to "cpu" as the stored label, but
/// [`LoadRequest::normalized`] keeps it distinct from an explicit
/// "cpu" — auto may still engage the Hexagon NPU per the Settings
/// toggle, explicit cpu never does.
pub fn normalize_backend(raw: &str) -> anyhow::Result<String> {
    let normalized = raw.trim().to_ascii_lowercase();
    match normalized.as_str() {
        "" => Ok("cpu".into()),
        "cpu" | "vulkan" | "hybrid" | "cuda" | "metal" | "hexagon" => Ok(normalized),
        "npu" => Ok("hexagon".into()),
        _ => anyhow::bail!(
            "unknown backend {raw:?}: expected one of cpu|vulkan|hybrid|cuda|metal|hexagon|npu"
        ),
    }
}

/// Cache types llama.cpp accepts for `--cache-type-k` / `--cache-type-v`.
pub const CACHE_TYPES: &[&str] = &["f32", "f16", "bf16", "q8_0", "q4_0", "q4_1", "iq4_nl"];
/// Flash-attention modes llama-server accepts for `--flash-attn`.
pub const FLASH_ATTN_MODES: &[&str] = &["auto", "on", "off"];
/// Pooling modes the embedding activation forwards for `--pooling`.
pub const POOLING_MODES: &[&str] = &["mean", "cls", "last"];

impl LoadRequest {
    /// Rejects out-of-range or unknown advanced parameters with a
    /// field-naming error. Called by `load_model` before anything is
    /// spawned, so every load path (JNI, CLI `/api/load`, prewarm,
    /// Vibe Bench) gets the same check. Absent fields are always valid.
    pub fn validate(&self) -> anyhow::Result<()> {
        normalize_backend(&self.backend)?;
        if let Some(n) = self.draft_max {
            anyhow::ensure!((1..=32).contains(&n), "draft_max must be 1..=32, got {n}");
        }
        if let Some(b) = &self.draft_backend {
            anyhow::ensure!(
                matches!(
                    b.trim().to_ascii_lowercase().as_str(),
                    "cpu" | "vulkan" | "gpu" | "hybrid" | "hexagon" | "npu"
                ),
                "draft_backend must be one of cpu|vulkan|hybrid|hexagon, got {b}"
            );
        }
        if let Some(t) = &self.spec_type {
            anyhow::ensure!(
                matches!(
                    t.trim().to_ascii_lowercase().as_str(),
                    "none"
                        | "draft-simple"
                        | "ngram-simple"
                        | "ngram-map-k"
                        | "ngram-map-k4v"
                        | "ngram-mod"
                        | "ngram-cache"
                        | "draft-eagle3"
                        | "draft-dflash"
                        | "draft-dflash2"
                        | "draft-dspark"
                        | "draft-lilicorr"
                ),
                "spec_type must be a llama.cpp speculative type, got {t}"
            );
        }
        if let Some(fraction) = self.gpu_offload_fraction {
            anyhow::ensure!(
                fraction.is_finite() && fraction > 0.0 && fraction < 1.0,
                "gpu_offload_fraction must be between 0 and 1 (exclusive), got {fraction}"
            );
        }
        if let Some(n) = self.n_batch {
            anyhow::ensure!((1..=4096).contains(&n), "n_batch must be 1..=4096, got {n}");
        }
        if let Some(n) = self.n_ubatch {
            anyhow::ensure!(
                (1..=4096).contains(&n),
                "n_ubatch must be 1..=4096, got {n}"
            );
        }
        if let (Some(batch), Some(ubatch)) = (self.n_batch, self.n_ubatch) {
            anyhow::ensure!(
                ubatch <= batch,
                "n_ubatch ({ubatch}) must not exceed n_batch ({batch})"
            );
        }
        if let Some(n) = self.n_threads {
            anyhow::ensure!((1..=256).contains(&n), "n_threads must be 1..=256, got {n}");
        }
        if let Some(mode) = &self.flash_attn {
            anyhow::ensure!(
                FLASH_ATTN_MODES.contains(&mode.as_str()),
                "flash_attn must be one of auto|on|off, got {mode}"
            );
        }
        for (field, value) in [
            ("cache_type_k", &self.cache_type_k),
            ("cache_type_v", &self.cache_type_v),
        ] {
            if let Some(t) = value {
                anyhow::ensure!(
                    CACHE_TYPES.contains(&t.as_str()),
                    "{field} must be one of f32|f16|bf16|q8_0|q4_0|q4_1|iq4_nl, got {t}"
                );
            }
        }
        if let Some(p) = &self.pooling {
            anyhow::ensure!(
                POOLING_MODES.contains(&p.as_str()),
                "pooling must be one of mean|cls|last, got {p}"
            );
        }
        Ok(())
    }

    /// The request as the engine will actually run it, with the
    /// backend normalized and cross-field honesty applied. The
    /// stored `LoadedModel.req` is always an effective request (or a
    /// fallback's effective request), so status/chat/bench report
    /// what ran, not what was asked for:
    /// - explicit "cpu" never touches the NPU and never offloads
    ///   (main or draft), whatever `use_npu`/`ngl` the caller also
    ///   sent;
    /// - unspecified ("", the omitted-field default) is auto: the
    ///   stored label starts as "cpu", `use_npu`/`ngl` stand, and
    ///   Hexagon routing may still engage the NPU (the stored
    ///   request is then rewritten to "hexagon" — see load_model);
    /// - "vulkan"/"cuda"/"metal" never route to the Hexagon NPU;
    /// - "hexagon"/"npu" is an explicit NPU choice and enables it
    ///   (the Settings toggle only governs the unchosen default).
    pub fn normalized(&self) -> anyhow::Result<LoadRequest> {
        let explicit = self.backend.trim().to_ascii_lowercase();
        let mut req = self.clone();
        req.backend = normalize_backend(&self.backend)?;
        req.spec_type = req
            .spec_type
            .as_deref()
            .map(|t| t.trim().to_ascii_lowercase());
        match explicit.as_str() {
            "" => {}
            "cpu" => {
                req.ngl = 0;
                if req.draft_model_path.is_some() {
                    req.draft_ngl = Some(0);
                }
                req.use_npu = Some(false);
            }
            "hexagon" | "npu" => {
                req.use_npu = Some(true);
            }
            _ => {
                req.use_npu = Some(false);
            }
        }
        // Draft backend resolution. Explicit CPU main model
        // already forced draft_ngl 0 above; a GPU/hybrid draft
        // additionally needs a GPU main backend (the spawned
        // binary/device decides what exists). Hybrid draft ngl
        // is computed at load from the draft GGUF block count;
        // until then draft_ngl stays unset.
        if req.draft_model_path.is_some() {
            let wanted = req
                .draft_backend
                .as_deref()
                .map(|b| b.trim().to_ascii_lowercase())
                .map(|b| match b.as_str() {
                    "gpu" => "vulkan".to_string(),
                    "npu" => "hexagon".to_string(),
                    _ => b,
                });
            let gpu_main = matches!(req.backend.as_str(), "vulkan" | "hybrid" | "cuda" | "metal");
            match wanted.as_deref() {
                Some("vulkan") if gpu_main => {
                    req.draft_backend = Some("vulkan".into());
                    req.draft_ngl = Some(99);
                }
                Some("hybrid") if gpu_main => {
                    req.draft_backend = Some("hybrid".into());
                    req.draft_ngl = None;
                }
                // Hexagon draft: explicit NPU main, or auto main
                // (use_npu not forced off) where routing may still
                // engage HTP0. If routing lands on CPU the draft
                // is downgraded there (see UseCpu branch).
                Some("hexagon") if req.backend == "hexagon" || req.use_npu != Some(false) => {
                    req.draft_backend = Some("hexagon".into());
                    req.draft_ngl = Some(99);
                }
                _ => {
                    req.draft_backend = Some("cpu".into());
                    req.draft_ngl = Some(0);
                }
            }
        }
        Ok(req)
    }

    /// The effective CPU request for an honest fallback (Vulkan /
    /// Hexagon load failed, or no llama-server binary at all):
    /// backend cpu, no offload, no NPU. Stored as-is so status
    /// reports CPU, never the backend that failed to engage.
    pub fn cpu_fallback(&self) -> LoadRequest {
        let mut req = self.clone();
        req.backend = "cpu".into();
        req.ngl = 0;
        if req.draft_model_path.is_some() {
            req.draft_ngl = Some(0);
            req.draft_backend = Some("cpu".into());
        }
        req.use_npu = Some(false);
        req.gpu_offload_fraction = None;
        req
    }

    /// Lenient construction from a JSON object, for the CLI routes that
    /// build a request field-by-field (Vibe Bench, prewarm): absent fields
    /// take the serde defaults and wrong-typed fields fall back to the
    /// default instead of failing the whole request. The strict
    /// `/api/load` path keeps using `serde_json::from_str`, which
    /// rejects wrong types.
    pub fn from_json_value(value: &serde_json::Value) -> LoadRequest {
        LoadRequest {
            path: value["path"].as_str().unwrap_or("").to_string(),
            backend: value["backend"].as_str().unwrap_or("").to_string(),
            ngl: value["ngl"].as_u64().unwrap_or(0) as u32,
            ctx: value["ctx"].as_u64().unwrap_or(0) as u32,
            draft_model_path: value["draft_model_path"].as_str().map(String::from),
            draft_ngl: value["draft_ngl"].as_i64().map(|v| v as i32),
            draft_max: value["draft_max"].as_u64().map(|v| v as u32),
            draft_backend: value["draft_backend"].as_str().map(String::from),
            spec_type: value["spec_type"].as_str().map(String::from),
            draft_required: value["draft_required"].as_bool().unwrap_or(false),
            mmproj_path: value["mmproj_path"].as_str().map(String::from),
            embedding: value["embedding"].as_bool().unwrap_or(false),
            pooling: value["pooling"].as_str().map(String::from),
            backend_kind: serde_json::from_value::<Option<BackendKind>>(
                value["backend_kind"].clone(),
            )
            .unwrap_or(None),
            n_batch: value["n_batch"].as_u64().map(|v| v as u32),
            n_ubatch: value["n_ubatch"].as_u64().map(|v| v as u32),
            n_threads: value["n_threads"].as_u64().map(|v| v as u32),
            use_mlock: value["use_mlock"].as_bool(),
            use_mmap: value["use_mmap"].as_bool(),
            flash_attn: value["flash_attn"].as_str().map(String::from),
            cache_type_k: value["cache_type_k"].as_str().map(String::from),
            cache_type_v: value["cache_type_v"].as_str().map(String::from),
            use_npu: value["use_npu"].as_bool(),
            gpu_offload_fraction: value["gpu_offload_fraction"].as_f64(),
        }
    }
}

fn is_false(v: &bool) -> bool {
    !*v
}

fn default_backend() -> String {
    // Unspecified/auto, distinct from an explicit "cpu" (see
    // LoadRequest::normalized).
    String::new()
}
fn default_ngl() -> u32 {
    0
}

pub const CTX_SAFETY_MARGIN_MB: f64 = 512.0;
pub const DEFAULT_DRAFT_MAX: u32 = 8;

/// Pick the largest GGUF-estimated context window that fits live memory
/// (VRAM when offloading, else free RAM) minus a 512MB safety margin,
/// capped at the model's trained context length.
pub fn auto_context(
    info: &vibe_local_core::gguf::GgufInfo,
    req: &LoadRequest,
    hw: &vibe_local_core::HardwareReport,
) -> u32 {
    let vram = if req.ngl > 0 && req.backend != "cpu" {
        hw.gpus.iter().filter_map(|g| g.vram_mb).max()
    } else {
        None
    };
    let budget_mb = vram.unwrap_or(hw.ram_free_mb) as f64 - CTX_SAFETY_MARGIN_MB;
    let mut estimates: Vec<_> = info.ram.iter().collect();
    estimates.sort_by_key(|r| r.ctx);
    let cap = info.context_length.unwrap_or(u64::MAX);
    let mut chosen: Option<u64> = None;
    for r in &estimates {
        if r.ctx <= cap && r.total_mb <= budget_mb {
            chosen = Some(r.ctx);
        }
    }
    // Nothing fits: fall back to the smallest estimated window (or 2048
    // when the GGUF carries no estimates) rather than inventing capacity.
    let pick = chosen
        .or_else(|| estimates.first().map(|r| r.ctx))
        .unwrap_or(2048);
    pick.min(cap) as u32
}

/// Cap a requested context window at the model's trained length.
/// llama-server silently serves only `n_ctx_train` tokens whatever
/// `-c` says (gpt2: 1024, while the app-wide setting asks 4096), so
/// an uncapped request makes status report a fictional window —
/// the app then budgets history against 4096 and the real 1024
/// window overflows with a raw server error (user screenshot
/// 2026-12-14). Capping here keeps `-c`, status `context_tokens`
/// and the app's budget on the same real number.
pub fn cap_ctx_to_trained(ctx: u32, trained: u64) -> u32 {
    ctx.min(trained.min(u64::from(u32::MAX)) as u32)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChatReply {
    pub text: String,
    pub tokens_generated: u64,
    pub elapsed_secs: f64,
    /// Decode speed only: generated tokens (thinking included)
    /// over decode time — llama-server `timings.predicted_n /
    /// predicted_ms` when reported. Never visible-tokens over
    /// total elapsed: that averaged prefill and the whole
    /// thinking phase into the rate and read 0.4 tok/s for a
    /// reply that decoded at ~7 tok/s (user screenshot
    /// 2026-12-14). Fallback without timings is all generated
    /// tokens over elapsed (still prefill-inclusive, the best
    /// honest number available there).
    pub tok_per_sec: f64,
    /// Exact numerator/denominator behind `tok_per_sec`:
    /// server `predicted_n` / `predicted_ms` when timings were
    /// reported, else generated tokens / elapsed. Recorded so
    /// the rate can be audited against token count and time
    /// (elapsed alone includes prefill, and visible+thinking
    /// whitespace counts need not equal predicted_n), and so
    /// a short burst window is not compared with a long
    /// sustained/throttled one as if they were the same.
    #[serde(default)]
    pub decode_tokens: u64,
    #[serde(default)]
    pub decode_secs: f64,
    /// Prompt tokens for this turn: llama-server's `usage.prompt_tokens`
    /// when it reports one, else the same whitespace-token estimate the
    /// builtin path uses (see [`parse_llama_chat_usage`]).
    #[serde(default)]
    pub prompt_tokens: u64,
    /// Prompt-processing speed in tokens/second from llama-server's
    /// `timings` (`prompt_n` / `prompt_ms`); 0.0 when the server reports
    /// no timings (and always for the builtin fallback, which has no
    /// timed prompt pass — it tokenizes, it does not process a prompt).
    #[serde(default)]
    pub prompt_tok_per_sec: f64,
    /// Prefill amount: prompt tokens actually processed
    /// (`timings.prompt_n`; cached prompt tokens are not
    /// re-processed and do not count). 0 = unknown.
    #[serde(default)]
    pub prefill_tokens: u64,
    /// Prefill time in seconds (`timings.prompt_ms`).
    /// 0.0 = unknown.
    #[serde(default)]
    pub prefill_secs: f64,
    pub backend: String,
    pub engine: String,
    /// Path of the model that produced this reply (captured at inference
    /// time, so callers never need a racy follow-up status query).
    #[serde(default)]
    pub model: String,
    /// Tokens spent thinking, for thinking models: the tokens inside
    /// `<think>...</think>` blocks of the pre-strip reply. 0 when the
    /// model did not think (or the reply has no think block). The
    /// visible reply is `tokens_generated`; the server's completion
    /// count is `tokens_generated + thinking_tokens`.
    #[serde(default)]
    pub thinking_tokens: u64,
    /// True when the server stopped at the token cap
    /// (`finish_reason: "length"`) with partial answer text: the
    /// reply is real but cut off, and the UI says so honestly
    /// instead of presenting it as complete (user screenshot
    /// 2026-12-13). An empty length reply is an error, not this.
    #[serde(default)]
    pub truncated: bool,
    /// True when the caller cancelled a streaming reply mid-flight
    /// (the delta callback returned false): `text` is the partial
    /// reply generated up to the stop, kept honestly instead of
    /// being discarded. It may be empty when the stop landed before
    /// the first visible token. Never set on the non-streaming path.
    #[serde(default)]
    pub cancelled: bool,
    /// Speculative decoding stats from llama-server timings
    /// (`draft_n` proposed / `draft_n_accepted` accepted).
    /// None when the server reported none — never invented.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_tokens: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_accepted: Option<u64>,
    /// CPU decode / batch threads the loaded server actually
    /// spawned with (explicit setting or topology default).
    /// Shown in the Pro details line so a chat-vs-benchmark
    /// speed comparison can see the thread count it ran at —
    /// the 2026-12-17 gap was invisible without it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads_batch: Option<u32>,
    /// Performance cores the worker pool was masked to. Empty =
    /// no mask spawned (homogeneous/unknown topology or more
    /// threads than performance cores) — reported explicitly so
    /// the absence is visible, never silently assumed.
    #[serde(default)]
    pub perf_cores: Vec<u32>,
    /// Actual nice value of the inference child when it can be
    /// read back (Linux/Android `/proc/<pid>/stat`). None =
    /// unknown, never the requested value dressed as measured.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub inference_nice: Option<i32>,
    /// Cores the app UI/render threads were spread across for
    /// this generation: the efficiency cores, while inference
    /// owns the performance cores (see UiAffinityGuard).
    /// Empty = affinity not applied (unknown topology,
    /// homogeneous host, or the OS refused it).
    #[serde(default)]
    pub ui_cores: Vec<u32>,
}

/// Draft proposal/acceptance counts out of a llama-server
/// `timings` object. Field names have moved across llama.cpp
/// versions, so the known spellings are all read; absent or
/// inconsistent (accepted > proposed) means unknown.
pub fn parse_draft_stats(timings: &serde_json::Value) -> (Option<u64>, Option<u64>) {
    let proposed = ["draft_n", "n_draft", "draft_tokens", "speculative_n"]
        .iter()
        .find_map(|k| timings[k].as_u64());
    let accepted = [
        "draft_n_accepted",
        "n_draft_accepted",
        "draft_accepted",
        "speculative_n_accepted",
    ]
    .iter()
    .find_map(|k| timings[k].as_u64());
    match (proposed, accepted) {
        (Some(p), Some(a)) if p > 0 && a <= p => (Some(p), Some(a)),
        _ => (None, None),
    }
}

/// One verify-cost log line for a speculative generation, or
/// None when the server reported no draft stats. Rejected
/// proposals are the wasted verify work: proposed - accepted.
pub fn speculative_cost_log(
    draft_tokens: Option<u64>,
    draft_accepted: Option<u64>,
    decode_tokens: u64,
    decode_secs: f64,
) -> Option<String> {
    let (proposed, accepted) = match (draft_tokens, draft_accepted) {
        (Some(p), Some(a)) if p > 0 && a <= p => (p, a),
        _ => return None,
    };
    Some(format!(
        "[vibe-engine] speculative cost: draft_proposed={proposed} \
         draft_accepted={accepted} draft_rejected={} \
         acceptance_pct={:.1} decode_tokens={decode_tokens} \
         decode_secs={decode_secs:.3}",
        proposed - accepted,
        accepted as f64 * 100.0 / proposed as f64,
    ))
}

/// Streaming delta sink for [`Engine::chat_messages_streaming`]:
/// called with each piece of generated text as it arrives —
/// `(text, thinking)` where `thinking` marks reasoning content
/// (a `reasoning_content` delta, or `<think>...</think>` content
/// when think-stripping is on) that must not be shown as the
/// answer. Returning `false` cancels generation: the engine stops
/// reading the server response (closing it, so the server stops
/// generating) and returns the partial reply with
/// [`ChatReply::cancelled`] set. Called on the engine worker
/// thread; keep it cheap and never call back into the engine.
pub type ChatDeltaCallback = Arc<dyn Fn(&str, bool) -> bool + Send + Sync>;

/// Model-load stage sink for [`Engine::load_with_stages`]: called
/// with `"starting"` (validating / spawning the sidecar),
/// `"loading"` (sidecar spawned, health poll waiting for the
/// weights to become resident) and `"ready"` (health check passed,
/// model usable). Only real transitions are reported — there is
/// no percentage, because the servers expose none. Called on the
/// engine worker thread; never call back into the engine.
pub type LoadStageCallback = Arc<dyn Fn(&str) + Send + Sync>;

fn emit_stage(on_stage: Option<&LoadStageCallback>, stage: &str) {
    if let Some(cb) = on_stage {
        cb(stage);
    }
}

/// Routes streamed content into visible vs thinking deltas when
/// think-stripping is on, so `<think>...</think>` text never
/// flashes into the visible bubble. A tag split across chunks
/// (`<thi` + `nk>...`) is held back until it resolves: a suffix
/// that could still become the tag is buffered, everything before
/// it is emitted at once. With stripping off, content passes
/// through untouched (the tags are part of the visible reply,
/// exactly like the non-streaming path).
struct ThinkRouter {
    strip: bool,
    in_think: bool,
    pending: String,
}

impl ThinkRouter {
    fn new(strip: bool) -> Self {
        Self {
            strip,
            in_think: false,
            pending: String::new(),
        }
    }

    /// Feed one content chunk. Returns false when the sink asked
    /// to cancel; the caller then stops reading the stream.
    fn push(&mut self, chunk: &str, emit: &dyn Fn(&str, bool) -> bool) -> bool {
        if !self.strip {
            return chunk.is_empty() || emit(chunk, false);
        }
        self.pending.push_str(chunk);
        loop {
            let tag = if self.in_think { "</think>" } else { "<think>" };
            if let Some(pos) = self.pending.find(tag) {
                let before: String = self.pending.drain(..pos).collect();
                self.pending.drain(..tag.len());
                if !before.is_empty() && !emit(&before, self.in_think) {
                    return false;
                }
                self.in_think = !self.in_think;
                continue;
            }
            // No full tag: emit everything except a suffix that is
            // a proper prefix of the tag (it may complete in the
            // next chunk).
            let hold = tag_prefix_suffix_len(&self.pending, tag);
            let emit_len = self.pending.len() - hold;
            if emit_len > 0 {
                let out: String = self.pending.drain(..emit_len).collect();
                if !emit(&out, self.in_think) {
                    return false;
                }
            }
            return true;
        }
    }

    /// Flush the held-back suffix at end of stream: it never
    /// became a tag, so it is ordinary text on whichever side of
    /// the think block the stream ended.
    fn finish(&mut self, emit: &dyn Fn(&str, bool) -> bool) -> bool {
        if self.pending.is_empty() {
            return true;
        }
        let out = std::mem::take(&mut self.pending);
        emit(&out, self.in_think)
    }
}

/// Length of the longest suffix of `text` that is a proper prefix
/// of `tag` (0 when none). `tag` is ASCII, so byte suffixes that
/// match are always on a char boundary of `text` when the suffix
/// itself is ASCII — checked anyway.
fn tag_prefix_suffix_len(text: &str, tag: &str) -> usize {
    let max = tag.len().saturating_sub(1).min(text.len());
    (1..=max)
        .rev()
        .find(|&n| text.is_char_boundary(text.len() - n) && text.ends_with(&tag[..n]))
        .unwrap_or(0)
}

/// Everything one streamed `/v1/chat/completions` response carried.
#[derive(Debug)]
struct StreamedChat {
    content: String,
    reasoning: String,
    finish_reason: String,
    usage: Option<serde_json::Value>,
    timings: Option<serde_json::Value>,
    cancelled: bool,
}

/// Read an OpenAI-style SSE chat stream (`data: {...}` lines,
/// terminated by `data: [DONE]`) to completion, forwarding deltas
/// to `on_delta` as they arrive: `delta.reasoning_content` (or
/// `delta.reasoning`) as thinking, `delta.content` through the
/// [`ThinkRouter`]. A sink returning false stops the read at once
/// — dropping the response closes the connection, which is how
/// llama-server learns to stop generating — and the partial text
/// is returned with `cancelled` set instead of an error. A stream
/// that ends without `[DONE]` or a finish reason is an honest
/// error (the server died mid-reply), never a silent partial.
fn read_chat_sse(
    mut reader: impl BufRead,
    strip: bool,
    on_delta: &ChatDeltaCallback,
) -> anyhow::Result<StreamedChat> {
    let mut out = StreamedChat {
        content: String::new(),
        reasoning: String::new(),
        finish_reason: "unknown".to_string(),
        usage: None,
        timings: None,
        cancelled: false,
    };
    let mut router = ThinkRouter::new(strip);
    let mut saw_done = false;
    let mut saw_finish = false;
    // Manual read loop, not `reader.lines()`: on the SDT path the
    // socket carries a 1 s read timeout (mirroring BitNet), so a
    // long prefill surfaces as TimedOut/WouldBlock here. That is
    // the cancel poll: probe the sink with an empty delta, and a
    // false answer (Stop) drops the reader, closing the
    // connection so the server stops generating. Without this,
    // Stop was dead until the first token arrived. A partial
    // line already read stays in `raw_line` across the timeout,
    // so a chunk split by the timeout is not lost.
    let mut raw_line = String::new();
    loop {
        match reader.read_line(&mut raw_line) {
            Ok(0) => break,
            Ok(_) => {}
            Err(e)
                if matches!(
                    e.kind(),
                    std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock
                ) =>
            {
                if !on_delta("", false) {
                    out.cancelled = true;
                    return Ok(out);
                }
                continue;
            }
            Err(e) => return Err(e.into()),
        }
        let line = std::mem::take(&mut raw_line);
        let Some(data) = line.trim().strip_prefix("data:") else {
            continue;
        };
        let data = data.trim();
        if data == "[DONE]" {
            saw_done = true;
            break;
        }
        if data.is_empty() {
            continue;
        }
        let json: serde_json::Value = serde_json::from_str(data)
            .map_err(|e| anyhow::anyhow!("malformed stream chunk from server: {e}"))?;
        if let Some(message) = json["error"]["message"]
            .as_str()
            .or_else(|| json["error"].as_str())
        {
            anyhow::bail!("server stream error: {message}");
        }
        if !json["usage"].is_null() {
            out.usage = Some(json["usage"].clone());
        }
        if !json["timings"].is_null() {
            out.timings = Some(json["timings"].clone());
        }
        let choice = &json["choices"][0];
        if let Some(finish) = choice["finish_reason"].as_str() {
            out.finish_reason = finish.to_string();
            saw_finish = true;
        }
        let delta = &choice["delta"];
        let reasoning = delta["reasoning_content"]
            .as_str()
            .or_else(|| delta["reasoning"].as_str())
            .unwrap_or("");
        if !reasoning.is_empty() {
            out.reasoning.push_str(reasoning);
            if !on_delta(reasoning, true) {
                out.cancelled = true;
                return Ok(out);
            }
        }
        let content = delta["content"].as_str().unwrap_or("");
        if !content.is_empty() {
            out.content.push_str(content);
            if !router.push(content, on_delta.as_ref()) {
                out.cancelled = true;
                return Ok(out);
            }
        }
    }
    if !saw_done && !saw_finish {
        anyhow::bail!("stream ended before the reply completed (server stopped mid-reply)");
    }
    if saw_done && !saw_finish {
        out.finish_reason = "stop".to_string();
    }
    // Held-back partial-tag text is real reply text; flush it so
    // the live bubble ends up matching the final reply.
    if !router.finish(on_delta.as_ref()) {
        out.cancelled = true;
    }
    Ok(out)
}

/// Everything one streamed raw `/completion` response carried
/// (bitnet.cpp): concatenated content deltas plus the final
/// chunk (timings / token counts / stop_type live there).
#[derive(Debug)]
struct StreamedCompletion {
    content: String,
    final_chunk: Option<serde_json::Value>,
    cancelled: bool,
}

/// Read a llama.cpp `/completion` SSE stream: `data: {"content":
/// "<delta>", "stop": false}` chunks, ending with a `stop: true`
/// chunk carrying timings/counts (its content, when present, is
/// the last delta). Deltas go through the [`ThinkRouter`] as they
/// arrive — this is what ends the zero-token "Reading..." hang:
/// the first token reaches the UI after prefill, not after the
/// whole reply. A sink returning false stops the read (closing
/// the connection stops generation) and the partial is returned
/// cancelled. EOF without a stop chunk is an honest error.
fn read_completion_sse(
    mut reader: impl BufRead,
    strip: bool,
    on_delta: &ChatDeltaCallback,
) -> anyhow::Result<StreamedCompletion> {
    let mut out = StreamedCompletion {
        content: String::new(),
        final_chunk: None,
        cancelled: false,
    };
    let mut router = ThinkRouter::new(strip);
    let mut raw_line = String::new();
    loop {
        raw_line.clear();
        match reader.read_line(&mut raw_line) {
            Ok(0) => break,
            Ok(_) => {}
            Err(e)
                if matches!(
                    e.kind(),
                    std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock
                ) =>
            {
                // No chunk within the read timeout — during
                // prefill that is the normal state, and it is
                // exactly when Stop used to be dead (cancel was
                // only polled when a delta arrived). Probe the
                // sink with an empty delta; false = cancelled,
                // dropping the reader closes the connection and
                // stops server generation.
                if !on_delta("", false) {
                    out.cancelled = true;
                    return Ok(out);
                }
                continue;
            }
            Err(e) => return Err(e.into()),
        }
        let line = &raw_line;
        let Some(data) = line.trim().strip_prefix("data:") else {
            continue;
        };
        let data = data.trim();
        if data.is_empty() || data == "[DONE]" {
            continue;
        }
        let json: serde_json::Value = serde_json::from_str(data)
            .map_err(|e| anyhow::anyhow!("malformed stream chunk from server: {e}"))?;
        if let Some(message) = json["error"]["message"]
            .as_str()
            .or_else(|| json["error"].as_str())
        {
            anyhow::bail!("server stream error: {message}");
        }
        let content = json["content"].as_str().unwrap_or("");
        if !content.is_empty() {
            out.content.push_str(content);
            if !router.push(content, on_delta.as_ref()) {
                out.cancelled = true;
                return Ok(out);
            }
        }
        if json["stop"].as_bool() == Some(true) {
            out.final_chunk = Some(json);
            break;
        }
    }
    if out.final_chunk.is_none() {
        anyhow::bail!("stream ended before the reply completed (server stopped mid-reply)");
    }
    if !router.finish(on_delta.as_ref()) {
        out.cancelled = true;
    }
    Ok(out)
}

/// Emit a finished reply as one delta, through the think router
/// so a `<think>` block still lands on the thinking side. For the
/// engines with no streaming shape (builtin fallback):
/// the reply appears when it is done — honest,
/// never fake typing. A cancel answer here cannot un-generate
/// anything, so it is ignored and the reply is not marked
/// cancelled.
fn emit_single_delta(on_delta: Option<&ChatDeltaCallback>, text: &str, strip: bool) {
    if let Some(cb) = on_delta {
        let mut router = ThinkRouter::new(strip);
        let _ = router.push(text, cb.as_ref());
        let _ = router.finish(cb.as_ref());
    }
}

/// Token usage + prompt speed out of a llama-server
/// `/v1/chat/completions` response body.
///
/// llama-server answers non-streaming requests with
/// `usage: {prompt_tokens, completion_tokens, total_tokens}` and
/// `timings: {prompt_n, prompt_ms, predicted_n, predicted_ms, ...}`.
/// Either object may be absent (older servers, error shapes), so both
/// fall back honestly instead of failing the turn: prompt tokens fall
/// back to the whitespace-token estimate of the flattened prompt text,
/// prompt speed falls back to 0.0 (unknown, not zero-measured).
///
/// Time-to-first-token is NOT here: the streaming path could
/// measure it, but nothing records it yet, so the activity log
/// keeps it absent, never 0.
/// (prompt tokens, completion tokens, prompt tok/s, decode
/// tok/s, prefill tokens processed, prefill seconds, decode
/// tokens, decode seconds).
/// Speeds/times are 0 when timings are absent — unknown,
/// never fabricated.
fn parse_llama_chat_usage(
    json: &serde_json::Value,
    prompt_text: &str,
) -> (u64, u64, f64, f64, u64, f64, u64, f64) {
    let completion = json["usage"]["completion_tokens"].as_u64().unwrap_or(0);
    let prompt = json["usage"]["prompt_tokens"]
        .as_u64()
        .unwrap_or_else(|| tokenize(prompt_text).len() as u64);
    let (prefill_tokens, prefill_secs, prompt_speed) = timing_rate(
        json["timings"]["prompt_n"].as_u64(),
        json["timings"]["prompt_ms"].as_f64(),
    );
    let (decode_tokens, decode_secs, decode_speed) = timing_rate(
        json["timings"]["predicted_n"].as_u64(),
        json["timings"]["predicted_ms"].as_f64(),
    );
    (
        prompt,
        completion,
        prompt_speed,
        decode_speed,
        prefill_tokens,
        prefill_secs,
        decode_tokens,
        decode_secs,
    )
}

/// One `timings` pair as (tokens, seconds, tokens/second);
/// any missing or non-positive half makes all three 0 —
/// unknown, not a fabricated measurement.
fn timing_rate(n: Option<u64>, ms: Option<f64>) -> (u64, f64, f64) {
    match (n, ms) {
        (Some(n), Some(ms)) if n > 0 && ms > 0.0 => (n, ms / 1000.0, n as f64 / (ms / 1000.0)),
        _ => (0, 0.0, 0.0),
    }
}

/// The builtin fallback's prompt text: `System: ...` + user turns,
/// the same flatten the Vibe-Link server's `extract_prompt` uses, so
/// the token estimate matches the server's `usage.prompt_tokens` for
/// builtin replies.
fn flatten_prompt_text(messages: &[ChatMessage]) -> String {
    let mut parts = Vec::new();
    for m in messages {
        if m.role == "system" {
            parts.push(format!("System: {}", m.content));
        } else if m.role == "user" {
            parts.push(m.content.clone());
        }
    }
    parts.join("\n")
}

/// OpenAI-style chat message, passed through to llama-server unflattened.
///
/// `content` may arrive either as a plain string or as a multimodal
/// content-part array (`[{"type":"text","text":...},{"type":"image_url",
/// ...}]`). The array form is preserved verbatim in `content_parts` and
/// re-serialized as the message `content`, so llama-server receives the
/// multimodal payload intact; `content` then holds the concatenated
/// text parts, which is what the builtin fallback (and token accounting)
/// consumes. Images never reach the builtin — it is a text-only engine
/// and stays labeled `builtin-microeval`.
#[derive(Debug, Clone)]
pub struct ChatMessage {
    pub role: String,
    pub content: String,
    /// Raw OpenAI content-part array when the message arrived in
    /// multimodal form; `None` for plain-string messages.
    pub content_parts: Option<serde_json::Value>,
}

impl ChatMessage {
    /// Plain-text message constructor.
    pub fn text(role: &str, content: &str) -> Self {
        ChatMessage {
            role: role.to_string(),
            content: content.to_string(),
            content_parts: None,
        }
    }

    /// Parse one OpenAI message object (`{"role": ..., "content": ...}`),
    /// accepting string or content-part-array content. Returns `None`
    /// when the role is missing.
    pub fn from_openai(value: &serde_json::Value) -> Option<Self> {
        let role = value["role"].as_str()?.to_string();
        Some(match &value["content"] {
            serde_json::Value::String(s) => ChatMessage {
                role,
                content: s.clone(),
                content_parts: None,
            },
            parts @ serde_json::Value::Array(_) => ChatMessage {
                role,
                content: extract_content_text(parts),
                content_parts: Some(parts.clone()),
            },
            _ => ChatMessage {
                role,
                content: String::new(),
                content_parts: None,
            },
        })
    }

    /// Convert to the canonical `vibe-local-types` message. Returns `None`
    /// when the message does not map onto the canonical types: an unknown
    /// role, or content parts the union cannot represent. The union form
    /// (`ChatCompletionMessageContentPart`) is what makes this possible for
    /// single-modality parts — the old intersection form could not parse
    /// a text-only part at all.
    pub fn to_canonical(&self) -> Option<ChatCompletionMessage> {
        let role = match self.role.as_str() {
            "system" => ChatCompletionRole::System,
            "assistant" => ChatCompletionRole::Assistant,
            "user" => ChatCompletionRole::User,
            "tool" => ChatCompletionRole::Tool,
            _ => return None,
        };
        let content = match &self.content_parts {
            Some(parts) => {
                let parts: Vec<ChatCompletionMessageContentPart> =
                    serde_json::from_value(parts.clone()).ok()?;
                ChatCompletionMessageContent::Parts(parts)
            }
            None => ChatCompletionMessageContent::Text(self.content.clone()),
        };
        Some(ChatCompletionMessage {
            content: Some(content),
            role,
            r#type: None,
            output: None,
            tool_call_id: None,
        })
    }

    /// The wire JSON for this message in a `/v1/chat/completions` body:
    /// `{"role": ..., "content": ...}`, role first, exactly as before.
    /// The content goes through the canonical type and is used only when
    /// it round-trips exactly — a part carrying fields of more than one
    /// modality parses as the variant its `type` selects and the other
    /// fields would be dropped, so such a message falls back to the
    /// verbatim serialization and still reaches the server intact.
    pub fn to_wire_value(&self) -> serde_json::Value {
        if let Some(canonical) = self.to_canonical()
            && let Some(content) = &canonical.content
            && let Ok(round_tripped) = serde_json::to_value(content)
        {
            let original = match &self.content_parts {
                Some(parts) => parts.clone(),
                None => serde_json::Value::String(self.content.clone()),
            };
            if round_tripped == original {
                return serde_json::json!({"role": self.role, "content": round_tripped});
            }
        }
        serde_json::to_value(self)
            .unwrap_or_else(|_| serde_json::json!({"role": self.role, "content": self.content}))
    }
}

/// Base of the short SDT system turn when no profile rides.
/// No connector/profile-photo/tool machinery, but a bare "Hi"
/// with no system at all left the degraded quant to
/// free-associate into long math think on device.
pub const SDT_SYSTEM_BASE: &str =
    "You are a friendly everyday assistant. Answer directly and briefly.";
/// Locks appended to every SDT system turn: think stays off
/// and inline emoji are welcome, not suppressed (dropping
/// the profile and every emoji word made Everyday Help not
/// apply on SDT and replies come back flat, 2026-12-28).
pub const SDT_SYSTEM_LOCK: &str = "Do not think aloud. Emoji welcome when fitting.";
/// The default short system turn SDT chat carries. Mirrors
/// `SDT_SYSTEM_PROMPT` in the app (core/SdtChat.kt).
pub const SDT_SYSTEM_PROMPT: &str = "You are a friendly everyday assistant. Answer directly and briefly. \
     Do not think aloud. Emoji welcome when fitting.";
/// Hard cap on the profile paragraph inside the SDT system
/// turn, in characters. Everyday Help's prompt is 175.
pub const SDT_MAX_PROFILE_CHARS: usize = 200;
/// Hard cap on the whole SDT system turn, in characters
/// (profile paragraph + lock + the app's one-line reaction
/// invite when it rides).
pub const SDT_MAX_SYSTEM_CHARS: usize = 340;

/// Cap `text` at `max` chars, preferring the last sentence
/// end inside the cap over a mid-sentence cut.
fn cap_at_sentence(text: &str, max: usize) -> String {
    if text.chars().count() <= max {
        return text.to_string();
    }
    let cut: String = text.chars().take(max).collect();
    match cut.rfind(". ") {
        Some(end) if cut[..end].chars().count() >= 80 => cut[..=end].to_string(),
        _ => cut.trim_end().to_string(),
    }
}

/// The SDT system turn for a raw profile prompt: its first
/// paragraph only, capped, plus the lock. No profile means
/// the everyday default. Idempotent: a system turn already
/// carrying the lock (built by the app, possibly with its
/// one-line reaction invite) passes through capped, never
/// re-locked. Mirrors `sdtSystemPrompt` in the app.
fn sdt_system_prompt(raw: Option<&str>) -> String {
    let raw = raw.unwrap_or_default().trim();
    let collapsed = raw.split_whitespace().collect::<Vec<_>>().join(" ");
    if collapsed.contains("Do not think aloud") {
        return cap_at_sentence(&collapsed, SDT_MAX_SYSTEM_CHARS);
    }
    let first_paragraph = raw
        .split("\n\n")
        .next()
        .unwrap_or_default()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");
    let base = if first_paragraph.is_empty() {
        SDT_SYSTEM_BASE.to_string()
    } else {
        cap_at_sentence(&first_paragraph, SDT_MAX_PROFILE_CHARS)
    };
    format!("{base} {SDT_SYSTEM_LOCK}")
}

/// The minimal SDT chat payload: the short system turn above
/// (profile first paragraph + locks) plus user and assistant
/// turns only (tool and agent machinery never rides), at most the
/// most recent `SDT_MAX_TURNS`, hard-capped in total and per
/// turn. Mirrors `sdtChatTurns` in the app (core/SdtChat.kt);
/// enforced here too so no client can re-inflate the prompt
/// that once held the phone in empty Thinking for 300 s. The
/// newest turn is budgeted first so the question always
/// survives; a truncated user turn keeps its tail, a truncated
/// assistant turn its head, and stored thinking is stripped.
/// Consecutive same-role turns merge for the chat template.
fn sdt_chat_messages(messages: &[ChatMessage]) -> Vec<ChatMessage> {
    // The incoming system turn is the assistant profile (the
    // app sends nothing else there on this path); only its
    // first paragraph rides, capped, with the locks.
    let system_prompt = sdt_system_prompt(
        messages
            .iter()
            .find(|m| m.role == "system")
            .map(|m| m.content.as_str()),
    );
    let recent: Vec<ChatMessage> = messages
        .iter()
        .filter(|m| m.role == "user" || m.role == "assistant")
        .map(|m| {
            let text = if m.role == "assistant" {
                strip_think(&m.content)
            } else {
                m.content.trim().to_string()
            };
            ChatMessage::text(&m.role, text.trim())
        })
        .filter(|m| !m.content.is_empty())
        .collect();
    let recent = &recent[recent.len().saturating_sub(crate::bitnet::SDT_MAX_TURNS)..];
    if recent.is_empty() {
        return Vec::new();
    }
    // Reserve room for merge separators so the hard cap holds
    // for the merged payload too.
    // System turn and the /no_think suffix ride inside the
    // same hard cap.
    let mut remaining = crate::bitnet::SDT_MAX_PROMPT_CHARS
        - 2 * (crate::bitnet::SDT_MAX_TURNS - 1)
        - system_prompt.chars().count()
        - "\n/no_think".chars().count();
    let mut kept: VecDeque<ChatMessage> = VecDeque::new();
    for (index, turn) in recent.iter().enumerate().rev() {
        if remaining == 0 {
            break;
        }
        let mut allowance = crate::bitnet::SDT_MAX_TURN_CHARS.min(remaining);
        if index == recent.len() - 1 && turn.role == "user" {
            allowance = allowance.saturating_sub("\n/no_think".chars().count());
        }
        let chars = turn.content.chars().count();
        // An older turn that would arrive as a tiny fragment is
        // dropped whole; the newest always rides.
        if index != recent.len() - 1 && allowance < 80 && chars > allowance {
            continue;
        }
        let content: String = if chars <= allowance {
            turn.content.clone()
        } else if turn.role == "user" {
            turn.content
                .chars()
                .skip(chars - allowance)
                .collect::<String>()
                .trim()
                .to_string()
        } else {
            turn.content
                .chars()
                .take(allowance)
                .collect::<String>()
                .trim()
                .to_string()
        };
        if content.is_empty() {
            continue;
        }
        remaining -= content.chars().count();
        kept.push_front(ChatMessage::text(&turn.role, &content));
    }
    let mut merged: Vec<ChatMessage> = Vec::new();
    for turn in kept {
        match merged.last_mut() {
            Some(last) if last.role == turn.role => {
                last.content.push_str("\n\n");
                last.content.push_str(&turn.content);
            }
            _ => merged.push(turn),
        }
    }
    // Qwen3 soft switch on the newest user turn, beside
    // enable_thinking=false and reasoning budget 0: templates
    // or forks that ignore the kwarg still see /no_think.
    if let Some(last) = merged.iter_mut().rev().find(|m| m.role == "user")
        && !last.content.contains("/no_think")
    {
        last.content.push_str("\n/no_think");
    }
    let mut out = vec![ChatMessage::text("system", &system_prompt)];
    out.extend(merged);
    out
}

/// Concatenate the text of OpenAI content parts: every
/// `{"type":"text","text":...}` part contributes its text (parts without
/// a `type` but with a string `text` field count too); image and other
/// parts contribute nothing. Never panics on malformed parts.
pub fn extract_content_text(parts: &serde_json::Value) -> String {
    let Some(arr) = parts.as_array() else {
        return String::new();
    };
    let mut out = Vec::new();
    for part in arr {
        if let Some(text) = part["text"].as_str()
            && !text.is_empty()
        {
            out.push(text.to_string());
        }
    }
    out.join("\n")
}

impl serde::Serialize for ChatMessage {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeStruct;
        let mut st = serializer.serialize_struct("ChatMessage", 2)?;
        st.serialize_field("role", &self.role)?;
        match &self.content_parts {
            Some(parts) => st.serialize_field("content", parts)?,
            None => st.serialize_field("content", &self.content)?,
        }
        st.end()
    }
}

impl<'de> serde::Deserialize<'de> for ChatMessage {
    fn deserialize<D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        #[derive(serde::Deserialize)]
        struct Wire {
            role: String,
            #[serde(default)]
            content: Option<serde_json::Value>,
        }
        let wire = Wire::deserialize(deserializer)?;
        Ok(match &wire.content {
            Some(parts @ serde_json::Value::Array(_)) => ChatMessage {
                role: wire.role,
                content: extract_content_text(parts),
                content_parts: Some(parts.clone()),
            },
            Some(serde_json::Value::String(s)) => ChatMessage {
                role: wire.role,
                content: s.clone(),
                content_parts: None,
            },
            _ => ChatMessage {
                role: wire.role,
                content: String::new(),
                content_parts: None,
            },
        })
    }
}

/// Sampling controls for one chat generation.
///
/// Every field is optional: absent means "the canonical default", resolved
/// at request time by [`SamplingParams::resolve_for_model`] against
/// `vibe-local-sampling` (temperature 0.7, top_p 0.8, top_k 20,
/// repeat_penalty 1.12 — the reference's verified built-in assistant
/// parameters). Min P and the two OpenAI-style penalties stay unset unless
/// explicitly set: the canonical default leaves them unset. The Kotlin
/// `GenerationSettings` object serializes to the same field names
/// (`temperature`, `top_p`, `top_k`, `min_p`, `repeat_penalty`,
/// `presence_penalty`, `frequency_penalty`, `seed`), and its preset already
/// sends the verified defaults explicitly, so explicit values always win
/// over the resolution below.
///
/// `max_tokens` is deliberately NOT part of this struct: it already
/// travels as its own parameter on `chat_messages` / `EngineCommand::Chat`
/// (and the thermal governor halves it under throttle), so it stays the
/// single source of truth there.
///
/// The builtin-microeval fallback ignores these fields — it is a
/// deterministic template engine and cannot sample. It does honour
/// `max_tokens` (its reply is truncated to the token cap). Sampling is
/// only ever forwarded to a real llama-server.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
pub struct SamplingParams {
    /// 0.0..=2.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub temperature: Option<f64>,
    /// 0.0 < top_p <= 1.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub top_p: Option<f64>,
    /// 0..=1000 (0 = disabled, per llama.cpp).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub top_k: Option<i64>,
    /// 0.0..=1.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub min_p: Option<f64>,
    /// 0.0..=2.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub repeat_penalty: Option<f64>,
    /// -2.0..=2.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub presence_penalty: Option<f64>,
    /// -2.0..=2.0.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub frequency_penalty: Option<f64>,
    /// -1 = random, otherwise 0..=u32::MAX.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub seed: Option<i64>,
    /// The model's own thinking level: an effort value
    /// ("minimal"/"low"/"medium"/"high"/"xhigh"/"max"), the
    /// full LFM3 set ("off" plus those, budget-realised via
    /// `reasoning_budget_tokens` — its template only reads the
    /// `enable_thinking` switch), or "off"/"on" for switch-only
    /// templates. Absent = model declares none.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reasoning_effort: Option<String>,
    /// llama-server reasoning token cap for budget-realised
    /// levels. Absent = no cap sent.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reasoning_budget_tokens: Option<i64>,
}

impl SamplingParams {
    /// Validate every set field against the ranges llama-server accepts.
    /// Rejects out-of-range / non-finite values with a field-naming error;
    /// absent fields are never an error. (A range check on f64 already
    /// rejects NaN and infinities: neither is contained in any range.)
    pub fn validate(&self) -> anyhow::Result<()> {
        if let Some(t) = self.temperature {
            anyhow::ensure!(
                (0.0..=2.0).contains(&t),
                "temperature {t} is out of range (0.0..=2.0)"
            );
        }
        if let Some(p) = self.top_p {
            anyhow::ensure!(
                p > 0.0 && p <= 1.0,
                "top_p {p} is out of range (0.0 < top_p <= 1.0)"
            );
        }
        if let Some(k) = self.top_k {
            anyhow::ensure!(
                (0..=1000).contains(&k),
                "top_k {k} is out of range (0..=1000)"
            );
        }
        if let Some(p) = self.min_p {
            anyhow::ensure!(
                (0.0..=1.0).contains(&p),
                "min_p {p} is out of range (0.0..=1.0)"
            );
        }
        if let Some(p) = self.repeat_penalty {
            anyhow::ensure!(
                (0.0..=2.0).contains(&p),
                "repeat_penalty {p} is out of range (0.0..=2.0)"
            );
        }
        if let Some(p) = self.presence_penalty {
            anyhow::ensure!(
                (-2.0..=2.0).contains(&p),
                "presence_penalty {p} is out of range (-2.0..=2.0)"
            );
        }
        if let Some(p) = self.frequency_penalty {
            anyhow::ensure!(
                (-2.0..=2.0).contains(&p),
                "frequency_penalty {p} is out of range (-2.0..=2.0)"
            );
        }
        if let Some(e) = &self.reasoning_effort {
            anyhow::ensure!(
                matches!(
                    e.as_str(),
                    "off" | "on" | "none" | "minimal" | "low" | "medium" | "high" | "xhigh" | "max"
                ),
                "reasoning_effort {e} is not a known thinking level"
            );
        }
        if let Some(b) = self.reasoning_budget_tokens {
            anyhow::ensure!(
                (0..=32768).contains(&b),
                "reasoning_budget_tokens {b} is out of range (0..=32768)"
            );
        }
        if let Some(s) = self.seed {
            anyhow::ensure!(
                s == -1 || (0..=i64::from(u32::MAX)).contains(&s),
                "seed {s} is out of range (-1 = random, otherwise 0..=4294967295)"
            );
        }
        Ok(())
    }

    /// Parse from a JSON object (extra keys, e.g. `max_tokens`, are
    /// ignored) and validate. An empty/blank string is the default.
    pub fn from_json_str(raw: &str) -> anyhow::Result<Self> {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Ok(Self::default());
        }
        let params: Self = serde_json::from_str(trimmed)
            .map_err(|e| anyhow::anyhow!("invalid sampling JSON: {e}"))?;
        params.validate()?;
        Ok(params)
    }

    /// Parse from an already-decoded JSON value (a request body: extra
    /// keys are ignored) and validate.
    pub fn from_json_value(value: &serde_json::Value) -> anyhow::Result<Self> {
        let params: Self = serde_json::from_value(value.clone())
            .map_err(|e| anyhow::anyhow!("invalid sampling fields: {e}"))?;
        params.validate()?;
        Ok(params)
    }

    /// Whether the caller tuned sampling themselves, in the canonical
    /// `has_custom_sampling` sense: any knob off its canonical default,
    /// or any value at all for a knob the default leaves unset (Min P,
    /// the two OpenAI-style penalties). An explicitly-set value that
    /// equals the default does NOT count — so the Kotlin preset, which
    /// sends the verified defaults explicitly, still lets the Gemma 4
    /// QAT overlay apply.
    pub fn has_custom_sampling(&self) -> bool {
        if self.min_p.is_some()
            || self.presence_penalty.is_some()
            || self.frequency_penalty.is_some()
        {
            return true;
        }
        for (key, value) in default_parameters() {
            let Some(n) = value.as_f64() else {
                continue;
            };
            let off_default = match key {
                "temperature" => self.temperature.is_some_and(|v| v != n),
                "top_k" => self.top_k.is_some_and(|v| v as f64 != n),
                "top_p" => self.top_p.is_some_and(|v| v != n),
                "repeat_penalty" => self.repeat_penalty.is_some_and(|v| v != n),
                _ => false,
            };
            if off_default {
                return true;
            }
        }
        false
    }

    /// Resolve absent fields against the canonical defaults
    /// (`vibe-local-sampling`: temperature 0.7, top_k 20, top_p 0.8,
    /// repeat_penalty 1.12), then layer the Gemma 4 QAT recommended
    /// sampler for matching models when the caller did not tune sampling
    /// themselves. Explicit fields always win. Min P and the two
    /// OpenAI-style penalties stay unset unless explicitly set — the
    /// canonical default leaves them unset. The overlay goes through the
    /// canonical `with_recommended_sampling`, so its exact semantics
    /// (including the integer `1` temperature) apply.
    pub fn resolve_for_model(&self, model_id: &str) -> Self {
        let mut resolved = self.clone();
        for (key, value) in default_parameters() {
            let Some(n) = value.as_f64() else {
                continue;
            };
            match key {
                "temperature" if resolved.temperature.is_none() => {
                    resolved.temperature = Some(n);
                }
                "top_k" if resolved.top_k.is_none() => resolved.top_k = Some(n as i64),
                "top_p" if resolved.top_p.is_none() => resolved.top_p = Some(n),
                "repeat_penalty" if resolved.repeat_penalty.is_none() => {
                    resolved.repeat_penalty = Some(n);
                }
                _ => {}
            }
        }
        let user_overridden = self.has_custom_sampling();
        let bag = serde_json::to_value(&resolved).unwrap_or(serde_json::json!({}));
        if let Ok(overlaid) =
            with_recommended_sampling(Some(model_id.to_string()), bag, user_overridden)
            && let Ok(back) = Self::from_json_value(&overlaid)
        {
            return back;
        }
        resolved
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EngineStatus {
    pub loaded_model: Option<String>,
    pub backend: String,
    pub engine: String,
    pub idle_timeout_secs: u64,
    pub thermal_celsius: Option<f64>,
    pub thermal_state: ThermalState,
    pub internal_port: u16,
    /// PID of the `llama-server` child process when a model is
    /// loaded (None for the builtin-microeval fallback, which runs
    /// in-process). Lets the app read the child's own
    /// `/proc/<pid>/stat` for honest Vibe Local CPU usage —
    /// system-wide `/proc/stat` is SELinux-denied to apps.
    #[serde(default)]
    pub server_pid: Option<u32>,
    /// A multimodal projector (`mmproj_path`) is loaded with the model.
    #[serde(default, alias = "mmproj_loaded")]
    pub has_vision: bool,
    /// The loaded model's projector has an audio encoder
    /// (probed from GGUF metadata): voice input can go to the
    /// model itself instead of an external recogniser.
    #[serde(default)]
    pub has_audio: bool,
    /// Omni-style model with vision: video attachments can be
    /// sent (as ordered frames) instead of blocked.
    #[serde(default)]
    pub has_video: bool,
    /// The model was loaded with the `embedding` flag (`--embedding`).
    #[serde(default, alias = "embedding")]
    pub has_embeddings: bool,
    /// Context window the loaded model runs with, in tokens
    /// (`--ctx-size` passed to llama-server; auto-picked at load from
    /// the GGUF estimates and free memory when the request asked for
    /// 0). None when no model is loaded. This is the limit the
    /// context-usage bar in the chat more menu measures against.
    #[serde(default)]
    pub context_tokens: Option<u32>,
    /// Compute device the loaded model actually runs on: "HTP0"
    /// (Snapdragon Hexagon NPU), "Vulkan" (engagement proven from
    /// the server log), "CUDA0"/"MTL0" likewise, or "CPU". None
    /// when no model is loaded. `backend` mirrors this device.
    #[serde(default)]
    pub device: Option<String>,
    /// Why the NPU was not used although Hexagon hardware was
    /// detected (unsupported quant, libs not packaged, toggle off,
    /// NPU load failure). None = no Hexagon or NPU in use. Shown in
    /// Settings/System Monitor so fallback is never silent.
    #[serde(default)]
    pub device_note: Option<String>,
    /// Fraction of layers actually offloaded to the GPU, from
    /// llama-server's `offloaded N/M layers to GPU` log line.
    /// Hybrid runs report the measured N/M (which can differ
    /// slightly from the requested fraction after rounding to
    /// whole layers); full GPU offload reports 1.0 when proven.
    /// None when no GPU offload was proven — never guessed.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_offload_fraction: Option<f64>,
    /// Actual layers offloaded / total layers from the same
    /// log line (e.g. 14/29). None when not proven.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_layers_offloaded: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gpu_layers_total: Option<u32>,
    /// Speculative decoding actually loaded: draft filename,
    /// draft length and the draft backend that ran (after any
    /// honest downgrade/fallback). All None/false when no draft
    /// is resident — the UI never claims speculative from the
    /// request alone.
    #[serde(default)]
    pub speculative: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_model: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_max: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_backend: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub draft_ngl: Option<i32>,
    /// CPU decode / batch threads the loaded server spawned
    /// with. None when no model is loaded.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub n_threads_batch: Option<u32>,
    /// Performance cores the loaded worker pool was masked to.
    /// Empty = no mask spawned; reported even when empty so a
    /// missing placement is visible instead of ambiguous.
    #[serde(default)]
    pub perf_cores: Vec<u32>,
    /// Actual nice value of the inference child, when readable.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub inference_nice: Option<i32>,
    /// Seconds from sidecar spawn to healthy, reported apart
    /// from generation speed. SDT load validates every code and
    /// can take minutes; it is never inside tok/s.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub load_secs: Option<f64>,
}

/// Result of an embeddings request: one vector per input, in input order.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EmbeddingReply {
    pub vectors: Vec<Vec<f32>>,
    pub prompt_tokens: usize,
    pub backend: String,
    pub engine: String,
    /// Path of the model that produced these vectors (captured at
    /// inference time, like `ChatReply::model`).
    #[serde(default)]
    pub model: String,
}

/// Maximum inputs accepted in one embeddings request.
pub const MAX_EMBED_INPUTS: usize = 128;

enum EngineCommand {
    Load(
        LoadRequest,
        Option<LoadStageCallback>,
        SyncSender<anyhow::Result<()>>,
    ),
    Unload(SyncSender<()>),
    Chat {
        messages: Vec<ChatMessage>,
        strip: bool,
        max_tokens: u32,
        sampling: SamplingParams,
        on_delta: Option<ChatDeltaCallback>,
        resp: SyncSender<anyhow::Result<ChatReply>>,
    },
    VibeBench {
        budget_secs: u64,
        small_probe: bool,
        resp: SyncSender<anyhow::Result<VibeBenchResult>>,
    },
    Embeddings {
        inputs: Vec<String>,
        resp: SyncSender<anyhow::Result<EmbeddingReply>>,
    },
    Status(SyncSender<EngineStatus>),
    SetIdle(u64),
    Shutdown,
}

pub struct EngineConfig {
    pub llama_server_path: Option<PathBuf>,
    /// Explicit Vulkan-build llama-server path. Deliberately
    /// distinct from `llama_server_path`: a Vulkan load must never
    /// silently spawn the CPU explicit/PATH binary and call the
    /// result Vulkan. Resolution: this path >
    /// `VIBE_LLAMA_SERVER_VULKAN` env > packaged
    /// `nativeLibraryDir/libllama_server_vulkan.so`. Nothing else —
    /// no PATH, no CPU binary (see `find_vulkan_llama_server`).
    pub vulkan_llama_server_path: Option<PathBuf>,
    /// Explicit bitnet.cpp sidecar path. Resolution mirrors llama:
    /// explicit > `VIBE_BITNET_SERVER` env > packaged
    /// `nativeLibraryDir/libbitnet_server.so` > `PATH`.
    pub bitnet_server_path: Option<PathBuf>,
    /// Android app's `nativeLibraryDir` (None on desktop). When set, the
    /// packaged `libllama_server.so` is the Android default: explicit path
    /// and `VIBE_LLAMA_SERVER` still win, but the packaged binary is
    /// preferred over anything on `PATH`. Set from JNI via
    /// `setNativeLibraryDir` before the first engine use.
    pub android_lib_dir: Option<PathBuf>,
    pub internal_port: u16,
    pub idle_secs: u64,
}

impl Default for EngineConfig {
    fn default() -> Self {
        Self {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: DEFAULT_INTERNAL_PORT,
            idle_secs: DEFAULT_IDLE_SECS,
        }
    }
}

pub struct Engine {
    tx: SyncSender<EngineCommand>,
    thermal: Arc<ThermalGovernor>,
    stopped: Arc<AtomicBool>,
    /// Generation of this engine's current/last load, for
    /// [`Engine::cancel_load`] to target exactly.
    load_generation: Arc<AtomicU64>,
    /// This engine's sidecar PID, for unload force-kill. The
    /// process-wide SERVER_PID alone races when several engines
    /// exist (parallel tests): another engine's load/unload
    /// overwrote it and unload killed nothing (CI 2026-12-14).
    server_pid: Arc<AtomicU32>,
    worker: Mutex<Option<std::thread::JoinHandle<()>>>,
}

/// Rolling tail of a sidecar server's stderr. The servers log the
/// real reason for a failed load / rejected chat there; discarding
/// it (the old `Stdio::null()`) turned every BitNet failure into
/// silence on the phone (user report 2026-12-12: "جواب نمیده").
#[derive(Default)]
struct StderrBuffer {
    tail: VecDeque<String>,
    /// Device-engagement proof lines, kept sticky outside the
    /// rolling tail: llama-server's startup logging (Vulkan
    /// device dump, model metadata, slot init) can push the
    /// `using device …` / `offloaded … layers to GPU` lines out
    /// of any fixed-size tail before /health returns, which made
    /// a genuinely engaged Vulkan load on the Nothing Phone (2a)
    /// read as "healthy without using device Vulkan0"
    /// (user screenshot 2026-12-15). Bounded: only the few
    /// candidate lines are retained.
    engagement: Vec<String>,
}

type StderrTail = Arc<Mutex<StderrBuffer>>;

const STDERR_TAIL_LINES: usize = 256;
const STDERR_ENGAGEMENT_LINES: usize = 16;

/// Lines that can prove a GPU device engaged (see
/// parse_device_engagement); retained sticky in capture_stderr.
fn is_engagement_line(line: &str) -> bool {
    line.contains("using device ")
        || line.contains("layers to GPU")
        || line.contains("model buffer size")
}

/// Drain `child`'s stderr into a rolling tail on a background
/// thread (also keeps the pipe from filling and blocking the
/// server). Call right after spawn, before health polling.
fn capture_stderr(child: &mut Child) -> StderrTail {
    let tail: StderrTail = Arc::new(Mutex::new(StderrBuffer::default()));
    if let Some(stderr) = child.stderr.take() {
        let tail = Arc::clone(&tail);
        std::thread::spawn(move || drain_stderr(stderr, &tail));
    }
    tail
}

/// Drain stderr byte-wise, lossily decoding each line.
///
/// `BufRead::lines()` must not be used here: it yields an `Err`
/// for the first line that is not valid UTF-8, and breaking on
/// that error kills the drain for the life of the server. At
/// `--verbosity 4` llama-server dumps every GGUF metadata value
/// truncated to 40 *bytes* (`gguf_kv_to_str`), which can split a
/// multi-byte character, and tokenizer/template values are not
/// guaranteed UTF-8 at all — on the Nothing Phone (2a) the tail
/// froze at `kv 33` (2026-12-16 screenshot), before the
/// `using device Vulkan0` / `offloaded … layers to GPU` proof
/// lines, so a healthy Vulkan load read as CPU forever. Lossy
/// decoding keeps every later line; the replacement characters
/// only ever land inside quoted metadata.
fn drain_stderr(stderr: impl Read, tail: &StderrTail) {
    let mut reader = BufReader::new(stderr);
    let mut raw: Vec<u8> = Vec::new();
    loop {
        raw.clear();
        match reader.read_until(b'\n', &mut raw) {
            Ok(0) => break, // EOF: server exited.
            Ok(_) => {}
            Err(_) => break,
        }
        while matches!(raw.last(), Some(b'\n' | b'\r')) {
            raw.pop();
        }
        let line = String::from_utf8_lossy(&raw).into_owned();
        if let Ok(mut buf) = tail.lock() {
            if is_engagement_line(&line) && buf.engagement.len() < STDERR_ENGAGEMENT_LINES {
                buf.engagement.push(line.clone());
            }
            if buf.tail.len() >= STDERR_TAIL_LINES {
                buf.tail.pop_front();
            }
            buf.tail.push_back(line);
        }
    }
}

/// Routine server log lines that must never reach the user as an
/// "error cause": llama-server's per-slot timing printouts and
/// friends. A length-cut empty reply once surfaced two
/// `slot print_timing` lines as the whole error (user screenshot
/// 2026-12-13). Real failure lines (template errors, OOM, load
/// failures) do not match and still quote.
fn is_server_log_noise(line: &str) -> bool {
    let l = line.to_ascii_lowercase();
    l.contains("print_timing")
        || l.contains("prompt eval time")
        || l.contains("eval time =")
        || l.contains("tokens per second")
        || l.contains("slot update_slots")
        || l.contains("slot launch_slot_")
}

/// The user-facing message for a completion with no visible
/// answer text. Clean and log-free: the finish reason is the
/// whole story, and a length cut names the honest remedy.
fn empty_reply_error(finish: &str) -> String {
    if finish == "length" {
        "reply hit the length limit before any answer text was produced          (finish_reason: length)"
            .to_string()
    } else {
        format!("model returned an empty reply (finish_reason: {finish})")
    }
}

/// The last few stderr lines, formatted for an error message, or
/// empty when the server said nothing.
fn stderr_tail_text(tail: &StderrTail) -> String {
    // Give the drain thread a moment to deliver the final lines
    // after the child exits.
    std::thread::sleep(Duration::from_millis(50));
    let Ok(buf) = tail.lock() else {
        return String::new();
    };
    let lines: Vec<&str> = buf
        .tail
        .iter()
        .rev()
        .take(6)
        .map(|s| s.trim())
        .filter(|s| !s.is_empty() && !is_server_log_noise(s))
        .collect();
    if lines.is_empty() {
        String::new()
    } else {
        let mut lines = lines;
        lines.reverse();
        format!(": {}", lines.join(" | "))
    }
}

/// Proof from llama-server's own stderr that a GPU device actually
/// engaged: the device it says it is using, and how many layers it
/// offloaded there. A healthy /health alone proves nothing — a
/// CPU-only binary (or a Vulkan binary that found no usable
/// device) also becomes healthy, on CPU.
#[derive(Debug, Clone, PartialEq, Eq)]
struct DeviceEngagement {
    /// Device name as logged, e.g. "Vulkan0".
    device: String,
    /// Layers offloaded to that device (must be > 0 to count).
    offloaded_layers: u32,
    /// Total layers in the `offloaded N/M` log line, when that
    /// line was seen. None for buffer-only proof: offload is
    /// proven, its fraction is not.
    total_layers: Option<u32>,
}

impl DeviceEngagement {
    fn offload_fraction(&self) -> Option<f64> {
        self.total_layers
            .filter(|total| *total > 0)
            .map(|total| f64::from(self.offloaded_layers) / f64::from(total))
    }
}

/// Parse device engagement for `device_prefix` (e.g. "Vulkan") out
/// of llama-server stderr lines. Pinned llama.cpp logs, during load:
///   `llama_prepare_model_devices: using device Vulkan0 (...) (...) - N MiB free`
///   `load_tensors: offloaded 29/29 layers to GPU`
///   `load_tensors: Vulkan0 model buffer size = 1024.00 MiB`
/// Older builds log the same facts with other prefixes; match on
/// the stable substrings. Both facts are required: "using device"
/// with 0 offloaded layers is a CPU run with a GPU attached, and
/// offload lines without a named device do not say WHICH backend
/// ran. A non-empty model buffer allocated on the named device
/// counts as the offload fact when the layers line is missing.
fn parse_device_engagement<'a>(
    lines: impl IntoIterator<Item = &'a str>,
    device_prefix: &str,
) -> Option<DeviceEngagement> {
    let mut device: Option<String> = None;
    let mut offloaded: Option<u32> = None;
    let mut total_layers: Option<u32> = None;
    let mut device_buffer = false;
    for line in lines {
        if let Some(rest) = line.split("using device ").nth(1) {
            let name = rest
                .split_whitespace()
                .next()
                .unwrap_or("")
                .trim_matches(|c: char| !c.is_ascii_alphanumeric());
            if name.starts_with(device_prefix)
                && name[device_prefix.len()..]
                    .chars()
                    .all(|c| c.is_ascii_digit())
                && name.len() > device_prefix.len()
            {
                device = Some(name.to_string());
            }
        }
        if let Some(rest) = line.split("offloaded ").nth(1)
            && let Some((n, tail)) = rest.split_once('/')
            && let Ok(n) = n.trim().parse::<u32>()
            && rest.contains("layers to GPU")
        {
            offloaded = Some(n);
            total_layers = tail
                .split_whitespace()
                .next()
                .and_then(|m| m.trim().parse::<u32>().ok())
                .filter(|m| *m > 0);
        }
        // `load_tensors:        Vulkan0 model buffer size =  1024.00 MiB`
        if let Some(rest) = line.split("model buffer size").next()
            && line.contains("model buffer size")
            && let Some(name) = rest.split_whitespace().last()
            && name.starts_with(device_prefix)
            && name.len() > device_prefix.len()
            && name[device_prefix.len()..]
                .chars()
                .all(|c| c.is_ascii_digit())
            && line
                .split('=')
                .nth(1)
                .and_then(|v| v.split_whitespace().next())
                .and_then(|v| v.parse::<f64>().ok())
                .is_some_and(|mib| mib > 0.0)
        {
            device_buffer = true;
            if device.is_none() {
                device = Some(name.to_string());
            }
        }
    }
    match (device, offloaded) {
        (Some(device), Some(offloaded_layers)) if offloaded_layers > 0 => Some(DeviceEngagement {
            device,
            offloaded_layers,
            total_layers,
        }),
        (Some(device), _) if device_buffer => Some(DeviceEngagement {
            device,
            // Layers line lost; the device buffer proves offload
            // but not its count, so report the minimum proven.
            offloaded_layers: 1,
            total_layers: None,
        }),
        _ => None,
    }
}

/// Snapshot the stderr lines as owned: sticky engagement lines
/// first (they may have rolled out of the tail), then the tail.
fn stderr_tail_lines(tail: &StderrTail) -> Vec<String> {
    tail.lock()
        .map(|buf| {
            buf.engagement
                .iter()
                .cloned()
                .chain(buf.tail.iter().cloned())
                .collect()
        })
        .unwrap_or_default()
}

/// Wait briefly for the engagement proof to reach the stderr tail.
/// The load logs precede the healthy /health, but the drain thread
/// can lag the health response by a scheduling quantum; poll for
/// up to `timeout` before declaring the device did not engage.
fn wait_for_engagement(
    tail: &StderrTail,
    device_prefix: &str,
    timeout: Duration,
) -> Option<DeviceEngagement> {
    let deadline = Instant::now() + timeout;
    loop {
        let lines = stderr_tail_lines(tail);
        if let Some(engagement) =
            parse_device_engagement(lines.iter().map(String::as_str), device_prefix)
        {
            return Some(engagement);
        }
        if Instant::now() >= deadline || load_cancelled() {
            return None;
        }
        std::thread::sleep(Duration::from_millis(50));
    }
}

struct LoadedModel {
    /// The EFFECTIVE request that actually spawned (backend/ngl/
    /// use_npu after normalization and any honest fallback), never
    /// the raw caller request — status, chat replies and bench
    /// results read the backend from here.
    req: LoadRequest,
    child: Option<Child>,
    /// Last stderr lines of the sidecar server (llama/bitnet), kept
    /// so a load/chat failure can quote the server's own error
    /// instead of silence. None for the builtin micro-eval engine.
    stderr_tail: Option<StderrTail>,
    device: Option<String>,
    device_note: Option<String>,
    /// Measured GPU offload fraction (see EngineStatus).
    gpu_offload_fraction: Option<f64>,
    gpu_layers_offloaded: Option<u32>,
    gpu_layers_total: Option<u32>,
    /// "llama-server", "bitnet-server" or "builtin-microeval"
    engine: String,
    /// Affinity cores read back from the SDT child process
    /// after spawn (empty for other engines, or when the read
    /// failed). Metadata reports this, never the intended
    /// mask: the packaged server parses --cpu-mask but never
    /// attaches a masked threadpool, so the intended mask
    /// alone proved nothing on the phone.
    applied_cores: Vec<u32>,
    /// Modalities probed from the model + projector GGUF
    /// metadata at load (vision/audio/video). Default = none,
    /// filled in before the model becomes the loaded one.
    capabilities: ModalCapabilities,
    load_secs: Option<f64>,
    last_activity: Instant,
}

impl LoadedModel {
    /// Snapshot for a chat thread: everything chat reads, minus
    /// the child process handle (the worker owns the server;
    /// chat threads only talk HTTP to it). Any number of chats
    /// run concurrently against the same loaded model — the
    /// server's parallel slots share the compute, so each chat
    /// slows as more join instead of queueing in the app.
    fn chat_snapshot(&self) -> LoadedModel {
        LoadedModel {
            req: self.req.clone(),
            child: None,
            stderr_tail: self.stderr_tail.clone(),
            device: self.device.clone(),
            device_note: self.device_note.clone(),
            gpu_offload_fraction: self.gpu_offload_fraction,
            gpu_layers_offloaded: self.gpu_layers_offloaded,
            gpu_layers_total: self.gpu_layers_total,
            engine: self.engine.clone(),
            applied_cores: self.applied_cores.clone(),
            capabilities: self.capabilities,
            load_secs: self.load_secs,
            last_activity: self.last_activity,
        }
    }
}

impl Engine {
    pub fn start(config: EngineConfig) -> Arc<Engine> {
        let (tx, rx) = sync_channel::<EngineCommand>(COMMAND_CHANNEL_CAPACITY);
        let thermal = Arc::new(ThermalGovernor::new());
        let stopped = Arc::new(AtomicBool::new(false));
        let load_generation = Arc::new(AtomicU64::new(0));
        let server_pid = Arc::new(AtomicU32::new(0));
        let worker = {
            let thermal = Arc::clone(&thermal);
            let stopped = Arc::clone(&stopped);
            let load_generation = Arc::clone(&load_generation);
            let server_pid = Arc::clone(&server_pid);
            std::thread::Builder::new()
                .name("vibe-engine".into())
                .spawn(move || {
                    worker_loop(rx, config, thermal, stopped, load_generation, server_pid);
                })
                .expect("spawn engine worker")
        };
        Arc::new(Engine {
            tx,
            thermal,
            stopped,
            load_generation,
            server_pid,
            worker: Mutex::new(Some(worker)),
        })
    }

    /// Abort this engine's in-flight load, if any (see
    /// [`request_load_cancel`] for the process-wide form the
    /// single-engine app uses).
    pub fn cancel_load(&self) {
        LOAD_CANCELLED_GEN.store(
            self.load_generation.load(Ordering::SeqCst),
            Ordering::SeqCst,
        );
    }

    pub fn thermal(&self) -> Arc<ThermalGovernor> {
        Arc::clone(&self.thermal)
    }

    fn call<T>(
        &self,
        make: impl FnOnce(SyncSender<anyhow::Result<T>>) -> EngineCommand,
        timeout: Duration,
    ) -> anyhow::Result<T> {
        let (resp_tx, resp_rx) = sync_channel(1);
        self.tx
            .send(make(resp_tx))
            .map_err(|_| anyhow::anyhow!("engine worker is not running"))?;
        resp_rx
            .recv_timeout(timeout)
            .map_err(|_| anyhow::anyhow!("engine request timed out"))?
    }

    /// Like [`Engine::call`] but with no total cap: on-device
    /// generation (thinking, image prompt processing, a slow phone)
    /// legitimately takes many minutes, and a cap only turns a slow
    /// answer into a lost one. A dead worker still errors at once —
    /// the channel disconnects. The user can always stop generation.
    fn call_unbounded<T>(
        &self,
        make: impl FnOnce(SyncSender<anyhow::Result<T>>) -> EngineCommand,
    ) -> anyhow::Result<T> {
        let (resp_tx, resp_rx) = sync_channel(1);
        self.tx
            .send(make(resp_tx))
            .map_err(|_| anyhow::anyhow!("engine worker is not running"))?;
        resp_rx
            .recv()
            .map_err(|_| anyhow::anyhow!("engine worker stopped during the request"))?
    }

    pub fn load(&self, req: LoadRequest) -> anyhow::Result<()> {
        self.load_with_stages(req, None)
    }

    /// [`load`](Self::load) reporting the real load stages (see
    /// [`LoadStageCallback`]) so the UI can say what is actually
    /// happening — starting the engine, loading the weights,
    /// ready — with elapsed time, instead of a bare spinner or an
    /// invented percentage.
    pub fn load_with_stages(
        &self,
        req: LoadRequest,
        on_stage: Option<LoadStageCallback>,
    ) -> anyhow::Result<()> {
        self.call(
            |tx| EngineCommand::Load(req, on_stage, tx),
            Duration::from_secs(660),
        )
    }

    /// Load a catalog embedding model: refuse first when the model's
    /// `min_engine` is newer than the installed engine build, then build
    /// the request from the catalog entry and load it. `data_dir` is the
    /// folder the `embedding/models/<id>/` tree lives under;
    /// `version_backend` is the installed engine's build tag (e.g.
    /// `b11454/macos-arm64`), or `None` when it is not known (unknown
    /// reads as ready — the ported floor only bites when both sides are
    /// known). See `crate::embedding`.
    pub fn load_embedding_model(
        &self,
        model: serde_json::Value,
        data_dir: &Path,
        version_backend: Option<String>,
    ) -> anyhow::Result<()> {
        crate::embedding::check_readiness(&model, version_backend.as_deref())?;
        let req = crate::embedding::load_request(&model, data_dir)?;
        self.load(req)
    }

    /// Load a catalog decision model: same shape as
    /// [`load_embedding_model`](Self::load_embedding_model). A checkpoint
    /// model resolves to its folder, which the stock engine cannot load —
    /// that fails honestly in `load_model` (see `crate::decision`).
    pub fn load_decision_model(
        &self,
        model: serde_json::Value,
        data_dir: &Path,
        version_backend: Option<String>,
    ) -> anyhow::Result<()> {
        crate::decision::check_readiness(&model, version_backend.as_deref())?;
        let req = crate::decision::load_request(&model, data_dir)?;
        self.load(req)
    }

    /// Unload now: force-kill the sidecar first so an in-flight
    /// generation cannot hold the unload hostage, then wait
    /// (bounded) for the worker to clear the loaded state.
    /// Returns false only if the worker did not confirm within
    /// the bound — callers must surface that, not fake success.
    pub fn unload(&self) -> bool {
        let pid = self.server_pid.load(Ordering::SeqCst);
        if pid != 0 {
            kill_pid(pid);
        }
        let (tx, rx) = sync_channel(1);
        if self.tx.send(EngineCommand::Unload(tx)).is_err() {
            return false;
        }
        rx.recv_timeout(Duration::from_secs(10)).is_ok()
    }

    pub fn chat(&self, prompt: &str, strip: bool, max_tokens: u32) -> anyhow::Result<ChatReply> {
        self.chat_with_sampling(prompt, strip, max_tokens, SamplingParams::default())
    }

    /// Single-turn chat with explicit sampling controls.
    pub fn chat_with_sampling(
        &self,
        prompt: &str,
        strip: bool,
        max_tokens: u32,
        sampling: SamplingParams,
    ) -> anyhow::Result<ChatReply> {
        self.chat_messages_with_sampling(
            vec![ChatMessage::text("user", prompt)],
            strip,
            max_tokens,
            sampling,
        )
    }

    /// Multi-turn chat: the full OpenAI message array reaches llama-server
    /// intact; the builtin fallback flattens it (labeled builtin-microeval).
    /// Uses the canonical default sampling (temperature 0.7, top_p 0.8,
    /// top_k 20, repeat_penalty 1.12), resolved at request time.
    pub fn chat_messages(
        &self,
        messages: Vec<ChatMessage>,
        strip: bool,
        max_tokens: u32,
    ) -> anyhow::Result<ChatReply> {
        self.chat_messages_with_sampling(messages, strip, max_tokens, SamplingParams::default())
    }

    /// Multi-turn chat with explicit sampling controls. Boundary validation
    /// (messages, roles, sampling ranges) happens before the worker is
    /// touched, so an invalid request fails fast without queueing.
    pub fn chat_messages_with_sampling(
        &self,
        messages: Vec<ChatMessage>,
        strip: bool,
        max_tokens: u32,
        sampling: SamplingParams,
    ) -> anyhow::Result<ChatReply> {
        self.chat_messages_inner(messages, strip, max_tokens, sampling, None)
    }

    /// Streaming variant of
    /// [`chat_messages_with_sampling`](Self::chat_messages_with_sampling):
    /// `on_delta` receives each piece of the reply as it is
    /// generated (thinking pieces flagged, see
    /// [`ChatDeltaCallback`]) and returning false cancels
    /// generation for real — the server connection closes and the
    /// partial reply comes back with [`ChatReply::cancelled`].
    /// llama-server streams token by token; the BitNet sidecar and
    /// the builtin fallback have no verified streaming shape here,
    /// so they emit the finished reply as a single delta (honest:
    /// no fake typing). Final-reply semantics — text, token
    /// counts, truncation, empty-reply errors — are identical to
    /// the non-streaming call.
    pub fn chat_messages_streaming(
        &self,
        messages: Vec<ChatMessage>,
        strip: bool,
        max_tokens: u32,
        sampling: SamplingParams,
        on_delta: ChatDeltaCallback,
    ) -> anyhow::Result<ChatReply> {
        self.chat_messages_inner(messages, strip, max_tokens, sampling, Some(on_delta))
    }

    fn chat_messages_inner(
        &self,
        messages: Vec<ChatMessage>,
        strip: bool,
        max_tokens: u32,
        sampling: SamplingParams,
        on_delta: Option<ChatDeltaCallback>,
    ) -> anyhow::Result<ChatReply> {
        anyhow::ensure!(!messages.is_empty(), "messages must not be empty");
        for m in &messages {
            anyhow::ensure!(
                matches!(m.role.as_str(), "system" | "user" | "assistant"),
                "unsupported message role {:?} (system/user/assistant)",
                m.role
            );
        }
        sampling.validate()?;
        self.call_unbounded(|tx| EngineCommand::Chat {
            messages,
            strip,
            max_tokens,
            sampling,
            on_delta,
            resp: tx,
        })
    }

    /// Embed a batch of texts with the loaded model. llama-server serves
    /// real model embeddings; the builtin fallback serves deterministic
    /// hash embeddings labeled `builtin-microeval`.
    pub fn embeddings(&self, inputs: Vec<String>) -> anyhow::Result<EmbeddingReply> {
        anyhow::ensure!(!inputs.is_empty(), "input must not be empty");
        anyhow::ensure!(
            inputs.len() <= MAX_EMBED_INPUTS,
            "input is limited to {MAX_EMBED_INPUTS} texts per request"
        );
        for input in &inputs {
            anyhow::ensure!(!input.trim().is_empty(), "input texts must not be empty");
        }
        self.call(
            |tx| EngineCommand::Embeddings { inputs, resp: tx },
            Duration::from_secs(300),
        )
    }

    pub fn vibebench(&self, budget_secs: u64) -> anyhow::Result<VibeBenchResult> {
        self.vibebench_with_workload(budget_secs, false)
    }

    pub fn vibebench_with_workload(
        &self,
        budget_secs: u64,
        small_probe: bool,
    ) -> anyhow::Result<VibeBenchResult> {
        self.call(
            |tx| EngineCommand::VibeBench {
                budget_secs,
                small_probe,
                resp: tx,
            },
            Duration::from_secs(budget_secs + 120),
        )
    }

    pub fn status(&self) -> anyhow::Result<EngineStatus> {
        let (tx, rx) = sync_channel(1);
        self.tx
            .send(EngineCommand::Status(tx))
            .map_err(|_| anyhow::anyhow!("engine worker is not running"))?;
        rx.recv_timeout(Duration::from_secs(10))
            .map_err(|_| anyhow::anyhow!("engine status timed out"))
    }

    pub fn set_idle_secs(&self, secs: u64) {
        let _ = self.tx.send(EngineCommand::SetIdle(secs.clamp(10, 86_400)));
    }

    pub fn shutdown(&self) {
        if self.stopped.swap(true, Ordering::SeqCst) {
            return;
        }
        let _ = self.tx.send(EngineCommand::Shutdown);
        if let Some(handle) = self.worker.lock().unwrap().take() {
            let _ = handle.join();
        }
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        self.shutdown();
    }
}

/// Android library name for the packaged llama-server inside
/// `jniLibs/arm64-v8a/` (same sidecar pattern as bitnet's
/// `libbitnet_server.so`).
pub const LLAMA_SERVER_ANDROID_LIB: &str = "libllama_server.so";

/// Android library name for the Vulkan build of llama-server
/// (GGML_VULKAN=ON, same llama.cpp pin). Kept separate from
/// [`LLAMA_SERVER_ANDROID_LIB`] (the Hexagon/CPU build) so the CPU
/// and Snapdragon NPU paths are byte-for-byte unchanged; a Vulkan
/// load spawns this binary instead and falls back to the CPU
/// binary honestly (device_note) if it fails to start.
pub const LLAMA_SERVER_VULKAN_ANDROID_LIB: &str = "libllama_server_vulkan.so";

/// Locate a llama-server binary: explicit path > VIBE_LLAMA_SERVER env >
/// Android packaged `libllama_server.so` (when `android_lib_dir` is the
/// app's `nativeLibraryDir`) > PATH > common local build locations.
///
/// The packaged binary sits after the env override on purpose: an
/// explicit path or `VIBE_LLAMA_SERVER` always wins, so a developer or a
/// test can still point the engine at a different server.
pub fn find_llama_server(
    explicit: Option<&PathBuf>,
    android_lib_dir: Option<&Path>,
) -> Option<PathBuf> {
    if let Some(p) = explicit
        && p.is_file()
    {
        return Some(p.clone());
    }
    if let Ok(p) = std::env::var("VIBE_LLAMA_SERVER") {
        let path = PathBuf::from(p);
        if path.is_file() {
            return Some(path);
        }
    }
    if let Some(dir) = android_lib_dir {
        let lib = dir.join(LLAMA_SERVER_ANDROID_LIB);
        if lib.is_file() {
            return Some(lib);
        }
    }
    let exe_name = if cfg!(windows) {
        "llama-server.exe"
    } else {
        "llama-server"
    };
    if let Some(path) = std::env::var_os("PATH") {
        let found = std::env::split_paths(&path)
            .map(|dir| dir.join(exe_name))
            .find(|candidate| candidate.is_file());
        if found.is_some() {
            return found;
        }
    }
    [
        PathBuf::from("llama.cpp/build/bin").join(exe_name),
        PathBuf::from("llama.cpp").join(exe_name),
        PathBuf::from(exe_name),
    ]
    .into_iter()
    .find(|candidate| candidate.is_file())
}

/// Env var naming an explicit Vulkan-build llama-server, distinct
/// from `VIBE_LLAMA_SERVER` (the CPU/Hexagon binary).
pub const VULKAN_LLAMA_SERVER_ENV: &str = "VIBE_LLAMA_SERVER_VULKAN";

/// Locate the Vulkan-build llama-server: explicit Vulkan path >
/// `VIBE_LLAMA_SERVER_VULKAN` env > Android packaged
/// `libllama_server_vulkan.so`. Deliberately NO fallthrough to the
/// CPU explicit path, `VIBE_LLAMA_SERVER`, PATH or local build
/// dirs: those binaries may have no Vulkan backend compiled in,
/// and spawning one for a Vulkan load would measure CPU under a
/// Vulkan label. None = Vulkan is unavailable; the caller falls
/// back to CPU honestly (chat) or refuses (benchmark).
pub fn find_vulkan_llama_server(
    explicit_vulkan: Option<&PathBuf>,
    android_lib_dir: Option<&Path>,
) -> Option<PathBuf> {
    if let Some(p) = explicit_vulkan
        && p.is_file()
    {
        return Some(p.clone());
    }
    if let Ok(p) = std::env::var(VULKAN_LLAMA_SERVER_ENV) {
        let path = PathBuf::from(p);
        if path.is_file() {
            return Some(path);
        }
    }
    if let Some(dir) = android_lib_dir {
        let lib = dir.join(LLAMA_SERVER_VULKAN_ANDROID_LIB);
        if lib.is_file() {
            return Some(lib);
        }
    }
    None
}

/// Best-effort: make sure `path` is executable before spawning it.
///
/// On Android the package installer extracts native libraries with mode
/// 0755 (the manifest sets `android:extractNativeLibs="true"` exactly so
/// the packaged server can be executed from `nativeLibraryDir`), so this
/// is normally a no-op. It is belt-and-braces for app-owned copies — and
/// it silently does nothing when the file is system-owned and cannot be
/// chmod'ed; the spawn then reports the real error instead.
#[cfg(unix)]
fn ensure_executable(path: &Path) {
    use std::os::unix::fs::PermissionsExt;
    if let Ok(md) = std::fs::metadata(path) {
        let mode = md.permissions().mode();
        if mode & 0o111 == 0 {
            let _ = std::fs::set_permissions(path, std::fs::Permissions::from_mode(mode | 0o755));
        }
    }
}
#[cfg(not(unix))]
fn ensure_executable(_path: &Path) {}

fn worker_loop(
    rx: std::sync::mpsc::Receiver<EngineCommand>,
    config: EngineConfig,
    thermal: Arc<ThermalGovernor>,
    stopped: Arc<AtomicBool>,
    load_generation: Arc<AtomicU64>,
    server_pid: Arc<AtomicU32>,
) {
    let mut loaded: Option<LoadedModel> = None;
    // Chats generating right now, each on its own thread
    // against the same loaded model. The worker stays free for
    // status/load commands; idle unload waits for zero.
    let active_chats = Arc::new(AtomicUsize::new(0));
    let mut idle_secs = config.idle_secs;
    let mut last_thermal_poll = Instant::now();
    let micro = MicroEval::default();

    loop {
        if stopped.load(Ordering::SeqCst) {
            break;
        }
        match rx.recv_timeout(Duration::from_secs(1)) {
            Ok(cmd) => match cmd {
                EngineCommand::Shutdown => break,
                EngineCommand::SetIdle(secs) => {
                    // Dropping from effectively-never (foreground)
                    // to a real timeout starts the countdown now:
                    // last_activity may be far older than the new
                    // timeout after long foreground use, which
                    // unloaded the model on backgrounding.
                    if secs < idle_secs
                        && let Some(model) = loaded.as_mut()
                    {
                        model.last_activity = Instant::now();
                    }
                    idle_secs = secs;
                }
                EngineCommand::Status(tx) => {
                    let _ = tx.send(status_of(
                        &loaded,
                        idle_secs,
                        &thermal,
                        config.internal_port,
                    ));
                }
                EngineCommand::Unload(tx) => {
                    unload_model(&mut loaded, &server_pid);
                    let _ = tx.send(());
                }
                EngineCommand::Load(req, on_stage, tx) => {
                    if active_chats.load(Ordering::SeqCst) > 0 {
                        let _ = tx.send(Err(anyhow::anyhow!(
                            "generation in progress in another chat;                              model switch waits until it finishes"
                        )));
                        continue;
                    }
                    unload_model(&mut loaded, &server_pid);
                    let generation = LOAD_ACTIVE_GEN.fetch_add(1, Ordering::SeqCst) + 1;
                    load_generation.store(generation, Ordering::SeqCst);
                    let result = load_model(&req, &config, &micro, on_stage.as_ref(), generation);
                    match result {
                        Ok(model) => {
                            let pid = model.child.as_ref().map(|c| c.id()).unwrap_or(0);
                            server_pid.store(pid, Ordering::SeqCst);
                            SERVER_PID.store(pid, Ordering::SeqCst);
                            let mut model = model;
                            if model.engine == "llama-server" {
                                let model_info = vibe_local_core::gguf::parse_file(
                                    std::path::Path::new(&model.req.path),
                                )
                                .ok();
                                let mm_info = model.req.mmproj_path.as_ref().and_then(|p| {
                                    vibe_local_core::gguf::parse_file(std::path::Path::new(p)).ok()
                                });
                                model.capabilities =
                                    probe_capabilities(model_info.as_ref(), mm_info.as_ref());
                            }
                            loaded = Some(model);
                            let _ = tx.send(Ok(()));
                        }
                        Err(e) => {
                            let _ = tx.send(Err(e));
                        }
                    }
                }
                EngineCommand::Chat {
                    messages,
                    strip,
                    max_tokens,
                    sampling,
                    on_delta,
                    resp,
                } => {
                    thermal.poll();
                    match loaded.as_mut() {
                        None => {
                            let _ = resp.send(Err(anyhow::anyhow!(
                                "no model loaded; POST /api/load first"
                            )));
                        }
                        // Heat never blocks (user, 2026-12-14):
                        // no thermal gate, delay or token cut.
                        // Each chat runs on its own thread against
                        // the same loaded model: unlimited chats
                        // from the user's side, the server's
                        // parallel slots share the compute and
                        // queue the overflow FIFO.
                        Some(model) => {
                            model.last_activity = Instant::now();
                            let snapshot = model.chat_snapshot();
                            let micro = micro.clone();
                            let port = config.internal_port;
                            let active = Arc::clone(&active_chats);
                            active.fetch_add(1, Ordering::SeqCst);
                            std::thread::Builder::new()
                                .name("vibe-chat".into())
                                .spawn(move || {
                                    // Balance display-priority
                                    // UI/render work against the
                                    // masked inference cores for
                                    // the whole generation (see
                                    // UiAffinityLease); restored
                                    // when the last chat ends.
                                    let ui_guard = UiAffinityLease::engage();
                                    let mut result = chat_with(
                                        &snapshot,
                                        &messages,
                                        &ChatTurn {
                                            strip,
                                            max_tokens: max_tokens.max(16),
                                            sampling: &sampling,
                                            on_delta: on_delta.as_ref(),
                                        },
                                        &micro,
                                        port,
                                    );
                                    if let Ok(reply) = &mut result {
                                        reply.ui_cores = ui_guard.applied_cores();
                                    }
                                    drop(ui_guard);
                                    active.fetch_sub(1, Ordering::SeqCst);
                                    let _ = resp.send(result);
                                })
                                .expect("spawn chat thread");
                        }
                    }
                }
                EngineCommand::VibeBench {
                    budget_secs,
                    small_probe,
                    resp,
                } => {
                    thermal.poll();
                    let result = match loaded.as_mut() {
                        None => Err(anyhow::anyhow!(
                            "no model loaded; load a GGUF before benchmarking"
                        )),
                        Some(model) => {
                            model.last_activity = Instant::now();
                            run_vibebench(
                                model,
                                budget_secs,
                                small_probe,
                                &micro,
                                config.internal_port,
                            )
                        }
                    };
                    if let Some(model) = loaded.as_mut() {
                        model.last_activity = Instant::now();
                    }
                    let _ = resp.send(result);
                }
                EngineCommand::Embeddings { inputs, resp } => {
                    thermal.poll();
                    let result = match loaded.as_mut() {
                        None => Err(anyhow::anyhow!("no model loaded; POST /api/load first")),
                        Some(model) => {
                            model.last_activity = Instant::now();
                            embed_with(model, &inputs, config.internal_port)
                        }
                    };
                    if let Some(model) = loaded.as_mut() {
                        model.last_activity = Instant::now();
                    }
                    let _ = resp.send(result);
                }
            },
            Err(RecvTimeoutError::Timeout) => {
                if last_thermal_poll.elapsed() >= Duration::from_secs(5) {
                    thermal.poll();
                    last_thermal_poll = Instant::now();
                }
                if active_chats.load(Ordering::SeqCst) > 0 {
                    // Generating: idle counts from when the last
                    // reply ends, never mid-generation.
                    if let Some(model) = loaded.as_mut() {
                        model.last_activity = Instant::now();
                    }
                }
                let idle_expired = active_chats.load(Ordering::SeqCst) == 0
                    && loaded.as_ref().is_some_and(|model| {
                        model.last_activity.elapsed() >= Duration::from_secs(idle_secs)
                    });
                if idle_expired {
                    eprintln!(
                        "[vibe-engine] idle {}s reached, auto-unloading model",
                        idle_secs
                    );
                    unload_model(&mut loaded, &server_pid);
                }
            }
            Err(RecvTimeoutError::Disconnected) => break,
        }
    }
    unload_model(&mut loaded, &server_pid);
}

fn status_of(
    loaded: &Option<LoadedModel>,
    idle_secs: u64,
    thermal: &ThermalGovernor,
    port: u16,
) -> EngineStatus {
    EngineStatus {
        loaded_model: loaded.as_ref().map(|m| m.req.path.clone()),
        backend: loaded
            .as_ref()
            .map(|m| m.req.backend.clone())
            .unwrap_or_else(|| "none".into()),
        engine: loaded
            .as_ref()
            .map(|m| m.engine.clone())
            .unwrap_or_else(|| "none".into()),
        idle_timeout_secs: idle_secs,
        thermal_celsius: thermal.current_reading(),
        thermal_state: thermal.state(),
        internal_port: port,
        server_pid: loaded
            .as_ref()
            .and_then(|m| m.child.as_ref().map(|c| c.id())),
        has_vision: loaded.as_ref().is_some_and(|m| m.capabilities.vision),
        has_audio: loaded.as_ref().is_some_and(|m| m.capabilities.audio),
        has_video: loaded.as_ref().is_some_and(|m| m.capabilities.video),
        has_embeddings: loaded.as_ref().is_some_and(|m| m.req.embedding),
        context_tokens: loaded.as_ref().map(|m| m.req.ctx),
        device: loaded.as_ref().and_then(|m| m.device.clone()),
        device_note: loaded.as_ref().and_then(|m| m.device_note.clone()),
        gpu_offload_fraction: loaded.as_ref().and_then(|m| m.gpu_offload_fraction),
        gpu_layers_offloaded: loaded.as_ref().and_then(|m| m.gpu_layers_offloaded),
        gpu_layers_total: loaded.as_ref().and_then(|m| m.gpu_layers_total),
        speculative: loaded.as_ref().is_some_and(|m| {
            (m.req.draft_model_path.is_some() && m.engine == "llama-server")
                || m.req.spec_type.as_deref() == Some("ngram-map-k")
        }),
        draft_model: loaded.as_ref().and_then(|m| {
            m.req.draft_model_path.as_ref().map(|p| {
                std::path::Path::new(p)
                    .file_name()
                    .map(|n| n.to_string_lossy().into_owned())
                    .unwrap_or_else(|| p.clone())
            })
        }),
        draft_max: loaded.as_ref().and_then(|m| {
            if m.req.draft_model_path.is_some() || m.req.spec_type.as_deref() == Some("ngram-map-k")
            {
                Some(m.req.draft_max.unwrap_or(DEFAULT_DRAFT_MAX))
            } else {
                None
            }
        }),
        draft_backend: loaded.as_ref().and_then(|m| {
            m.req
                .draft_model_path
                .as_ref()
                .map(|_| m.req.draft_backend.clone().unwrap_or_else(|| "cpu".into()))
        }),
        draft_ngl: loaded.as_ref().and_then(|m| {
            m.req
                .draft_model_path
                .as_ref()
                .map(|_| m.req.draft_ngl.unwrap_or(0))
        }),
        n_threads: loaded.as_ref().map(decode_threads_for),
        n_threads_batch: loaded.as_ref().map(batch_threads_for),
        perf_cores: loaded.as_ref().map(masked_cores).unwrap_or_default(),
        inference_nice: loaded.as_ref().and_then(child_nice),
        load_secs: loaded.as_ref().and_then(|m| m.load_secs),
    }
}

fn unload_model(loaded: &mut Option<LoadedModel>, server_pid: &AtomicU32) {
    server_pid.store(0, Ordering::SeqCst);
    SERVER_PID.store(0, Ordering::SeqCst);
    if let Some(mut model) = loaded.take()
        && let Some(child) = model.child.take()
    {
        kill_child_bounded(child);
    }
}

/// Kill a sidecar and reap it, but never block the worker
/// forever on `wait()`: SIGKILL first, poll for up to 3 s, and
/// if the child still has not exited (uninterruptible sleep),
/// hand reaping to a detached thread so unload/load proceed.
fn kill_child_bounded(mut child: Child) {
    let _ = child.kill();
    let deadline = Instant::now() + Duration::from_secs(3);
    loop {
        match child.try_wait() {
            Ok(Some(_)) | Err(_) => return,
            Ok(None) if Instant::now() >= deadline => {
                std::thread::spawn(move || {
                    let _ = child.wait();
                });
                return;
            }
            Ok(None) => std::thread::sleep(Duration::from_millis(20)),
        }
    }
}

/// Host CPU topology for thread placement. On heterogeneous
/// phones (big.LITTLE) the performance cores are the only ones
/// inference should default to: ggml synchronises its threadpool
/// at every matmul, so one worker parked on an efficiency core —
/// or migrated there when the animated chat UI wakes on a big
/// core — gates the whole token. Measured on the Nothing Phone
/// (2a) (2x A78 + 6x A55): Auto-tune sustained at 2 threads
/// decode 11.4 / prefill 42.8 tok/s, while chat at the old
/// half-cores default (4 decode / 6 batch) ran 7.1 / 26 in both
/// Glass and Frosted — the surface effect was not the cause,
/// thread placement was. `perf_cores` is empty when the topology
/// is homogeneous or unreadable; defaults then keep the old
/// half-cores behaviour.
#[derive(Debug, Clone, PartialEq, Eq)]
struct CpuTopology {
    cores: u32,
    perf_cores: Vec<u32>,
}

impl CpuTopology {
    fn homogeneous(cores: u32) -> Self {
        Self {
            cores: cores.max(1),
            perf_cores: Vec::new(),
        }
    }
}

/// Performance cores from per-core maximum frequencies: cores
/// within 90% of the fastest. A 2.8 GHz A78 beside 2.0 GHz A55s
/// (71%) selects only the A78s; a 3.3/3.15 GHz prime+performance
/// cluster (95%) selects both tiers, as it should — they are
/// near-equal workers. All-equal frequencies select nothing
/// (homogeneous: no placement to enforce).
fn perf_cores_from_freqs(freqs: &[(u32, u64)]) -> Vec<u32> {
    let Some(max) = freqs.iter().map(|(_, f)| *f).max().filter(|f| *f > 0) else {
        return Vec::new();
    };
    let perf: Vec<u32> = freqs
        .iter()
        .filter(|(_, f)| f * 10 >= max * 9)
        .map(|(cpu, _)| *cpu)
        .collect();
    if perf.len() == freqs.len() {
        Vec::new()
    } else {
        perf
    }
}

/// Rough performance rank of an ARM core design by its
/// /proc/cpuinfo "CPU part" (implementer 0x41). Only certain
/// part numbers are listed; an unknown part yields None and the
/// whole cpuinfo map is distrusted rather than guessed.
fn arm_part_rank(part: u64) -> Option<u32> {
    Some(match part {
        0xc07 => 0,                                  // Cortex-A7 (old 32-bit phones)
        0xc09 => 0,                                  // Cortex-A9
        0xc0d => 1,                                  // Cortex-A12
        0xc0f => 2,                                  // Cortex-A15
        0xc0e => 2,                                  // Cortex-A17
        0xd04 => 0,                                  // Cortex-A35
        0xd03 => 1,                                  // Cortex-A53
        0xd05 | 0xd46 | 0xd49 => 2,                  // Cortex-A55 / A510
        0xd43 | 0xd80 => 3,                          // Cortex-A65 / A520
        0xd07 => 4,                                  // Cortex-A57
        0xd08 => 5,                                  // Cortex-A72
        0xd09 => 6,                                  // Cortex-A73
        0xd0a => 7,                                  // Cortex-A75
        0xd0b | 0xd0d => 8,                          // Cortex-A76
        0xd0c => 9,                                  // Cortex-A77
        0xd0e | 0xd41 | 0xd42 | 0xd4a | 0xd4b => 10, // Cortex-A78
        0xd47 => 11,                                 // Cortex-A710
        0xd4d => 12,                                 // Cortex-A715
        0xd81 => 13,                                 // Cortex-A720
        0xd87 => 14,                                 // Cortex-A725
        0xd44 | 0xd4c => 15,                         // Cortex-X1
        0xd48 => 16,                                 // Cortex-X2
        0xd4e => 17,                                 // Cortex-X3
        0xd82 => 18,                                 // Cortex-X4
        0xd85 => 19,                                 // Cortex-X925
        _ => return None,
    })
}

/// Performance cores from /proc/cpuinfo processor blocks.
/// Android does not guarantee readable cpufreq sysfs for apps:
/// on devices where the frequency map is partial the old code
/// silently fell back to homogeneous, so no --cpu-mask was
/// spawned at all — chat workers then migrated onto efficiency
/// cores whenever the UI woke, while the quiet benchmark screen
/// kept them on the big cores (the persistent 7 vs 11 tok/s
/// gap). cpuinfo part numbers are readable where cpufreq is
/// not. Prime+performance tiers within three ranks stay
/// together; efficiency tiers sit far below that gap.
fn perf_cores_from_cpuinfo(text: &str, cores: u32) -> Vec<u32> {
    let mut ranks: Vec<(u32, u32)> = Vec::new();
    let mut processor: Option<u32> = None;
    for line in text.lines() {
        let Some((key, value)) = line.split_once(':') else {
            continue;
        };
        match key.trim() {
            "processor" => processor = value.trim().parse().ok(),
            "CPU part" => {
                let Some(cpu) = processor else { continue };
                let Some(part) = value
                    .trim()
                    .strip_prefix("0x")
                    .and_then(|hex| u64::from_str_radix(hex, 16).ok())
                else {
                    return Vec::new();
                };
                let Some(rank) = arm_part_rank(part) else {
                    return Vec::new();
                };
                ranks.push((cpu, rank));
            }
            _ => {}
        }
    }
    // Only trust a complete, duplicate-free map.
    if ranks.len() != cores as usize {
        return Vec::new();
    }
    let mut seen: Vec<u32> = ranks.iter().map(|(cpu, _)| *cpu).collect();
    seen.sort_unstable();
    seen.dedup();
    if seen.len() != cores as usize || seen.iter().any(|cpu| *cpu >= cores) {
        return Vec::new();
    }
    let Some(max) = ranks.iter().map(|(_, rank)| *rank).max() else {
        return Vec::new();
    };
    let perf: Vec<u32> = ranks
        .iter()
        .filter(|(_, rank)| *rank + 3 >= max)
        .map(|(cpu, _)| *cpu)
        .collect();
    if perf.len() == ranks.len() {
        Vec::new()
    } else {
        perf
    }
}

fn detect_cpu_topology() -> CpuTopology {
    let cores = physical_cores();
    let mut freqs = Vec::new();
    for cpu in 0..cores {
        let base = format!("/sys/devices/system/cpu/cpu{cpu}/cpufreq");
        let freq = ["cpuinfo_max_freq", "scaling_max_freq"]
            .iter()
            .find_map(|name| {
                std::fs::read_to_string(format!("{base}/{name}"))
                    .ok()
                    .and_then(|s| s.trim().parse::<u64>().ok())
            });
        if let Some(freq) = freq {
            freqs.push((cpu, freq));
        }
    }
    let cpuinfo = std::fs::read_to_string("/proc/cpuinfo").ok();
    topology_from_maps(cores, &freqs, cpuinfo.as_deref())
}

/// Resolve a topology from the physical core count and the two
/// maps. Split out for the regression test: the count must be
/// the physical span (8 on the 2a), never the calling thread's
/// affinity width. Detection used to read
/// `available_parallelism`, which honours the current mask: a
/// first detection while the UI guard held the app on the
/// efficiency cores (0-5) resolved 6 cores, the cpuinfo map
/// (8 processors) then failed the completeness check, the
/// topology cached homogeneous for the process lifetime, and
/// no SDT mask was ever spawned again.
fn topology_from_maps(cores: u32, freqs: &[(u32, u64)], cpuinfo: Option<&str>) -> CpuTopology {
    // Only trust a complete map: a partial read could pin
    // inference to the wrong cores. When cpufreq is unreadable
    // or partial, fall back to the cpuinfo part map instead of
    // silently giving up on placement.
    let from_cpuinfo = || {
        cpuinfo
            .map(|text| perf_cores_from_cpuinfo(text, cores))
            .unwrap_or_default()
    };
    let perf_cores = if freqs.len() == cores as usize {
        let perf = perf_cores_from_freqs(freqs);
        if perf.is_empty() {
            // Flat frequencies may just be a capped policy; the
            // part map still knows the clusters.
            from_cpuinfo()
        } else {
            perf
        }
    } else {
        from_cpuinfo()
    };
    CpuTopology { cores, perf_cores }
}

/// Span of a Linux CPU list ("0-7", "0-3,6-7"): one past the
/// highest CPU id, so placement ids stay addressable even
/// when a middle core is offline. None on any malformed part.
fn cpu_list_span(text: &str) -> Option<u32> {
    let mut span = 0u32;
    for part in text.trim().split(',') {
        let part = part.trim();
        if part.is_empty() {
            return None;
        }
        let hi = match part.split_once('-') {
            Some((lo, hi)) => {
                let lo: u32 = lo.trim().parse().ok()?;
                let hi: u32 = hi.trim().parse().ok()?;
                if hi < lo {
                    return None;
                }
                hi
            }
            None => part.parse::<u32>().ok()?,
        };
        span = span.max(hi.checked_add(1)?);
    }
    (span > 0).then_some(span)
}

/// Performance cores the host topology resolved to (empty =
/// homogeneous or unknown, so no --cpu-mask is spawned).
/// Reported in chat metadata so a speed comparison can see
/// whether placement actually engaged, not just thread count.
pub fn perf_cores_for_host() -> Vec<u32> {
    host_topology().perf_cores.clone()
}

fn host_topology() -> &'static CpuTopology {
    static TOPOLOGY: std::sync::OnceLock<CpuTopology> = std::sync::OnceLock::new();
    TOPOLOGY.get_or_init(detect_cpu_topology)
}

/// Decode threads when the user set none. llama-server's own default
/// uses every core, which starves the UI thread while a reply
/// generates (menus/settings drop to a crawl on the phone). On a
/// heterogeneous phone the default is the performance-core count
/// (capped at 4): more workers than big cores means the ggml
/// barrier waits on efficiency cores every token. Homogeneous
/// hosts keep half the cores (2..=6). An explicit user setting
/// (Auto-tune Apply, Settings) is honoured exactly, 1..=256,
/// even past the core count (user, 2026-12-27: no limit, warn
/// only) — oversubscription is the user's choice to test.
pub fn resolve_threads(requested: Option<u32>, cores: u32) -> u32 {
    resolve_threads_topology(requested, &CpuTopology::homogeneous(cores))
}

fn resolve_threads_topology(requested: Option<u32>, topology: &CpuTopology) -> u32 {
    let cores = topology.cores.max(1);
    match requested {
        Some(n) => n.clamp(1, 256),
        None if !topology.perf_cores.is_empty() => (topology.perf_cores.len() as u32).clamp(1, 4),
        None => (cores / 2).clamp(2.min(cores), 6),
    }
}

/// The decode thread count a load on this host actually runs
/// with (explicit setting or topology default) — status, chat
/// metadata and benchmark reporting read it from here so the
/// number shown is the number spawned.
pub fn resolve_threads_for_host(requested: Option<u32>) -> u32 {
    resolve_threads_topology(requested, host_topology())
}

/// Prompt-processing (batch) threads. An explicit user thread
/// setting applies to both phases (Auto-tune measured them
/// together). On the default path a heterogeneous phone prefills
/// on its performance cores too (capped at 6): widening onto
/// efficiency cores measured slower in chat (26 vs 42.8 tok/s)
/// once the UI was competing, however fast it looked on a quiet
/// benchmark screen. Homogeneous hosts may use cores-2, still
/// leaving two free.
#[cfg(test)]
fn resolve_batch_threads(requested: Option<u32>, cores: u32) -> u32 {
    resolve_batch_threads_topology(requested, &CpuTopology::homogeneous(cores))
}

fn resolve_batch_threads_topology(requested: Option<u32>, topology: &CpuTopology) -> u32 {
    let cores = topology.cores.max(1);
    match requested {
        Some(_) => resolve_threads_topology(requested, topology),
        None if !topology.perf_cores.is_empty() => (topology.perf_cores.len() as u32).clamp(1, 6),
        None => cores.saturating_sub(2).clamp(2.min(cores), 8),
    }
}

fn resolve_batch_threads_for_host(requested: Option<u32>) -> u32 {
    resolve_batch_threads_topology(requested, host_topology())
}

/// BitNet prompt-processing threads. Unlike llama.cpp chat —
/// where widening prefill onto efficiency cores measured slower
/// once the UI competed — BitNet prefill is the bottleneck phase
/// (the ARM I2_S kernel path is far weaker per core than
/// llama.cpp's Q4 kernels; on the phone it was minutes), and it
/// is brief: the UI only shows Reading while it runs. So the
/// default path prefills on cores-2 (6 on an 8-core phone, no
/// perf mask — the pool spreads), while decode keeps the
/// performance-core placement. An explicit user setting is
/// honoured exactly, like everywhere else.
fn resolve_bitnet_batch_threads_topology(requested: Option<u32>, topology: &CpuTopology) -> u32 {
    let cores = topology.cores.max(1);
    match requested {
        Some(_) => resolve_threads_topology(requested, topology),
        None => cores.saturating_sub(2).clamp(2.min(cores), 8),
    }
}

fn resolve_bitnet_batch_threads_for_host(requested: Option<u32>) -> u32 {
    resolve_bitnet_batch_threads_topology(requested, host_topology())
}

/// Batch threads a loaded model actually spawned with, by engine
/// — status and chat metadata read it from here so the number
/// shown is the number spawned.
fn batch_threads_for(model: &LoadedModel) -> u32 {
    if model.engine == "sdt-server" {
        sdt_threads_topology(model.req.n_threads, host_topology()).1
    } else if model.engine == "bitnet-server" {
        resolve_bitnet_batch_threads_for_host(model.req.n_threads)
    } else {
        resolve_batch_threads_for_host(model.req.n_threads)
    }
}

/// SDT thread shape: 2 decode by default (measured 6.4 tok/s
/// on the phone 2026-12-27, 4 measured 5.7). An explicit
/// Settings n_threads is honoured exactly, 1..=256, like every
/// other engine — no SDT-only limit, warn only when it
/// oversubscribes the cores (see load_model_inner).
///
/// Prefill (batch) threads are capped by the cores the child
/// process is actually pinned to, never by the physical core
/// count alone. The pin (see sdt_child_affinity_cores) bounds
/// EVERY pool in the child to the decode mask — {6,7} by
/// default on the 2a — so the old fixed 6 batch threads ran
/// oversubscribed 3:1 on two cores, spinning on the ggml
/// barrier: prefill collapsed to 39 tokens in 26.4 s
/// (1.5 tok/s, 2026-12-28) against 10-12 tok/s before the pin,
/// when those 6 threads spread over all 8 cores. Batch now
/// equals the pinned width (2 by default, wider exactly when
/// an explicit decode count widens the pin), capped at
/// SDT_PREFILL_THREADS. Homogeneous hosts have no pin, so
/// batch keeps the old min(6, cores) shape there.
fn sdt_threads_topology(requested: Option<u32>, topology: &CpuTopology) -> (u32, u32) {
    let cores = topology.cores.max(1);
    let decode = match requested {
        Some(n) => n.clamp(1, 256),
        None => crate::bitnet::SDT_DECODE_THREADS.min(cores),
    };
    let pinned = mask_cores(topology, decode).len() as u32;
    let batch_cap = if pinned > 0 { pinned } else { cores };
    (
        decode,
        crate::bitnet::SDT_PREFILL_THREADS.min(batch_cap).max(1),
    )
}

#[cfg(test)]
fn sdt_threads(requested: Option<u32>, cores: u32) -> (u32, u32) {
    sdt_threads_topology(requested, &CpuTopology::homogeneous(cores))
}

/// Cores in placement order: performance cores first, then the
/// rest ascending. Empty when the topology is homogeneous or
/// unknown — there is no big cluster to prefer.
fn ordered_cores(topology: &CpuTopology) -> Vec<u32> {
    if topology.perf_cores.is_empty() {
        return Vec::new();
    }
    let mut ordered = topology.perf_cores.clone();
    ordered.extend(efficiency_cores(topology));
    ordered
}

/// Cores a pool of `threads` workers is masked to: the first
/// `threads` in placement order (big cores first, then the
/// others), so 3 SDT threads on a 2-big-core phone mask
/// {6,7,0} and 6 mask {6,7,0,1,2,3} instead of oversubscribing
/// the big cores alone (the old mask: 4 threads on {6,7}
/// measured 5.7 tok/s) or dropping the mask entirely (the
/// generic rule before that: no mask, 5.2 tok/s). More threads
/// than cores mask every core. Sorted for display; the mask
/// bits are the same either way. Empty = no mask.
fn mask_cores(topology: &CpuTopology, threads: u32) -> Vec<u32> {
    let mut cores: Vec<u32> = ordered_cores(topology)
        .into_iter()
        .take((threads.max(1) as usize).min(topology.cores.max(1) as usize))
        .collect();
    cores.sort_unstable();
    cores
}

/// `--cpu-mask` hex for mask_cores, when a mask applies.
fn cpu_mask(topology: &CpuTopology, threads: u32) -> Option<String> {
    let mut mask: u128 = 0;
    for cpu in mask_cores(topology, threads) {
        if cpu < 128 {
            mask |= 1u128 << cpu;
        }
    }
    (mask != 0).then(|| format!("{mask:x}"))
}

/// Affinity cores for the SDT child process: the decode mask
/// (default 2 threads on the big cores, {6,7} on the 2a; an
/// explicit thread count widens big-first, as everywhere).
/// The mask is enforced on the child process itself, not
/// only passed as --cpu-mask: the packaged server parses that
/// flag but never attaches a masked threadpool (its context
/// runs the default pool), and a child spawned while the UI
/// guard held the app on the efficiency cores simply
/// inherited that mask, so decode workers migrated onto the
/// little cores while metadata claimed {6,7}.
fn sdt_child_affinity_cores(topology: &CpuTopology, requested: Option<u32>) -> Vec<u32> {
    mask_cores(topology, sdt_threads_topology(requested, topology).0)
}

/// Pin a child process to `cores` before exec, so every
/// thread it creates inherits the mask. Best-effort inside
/// the forked child: a refusal (cpuset/task profile) must
/// not fail the load, the caller reads the actual mask back
/// after spawn and reports that instead.
#[cfg(any(target_os = "linux", target_os = "android"))]
fn pin_child_affinity(cmd: &mut Command, cores: &[u32]) {
    use std::os::unix::process::CommandExt;
    if cores.is_empty() {
        return;
    }
    let cores: Vec<u32> = cores.to_vec();
    // SAFETY: the closure runs in the forked child before
    // exec; it only builds a cpu_set_t on the stack and calls
    // sched_setaffinity, no allocation or locking.
    unsafe {
        cmd.pre_exec(move || {
            let mut set: libc::cpu_set_t = std::mem::zeroed();
            libc::CPU_ZERO(&mut set);
            for cpu in &cores {
                if (*cpu as usize) < libc::CPU_SETSIZE as usize {
                    libc::CPU_SET(*cpu as usize, &mut set);
                }
            }
            let _ = libc::sched_setaffinity(0, std::mem::size_of::<libc::cpu_set_t>(), &set);
            Ok(())
        });
    }
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn pin_child_affinity(_cmd: &mut Command, _cores: &[u32]) {}

/// Decode threads a loaded model actually spawned with, by
/// engine: status and chat metadata read it from here so the
/// number shown is the number spawned.
fn decode_threads_for(model: &LoadedModel) -> u32 {
    if model.engine == "sdt-server" {
        sdt_threads_topology(model.req.n_threads, host_topology()).0
    } else {
        resolve_threads_for_host(model.req.n_threads)
    }
}

/// Efficiency cores beside the performance cluster (empty when
/// topology is homogeneous/unknown).
fn efficiency_cores(topology: &CpuTopology) -> Vec<u32> {
    if topology.perf_cores.is_empty() {
        return Vec::new();
    }
    (0..topology.cores)
        .filter(|cpu| !topology.perf_cores.contains(cpu))
        .collect()
}

/// Balances this app's threads against the masked inference
/// workers for one chat generation, then restores their
/// original masks/priorities.
///
/// Why: inference workers are strictly masked to the
/// performance cores (2x A78 on the Nothing Phone (2a)), and
/// Android runs display-priority main/RenderThread work on
/// those same cores. Unrestricted, every streaming publish,
/// markdown layout and animated effect preempts a ggml worker,
/// and the threadpool barrier makes the whole token wait —
/// chat decode measured 7.5-7.8 tok/s in both Glass and
/// Frosted against 11.7 on the quiet benchmark screen at
/// identical threads/cores/nice.
///
/// Measured balances on the 2a (LFM3-1.7B Q4_K_M, 2 threads):
/// Whole UI band on the efficiency cores: decode
/// 9.9-10.1 tok/s in Frosted, Glass and Glass+animated
/// background alike, but the UI severely choppy.
/// Deadline band (main, RenderThread) sharing one
/// performance core, raster on efficiency cores: UI smooth,
/// decode only 8.2 fresh / 6.9 long chat. At display
/// priority the deadline threads do not merely burst on the
/// shared core, the scheduler keeps them there and the ggml
/// barrier waits on that worker every token. Sharing one
/// strong core is the wrong shape (user, 2026-12-18):
/// spread the UI across the weak cores and optimise the UI
/// work itself instead. No effect is removed or lightened.
///
/// So during a generation every app thread runs on the
/// efficiency cores, spread by the scheduler across all of
/// them (main, RenderThread and the two hwui raster tasks in
/// parallel on separate A55s; GC/JIT/coroutine/binder work
/// likewise, so nothing but inference touches a performance
/// core), and the frame-deadline band gets the help that
/// makes weak cores sustain 120 Hz:
/// a uclamp_min boost (UI_UCLAMP_MIN) so EAS keeps the
/// efficiency cluster at a frequency where a frame's layout
/// and submission fits the 8.3 ms deadline, instead of the
/// low frequency a spread-out, bursty load otherwise earns;
/// display priority -4, already Android's, now uncontested
/// by inference on those cores;
/// the continuous raster work and every background thread
/// deprioritised (RASTER_NICE / BACKGROUND_NICE) so GC, JIT,
/// binder and coroutine bursts yield the efficiency cores to
/// frame work instead of competing with it at equal weight;
/// a watcher re-scans while the generation runs, because the
/// engage-time snapshot alone missed every thread created
/// after it (hwui raster tasks on first glass, GC/JIT pools,
/// coroutine workers): those escaped onto the performance
/// cores and gated the inference barrier, or landed on the
/// efficiency cores at full weight beside the frame band —
/// the lag that survived the first affinity rounds
/// (user, 2026-12-28: phone still lags during a response).
/// The UI work itself also got lighter (same visuals):
/// animation clocks sleep between ticks instead of waking
/// every vsync, and the glass re-record window shrank so
/// animation ticks between streaming publishes no longer
/// re-record the whole list for an unchanged backdrop.
/// Inference additionally rises to display priority -4, equal
/// to the UI band and never above it (INFERENCE_NICE), so
/// system/display threads sharing a performance core cannot
/// gate the barrier either. Part of the 7.5 -> 10 gain was
/// also the top-k-first sampler order, which stays.
/// Best-effort throughout: an OS refusal leaves the thread
/// where it was and metadata only claims cores that stuck.
/// Real-time-policy threads (audio) are never moved.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum UiBand {
    /// main + RenderThread: frame deadline, uclamp boost.
    Deadline,
    /// hwui raster tasks: continuous, deprioritised.
    Raster,
    /// Every other SCHED_OTHER app thread: spread onto the
    /// efficiency cores so inference owns the strong cores.
    Background,
}

/// Nice level for hwui raster tasks during a generation:
/// below everything interactive, restored afterwards.
const RASTER_NICE: i32 = 5;

/// Nice level for background app threads (GC, JIT, binder,
/// coroutine pools) during a generation. They share the
/// efficiency cores with the frame band; at their stock nice
/// 0 a GC or JIT burst took a full core beside main and
/// RenderThread and the frame missed. +5 keeps them running
/// whenever the frame band is idle — nothing is starved or
/// removed — but a frame burst always wins the core.
/// Restored afterwards.
const BACKGROUND_NICE: i32 = 5;

/// Nice level for the deadline band (main + RenderThread)
/// during a generation: Android display priority. Asserted
/// explicitly because a thread created after the engage
/// snapshot (RenderThread on first glass) may not carry it
/// yet; never raised above it, restored afterwards.
const DEADLINE_NICE: i32 = -4;

/// Nice target for one band during a generation. Deadline is
/// only ever lowered toward DEADLINE_NICE, raster/background
/// only ever raised toward their yield levels — the guard
/// never makes a thread more important than its band, and
/// never less important than it already was.
fn band_nice_target(band: UiBand, current: i32) -> Option<i32> {
    match band {
        UiBand::Deadline => (current > DEADLINE_NICE).then_some(DEADLINE_NICE),
        UiBand::Raster => (current < RASTER_NICE).then_some(RASTER_NICE),
        UiBand::Background => (current < BACKGROUND_NICE).then_some(BACKGROUND_NICE),
    }
}

/// How often the watcher re-scans for threads created after
/// the engage snapshot. Half a second catches a new pool
/// before it can gate more than a token or two; the scan is
/// a /proc listing plus one syscall per new thread.
const UI_WATCH_INTERVAL: Duration = Duration::from_millis(500);

/// uclamp_min for the deadline band during a generation
/// (0..=1024): asks EAS for a big core's full capacity,
/// which on an A510 means its top frequencies — the
/// difference between a frame fitting the 120 Hz deadline
/// on a weak core and missing it at the cluster's idle
/// frequency. Restored afterwards; a refusal is logged and
/// ignored.
const UI_UCLAMP_MIN: u32 = 1024;

/// One moved thread: (tid, original mask, applied mask, comm
/// at engage time, original nice / uclamp_min when this guard
/// changed them).
type SavedThread = (i32, Vec<u32>, Vec<u32>, String, Option<i32>, Option<u32>);

struct UiAffinityGuard {
    saved: Vec<SavedThread>,
    applied_cores: Vec<u32>,
    mask: Vec<u32>,
    /// Set when the last lease ends: the watcher sees it and
    /// exits without touching another thread, and restore
    /// runs exactly once under the same lock.
    stopped: bool,
}

/// Refcounted lease on the shared UI-affinity guard: parallel
/// chats engage it together and only the last one out restores
/// the UI threads (a second engage must not record the already
/// masked affinity as the "original" to restore).
struct UiAffinityLease {
    guard: Arc<Mutex<UiAffinityGuard>>,
}

static UI_AFFINITY: Mutex<(usize, Option<Arc<Mutex<UiAffinityGuard>>>)> = Mutex::new((0, None));

impl UiAffinityLease {
    fn engage() -> Self {
        let mut state = UI_AFFINITY.lock().unwrap();
        if state.1.is_none() {
            let guard = Arc::new(Mutex::new(UiAffinityGuard::engage_once()));
            // Watcher: threads created after the engage
            // snapshot (hwui raster on first glass, GC/JIT
            // pools, coroutine workers) escaped the mask and
            // either gated inference on a performance core or
            // competed with the frame band at full weight.
            // Re-scan until the last lease stops the guard;
            // the watcher itself is masked and deprioritised
            // by its first refresh like any background thread.
            if !guard.lock().unwrap().mask.is_empty() {
                let watch = Arc::clone(&guard);
                let _ = std::thread::Builder::new()
                    .name("vibe-ui-watch".into())
                    .spawn(move || {
                        loop {
                            std::thread::sleep(UI_WATCH_INTERVAL);
                            let mut guard = watch.lock().unwrap();
                            if guard.stopped {
                                break;
                            }
                            guard.refresh();
                        }
                    });
            }
            state.1 = Some(guard);
        }
        state.0 += 1;
        Self {
            guard: Arc::clone(state.1.as_ref().unwrap()),
        }
    }

    /// Deadline-band cores that actually stuck, read at the
    /// end of the generation so a RenderThread caught by the
    /// watcher mid-generation counts too.
    fn applied_cores(&self) -> Vec<u32> {
        self.guard.lock().unwrap().applied_cores.clone()
    }
}

impl Drop for UiAffinityLease {
    fn drop(&mut self) {
        let last = {
            let mut state = UI_AFFINITY.lock().unwrap();
            state.0 = state.0.saturating_sub(1);
            if state.0 == 0 {
                state.1 = None;
                true
            } else {
                false
            }
        };
        if last {
            // Stop the watcher and restore under the guard
            // lock, so a refresh can never interleave with
            // the restore and re-mask a thread being freed.
            let mut guard = self.guard.lock().unwrap();
            guard.stopped = true;
            guard.restore();
        }
    }
}

impl UiAffinityGuard {
    fn engage_once() -> Self {
        let topology = host_topology();
        let mask = efficiency_cores(topology);
        let mut guard = Self {
            saved: Vec::new(),
            applied_cores: Vec::new(),
            mask,
            stopped: false,
        };
        guard.refresh();
        guard
    }

    /// Mask and band-prioritise every app thread not already
    /// saved. Runs at engage and then from the watcher, so a
    /// thread created mid-generation is caught within one
    /// watch interval instead of escaping for the whole reply.
    fn refresh(&mut self) {
        if self.mask.is_empty() || self.stopped {
            return;
        }
        let mask = self.mask.clone();
        for (tid, band) in ui_thread_ids() {
            if self.saved.iter().any(|saved| saved.0 == tid) {
                continue;
            }
            let Some(original) = thread_affinity(tid) else {
                continue;
            };
            if !set_thread_affinity(tid, &mask) {
                continue;
            }
            // Verify, do not assume: Android cpusets/task
            // profiles can widen or refuse a mask, and the
            // metadata must only claim cores that stuck.
            match thread_affinity(tid) {
                Some(now) if !now.is_empty() && now.iter().all(|c| mask.contains(c)) => {
                    // Only the deadline band counts toward the
                    // reported ui cores, and only the mask that
                    // actually stuck.
                    if band == UiBand::Deadline {
                        for cpu in &now {
                            if !self.applied_cores.contains(cpu) {
                                self.applied_cores.push(*cpu);
                            }
                        }
                        self.applied_cores.sort_unstable();
                    }
                    // Band scheduling, best-effort: only a
                    // change that actually landed is recorded
                    // for restore.
                    let original_nice = thread_nice(tid).and_then(|nice| {
                        band_nice_target(band, nice)
                            .filter(|target| set_thread_nice(tid, *target))
                            .map(|_| nice)
                    });
                    let original_uclamp = if band == UiBand::Deadline {
                        thread_uclamp_min(tid).filter(|util| {
                            *util < UI_UCLAMP_MIN && set_thread_uclamp_min(tid, UI_UCLAMP_MIN)
                        })
                    } else {
                        None
                    };
                    self.saved.push((
                        tid,
                        original,
                        now,
                        thread_comm(tid).unwrap_or_default(),
                        original_nice,
                        original_uclamp,
                    ));
                }
                other => {
                    eprintln!("[vibe-engine] ui affinity tid {tid} did not stick: {other:?}");
                    if !set_thread_affinity(tid, &original) {
                        eprintln!("[vibe-engine] ui affinity tid {tid} restore failed");
                    }
                }
            }
        }
    }

    /// Restore every saved thread's original mask/priorities.
    /// Idempotent: the saved list drains, so a second call
    /// (drop after an explicit restore) touches nothing.
    fn restore(&mut self) {
        let pid = std::process::id() as i32;
        for (tid, original, applied, comm, original_nice, original_uclamp) in self.saved.drain(..) {
            // A thread can die during a long generation and its
            // tid be reused by an unrelated thread; never stamp
            // the saved mask/priority onto that. The main thread
            // (tid == pid) cannot be reused while this process
            // lives.
            if tid != pid && !comm.is_empty() && thread_comm(tid).as_deref() != Some(comm.as_str())
            {
                continue;
            }
            // Our priority changes are ours to undo even if the
            // system has since moved the mask (below).
            if let Some(nice) = original_nice {
                let _ = set_thread_nice(tid, nice);
            }
            if let Some(util) = original_uclamp {
                let _ = set_thread_uclamp_min(tid, util);
            }
            // If the system changed the mask meanwhile (cpuset
            // foreground/background transition), its newer
            // decision wins over our stale original.
            match thread_affinity(tid) {
                Some(now) if now.iter().all(|c| applied.contains(c)) => {
                    let _ = set_thread_affinity(tid, &original);
                }
                _ => {}
            }
        }
    }
}

impl Drop for UiAffinityGuard {
    fn drop(&mut self) {
        self.restore();
    }
}

/// Kernel comm name of one of this process's threads.
#[cfg(any(target_os = "linux", target_os = "android"))]
fn thread_comm(tid: i32) -> Option<String> {
    std::fs::read_to_string(format!("/proc/self/task/{tid}/comm"))
        .ok()
        .map(|comm| comm.trim().to_string())
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn thread_comm(_tid: i32) -> Option<String> {
    None
}

/// Every thread of this process with its band. The main
/// thread's tid is the pid; its comm on Android is the
/// (truncated) package name, not "main", so matching comm
/// alone would miss the very thread that matters most.
/// Background threads are included only under SCHED_OTHER:
/// a real-time thread (audio) keeps the scheduler's choice.
#[cfg(any(target_os = "linux", target_os = "android"))]
fn ui_thread_ids() -> Vec<(i32, UiBand)> {
    let pid = std::process::id() as i32;
    let mut tids = vec![(pid, UiBand::Deadline)];
    let Ok(entries) = std::fs::read_dir("/proc/self/task") else {
        return tids;
    };
    for entry in entries.flatten() {
        let Some(tid) = entry
            .file_name()
            .to_str()
            .and_then(|name| name.parse::<i32>().ok())
        else {
            continue;
        };
        if tid == pid {
            continue;
        }
        let Some(comm) = thread_comm(tid) else {
            continue;
        };
        let band = ui_thread_band(&comm);
        if band == UiBand::Background && thread_policy(tid) != Some(0) {
            continue;
        }
        tids.push((tid, band));
    }
    tids
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn ui_thread_ids() -> Vec<(i32, UiBand)> {
    Vec::new()
}

fn ui_thread_band(comm: &str) -> UiBand {
    match comm {
        "main" | "RenderThread" => UiBand::Deadline,
        "hwuiTask0" | "hwuiTask1" => UiBand::Raster,
        _ => UiBand::Background,
    }
}

#[cfg(any(target_os = "linux", target_os = "android"))]
fn thread_affinity(tid: i32) -> Option<Vec<u32>> {
    // SAFETY: plain libc call with a zeroed cpu_set_t.
    unsafe {
        let mut set: libc::cpu_set_t = std::mem::zeroed();
        if libc::sched_getaffinity(tid, std::mem::size_of::<libc::cpu_set_t>(), &mut set) != 0 {
            return None;
        }
        let cores: Vec<u32> = (0..libc::CPU_SETSIZE as u32)
            .filter(|cpu| libc::CPU_ISSET(*cpu as usize, &set))
            .collect();
        (!cores.is_empty()).then_some(cores)
    }
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn thread_affinity(_tid: i32) -> Option<Vec<u32>> {
    None
}

#[cfg(any(target_os = "linux", target_os = "android"))]
fn set_thread_affinity(tid: i32, cores: &[u32]) -> bool {
    if cores.is_empty() {
        return false;
    }
    // SAFETY: plain libc call with a locally built cpu_set_t.
    unsafe {
        let mut set: libc::cpu_set_t = std::mem::zeroed();
        libc::CPU_ZERO(&mut set);
        for cpu in cores {
            if (*cpu as usize) < libc::CPU_SETSIZE as usize {
                libc::CPU_SET(*cpu as usize, &mut set);
            }
        }
        let rc = libc::sched_setaffinity(tid, std::mem::size_of::<libc::cpu_set_t>(), &set);
        if rc != 0 {
            eprintln!(
                "[vibe-engine] sched_setaffinity tid {tid} failed: {}",
                std::io::Error::last_os_error()
            );
        }
        rc == 0
    }
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn set_thread_affinity(_tid: i32, _cores: &[u32]) -> bool {
    false
}

/// Actual nice value of one of this process's threads, from
/// `/proc/self/task/<tid>/stat` field 19. None when unreadable.
fn thread_nice(tid: i32) -> Option<i32> {
    let stat = std::fs::read_to_string(format!("/proc/self/task/{tid}/stat")).ok()?;
    parse_proc_stat_nice(&stat)
}

/// Set one thread's nice level (Linux/Android setpriority with
/// a tid addresses that thread). Best-effort; false on refusal.
#[cfg(any(target_os = "linux", target_os = "android"))]
fn set_thread_nice(tid: i32, nice: i32) -> bool {
    // SAFETY: plain libc call with the thread's tid.
    let rc = unsafe { libc::setpriority(libc::PRIO_PROCESS, tid as libc::id_t, nice) };
    if rc != 0 {
        eprintln!(
            "[vibe-engine] setpriority tid {tid} nice {nice} failed: {}",
            std::io::Error::last_os_error()
        );
    }
    rc == 0
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn set_thread_nice(_tid: i32, _nice: i32) -> bool {
    false
}

/// Kernel sched_attr (uclamp fields since Linux 5.3; Android
/// kernels carry them). Only policy/util_min are read, and
/// util_min is written back with KEEP_POLICY|KEEP_PARAMS so
/// nothing else about the thread's scheduling can change.
#[repr(C)]
#[derive(Default)]
struct SchedAttr {
    size: u32,
    policy: u32,
    flags: u64,
    nice: i32,
    priority: u32,
    runtime: u64,
    deadline: u64,
    period: u64,
    util_min: u32,
    util_max: u32,
}

#[cfg(all(
    any(target_os = "linux", target_os = "android"),
    any(target_arch = "aarch64", target_arch = "x86_64")
))]
fn sched_getattr(tid: i32) -> Option<SchedAttr> {
    // sched_getattr: aarch64 275, x86_64 315.
    #[cfg(target_arch = "aarch64")]
    const SYS_SCHED_GETATTR: libc::c_long = 275;
    #[cfg(target_arch = "x86_64")]
    const SYS_SCHED_GETATTR: libc::c_long = 315;
    let mut attr = SchedAttr {
        size: std::mem::size_of::<SchedAttr>() as u32,
        ..Default::default()
    };
    // SAFETY: plain syscall with a correctly sized struct.
    let rc = unsafe {
        libc::syscall(
            SYS_SCHED_GETATTR,
            tid,
            &mut attr as *mut SchedAttr,
            std::mem::size_of::<SchedAttr>(),
            0u32,
        )
    };
    (rc == 0).then_some(attr)
}

#[cfg(not(all(
    any(target_os = "linux", target_os = "android"),
    any(target_arch = "aarch64", target_arch = "x86_64")
)))]
fn sched_getattr(_tid: i32) -> Option<SchedAttr> {
    None
}

/// Scheduling policy of a thread (0 = SCHED_OTHER).
fn thread_policy(tid: i32) -> Option<u32> {
    sched_getattr(tid).map(|attr| attr.policy)
}

/// Actual uclamp_min of a thread (0..=1024), when readable.
fn thread_uclamp_min(tid: i32) -> Option<u32> {
    sched_getattr(tid).map(|attr| attr.util_min)
}

/// Set a thread's uclamp_min only (policy/params kept), and
/// verify it stuck. Best-effort; false on refusal.
#[cfg(all(
    any(target_os = "linux", target_os = "android"),
    any(target_arch = "aarch64", target_arch = "x86_64")
))]
fn set_thread_uclamp_min(tid: i32, util_min: u32) -> bool {
    // sched_setattr: aarch64 274, x86_64 314.
    #[cfg(target_arch = "aarch64")]
    const SYS_SCHED_SETATTR: libc::c_long = 274;
    #[cfg(target_arch = "x86_64")]
    const SYS_SCHED_SETATTR: libc::c_long = 314;
    // SCHED_FLAG_KEEP_POLICY | KEEP_PARAMS | UTIL_CLAMP_MIN.
    const FLAGS: u64 = 0x08 | 0x10 | 0x20;
    let Some(mut attr) = sched_getattr(tid) else {
        return false;
    };
    attr.flags = FLAGS;
    attr.util_min = util_min;
    // SAFETY: plain syscall with a correctly sized struct.
    let rc = unsafe { libc::syscall(SYS_SCHED_SETATTR, tid, &attr as *const SchedAttr, 0u32) };
    if rc != 0 {
        eprintln!(
            "[vibe-engine] sched_setattr tid {tid} uclamp_min {util_min} failed: {}",
            std::io::Error::last_os_error()
        );
        return false;
    }
    thread_uclamp_min(tid) == Some(util_min)
}

#[cfg(not(all(
    any(target_os = "linux", target_os = "android"),
    any(target_arch = "aarch64", target_arch = "x86_64")
)))]
fn set_thread_uclamp_min(_tid: i32, _util_min: u32) -> bool {
    false
}

/// Physical CPU id span, independent of this thread's current
/// affinity mask. `available_parallelism` is affinity-aware:
/// while the UI guard holds the app on the efficiency cores
/// it reports 6 on an 8-core phone, and a topology resolved
/// from that width never sees the performance cores at all
/// (see topology_from_maps). The sysfs online/present lists
/// and `_SC_NPROCESSORS_CONF` describe the machine, not the
/// mask; available_parallelism is only the last fallback.
fn physical_cores() -> u32 {
    for name in ["online", "present"] {
        if let Ok(text) = std::fs::read_to_string(format!("/sys/devices/system/cpu/{name}"))
            && let Some(span) = cpu_list_span(&text)
        {
            return span;
        }
    }
    #[cfg(unix)]
    {
        // SAFETY: plain libc query, no pointers.
        let conf = unsafe { libc::sysconf(libc::_SC_NPROCESSORS_CONF) };
        if conf > 0 {
            return conf as u32;
        }
    }
    std::thread::available_parallelism()
        .map(|n| n.get() as u32)
        .unwrap_or(4)
}

/// Nice level for inference children (llama-server / bitnet.cpp).
/// Android's main UI thread is not nice 0: display priority is
/// -4, and RenderThread/input work sits in that same boosted
/// band. The previous +1 therefore left a worker masked onto a
/// performance core with only about a quarter of a contested
/// core (CFS weights: UI -4 ≈ 2911, worker +1 ≈ 820), exactly
/// the starvation shape measured in chat (7.5-8.4 decode against
/// the quiet Auto-tune sustained 11.4 at the same 2 threads).
/// -2 (Android foreground) fixed the quarter-share starvation
/// against the UI band. The app's own threads now spread over
/// the efficiency cores during a generation (UiAffinityGuard),
/// but system/display threads still share the performance
/// cores, and at -2 they took ~60% of a contested core while
/// runnable — the ggml barrier waits on that worker every
/// token. Equal display priority -4 shares fairly and is
/// never above the UI band: scroll and frame work must not
/// starve either.
/// Idle cores run at full speed at any nice level, so the
/// quiet benchmark is unaffected; the metadata nice value
/// shows what actually landed.
const INFERENCE_NICE: i32 = -4;

/// Put the engine child at display priority, equal to the UI
/// band and never above it. Best-effort with honest fallbacks:
/// a sandbox/SELinux/rlimit refusal of -4 tries the old
/// foreground -2, then -1, then 0, and never fails the load.
/// The actual value is read back for status/chat metadata
/// instead of assuming the request landed.
#[cfg(unix)]
fn prioritise_inference_child(child: &Child) {
    for nice in [INFERENCE_NICE, -2, -1, 0] {
        // SAFETY: plain libc call with the child's pid.
        let rc = unsafe { libc::setpriority(libc::PRIO_PROCESS, child.id() as libc::id_t, nice) };
        if rc == 0 {
            return;
        }
    }
}
#[cfg(not(unix))]
fn prioritise_inference_child(_child: &Child) {}

/// Actual nice value of the loaded inference child from
/// `/proc/<pid>/stat` field 19 (Linux/Android). The comm field
/// is parenthesised and may contain spaces/parentheses, so parse
/// after its last ')'. None when unreadable — never guessed.
fn child_nice(model: &LoadedModel) -> Option<i32> {
    let pid = model.child.as_ref()?.id();
    let stat = std::fs::read_to_string(format!("/proc/{pid}/stat")).ok()?;
    parse_proc_stat_nice(&stat)
}

fn parse_proc_stat_nice(stat: &str) -> Option<i32> {
    let after_comm = stat.rsplit_once(')')?.1;
    // Fields after comm start at field 3 (state); nice is field
    // 19, i.e. index 16 in this remainder.
    let nice = after_comm.split_whitespace().nth(16)?.parse::<i32>().ok()?;
    (-20..=19).contains(&nice).then_some(nice)
}

/// Cores a loaded model's decode pool is actually masked to
/// (empty when topology is unknown/homogeneous). Reported in
/// the `perf_cores` metadata field for compatibility; with an
/// explicit thread count past the big cluster it includes the
/// efficiency cores the pool widened onto, so the metadata
/// shows the real placement, not just the big cores. SDT
/// reports the mask read back from its child process, so a
/// refused pin shows the cores that really ran.
fn masked_cores(model: &LoadedModel) -> Vec<u32> {
    if model.engine == "sdt-server" {
        return model.applied_cores.clone();
    }
    mask_cores(host_topology(), decode_threads_for(model))
}

/// Build the llama-server command-line arguments for a load. Pure, so
/// tests can assert the forwarding without spawning a server.
#[cfg(test)]
fn server_args(req: &LoadRequest, internal_port: u16, cores: u32) -> Vec<String> {
    server_args_topology(req, internal_port, &CpuTopology::homogeneous(cores))
}

/// Physical parallel decode slots on the loaded model. The app
/// lets any number of chats generate at once (user, 2026-12-25:
/// unlimited chats, each slower as more share); the server
/// decodes this many sequences truly simultaneously with
/// continuous batching and queues the rest FIFO inside
/// llama-server, so every chat progresses in turns instead of
/// being rejected. 8 slots at phone thread counts is already
/// far past the point where per-chat speed is a trickle.
pub(crate) const PARALLEL_SLOTS: u32 = 8;

/// KV pool budget across all slots. With `--kv-unified` the
/// pool is shared: each sequence uses only its actual tokens,
/// so the pool — not slots × ctx — is the RAM cost. The pool
/// grows from the requested per-chat ctx toward slots × ctx
/// only while the estimated KV bytes stay inside this budget,
/// so a large model at large ctx keeps today's KV footprint
/// instead of multiplying it into an OOM on a 12 GB phone.
pub(crate) const KV_POOL_BUDGET_BYTES: u64 = 768 * 1024 * 1024;

/// KV bytes per token from GGUF metadata (f16 K+V), or None
/// when the metadata does not say — never guessed.
pub(crate) fn kv_bytes_per_token(path: &str) -> Option<u64> {
    let info = vibe_local_core::gguf::parse_file(Path::new(path)).ok()?;
    let layers = info.block_count.filter(|v| *v > 0)?;
    let heads = info.head_count.filter(|v| *v > 0)?;
    let kv_heads = info.head_count_kv.filter(|v| *v > 0)?;
    let emb = info.embedding_length.filter(|v| *v > 0)?;
    let head_dim = emb / heads;
    if head_dim == 0 {
        return None;
    }
    Some(2 * layers * kv_heads * head_dim * 2)
}

/// Total KV pool tokens for `slots` parallel sequences at
/// per-chat `ctx`: at least ctx (today's footprint, shared),
/// at most slots × ctx, and never past the byte budget when
/// the per-token cost is known.
pub(crate) fn kv_pool_ctx(ctx: u32, slots: u32, kv_bytes: Option<u64>) -> u32 {
    if slots <= 1 {
        return ctx;
    }
    let wanted = ctx.saturating_mul(slots);
    let Some(per_token) = kv_bytes.filter(|v| *v > 0) else {
        return ctx;
    };
    let affordable = (KV_POOL_BUDGET_BYTES / per_token) as u32;
    wanted.min(affordable.max(ctx))
}

fn server_args_topology(
    req: &LoadRequest,
    internal_port: u16,
    topology: &CpuTopology,
) -> Vec<String> {
    // Parallel chats: embedding loads and speculative/draft
    // loads stay single-slot (draft verification across slots
    // is unverified on device); every other chat load decodes
    // PARALLEL_SLOTS sequences at once over a shared KV pool.
    let slots = if req.embedding || req.draft_model_path.is_some() {
        1
    } else {
        PARALLEL_SLOTS
    };
    let pool_ctx = kv_pool_ctx(req.ctx, slots, kv_bytes_per_token(&req.path));
    let mut args = vec![
        "-m".to_string(),
        req.path.clone(),
        "--host".to_string(),
        "127.0.0.1".to_string(),
        "--port".to_string(),
        internal_port.to_string(),
        "-ngl".to_string(),
        req.ngl.to_string(),
        "-c".to_string(),
        pool_ctx.to_string(),
        "-np".to_string(),
        slots.to_string(),
    ];
    if slots > 1 {
        args.push("--kv-unified".into());
    }
    if let Some(n) = req.n_batch {
        args.push("--batch-size".into());
        args.push(n.to_string());
    }
    if let Some(n) = req.n_ubatch {
        args.push("--ubatch-size".into());
        args.push(n.to_string());
    }
    // Always explicit: the server default saturates every core and
    // the UI stutters while generating (see resolve_threads).
    let threads = resolve_threads_topology(req.n_threads, topology);
    let threads_batch = resolve_batch_threads_topology(req.n_threads, topology);
    args.push("--threads".into());
    args.push(threads.to_string());
    args.push("--threads-batch".into());
    args.push(threads_batch.to_string());
    // Keep the pool on the performance cores (see CpuTopology):
    // without the mask the scheduler migrates a worker onto an
    // efficiency core whenever the chat UI wakes, and the ggml
    // barrier makes every token wait for it.
    if let Some(mask) = cpu_mask(topology, threads) {
        args.push("--cpu-mask".into());
        args.push(mask);
        // Strict one-worker-per-core placement only when the
        // workers fit the cores; past that the mask alone
        // bounds the pool and workers share.
        if threads <= topology.cores {
            args.push("--cpu-strict".into());
            args.push("1".into());
        }
    }
    if let Some(mask) = cpu_mask(topology, threads_batch) {
        args.push("--cpu-mask-batch".into());
        args.push(mask);
        if threads_batch <= topology.cores {
            args.push("--cpu-strict-batch".into());
            args.push("1".into());
        }
    }
    if req.use_mlock == Some(true) {
        args.push("--mlock".into());
    }
    if req.use_mmap == Some(false) {
        args.push("--no-mmap".into());
    }
    if let Some(mode) = &req.flash_attn {
        args.push("--flash-attn".into());
        args.push(mode.clone());
    }
    if let Some(t) = &req.cache_type_k {
        args.push("--cache-type-k".into());
        args.push(t.clone());
    }
    if let Some(t) = &req.cache_type_v {
        args.push("--cache-type-v".into());
        args.push(t.clone());
    }
    if let Some(draft) = &req.draft_model_path {
        args.push("--spec-draft-model".into());
        args.push(draft.clone());
        args.push("--spec-draft-ngl".into());
        args.push(req.draft_ngl.unwrap_or(0).to_string());
        args.push("--spec-draft-n-max".into());
        args.push(req.draft_max.unwrap_or(DEFAULT_DRAFT_MAX).to_string());
        if let Some(t) = &req.spec_type {
            args.push("--spec-type".into());
            args.push(t.clone());
        }
    }
    if let Some(mmproj) = &req.mmproj_path {
        args.push("--mmproj".into());
        args.push(mmproj.clone());
    }
    if req.embedding {
        args.push("--embedding".into());
    }
    if let Some(pooling) = &req.pooling {
        args.push("--pooling".into());
        args.push(pooling.clone());
    }
    args
}

/// Partial `-ngl` for a hybrid load: the requested fraction of
/// the model's blocks, rounded to whole layers and clamped so
/// at least one layer stays on the CPU (a hybrid run that
/// offloads everything is a GPU run, not hybrid). None when the
/// GGUF carries no usable block count — the caller then falls
/// back honestly instead of guessing a layer count.
fn hybrid_ngl(block_count: Option<u64>, fraction: f64) -> Option<u32> {
    let blocks = block_count.filter(|b| *b > 0)?;
    let blocks_u32 = u32::try_from(blocks).unwrap_or(u32::MAX);
    let wanted = (blocks as f64 * fraction).round() as u32;
    Some(wanted.clamp(1, blocks_u32.saturating_sub(1).max(1)))
}

/// Load with speculative-decoding fallback: a chat load whose
/// draft cannot load (missing/incompatible file, server exit)
/// retries once without the draft and says so in device_note —
/// chat keeps working, never silently speculative. Benchmark
/// loads set draft_required and get the error instead, so a
/// speculative run can never be a plain run in disguise.
/// Cancellation never falls back.
fn load_model(
    req: &LoadRequest,
    config: &EngineConfig,
    micro: &MicroEval,
    on_stage: Option<&LoadStageCallback>,
    generation: u64,
) -> anyhow::Result<LoadedModel> {
    match load_model_inner(req, config, micro, on_stage, generation) {
        Ok(model) => Ok(model),
        Err(e) => {
            if req.draft_model_path.is_none() || req.draft_required || load_cancelled() {
                return Err(e);
            }
            eprintln!("[vibe-engine] speculative draft load failed, retrying without draft: {e}");
            let mut retry = req.clone();
            retry.draft_model_path = None;
            retry.draft_ngl = None;
            retry.draft_max = None;
            retry.draft_backend = None;
            retry.spec_type = None;
            let mut model = load_model_inner(&retry, config, micro, on_stage, generation)?;
            let note =
                format!("Speculative decoding unavailable ({e}); loaded without the draft model");
            model.device_note = Some(match model.device_note.take() {
                Some(existing) => format!("{note}. {existing}"),
                None => note,
            });
            Ok(model)
        }
    }
}

fn load_model_inner(
    req: &LoadRequest,
    config: &EngineConfig,
    micro: &MicroEval,
    on_stage: Option<&LoadStageCallback>,
    generation: u64,
) -> anyhow::Result<LoadedModel> {
    CURRENT_LOAD_GEN.with(|g| g.set(generation));
    emit_stage(on_stage, "starting");
    // Fail fast on a bad advanced parameter before touching the disk.
    req.validate()?;
    // Thread count is the user's choice, 1..=256, never capped
    // (2026-12-27) — warn only when it oversubscribes the cores.
    if let Some(n) = req.n_threads
        && n > host_topology().cores
    {
        eprintln!(
            "[vibe-engine] warning: n_threads {n} exceeds {} cores; honouring it exactly, generation may slow down",
            host_topology().cores
        );
    }
    // SDT/NPU kinds are a configuration error here, not a fallback:
    // silently serving a model on the wrong runtime would produce
    // wrong results. Llama and Bitnet are both real sidecar engines.
    if let Some(kind) = &req.backend_kind
        && !matches!(kind, BackendKind::Llama | BackendKind::Bitnet)
    {
        anyhow::bail!(
            "backend {kind} execution is not wired yet; only llama.cpp and bitnet.cpp serve models"
        );
    }
    let path = PathBuf::from(&req.path);
    anyhow::ensure!(path.is_file(), "model file not found: {}", req.path);
    // Validate the GGUF header before committing to a load.
    let info = vibe_local_core::gguf::parse_file(&path)?;
    // Auto-route when the caller did not force an engine: BitNet
    // models to bitnet.cpp, everything else (incl. ternary TQ/Bonsai
    // llama.cpp packings) to llama.cpp.
    let kind = req
        .backend_kind
        .unwrap_or_else(|| crate::bitnet::route_backend(&info, &path));
    // Normalize/validate the backend before anything routes on it:
    // unknown strings fail here, explicit cpu can no longer reach
    // the NPU, and every stored request below is effective.
    let mut req = req.normalized()?;
    if req.ctx == 0 {
        req.ctx = auto_context(
            &info,
            &req,
            &vibe_local_core::hardware::HardwareProbe::scan(),
        );
        eprintln!("[vibe-engine] auto context window: {} tokens", req.ctx);
    }
    // An explicit ctx (the app-wide context-length setting) is
    // capped at the trained length too, not just the auto pick:
    // see cap_ctx_to_trained.
    if let Some(trained) = info.context_length.filter(|c| *c > 0) {
        req.ctx = cap_ctx_to_trained(req.ctx, trained);
    }
    if let Some(draft) = &req.draft_model_path {
        let draft_path = PathBuf::from(draft);
        anyhow::ensure!(draft_path.is_file(), "draft model file not found: {draft}");
        anyhow::ensure!(
            draft_path != path,
            "draft model must be a different, smaller model than the main model"
        );
        let draft_info = vibe_local_core::gguf::parse_file(&draft_path)?;
        // DFlash2 detection: Liquid's GGUF carries architecture
        // "dflash" plus selector lookup tensors; the filename
        // also names DFlash2. Either signal fills --spec-type
        // draft-dflash2 unless the caller chose a type itself.
        if req.spec_type.is_none()
            && draft_info.architecture.eq_ignore_ascii_case("dflash")
            && (draft_info
                .tensors
                .iter()
                .any(|t| t.name.starts_with("selector_"))
                || draft.to_ascii_lowercase().contains("dflash2"))
        {
            req.spec_type = Some("draft-dflash2".into());
        }
        // Tokenizer compatibility: speculative decoding needs a
        // shared vocabulary. When both GGUFs state a vocab size
        // and they differ, fail here with a clear reason (chat
        // falls back without the draft) instead of a server exit.
        let vocab = |info: &vibe_local_core::gguf::GgufInfo| {
            info.kv
                .get(&format!("{}.vocab_size", info.architecture))
                .and_then(|v| v.as_u64())
        };
        if let (Some(main_vocab), Some(draft_vocab)) = (vocab(&info), vocab(&draft_info)) {
            anyhow::ensure!(
                main_vocab == draft_vocab,
                "draft model vocabulary ({draft_vocab}) does not match the main model ({main_vocab}); speculative decoding needs a draft from the same model family"
            );
        }
        // Hybrid draft: half the draft layers on GPU, computed
        // from the draft's own block count. Unknown block count
        // downgrades the draft to CPU honestly (status reports
        // the backend that ran).
        if req.draft_backend.as_deref() == Some("hybrid") {
            match hybrid_ngl(draft_info.block_count, 0.5) {
                Some(ngl) => req.draft_ngl = Some(ngl as i32),
                None => {
                    req.draft_backend = Some("cpu".into());
                    req.draft_ngl = Some(0);
                }
            }
        }
    }
    if let Some(mmproj) = &req.mmproj_path {
        let mmproj_path = PathBuf::from(mmproj);
        anyhow::ensure!(mmproj_path.is_file(), "mmproj file not found: {mmproj}");
        vibe_local_core::gguf::parse_file(&mmproj_path)?;
    }
    let _ = micro.ingest(&info.architecture);
    check_load_cancelled()?;

    if kind == BackendKind::Bitnet {
        // SDT is CPU only whatever backend was requested: the
        // load downgrades honestly in device_note instead of
        // failing. BitNet hybrid stays an error, as before.
        anyhow::ensure!(
            req.backend != "hybrid" || crate::bitnet::is_sdt(&info),
            "Hybrid (CPU+GPU) is unavailable for BitNet models: bitnet.cpp is CPU only"
        );
        let model = load_bitnet_model(
            req,
            config,
            info.context_length,
            crate::bitnet::is_sdt(&info),
            crate::bitnet::sdt_needs_qwen3_template(&info),
            on_stage,
        )?;
        emit_stage(on_stage, "ready");
        return Ok(model);
    }

    // Vulkan routing FIRST, before the CPU binary is even looked
    // up: an explicit backend="vulkan" load (chat backend override
    // or the benchmark selector) spawns the Vulkan binary with
    // --device Vulkan0, and spawn verifies from stderr that the
    // device engaged and layers offloaded — a healthy CPU run is
    // a failure here, not a Vulkan result. If Vulkan cannot engage
    // (binary not packaged, no usable device/driver, no offload),
    // fall back honestly: CPU binary if present, else the builtin
    // micro-eval, with the reason in device_note and the stored
    // request rewritten to the CPU request that actually ran.
    // Chat keeps working; the benchmark layer refuses to label
    // that run Vulkan (it checks status.device/backend). A missing
    // CPU binary must not pre-empt this: Vulkan present + CPU
    // absent still routes to Vulkan.
    if req.backend == "vulkan" || req.backend == "hybrid" {
        let hybrid = req.backend == "hybrid";
        let label = if hybrid { "Hybrid" } else { "Vulkan" };
        // Hybrid: partial -ngl from the requested fraction of
        // the GGUF block count (benchmark selector 25/50/75%).
        // An explicit partial ngl with no fraction (chat backend
        // override "hybrid" + GPU layers setting) is honoured
        // as-is; no fraction and no partial ngl means half.
        let mut spawn_req = req.clone();
        let prepared: anyhow::Result<()> = if hybrid {
            match spawn_req.gpu_offload_fraction {
                Some(fraction) => match hybrid_ngl(info.block_count, fraction) {
                    Some(ngl) => {
                        spawn_req.ngl = ngl;
                        Ok(())
                    }
                    None => Err(anyhow::anyhow!(
                        "model layer count unavailable in GGUF metadata; cannot compute a partial GPU offload"
                    )),
                },
                None if (1..99).contains(&spawn_req.ngl) => Ok(()),
                None => match hybrid_ngl(info.block_count, 0.5) {
                    Some(ngl) => {
                        spawn_req.ngl = ngl;
                        spawn_req.gpu_offload_fraction = Some(0.5);
                        Ok(())
                    }
                    None => Err(anyhow::anyhow!(
                        "model layer count unavailable in GGUF metadata; cannot compute a partial GPU offload"
                    )),
                },
            }
        } else {
            Ok(())
        };
        let attempt = match prepared {
            Err(e) => Err(e),
            Ok(()) => match find_vulkan_llama_server(
                config.vulkan_llama_server_path.as_ref(),
                config.android_lib_dir.as_deref(),
            ) {
                Some(vb) => {
                    spawn_llama_server(&spawn_req, config, &vb, SpawnDevice::Vulkan, on_stage)
                }
                None => Err(anyhow::anyhow!(
                    "Vulkan llama-server binary not packaged/configured \
                     (no packaged {LLAMA_SERVER_VULKAN_ANDROID_LIB}, no explicit \
                     Vulkan path/{VULKAN_LLAMA_SERVER_ENV}); refusing to spawn \
                     the CPU binary under a {label} label"
                )),
            },
        };
        match attempt {
            Ok((child, stderr_tail, effective, engagement)) => {
                // Measured fraction from the log's N/M, never
                // the requested number. Hybrid must prove a
                // partial offload: buffer-only proof (no M) or
                // a full offload is not hybrid, so it falls
                // back to CPU honestly instead of wearing the
                // label (the benchmark layer then refuses).
                let fraction = engagement.as_ref().and_then(|e| e.offload_fraction());
                if hybrid && !fraction.is_some_and(|f| f > 0.0 && f < 1.0) {
                    kill_child_bounded(child);
                    let note = "Hybrid load failed (partial GPU offload not proven in \
                                llama-server log); running on CPU"
                        .to_string();
                    return load_cpu_fallback(req.cpu_fallback(), config, on_stage, note);
                }
                emit_stage(on_stage, "ready");
                return Ok(LoadedModel {
                    req: effective,
                    child: Some(child),
                    stderr_tail: Some(stderr_tail),
                    device: Some("Vulkan".into()),
                    device_note: None,
                    gpu_offload_fraction: fraction,
                    gpu_layers_offloaded: engagement.as_ref().map(|e| e.offloaded_layers),
                    gpu_layers_total: engagement.as_ref().and_then(|e| e.total_layers),
                    engine: "llama-server".into(),
                    applied_cores: Vec::new(),
                    capabilities: ModalCapabilities::default(),
                    load_secs: None,

                    last_activity: Instant::now(),
                });
            }
            Err(e) if load_cancelled() => return Err(e),
            Err(e) => {
                eprintln!("[vibe-engine] {label} load failed, CPU fallback: {e}");
                let cpu_req = req.cpu_fallback();
                return load_cpu_fallback(
                    cpu_req,
                    config,
                    on_stage,
                    format!("{label} load failed ({e}); running on CPU"),
                );
            }
        }
    }

    let Some(binary) = find_llama_server(
        config.llama_server_path.as_ref(),
        config.android_lib_dir.as_deref(),
    ) else {
        // Builtin fallback: no weights to load, ready at once. The
        // stored request is the CPU request the micro-eval actually
        // is; a non-CPU request that lands here says so in the note
        // instead of keeping its label.
        let note = (req.backend != "cpu").then(|| {
            format!(
                "{} load unavailable (no llama-server binary); running on CPU (builtin micro-eval)",
                req.backend
            )
        });
        emit_stage(on_stage, "ready");
        let mut builtin_req = req.cpu_fallback();
        // The micro-eval has no draft: status must not report one.
        builtin_req.draft_model_path = None;
        builtin_req.draft_ngl = None;
        builtin_req.draft_max = None;
        builtin_req.draft_backend = None;
        builtin_req.spec_type = None;
        return Ok(LoadedModel {
            req: builtin_req,
            child: None,
            stderr_tail: None,
            device: Some("CPU".into()),
            device_note: note,
            gpu_offload_fraction: None,
            gpu_layers_offloaded: None,
            gpu_layers_total: None,
            engine: "builtin-microeval".into(),
            applied_cores: Vec::new(),
            capabilities: ModalCapabilities::default(),
            load_secs: None,

            last_activity: Instant::now(),
        });
    };

    // Snapdragon Hexagon NPU routing: detected + enabled +
    // supported quant + packaged HTP libs -> --device HTP0.
    // Anything else is CPU with the reason in status when hardware
    // was detected. No detection (e.g. MediaTek) = CPU unchanged,
    // no note. Explicit cpu/vulkan/cuda/metal arrive here with
    // use_npu already forced off by normalization, so they can
    // never engage the NPU; auto ("") and explicit hexagon can.
    let hexagon = crate::hexagon::detect(config.android_lib_dir.as_deref());
    let decision = crate::hexagon::decide(req.use_npu.unwrap_or(true), &hexagon, &info.quant);
    let (child, stderr_tail, mut effective, engagement, device, device_note) = match decision {
        crate::hexagon::NpuDecision::UseHexagon => {
            match spawn_llama_server(&req, config, &binary, SpawnDevice::Hexagon, on_stage) {
                Ok((child, tail, mut effective, engagement)) => {
                    // The stored backend is what engaged, even when
                    // the request was auto ("cpu" label).
                    effective.backend = "hexagon".into();
                    (
                        child,
                        tail,
                        effective,
                        engagement,
                        Some("HTP0".to_string()),
                        None,
                    )
                }
                Err(e) if load_cancelled() => return Err(e),
                Err(e) => {
                    // Honest CPU fallback: the reason stays visible
                    // in engine status, never a silent pretend, and
                    // the stored request is the CPU one that ran.
                    eprintln!("[vibe-engine] Hexagon NPU load failed, CPU fallback: {e}");
                    let note = format!("{} load failed ({e}); running on CPU", hexagon.label());
                    let cpu_req = req.cpu_fallback();
                    let (child, tail, effective, engagement) =
                        spawn_llama_server(&cpu_req, config, &binary, SpawnDevice::Cpu, on_stage)?;
                    (
                        child,
                        tail,
                        effective,
                        engagement,
                        Some("CPU".to_string()),
                        Some(note),
                    )
                }
            }
        }
        crate::hexagon::NpuDecision::UseCpu { note } => {
            // Hexagon did not engage: a Hexagon draft would run
            // on CPU here, so relabel it before spawning.
            let mut cpu_req = req.clone();
            if cpu_req.draft_backend.as_deref() == Some("hexagon") {
                cpu_req.draft_backend = Some("cpu".into());
                cpu_req.draft_ngl = Some(0);
            }
            let (child, tail, effective, engagement) =
                spawn_llama_server(&cpu_req, config, &binary, SpawnDevice::Cpu, on_stage)?;
            (
                child,
                tail,
                effective,
                engagement,
                Some("CPU".to_string()),
                note,
            )
        }
    };
    // CUDA/Metal honesty: those loads spawn the regular binary and
    // rely on it having the backend compiled in. Only stderr proof
    // (using device CUDA0/MTL0 + layers offloaded) keeps the label;
    // without it the process is running on CPU and the stored
    // request/device say CPU, with the reason in the note. (No
    // respawn needed: -ngl was ignored or partially applied by a
    // binary without the device, and the relabel describes the
    // run that exists.)
    let (device, device_note) = if matches!(effective.backend.as_str(), "cuda" | "metal") {
        match &engagement {
            Some(eng) => (Some(eng.device.clone()), device_note),
            None => {
                let note = format!(
                    "{} did not engage (no device/offload in llama-server log); running on CPU",
                    effective.backend
                );
                eprintln!("[vibe-engine] {note}");
                effective = effective.cpu_fallback();
                (Some("CPU".to_string()), Some(note))
            }
        }
    } else {
        (device, device_note)
    };
    let gpu_offload_fraction = if device.as_deref() == Some("HTP0") {
        Some(1.0)
    } else if matches!(effective.backend.as_str(), "cuda" | "metal") {
        engagement.as_ref().and_then(|e| e.offload_fraction())
    } else {
        None
    };
    let (gpu_layers_offloaded, gpu_layers_total) =
        if matches!(effective.backend.as_str(), "cuda" | "metal") {
            (
                engagement.as_ref().map(|e| e.offloaded_layers),
                engagement.as_ref().and_then(|e| e.total_layers),
            )
        } else {
            (None, None)
        };
    emit_stage(on_stage, "ready");
    Ok(LoadedModel {
        req: effective,
        child: Some(child),
        stderr_tail: Some(stderr_tail),
        device,
        device_note,
        gpu_offload_fraction,
        gpu_layers_offloaded,
        gpu_layers_total,
        engine: "llama-server".into(),
        applied_cores: Vec::new(),
        capabilities: ModalCapabilities::default(),
        load_secs: None,

        last_activity: Instant::now(),
    })
}

/// Spawn the honest CPU fallback for a failed Vulkan load: the CPU
/// binary when one resolves, else the builtin micro-eval (labeled
/// as such, with the Vulkan failure still in the note). The stored
/// request is `cpu_req`, the request that actually ran.
fn load_cpu_fallback(
    cpu_req: LoadRequest,
    config: &EngineConfig,
    on_stage: Option<&LoadStageCallback>,
    note: String,
) -> anyhow::Result<LoadedModel> {
    match find_llama_server(
        config.llama_server_path.as_ref(),
        config.android_lib_dir.as_deref(),
    ) {
        Some(binary) => {
            let (child, stderr_tail, effective, _engagement) =
                spawn_llama_server(&cpu_req, config, &binary, SpawnDevice::Cpu, on_stage)?;
            emit_stage(on_stage, "ready");
            Ok(LoadedModel {
                req: effective,
                child: Some(child),
                stderr_tail: Some(stderr_tail),
                device: Some("CPU".into()),
                device_note: Some(note),
                gpu_offload_fraction: None,
                gpu_layers_offloaded: None,
                gpu_layers_total: None,
                engine: "llama-server".into(),
                applied_cores: Vec::new(),
                capabilities: ModalCapabilities::default(),
                load_secs: None,

                last_activity: Instant::now(),
            })
        }
        None => {
            emit_stage(on_stage, "ready");
            Ok(LoadedModel {
                req: cpu_req,
                child: None,
                stderr_tail: None,
                device: Some("CPU".into()),
                device_note: Some(format!(
                    "{note} (builtin micro-eval; no llama-server binary)"
                )),
                gpu_offload_fraction: None,
                gpu_layers_offloaded: None,
                gpu_layers_total: None,
                engine: "builtin-microeval".into(),
                applied_cores: Vec::new(),
                capabilities: ModalCapabilities::default(),
                load_secs: None,

                last_activity: Instant::now(),
            })
        }
    }
}

/// Which compute device a llama-server spawn must engage. Vulkan
/// and Hexagon get an explicit `--device` (an absent device makes
/// llama.cpp exit at startup instead of silently running CPU);
/// Cpu spawns get no device argument and GPU visibility hidden.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SpawnDevice {
    Cpu,
    Hexagon,
    Vulkan,
}

/// Spawn llama-server and poll /health until the model is
/// resident. Returns the child, its stderr tail, the EFFECTIVE
/// request that was spawned (ngl bumped to full offload for
/// Hexagon/Vulkan when unset), and the stderr engagement proof
/// for GPU backends.
///
/// Health is not engagement: for Vulkan this fails (killing the
/// child) unless stderr proves `using device Vulkan0` plus
/// layers offloaded, so the caller can fall back honestly instead
/// of labeling a CPU run Vulkan. For cuda/metal the proof is
/// returned for the caller to relabel on absence. Hexagon relies
/// on `--device HTP0` failing loudly when the device is absent
/// (on-device log format is unverified, so no parse gate there).
fn spawn_llama_server(
    req: &LoadRequest,
    config: &EngineConfig,
    binary: &Path,
    device: SpawnDevice,
    on_stage: Option<&LoadStageCallback>,
) -> anyhow::Result<(Child, StderrTail, LoadRequest, Option<DeviceEngagement>)> {
    emit_stage(on_stage, "starting");
    #[cfg(unix)]
    ensure_executable(binary);
    let mut effective = req.clone();
    if device != SpawnDevice::Cpu && effective.ngl == 0 {
        effective.ngl = 99;
    }
    let mut cmd = Command::new(binary);
    for arg in server_args_topology(&effective, config.internal_port, host_topology()) {
        cmd.arg(arg);
    }
    match device {
        SpawnDevice::Hexagon => {
            cmd.arg("--device").arg("HTP0");
            if let Some(dir) = &config.android_lib_dir {
                cmd.env("ADSP_LIBRARY_PATH", dir);
            }
        }
        SpawnDevice::Vulkan => {
            cmd.arg("--device").arg("Vulkan0");
        }
        SpawnDevice::Cpu => {}
    }
    if device != SpawnDevice::Cpu {
        // Explicit device + full offload is the choice; llama.cpp's
        // --fit auto-adjustment must not second-guess it (on
        // unified-memory Mali it can only shrink the offload).
        cmd.arg("--fit").arg("off");
    }
    if device == SpawnDevice::Vulkan || matches!(effective.backend.as_str(), "cuda" | "metal") {
        // Engagement proof lives in LLAMA_LOG_INFO lines
        // (`using device Vulkan0`, `offloaded N/N layers to GPU`),
        // but llama.cpp maps GGML_LOG_LEVEL_INFO to verbosity
        // TRACE (4) while llama-server's default threshold is
        // INFO (3) — at the default those lines are never
        // printed, so a genuinely engaged Vulkan load on the
        // Nothing Phone (2a) read as healthy-on-CPU twice
        // (2026-12-15). Raise this spawn to trace so the proof
        // the gate below parses actually reaches stderr.
        cmd.arg("--verbosity").arg("4");
    }
    // Ambient LLAMA_ARG_DEVICE must never pick a device for us:
    // the explicit --device above (or its absence) is the choice.
    // GGML_DISABLE_VULKAN likewise must not veto an explicit
    // Vulkan load from the parent environment.
    cmd.env_remove("LLAMA_ARG_DEVICE");
    if device == SpawnDevice::Vulkan {
        cmd.env_remove("GGML_DISABLE_VULKAN");
    }
    cmd.stdout(Stdio::null()).stderr(Stdio::piped());
    // GPU visibility per backend. The Vulkan knob is
    // GGML_VK_VISIBLE_DEVICES (there is no GGML_VK_DEVICE in
    // ggml); empty hides every Vulkan device from CPU/CUDA loads
    // so a draft or stray offload cannot wander onto the GPU.
    match (device, effective.backend.as_str()) {
        (SpawnDevice::Vulkan, _) => {
            cmd.env("GGML_VK_VISIBLE_DEVICES", "0");
            cmd.env("CUDA_VISIBLE_DEVICES", "");
        }
        (_, "cuda") => {
            cmd.env("CUDA_VISIBLE_DEVICES", "0");
            cmd.env("GGML_VK_VISIBLE_DEVICES", "");
        }
        _ => {
            cmd.env("CUDA_VISIBLE_DEVICES", "");
            cmd.env("GGML_VK_VISIBLE_DEVICES", "");
        }
    }
    let mut child = cmd
        .spawn()
        .map_err(|e| anyhow::anyhow!("failed to spawn llama-server: {e}"))?;
    prioritise_inference_child(&child);
    let stderr_tail = capture_stderr(&mut child);
    // Spawned: the health poll below waits while the weights load
    // into memory — that wait IS the loading stage.
    emit_stage(on_stage, "loading");
    let health_url = format!("http://127.0.0.1:{}/health", config.internal_port);
    let deadline = Instant::now() + Duration::from_secs(150);
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(3))
        .build();
    let mut healthy = false;
    while Instant::now() < deadline {
        if load_cancelled() {
            kill_child_bounded(child);
            anyhow::bail!(LOAD_CANCELLED_MSG);
        }
        if let Some(status) = child.try_wait().ok().flatten() {
            anyhow::bail!(
                "llama-server exited during load (status {status}){}",
                stderr_tail_text(&stderr_tail)
            );
        }
        if let Ok(resp) = agent.get(&health_url).call()
            && resp.status() == 200
        {
            healthy = true;
            break;
        }
        std::thread::sleep(Duration::from_millis(500));
    }
    if !healthy {
        kill_child_bounded(child);
        anyhow::bail!(
            "llama-server did not become healthy within 150s{}",
            stderr_tail_text(&stderr_tail)
        );
    }
    // Engagement proof from the server's own log (see
    // parse_device_engagement). Vulkan without proof is a failed
    // load: kill the healthy-but-CPU child so the caller falls
    // back instead of reporting Vulkan.
    let engagement = match device {
        SpawnDevice::Vulkan => {
            match wait_for_engagement(&stderr_tail, "Vulkan", Duration::from_secs(2)) {
                Some(engagement) => Some(engagement),
                None => {
                    let tail = stderr_tail_text(&stderr_tail);
                    kill_child_bounded(child);
                    if load_cancelled() {
                        anyhow::bail!(LOAD_CANCELLED_MSG);
                    }
                    anyhow::bail!(
                        "Vulkan did not engage: llama-server became healthy \
                         without using device Vulkan0 and offloading layers{tail}"
                    );
                }
            }
        }
        SpawnDevice::Cpu if effective.backend == "cuda" && effective.ngl > 0 => {
            wait_for_engagement(&stderr_tail, "CUDA", Duration::from_secs(1))
        }
        SpawnDevice::Cpu if effective.backend == "metal" && effective.ngl > 0 => {
            wait_for_engagement(&stderr_tail, "MTL", Duration::from_millis(500))
                .or_else(|| wait_for_engagement(&stderr_tail, "Metal", Duration::from_millis(500)))
        }
        _ => None,
    };
    Ok((child, stderr_tail, effective, engagement))
}

/// SDT n-gram runs only on an explicit "ngram-map-k"
/// request; absent and "none" both stay plain decoding.
fn sdt_ngram_enabled(spec_type: Option<&str>) -> bool {
    spec_type == Some("ngram-map-k")
}

/// Load a BitNet model on the bitnet.cpp sidecar. Same spawn/health
/// pattern as llama-server (bitnet.cpp's server speaks the same
/// OpenAI-compatible API), with honest failure: no binary, an
/// unsupported request shape, or an unhealthy server is a load
/// error — never a fallback to llama-server or micro-eval.
fn load_bitnet_model(
    mut req: LoadRequest,
    config: &EngineConfig,
    trained_context: Option<u64>,
    is_sdt: bool,
    sdt_qwen3_template: bool,
    on_stage: Option<&LoadStageCallback>,
) -> anyhow::Result<LoadedModel> {
    let load_started = Instant::now();
    emit_stage(on_stage, "starting");
    // Cap the context at what the model was trained for: BitNet
    // b1.58 2B4T has max_position_embeddings=2048, whatever the
    // GGUF header or the app-wide ctx setting (4096) claims.
    // Running -c past the trained range degenerates generation
    // (empty/garbage replies) even when load itself succeeds.
    let cap = if is_sdt {
        // SDT qwen3 keeps its trained context; the 2048 cap is
        // BitNet b1.58 only.
        trained_context.filter(|c| *c > 0).unwrap_or(4096)
    } else {
        trained_context
            .filter(|c| *c > 0)
            .map(|c| c.min(u64::from(crate::bitnet::BITNET_MAX_CTX)))
            .unwrap_or(u64::from(crate::bitnet::BITNET_MAX_CTX))
    };
    if u64::from(req.ctx) > cap {
        req.ctx = cap as u32;
    }
    // Floor: the reply cap alone is 512 tokens, so a tiny/zero
    // ctx from settings would leave no room for the prompt and
    // the budget math saturates to an empty/truncated prompt.
    if req.ctx < 1024 {
        req.ctx = cap.min(4096) as u32;
    }
    if is_sdt {
        // SDT chat is text on CPU only. A renamed SDT file is
        // not recognised by filename in the app, so an
        // auto-paired mmproj or a global draft/embedding
        // default can still ride the load request; drop them
        // here instead of failing the load. The stored request
        // then honestly shows none of them ran.
        req.mmproj_path = None;
        req.draft_model_path = None;
        req.draft_ngl = None;
        req.draft_backend = None;
        // n-gram speculative decoding is off by default:
        // ordinary chat acceptance does not repay the verify
        // work, so only an explicit caller spec_type of
        // "ngram-map-k" (code/edit work or the user's own
        // switch) turns it on. No draft model rides along;
        // draft_max records m=4 so status and timings report
        // the shape that ran.
        if sdt_ngram_enabled(req.spec_type.as_deref()) {
            req.spec_type = Some("ngram-map-k".into());
            req.draft_max = Some(4);
        } else {
            req.spec_type = None;
            req.draft_max = None;
        }
        req.embedding = false;
    } else if req.mmproj_path.is_some() || req.draft_model_path.is_some() || req.embedding {
        anyhow::bail!(
            "bitnet.cpp does not serve vision/draft/embedding loads;              load this model on llama.cpp instead"
        );
    }
    if let Some(api) = crate::bitnet::android_api_level()
        && api < crate::bitnet::BITNET_MIN_ANDROID_API
    {
        anyhow::bail!(
            "BitNet needs Android 9 (API {}) or newer; this device is API {api}",
            crate::bitnet::BITNET_MIN_ANDROID_API
        );
    }
    let Some(binary) = crate::bitnet::resolve_server_path(
        config.bitnet_server_path.as_ref(),
        config.android_lib_dir.as_deref(),
    ) else {
        anyhow::bail!(
            "bitnet.cpp server binary not found: this is a BitNet model and              only bitnet.cpp can serve it. Set {}, put {} on PATH, or use              an APK with the packaged {}",
            crate::bitnet::BITNET_SERVER_ENV,
            crate::bitnet::BITNET_SERVER_BIN,
            crate::bitnet::BITNET_SERVER_ANDROID_LIB
        );
    };
    // The packaged sidecar is I2_S-only (BITNET_ARM_TL1=OFF in
    // CI); a TL1 file would fail deep inside the server with an
    // opaque tensor error. Say so plainly instead. A user-built
    // binary (env/explicit/PATH) may have TL1, so only gate the
    // packaged one.
    let packaged = config
        .android_lib_dir
        .as_deref()
        .is_some_and(|dir| binary.starts_with(dir));
    // The packaged sidecar is the SDT-patched build (ChukarAI/BitNet
    // sdt/stage-6): it serves SDT qwen3 models and BitNet I2_S from
    // the same binary, so SDT chat loads here directly.
    let file_name = std::path::Path::new(&req.path)
        .file_name()
        .map(|n| n.to_string_lossy().to_ascii_lowercase())
        .unwrap_or_default();
    if packaged && (file_name.contains("-tl1") || file_name.contains("_tl1")) {
        anyhow::bail!(
            "this is a TL1 BitNet file; the packaged bitnet.cpp build serves I2_S only. Use the I2_S GGUF of this model instead"
        );
    }
    #[cfg(unix)]
    ensure_executable(&binary);
    let mut cmd = Command::new(&binary);
    let topology = host_topology();
    // SDT runs 2 decode / 6 prefill by default, or the exact
    // explicit thread count (see sdt_threads). BitNet keeps the
    // topology defaults: prefill
    // spreads wider than decode (see
    // resolve_bitnet_batch_threads_topology); the batch mask then
    // only applies when that count still fits the perf cores.
    let (threads, threads_batch) = if is_sdt {
        sdt_threads_topology(req.n_threads, topology)
    } else {
        (
            resolve_threads_for_host(req.n_threads),
            resolve_bitnet_batch_threads_for_host(req.n_threads),
        )
    };
    for arg in crate::bitnet::server_args(
        &req.path,
        config.internal_port,
        req.ctx,
        threads,
        threads_batch,
        cpu_mask(topology, threads).as_deref(),
        // No batch mask argument for SDT: the child-process
        // pin below bounds every pool to the decode cores, so
        // a batch mask could only widen what the pin allows.
        if is_sdt {
            None
        } else {
            cpu_mask(topology, threads_batch)
        }
        .as_deref(),
        // Strict placement only when workers fit the cores;
        // past that the mask alone bounds the pool.
        threads <= topology.cores,
        threads_batch <= topology.cores,
        // Exact batch shape, never the fork's silent default:
        // SDT prefills one 512-token micro-batch at a time (a
        // short chat prompt is a single ubatch, so prefill is
        // one pass over the weights, not per-token batches).
        // An explicit user batch/ubatch is honoured; the
        // ubatch never exceeds the batch it rides in.
        if is_sdt {
            Some(req.n_batch.unwrap_or(512))
        } else {
            req.n_batch
        },
        if is_sdt {
            Some(req.n_ubatch.unwrap_or(512).min(req.n_batch.unwrap_or(512)))
        } else {
            req.n_ubatch
        },
        // Explicit Qwen3 template only when the SDT GGUF
        // carries none of its own; a file with an embedded
        // template keeps it untouched.
        if sdt_qwen3_template {
            eprintln!(
                "[vibe-engine] sdt load: no tokenizer.chat_template in GGUF, \
                 explicit Qwen3 chat template applied"
            );
            Some(crate::bitnet::SDT_QWEN3_CHAT_TEMPLATE)
        } else {
            None
        },
        // SDT n-gram only when explicitly requested (see the
        // req rewrite above): map-k lookup n=3, draft m=4.
        // BitNet proper keeps the plain path.
        if is_sdt && req.spec_type.as_deref() == Some("ngram-map-k") {
            eprintln!("[vibe-engine] sdt load: ngram-map-k speculative on (n=3, m=4)");
            Some((3, 4))
        } else {
            if is_sdt {
                eprintln!("[vibe-engine] sdt load: ngram speculative off");
            }
            None
        },
    ) {
        cmd.arg(arg);
    }
    // Same env hygiene as the llama spawn: ambient device env
    // must never steer the fork, and --fit must not shrink the
    // ctx we chose (status would report a fictional window).
    cmd.arg("--fit").arg("off");
    cmd.env_remove("LLAMA_ARG_DEVICE");
    cmd.env("GGML_VK_VISIBLE_DEVICES", "");
    cmd.stdout(Stdio::null()).stderr(Stdio::piped());
    // Enforce the SDT decode mask on the child process itself
    // (see sdt_child_affinity_cores): --cpu-mask alone never
    // reached a threadpool in the packaged server, and the
    // child otherwise inherits whatever mask the spawning
    // app thread carried, efficiency cores included.
    let affinity_cores = if is_sdt {
        sdt_child_affinity_cores(topology, req.n_threads)
    } else {
        Vec::new()
    };
    pin_child_affinity(&mut cmd, &affinity_cores);
    let mut child = cmd
        .spawn()
        .map_err(|e| anyhow::anyhow!("failed to spawn bitnet.cpp server: {e}"))?;
    prioritise_inference_child(&child);
    // Read the mask back from the child: metadata must show
    // the cores that actually stuck, not the intended ones.
    let applied_cores = if is_sdt {
        let actual = thread_affinity(child.id() as i32).unwrap_or_default();
        if actual != affinity_cores {
            eprintln!(
                "[vibe-engine] SDT affinity intended {affinity_cores:?}, child runs on {actual:?}"
            );
        }
        actual
    } else {
        Vec::new()
    };
    let stderr_tail = capture_stderr(&mut child);
    emit_stage(on_stage, "loading");
    let health_url = format!("http://127.0.0.1:{}/health", config.internal_port);
    let health_secs = if is_sdt { 600 } else { 150 };
    let deadline = Instant::now() + Duration::from_secs(health_secs);
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(3))
        .build();
    let mut healthy = false;
    while Instant::now() < deadline {
        if load_cancelled() {
            kill_child_bounded(child);
            anyhow::bail!(LOAD_CANCELLED_MSG);
        }
        if let Some(status) = child.try_wait().ok().flatten() {
            anyhow::bail!(
                "bitnet.cpp server exited during load (status {status}){}",
                stderr_tail_text(&stderr_tail)
            );
        }
        if let Ok(resp) = agent.get(&health_url).call()
            && resp.status() == 200
        {
            healthy = true;
            break;
        }
        std::thread::sleep(Duration::from_millis(500));
    }
    if !healthy {
        kill_child_bounded(child);
        anyhow::bail!(
            "sidecar server did not become healthy within {health_secs}s{}",
            stderr_tail_text(&stderr_tail)
        );
    }
    // Exact stage record for the next phone test: spawn ->
    // health-ready elapsed (model load + SDT weight conversion
    // happen inside the child before /health turns 200, so
    // neither is inside the first prefill's prompt_ms), the
    // thread shape actually spawned, and the affinity read
    // back from the child. One line, no guessing from metadata.
    eprintln!(
        "[vibe-engine] {} load ready in {:.2}s threads={} threads_batch={} ctx={} affinity_intended={affinity_cores:?} affinity_applied={applied_cores:?}",
        if is_sdt { "sdt" } else { "bitnet" },
        load_started.elapsed().as_secs_f64(),
        threads,
        threads_batch,
        req.ctx,
    );
    // Status/chat surfaces read `backend` + `engine`: name the real
    // engine so Settings/System Monitor show bitnet, not llama.
    // A GPU/NPU/offload request is not silently dropped: the
    // downgrade is named in device_note (llama Vulkan fallback
    // does the same).
    let device_note = if matches!(
        req.backend.as_str(),
        "vulkan" | "cuda" | "metal" | "hexagon" | "npu" | "hybrid"
    ) || req.ngl > 0
    {
        Some(format!(
            "{} runs on CPU only; requested backend '{}' was not used",
            if is_sdt { "SDT" } else { "BitNet" },
            req.backend
        ))
    } else {
        None
    };
    req.backend = if is_sdt {
        "cpu".into()
    } else {
        "bitnet".into()
    };
    req.backend_kind = Some(BackendKind::Bitnet);
    Ok(LoadedModel {
        req,
        child: Some(child),
        stderr_tail: Some(stderr_tail),
        device: Some("CPU".into()),
        device_note,
        gpu_offload_fraction: None,
        gpu_layers_offloaded: None,
        gpu_layers_total: None,
        engine: if is_sdt {
            "sdt-server".into()
        } else {
            "bitnet-server".into()
        },
        applied_cores,
        capabilities: ModalCapabilities::default(),
        load_secs: Some(load_started.elapsed().as_secs_f64()),

        last_activity: Instant::now(),
    })
}

/// Build the llama-server `/v1/chat/completions` request body for one
/// generation. Kept as a pure function so tests can assert the forwarding
/// without a live server.
///
/// Sampling: absent fields resolve against the canonical defaults
/// (temperature 0.7, top_p 0.8, top_k 20, repeat_penalty 1.12), with the
/// Gemma 4 QAT overlay for matching models — see
/// [`SamplingParams::resolve_for_model`]. This is an INTENTIONAL change
/// from the old default body (`temperature: 0.0`, no other sampling
/// keys): the old body is reproduced only when the caller explicitly
/// passes those values. Min P and the two OpenAI-style penalties are
/// sent only when explicitly set. Messages go through the canonical
/// `vibe-local-types` form and serialize back role-first, so the
/// `messages` array is byte-identical to the old body for every message
/// the canonical types represent exactly.
fn chat_completions_body(
    messages: &[ChatMessage],
    max_tokens: u32,
    sampling: &SamplingParams,
    model_id: &str,
) -> serde_json::Value {
    let resolved = sampling.resolve_for_model(model_id);
    let wire_messages: Vec<serde_json::Value> =
        messages.iter().map(ChatMessage::to_wire_value).collect();
    let mut body = serde_json::json!({
        "messages": wire_messages,
        "max_tokens": max_tokens,
        // Explicit, never the fork's default: reuse the slot KV
        // for the common prefix so a follow-up turn prefills
        // only its new tokens. The BitNet /completion body has
        // always sent this; the chat body relied on the server
        // default, which is exactly the kind of silent shape
        // that turns a 39-token prefill into a full re-prefill
        // when a fork changes its default.
        "cache_prompt": true,
        // Unreachable fallback: resolution always sets temperature from
        // the canonical defaults. It mirrors that default so the body
        // stays well-formed if the table ever shrinks.
        "temperature": resolved.temperature.unwrap_or(0.7),
        "stream": false,
    });
    if let Some(v) = resolved.top_p {
        body["top_p"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.top_k {
        body["top_k"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.min_p {
        body["min_p"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.repeat_penalty {
        body["repeat_penalty"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.presence_penalty {
        body["presence_penalty"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.frequency_penalty {
        body["frequency_penalty"] = serde_json::json!(v);
    }
    if let Some(v) = resolved.seed {
        body["seed"] = serde_json::json!(v);
    }
    // Sampler order is a decode-speed decision on a phone: the
    // server default runs penalties first, which hash-looks-up
    // every vocabulary token (~128k) on the server's main thread
    // before top-k shrinks the candidate set to 20. Running
    // top-k first makes penalties/top-p/temperature operate on
    // the surviving candidates only. The benchmark's greedy
    // probe never pays the enabled-penalty scan, which is one
    // reason quiet benchmark decode outran chat decode at the
    // same threads/cores. Only reorder when a real top-k bound
    // exists; without one the default order is left untouched.
    if resolved.top_k.is_some_and(|k| k > 0) {
        let mut samplers = vec!["top_k"];
        if resolved.repeat_penalty.is_some()
            || resolved.presence_penalty.is_some()
            || resolved.frequency_penalty.is_some()
        {
            samplers.push("penalties");
        }
        if resolved.top_p.is_some() {
            samplers.push("top_p");
        }
        if resolved.min_p.is_some() {
            samplers.push("min_p");
        }
        samplers.push("temperature");
        body["samplers"] = serde_json::json!(samplers);
    }
    if let Some(effort) = &resolved.reasoning_effort {
        match effort.as_str() {
            // Switch templates: boolean template kwarg. "off"
            // also covers the LFM3 off level.
            "off" | "on" => {
                body["chat_template_kwargs"] =
                    serde_json::json!({ "enable_thinking": effort == "on" });
                // A reasoning cap rides even when off: SDT sends
                // budget 0 as a second lock beside
                // enable_thinking=false, for templates/forks
                // that ignore the kwarg (a plain "Hi" still
                // spent 132 tokens thinking on device).
                if let Some(cap) = resolved.reasoning_budget_tokens {
                    body["reasoning_budget_tokens"] = serde_json::json!(cap);
                }
            }
            _ => {
                // Named level: send the effort AND the reasoning
                // token cap when one was set. The effort tells
                // the template how hard to think (LFM3's
                // template ignores it and reads enable_thinking,
                // sent alongside); the cap is what actually
                // stops the thinking so answer room remains —
                // effort alone let a small model think past the
                // whole reply budget and answer nothing
                // (2026-12-13 reaction question).
                body["reasoning_effort"] = serde_json::json!(effort);
                body["chat_template_kwargs"] = serde_json::json!({
                    "enable_thinking": effort != "none",
                    "reasoning_effort": effort,
                });
                if let Some(cap) = resolved.reasoning_budget_tokens {
                    body["reasoning_budget_tokens"] = serde_json::json!(cap);
                }
            }
        }
    }
    body
}

/// One chat turn's raw outcome: (reply text, completion
/// tokens, prompt tokens, prompt tok/s, decode tok/s,
/// prefill tokens, prefill seconds, finish reason,
/// reasoning tokens beside the content, decode tokens,
/// decode seconds).
type ChatOutcome = (String, u64, u64, f64, f64, u64, f64, String, u64, u64, f64);

/// BitNet chat via raw `/completion` with the model's own template
/// (see `crate::bitnet::completion_prompt` for why the OpenAI chat
/// endpoint is not used). When a delta sink is present the request
/// STREAMS: the previous non-streaming shape held the UI on
/// "Reading..." with zero tokens for the entire generation
/// (225 s on device, Stop ineffective) because the only reply
/// object arrived after prefill + up to 512 I2_S decode tokens.
/// Empty content retries once with a minimal last-user-only
/// prompt; a second empty is an honest error quoting the server
/// detail/stderr, never silence. Returns (outcome, cancelled).
fn bitnet_chat(
    model: &LoadedModel,
    messages: &[ChatMessage],
    max_tokens: u32,
    sampling: &SamplingParams,
    port: u16,
    strip: bool,
    on_delta: Option<&ChatDeltaCallback>,
) -> anyhow::Result<(ChatOutcome, bool)> {
    let pairs: Vec<(String, String)> = messages
        .iter()
        .map(|m| (m.role.clone(), m.content.clone()))
        .collect();
    let resolved = sampling.resolve_for_model("bitnet");
    let defaults = crate::bitnet::CompletionSampling::default();
    let completion_sampling = crate::bitnet::CompletionSampling {
        temperature: resolved.temperature.unwrap_or(defaults.temperature),
        top_p: resolved.top_p.unwrap_or(defaults.top_p),
        top_k: resolved.top_k.unwrap_or(defaults.top_k),
        repeat_penalty: resolved.repeat_penalty.unwrap_or(defaults.repeat_penalty),
    };
    // One attempt: (final chunk JSON, raw content, cancelled).
    let attempt =
        |pairs: &[(String, String)]| -> anyhow::Result<(serde_json::Value, String, bool)> {
            let (prompt, n_predict) =
                crate::bitnet::completion_prompt(pairs, model.req.ctx, max_tokens);
            eprintln!(
                "[vibe-engine] bitnet completion: prompt_chars={} n_predict={} ctx={} stream={}",
                prompt.len(),
                n_predict,
                model.req.ctx,
                on_delta.is_some()
            );
            let url = format!("http://127.0.0.1:{port}/completion");
            let mut agent = ureq::AgentBuilder::new().timeout_connect(Duration::from_secs(10));
            if on_delta.is_some() {
                // 1s read timeout turns the blocking SSE read
                // into a cancel poll during prefill (see
                // read_completion_sse). Non-streaming keeps no
                // read timeout: the single reply legitimately
                // arrives after the whole generation.
                agent = agent.timeout_read(Duration::from_secs(1));
            }
            let resp = agent
                .build()
                .post(&url)
                .send_json(crate::bitnet::completion_body(
                    &prompt,
                    n_predict,
                    completion_sampling,
                    on_delta.is_some(),
                ));
            let resp = match resp {
                Ok(resp) => resp,
                Err(ureq::Error::Status(code, resp)) => {
                    let detail = resp
                        .into_json::<serde_json::Value>()
                        .ok()
                        .and_then(|json| {
                            json["error"]["message"]
                                .as_str()
                                .or_else(|| json["error"].as_str())
                                .map(str::to_string)
                        })
                        .unwrap_or_else(|| "no error detail from server".to_string());
                    let tail = model
                        .stderr_tail
                        .as_ref()
                        .map(stderr_tail_text)
                        .unwrap_or_default();
                    anyhow::bail!("bitnet-server chat request failed (HTTP {code}): {detail}{tail}")
                }
                Err(e) => {
                    let tail = model
                        .stderr_tail
                        .as_ref()
                        .map(stderr_tail_text)
                        .unwrap_or_default();
                    anyhow::bail!("bitnet-server chat request failed: {e}{tail}")
                }
            };
            match on_delta {
                Some(cb) => {
                    // A fork that ignores `stream` answers plain JSON;
                    // honour it instead of failing the reply.
                    let is_sse = resp
                        .header("content-type")
                        .is_some_and(|ct| ct.contains("text/event-stream"));
                    if is_sse {
                        let streamed =
                            read_completion_sse(BufReader::new(resp.into_reader()), strip, cb)?;
                        let content = streamed.content;
                        let json = streamed
                            .final_chunk
                            .unwrap_or_else(|| serde_json::json!({ "content": content }));
                        Ok((json, content, streamed.cancelled))
                    } else {
                        let json: serde_json::Value = resp.into_json()?;
                        let content = json["content"].as_str().unwrap_or("").to_string();
                        emit_single_delta(Some(cb), &content, strip);
                        Ok((json, content, false))
                    }
                }
                None => {
                    let json: serde_json::Value = resp.into_json()?;
                    let content = json["content"].as_str().unwrap_or("").to_string();
                    Ok((json, content, false))
                }
            }
        };
    let (mut json, raw, mut cancelled) = attempt(&pairs)?;
    let mut text = raw.trim().to_string();
    // Retry only when literally nothing was emitted: a
    // whitespace-only first attempt already put deltas in the
    // bubble, and the retry would append a second reply to it.
    if raw.is_empty() && !cancelled {
        // Minimal retry: last user turn only, no system/history —
        // isolates template/context overload from a dead engine.
        if let Some(last_user) = pairs.iter().rev().find(|(r, _)| r == "user") {
            eprintln!("[vibe-engine] bitnet empty reply, retrying minimal prompt");
            let (retry_json, retry_raw, retry_cancelled) =
                attempt(std::slice::from_ref(last_user))?;
            json = retry_json;
            cancelled = retry_cancelled;
            text = retry_raw.trim().to_string();
        }
    }
    if text.is_empty() && !cancelled {
        let tail = model
            .stderr_tail
            .as_ref()
            .map(stderr_tail_text)
            .unwrap_or_default();
        anyhow::bail!(
            "bitnet-server returned an empty reply twice (stop_type: {}){tail}",
            json["stop_type"].as_str().unwrap_or("unknown")
        );
    }
    let tokens = json["tokens_predicted"]
        .as_u64()
        .unwrap_or_else(|| tokenize(&text).len() as u64);
    let prompt_tokens = json["tokens_evaluated"].as_u64().unwrap_or(0);
    let (prefill_tokens, prefill_secs, prompt_speed) = timing_rate(
        json["timings"]["prompt_n"].as_u64(),
        json["timings"]["prompt_ms"].as_f64(),
    );
    let (decode_tokens, decode_secs, decode_speed) = timing_rate(
        json["timings"]["predicted_n"].as_u64(),
        json["timings"]["predicted_ms"].as_f64(),
    );
    let finish = if json["stop_type"].as_str() == Some("limit")
        || json["truncated"].as_bool() == Some(true)
    {
        "length".to_string()
    } else {
        "stop".to_string()
    };
    Ok((
        (
            text,
            tokens,
            prompt_tokens,
            prompt_speed,
            decode_speed,
            prefill_tokens,
            prefill_secs,
            finish,
            0,
            decode_tokens,
            decode_secs,
        ),
        cancelled,
    ))
}

/// One chat turn's generation controls, bundled for [`chat_with`].
struct ChatTurn<'a> {
    strip: bool,
    max_tokens: u32,
    sampling: &'a SamplingParams,
    on_delta: Option<&'a ChatDeltaCallback>,
}

fn chat_with(
    model: &LoadedModel,
    messages: &[ChatMessage],
    turn: &ChatTurn,
    micro: &MicroEval,
    port: u16,
) -> anyhow::Result<ChatReply> {
    let (strip, max_tokens, sampling, on_delta) =
        (turn.strip, turn.max_tokens, turn.sampling, turn.on_delta);
    // SDT chat shape, enforced in the engine so every client
    // gets it: minimal recent-conversation prompt (short
    // profile system turn, no tool or agent machinery),
    // thinking off, short reply cap,
    // think blocks stripped. The app builds the same minimal
    // payload; this is the backstop, not a second opinion.
    let sdt = model.engine == "sdt-server";
    if sdt
        && messages.iter().any(|m| {
            m.content_parts.as_ref().is_some_and(|parts| {
                parts.as_array().is_some_and(|arr| {
                    arr.iter()
                        .any(|part| part["type"].as_str().is_some_and(|t| t != "text"))
                })
            })
        })
    {
        anyhow::bail!("this SDT model cannot see images or hear audio; send text only");
    }
    let sdt_messages;
    let messages = if sdt {
        sdt_messages = sdt_chat_messages(messages);
        eprintln!(
            "[vibe-engine] sdt chat: turns={} prompt_chars={} max_tokens={} thinking=off",
            sdt_messages.len(),
            sdt_messages
                .iter()
                .map(|m| m.content.chars().count())
                .sum::<usize>(),
            max_tokens.min(crate::bitnet::SDT_MAX_TOKENS),
        );
        &sdt_messages
    } else {
        messages
    };
    let strip = strip || sdt;
    let max_tokens = if sdt {
        max_tokens.min(crate::bitnet::SDT_MAX_TOKENS)
    } else {
        max_tokens
    };
    let sdt_sampling;
    let sampling = if sdt {
        // SDT sampling is fixed, not the general preset: the
        // degraded quant at temperature 0.7 with repeat
        // penalty 1.12 wandered into nonsense math on a plain
        // "Hi". Qwen3 non-thinking shape (0.7/0.8/20) with the
        // repeat penalty removed, reasoning budget 0 as the
        // second think lock. Seed stays the user's.
        sdt_sampling = SamplingParams {
            temperature: Some(0.7),
            top_p: Some(0.8),
            top_k: Some(20),
            min_p: None,
            repeat_penalty: Some(1.0),
            presence_penalty: None,
            frequency_penalty: None,
            seed: sampling.seed,
            reasoning_effort: Some("off".to_string()),
            reasoning_budget_tokens: Some(0),
        };
        &sdt_sampling
    } else {
        sampling
    };
    let start = Instant::now();
    // (reply text, completion tokens, prompt tokens, prompt tok/s,
    // decode tok/s, prefill tokens, prefill seconds, finish reason,
    // reasoning tokens reported beside the content, cancelled).
    let (
        text,
        tokens,
        prompt_tokens,
        prompt_speed,
        decode_speed,
        prefill_tokens,
        prefill_secs,
        finish_reason,
        reasoning_tokens,
        cancelled,
        draft_tokens,
        draft_accepted,
        decode_tokens,
        decode_secs,
    ) = if model.engine == "bitnet-server" {
        // Streamed like llama.cpp (raw /completion SSE): tokens
        // reach the UI as they decode and Stop closes the stream.
        let (
            (
                text,
                tokens,
                prompt_tokens,
                prompt_speed,
                decode_speed,
                prefill_tokens,
                prefill_secs,
                finish,
                reasoning,
                decode_tokens,
                decode_secs,
            ),
            cancelled,
        ) = bitnet_chat(model, messages, max_tokens, sampling, port, strip, on_delta)?;
        (
            text,
            tokens,
            prompt_tokens,
            prompt_speed,
            decode_speed,
            prefill_tokens,
            prefill_secs,
            finish,
            reasoning,
            cancelled,
            None,
            None,
            decode_tokens,
            decode_secs,
        )
    } else if model.engine != "builtin-microeval" {
        let url = format!("http://127.0.0.1:{port}/v1/chat/completions");
        // The model id for the Gemma 4 QAT overlay is the file stem of
        // the loaded model (e.g. `gemma-4-4b-it-qat-Q4_0`); the full
        // path is the fallback when the stem is unavailable.
        let model_id = Path::new(&model.req.path)
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or(model.req.path.as_str());
        let mut body = chat_completions_body(messages, max_tokens, sampling, model_id);
        if on_delta.is_some() {
            body["stream"] = serde_json::json!(true);
            // Ask for the usage chunk at the end of the stream
            // so token counts stay server-reported; servers
            // that ignore it fall back to the same estimates
            // as the non-streaming path.
            body["stream_options"] = serde_json::json!({"include_usage": true});
        }
        // No total/read cap: generation on a phone can take many
        // minutes. Connect still fails fast if the server is dead.
        // SDT streaming mirrors the BitNet path: a 1 s read
        // timeout turns the blocking SSE read into a cancel poll
        // during the long prefill, so Stop works before the
        // first token (see read_chat_sse). Non-streaming keeps
        // no read timeout: the single reply legitimately arrives
        // after the whole generation.
        let mut agent = ureq::AgentBuilder::new().timeout_connect(Duration::from_secs(10));
        if sdt && on_delta.is_some() {
            agent = agent.timeout_read(Duration::from_secs(1));
        }
        let resp = agent.build().post(&url).send_json(body);
        let resp = match resp {
            Ok(resp) => resp,
            // The server's own error (e.g. an unsupported chat
            // template in the BitNet GGUF) arrives as JSON in the
            // HTTP error body; ureq's `?` would discard it and the
            // user would see a generic failure — or, before this,
            // effectively silence. Quote it, plus the stderr tail.
            Err(ureq::Error::Status(code, resp)) => {
                let detail = resp
                    .into_json::<serde_json::Value>()
                    .ok()
                    .and_then(|json| {
                        json["error"]["message"]
                            .as_str()
                            .or_else(|| json["error"].as_str())
                            .map(str::to_string)
                    })
                    .unwrap_or_else(|| "no error detail from server".to_string());
                let tail = model
                    .stderr_tail
                    .as_ref()
                    .map(stderr_tail_text)
                    .unwrap_or_default();
                anyhow::bail!(
                    "{} chat request failed (HTTP {code}): {detail}{tail}",
                    model.engine
                );
            }
            Err(e) => {
                let tail = model
                    .stderr_tail
                    .as_ref()
                    .map(stderr_tail_text)
                    .unwrap_or_default();
                anyhow::bail!("{} chat request failed: {e}{tail}", model.engine);
            }
        };
        if let Some(on_delta) = on_delta {
            let streamed = read_chat_sse(BufReader::new(resp.into_reader()), strip, on_delta)?;
            let reasoning_tokens = tokenize(&streamed.reasoning).len() as u64;
            // Length cut spent thinking: the partial thinking
            // is the reply, shown with a truncated note, not
            // a red error (user, 2026-12-27).
            let streamed_content = if streamed.content.trim().is_empty()
                && streamed.finish_reason == "length"
                && !streamed.reasoning.trim().is_empty()
            {
                streamed.reasoning.clone()
            } else {
                streamed.content.clone()
            };
            if !streamed.cancelled && streamed_content.trim().is_empty() {
                anyhow::bail!("{}", empty_reply_error(&streamed.finish_reason));
            }
            let usage_json = serde_json::json!({
                "usage": streamed.usage,
                "timings": streamed.timings,
            });
            let (
                prompt_tokens,
                mut tokens,
                prompt_speed,
                decode_speed,
                prefill_tokens,
                prefill_secs,
                decode_tokens,
                decode_secs,
            ) = parse_llama_chat_usage(&usage_json, &flatten_prompt_text(messages));
            let (draft_tokens, draft_accepted) = parse_draft_stats(&usage_json["timings"]);
            if let Some(line) =
                speculative_cost_log(draft_tokens, draft_accepted, decode_tokens, decode_secs)
            {
                eprintln!("{line}");
            }
            if tokens == 0 {
                // No usage chunk (cancelled before it, or a
                // server that ignores include_usage): estimate
                // from the text actually received, like the
                // builtin path does.
                tokens = tokenize(&streamed_content).len() as u64 + reasoning_tokens;
            }
            (
                streamed_content,
                tokens,
                prompt_tokens,
                prompt_speed,
                decode_speed,
                prefill_tokens,
                prefill_secs,
                streamed.finish_reason,
                reasoning_tokens,
                streamed.cancelled,
                draft_tokens,
                draft_accepted,
                decode_tokens,
                decode_secs,
            )
        } else {
            let json: serde_json::Value = resp.into_json()?;
            let text = json["choices"][0]["message"]["content"]
                .as_str()
                .unwrap_or("")
                .to_string();
            let finish = json["choices"][0]["finish_reason"]
                .as_str()
                .unwrap_or("unknown")
                .to_string();
            // Reasoning models may report thinking beside the content;
            // a length cut can spend the whole budget there and leave
            // content empty (the 2026-12-13 screenshot: 1024 tokens,
            // no answer). Count it, never show it as the answer.
            let reasoning_text = json["choices"][0]["message"]["reasoning_content"]
                .as_str()
                .unwrap_or("")
                .to_string();
            let reasoning_tokens = tokenize(&reasoning_text).len() as u64;
            let text = if text.trim().is_empty()
                && finish == "length"
                && !reasoning_text.trim().is_empty()
            {
                reasoning_text
            } else {
                text
            };
            if text.trim().is_empty() {
                // An empty completion rendered as an empty bubble is
                // silence. Name it honestly with the finish reason —
                // and NO stderr tail: the tail at this point is the
                // slot timing printout, not an error cause.
                anyhow::bail!("{}", empty_reply_error(&finish));
            }
            let (
                prompt_tokens,
                tokens,
                prompt_speed,
                decode_speed,
                prefill_tokens,
                prefill_secs,
                decode_tokens,
                decode_secs,
            ) = parse_llama_chat_usage(&json, &flatten_prompt_text(messages));
            let (draft_tokens, draft_accepted) = parse_draft_stats(&json["timings"]);
            if let Some(line) =
                speculative_cost_log(draft_tokens, draft_accepted, decode_tokens, decode_secs)
            {
                eprintln!("{line}");
            }
            (
                text,
                tokens,
                prompt_tokens,
                prompt_speed,
                decode_speed,
                prefill_tokens,
                prefill_secs,
                finish,
                reasoning_tokens,
                false,
                draft_tokens,
                draft_accepted,
                decode_tokens,
                decode_secs,
            )
        }
    } else {
        // Builtin fallback has no chat template: flatten like the Vibe-Link
        // server's extract_prompt (System: prefix + user turns). It is
        // deterministic, so the sampling fields cannot apply and are
        // ignored — never pretend it samples. It does honour max_tokens:
        // the reply is truncated to the token cap.
        let prompt_flat = flatten_prompt_text(messages);
        let text = truncate_to_tokens(&micro.generate_text(&prompt_flat), max_tokens as usize);
        let tokens = tokenize(&text).len() as u64;
        let prompt_tokens = tokenize(&prompt_flat).len() as u64;
        emit_single_delta(on_delta, &text, strip);
        (
            text,
            tokens,
            prompt_tokens,
            0.0,
            0.0,
            0,
            0.0,
            "stop".to_string(),
            0,
            false,
            None,
            None,
            0,
            0.0,
        )
    };
    let elapsed = start.elapsed().as_secs_f64();
    // Count the thinking before stripping removes it — the visible
    // reply below no longer contains the think block.
    let thinking_tokens = think_tokens(&text) + reasoning_tokens;
    let stripped = if strip {
        strip_think(&text)
    } else {
        text.clone()
    };
    // Length cut spent entirely inside <think>: show that
    // partial text with the truncated note instead of a red
    // error (user, 2026-12-27). Other empty shapes stay errors.
    let text = if stripped.trim().is_empty() && finish_reason == "length" {
        let partial = think_text(&text);
        if partial.is_empty() {
            stripped
        } else {
            partial
        }
    } else {
        stripped
    };
    if !cancelled && text.trim().is_empty() {
        anyhow::bail!("{}", empty_reply_error(&finish_reason));
    }
    // tokens_generated is the non-thinking visible count in
    // BOTH strip modes (the ChatReply contract): thinking is
    // always counted apart, so callers may add the two. With
    // strip off the server completion count includes the
    // thinking, and keeping it here double-counted thinking in
    // the details-line total and the tool-round speed weight.
    // No thinking at all keeps the server's exact count.
    let tokens = if strip || thinking_tokens > 0 {
        tokenize(&strip_think(&text)).len() as u64
    } else {
        tokens
    };
    // Decode speed only (see ChatReply::tok_per_sec): the
    // server's predicted rate when it reported timings, else
    // every generated token — thinking included — over the
    // elapsed time. Visible tokens alone over total elapsed
    // was the 0.4 tok/s screenshot.
    let generated = tokens + thinking_tokens;
    // Recorded basis must reproduce the rate exactly: server
    // predicted pair when present, else generated/elapsed.
    let (decode_tokens, decode_secs, tok_per_sec) =
        if decode_speed > 0.0 && decode_tokens > 0 && decode_secs > 0.0 {
            (
                decode_tokens,
                decode_secs,
                decode_tokens as f64 / decode_secs,
            )
        } else if elapsed > 0.0 && generated > 0 {
            (generated, elapsed, generated as f64 / elapsed)
        } else {
            (0, 0.0, 0.0)
        };
    Ok(ChatReply {
        tok_per_sec,
        decode_tokens,
        decode_secs,
        text,
        tokens_generated: tokens,
        prompt_tokens,
        prompt_tok_per_sec: prompt_speed,
        prefill_tokens,
        prefill_secs,
        elapsed_secs: elapsed,
        backend: model.req.backend.clone(),
        engine: model.engine.clone(),
        model: model.req.path.clone(),
        thinking_tokens,
        truncated: !cancelled && finish_reason == "length",
        cancelled,
        draft_tokens,
        draft_accepted,
        n_threads: Some(decode_threads_for(model)),
        n_threads_batch: Some(batch_threads_for(model)),
        perf_cores: masked_cores(model),
        inference_nice: child_nice(model),
        ui_cores: Vec::new(),
    })
}

/// One inference probe used by Vibe Bench. `stream` requests TTFT measurement.
fn probe(
    model: &LoadedModel,
    prompt: &str,
    n_predict: u32,
    stream: bool,
    micro: &MicroEval,
    port: u16,
) -> anyhow::Result<ProbeOutcome> {
    if model.engine != "builtin-microeval" {
        let url = format!("http://127.0.0.1:{port}/completion");
        let body = serde_json::json!({
            "prompt": prompt,
            "n_predict": n_predict,
            "stream": stream,
            "cache_prompt": false,
            "ignore_eos": true,
            "temperature": 0.0,
        });
        let agent = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(240))
            .build();
        let start = Instant::now();
        let resp = agent.post(&url).send_json(body)?;
        if stream {
            // Read the SSE stream until the first content chunk (TTFT),
            // then drain the rest to let the server finish cleanly.
            use std::io::{BufRead, BufReader};
            let mut reader = BufReader::new(resp.into_reader());
            let mut ttft_ms = None;
            let mut predicted: u64 = 0;
            let mut line = String::new();
            loop {
                line.clear();
                if reader.read_line(&mut line)? == 0 {
                    break;
                }
                let trimmed = line.trim();
                let Some(data) = trimmed.strip_prefix("data: ") else {
                    continue;
                };
                if data == "[DONE]" {
                    break;
                }
                if let Ok(json) = serde_json::from_str::<serde_json::Value>(data) {
                    let content = json["content"].as_str().unwrap_or("");
                    if !content.is_empty() {
                        if ttft_ms.is_none() {
                            ttft_ms = Some(start.elapsed().as_secs_f64() * 1000.0);
                        }
                        predicted += tokenize(content).len() as u64;
                    }
                    if json["stop"].as_bool() == Some(true) {
                        break;
                    }
                }
            }
            let total_ms = start.elapsed().as_secs_f64() * 1000.0;
            let ttft = ttft_ms.unwrap_or(total_ms);
            Ok(ProbeOutcome {
                prompt_tokens: tokenize(prompt).len() as u64,
                prompt_ms: ttft,
                predicted_tokens: predicted.max(1),
                predicted_ms: (total_ms - ttft).max(0.001),
                ttft_ms: Some(ttft),
                text: String::new(),
                draft_tokens: None,
                draft_accepted: None,
            })
        } else {
            let json: serde_json::Value = resp.into_json()?;
            let timings = &json["timings"];
            let prompt_n = timings["prompt_n"]
                .as_u64()
                .unwrap_or_else(|| tokenize(prompt).len() as u64);
            let prompt_ms = timings["prompt_ms"].as_f64().unwrap_or(0.0);
            let predicted_n = timings["predicted_n"].as_u64().unwrap_or(0);
            let predicted_ms = timings["predicted_ms"].as_f64().unwrap_or(0.0);
            let (draft_tokens, draft_accepted) = parse_draft_stats(timings);
            Ok(ProbeOutcome {
                prompt_tokens: prompt_n,
                prompt_ms: prompt_ms.max(0.001),
                predicted_tokens: predicted_n,
                predicted_ms: predicted_ms.max(0.001),
                ttft_ms: None,
                text: json["content"].as_str().unwrap_or("").to_string(),
                draft_tokens,
                draft_accepted,
            })
        }
    } else {
        // Builtin micro-eval: real measured work (ingest + generation).
        let t0 = Instant::now();
        let prompt_tokens = micro.ingest(prompt) as u64;
        let prompt_ms = t0.elapsed().as_secs_f64() * 1000.0;
        let t1 = Instant::now();
        let tokens = micro.generate(prompt, n_predict as usize);
        let predicted_ms = t1.elapsed().as_secs_f64() * 1000.0;
        let text = tokens.join(" ");
        Ok(ProbeOutcome {
            prompt_tokens,
            prompt_ms: prompt_ms.max(0.001),
            predicted_tokens: tokens.len() as u64,
            predicted_ms: predicted_ms.max(0.001),
            ttft_ms: Some(prompt_ms + predicted_ms / tokens.len().max(1) as f64),
            text,
            draft_tokens: None,
            draft_accepted: None,
        })
    }
}

fn embed_with(model: &LoadedModel, inputs: &[String], port: u16) -> anyhow::Result<EmbeddingReply> {
    if model.engine == "bitnet-server" || model.engine == "sdt-server" {
        anyhow::bail!("embeddings are not served by bitnet.cpp; load the model on llama.cpp");
    }
    let prompt_tokens: usize = inputs.iter().map(|t| tokenize(t).len()).sum();
    let vectors = if model.engine == "llama-server" {
        let url = format!("http://127.0.0.1:{port}/v1/embeddings");
        let body = serde_json::json!({ "input": inputs });
        let resp = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(240))
            .build()
            .post(&url)
            .send_json(body)?;
        let json: serde_json::Value = resp.into_json()?;
        let data = json["data"]
            .as_array()
            .ok_or_else(|| anyhow::anyhow!("embeddings: response has no data array"))?;
        anyhow::ensure!(
            data.len() == inputs.len(),
            "embeddings: got {} vectors for {} inputs",
            data.len(),
            inputs.len()
        );
        let mut ordered: Vec<Option<Vec<f32>>> = vec![None; inputs.len()];
        for item in data {
            let idx = item["index"].as_u64().unwrap_or(0) as usize;
            anyhow::ensure!(idx < inputs.len(), "embeddings: index {idx} out of range");
            let vec: Vec<f32> = item["embedding"]
                .as_array()
                .ok_or_else(|| anyhow::anyhow!("embeddings: missing embedding array"))?
                .iter()
                .map(|v| v.as_f64().unwrap_or(0.0) as f32)
                .collect();
            anyhow::ensure!(!vec.is_empty(), "embeddings: empty vector at index {idx}");
            ordered[idx] = Some(vec);
        }
        ordered
            .into_iter()
            .collect::<Option<Vec<_>>>()
            .ok_or_else(|| anyhow::anyhow!("embeddings: missing vector in response"))?
    } else {
        inputs
            .iter()
            .map(|t| crate::microeval::deterministic_embedding(t, crate::microeval::DET_EMBED_DIM))
            .collect()
    };
    Ok(EmbeddingReply {
        vectors,
        prompt_tokens,
        backend: model.req.backend.clone(),
        engine: model.engine.clone(),
        model: model.req.path.clone(),
    })
}

fn run_vibebench(
    model: &mut LoadedModel,
    budget_secs: u64,
    small_probe: bool,
    micro: &MicroEval,
    port: u16,
) -> anyhow::Result<VibeBenchResult> {
    // A benchmark number must come from real inference. The
    // builtin micro-eval is a deterministic stand-in for chat when
    // no llama-server binary exists; timing it and labeling the
    // result CPU (or anything else) would fabricate a submittable
    // device score. Refuse, whatever backend was requested.
    anyhow::ensure!(
        model.engine != "builtin-microeval",
        "benchmark unavailable: no llama-server binary, only the builtin \\
         micro-eval fallback is loaded; refusing to benchmark it as {}",
        model.req.backend
    );
    let model_name = std::path::Path::new(&model.req.path)
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| model.req.path.clone());
    let pid = model.child.as_ref().map(|c| c.id());
    let engine = model.engine.clone();
    // Backend from the device that actually engaged (the stored
    // request is already effective; this keeps the result honest
    // even if a future routing path forgets to rewrite it).
    let backend = match model.device.as_deref() {
        Some("HTP0") => "hexagon".to_string(),
        Some("Vulkan") => "vulkan".to_string(),
        // BitNet runs on CPU; the payload backend enum has no
        // "bitnet" (it made results unsubmittable) — the engine
        // field carries "bitnet-server" as the grouping key.
        Some("CPU") => "cpu".to_string(),
        Some(dev) if dev.starts_with("CUDA") => "cuda".to_string(),
        Some(dev) if dev.starts_with("MTL") || dev.starts_with("Metal") => "metal".to_string(),
        _ => model.req.backend.clone(),
    };
    let sampler = move || -> Option<f64> {
        match pid {
            Some(pid) => util::process_rss_mb(pid),
            None => util::process_rss_mb(std::process::id()),
        }
    };
    let mut result = vibebench::run_with_workload(
        budget_secs,
        &model_name,
        &backend,
        &engine,
        small_probe,
        |prompt, n, stream| probe(model, prompt, n, stream, micro, port),
        sampler,
    )?;
    // Honest ctx: the window this loaded model actually ran with
    // (locked benchmark ctx, capped at the trained length) — so
    // every caller path reports it, not only the CLI bench command.
    result.ctx_size = Some(model.req.ctx).filter(|ctx| *ctx > 0);
    model.last_activity = Instant::now();
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use vibe_local_types::{ChatCompletionMessageContentText, ChatCompletionMessageContentType};

    #[test]
    fn concurrent_chats_share_one_loaded_model() {
        // Unlimited concurrent chats: four generations at once
        // on the same loaded model all complete, and the worker
        // stays responsive (status) while they run.
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: 20198,
            idle_secs: 300,
        });
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let engine = Arc::new(engine);
        let handles: Vec<_> = (0..4)
            .map(|_| {
                let engine = Arc::clone(&engine);
                std::thread::spawn(move || engine.chat("What is 21 * 2?", true, 128))
            })
            .collect();
        assert!(engine.status().unwrap().loaded_model.is_some());
        for handle in handles {
            let reply = handle.join().unwrap().unwrap();
            assert!(reply.text.contains("42"), "got {}", reply.text);
        }
        engine.shutdown();
    }

    #[test]
    fn engine_lifecycle_builtin() {
        // Create a tiny synthetic GGUF so load validates the header.
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();

        let engine = Engine::start(EngineConfig {
            // Force builtin mode even if llama-server exists on PATH.
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: 20199,
            idle_secs: 300,
        });
        // Without a llama-server binary the engine uses builtin micro-eval.
        // If one IS installed this test still passes via the real server path
        // only when the model is valid; tiny synthetic file would fail there,
        // so gate on binary presence.
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.engine, "builtin-microeval");
        assert!(status.loaded_model.is_some());

        let reply = engine.chat("What is 21 * 2?", true, 128).unwrap();
        assert!(reply.text.contains("42"), "got {}", reply.text);
        assert!(reply.tok_per_sec > 0.0);
        assert_eq!(reply.engine, "builtin-microeval");

        engine.unload();
        assert!(engine.status().unwrap().loaded_model.is_none());
        assert!(engine.chat("hello", false, 32).is_err());
        engine.shutdown();
    }

    #[test]
    fn chat_messages_multi_turn_builtin() {
        let engine = Engine::start(EngineConfig::default());
        // Boundary validation happens before the worker is touched.
        assert!(engine.chat_messages(vec![], true, 64).is_err());
        assert!(
            engine
                .chat_messages(vec![ChatMessage::text("tool", "x")], true, 64)
                .is_err()
        );
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(0, 0, "cpu")
            })
            .unwrap();
        let reply = engine
            .chat_messages(
                vec![
                    ChatMessage::text("system", "You are a calculator."),
                    ChatMessage::text("user", "What is 21 * 2?"),
                ],
                true,
                128,
            )
            .unwrap();
        // The builtin fallback flattens turns; with a System prefix the
        // pure-arithmetic path no longer applies, but a reply must exist.
        assert!(!reply.text.is_empty());
        assert_eq!(reply.engine, "builtin-microeval");
        // A single user turn behaves exactly like chat().
        let single = engine
            .chat_messages(
                vec![ChatMessage::text("user", "What is 21 * 2?")],
                true,
                128,
            )
            .unwrap();
        assert!(single.text.contains("42"), "got {}", single.text);
        engine.shutdown();
    }

    #[test]
    fn chat_message_multimodal_parsing_and_serialization() {
        // OpenAI multimodal content array: text extracted, parts kept.
        let payload = serde_json::json!({
            "role": "user",
            "content": [
                {"type": "text", "text": "What is in this image?"},
                {"type": "image_url", "image_url": {"url": "data:image/png;base64,iVBORw0KGgo="}}
            ]
        });
        let msg = ChatMessage::from_openai(&payload).unwrap();
        assert_eq!(msg.role, "user");
        assert_eq!(msg.content, "What is in this image?");
        assert!(msg.content_parts.is_some());
        // Serialization restores the array intact for llama-server.
        let wire = serde_json::to_value(&msg).unwrap();
        assert_eq!(wire["content"], payload["content"]);
        // Deserialization (the JNI chatMessages path) behaves identically.
        let back: ChatMessage = serde_json::from_value(payload.clone()).unwrap();
        assert_eq!(back.content, "What is in this image?");
        assert_eq!(back.content_parts, msg.content_parts);
        // Plain strings stay plain strings end to end.
        let plain = ChatMessage::text("user", "hello");
        let wire = serde_json::to_value(&plain).unwrap();
        assert_eq!(wire["content"], serde_json::json!("hello"));
        let back: ChatMessage = serde_json::from_value(wire).unwrap();
        assert!(back.content_parts.is_none());
        // Malformed parts never panic and contribute no text.
        assert_eq!(
            extract_content_text(&serde_json::json!([
                {"type": "image_url"},
                {"text": 42},
                "junk",
                {"type": "text", "text": "kept"}
            ])),
            "kept"
        );
        assert_eq!(extract_content_text(&serde_json::json!("nope")), "");
    }

    #[test]
    fn sampling_params_validation_ranges() {
        // Boundaries are valid.
        let ok = SamplingParams {
            temperature: Some(0.0),
            top_p: Some(1.0),
            top_k: Some(0),
            min_p: Some(0.0),
            repeat_penalty: Some(2.0),
            presence_penalty: Some(-2.0),
            frequency_penalty: Some(2.0),
            seed: Some(-1),
            reasoning_effort: None,
            reasoning_budget_tokens: None,
        };
        assert!(ok.validate().is_ok());
        let ok = SamplingParams {
            temperature: Some(2.0),
            top_p: Some(0.5),
            top_k: Some(1000),
            min_p: Some(1.0),
            repeat_penalty: Some(0.0),
            presence_penalty: Some(2.0),
            frequency_penalty: Some(-2.0),
            seed: Some(i64::from(u32::MAX)),
            reasoning_effort: None,
            reasoning_budget_tokens: None,
        };
        assert!(ok.validate().is_ok());
        // Default (everything absent) is valid.
        assert!(SamplingParams::default().validate().is_ok());
        // Each field rejects out-of-range values with a field-naming error.
        for (params, field) in [
            (
                SamplingParams {
                    temperature: Some(2.5),
                    ..Default::default()
                },
                "temperature",
            ),
            (
                SamplingParams {
                    temperature: Some(-0.1),
                    ..Default::default()
                },
                "temperature",
            ),
            (
                SamplingParams {
                    temperature: Some(f64::NAN),
                    ..Default::default()
                },
                "temperature",
            ),
            (
                SamplingParams {
                    temperature: Some(f64::INFINITY),
                    ..Default::default()
                },
                "temperature",
            ),
            (
                SamplingParams {
                    top_p: Some(0.0),
                    ..Default::default()
                },
                "top_p",
            ),
            (
                SamplingParams {
                    top_p: Some(1.5),
                    ..Default::default()
                },
                "top_p",
            ),
            (
                SamplingParams {
                    top_k: Some(-1),
                    ..Default::default()
                },
                "top_k",
            ),
            (
                SamplingParams {
                    top_k: Some(1001),
                    ..Default::default()
                },
                "top_k",
            ),
            (
                SamplingParams {
                    min_p: Some(-0.1),
                    ..Default::default()
                },
                "min_p",
            ),
            (
                SamplingParams {
                    min_p: Some(1.1),
                    ..Default::default()
                },
                "min_p",
            ),
            (
                SamplingParams {
                    repeat_penalty: Some(2.1),
                    ..Default::default()
                },
                "repeat_penalty",
            ),
            (
                SamplingParams {
                    presence_penalty: Some(2.1),
                    ..Default::default()
                },
                "presence_penalty",
            ),
            (
                SamplingParams {
                    frequency_penalty: Some(-2.1),
                    ..Default::default()
                },
                "frequency_penalty",
            ),
            (
                SamplingParams {
                    seed: Some(-2),
                    ..Default::default()
                },
                "seed",
            ),
            (
                SamplingParams {
                    seed: Some(i64::from(u32::MAX) + 1),
                    ..Default::default()
                },
                "seed",
            ),
        ] {
            let err = params.validate().unwrap_err();
            assert!(
                err.to_string().contains(field),
                "error for {field} should name it, got {err}"
            );
        }
    }

    #[test]
    fn sampling_params_json_round_trip() {
        // Default serializes to an empty object: absence = today's behavior.
        assert_eq!(
            serde_json::to_value(SamplingParams::default()).unwrap(),
            serde_json::json!({})
        );
        let full = SamplingParams {
            temperature: Some(0.7),
            top_p: Some(0.9),
            top_k: Some(40),
            min_p: Some(0.05),
            repeat_penalty: Some(1.1),
            presence_penalty: Some(0.3),
            frequency_penalty: Some(-0.2),
            seed: Some(42),
            reasoning_effort: None,
            reasoning_budget_tokens: None,
        };
        let wire = serde_json::to_value(&full).unwrap();
        let back: SamplingParams = serde_json::from_value(wire).unwrap();
        assert_eq!(back, full);
        // Extra keys (e.g. max_tokens from the Kotlin object) are ignored.
        let parsed = SamplingParams::from_json_value(
            &serde_json::json!({"temperature": 0.7, "max_tokens": 256, "unknown": 1}),
        )
        .unwrap();
        assert_eq!(parsed.temperature, Some(0.7));
        // Empty/blank input is the default; malformed input is an error.
        assert_eq!(
            SamplingParams::from_json_str("").unwrap(),
            SamplingParams::default()
        );
        assert_eq!(
            SamplingParams::from_json_str("   ").unwrap(),
            SamplingParams::default()
        );
        assert!(SamplingParams::from_json_str("{not json").is_err());
        assert!(SamplingParams::from_json_str(r#"{"temperature": "hot"}"#).is_err());
        assert!(SamplingParams::from_json_str(r#"{"temperature": 5.0}"#).is_err());
    }

    #[test]
    fn chat_completions_body_defaults_are_canonical() {
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            512,
            &SamplingParams::default(),
            "tiny-model",
        );
        // The old default body was `temperature: 0.0` with no other
        // sampling keys. The wired body intentionally differs in exactly
        // four keys: the canonical defaults (0.7/0.8/20/1.12). Min P and
        // the two OpenAI-style penalties stay unset, as the canonical
        // default leaves them unset.
        assert_eq!(
            body,
            serde_json::json!({
                "messages": [{"role": "user", "content": "hi"}],
                "max_tokens": 512,
                // Explicit KV prefix reuse, never the fork default.
                "cache_prompt": true,
                "temperature": 0.7,
                "stream": false,
                "top_p": 0.8,
                "top_k": 20,
                "repeat_penalty": 1.12,
                // top-k first: penalties then scan 20 candidates,
                // not the whole vocabulary (see body builder).
                "samplers": ["top_k", "penalties", "top_p", "temperature"],
            })
        );
        assert!(body.get("min_p").is_none());
        assert!(body.get("presence_penalty").is_none());
        assert!(body.get("frequency_penalty").is_none());
        assert!(body.get("seed").is_none());
    }

    #[test]
    fn chat_completions_body_forwards_sampling() {
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                temperature: Some(0.7),
                top_p: Some(0.9),
                top_k: Some(40),
                min_p: Some(0.05),
                repeat_penalty: Some(1.1),
                presence_penalty: Some(0.3),
                frequency_penalty: Some(-0.2),
                seed: Some(42),
                reasoning_effort: None,
                reasoning_budget_tokens: None,
            },
            "tiny-model",
        );
        assert_eq!(body["temperature"], serde_json::json!(0.7));
        assert_eq!(body["top_p"], serde_json::json!(0.9));
        assert_eq!(body["top_k"], serde_json::json!(40));
        assert_eq!(body["min_p"], serde_json::json!(0.05));
        assert_eq!(body["repeat_penalty"], serde_json::json!(1.1));
        assert_eq!(body["presence_penalty"], serde_json::json!(0.3));
        assert_eq!(body["frequency_penalty"], serde_json::json!(-0.2));
        assert_eq!(body["seed"], serde_json::json!(42));
        assert_eq!(body["max_tokens"], serde_json::json!(256));
    }

    #[test]
    fn chat_completions_body_forwards_model_thinking_level() {
        // Effort-level model: top-level + template kwarg.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                reasoning_effort: Some("high".into()),
                ..Default::default()
            },
            "tiny-model",
        );
        assert_eq!(body["reasoning_effort"], serde_json::json!("high"));
        assert_eq!(
            body["chat_template_kwargs"],
            serde_json::json!({ "enable_thinking": true, "reasoning_effort": "high" })
        );
        // Named level WITH a cap: effort and cap both sent, so
        // the thinking stops and answer room remains.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            2048,
            &SamplingParams {
                reasoning_effort: Some("medium".into()),
                reasoning_budget_tokens: Some(1024),
                ..Default::default()
            },
            "tiny-model",
        );
        assert_eq!(body["reasoning_effort"], serde_json::json!("medium"));
        assert_eq!(body["reasoning_budget_tokens"], serde_json::json!(1024));
        // LFM3 budget level: enable_thinking on + token cap
        // (the effort fields ride along; its template ignores
        // them).
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                reasoning_effort: Some("xhigh".into()),
                reasoning_budget_tokens: Some(14336),
                ..Default::default()
            },
            "LFM3-1.7B-Q4_K_M",
        );
        assert_eq!(
            body["chat_template_kwargs"],
            serde_json::json!({ "enable_thinking": true, "reasoning_effort": "xhigh" })
        );
        assert_eq!(body["reasoning_budget_tokens"], serde_json::json!(14336));
        assert_eq!(body["reasoning_effort"], serde_json::json!("xhigh"));
        // enable_thinking switch model: boolean kwarg only.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                reasoning_effort: Some("off".into()),
                ..Default::default()
            },
            "tiny-model",
        );
        assert!(body.get("reasoning_effort").is_none());
        assert_eq!(
            body["chat_template_kwargs"],
            serde_json::json!({ "enable_thinking": false })
        );
        // Switch model thinking ON carries its reasoning cap.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            4096,
            &SamplingParams {
                reasoning_effort: Some("on".into()),
                reasoning_budget_tokens: Some(2048),
                ..Default::default()
            },
            "MiniCPM5-1B-Q4_K_M",
        );
        assert_eq!(
            body["chat_template_kwargs"],
            serde_json::json!({ "enable_thinking": true })
        );
        assert_eq!(body["reasoning_budget_tokens"], serde_json::json!(2048));
        // Unknown levels are rejected, never forwarded.
        assert!(
            SamplingParams {
                reasoning_effort: Some("turbo".into()),
                ..Default::default()
            }
            .validate()
            .is_err()
        );
    }

    #[test]
    fn chat_completions_body_gemma4_qat_overlay() {
        // Default sampling + a Gemma 4 QAT model: the recommended
        // sampler (1.0/0.95/64) layers over the canonical defaults.
        // repeat_penalty is not a recommended key, so it keeps 1.12.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams::default(),
            "gemma-4-4b-it-qat-Q4_0",
        );
        assert_eq!(body["temperature"], serde_json::json!(1.0));
        assert_eq!(body["top_p"], serde_json::json!(0.95));
        assert_eq!(body["top_k"], serde_json::json!(64));
        assert_eq!(body["repeat_penalty"], serde_json::json!(1.12));
    }

    #[test]
    fn chat_completions_body_gemma4_qat_skipped_when_tuned() {
        // A tuned temperature counts as user-overridden: the overlay is
        // skipped entirely, and the other keys resolve to the canonical
        // defaults, not the recommended ones.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                temperature: Some(1.5),
                ..Default::default()
            },
            "gemma-4-4b-it-qat-Q4_0",
        );
        assert_eq!(body["temperature"], serde_json::json!(1.5));
        assert_eq!(body["top_p"], serde_json::json!(0.8));
        assert_eq!(body["top_k"], serde_json::json!(20));
    }

    #[test]
    fn chat_completions_body_gemma4_qat_applies_for_explicit_defaults() {
        // Explicitly passing exactly the canonical defaults is NOT
        // tuning (has_custom_sampling is false), so the overlay still
        // applies — this is the Kotlin preset's case: it sends the
        // verified defaults explicitly.
        let body = chat_completions_body(
            &[ChatMessage::text("user", "hi")],
            256,
            &SamplingParams {
                temperature: Some(0.7),
                top_p: Some(0.8),
                top_k: Some(20),
                repeat_penalty: Some(1.12),
                ..Default::default()
            },
            "gemma-4-4b-it-qat-Q4_0",
        );
        assert_eq!(body["temperature"], serde_json::json!(1.0));
        assert_eq!(body["top_p"], serde_json::json!(0.95));
        assert_eq!(body["top_k"], serde_json::json!(64));
    }

    #[test]
    fn chat_message_to_canonical_parses_single_modality_part() {
        // The union fix: a text-only part parses into the canonical
        // Text variant (the old intersection form could not).
        let msg = ChatMessage::from_openai(&serde_json::json!({
            "role": "user",
            "content": [{"type": "text", "text": "hi"}],
        }))
        .unwrap();
        let canonical = msg.to_canonical().expect("text part parses");
        assert_eq!(canonical.role, ChatCompletionRole::User);
        assert_eq!(
            canonical.content,
            Some(ChatCompletionMessageContent::Parts(vec![
                ChatCompletionMessageContentPart::Text(ChatCompletionMessageContentText {
                    content_type: ChatCompletionMessageContentType::Text,
                    text: "hi".to_string(),
                })
            ]))
        );
    }

    #[test]
    fn chat_completions_body_messages_are_byte_identical() {
        // Canonical round-trip keeps the wire form: plain strings,
        // single-modality text and image parts serialize back exactly.
        let parts = serde_json::json!([
            {"type": "text", "text": "Look at this"},
            {"type": "image_url", "image_url": {"url": "https://example.invalid/cat.png"}},
        ]);
        let msg = ChatMessage::from_openai(&serde_json::json!({
            "role": "user", "content": parts,
        }))
        .unwrap();
        let body = chat_completions_body(&[msg], 256, &SamplingParams::default(), "tiny-model");
        assert_eq!(body["messages"][0]["content"], parts);
        assert_eq!(body["messages"][0]["role"], serde_json::json!("user"));
    }

    #[test]
    fn chat_completions_body_multi_field_part_stays_verbatim() {
        // A part carrying fields of more than one modality parses as the
        // variant its `type` selects, which would drop the other fields
        // — so the wire form falls back to the verbatim array.
        let parts = serde_json::json!([
            {"type": "text", "text": "Look at this",
             "image_url": {"url": "https://example.invalid/cat.png"}},
        ]);
        let msg = ChatMessage::from_openai(&serde_json::json!({
            "role": "user", "content": parts,
        }))
        .unwrap();
        let body = chat_completions_body(&[msg], 256, &SamplingParams::default(), "tiny-model");
        assert_eq!(body["messages"][0]["content"], parts);
    }

    #[test]
    fn chat_completions_body_unknown_role_stays_verbatim() {
        // No canonical role exists for "developer": the message passes
        // through exactly as before.
        let msg = ChatMessage {
            role: "developer".to_string(),
            content: "hi".to_string(),
            content_parts: None,
        };
        let body = chat_completions_body(&[msg], 256, &SamplingParams::default(), "tiny-model");
        assert_eq!(
            body["messages"][0],
            serde_json::json!({"role": "developer", "content": "hi"})
        );
    }

    #[test]
    fn chat_messages_with_sampling_builtin() {
        let engine = Engine::start(EngineConfig::default());
        // Invalid sampling fails fast, before the worker is touched: no
        // model is loaded here, yet the error names the field.
        let err = engine
            .chat_messages_with_sampling(
                vec![ChatMessage::text("user", "hi")],
                true,
                64,
                SamplingParams {
                    temperature: Some(5.0),
                    ..Default::default()
                },
            )
            .unwrap_err();
        assert!(err.to_string().contains("temperature"), "got {err}");
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(0, 0, "cpu")
            })
            .unwrap();
        // Valid sampling is accepted; the builtin stays deterministic and
        // labeled, and the arithmetic path still works.
        let reply = engine
            .chat_messages_with_sampling(
                vec![ChatMessage::text("user", "What is 21 * 2?")],
                true,
                128,
                SamplingParams {
                    temperature: Some(0.7),
                    top_p: Some(0.9),
                    seed: Some(42),
                    ..Default::default()
                },
            )
            .unwrap();
        assert!(reply.text.contains("42"), "got {}", reply.text);
        assert_eq!(reply.engine, "builtin-microeval");
        // max_tokens IS honoured by the builtin: a long echo reply is cut
        // to the token cap (the worker clamps the floor at 16).
        let long_prompt = "The quick brown fox jumps over the lazy dog. \
            Pack my box with five dozen liquor jugs. \
            How vexingly quick daft zebras jump! \
            What is the weather today?";
        let reply = engine
            .chat_messages_with_sampling(
                vec![ChatMessage::text("user", long_prompt)],
                true,
                16,
                SamplingParams::default(),
            )
            .unwrap();
        assert_eq!(reply.engine, "builtin-microeval");
        assert!(
            tokenize(&reply.text).len() <= 16,
            "reply has {} tokens: {}",
            tokenize(&reply.text).len(),
            reply.text
        );
        assert_eq!(reply.tokens_generated, tokenize(&reply.text).len() as u64);
        engine.shutdown();
    }

    #[test]
    fn parse_llama_chat_usage_reads_usage_and_timings() {
        let json = serde_json::json!({
            "usage": {"prompt_tokens": 17, "completion_tokens": 42, "total_tokens": 59},
            "timings": {"prompt_n": 17, "prompt_ms": 85.0, "predicted_n": 42, "predicted_ms": 4200.0},
        });
        let (
            prompt,
            completion,
            prompt_speed,
            decode_speed,
            prefill_tokens,
            prefill_secs,
            decode_tokens,
            decode_secs,
        ) = parse_llama_chat_usage(&json, "fallback text here");
        assert_eq!(prompt, 17);
        assert_eq!(completion, 42);
        assert!((prompt_speed - 200.0).abs() < 1e-6, "got {prompt_speed}");
        // Decode rate is predicted_n/predicted_ms alone — no
        // prefill time in it (the 0.4 tok/s screenshot).
        assert!((decode_speed - 10.0).abs() < 1e-6, "got {decode_speed}");
        assert_eq!(prefill_tokens, 17);
        assert!((prefill_secs - 0.085).abs() < 1e-9, "got {prefill_secs}");
        // Recorded basis reproduces the rate exactly.
        assert_eq!(decode_tokens, 42);
        assert!((decode_secs - 4.2).abs() < 1e-9, "got {decode_secs}");
        assert!((decode_tokens as f64 / decode_secs - decode_speed).abs() < 1e-9);
    }

    #[test]
    fn parse_llama_chat_usage_falls_back_without_usage_or_timings() {
        // No usage object: prompt tokens fall back to the whitespace
        // estimate of the prompt text; no timings: prompt speed is 0.0
        // (unknown), never a fabricated measurement.
        let json = serde_json::json!({"choices": []});
        let (
            prompt,
            completion,
            prompt_speed,
            decode_speed,
            prefill_tokens,
            prefill_secs,
            decode_tokens,
            decode_secs,
        ) = parse_llama_chat_usage(&json, "one two three four");
        assert_eq!(prompt, 4);
        assert_eq!(completion, 0);
        assert_eq!(prompt_speed, 0.0);
        assert_eq!(decode_speed, 0.0);
        assert_eq!(prefill_tokens, 0);
        assert_eq!(prefill_secs, 0.0);
        assert_eq!(decode_tokens, 0);
        assert_eq!(decode_secs, 0.0);
        // Timings present but prompt_ms is 0: still 0.0, no division.
        let json = serde_json::json!({
            "usage": {"prompt_tokens": 9, "completion_tokens": 3},
            "timings": {"prompt_n": 9, "prompt_ms": 0.0},
        });
        let (
            prompt,
            completion,
            prompt_speed,
            decode_speed,
            prefill_tokens,
            prefill_secs,
            decode_tokens,
            decode_secs,
        ) = parse_llama_chat_usage(&json, "ignored");
        assert_eq!(
            (
                prompt,
                completion,
                prompt_speed,
                decode_speed,
                prefill_tokens
            ),
            (9, 3, 0.0, 0.0, 0)
        );
        assert_eq!(prefill_secs, 0.0);
        assert_eq!(decode_tokens, 0);
        assert_eq!(decode_secs, 0.0);
    }

    #[test]
    fn builtin_chat_reply_carries_prompt_tokens() {
        if find_llama_server(None, None).is_some() {
            return; // builtin-only assertion
        }
        let engine = Engine::start(EngineConfig::default());
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(0, 0, "cpu")
            })
            .unwrap();
        let reply = engine
            .chat_messages_with_sampling(
                vec![ChatMessage::text("user", "What is 21 * 2?")],
                true,
                128,
                SamplingParams::default(),
            )
            .unwrap();
        assert_eq!(reply.engine, "builtin-microeval");
        // "What is 21 * 2?" tokenizes to What/is/21/*/2/? — 6 tokens
        // (the estimator emits each punctuation char as its own token).
        assert_eq!(reply.prompt_tokens, 6);
        // The builtin has no timed prompt pass: unknown, reported 0.0.
        assert_eq!(reply.prompt_tok_per_sec, 0.0);
        assert!(reply.tokens_generated > 0);
        assert!(reply.tok_per_sec > 0.0);
        engine.shutdown();
    }

    #[test]
    fn chat_messages_multimodal_builtin_uses_text_part() {
        if find_llama_server(None, None).is_some() {
            return; // builtin-only assertion
        }
        let engine = Engine::start(EngineConfig::default());
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        let val = b"llama";
        bytes.extend_from_slice(&(val.len() as u64).to_le_bytes());
        bytes.extend_from_slice(val);
        std::fs::write(&model_path, bytes).unwrap();
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(0, 0, "cpu")
            })
            .unwrap();
        let msg = ChatMessage::from_openai(&serde_json::json!({
            "role": "user",
            "content": [
                {"type": "text", "text": "What is 21 * 2?"},
                {"type": "image_url", "image_url": {"url": "data:image/png;base64,iVBORw0KGgo="}}
            ]
        }))
        .unwrap();
        let reply = engine.chat_messages(vec![msg], true, 128).unwrap();
        // The builtin answered from the extracted text part alone.
        assert!(reply.text.contains("42"), "got {}", reply.text);
        assert_eq!(reply.engine, "builtin-microeval");
        engine.shutdown();
    }

    #[test]
    fn load_missing_file_fails() {
        let engine = Engine::start(EngineConfig::default());
        let err = engine
            .load(LoadRequest {
                path: "/nonexistent/model.gguf".into(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap_err();
        assert!(err.to_string().contains("not found"));
        engine.shutdown();
    }

    #[test]
    fn idle_timeout_config() {
        let engine = Engine::start(EngineConfig {
            idle_secs: 42,
            ..Default::default()
        });
        assert_eq!(engine.status().unwrap().idle_timeout_secs, 42);
        engine.set_idle_secs(600);
        std::thread::sleep(Duration::from_millis(100));
        assert_eq!(engine.status().unwrap().idle_timeout_secs, 600);
        engine.shutdown();
    }

    fn synthetic_info() -> vibe_local_core::gguf::GgufInfo {
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        let mut info = vibe_local_core::gguf::parse_reader(std::io::Cursor::new(bytes)).unwrap();
        info.ram = vec![
            vibe_local_core::gguf::ContextRam {
                ctx: 2048,
                weights_mb: 4000.0,
                kv_cache_mb: 100.0,
                compute_mb: 200.0,
                total_mb: 4300.0,
            },
            vibe_local_core::gguf::ContextRam {
                ctx: 4096,
                weights_mb: 4000.0,
                kv_cache_mb: 200.0,
                compute_mb: 200.0,
                total_mb: 4400.0,
            },
            vibe_local_core::gguf::ContextRam {
                ctx: 8192,
                weights_mb: 4000.0,
                kv_cache_mb: 400.0,
                compute_mb: 200.0,
                total_mb: 4600.0,
            },
            vibe_local_core::gguf::ContextRam {
                ctx: 16384,
                weights_mb: 4000.0,
                kv_cache_mb: 800.0,
                compute_mb: 200.0,
                total_mb: 5000.0,
            },
        ];
        info
    }

    fn synthetic_gguf(dir: &Path, name: &str, arch: &str) -> PathBuf {
        let model_path = dir.join(name);
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&1u64.to_le_bytes());
        let key = b"general.architecture";
        bytes.extend_from_slice(&(key.len() as u64).to_le_bytes());
        bytes.extend_from_slice(key);
        bytes.extend_from_slice(&8u32.to_le_bytes());
        bytes.extend_from_slice(&(arch.len() as u64).to_le_bytes());
        bytes.extend_from_slice(arch.as_bytes());
        std::fs::write(&model_path, bytes).unwrap();
        model_path
    }

    #[test]
    fn bitnet_model_without_binary_fails_honestly() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "ggml-model-i2_s.gguf", "bitnet");
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(dir.path().join("no-such-bitnet-server")),
            android_lib_dir: Some(dir.path().join("no-lib-dir")),
            internal_port: 20197,
            idle_secs: 300,
        });
        // PATH could theoretically carry a real bitnet-server on a dev
        // machine; the honest-error path only applies when none resolves.
        if crate::bitnet::resolve_server_path(
            Some(&dir.path().join("no-such-bitnet-server")),
            Some(&dir.path().join("no-lib-dir")),
        )
        .is_some()
        {
            engine.shutdown();
            return;
        }
        let err = engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap_err();
        assert!(
            err.to_string()
                .contains("bitnet.cpp server binary not found"),
            "got {err}"
        );
        // Never silently loaded on micro-eval/llama.
        assert!(engine.status().unwrap().loaded_model.is_none());
        engine.shutdown();
    }

    /// Spawn/health/chat wiring against a fake bitnet server speaking
    /// the same HTTP API: proves routing, spawn, /health polling and
    /// the chat proxy without the real ARM binary.
    #[cfg(unix)]
    #[test]
    fn bitnet_model_spawns_sidecar_and_chats() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "ggml-model-i2_s.gguf", "bitnet");
        let fake = dir.path().join("bitnet-server");
        std::fs::write(
            &fake,
            "#!/usr/bin/env python3\n\
             import sys, json\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{\"status\":\"ok\"}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       n = int(self.headers.get('Content-Length', 0))\n\
             \x20       req = json.loads(self.rfile.read(n) or b'{}')\n\
             \x20       assert self.path == '/completion', self.path\n\
             \x20       assert '<|begin_of_text|>' in req['prompt'] and req['prompt'].endswith('Assistant: ') and req['parse_special'] is True, req\n\
             \x20       body = json.dumps({'content':'bitnet hello','tokens_predicted':2,\n\
             \x20           'tokens_evaluated':3,'stop_type':'eos'}).encode()\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n",
        )
        .unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(fake),
            android_lib_dir: None,
            internal_port: 20196,
            idle_secs: 300,
        });
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.engine, "bitnet-server");
        assert_eq!(status.backend, "bitnet");
        assert!(status.server_pid.is_some());
        let reply = engine.chat("hi", true, 32).unwrap();
        assert_eq!(reply.text, "bitnet hello");
        assert_eq!(reply.engine, "bitnet-server");
        engine.shutdown();
    }

    /// Unload during a hanging generation force-kills the
    /// sidecar instead of queueing behind the chat (user report
    /// 2026-12-14: BitNet unload spun for five minutes).
    #[cfg(unix)]
    #[test]
    fn unload_force_kills_sidecar_during_hanging_chat() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "ggml-model-i2_s.gguf", "bitnet");
        let fake = dir.path().join("bitnet-server");
        std::fs::write(
            &fake,
            "#!/usr/bin/env python3\n\
             import sys, time\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{\"status\":\"ok\"}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       time.sleep(60)\n\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n",
        )
        .unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Arc::new(Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(fake),
            android_lib_dir: None,
            internal_port: 20203,
            idle_secs: 300,
        }));
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let chat_engine = Arc::clone(&engine);
        let chat = std::thread::spawn(move || chat_engine.chat("hi", true, 32));
        std::thread::sleep(Duration::from_millis(700));
        let started = Instant::now();
        assert!(engine.unload(), "unload must confirm, not time out");
        assert!(started.elapsed() < Duration::from_secs(10));
        assert!(
            chat.join().unwrap().is_err(),
            "killed generation errors out"
        );
        assert!(engine.status().unwrap().loaded_model.is_none());
        engine.shutdown();
    }

    /// Cancel during the health poll kills the sidecar and the
    /// load returns the cancelled error promptly instead of
    /// waiting out the 150 s health deadline.
    #[cfg(unix)]
    #[test]
    fn load_cancel_kills_sidecar_during_health_poll() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "slow-1b-q4_k_m.gguf", "llama");
        let fake = dir.path().join("llama-server");
        std::fs::write(&fake, "#!/bin/sh\nexec sleep 60\n").unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Arc::new(Engine::start(EngineConfig {
            llama_server_path: Some(fake),
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: 20195,
            idle_secs: 300,
        }));
        let (stage_tx, stage_rx) = sync_channel::<String>(8);
        let on_stage: LoadStageCallback = Arc::new(move |stage: &str| {
            let _ = stage_tx.try_send(stage.to_string());
        });
        let load_engine = Arc::clone(&engine);
        let path = model_path.to_string_lossy().into_owned();
        let started = Instant::now();
        let handle = std::thread::spawn(move || {
            load_engine.load_with_stages(
                LoadRequest {
                    path,
                    ..req_for(2048, 0, "cpu")
                },
                Some(on_stage),
            )
        });
        // Wait until the sidecar is spawned and health-polling.
        loop {
            let stage = stage_rx
                .recv_timeout(Duration::from_secs(10))
                .expect("load stages");
            if stage == "loading" {
                break;
            }
        }
        engine.cancel_load();
        let err = handle.join().unwrap().unwrap_err();
        assert!(err.to_string().contains(LOAD_CANCELLED_MSG), "got {err}");
        assert!(started.elapsed() < Duration::from_secs(10));
        assert!(engine.status().unwrap().loaded_model.is_none());
        engine.shutdown();
    }

    /// A sidecar that dies during load must surface its own stderr
    /// in the load error — discarding it was the silence the user
    /// reported for BitNet on the phone (2026-12-12).
    #[cfg(unix)]
    #[test]
    fn bitnet_load_failure_quotes_server_stderr() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "ggml-model-i2_s.gguf", "bitnet");
        let fake = dir.path().join("bitnet-server");
        std::fs::write(
            &fake,
            "#!/usr/bin/env python3\nimport sys\nprint('error loading model: bad tensor type', file=sys.stderr)\nsys.exit(1)\n",
        )
        .unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(fake),
            android_lib_dir: None,
            internal_port: 20201,
            idle_secs: 300,
        });
        let err = engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap_err();
        assert!(
            err.to_string().contains("bad tensor type"),
            "load error must quote server stderr, got {err}"
        );
        engine.shutdown();
    }

    /// Fake bitnet server whose chat endpoint behaves as `post_body`
    /// (a Python snippet returning (status, dict)).
    #[cfg(unix)]
    fn fake_bitnet_engine(dir: &Path, port: u16, post_body: &str) -> (Arc<Engine>, PathBuf) {
        use std::os::unix::fs::PermissionsExt;
        let model_path = synthetic_gguf(dir, "ggml-model-i2_s.gguf", "bitnet");
        let fake = dir.join("bitnet-server");
        let script = format!(
            "#!/usr/bin/env python3\n\
             import sys, json\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{{\"status\":\"ok\"}}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       n = int(self.headers.get('Content-Length', 0)); self.rfile.read(n)\n\
             {post_body}\
             \x20       body = json.dumps(payload).encode()\n\
             \x20       self.send_response(status); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n"
        );
        std::fs::write(&fake, script).unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(fake),
            android_lib_dir: None,
            internal_port: port,
            idle_secs: 300,
        });
        // ETXTBSY flake: a parallel test's fork can briefly
        // inherit the write fd of this just-written script.
        let mut attempt = 0;
        loop {
            match engine.load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            }) {
                Ok(()) => break,
                Err(e) if e.to_string().contains("Text file busy") && attempt < 20 => {
                    attempt += 1;
                    std::thread::sleep(std::time::Duration::from_millis(50));
                }
                Err(e) => panic!("fake bitnet load failed: {e}"),
            }
        }
        (engine, model_path)
    }

    /// An HTTP error from the server (e.g. unsupported chat
    /// template) must reach the user with the server's message,
    /// not as a generic failure.
    #[cfg(unix)]
    #[test]
    fn bitnet_chat_http_error_quotes_server_message() {
        let dir = tempfile::tempdir().unwrap();
        let (engine, _) = fake_bitnet_engine(
            dir.path(),
            20202,
            "\x20       status, payload = 400, {'error': {'message': 'chat template is not supported'}}\n",
        );
        let err = engine.chat("hi", true, 32).unwrap_err();
        assert!(
            err.to_string().contains("chat template is not supported"),
            "chat error must quote server message, got {err}"
        );
        engine.shutdown();
    }

    /// An empty completion is an honest error, never an empty
    /// bubble (silence).
    #[cfg(unix)]
    #[test]
    fn bitnet_empty_reply_is_an_error_not_silence() {
        let dir = tempfile::tempdir().unwrap();
        let (engine, _) = fake_bitnet_engine(
            dir.path(),
            20203,
            "\x20       status, payload = 200, {'content':'','tokens_predicted':0,'tokens_evaluated':3,'stop_type':'eos'}\n",
        );
        let err = engine.chat("hi", true, 32).unwrap_err();
        assert!(
            err.to_string().contains("empty reply"),
            "empty completion must error honestly, got {err}"
        );
        engine.shutdown();
    }

    /// Streaming BitNet end to end: the request must ask for
    /// `stream: true` and deltas must arrive per chunk (the
    /// 225 s zero-token hang was the non-streaming shape).
    #[cfg(unix)]
    #[test]
    fn bitnet_streaming_end_to_end() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "ggml-model-i2_s.gguf", "bitnet");
        let fake = dir.path().join("bitnet-server");
        std::fs::write(
            &fake,
            "#!/usr/bin/env python3\n\
             import sys, json\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{\"status\":\"ok\"}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       n = int(self.headers.get('Content-Length', 0))\n\
             \x20       req = json.loads(self.rfile.read(n) or b'{}')\n\
             \x20       assert self.path == '/completion', self.path\n\
             \x20       assert req.get('stream') is True, req\n\
             \x20       self.send_response(200)\n\
             \x20       self.send_header('Content-Type','text/event-stream')\n\
             \x20       self.end_headers()\n\
             \x20       for chunk in [{'content':'bit','stop':False},\n\
             \x20                     {'content':'net hello','stop':False},\n\
             \x20                     {'content':'','stop':True,'stop_type':'eos',\n\
             \x20                      'tokens_predicted':2,'tokens_evaluated':3}]:\n\
             \x20           self.wfile.write(('data: ' + json.dumps(chunk) + '\\n\\n').encode())\n\
             \x20           self.wfile.flush()\n\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n",
        )
        .unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: Some(fake),
            android_lib_dir: None,
            internal_port: 20204,
            idle_secs: 300,
        });
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let (cb, seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                true,
                32,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert_eq!(reply.text, "bitnet hello");
        assert!(!reply.cancelled);
        let deltas = seen.lock().unwrap();
        assert_eq!(deltas.len(), 2, "per-chunk deltas, got {deltas:?}");
        assert_eq!(visible_text(&deltas), "bitnet hello");
        drop(deltas);
        engine.shutdown();
    }

    type SeenDeltas = Arc<Mutex<Vec<(String, bool)>>>;

    /// Collecting delta sink for the streaming tests:
    /// (text, thinking) pairs in arrival order.
    fn collecting_deltas() -> (ChatDeltaCallback, SeenDeltas) {
        let seen = Arc::new(Mutex::new(Vec::new()));
        let sink = Arc::clone(&seen);
        let cb: ChatDeltaCallback = Arc::new(move |text: &str, thinking: bool| {
            sink.lock().unwrap().push((text.to_string(), thinking));
            true
        });
        (cb, seen)
    }

    fn visible_text(deltas: &[(String, bool)]) -> String {
        deltas
            .iter()
            .filter(|(_, thinking)| !thinking)
            .map(|(t, _)| t.as_str())
            .collect()
    }

    fn thinking_text(deltas: &[(String, bool)]) -> String {
        deltas
            .iter()
            .filter(|(_, thinking)| *thinking)
            .map(|(t, _)| t.as_str())
            .collect()
    }

    #[test]
    fn think_router_holds_partial_tags_and_routes_thinking() {
        let seen = Arc::new(Mutex::new(Vec::new()));
        let sink = Arc::clone(&seen);
        let emit = move |text: &str, thinking: bool| {
            sink.lock().unwrap().push((text.to_string(), thinking));
            true
        };
        let mut router = ThinkRouter::new(true);
        // Tag split across chunks: nothing of "<thi" may leak into
        // the visible side, and the think text stays thinking.
        assert!(router.push("Hi <thi", &emit));
        assert!(router.push("nk>secret plan</thi", &emit));
        assert!(router.push("nk>there", &emit));
        assert!(router.finish(&emit));
        let deltas = seen.lock().unwrap();
        assert_eq!(visible_text(&deltas), "Hi there");
        assert_eq!(thinking_text(&deltas), "secret plan");
        drop(deltas);

        // A partial tag that never completes is ordinary text.
        let seen2 = Arc::new(Mutex::new(Vec::new()));
        let sink2 = Arc::clone(&seen2);
        let emit2 = move |text: &str, thinking: bool| {
            sink2.lock().unwrap().push((text.to_string(), thinking));
            true
        };
        let mut router = ThinkRouter::new(true);
        assert!(router.push("a < b and <thi", &emit2));
        assert!(router.finish(&emit2));
        assert_eq!(visible_text(&seen2.lock().unwrap()), "a < b and <thi");

        // Unclosed think block: everything after the tag is thinking.
        let seen3 = Arc::new(Mutex::new(Vec::new()));
        let sink3 = Arc::clone(&seen3);
        let emit3 = move |text: &str, thinking: bool| {
            sink3.lock().unwrap().push((text.to_string(), thinking));
            true
        };
        let mut router = ThinkRouter::new(true);
        assert!(router.push("<think>still thinking", &emit3));
        assert!(router.finish(&emit3));
        let deltas = seen3.lock().unwrap();
        assert_eq!(visible_text(&deltas), "");
        assert_eq!(thinking_text(&deltas), "still thinking");
        drop(deltas);

        // Strip off: tags are visible content, untouched.
        let seen4 = Arc::new(Mutex::new(Vec::new()));
        let sink4 = Arc::clone(&seen4);
        let emit4 = move |text: &str, thinking: bool| {
            sink4.lock().unwrap().push((text.to_string(), thinking));
            true
        };
        let mut router = ThinkRouter::new(false);
        assert!(router.push("<think>x</think>y", &emit4));
        assert!(router.finish(&emit4));
        assert_eq!(visible_text(&seen4.lock().unwrap()), "<think>x</think>y");
    }

    #[test]
    fn read_chat_sse_parses_deltas_reasoning_usage_and_finish() {
        let sse = concat!(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"plan \"},\"finish_reason\":null}]}\n\n",
            "data: {\"choices\":[{\"delta\":{\"content\":\"<think>inner</think>Hel\"},\"finish_reason\":null}]}\n\n",
            "data: {\"choices\":[{\"delta\":{\"content\":\"lo\"},\"finish_reason\":\"stop\"}]}\n\n",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":5}}\n\n",
            "data: [DONE]\n\n",
        );
        let (cb, seen) = collecting_deltas();
        let out = read_chat_sse(std::io::Cursor::new(sse), true, &cb).unwrap();
        assert_eq!(out.content, "<think>inner</think>Hello");
        assert_eq!(out.reasoning, "plan ");
        assert_eq!(out.finish_reason, "stop");
        assert!(!out.cancelled);
        assert_eq!(out.usage.unwrap()["completion_tokens"], 5);
        let deltas = seen.lock().unwrap();
        // Think content never reaches the visible side.
        assert_eq!(visible_text(&deltas), "Hello");
        assert_eq!(thinking_text(&deltas), "plan inner");
    }

    #[test]
    fn read_chat_sse_cancel_stops_at_the_sink() {
        let sse = concat!(
            "data: {\"choices\":[{\"delta\":{\"content\":\"first \"}}]}\n\n",
            "data: {\"choices\":[{\"delta\":{\"content\":\"second\"}}]}\n\n",
            "data: [DONE]\n\n",
        );
        let cb: ChatDeltaCallback = Arc::new(|_, _| false);
        let out = read_chat_sse(std::io::Cursor::new(sse), true, &cb).unwrap();
        assert!(out.cancelled);
        // The chunk that triggered the cancel is kept; nothing
        // after it was read.
        assert_eq!(out.content, "first ");
    }

    /// A reader whose first reads time out, like the SDT socket
    /// during a long prefill, then yields its lines.
    struct TimeoutThenLines {
        timeouts_left: usize,
        lines: VecDeque<String>,
    }

    impl std::io::Read for TimeoutThenLines {
        fn read(&mut self, _buf: &mut [u8]) -> std::io::Result<usize> {
            Ok(0)
        }
    }

    impl BufRead for TimeoutThenLines {
        fn fill_buf(&mut self) -> std::io::Result<&[u8]> {
            Ok(&[])
        }

        fn consume(&mut self, _amt: usize) {}

        fn read_line(&mut self, buf: &mut String) -> std::io::Result<usize> {
            if self.timeouts_left > 0 {
                self.timeouts_left -= 1;
                return Err(std::io::Error::new(
                    std::io::ErrorKind::TimedOut,
                    "read timed out",
                ));
            }
            match self.lines.pop_front() {
                Some(line) => {
                    let n = line.len();
                    buf.push_str(&line);
                    Ok(n)
                }
                None => Ok(0),
            }
        }
    }

    #[test]
    fn read_chat_sse_timeout_probe_cancels_during_prefill() {
        // Stop during prefill: the sink answers the empty-delta
        // probe with false and the read ends cancelled, with no
        // content and no error. This is the SDT Stop path.
        let reader = TimeoutThenLines {
            timeouts_left: 3,
            lines: VecDeque::from([
                "data: {\"choices\":[{\"delta\":{\"content\":\"late\"}}]}\n".to_string(),
                "data: [DONE]\n".to_string(),
            ]),
        };
        let probes = Arc::new(Mutex::new(0usize));
        let probe_count = Arc::clone(&probes);
        let cb: ChatDeltaCallback = Arc::new(move |text: &str, _| {
            if text.is_empty() {
                *probe_count.lock().unwrap() += 1;
                false
            } else {
                true
            }
        });
        let out = read_chat_sse(reader, true, &cb).unwrap();
        assert!(out.cancelled);
        assert_eq!(out.content, "");
        assert_eq!(*probes.lock().unwrap(), 1);
    }

    #[test]
    fn read_chat_sse_timeout_then_data_still_streams() {
        // No Stop: timeouts during prefill are probed and the
        // stream continues to the first token.
        let reader = TimeoutThenLines {
            timeouts_left: 2,
            lines: VecDeque::from([
                "data: {\"choices\":[{\"delta\":{\"content\":\"hello\"},\"finish_reason\":\"stop\"}]}\n"
                    .to_string(),
                "data: [DONE]\n".to_string(),
            ]),
        };
        let (cb, seen) = collecting_deltas();
        let out = read_chat_sse(reader, true, &cb).unwrap();
        assert!(!out.cancelled);
        assert_eq!(out.content, "hello");
        let deltas = seen.lock().unwrap();
        assert_eq!(
            deltas.iter().filter(|(t, _)| t.is_empty()).count(),
            2,
            "each read timeout probes the sink once"
        );
    }

    #[test]
    fn sdt_chat_messages_are_minimal_and_capped() {
        let mut messages = vec![
            ChatMessage::text("system", "pal prompt, profile, tools"),
            ChatMessage::text("tool", "[Tool result: calendar] busy"),
        ];
        for i in 1..=10 {
            messages.push(ChatMessage::text("user", &format!("question {i}")));
            messages.push(ChatMessage::text(
                "assistant",
                &format!("<think>reasoning {i}</think>answer {i}"),
            ));
        }
        messages.push(ChatMessage::text("user", "latest question"));
        let out = sdt_chat_messages(&messages);
        // System turn plus at most SDT_MAX_TURNS conversation.
        assert!(out.len() <= crate::bitnet::SDT_MAX_TURNS + 1);
        assert_eq!(out[0].role, "system");
        // Profile first paragraph rides capped, with the
        // no-think + emoji lock; tool machinery never rides.
        assert_eq!(
            out[0].content,
            format!("pal prompt, profile, tools {SDT_SYSTEM_LOCK}")
        );
        assert!(
            out[1..]
                .iter()
                .all(|m| m.role == "user" || m.role == "assistant")
        );
        assert_eq!(out.last().unwrap().content, "latest question\n/no_think");
        assert!(out[1..].iter().all(|m| !m.content.contains("pal prompt")));
        assert!(out.iter().all(|m| !m.content.contains("<think>")));

        // Hard caps: total and per turn, newest tail kept.
        let huge = sdt_chat_messages(&[
            ChatMessage::text("user", &"a".repeat(5000)),
            ChatMessage::text("assistant", &"b".repeat(5000)),
            ChatMessage::text("user", &format!("{} THE ASK", "c".repeat(5000))),
        ]);
        assert!(
            huge.iter()
                .map(|m| m.content.chars().count())
                .sum::<usize>()
                <= crate::bitnet::SDT_MAX_PROMPT_CHARS
        );
        assert!(
            huge.iter()
                .all(|m| m.content.chars().count() <= crate::bitnet::SDT_MAX_TURN_CHARS)
        );
        assert!(huge.last().unwrap().content.contains("THE ASK"));
    }

    #[test]
    fn sdt_system_carries_everyday_profile_and_emoji() {
        // Everyday Help effective prompt: profile paragraph +
        // tone paragraph. Only the profile rides, capped, and
        // emoji are welcomed, not suppressed (2026-12-28).
        let everyday = "You are a friendly everyday assistant on the user's phone. \
                        Answer directly and briefly; simple questions at once, \
                        hard ones with the time they need. Say when you do not know.\n\n\
                        Tone: warm and friendly.";
        let out = sdt_chat_messages(&[
            ChatMessage::text("system", everyday),
            ChatMessage::text("user", "hi"),
        ]);
        assert!(
            out[0]
                .content
                .starts_with("You are a friendly everyday assistant")
        );
        assert!(out[0].content.contains("Emoji welcome when fitting"));
        assert!(out[0].content.contains("Do not think aloud"));
        assert!(!out[0].content.contains("Tone:"));
        assert!(out[0].content.chars().count() <= SDT_MAX_SYSTEM_CHARS);
        // No profile: everyday default, same locks.
        let out = sdt_chat_messages(&[ChatMessage::text("user", "hi")]);
        assert_eq!(out[0].content, SDT_SYSTEM_PROMPT);
        // App-built system (lock + one-line reaction invite)
        // passes through once, never re-locked or truncated
        // at the profile cap.
        let app_system = format!(
            "{SDT_SYSTEM_PROMPT} You may end with one reaction marker \
             like [react:❤️] when it fits."
        );
        let out = sdt_chat_messages(&[
            ChatMessage::text("system", &app_system),
            ChatMessage::text("user", "hi"),
        ]);
        assert_eq!(out[0].content, app_system);
        assert_eq!(out[0].content.matches("Do not think aloud").count(), 1);
        // An over-long profile paragraph caps at a sentence
        // boundary inside the profile budget.
        let long = format!("{}. {}", "word ".repeat(60), "tail sentence here.");
        let system = sdt_system_prompt(Some(&long));
        assert!(system.chars().count() <= SDT_MAX_PROFILE_CHARS + SDT_SYSTEM_LOCK.len() + 1);
        assert!(system.ends_with(SDT_SYSTEM_LOCK));
    }

    #[test]
    fn sdt_threads_default_two_and_explicit_honoured_exactly() {
        // Default: 2 decode (measured 6.4 tok/s) / 6 prefill.
        assert_eq!(sdt_threads(None, 8), (2, 6));
        assert_eq!(sdt_threads(None, 16), (2, 6));
        // Explicit user choice honoured exactly, 1..=256, no
        // SDT-only limit — including past the core count.
        for n in [1, 2, 3, 4, 6, 8, 16, 256] {
            assert_eq!(sdt_threads(Some(n), 8), (n, 6), "n={n}");
        }
        // Heterogeneous phone (2a: perf {6,7}): batch threads
        // never exceed the pinned width. The old fixed 6 ran
        // 3:1 oversubscribed on the {6,7} pin and prefill
        // collapsed to 1.5 tok/s (2026-12-28).
        let phone = CpuTopology {
            cores: 8,
            perf_cores: vec![6, 7],
        };
        assert_eq!(sdt_threads_topology(None, &phone), (2, 2));
        assert_eq!(sdt_threads_topology(Some(1), &phone), (1, 1));
        assert_eq!(sdt_threads_topology(Some(3), &phone), (3, 3));
        assert_eq!(sdt_threads_topology(Some(4), &phone), (4, 4));
        assert_eq!(sdt_threads_topology(Some(6), &phone), (6, 6));
        assert_eq!(sdt_threads_topology(Some(8), &phone), (8, 6));
        assert_eq!(sdt_threads_topology(Some(256), &phone), (256, 6));
        assert_eq!(sdt_threads(None, 2), (2, 2), "clamped to cores that exist");
        assert_eq!(sdt_threads(None, 0), (1, 1));
        // Generic engines: explicit honoured exactly too.
        let topology = CpuTopology {
            cores: 8,
            perf_cores: vec![6, 7],
        };
        assert_eq!(resolve_threads_topology(Some(8), &topology), 8);
        assert_eq!(resolve_threads_topology(Some(256), &topology), 256);
        assert_eq!(resolve_threads_topology(Some(1), &topology), 1);
    }

    #[test]
    fn mask_widens_big_cores_first_then_others() {
        let topology = CpuTopology {
            cores: 8,
            perf_cores: vec![6, 7],
        };
        // Big cores first, then the others ascending.
        assert_eq!(mask_cores(&topology, 1), vec![6]);
        assert_eq!(mask_cores(&topology, 2), vec![6, 7]);
        assert_eq!(mask_cores(&topology, 3), vec![0, 6, 7]);
        assert_eq!(mask_cores(&topology, 4), vec![0, 1, 6, 7]);
        assert_eq!(mask_cores(&topology, 6), vec![0, 1, 2, 3, 6, 7]);
        assert_eq!(mask_cores(&topology, 8), vec![0, 1, 2, 3, 4, 5, 6, 7]);
        // Past the core count: every core, never dropped.
        assert_eq!(mask_cores(&topology, 256), vec![0, 1, 2, 3, 4, 5, 6, 7]);
        assert_eq!(cpu_mask(&topology, 2).as_deref(), Some("c0"));
        assert_eq!(cpu_mask(&topology, 3).as_deref(), Some("c1"));
        assert_eq!(cpu_mask(&topology, 8).as_deref(), Some("ff"));
        assert_eq!(cpu_mask(&CpuTopology::homogeneous(8), 4), None);
        assert!(mask_cores(&CpuTopology::homogeneous(8), 4).is_empty());
    }

    #[test]
    fn sdt_affinity_mask_survives_restricted_app_mask() {
        // Regression (2026-12-28): topology detection read the
        // affinity-aware available_parallelism, so a first
        // detection while the UI guard held the app on the
        // efficiency cores resolved 6 cores, the 8-processor
        // cpuinfo map failed completeness, homogeneous cached
        // for the process lifetime and SDT spawned with no
        // mask at all. The physical span resolves {6,7} even
        // when cpufreq only answers for the little cluster.
        assert_eq!(cpu_list_span("0-7\n"), Some(8));
        assert_eq!(cpu_list_span("0-3,6-7"), Some(8));
        assert_eq!(cpu_list_span("0"), Some(1));
        assert_eq!(cpu_list_span(""), None);
        assert_eq!(cpu_list_span("7-0"), None);
        assert_eq!(cpu_list_span("x"), None);
        let mut cpuinfo = String::new();
        for cpu in 0..8 {
            let part = if cpu < 6 { "0xd46" } else { "0xd4d" };
            cpuinfo.push_str(&format!(
                "processor\t: {cpu}\nCPU implementer\t: 0x41\nCPU part\t: {part}\n\n"
            ));
        }
        let little_freqs: Vec<(u32, u64)> = (0..6).map(|cpu| (cpu, 2_000_000)).collect();
        let topology = topology_from_maps(8, &little_freqs, Some(&cpuinfo));
        assert_eq!(topology.perf_cores, vec![6, 7]);
        // Default SDT child pin is exactly the big cores; an
        // explicit thread count widens big-first, never drops.
        assert_eq!(sdt_child_affinity_cores(&topology, None), vec![6, 7]);
        assert_eq!(sdt_child_affinity_cores(&topology, Some(2)), vec![6, 7]);
        assert_eq!(
            sdt_child_affinity_cores(&topology, Some(4)),
            vec![0, 1, 6, 7]
        );
        assert_eq!(
            sdt_child_affinity_cores(&topology, Some(6)),
            vec![0, 1, 2, 3, 6, 7]
        );
        assert!(sdt_child_affinity_cores(&CpuTopology::homogeneous(8), None).is_empty());
    }

    #[test]
    fn sdt_body_has_thinking_off_and_short_cap() {
        let sampling = SamplingParams {
            reasoning_effort: Some("off".to_string()),
            reasoning_budget_tokens: Some(0),
            ..SamplingParams::default()
        };
        let body = chat_completions_body(
            &sdt_chat_messages(&[
                ChatMessage::text("system", "machinery"),
                ChatMessage::text("user", "hi"),
            ]),
            crate::bitnet::SDT_MAX_TOKENS,
            &sampling,
            "qwen3-sdt",
        );
        assert_eq!(body["max_tokens"], 256);
        assert_eq!(body["chat_template_kwargs"]["enable_thinking"], false);
        assert_eq!(body["reasoning_budget_tokens"], 0);
        // Short profile system turn rides with the locks.
        // Newest user turn carries the /no_think soft switch.
        assert_eq!(body["messages"].as_array().unwrap().len(), 2);
        assert_eq!(body["messages"][0]["role"], "system");
        assert_eq!(
            body["messages"][0]["content"],
            format!("machinery {SDT_SYSTEM_LOCK}")
        );
        assert_eq!(body["messages"][1]["role"], "user");
        assert_eq!(body["messages"][1]["content"], "hi\n/no_think");
    }

    #[test]
    fn read_chat_sse_eof_and_error_chunks_are_honest_errors() {
        let (cb, _) = collecting_deltas();
        let truncated = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\n\n";
        let err = read_chat_sse(std::io::Cursor::new(truncated), true, &cb).unwrap_err();
        assert!(err.to_string().contains("stream ended"), "got {err}");
        let (cb, _) = collecting_deltas();
        let errored = "data: {\"error\":{\"message\":\"context full\"}}\n\n";
        let err = read_chat_sse(std::io::Cursor::new(errored), true, &cb).unwrap_err();
        assert!(err.to_string().contains("context full"), "got {err}");
    }

    #[test]
    fn read_completion_sse_streams_deltas_and_final_chunk() {
        let sse = concat!(
            "data: {\"content\":\"bit\",\"stop\":false}\n\n",
            "data: {\"content\":\"net hello\",\"stop\":false}\n\n",
            "data: {\"content\":\"\",\"stop\":true,\"stop_type\":\"eos\",\"tokens_predicted\":2,\"tokens_evaluated\":3,\"timings\":{\"prompt_n\":3,\"prompt_ms\":30.0,\"predicted_n\":2,\"predicted_ms\":100.0}}\n\n",
        );
        let (cb, seen) = collecting_deltas();
        let out = read_completion_sse(std::io::Cursor::new(sse), true, &cb).unwrap();
        assert_eq!(out.content, "bitnet hello");
        assert!(!out.cancelled);
        assert_eq!(out.final_chunk.unwrap()["tokens_predicted"], 2);
        assert_eq!(visible_text(&seen.lock().unwrap()), "bitnet hello");
        // Cancel stops at the sink; EOF without stop errors.
        let cb: ChatDeltaCallback = Arc::new(|_, _| false);
        let out = read_completion_sse(std::io::Cursor::new(sse), true, &cb).unwrap();
        assert!(out.cancelled);
        assert_eq!(out.content, "bit");
        let (cb, _) = collecting_deltas();
        let err = read_completion_sse(
            std::io::Cursor::new("data: {\"content\":\"hi\",\"stop\":false}\n\n"),
            true,
            &cb,
        )
        .unwrap_err();
        assert!(err.to_string().contains("stream ended"), "got {err}");
    }

    /// Fake llama-server whose chat endpoint runs `post_body`
    /// (Python, with `req` and a `send_sse(items)` helper in
    /// scope). Proves the streaming wire shape without the real
    /// binary, like `fake_bitnet_engine`.
    #[cfg(unix)]
    fn fake_llama_engine(dir: &Path, port: u16, post_body: &str) -> Arc<Engine> {
        use std::os::unix::fs::PermissionsExt;
        let model_path = synthetic_gguf(dir, "tiny-Q4_K_M.gguf", "llama");
        let fake = dir.join("llama-server");
        let script = format!(
            "#!/usr/bin/env python3\n\
             import sys, json, time\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{{\"status\":\"ok\"}}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type','application/json')\n\
             \x20       self.send_header('Content-Length', str(len(body))); self.end_headers()\n\
             \x20       self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       n = int(self.headers.get('Content-Length', 0))\n\
             \x20       req = json.loads(self.rfile.read(n) or b'{{}}')\n\
             \x20       assert self.path == '/v1/chat/completions', self.path\n\
             \x20       def send_sse(items):\n\
             \x20           self.send_response(200)\n\
             \x20           self.send_header('Content-Type','text/event-stream')\n\
             \x20           self.end_headers()\n\
             \x20           for it in items:\n\
             \x20               data = it if isinstance(it, str) else json.dumps(it)\n\
             \x20               self.wfile.write(('data: ' + data + '\\n\\n').encode())\n\
             \x20               self.wfile.flush()\n\
             {post_body}\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n"
        );
        std::fs::write(&fake, script).unwrap();
        std::fs::set_permissions(&fake, std::fs::Permissions::from_mode(0o755)).unwrap();
        let engine = Engine::start(EngineConfig {
            llama_server_path: Some(fake),
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: port,
            idle_secs: 300,
        });
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        engine
    }

    #[cfg(unix)]
    #[test]
    fn llama_streaming_end_to_end_think_usage_and_final_text() {
        let dir = tempfile::tempdir().unwrap();
        let engine = fake_llama_engine(
            dir.path(),
            20210,
            "\x20       assert req.get('stream') is True, req\n\
             \x20       assert req.get('stream_options', {}).get('include_usage') is True, req\n\
             \x20       send_sse([\n\
             \x20           {'choices':[{'delta':{'reasoning_content':'plan '},'finish_reason':None}]},\n\
             \x20           {'choices':[{'delta':{'content':'<thi'},'finish_reason':None}]},\n\
             \x20           {'choices':[{'delta':{'content':'nk>inner</think>Hello '},'finish_reason':None}]},\n\
             \x20           {'choices':[{'delta':{'content':'world'},'finish_reason':'stop'}]},\n\
             \x20           {'choices':[],'usage':{'prompt_tokens':11,'completion_tokens':7}},\n\
             \x20           '[DONE]',\n\
             \x20       ])\n",
        );
        let (cb, seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                true,
                128,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert_eq!(reply.text, "Hello world");
        assert!(!reply.cancelled);
        assert!(!reply.truncated);
        assert_eq!(reply.prompt_tokens, 11);
        // Visible tokens only (strip recount), thinking counted apart.
        assert_eq!(reply.tokens_generated, 2);
        assert!(reply.thinking_tokens >= 2, "got {}", reply.thinking_tokens);
        let deltas = seen.lock().unwrap();
        assert_eq!(visible_text(&deltas), "Hello world");
        assert_eq!(thinking_text(&deltas), "plan inner");
        drop(deltas);
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn llama_streaming_no_strip_still_counts_thinking_apart() {
        // Same stream with strip OFF: the text keeps the think
        // block, but tokens_generated must stay the
        // non-thinking visible count — the server completion
        // count (7) includes thinking, and callers add
        // thinking_tokens themselves.
        let dir = tempfile::tempdir().unwrap();
        let engine = fake_llama_engine(
            dir.path(),
            20215,
            "\x20       send_sse([\\\n\
             \x20           {'choices':[{'delta':{'reasoning_content':'plan '},'finish_reason':None}]},\\\n\
             \x20           {'choices':[{'delta':{'content':'<think>inner</think>Hello '},'finish_reason':None}]},\\\n\
             \x20           {'choices':[{'delta':{'content':'world'},'finish_reason':'stop'}]},\\\n\
             \x20           {'choices':[],'usage':{'prompt_tokens':11,'completion_tokens':7}},\\\n\
             \x20           '[DONE]',\\\n\
             \x20       ])\n",
        );
        let (cb, _seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                false,
                128,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert_eq!(reply.text, "<think>inner</think>Hello world");
        assert_eq!(reply.tokens_generated, 2);
        assert!(reply.thinking_tokens >= 2, "got {}", reply.thinking_tokens);
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn llama_streaming_cancel_keeps_partial_and_stops_server() {
        let dir = tempfile::tempdir().unwrap();
        let engine = fake_llama_engine(
            dir.path(),
            20211,
            "\x20       send_sse([{'choices':[{'delta':{'content':'partial '},'finish_reason':None}]}])\n\
             \x20       time.sleep(1.5)\n\
             \x20       try:\n\
             \x20           self.wfile.write(b'data: [DONE]\\n\\n'); self.wfile.flush()\n\
             \x20       except (BrokenPipeError, ConnectionResetError):\n\
             \x20           pass\n",
        );
        // Stop at the first visible delta.
        let cb: ChatDeltaCallback = Arc::new(|_, thinking| thinking);
        let started = Instant::now();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                true,
                128,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert!(reply.cancelled);
        assert_eq!(reply.text, "partial");
        assert!(
            started.elapsed() < Duration::from_millis(1200),
            "cancel must not wait for the server to finish: {:?}",
            started.elapsed()
        );
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn llama_streaming_thinking_only_length_reply_is_partial() {
        let dir = tempfile::tempdir().unwrap();
        let engine = fake_llama_engine(
            dir.path(),
            20212,
            "\x20       send_sse([\n\
             \x20           {'choices':[{'delta':{'reasoning_content':'thinking only'},'finish_reason':None}]},\n\
             \x20           {'choices':[{'delta':{},'finish_reason':'length'}]},\n\
             \x20           {'choices':[],'usage':{'prompt_tokens':5,'completion_tokens':128}},\n\
             \x20           '[DONE]',\n\
             \x20       ])\n",
        );
        let (cb, seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                true,
                128,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        // Partial thinking shown with truncated note, no error.
        assert_eq!(reply.text, "thinking only");
        assert!(reply.truncated);
        assert_eq!(thinking_text(&seen.lock().unwrap()), "thinking only");
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn bitnet_json_fallback_emits_one_delta_and_load_stages_are_real() {
        let dir = tempfile::tempdir().unwrap();
        let (engine, model_path) = fake_bitnet_engine(
            dir.path(),
            20213,
            "\x20       status, payload = 200, {'content':'bitnet hello','tokens_predicted':2,'tokens_evaluated':3,'stop_type':'eos'}\n",
        );
        let (cb, seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "hi")],
                true,
                32,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert_eq!(reply.text, "bitnet hello");
        assert!(!reply.cancelled);
        assert_eq!(
            *seen.lock().unwrap(),
            vec![("bitnet hello".to_string(), false)],
            "a fork ignoring stream (plain JSON) still emits one delta"
        );
        // Reload with stage reporting: spawn -> health wait -> ready.
        engine.unload();
        let stages = Arc::new(Mutex::new(Vec::new()));
        let sink = Arc::clone(&stages);
        let on_stage: LoadStageCallback = Arc::new(move |stage: &str| {
            sink.lock().unwrap().push(stage.to_string());
        });
        engine
            .load_with_stages(
                LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    ..req_for(2048, 0, "cpu")
                },
                Some(on_stage),
            )
            .unwrap();
        let stages = stages.lock().unwrap();
        assert_eq!(stages.first().map(String::as_str), Some("starting"));
        assert!(stages.iter().any(|s| s == "loading"), "stages: {stages:?}");
        assert_eq!(stages.last().map(String::as_str), Some("ready"));
        drop(stages);
        engine.shutdown();
    }

    #[test]
    fn builtin_streaming_single_delta_and_load_stages() {
        if find_llama_server(None, None).is_some() {
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let engine = Engine::start(EngineConfig {
            llama_server_path: None,
            vulkan_llama_server_path: None,
            bitnet_server_path: None,
            android_lib_dir: None,
            internal_port: 20214,
            idle_secs: 300,
        });
        let stages = Arc::new(Mutex::new(Vec::new()));
        let sink = Arc::clone(&stages);
        let on_stage: LoadStageCallback = Arc::new(move |stage: &str| {
            sink.lock().unwrap().push(stage.to_string());
        });
        engine
            .load_with_stages(
                LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    ..req_for(2048, 0, "cpu")
                },
                Some(on_stage),
            )
            .unwrap();
        // Builtin has no weights to load: starting -> ready, and
        // never a fake "loading" stage.
        assert_eq!(
            *stages.lock().unwrap(),
            vec!["starting".to_string(), "ready".to_string()]
        );
        let (cb, seen) = collecting_deltas();
        let reply = engine
            .chat_messages_streaming(
                vec![ChatMessage::text("user", "What is 21 * 2?")],
                true,
                128,
                SamplingParams::default(),
                cb,
            )
            .unwrap();
        assert!(reply.text.contains("42"), "got {}", reply.text);
        let deltas = seen.lock().unwrap();
        assert_eq!(deltas.len(), 1, "builtin emits one delta: {deltas:?}");
        assert_eq!(visible_text(&deltas), reply.text);
        drop(deltas);
        engine.shutdown();
    }

    fn req_for(ctx: u32, ngl: u32, backend: &str) -> LoadRequest {
        LoadRequest {
            path: "m.gguf".into(),
            backend: backend.into(),
            ngl,
            ctx,
            draft_model_path: None,
            draft_ngl: None,
            draft_max: None,
            draft_backend: None,
            spec_type: None,
            draft_required: false,
            mmproj_path: None,
            embedding: false,
            pooling: None,
            backend_kind: None,
            n_batch: None,
            n_ubatch: None,
            n_threads: None,
            use_mlock: None,
            use_mmap: None,
            flash_attn: None,
            cache_type_k: None,
            cache_type_v: None,
            use_npu: None,
            gpu_offload_fraction: None,
        }
    }

    #[test]
    fn auto_context_picks_largest_safe_window() {
        let info = synthetic_info();
        let mut hw = vibe_local_core::hardware::HardwareProbe::scan();
        hw.ram_free_mb = 5200; // 5200 - 512 margin = 4688 -> 8192 fits, 16384 not
        hw.gpus.clear();
        assert_eq!(auto_context(&info, &req_for(0, 0, "cpu"), &hw), 8192);
        // VRAM path: 8GB card offloading -> 16384 (5000MB) fits in 8192-512.
        hw.gpus.push(vibe_local_core::hardware::GpuInfo {
            name: "Test GPU".into(),
            vendor: "test".into(),
            vram_mb: Some(8192),
            backend: "vulkan".into(),
        });
        assert_eq!(auto_context(&info, &req_for(0, 99, "vulkan"), &hw), 16384);
        // Tiny budget: nothing fits -> smallest estimate, never a fake big ctx.
        hw.ram_free_mb = 1024;
        hw.gpus.clear();
        assert_eq!(auto_context(&info, &req_for(0, 0, "cpu"), &hw), 2048);
        // Trained context cap is respected.
        let mut capped = synthetic_info();
        capped.context_length = Some(4096);
        hw.ram_free_mb = 32000;
        assert_eq!(auto_context(&capped, &req_for(0, 0, "cpu"), &hw), 4096);
        // No estimates at all -> conservative 2048.
        let mut empty = synthetic_info();
        empty.ram.clear();
        assert_eq!(auto_context(&empty, &req_for(0, 0, "cpu"), &hw), 2048);
    }

    #[test]
    fn explicit_ctx_capped_at_trained_length() {
        // gpt2 shape: app asks 4096, model trained for 1024.
        assert_eq!(cap_ctx_to_trained(4096, 1024), 1024);
        // Roomy model: the request stands.
        assert_eq!(cap_ctx_to_trained(4096, 131072), 4096);
        assert_eq!(cap_ctx_to_trained(1024, 1024), 1024);
    }

    #[test]
    fn load_request_serde_defaults() {
        let req: LoadRequest = serde_json::from_str(r#"{"path":"m.gguf"}"#).unwrap();
        assert_eq!(req.ctx, 0, "omitted ctx must mean auto-size");
        assert_eq!(
            req.backend, "",
            "omitted backend must mean auto, not explicit cpu"
        );
        assert!(req.draft_model_path.is_none());
        let full: LoadRequest = serde_json::from_str(
            r#"{"path":"m.gguf","ctx":8192,"draft_model_path":"d.gguf","draft_ngl":99,"draft_max":16}"#,
        )
        .unwrap();
        assert_eq!(full.draft_max, Some(16));
        assert_eq!(full.draft_ngl, Some(99));
        // mmproj / embedding default to absent/false when omitted.
        assert!(req.mmproj_path.is_none());
        assert!(!req.embedding);
        let vision: LoadRequest = serde_json::from_str(
            r#"{"path":"m.gguf","mmproj_path":"mmproj.gguf","embedding":true}"#,
        )
        .unwrap();
        assert_eq!(vision.mmproj_path.as_deref(), Some("mmproj.gguf"));
        assert!(vision.embedding);
        // And they serialize back only when set.
        let plain = serde_json::to_string(&req).unwrap();
        assert!(!plain.contains("mmproj_path"));
        assert!(!plain.contains("embedding"));
        let vision_json = serde_json::to_string(&vision).unwrap();
        assert!(vision_json.contains("\"mmproj_path\":\"mmproj.gguf\""));
        assert!(vision_json.contains("\"embedding\":true"));
        // backend_kind defaults to None (legacy llama-server path) and
        // round-trips when set.
        assert!(req.backend_kind.is_none());
        let sdt: LoadRequest =
            serde_json::from_str(r#"{"path":"m.sdt.json","backend_kind":"sdt"}"#).unwrap();
        assert_eq!(sdt.backend_kind, Some(BackendKind::Sdt));
        assert!(
            serde_json::to_string(&sdt)
                .unwrap()
                .contains("\"backend_kind\":\"sdt\"")
        );
        // Advanced load fields default to None and round-trip when set.
        assert!(req.n_batch.is_none());
        assert!(req.flash_attn.is_none());
        let adv: LoadRequest = serde_json::from_str(
            r#"{"path":"m.gguf","n_batch":1024,"n_ubatch":512,"n_threads":4,"use_mlock":true,"use_mmap":false,"flash_attn":"on","cache_type_k":"q8_0","cache_type_v":"q4_0"}"#,
        )
        .unwrap();
        assert_eq!(adv.n_batch, Some(1024));
        assert_eq!(adv.n_ubatch, Some(512));
        assert_eq!(adv.n_threads, Some(4));
        assert_eq!(adv.use_mlock, Some(true));
        assert_eq!(adv.use_mmap, Some(false));
        assert_eq!(adv.flash_attn.as_deref(), Some("on"));
        assert_eq!(adv.cache_type_k.as_deref(), Some("q8_0"));
        assert_eq!(adv.cache_type_v.as_deref(), Some("q4_0"));
        let adv_json = serde_json::to_string(&adv).unwrap();
        assert!(adv_json.contains("\"n_batch\":1024"));
        assert!(adv_json.contains("\"flash_attn\":\"on\""));
        assert!(!plain.contains("n_batch"));
    }

    #[test]
    fn load_request_validate_rejects_bad_advanced_params() {
        let mut req = req_for(2048, 0, "cpu");
        assert!(req.validate().is_ok(), "all-absent must validate");
        req.n_batch = Some(0);
        assert!(req.validate().unwrap_err().to_string().contains("n_batch"));
        req.n_batch = Some(4097);
        assert!(req.validate().unwrap_err().to_string().contains("n_batch"));
        req.n_batch = Some(512);
        req.n_ubatch = Some(0);
        assert!(req.validate().unwrap_err().to_string().contains("n_ubatch"));
        req.n_ubatch = Some(1024);
        assert!(
            req.validate().unwrap_err().to_string().contains("n_ubatch"),
            "ubatch above batch must fail"
        );
        req.n_ubatch = Some(512);
        req.n_threads = Some(0);
        assert!(
            req.validate()
                .unwrap_err()
                .to_string()
                .contains("n_threads")
        );
        req.n_threads = Some(257);
        assert!(
            req.validate()
                .unwrap_err()
                .to_string()
                .contains("n_threads")
        );
        req.n_threads = Some(4);
        req.flash_attn = Some("maybe".into());
        assert!(
            req.validate()
                .unwrap_err()
                .to_string()
                .contains("flash_attn")
        );
        req.flash_attn = Some("auto".into());
        req.cache_type_k = Some("q8_1".into());
        assert!(
            req.validate()
                .unwrap_err()
                .to_string()
                .contains("cache_type_k")
        );
        req.cache_type_k = Some("q8_0".into());
        req.cache_type_v = Some("fp8".into());
        assert!(
            req.validate()
                .unwrap_err()
                .to_string()
                .contains("cache_type_v")
        );
        req.cache_type_v = Some("f16".into());
        assert!(req.validate().is_ok(), "a full valid set must validate");
        req.pooling = Some("rank".into());
        assert!(req.validate().unwrap_err().to_string().contains("pooling"));
        req.pooling = Some("mean".into());
        assert!(req.validate().is_ok(), "mean is a valid pooling");
    }

    #[test]
    fn resolve_threads_default_reserves_ui_explicit_exact() {
        assert_eq!(resolve_threads(None, 8), 4);
        assert_eq!(resolve_threads(None, 4), 2);
        assert_eq!(resolve_threads(None, 16), 6);
        assert_eq!(resolve_threads(None, 1), 1);
        // Explicit user choice: honoured exactly, 1..=256,
        // never capped at cores-1 (warn only, 2026-12-27).
        assert_eq!(resolve_threads(Some(8), 8), 8);
        assert_eq!(resolve_threads(Some(256), 8), 256);
        assert_eq!(resolve_threads(Some(3), 8), 3);
        assert_eq!(resolve_batch_threads(None, 8), 6);
        assert_eq!(resolve_batch_threads(Some(8), 8), 8);
    }

    #[test]
    fn ui_thread_comm_matches_render_band_only() {
        // Main thread is found by tid == pid (its Android comm is
        // the package name); comm matching covers the render band.
        // Deadline band counts toward reported ui cores and
        // gets the uclamp boost; raster tasks are deprioritised;
        // everything else spreads onto the efficiency cores as
        // background. No band gets a performance core.
        assert_eq!(ui_thread_band("RenderThread"), UiBand::Deadline);
        assert_eq!(ui_thread_band("main"), UiBand::Deadline);
        assert_eq!(ui_thread_band("hwuiTask0"), UiBand::Raster);
        assert_eq!(ui_thread_band("hwuiTask1"), UiBand::Raster);
        assert_eq!(ui_thread_band("com.vibelocal.a"), UiBand::Background);
        assert_eq!(ui_thread_band("llama-server"), UiBand::Background);
        const { assert!(UI_UCLAMP_MIN > 0 && UI_UCLAMP_MIN <= 1024) };
        // Band priorities: deadline asserted to display
        // priority but never above it; raster/background yield
        // to the frame band; a thread already past its band
        // target is left exactly as it was.
        assert_eq!(band_nice_target(UiBand::Deadline, 0), Some(-4));
        assert_eq!(band_nice_target(UiBand::Deadline, -4), None);
        assert_eq!(band_nice_target(UiBand::Deadline, -8), None);
        assert_eq!(band_nice_target(UiBand::Raster, 0), Some(RASTER_NICE));
        assert_eq!(
            band_nice_target(UiBand::Background, 0),
            Some(BACKGROUND_NICE)
        );
        assert_eq!(band_nice_target(UiBand::Background, 10), None);
        const { assert!(BACKGROUND_NICE > 0 && RASTER_NICE > 0) };
        const { assert!(DEADLINE_NICE >= -4) };
    }

    #[test]
    fn perf_cores_select_big_cluster_only() {
        // Nothing Phone (2a) shape: 6x A55 at 2.0 GHz, 2x A78 at
        // 2.8 GHz — only the A78s are performance cores.
        let dimensity: Vec<(u32, u64)> = (0..6)
            .map(|cpu| (cpu, 2_000_000))
            .chain([(6, 2_800_000), (7, 2_800_000)])
            .collect();
        assert_eq!(perf_cores_from_freqs(&dimensity), vec![6, 7]);
        // Prime + performance within 90% stay together.
        let snapdragon: Vec<(u32, u64)> = vec![
            (0, 2_270_000),
            (1, 2_270_000),
            (2, 3_150_000),
            (3, 3_150_000),
            (4, 3_150_000),
            (5, 3_150_000),
            (6, 3_150_000),
            (7, 3_300_000),
        ];
        assert_eq!(perf_cores_from_freqs(&snapdragon), vec![2, 3, 4, 5, 6, 7]);
        // Homogeneous: no placement to enforce.
        let flat: Vec<(u32, u64)> = (0..8).map(|cpu| (cpu, 3_000_000)).collect();
        assert!(perf_cores_from_freqs(&flat).is_empty());
        assert!(perf_cores_from_freqs(&[]).is_empty());
    }

    #[test]
    fn perf_cores_from_cpuinfo_when_cpufreq_unreadable() {
        // Dimensity 7200 shape: 6x Cortex-A510 (0xd46) + 2x
        // Cortex-A715 (0xd4d), processor blocks in order.
        let mut text = String::new();
        for cpu in 0..8 {
            let part = if cpu < 6 { "0xd46" } else { "0xd4d" };
            text.push_str(&format!(
                "processor\t: {cpu}\nCPU implementer\t: 0x41\nCPU part\t: {part}\n\n"
            ));
        }
        assert_eq!(perf_cores_from_cpuinfo(&text, 8), vec![6, 7]);
        // Unknown part, partial map and homogeneous map all
        // distrust rather than guess.
        assert!(perf_cores_from_cpuinfo(&text.replace("0xd4d", "0xd99"), 8).is_empty());
        assert!(perf_cores_from_cpuinfo(&text, 4).is_empty());
        assert!(perf_cores_from_cpuinfo(&text.replace("0xd46", "0xd4d"), 8).is_empty());
    }

    #[test]
    fn heterogeneous_defaults_use_perf_cores_and_mask() {
        let topology = CpuTopology {
            cores: 8,
            perf_cores: vec![6, 7],
        };
        // Default chat load on the 2a shape: 2 decode / 2 batch,
        // pinned to the A78s — the Auto-tune winner, not 4/6
        // across the A55s.
        assert_eq!(efficiency_cores(&topology), vec![0, 1, 2, 3, 4, 5]);
        assert!(efficiency_cores(&CpuTopology::homogeneous(8)).is_empty());
        // UI balance on the 2a shape: every app thread spreads
        // across the six A55s; both A78s stay exclusive to
        // inference. Sharing one A78 measured smooth UI but
        // decode 8.2 fresh / 6.9 long; efficiency-only without
        // the uclamp boost and UI-work cuts measured ~10 tok/s
        // but severely choppy UI.
        assert_eq!(efficiency_cores(&topology), vec![0, 1, 2, 3, 4, 5]);
        assert!(!efficiency_cores(&topology).contains(&6));
        assert!(!efficiency_cores(&topology).contains(&7));
        // Wider performance cluster: UI gets the remaining
        // efficiency cores, however few.
        let wide = CpuTopology {
            cores: 8,
            perf_cores: vec![4, 5, 6, 7],
        };
        assert_eq!(efficiency_cores(&wide), vec![0, 1, 2, 3]);
        // Single performance core: UI spreads over the rest.
        let single = CpuTopology {
            cores: 8,
            perf_cores: vec![7],
        };
        assert_eq!(efficiency_cores(&single), vec![0, 1, 2, 3, 4, 5, 6]);
        assert_eq!(resolve_threads_topology(None, &topology), 2);
        assert_eq!(resolve_batch_threads_topology(None, &topology), 2);
        // BitNet prefill spreads to cores-2 on the same phone
        // (decode stays 2); an explicit setting is honoured.
        assert_eq!(resolve_bitnet_batch_threads_topology(None, &topology), 6);
        assert_eq!(resolve_bitnet_batch_threads_topology(Some(2), &topology), 2);
        assert_eq!(cpu_mask(&topology, 6).as_deref(), Some("cf"));
        let args = server_args_topology(&req_for(4096, 0, "cpu"), 20129, &topology);
        let joined = args.join(" ");
        assert!(joined.contains("--threads 2"), "{joined}");
        assert!(joined.contains("--threads-batch 2"), "{joined}");
        assert!(joined.contains("--cpu-mask c0"), "{joined}");
        assert!(joined.contains("--cpu-strict 1"), "{joined}");
        assert!(joined.contains("--cpu-mask-batch c0"), "{joined}");
        assert!(joined.contains("--cpu-strict-batch 1"), "{joined}");
        // Explicit Auto-tune Apply (2) keeps the big-core mask;
        // an explicit 4 widens big-first onto {6,7,0,1} with
        // strict placement, and an explicit 8 masks every core.
        // Past the core count the count is still honoured
        // exactly, mask on all cores, no strict placement.
        let mut applied = req_for(4096, 0, "cpu");
        applied.n_threads = Some(2);
        let joined = server_args_topology(&applied, 20129, &topology).join(" ");
        assert!(joined.contains("--cpu-mask c0"), "{joined}");
        let mut wide = req_for(4096, 0, "cpu");
        wide.n_threads = Some(4);
        let joined = server_args_topology(&wide, 20129, &topology).join(" ");
        assert!(joined.contains("--threads 4"), "{joined}");
        assert!(joined.contains("--cpu-mask c3"), "{joined}");
        assert!(joined.contains("--cpu-strict 1"), "{joined}");
        let mut over = req_for(4096, 0, "cpu");
        over.n_threads = Some(256);
        let joined = server_args_topology(&over, 20129, &topology).join(" ");
        assert!(joined.contains("--threads 256"), "{joined}");
        assert!(joined.contains("--cpu-mask ff"), "{joined}");
        assert!(!joined.contains("--cpu-strict"), "{joined}");
    }

    #[test]
    fn inference_child_runs_at_ui_priority_never_above() {
        // Android display/UI priority is -4. Inference matches
        // it exactly so a contested performance core is split
        // fairly between display work and the ggml barrier;
        // above -4 the UI would starve instead, which is never
        // acceptable.
        assert_eq!(INFERENCE_NICE, -4);
        const { assert!(INFERENCE_NICE >= -4) };
        // Raster work yields to everything interactive.
        const { assert!(RASTER_NICE > 0) };
    }

    #[test]
    fn proc_stat_nice_parses_after_parenthesised_comm() {
        // Fields 3..=19 after comm; nice is the 17th token here.
        let stat = "123 (llama server) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 -2 20";
        assert_eq!(parse_proc_stat_nice(stat), Some(-2));
        assert_eq!(parse_proc_stat_nice("123 (x) S 1 2"), None);
    }

    #[test]
    fn kv_pool_ctx_shares_and_caps() {
        // Unknown KV cost: pool stays at today's ctx, shared.
        assert_eq!(kv_pool_ctx(4096, 8, None), 4096);
        // Cheap KV: full slots x ctx.
        assert_eq!(kv_pool_ctx(4096, 8, Some(16 * 1024)), 32768);
        // Expensive KV (Qwen3-4B class, ~147 KiB/token): pool
        // capped by the 768 MiB budget, never below ctx.
        let pool = kv_pool_ctx(4096, 8, Some(147 * 1024));
        assert!((4096..8192).contains(&pool), "{pool}");
        assert!(pool as u64 * 147 * 1024 <= KV_POOL_BUDGET_BYTES + 147 * 1024);
        // Single slot never grows.
        assert_eq!(kv_pool_ctx(4096, 1, Some(1024)), 4096);
    }

    #[test]
    fn server_args_defaults_reserve_ui_cores() {
        // 8-core phone: decode on half the cores, prompt batch on
        // cores-2 — never all 8, or the UI stutters while generating.
        let args = server_args(&req_for(4096, 99, "cpu"), 20129, 8);
        assert_eq!(
            args,
            vec![
                "-m",
                "m.gguf",
                "--host",
                "127.0.0.1",
                "--port",
                "20129",
                "-ngl",
                "99",
                "-c",
                "4096",
                "-np",
                "8",
                "--kv-unified",
                "--threads",
                "4",
                "--threads-batch",
                "6",
            ],
            "default load must reserve UI cores"
        );
    }

    #[test]
    fn server_args_forward_advanced_params() {
        let mut req = req_for(4096, 0, "cpu");
        req.n_batch = Some(1024);
        req.n_ubatch = Some(512);
        req.n_threads = Some(4);
        req.use_mlock = Some(true);
        req.use_mmap = Some(false);
        req.flash_attn = Some("on".into());
        req.cache_type_k = Some("q8_0".into());
        req.cache_type_v = Some("q4_0".into());
        req.pooling = Some("mean".into());
        let args = server_args(&req, 20129, 8);
        let joined = args.join(" ");
        assert!(joined.contains("--batch-size 1024"), "{joined}");
        assert!(joined.contains("--ubatch-size 512"), "{joined}");
        assert!(joined.contains("--threads 4"), "{joined}");
        assert!(joined.contains("--threads-batch 4"), "{joined}");
        assert!(joined.contains("--mlock"), "{joined}");
        assert!(joined.contains("--no-mmap"), "{joined}");
        assert!(joined.contains("--flash-attn on"), "{joined}");
        assert!(joined.contains("--cache-type-k q8_0"), "{joined}");
        assert!(joined.contains("--cache-type-v q4_0"), "{joined}");
        assert!(joined.contains("--pooling mean"), "{joined}");
        // Explicit false/true the other way round must NOT emit the flags.
        let mut req2 = req_for(4096, 0, "cpu");
        req2.use_mlock = Some(false);
        req2.use_mmap = Some(true);
        let joined2 = server_args(&req2, 20129, 8).join(" ");
        assert!(!joined2.contains("--mlock"), "{joined2}");
        assert!(!joined2.contains("--no-mmap"), "{joined2}");
    }

    #[test]
    fn load_request_from_json_value_is_lenient() {
        let value = serde_json::json!({
            "path": "m.gguf",
            "n_batch": 512,
            "n_threads": "not-a-number",
            "flash_attn": "off",
        });
        let req = LoadRequest::from_json_value(&value);
        assert_eq!(req.path, "m.gguf");
        assert_eq!(req.n_batch, Some(512));
        assert_eq!(req.n_threads, None, "wrong-typed falls back to None");
        assert_eq!(req.flash_attn.as_deref(), Some("off"));
        assert!(req.n_ubatch.is_none());
    }

    #[test]
    fn non_llama_backend_kind_rejected_before_file_checks() {
        // The guard runs before the model-file check, so no fixture file
        // is needed: the error must name the backend, not the missing file.
        let engine = Engine::start(EngineConfig::default());
        let mut req = req_for(0, 0, "cpu");
        req.path = "does-not-exist.sdt.json".into();
        req.backend_kind = Some(BackendKind::Sdt);
        let err = engine.load(req).unwrap_err();
        assert!(
            err.to_string().contains("execution is not wired yet"),
            "expected backend rejection, got {err}"
        );
        engine.shutdown();
    }

    #[test]
    fn draft_stats_and_backend_normalization() {
        let timings = serde_json::json!({"draft_n": 40, "draft_n_accepted": 25});
        assert_eq!(parse_draft_stats(&timings), (Some(40), Some(25)));
        assert_eq!(parse_draft_stats(&serde_json::json!({})), (None, None));
        let line = speculative_cost_log(Some(40), Some(25), 90, 12.5).unwrap();
        assert!(line.contains("draft_proposed=40"), "{line}");
        assert!(line.contains("draft_accepted=25"), "{line}");
        assert!(line.contains("draft_rejected=15"), "{line}");
        assert!(line.contains("acceptance_pct=62.5"), "{line}");
        assert!(speculative_cost_log(None, None, 90, 12.5).is_none());
        assert!(speculative_cost_log(Some(4), Some(9), 90, 12.5).is_none());
        assert_eq!(
            parse_draft_stats(&serde_json::json!({"draft_n": 4, "draft_n_accepted": 9})),
            (None, None)
        );
        // n-gram is explicit-only: absent/"none" stay plain.
        assert!(!sdt_ngram_enabled(None));
        assert!(!sdt_ngram_enabled(Some("none")));
        assert!(sdt_ngram_enabled(Some("ngram-map-k")));
        // GPU draft needs a GPU main backend.
        let mut req = req_for(8192, 99, "vulkan");
        req.draft_model_path = Some("d.gguf".into());
        req.draft_backend = Some("gpu".into());
        let n = req.normalized().unwrap();
        assert_eq!(n.draft_backend.as_deref(), Some("vulkan"));
        assert_eq!(n.draft_ngl, Some(99));
        let mut req = req_for(8192, 0, "cpu");
        req.draft_model_path = Some("d.gguf".into());
        req.draft_backend = Some("hybrid".into());
        let n = req.normalized().unwrap();
        assert_eq!(n.draft_backend.as_deref(), Some("cpu"));
        assert_eq!(n.draft_ngl, Some(0));
        // Bundled llama-server removed --draft-max (and the other
        // legacy draft spellings are aliases at best); the spawn
        // args must use the --spec-draft-* names it accepts.
        let mut req = req_for(8192, 0, "cpu");
        req.draft_model_path = Some("d.gguf".into());
        req.draft_max = Some(6);
        let args = server_args(&req.normalized().unwrap(), 20130, 8);
        for flag in [
            "--spec-draft-model",
            "--spec-draft-ngl",
            "--spec-draft-n-max",
        ] {
            assert!(args.iter().any(|a| a == flag), "missing {flag}: {args:?}");
        }
        for flag in ["--model-draft", "--gpu-layers-draft", "--draft-max"] {
            assert!(!args.iter().any(|a| a == flag), "removed {flag}: {args:?}");
        }
        let n_max = args
            .iter()
            .position(|a| a == "--spec-draft-n-max")
            .map(|i| args[i + 1].as_str());
        assert_eq!(n_max, Some("6"));
        // DFlash2: spec-type forwarded, length 15 accepted,
        // Hexagon draft engages only with NPU main/auto.
        let mut req = req_for(8192, 99, "hexagon");
        req.draft_model_path = Some("LFM3-1.7B-DFlash2-Q4_0.gguf".into());
        req.draft_backend = Some("npu".into());
        req.draft_max = Some(15);
        req.spec_type = Some("draft-dflash2".into());
        let n = req.normalized().unwrap();
        assert_eq!(n.draft_backend.as_deref(), Some("hexagon"));
        assert_eq!(n.draft_ngl, Some(99));
        let args = server_args(&n, 20130, 8);
        let pos = args.iter().position(|a| a == "--spec-type").unwrap();
        assert_eq!(args[pos + 1], "draft-dflash2");
        let pos = args.iter().position(|a| a == "--spec-draft-n-max").unwrap();
        assert_eq!(args[pos + 1], "15");
        // Explicit CPU main: Hexagon draft honestly downgrades.
        let mut req = req_for(8192, 0, "cpu");
        req.draft_model_path = Some("d.gguf".into());
        req.draft_backend = Some("hexagon".into());
        let n = req.normalized().unwrap();
        assert_eq!(n.draft_backend.as_deref(), Some("cpu"));
        assert_eq!(n.draft_ngl, Some(0));
    }

    #[test]
    fn draft_model_validated_on_load() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = dir.path().join("tiny-Q4_K_M.gguf");
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        std::fs::write(&model_path, &bytes).unwrap();

        let engine = Engine::start(EngineConfig::default());
        // Missing draft on a benchmark (draft_required) load is
        // rejected before any spawn.
        let err = engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                draft_model_path: Some(dir.path().join("nope.gguf").to_string_lossy().into_owned()),
                draft_required: true,
                ..req_for(2048, 0, "cpu")
            })
            .unwrap_err();
        assert!(err.to_string().contains("draft model file not found"));
        // Chat load with a missing/invalid draft falls back to
        // the main model alone and says so in device_note.
        let bad_draft = dir.path().join("bad.gguf");
        std::fs::write(&bad_draft, b"not a gguf").unwrap();
        if find_llama_server(None, None).is_none() {
            engine
                .load(LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    draft_model_path: Some(bad_draft.to_string_lossy().into_owned()),
                    ..req_for(2048, 0, "cpu")
                })
                .unwrap();
            let status = engine.status().unwrap();
            assert!(!status.speculative);
            assert!(
                status
                    .device_note
                    .as_deref()
                    .is_some_and(|n| n.contains("Speculative decoding unavailable")),
                "{:?}",
                status.device_note
            );
            engine.unload();
        }
        if find_llama_server(None, None).is_none() {
            // Valid draft loads in builtin mode; ctx 0 auto-resolves.
            let draft = dir.path().join("draft-Q4_K_M.gguf");
            std::fs::write(&draft, &bytes).unwrap();
            engine
                .load(LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    draft_model_path: Some(draft.to_string_lossy().into_owned()),
                    draft_max: Some(16),
                    ..req_for(0, 0, "cpu")
                })
                .unwrap();
            assert!(engine.status().unwrap().loaded_model.is_some());
            engine.unload();
        }
        engine.shutdown();
    }

    fn tiny_gguf(dir: &std::path::Path, name: &str) -> PathBuf {
        let path = dir.join(name);
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&vibe_local_core::gguf::GGUF_MAGIC.to_le_bytes());
        bytes.extend_from_slice(&3u32.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        bytes.extend_from_slice(&0u64.to_le_bytes());
        std::fs::write(&path, &bytes).unwrap();
        path
    }

    #[test]
    fn mmproj_validated_on_load() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = tiny_gguf(dir.path(), "tiny-Q4_K_M.gguf");
        let engine = Engine::start(EngineConfig::default());
        // Missing mmproj file is rejected before any spawn.
        let err = engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                mmproj_path: Some(
                    dir.path()
                        .join("no-mmproj.gguf")
                        .to_string_lossy()
                        .into_owned(),
                ),
                ..req_for(2048, 0, "cpu")
            })
            .unwrap_err();
        assert!(err.to_string().contains("mmproj file not found"), "{err}");
        // Invalid mmproj header is rejected too.
        let bad = dir.path().join("bad-mmproj.gguf");
        std::fs::write(&bad, b"not a gguf").unwrap();
        assert!(
            engine
                .load(LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    mmproj_path: Some(bad.to_string_lossy().into_owned()),
                    ..req_for(2048, 0, "cpu")
                })
                .is_err()
        );
        if find_llama_server(None, None).is_none() {
            // Valid mmproj + embedding flag load in builtin mode.
            // Builtin chat is text-only, so vision is not claimed.
            let mmproj = tiny_gguf(dir.path(), "mmproj-F16.gguf");
            engine
                .load(LoadRequest {
                    path: model_path.to_string_lossy().into_owned(),
                    mmproj_path: Some(mmproj.to_string_lossy().into_owned()),
                    embedding: true,
                    backend_kind: None,
                    ..req_for(2048, 0, "cpu")
                })
                .unwrap();
            let status = engine.status().unwrap();
            assert!(!status.has_vision);
            assert!(status.has_embeddings);
            engine.unload();
            let status = engine.status().unwrap();
            assert!(!status.has_vision);
            assert!(!status.has_embeddings);
        }
        engine.shutdown();
    }

    #[test]
    fn load_embedding_model_builtin() {
        let dir = tempfile::tempdir().unwrap();
        let model = serde_json::json!({
            "id": "bge-m3",
            "context": 1024,
            "pooling": "mean",
            "min_engine": "b11454",
            "engine": "llamacpp-upstream",
            "format": "gguf",
            "files": [
                {"path": "bge-m3-q8_0.gguf", "role": "model", "bytes": 600,
                 "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"},
            ],
        });
        let engine = Engine::start(EngineConfig::default());
        // The readiness floor refuses before anything is spawned.
        let err = engine
            .load_embedding_model(model.clone(), dir.path(), Some("b11443".into()))
            .unwrap_err();
        assert!(err.to_string().contains("b11454"), "{err}");
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        // The model file must exist for the load to proceed.
        let err = engine
            .load_embedding_model(model.clone(), dir.path(), Some("b11454".into()))
            .unwrap_err();
        assert!(err.to_string().contains("model file not found"), "{err}");
        // With the file in place the catalog load succeeds in builtin
        // mode and the status reports the embedding flag.
        let model_dir = dir.path().join("embedding/models/bge-m3");
        std::fs::create_dir_all(&model_dir).unwrap();
        tiny_gguf(&model_dir, "bge-m3-q8_0.gguf");
        engine
            .load_embedding_model(model.clone(), dir.path(), Some("b11454".into()))
            .unwrap();
        let status = engine.status().unwrap();
        assert!(status.has_embeddings);
        assert!(
            status
                .loaded_model
                .as_deref()
                .unwrap()
                .ends_with("embedding/models/bge-m3/bge-m3-q8_0.gguf")
        );
        assert!(crate::embedding::is_active(
            status.loaded_model.as_deref(),
            &model,
            dir.path()
        ));
        engine.shutdown();
    }

    #[test]
    fn load_decision_model_builtin() {
        let dir = tempfile::tempdir().unwrap();
        let model = serde_json::json!({
            "id": "clef-flash",
            "engine": "llamacpp-upstream",
            "format": "gguf",
            "context": 8192,
            "min_engine": "b11418",
            "files": [
                {"path": "Clef-Flash-Q4_K_M.gguf", "role": "model", "bytes": 6000,
                 "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"},
                {"path": "mmproj-Clef-Flash-Q8_0.gguf", "role": "mmproj", "bytes": 600,
                 "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"},
            ],
        });
        let checkpoint = serde_json::json!({
            "id": "laya-multilingual",
            "engine": "llamacpp",
            "format": "checkpoint",
            "context": 1024,
            "min_engine": "b10269-1.7.0",
            "files": [],
        });
        let engine = Engine::start(EngineConfig::default());
        // The readiness floor refuses before anything is spawned.
        let err = engine
            .load_decision_model(model.clone(), dir.path(), Some("b11370".into()))
            .unwrap_err();
        assert!(err.to_string().contains("b11418"), "{err}");
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        // A checkpoint model resolves to its folder, which the stock
        // engine cannot load as a file.
        let err = engine
            .load_decision_model(checkpoint, dir.path(), None)
            .unwrap_err();
        assert!(err.to_string().contains("model file not found"), "{err}");
        // The model file must exist for the load to proceed.
        let err = engine
            .load_decision_model(model.clone(), dir.path(), Some("b11418".into()))
            .unwrap_err();
        assert!(err.to_string().contains("model file not found"), "{err}");
        // With both files in place the catalog load succeeds in builtin
        // mode; builtin chat is text-only and claims no vision.
        let model_dir = dir.path().join("decision/models/clef-flash");
        std::fs::create_dir_all(&model_dir).unwrap();
        tiny_gguf(&model_dir, "Clef-Flash-Q4_K_M.gguf");
        tiny_gguf(&model_dir, "mmproj-Clef-Flash-Q8_0.gguf");
        engine
            .load_decision_model(model.clone(), dir.path(), Some("b11418".into()))
            .unwrap();
        let status = engine.status().unwrap();
        assert!(!status.has_vision);
        assert!(!status.has_embeddings);
        assert!(
            status
                .loaded_model
                .as_deref()
                .unwrap()
                .ends_with("decision/models/clef-flash/Clef-Flash-Q4_K_M.gguf")
        );
        assert!(crate::decision::is_active(
            status.loaded_model.as_deref(),
            &model,
            dir.path()
        ));
        engine.shutdown();
    }

    #[test]
    fn embeddings_builtin_deterministic() {
        let engine = Engine::start(EngineConfig::default());
        // No model loaded yet.
        assert!(engine.embeddings(vec!["hello".into()]).is_err());
        // Boundary validation happens before the worker is touched.
        assert!(engine.embeddings(vec![]).is_err());
        assert!(engine.embeddings(vec!["  ".into()]).is_err());
        assert!(
            engine
                .embeddings(vec!["x".to_string(); MAX_EMBED_INPUTS + 1])
                .is_err()
        );
        if find_llama_server(None, None).is_some() {
            engine.shutdown();
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = tiny_gguf(dir.path(), "tiny-Q4_K_M.gguf");
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                embedding: true,
                backend_kind: None,
                ..req_for(2048, 0, "cpu")
            })
            .unwrap();
        let reply = engine
            .embeddings(vec!["hello world".into(), "another text".into()])
            .unwrap();
        assert_eq!(reply.engine, "builtin-microeval");
        assert_eq!(reply.vectors.len(), 2);
        assert_eq!(reply.vectors[0].len(), crate::microeval::DET_EMBED_DIM);
        assert_ne!(reply.vectors[0], reply.vectors[1]);
        assert!(reply.prompt_tokens > 0);
        // Deterministic across calls.
        let again = engine.embeddings(vec!["hello world".into()]).unwrap();
        assert_eq!(again.vectors[0], reply.vectors[0]);
        engine.shutdown();
    }

    #[test]
    fn find_llama_server_android_lib_dir() {
        // Skip if the ambient environment already resolves a server (env
        // var or PATH): the lib-dir assertions below assume nothing else
        // wins over the packaged binary.
        if std::env::var_os("VIBE_LLAMA_SERVER").is_some()
            || find_llama_server(None, None).is_some()
        {
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        // An empty lib dir changes nothing.
        assert_eq!(find_llama_server(None, Some(dir.path())), None);
        // A packaged libllama_server.so is found.
        let lib = dir.path().join(LLAMA_SERVER_ANDROID_LIB);
        std::fs::write(&lib, b"fake").unwrap();
        assert_eq!(find_llama_server(None, Some(dir.path())), Some(lib.clone()));
        // An explicit path still wins over the packaged binary.
        let explicit = dir.path().join("my-server");
        std::fs::write(&explicit, b"fake").unwrap();
        assert_eq!(
            find_llama_server(Some(&explicit), Some(dir.path())),
            Some(explicit)
        );
        // A missing lib dir is ignored, like an empty one.
        assert_eq!(
            find_llama_server(None, Some(&dir.path().join("missing"))),
            None
        );
    }

    #[test]
    fn length_empty_reply_error_is_clean_and_log_free() {
        // The 2026-12-13 screenshot: finish_reason length, empty
        // content, and the error quoted slot timing lines.
        let msg = empty_reply_error("length");
        assert!(msg.contains("length limit"), "got {msg}");
        assert!(!msg.contains("print_timing"), "got {msg}");
        assert!(!msg.contains("eval time"), "got {msg}");
        let stop = empty_reply_error("stop");
        assert!(stop.contains("empty reply"), "got {stop}");
    }

    #[test]
    fn server_timing_lines_are_log_noise_real_errors_are_not() {
        for line in [
            "7.21.492.824 I slot print_timing: id 0 | task 0 | prompt eval time = 20678.21 ms / 713 tokens",
            "7.21.492.855 I slot print_timing: id 0 | task 0 | eval time = 415124.10 ms / 1024 tokens",
            "slot update_slots: id 0 | task 0 | new prompt",
        ] {
            assert!(is_server_log_noise(line), "should be noise: {line}");
        }
        for line in [
            "error: failed to load model",
            "common_chat_templates_init: template not supported",
            "ggml_backend_alloc: out of memory",
        ] {
            assert!(!is_server_log_noise(line), "real error: {line}");
        }
    }

    #[test]
    fn ensure_executable_adds_exec_bit() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("llama-server");
        std::fs::write(&path, b"fake").unwrap();
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o644)).unwrap();
            ensure_executable(&path);
            assert_ne!(
                std::fs::metadata(&path).unwrap().permissions().mode() & 0o111,
                0
            );
        }
    }

    #[test]
    fn normalize_backend_cases() {
        assert_eq!(
            normalize_backend("").unwrap(),
            "cpu",
            "omitted = auto/cpu label"
        );
        assert_eq!(normalize_backend(" CPU ").unwrap(), "cpu");
        assert_eq!(normalize_backend("Vulkan").unwrap(), "vulkan");
        assert_eq!(normalize_backend("Hybrid").unwrap(), "hybrid");
        assert_eq!(normalize_backend("cuda").unwrap(), "cuda");
        assert_eq!(normalize_backend("metal").unwrap(), "metal");
        assert_eq!(normalize_backend("hexagon").unwrap(), "hexagon");
        assert_eq!(normalize_backend("npu").unwrap(), "hexagon");
        for bad in ["opencl", "bitnet", "gpu", "cpu2", "vulkan0", "htp"] {
            let err = normalize_backend(bad).unwrap_err();
            assert!(err.to_string().contains("unknown backend"), "{bad}: {err}");
        }
    }

    #[test]
    fn normalized_explicit_cpu_never_npu_or_offload() {
        let mut req = req_for(8192, 99, "cpu");
        req.use_npu = Some(true);
        req.draft_model_path = Some("draft.gguf".into());
        req.draft_ngl = Some(99);
        let normalized = req.normalized().unwrap();
        assert_eq!(normalized.backend, "cpu");
        assert_eq!(normalized.ngl, 0);
        assert_eq!(normalized.draft_ngl, Some(0));
        assert_eq!(normalized.use_npu, Some(false));

        // Auto ("") preserves the toggle/ngl so Hexagon can engage.
        let mut auto = req_for(8192, 99, "");
        auto.use_npu = Some(true);
        let normalized = auto.normalized().unwrap();
        assert_eq!(normalized.backend, "cpu");
        assert_eq!(normalized.ngl, 99);
        assert_eq!(normalized.use_npu, Some(true));

        // GPU backends never route to the NPU; explicit NPU enables it.
        for backend in ["vulkan", "hybrid", "cuda", "metal"] {
            let mut req = req_for(8192, 99, backend);
            req.use_npu = Some(true);
            assert_eq!(req.normalized().unwrap().use_npu, Some(false), "{backend}");
        }
        for backend in ["hexagon", "npu"] {
            let mut req = req_for(8192, 99, backend);
            req.use_npu = Some(false);
            let normalized = req.normalized().unwrap();
            assert_eq!(normalized.backend, "hexagon", "{backend}");
            assert_eq!(normalized.use_npu, Some(true), "{backend}");
        }
        assert!(req_for(8192, 0, "opencl").normalized().is_err());
        assert!(req_for(8192, 0, "opencl").validate().is_err());
    }

    #[test]
    fn cpu_fallback_request_is_effective_cpu() {
        let mut req = req_for(8192, 99, "vulkan");
        req.draft_model_path = Some("draft.gguf".into());
        req.draft_ngl = Some(99);
        req.use_npu = Some(true);
        let fallback = req.cpu_fallback();
        assert_eq!(fallback.backend, "cpu");
        assert_eq!(fallback.ngl, 0);
        assert_eq!(fallback.draft_ngl, Some(0));
        assert_eq!(fallback.use_npu, Some(false));
        assert_eq!(fallback.ctx, 8192, "ctx survives the fallback");
    }

    #[test]
    fn hybrid_ngl_partial_layers() {
        // 28 blocks: selector fractions round to whole layers,
        // always leaving at least one layer on the CPU.
        assert_eq!(hybrid_ngl(Some(28), 0.25), Some(7));
        assert_eq!(hybrid_ngl(Some(28), 0.5), Some(14));
        assert_eq!(hybrid_ngl(Some(28), 0.75), Some(21));
        assert_eq!(hybrid_ngl(Some(2), 0.75), Some(1));
        assert_eq!(hybrid_ngl(Some(1), 0.5), Some(1));
        // No block count: no guess.
        assert_eq!(hybrid_ngl(None, 0.5), None);
        assert_eq!(hybrid_ngl(Some(0), 0.5), None);
        // Fraction validation on the load request.
        let mut req = req_for(8192, 0, "hybrid");
        req.gpu_offload_fraction = Some(0.5);
        assert!(req.validate().is_ok());
        for bad in [0.0, 1.0, -0.5, f64::NAN] {
            req.gpu_offload_fraction = Some(bad);
            assert!(req.validate().is_err(), "{bad}");
        }
        // CPU fallback clears the fraction with the label.
        req.gpu_offload_fraction = Some(0.5);
        assert_eq!(req.cpu_fallback().gpu_offload_fraction, None);
    }

    #[test]
    fn parse_device_engagement_requires_device_and_offload() {
        // Pinned llama.cpp load log shape.
        let engaged = [
            "llama_model_load_from_file_impl: using device Vulkan0 (Mali-G610) (unknown id) - 8192 MiB free",
            "load_tensors: offloading output layer to GPU",
            "load_tensors: offloaded 29/29 layers to GPU",
            "load_tensors:        Vulkan0 model buffer size =  1024.00 MiB",
        ];
        let parsed = parse_device_engagement(engaged, "Vulkan").unwrap();
        assert_eq!(parsed.device, "Vulkan0");
        assert_eq!(parsed.offloaded_layers, 29);
        assert_eq!(parsed.total_layers, Some(29));
        assert_eq!(parsed.offload_fraction(), Some(1.0));

        // Partial (hybrid) offload: measured fraction is N/M.
        let parsed = parse_device_engagement(
            [
                "using device Vulkan0 (Mali-G610) - 8192 MiB free",
                "load_tensors: offloaded 14/29 layers to GPU",
            ],
            "Vulkan",
        )
        .unwrap();
        assert_eq!(parsed.offloaded_layers, 14);
        assert_eq!(parsed.total_layers, Some(29));
        assert!((parsed.offload_fraction().unwrap() - 14.0 / 29.0).abs() < 1e-12);

        // Healthy but CPU: no device line, no offload line.
        assert_eq!(
            parse_device_engagement(["main: server is listening"], "Vulkan"),
            None
        );
        // Device attached but nothing offloaded is a CPU run.
        assert_eq!(
            parse_device_engagement(
                [
                    "using device Vulkan0 (Mali) - 8192 MiB free",
                    "load_tensors: offloaded 0/29 layers to GPU",
                ],
                "Vulkan"
            ),
            None
        );
        // Offload without a named device does not say which backend ran.
        assert_eq!(
            parse_device_engagement(["load_tensors: offloaded 29/29 layers to GPU"], "Vulkan"),
            None
        );
        // Another backend's device is not Vulkan engagement.
        assert_eq!(
            parse_device_engagement(
                [
                    "using device CUDA0 (RTX) - 8192 MiB free",
                    "load_tensors: offloaded 29/29 layers to GPU",
                ],
                "Vulkan"
            ),
            None
        );
        // Timestamped log prefix still parses; CUDA prefix works too.
        let parsed = parse_device_engagement(
            [
                "0.00.001.234 I llama_model_load: using device CUDA0 (RTX 4060) - 8192 MiB free",
                "0.00.002.000 I llm_load_tensors: offloaded 33/33 layers to GPU",
            ],
            "CUDA",
        )
        .unwrap();
        assert_eq!(parsed.device, "CUDA0");
        assert_eq!(parsed.offloaded_layers, 33);
    }

    #[test]
    fn stderr_drain_survives_invalid_utf8_before_engagement_proof() {
        // Regression (Nothing Phone (2a), 2026-12-16): at
        // --verbosity 4 the GGUF metadata dump can emit a line
        // that is not valid UTF-8 (40-byte truncation splitting a
        // character). BufRead::lines() errors on it and the old
        // drain broke, freezing the tail at `kv 33` before the
        // engagement proof lines — healthy Vulkan read as CPU.
        let mut bytes = Vec::new();
        bytes.extend_from_slice(b"llama_model_loader: - kv 33: tokenizer.ggml.pre = lfm2\n");
        bytes.extend_from_slice(
            b"llama_model_loader: - kv 34: tokenizer.chat_template = \xff\xfe\x80\n",
        );
        bytes.extend_from_slice(
            b"llama_prepare_model_devices: using device Vulkan0 (Mali-G610) (unknown id) - 11401 MiB free\n",
        );
        bytes.extend_from_slice(b"load_tensors: offloaded 25/25 layers to GPU\n");
        let tail: StderrTail = Arc::new(Mutex::new(StderrBuffer::default()));
        drain_stderr(std::io::Cursor::new(bytes), &tail);
        let lines = stderr_tail_lines(&tail);
        let parsed = parse_device_engagement(lines.iter().map(String::as_str), "Vulkan").unwrap();
        assert_eq!(parsed.device, "Vulkan0");
        assert_eq!(parsed.offloaded_layers, 25);
    }

    #[test]
    fn find_vulkan_llama_server_never_uses_cpu_binary() {
        if std::env::var_os(VULKAN_LLAMA_SERVER_ENV).is_some() {
            return; // ambient explicit Vulkan path would win
        }
        let dir = tempfile::tempdir().unwrap();
        // Only the CPU packaged binary present: Vulkan is unavailable,
        // never a silent spawn of the CPU binary.
        std::fs::write(dir.path().join(LLAMA_SERVER_ANDROID_LIB), b"fake").unwrap();
        assert_eq!(find_vulkan_llama_server(None, Some(dir.path())), None);
        // Packaged Vulkan lib is found.
        let vulkan_lib = dir.path().join(LLAMA_SERVER_VULKAN_ANDROID_LIB);
        std::fs::write(&vulkan_lib, b"fake").unwrap();
        assert_eq!(
            find_vulkan_llama_server(None, Some(dir.path())),
            Some(vulkan_lib)
        );
        // An explicit distinct Vulkan path wins over the packaged lib.
        let explicit = dir.path().join("my-vulkan-server");
        std::fs::write(&explicit, b"fake").unwrap();
        assert_eq!(
            find_vulkan_llama_server(Some(&explicit), Some(dir.path())),
            Some(explicit)
        );
        // No lib dir, no explicit path: unavailable (no PATH fallthrough).
        assert_eq!(find_vulkan_llama_server(None, None), None);
    }

    /// Fake llama-server: records argv/env as JSON lines, prints
    /// the given stderr lines, then serves /health + /completion.
    #[cfg(unix)]
    fn fake_llama_server(dir: &Path, name: &str, stderr_lines: &[&str]) -> (PathBuf, PathBuf) {
        use std::os::unix::fs::PermissionsExt;
        let record = dir.join(format!("{name}.record.jsonl"));
        let lines_json = serde_json::to_string(stderr_lines).unwrap();
        let script = format!(
            "#!/usr/bin/env python3\n\
             import sys, os, json\n\
             from http.server import BaseHTTPRequestHandler, HTTPServer\n\
             record = {record:?}\n\
             with open(record, 'a') as f:\n\
             \x20   f.write(json.dumps({{'argv': sys.argv[1:], 'env': {{k: os.environ.get(k) for k in ['GGML_VK_VISIBLE_DEVICES', 'CUDA_VISIBLE_DEVICES', 'LLAMA_ARG_DEVICE', 'GGML_VK_DEVICE']}}}}) + '\\n')\n\
             for line in {lines_json}:\n\
             \x20   print(line, file=sys.stderr, flush=True)\n\
             port = int(sys.argv[sys.argv.index('--port') + 1])\n\
             class H(BaseHTTPRequestHandler):\n\
             \x20   def log_message(self, *a): pass\n\
             \x20   def do_GET(self):\n\
             \x20       body = b'{{\"status\":\"ok\"}}'\n\
             \x20       self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)\n\
             \x20   def do_POST(self):\n\
             \x20       n = int(self.headers.get('Content-Length', 0)); raw = self.rfile.read(n)\n\
             \x20       try:\n\
             \x20           req = json.loads(raw or b'{{}}')\n\
             \x20       except Exception:\n\
             \x20           req = {{}}\n\
             \x20       if req.get('stream'):\n\
             \x20           body = b'data: {{\"content\":\"hello world\",\"stop\":false}}\\n\\ndata: {{\"content\":\"\",\"stop\":true}}\\n\\n'\n\
             \x20           self.send_response(200); self.send_header('Content-Type', 'text/event-stream'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body); return\n\
             \x20       body = json.dumps({{'content': 'hello world again', 'timings': {{'prompt_n': 200, 'prompt_ms': 100.0, 'predicted_n': 32, 'predicted_ms': 1000.0}}}}).encode()\n\
             \x20       self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)\n\
             HTTPServer(('127.0.0.1', port), H).serve_forever()\n",
            record = record.to_string_lossy(),
        );
        let path = dir.join(name);
        std::fs::write(&path, script).unwrap();
        std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o755)).unwrap();
        (path, record)
    }

    #[cfg(unix)]
    fn last_spawn_record(record: &Path) -> serde_json::Value {
        let text = std::fs::read_to_string(record)
            .unwrap_or_else(|e| panic!("spawn record {}: {e}", record.display()));
        let last = text.lines().last().expect("at least one spawn recorded");
        serde_json::from_str(last).unwrap()
    }

    #[cfg(unix)]
    fn engine_with(
        cpu: Option<PathBuf>,
        vulkan: Option<PathBuf>,
        lib_dir: Option<PathBuf>,
        port: u16,
    ) -> Arc<Engine> {
        Engine::start(EngineConfig {
            llama_server_path: cpu,
            vulkan_llama_server_path: vulkan,
            bitnet_server_path: None,
            android_lib_dir: lib_dir,
            internal_port: port,
            idle_secs: 300,
        })
    }

    const VULKAN_ENGAGED_LOG: &[&str] = &[
        "llama_prepare_model_devices: using device Vulkan0 (Mali-G610 MC4) (unknown id) - 11401 MiB free",
        "load_tensors: offloaded 17/17 layers to GPU",
        "load_tensors:        Vulkan0 model buffer size =  1024.00 MiB",
    ];

    #[cfg(unix)]
    #[test]
    fn vulkan_load_engages_with_explicit_device_and_env() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (vulkan, record) = fake_llama_server(dir.path(), "llama-vulkan", VULKAN_ENGAGED_LOG);
        let engine = engine_with(None, Some(vulkan), None, 20221);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "vulkan")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "vulkan");
        assert_eq!(status.device.as_deref(), Some("Vulkan"));
        assert_eq!(status.engine, "llama-server");
        assert!(status.device_note.is_none());
        let spawn = last_spawn_record(&record);
        let argv: Vec<&str> = spawn["argv"]
            .as_array()
            .unwrap()
            .iter()
            .map(|a| a.as_str().unwrap())
            .collect();
        let device_at = argv
            .iter()
            .position(|a| *a == "--device")
            .expect("--device passed");
        assert_eq!(argv[device_at + 1], "Vulkan0");
        // llama.cpp suppresses LLAMA_LOG_INFO (the engagement
        // proof) at its default verbosity threshold; the spawn
        // must raise it to trace or the gate can never see proof.
        let verbosity_at = argv
            .iter()
            .position(|a| *a == "--verbosity")
            .expect("--verbosity passed");
        assert_eq!(argv[verbosity_at + 1], "4");
        assert_eq!(spawn["env"]["GGML_VK_VISIBLE_DEVICES"], "0");
        assert_eq!(spawn["env"]["CUDA_VISIBLE_DEVICES"], "");
        assert!(spawn["env"]["LLAMA_ARG_DEVICE"].is_null());
        assert!(
            spawn["env"]["GGML_VK_DEVICE"].is_null(),
            "no bogus env knob"
        );
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn vulkan_engagement_survives_startup_log_flood() {
        // Regression (Nothing Phone (2a), 2026-12-15): the
        // engagement lines rolled out of the 256-line stderr tail
        // under the rest of llama-server's startup logging, so an
        // engaged Vulkan load read as healthy-on-CPU. The proof
        // lines are sticky now; flood well past the tail size.
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let mut lines: Vec<String> = VULKAN_ENGAGED_LOG.iter().map(|s| s.to_string()).collect();
        for i in 0..600 {
            lines.push(format!("srv  startup log line {i}"));
        }
        let refs: Vec<&str> = lines.iter().map(String::as_str).collect();
        let (vulkan, _record) = fake_llama_server(dir.path(), "llama-vulkan", &refs);
        let engine = engine_with(None, Some(vulkan), None, 20230);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "vulkan")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "vulkan");
        assert_eq!(status.device.as_deref(), Some("Vulkan"));
        assert!(status.device_note.is_none());
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn vulkan_healthy_without_engagement_falls_back_to_cpu() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        // Vulkan binary becomes healthy but logs a CPU run.
        let (vulkan, vulkan_record) = fake_llama_server(
            dir.path(),
            "llama-vulkan",
            &["load_tensors: offloaded 0/29 layers to GPU"],
        );
        let (cpu, cpu_record) = fake_llama_server(dir.path(), "llama-cpu", &[]);
        let engine = engine_with(Some(cpu), Some(vulkan), None, 20222);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "vulkan")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "cpu", "stored request is the CPU fallback");
        assert_eq!(status.device.as_deref(), Some("CPU"));
        let note = status.device_note.expect("fallback reason visible");
        assert!(note.contains("Vulkan did not engage"), "{note}");
        // The Vulkan spawn was attempted with the explicit device;
        // the CPU fallback spawn has no device and hides GPUs.
        let vulkan_spawn = last_spawn_record(&vulkan_record);
        assert!(
            vulkan_spawn["argv"]
                .as_array()
                .unwrap()
                .iter()
                .any(|a| a == "Vulkan0")
        );
        let cpu_spawn = last_spawn_record(&cpu_record);
        assert!(
            !cpu_spawn["argv"]
                .as_array()
                .unwrap()
                .iter()
                .any(|a| a == "--device")
        );
        assert_eq!(cpu_spawn["env"]["GGML_VK_VISIBLE_DEVICES"], "");
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn vulkan_binary_missing_falls_back_honestly() {
        if std::env::var_os(VULKAN_LLAMA_SERVER_ENV).is_some() {
            return;
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (cpu, _record) = fake_llama_server(dir.path(), "llama-cpu", &[]);
        // Empty lib dir: no packaged Vulkan lib. The CPU explicit
        // path must not be reused as the Vulkan binary.
        let engine = engine_with(Some(cpu), None, Some(dir.path().to_path_buf()), 20223);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "vulkan")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "cpu");
        assert_eq!(status.device.as_deref(), Some("CPU"));
        let note = status.device_note.expect("fallback reason visible");
        assert!(note.contains("not packaged"), "{note}");
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn cpu_missing_vulkan_present_routes_to_vulkan() {
        if find_llama_server(None, None).is_some()
            || std::env::var_os(VULKAN_LLAMA_SERVER_ENV).is_some()
        {
            return; // ambient CPU binary would make "CPU missing" false
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (vulkan, _record) = fake_llama_server(dir.path(), "llama-vulkan", VULKAN_ENGAGED_LOG);
        let engine = engine_with(None, Some(vulkan), Some(dir.path().to_path_buf()), 20224);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "vulkan")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.engine, "llama-server", "not the builtin micro-eval");
        assert_eq!(status.backend, "vulkan");
        assert_eq!(status.device.as_deref(), Some("Vulkan"));
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn explicit_cpu_load_spawns_no_device_no_offload() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (cpu, record) = fake_llama_server(dir.path(), "llama-cpu", &[]);
        let engine = engine_with(Some(cpu), None, None, 20225);
        let mut req = req_for(8192, 99, "cpu");
        req.path = model_path.to_string_lossy().into_owned();
        req.use_npu = Some(true);
        engine.load(req).unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "cpu");
        assert_eq!(status.device.as_deref(), Some("CPU"));
        let spawn = last_spawn_record(&record);
        let argv: Vec<&str> = spawn["argv"]
            .as_array()
            .unwrap()
            .iter()
            .map(|a| a.as_str().unwrap())
            .collect();
        assert!(!argv.contains(&"--device"), "explicit cpu: {argv:?}");
        let ngl_at = argv.iter().position(|a| *a == "-ngl").expect("-ngl passed");
        assert_eq!(argv[ngl_at + 1], "0", "explicit cpu never offloads");
        assert_eq!(spawn["env"]["GGML_VK_VISIBLE_DEVICES"], "");
        assert_eq!(spawn["env"]["CUDA_VISIBLE_DEVICES"], "");
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn cuda_without_engagement_relabels_cpu() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (cpu, _record) = fake_llama_server(dir.path(), "llama-cpu", &[]);
        let engine = engine_with(Some(cpu), None, None, 20226);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "cuda")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "cpu");
        assert_eq!(status.device.as_deref(), Some("CPU"));
        assert!(
            status
                .device_note
                .as_deref()
                .unwrap_or("")
                .contains("cuda did not engage"),
            "{:?}",
            status.device_note
        );
        engine.shutdown();
    }

    #[cfg(unix)]
    #[test]
    fn cuda_with_engagement_keeps_label() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let (cuda, _record) = fake_llama_server(
            dir.path(),
            "llama-cuda",
            &[
                "llama_model_load_from_file_impl: using device CUDA0 (RTX 4060) - 8192 MiB free",
                "load_tensors: offloaded 33/33 layers to GPU",
            ],
        );
        let engine = engine_with(Some(cuda), None, None, 20227);
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 99, "cuda")
            })
            .unwrap();
        let status = engine.status().unwrap();
        assert_eq!(status.backend, "cuda");
        assert_eq!(status.device.as_deref(), Some("CUDA0"));
        engine.shutdown();
    }

    #[test]
    fn unknown_backend_load_fails() {
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let engine = Engine::start(EngineConfig {
            internal_port: 20228,
            ..Default::default()
        });
        let err = engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 0, "opencl")
            })
            .unwrap_err();
        assert!(err.to_string().contains("unknown backend"), "{err}");
        assert!(engine.status().unwrap().loaded_model.is_none());
        engine.shutdown();
    }

    #[test]
    fn builtin_microeval_benchmark_rejected() {
        if find_llama_server(None, None).is_some() {
            return; // real binary present; builtin path not exercised
        }
        let dir = tempfile::tempdir().unwrap();
        let model_path = synthetic_gguf(dir.path(), "tiny-Q4_K_M.gguf", "llama");
        let engine = Engine::start(EngineConfig {
            internal_port: 20229,
            ..Default::default()
        });
        engine
            .load(LoadRequest {
                path: model_path.to_string_lossy().into_owned(),
                ..req_for(8192, 0, "cpu")
            })
            .unwrap();
        assert_eq!(engine.status().unwrap().engine, "builtin-microeval");
        let err = engine.vibebench(5).unwrap_err();
        assert!(err.to_string().contains("builtin"), "{err}");
        assert!(err.to_string().contains("refusing to benchmark"), "{err}");
        engine.shutdown();
    }
}
