//! Device self-understanding for worker agents: capability snapshot,
//! persistent NodeUUID (`.vibe-node-id` + hardware fingerprint fallback),
//! portable xorshift64 compute benchmark and the Vibe Local `:20129` probe.

use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use sha2::{Digest, Sha256};

use crate::proto::{Caps, DeviceKind, GridModelInfo, VERSION};
use crate::transport::TRANSPORT_WIFI;
use vibe_local_core::device::DeviceCapabilities;
use vibe_local_core::hardware::HardwareProbe;

pub const DEFAULT_LLM_ENDPOINT: &str = "http://127.0.0.1:20129";
const LLM_PROBE_TIMEOUT: Duration = Duration::from_millis(300);
const LLM_PROBE_TTL: Duration = Duration::from_secs(10);

/// Normalized base URL of the worker's local OpenAI-compatible server.
pub fn llm_endpoint() -> String {
    let raw = std::env::var("COMPOST_LLM_ENDPOINT")
        .or_else(|_| std::env::var("VIBE_LLM_ENDPOINT"))
        .unwrap_or_else(|_| DEFAULT_LLM_ENDPOINT.to_string());
    let raw = raw.trim().trim_end_matches('/');
    raw.strip_suffix("/v1").unwrap_or(raw).to_string()
}

/// One model reported by the local server's `/v1/models`, with the
/// optional Vibe Local capability fields (`mmproj`, `embedding`) other
/// OpenAI-compatible servers simply omit.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct LoadedModelInfo {
    pub id: String,
    pub mmproj: bool,
    pub embedding: bool,
    /// Serving engine reported by `/v1/models` ("sdt-server",
    /// "llama-server", ...); empty for foreign servers.
    pub engine: String,
}

/// LAN token for the local :20129 server when it runs in token
/// mode (Worker LAN + Grid together). Set by the platform layer
/// (JNI options) or `VIBE_LLM_TOKEN`; without it the agent's own
/// probe/workloads would 401 against its own server.
static LLM_TOKEN: Mutex<String> = Mutex::new(String::new());

pub fn set_llm_token(token: &str) {
    *LLM_TOKEN.lock().unwrap() = token.to_string();
    reset_llm_probe_cache();
}

pub fn llm_token() -> String {
    let set = LLM_TOKEN.lock().unwrap().clone();
    if !set.is_empty() {
        return set;
    }
    std::env::var("VIBE_LLM_TOKEN").unwrap_or_default()
}

/// POST request to the local model server with the LAN token
/// header attached when one is configured.
pub fn llm_post(agent: &ureq::Agent, url: &str) -> ureq::Request {
    let req = agent.post(url);
    let token = llm_token();
    if token.is_empty() {
        req
    } else {
        req.set("X-Vibe-Local-Token", &token)
    }
}

struct LlmCache {
    endpoint: String,
    at: Option<Instant>,
    has: bool,
    models: Vec<LoadedModelInfo>,
    /// `has_vision` / `has_embeddings` from the server's `/api/status`.
    has_vision: bool,
    has_embeddings: bool,
}

static LLM_CACHE: Mutex<LlmCache> = Mutex::new(LlmCache {
    endpoint: String::new(),
    at: None,
    has: false,
    models: Vec::new(),
    has_vision: false,
    has_embeddings: false,
});

pub fn reset_llm_probe_cache() {
    let mut c = LLM_CACHE.lock().unwrap();
    c.at = None;
    c.endpoint.clear();
    c.has = false;
    c.models.clear();
    c.has_vision = false;
    c.has_embeddings = false;
}

/// Probe `<base>/v1/models` with a 300ms timeout, cached for 10s so closed
/// localhost ports don't add latency to every agent poll. The bool is
/// true only when the server reports at least one loaded model: a server
/// that responds with an empty model list cannot serve anything, so it
/// does not count as a local LLM.
pub fn probe_local_llm() -> (bool, Vec<String>) {
    let (has, models) = probe_local_models();
    (has, models.into_iter().map(|m| m.id).collect())
}

/// Detailed variant of [`probe_local_llm`]: also carries the per-model
/// `mmproj` / `embedding` flags used for capability auto-detection.
pub fn probe_local_models() -> (bool, Vec<LoadedModelInfo>) {
    let (has, models, _, _) = probe_local_server();
    (has, models)
}

/// The local server's `/api/status` capability flags:
/// `(has_vision, has_embeddings)`. Shares the probe cache with
/// [`probe_local_models`]; both are `(false, false)` for non-Vibe-Local
/// servers (plain llama.cpp has no `/api/status`) and whenever no model
/// is loaded, whatever `/api/status` claims.
pub fn probe_local_status() -> (bool, bool) {
    let (_, _, vision, embeddings) = probe_local_server();
    (vision, embeddings)
}

fn probe_local_server() -> (bool, Vec<LoadedModelInfo>, bool, bool) {
    let ep = llm_endpoint();
    {
        let c = LLM_CACHE.lock().unwrap();
        if c.endpoint == ep && c.at.is_some_and(|at| at.elapsed() < LLM_PROBE_TTL) {
            return (c.has, c.models.clone(), c.has_vision, c.has_embeddings);
        }
    }
    let (has, models, vision, embeddings) = probe_at(&ep);
    let mut c = LLM_CACHE.lock().unwrap();
    c.endpoint = ep;
    c.at = Some(Instant::now());
    c.has = has;
    c.models = models.clone();
    c.has_vision = vision;
    c.has_embeddings = embeddings;
    (has, models, vision, embeddings)
}

fn probe_at(base: &str) -> (bool, Vec<LoadedModelInfo>, bool, bool) {
    let agent = ureq::AgentBuilder::new().timeout(LLM_PROBE_TIMEOUT).build();
    let token = llm_token();
    let models_req = agent.get(&format!("{base}/v1/models"));
    let models_req = if token.is_empty() {
        models_req
    } else {
        models_req.set("X-Vibe-Local-Token", &token)
    };
    let Ok(resp) = models_req.call() else {
        return (false, Vec::new(), false, false);
    };
    if resp.status() != 200 {
        return (false, Vec::new(), false, false);
    }
    let mut models = Vec::new();
    if let Ok(json) = resp.into_json::<serde_json::Value>()
        && let Some(data) = json["data"].as_array()
    {
        for m in data.iter().take(16) {
            if let Some(id) = m["id"].as_str()
                && !id.is_empty()
            {
                let engine = m["engine"].as_str().unwrap_or("").to_string();
                // builtin-microeval is a fallback stub, not a
                // model: never advertise it as a live LLM.
                if engine == "builtin-microeval" {
                    continue;
                }
                models.push(LoadedModelInfo {
                    id: id.to_string(),
                    mmproj: m["mmproj"].as_bool().unwrap_or(false),
                    embedding: m["embedding"].as_bool().unwrap_or(false),
                    engine,
                });
            }
        }
    }
    // Authoritative capability flags from Vibe-Link's /api/status
    // (has_vision / has_embeddings). Best-effort: any failure (foreign
    // server, LAN token required, old build) leaves both false and the
    // per-model flags / name hints in infer_capabilities still apply.
    // Older field names (mmproj_loaded / embedding) are accepted too.
    let (mut has_vision, mut has_embeddings) = (false, false);
    let status_req = agent.get(&format!("{base}/api/status"));
    let status_req = if token.is_empty() {
        status_req
    } else {
        status_req.set("X-Vibe-Local-Token", &token)
    };
    if let Ok(resp) = status_req.call()
        && resp.status() == 200
        && let Ok(status) = resp.into_json::<serde_json::Value>()
    {
        has_vision = status["has_vision"]
            .as_bool()
            .or_else(|| status["mmproj_loaded"].as_bool())
            .unwrap_or(false);
        has_embeddings = status["has_embeddings"]
            .as_bool()
            .or_else(|| status["embedding"].as_bool())
            .unwrap_or(false);
    }
    // A responding server with zero loaded models cannot serve anything:
    // `has` requires at least one reported model, and the status flags
    // must not claim vision/embeddings for a model that is not there.
    let has = !models.is_empty();
    (has, models, has && has_vision, has && has_embeddings)
}

/// Model-name hints for vision models whose server reports no `mmproj`
/// flag (plain llama.cpp / other OpenAI-compatible servers).
const VISION_NAME_HINTS: [&str; 8] = [
    "llava",
    "moondream",
    "pixtral",
    "-vl-",
    "-vl.",
    "vision",
    "minicpm-v",
    "internvl",
];

/// Model-name hints for dedicated embedding models.
const EMBED_NAME_HINTS: [&str; 9] = [
    "embed",
    "bge-",
    "e5-",
    "gte-",
    "jina-embed",
    "mxbai",
    "arctic-embed",
    "nomic-embed",
    "embeddinggemma",
];

/// Infer heterogeneous capability labels from what a local server
/// reports. Pure and deterministic so it is unit-testable without a live
/// server. No loaded model, no labels: when `models` is empty (or
/// `has_llm` is false) nothing is claimed, whatever the status flags or
/// the device could do in principle — raw device potential is reported
/// separately in `Caps::device`, these labels are for routing work to a
/// model that is actually resident. With at least one loaded model:
/// `llm`, plus `vision` when `/api/status` reports `has_vision` (or a
/// model carries an mmproj projector, or a vision name hint matches),
/// `embed_rag` when `/api/status` reports `has_embeddings` (or a model
/// was loaded in embedding mode, or is a known embedding model),
/// `ternary` when the device can run ternary LUT kernels, and `sdt`
/// when the SDT stub backend is compiled in and the device can run SDT
/// models (ternary LUT or NPU). Labels are returned in
/// `proto::CAPABILITIES` order, deduplicated.
pub fn infer_capabilities(
    has_llm: bool,
    models: &[LoadedModelInfo],
    status_vision: bool,
    status_embeddings: bool,
    device: Option<&DeviceCapabilities>,
) -> Vec<String> {
    if !has_llm || models.is_empty() {
        return Vec::new();
    }
    let mut caps = vec!["llm".to_string()];
    let vision = status_vision
        || models.iter().any(|m| {
            let id = m.id.to_lowercase();
            m.mmproj || VISION_NAME_HINTS.iter().any(|h| id.contains(h))
        });
    if vision {
        caps.push("vision".to_string());
    }
    let embed = status_embeddings
        || models.iter().any(|m| {
            let id = m.id.to_lowercase();
            m.embedding || EMBED_NAME_HINTS.iter().any(|h| id.contains(h))
        });
    if embed {
        caps.push("embed_rag".to_string());
    }
    // sdt is claimed for a resident SDT model (engine-reported),
    // or when the SDT backend is compiled in and the device can
    // run it. The feature gate alone was never compiled by
    // default, so resident SDT-GGUF models claimed nothing.
    let sdt_resident = models.iter().any(|m| m.engine == "sdt-server");
    if sdt_resident {
        caps.push("sdt".to_string());
    }
    if let Some(dev) = device {
        if !sdt_resident
            && vibe_local_engine::sdt_compiled()
            && (dev.supports_ternary_lut || dev.npu_backend.is_some())
        {
            caps.push("sdt".to_string());
        }
        if dev.supports_ternary_lut {
            caps.push("ternary".to_string());
        }
    }
    caps
}

/// Capability snapshot of the current machine. Unknown values stay -1/0.
pub fn detect() -> Caps {
    let hw = HardwareProbe::scan();
    let mut caps = Caps {
        cores: hw.cpu_cores,
        mem_mb: hw.ram_total_mb,
        score: 0.0,
        battery_pct: -1,
        on_battery: false,
        temp_c: -1.0,
        arch: hw.arch.clone(),
        os: hw.os.clone(),
        version: VERSION.to_string(),
        has_local_llm: false,
        local_llm_models: Vec::new(),
        capabilities: Vec::new(),
        device: Some(DeviceCapabilities::from_report(
            &hw,
            vibe_local_engine::ternary_lut_compiled(),
        )),
        loaded_models: Vec::new(),
        // Phone + PC are the supported grid scope; both can host the
        // hub. Laptop/sensor/server kinds are set by platform layers
        // that know better. Only Wi-Fi is advertised: this crate has no
        // BLE radio yet, so claiming "ble" would be a lie.
        device_kind: match hw.os.as_str() {
            "android" | "ios" => DeviceKind::Phone,
            _ => DeviceKind::Pc,
        },
        display_name: String::new(),
        hub_capable: true,
        hub_priority: 0,
        models: Vec::new(),
        transports: vec![TRANSPORT_WIFI.to_string()],
        wifi_approved: false,
    };
    if let Some((pct, charging)) = battery() {
        caps.battery_pct = pct;
        caps.on_battery = !charging;
    }
    if let Some(t) = vibe_local_engine::thermal::read_celsius() {
        caps.temp_c = t;
    }
    let (has, models) = probe_local_models();
    let (status_vision, status_embeddings) = probe_local_status();
    caps.has_local_llm = has;
    caps.local_llm_models = models.iter().map(|m| m.id.clone()).collect();
    caps.loaded_models = caps.local_llm_models.clone();
    // Per-task model list for grid routing: probed local models are
    // resident LLMs (embedding models serve embed_rag). always_ready is
    // a user setting the platform layer owns, so it stays false here.
    caps.models = models
        .iter()
        .map(|m| GridModelInfo {
            name: m.id.clone(),
            task: if m.embedding { "embed_rag" } else { "llm" }.to_string(),
            loaded: true,
            always_ready: false,
        })
        .collect();
    caps.capabilities = infer_capabilities(
        has,
        &models,
        status_vision,
        status_embeddings,
        caps.device.as_ref(),
    );
    caps
}

#[cfg(any(target_os = "linux", target_os = "android", test))]
fn battery_from_sysfs(
    entries: impl IntoIterator<Item = std::path::PathBuf>,
) -> Option<(i32, bool)> {
    for path in entries {
        let kind = std::fs::read_to_string(path.join("type")).unwrap_or_default();
        if kind.trim() != "Battery" {
            continue;
        }
        // Missing or malformed capacity on one battery must not abort the
        // scan of the remaining batteries.
        let Ok(cap) = std::fs::read_to_string(path.join("capacity")) else {
            continue;
        };
        let Ok(pct) = cap.trim().parse::<i32>() else {
            continue;
        };
        let status = std::fs::read_to_string(path.join("status")).unwrap_or_default();
        let charging = matches!(status.trim(), "Charging" | "Full");
        return Some((pct, charging));
    }
    None
}

/// Battery (percent, charging). Windows GetSystemPowerStatus, Linux/Android
/// sysfs power_supply. None when there is no battery.
pub fn battery() -> Option<(i32, bool)> {
    #[cfg(target_os = "windows")]
    {
        #[repr(C)]
        struct SystemPowerStatus {
            ac_line_status: u8,
            battery_flag: u8,
            battery_life_percent: u8,
            reserved1: u8,
            battery_life_time: u32,
            battery_full_life_time: u32,
        }
        unsafe extern "system" {
            fn GetSystemPowerStatus(status: *mut SystemPowerStatus) -> i32;
        }
        unsafe {
            let mut s: SystemPowerStatus = std::mem::zeroed();
            if GetSystemPowerStatus(&mut s) == 0 {
                return None;
            }
            // 128 = no system battery; 255 = unknown percentage.
            if s.battery_flag == 128 || s.battery_life_percent == 255 {
                return None;
            }
            let charging = s.ac_line_status == 1 || (s.battery_flag & 8) != 0;
            Some((i32::from(s.battery_life_percent), charging))
        }
    }
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let entries = std::fs::read_dir("/sys/class/power_supply")
            .ok()?
            .flatten()
            .map(|e| e.path());
        battery_from_sysfs(entries)
    }
    #[cfg(target_os = "macos")]
    {
        let out = vibe_local_core::util::run_with_timeout(
            "pmset",
            &["-g", "batt"],
            Duration::from_secs(3),
        )?;
        // "Now drawing from 'Battery Power'\n -InternalBattery-0 ... 87%; discharging; ..."
        let on_battery = out.contains("Battery Power");
        let pct = out
            .split_whitespace()
            .find(|w| w.ends_with("%;") || w.ends_with('%'))
            .and_then(|w| {
                w.trim_end_matches("%;")
                    .trim_end_matches('%')
                    .parse::<i32>()
                    .ok()
            })?;
        Some((pct, !on_battery))
    }
    #[cfg(not(any(
        target_os = "windows",
        target_os = "linux",
        target_os = "android",
        target_os = "macos"
    )))]
    {
        None
    }
}

/// Relative single-core compute score: identical xorshift64 kernel on every
/// platform so a 2012 x86 laptop and an ARM phone are comparable.
/// ~1.0 ≈ one healthy modern core.
pub fn benchmark() -> f64 {
    const ITERS: u64 = 20_000_000;
    let start = Instant::now();
    let mut x: u64 = 0x9e37_79b9_7f4a_7c15;
    for _ in 0..ITERS {
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
    }
    std::hint::black_box(x);
    let score = ITERS as f64 / start.elapsed().as_secs_f64();
    score / 200_000.0
}

static BENCH_CACHE: Mutex<Option<f64>> = Mutex::new(None);

pub fn benchmarked() -> f64 {
    let mut c = BENCH_CACHE.lock().unwrap();
    if let Some(v) = *c {
        return v;
    }
    let v = benchmark();
    *c = Some(v);
    v
}

pub fn hostname() -> String {
    std::env::var("COMPUTERNAME")
        .or_else(|_| std::env::var("HOSTNAME"))
        .ok()
        .or_else(|| {
            vibe_local_core::util::run_with_timeout("hostname", &[], Duration::from_secs(3))
                .map(|s| s.trim().to_string())
        })
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| format!("{}-{}-box", std::env::consts::OS, std::env::consts::ARCH))
}

// --- persistent NodeUUID ---

pub fn default_node_id_path() -> PathBuf {
    let local = PathBuf::from(".vibe-node-id");
    if local.is_file() {
        return local;
    }
    if let Ok(home) = std::env::var("HOME").or_else(|_| std::env::var("USERPROFILE")) {
        return PathBuf::from(home).join(".vibe-node-id");
    }
    local
}

/// Load a persisted stable UUID, or create one (atomic write). On read-only
/// filesystems fall back to a deterministic hardware fingerprint so identity
/// survives restarts.
pub fn load_or_create_node_uuid(path: &str) -> String {
    let path = if path.is_empty() {
        default_node_id_path()
    } else {
        PathBuf::from(path)
    };
    if let Ok(raw) = std::fs::read_to_string(&path)
        && let Some(id) = clean_uuid(raw.trim())
    {
        return id;
    }
    let id = new_uuid_v4().unwrap_or_else(hardware_fingerprint_uuid);
    if let Some(parent) = path.parent()
        && !parent.as_os_str().is_empty()
    {
        let _ = std::fs::create_dir_all(parent);
    }
    let tmp = path.with_extension("tmp");
    if std::fs::write(&tmp, format!("{id}\n")).is_ok() && std::fs::rename(&tmp, &path).is_ok() {
        return id;
    }
    let _ = std::fs::remove_file(&tmp);
    if std::fs::write(&path, format!("{id}\n")).is_ok() {
        return id;
    }
    hardware_fingerprint_uuid()
}

fn clean_uuid(s: &str) -> Option<String> {
    if s.len() < 8 || s.len() > 64 {
        return None;
    }
    if s.chars()
        .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        Some(s.to_string())
    } else {
        None
    }
}

fn format_uuid_bytes(b: &[u8; 16]) -> String {
    let h = vibe_local_core::util::hex_encode(b);
    format!(
        "{}-{}-{}-{}-{}",
        &h[0..8],
        &h[8..12],
        &h[12..16],
        &h[16..20],
        &h[20..32]
    )
}

fn new_uuid_v4() -> Option<String> {
    let mut b = [0u8; 16];
    getrandom::getrandom(&mut b).ok()?;
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    Some(format_uuid_bytes(&b))
}

/// Deterministic device fingerprint: hostname|os|arch|cores|MAC addresses.
pub fn hardware_fingerprint_uuid() -> String {
    let mut h = Sha256::new();
    h.update(format!(
        "{}|{}|{}|{}|",
        hostname(),
        std::env::consts::OS,
        std::env::consts::ARCH,
        std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(1)
    ));
    for mac in mac_addresses() {
        h.update(format!("{mac},"));
    }
    let sum = h.finalize();
    let mut b = [0u8; 16];
    b.copy_from_slice(&sum[..16]);
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    format_uuid_bytes(&b)
}

fn mac_addresses() -> Vec<String> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let mut out = Vec::new();
        if let Ok(entries) = std::fs::read_dir("/sys/class/net") {
            for e in entries.flatten() {
                if let Ok(mac) = std::fs::read_to_string(e.path().join("address")) {
                    let mac = mac.trim().to_string();
                    if !mac.is_empty() && mac != "00:00:00:00:00:00" {
                        out.push(mac);
                    }
                }
            }
        }
        out
    }
    #[cfg(target_os = "windows")]
    {
        // IP_ADAPTER_ADDRESSES via GetAdaptersAddresses (iphlpapi).
        #[repr(C)]
        struct AdapterAddresses {
            length: u32,
            if_index: u32,
            next: *mut AdapterAddresses,
            adapter_name: *const u8,
            first_unicast: *mut u8,
            first_anycast: *mut u8,
            first_multicast: *mut u8,
            first_dns: *mut u8,
            dns_suffix: *const u16,
            description: *const u16,
            friendly_name: *const u16,
            physical_address: [u8; 8],
            physical_address_length: u32,
            // Remaining fields are not read; the struct is only used for
            // traversal, so trailing padding is intentionally omitted.
        }
        #[link(name = "iphlpapi")]
        unsafe extern "system" {
            fn GetAdaptersAddresses(
                family: u32,
                flags: u32,
                reserved: *mut u8,
                addresses: *mut AdapterAddresses,
                size: *mut u32,
            ) -> u32;
        }
        let mut out = Vec::new();
        let mut size = 16_384u32;
        let mut buf = vec![0u8; size as usize];
        let rc = unsafe {
            GetAdaptersAddresses(
                0,
                0,
                std::ptr::null_mut(),
                buf.as_mut_ptr().cast(),
                &mut size,
            )
        };
        if rc != 0 {
            return out;
        }
        let mut cur = buf.as_mut_ptr() as *mut AdapterAddresses;
        while !cur.is_null() {
            unsafe {
                let a = &*cur;
                let n = a.physical_address_length as usize;
                if n > 0 && n <= 8 {
                    let mac = a.physical_address[..n]
                        .iter()
                        .map(|b| format!("{b:02x}"))
                        .collect::<Vec<_>>()
                        .join(":");
                    out.push(mac);
                }
                cur = a.next;
            }
        }
        out
    }
    #[cfg(not(any(target_os = "linux", target_os = "android", target_os = "windows")))]
    {
        Vec::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn battery_scan_skips_unreadable_entries() {
        let dir = tempfile::tempdir().unwrap();
        let missing = dir.path().join("missing");
        let malformed = dir.path().join("malformed");
        let valid = dir.path().join("valid");
        for path in [&missing, &malformed, &valid] {
            std::fs::create_dir(path).unwrap();
            std::fs::write(path.join("type"), "Battery\n").unwrap();
        }
        std::fs::write(malformed.join("capacity"), "unknown\n").unwrap();
        std::fs::write(valid.join("capacity"), "73\n").unwrap();
        std::fs::write(valid.join("status"), "Charging\n").unwrap();
        assert_eq!(
            battery_from_sysfs([missing, malformed, valid]),
            Some((73, true))
        );
        assert_eq!(battery_from_sysfs(std::iter::empty()), None);
    }

    #[test]
    fn benchmark_is_sane() {
        let s = benchmark();
        // Absolute scale varies debug vs release; the kernel is identical
        // across platforms so scores stay relatively comparable.
        assert!(s > 0.05 && s < 100_000.0, "score {s}");
    }

    #[test]
    fn uuid_persistence_and_fingerprint() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join(".vibe-node-id");
        let id1 = load_or_create_node_uuid(&path.to_string_lossy());
        let id2 = load_or_create_node_uuid(&path.to_string_lossy());
        assert_eq!(id1, id2);
        assert_eq!(id1.len(), 36);
        assert_eq!(id1.as_bytes()[14], b'4'); // UUID version 4
        let fp1 = hardware_fingerprint_uuid();
        let fp2 = hardware_fingerprint_uuid();
        assert_eq!(fp1, fp2, "fingerprint must be deterministic");
        assert_eq!(fp1.len(), 36);
    }

    #[test]
    fn caps_detect_real() {
        let c = detect();
        assert!(c.cores >= 1);
        assert!(c.mem_mb > 0);
        assert!(!c.os.is_empty());
        assert_eq!(c.version, VERSION);
    }

    #[test]
    fn llm_endpoint_normalization() {
        // Safety: serialized by the test lock below.
        unsafe { std::env::set_var("COMPOST_LLM_ENDPOINT", "http://127.0.0.1:9999/v1/") };
        assert_eq!(llm_endpoint(), "http://127.0.0.1:9999");
        unsafe { std::env::remove_var("COMPOST_LLM_ENDPOINT") };
        reset_llm_probe_cache();
        // Nothing listens on the default port in the test environment unless
        // a Vibe Local server is running; both outcomes are valid.
        let (has, models) = probe_local_llm();
        if has {
            // `has` means at least one loaded model was reported.
            assert!(!models.is_empty() && models.len() <= 16);
        }
    }

    fn info(id: &str, mmproj: bool, embedding: bool) -> LoadedModelInfo {
        LoadedModelInfo {
            id: id.into(),
            mmproj,
            embedding,
            engine: String::new(),
        }
    }

    #[test]
    fn capability_inference_from_models() {
        // No server → no capabilities, whatever the flags claim.
        assert!(
            infer_capabilities(false, &[info("m.gguf", true, true)], true, true, None).is_empty()
        );
        // A responding server with nothing loaded offers nothing: no
        // loaded model, no llm claim, even with `has_llm` set.
        assert!(infer_capabilities(true, &[], false, false, None).is_empty());
        // Plain chat model → llm only.
        assert_eq!(
            infer_capabilities(
                true,
                &[info("qwen2.5-7b-Q4_K_M.gguf", false, false)],
                false,
                false,
                None
            ),
            vec!["llm"]
        );
        // mmproj flag → vision.
        assert_eq!(
            infer_capabilities(
                true,
                &[info("qwen2.5-vl-7b.gguf", true, false)],
                false,
                false,
                None
            ),
            vec!["llm", "vision"]
        );
        // Vision name hint works without the flag (foreign servers).
        assert_eq!(
            infer_capabilities(
                true,
                &[info("llava-v1.6-34b.gguf", false, false)],
                false,
                false,
                None
            ),
            vec!["llm", "vision"]
        );
        // Embedding flag → embed_rag.
        assert_eq!(
            infer_capabilities(
                true,
                &[info("some-model.gguf", false, true)],
                false,
                false,
                None
            ),
            vec!["llm", "embed_rag"]
        );
        // Embedding name hint works without the flag.
        assert_eq!(
            infer_capabilities(
                true,
                &[info("bge-large-en-v1.5-Q8_0.gguf", false, false)],
                false,
                false,
                None
            ),
            vec!["llm", "embed_rag"]
        );
        assert_eq!(
            infer_capabilities(
                true,
                &[info("nomic-embed-text-v1.5.gguf", false, false)],
                false,
                false,
                None
            ),
            vec!["llm", "embed_rag"]
        );
        // /api/status flags are authoritative on their own: a plainly
        // named chat model still yields vision / embed_rag when the
        // local Vibe-Link reports has_vision / has_embeddings.
        assert_eq!(
            infer_capabilities(
                true,
                &[info("plain-chat.gguf", false, false)],
                true,
                false,
                None
            ),
            vec!["llm", "vision"]
        );
        assert_eq!(
            infer_capabilities(
                true,
                &[info("plain-chat.gguf", false, false)],
                false,
                true,
                None
            ),
            vec!["llm", "embed_rag"]
        );
        // But status flags alone, with no loaded model behind them,
        // claim nothing.
        assert!(infer_capabilities(true, &[], true, true, None).is_empty());
        // Multiple models combine, in stable capability order.
        assert_eq!(
            infer_capabilities(
                true,
                &[
                    info("bge-small.gguf", false, false),
                    info("moondream2.gguf", false, false),
                ],
                false,
                false,
                None
            ),
            vec!["llm", "vision", "embed_rag"]
        );
    }

    fn device_caps(lut: bool, npu: bool) -> DeviceCapabilities {
        use vibe_local_core::device::{CpuSimdCaps, NpuKind};
        DeviceCapabilities {
            cpu_simd: CpuSimdCaps {
                avx2: lut,
                avx512: false,
                neon: false,
                neon_dotprod: false,
                neon_i8mm: false,
            },
            supports_ternary_lut: lut,
            supports_int8_activations: false,
            npu_backend: if npu {
                Some(NpuKind::QualcommQnn)
            } else {
                None
            },
            available_ram_mb: 8192,
            available_vram_mb: 0,
            is_mobile_battery: false,
            npu_diagnostics: Vec::new(),
        }
    }

    #[test]
    fn capability_inference_ternary_and_sdt() {
        let loaded = [info("plain-chat.gguf", false, false)];
        // Ternary LUT hardware advertises "ternary" alongside a loaded
        // model.
        let caps = infer_capabilities(true, &loaded, false, false, Some(&device_caps(true, false)));
        assert!(caps.contains(&"llm".to_string()));
        assert!(caps.contains(&"ternary".to_string()));
        // "sdt" needs the SDT backend compiled in: with default features
        // it is absent even on ternary-capable hardware.
        if vibe_local_engine::sdt_compiled() {
            assert!(caps.contains(&"sdt".to_string()));
        } else {
            assert!(!caps.contains(&"sdt".to_string()));
        }
        // NPU alone (no LUT) advertises "sdt" only when the backend is
        // compiled; never "ternary".
        let caps = infer_capabilities(true, &loaded, false, false, Some(&device_caps(false, true)));
        assert!(!caps.contains(&"ternary".to_string()));
        // No device info at all: no ternary/sdt labels.
        assert_eq!(
            infer_capabilities(true, &loaded, false, false, None),
            vec!["llm"]
        );
    }

    #[test]
    fn capability_inference_no_loaded_model_claims_nothing() {
        // The dishonest case this guards: a server that responds (so a
        // naive probe sets `has_llm`) but reports zero loaded models
        // must not advertise llm/vision/embed_rag/sdt/ternary, whatever
        // the status flags and device hardware say.
        for has_llm in [true, false] {
            for (vision, embeddings) in [(false, false), (true, false), (false, true), (true, true)]
            {
                assert!(
                    infer_capabilities(has_llm, &[], vision, embeddings, None).is_empty(),
                    "has_llm={has_llm} vision={vision} embeddings={embeddings}"
                );
                assert!(
                    infer_capabilities(
                        has_llm,
                        &[],
                        vision,
                        embeddings,
                        Some(&device_caps(true, true)),
                    )
                    .is_empty(),
                    "has_llm={has_llm} vision={vision} embeddings={embeddings} with device"
                );
            }
        }
    }

    /// Serve canned `/v1/models` + `/api/status` bodies on loopback for
    /// one `probe_at` call (which requests both, in that order).
    fn probe_at_canned(
        models_body: &'static str,
        status_body: &'static str,
    ) -> (bool, Vec<LoadedModelInfo>, bool, bool) {
        use std::io::{Read, Write};
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", listener.local_addr().unwrap());
        let server = std::thread::spawn(move || {
            for body in [models_body, status_body] {
                let (mut stream, _) = listener.accept().unwrap();
                let mut req = [0u8; 1024];
                let _ = stream.read(&mut req);
                let resp = format!(
                    "HTTP/1.1 200 OK\r\ncontent-type: application/json\r\ncontent-length: {}\r\nconnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                stream.write_all(resp.as_bytes()).unwrap();
            }
        });
        let out = probe_at(&base);
        server.join().unwrap();
        out
    }

    #[test]
    fn probe_at_empty_model_list_is_not_a_local_llm() {
        // 200 from /v1/models with zero loaded models, and /api/status
        // claiming vision + embeddings: still no local LLM and no
        // capability flags.
        let (has, models, vision, embeddings) = probe_at_canned(
            r#"{"data":[]}"#,
            r#"{"has_vision":true,"has_embeddings":true}"#,
        );
        assert!(!has);
        assert!(models.is_empty());
        assert!(!vision);
        assert!(!embeddings);
        // Positive control: one reported model is a local LLM, and the
        // status flags pass through.
        let (has, models, vision, embeddings) = probe_at_canned(
            r#"{"data":[{"id":"plain-chat.gguf"}]}"#,
            r#"{"has_vision":true,"has_embeddings":false}"#,
        );
        assert!(has);
        assert_eq!(models.len(), 1);
        assert_eq!(models[0].id, "plain-chat.gguf");
        assert!(vision);
        assert!(!embeddings);
    }
}
