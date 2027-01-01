//! Phone Use: remote control of an Android node through its
//! accessibility service (open app, tap, type, scroll, read screen,
//! quick-settings tiles).
//!
//! The actions themselves can only run in the Android app (Kotlin
//! `PhoneUseService`), never in this Rust process. The app therefore
//! serves a loopback-only, token-authenticated endpoint
//! (`POST http://127.0.0.1:20131/phone-use`) while Phone Use is live,
//! and publishes how to reach it in `<data_dir>/phone_use_bridge.json`
//! (`{"url": ..., "token": ...}`, app-private storage, deleted when
//! Phone Use turns off, token rotated on every enable). This preset
//! forwards the job payload there and returns the app's receipt JSON
//! as the task result. The same forwarding backs the Vibe-Link LAN
//! endpoint (`POST /api/phone-use` in `vibe-local-cli`), so the hub
//! can reach a phone either through the Grid or directly on the LAN.
//!
//! Payload (job input, one JSON object — a single task, never split,
//! never replicated: the actions have side effects on a real phone):
//!
//! ```json
//! {
//!   "command_id": "optional idempotency key",
//!   "dry_run": false,
//!   "actions": [
//!     {"type": "open_app", "package": "com.example.app"},
//!     {"type": "tap", "x": 0.5, "y": 0.5},
//!     {"type": "tap_text", "text": "Settings"},
//!     {"type": "type", "text": "hello", "submit": false},
//!     {"type": "scroll", "direction": "down", "amount": 0.6},
//!     {"type": "read_screen"},
//!     {"type": "quick_settings", "tile": "wifi", "state": "on"},
//!     {"type": "back"}, {"type": "home"}, {"type": "wait", "ms": 500}
//!   ]
//! }
//! ```
//!
//! Coordinates are normalized 0..1. The receipt is one JSON object
//! with per-action `done` / `refused` / `failed` / `skipped` results;
//! a refused or stopped sequence is still a successful task result
//! (the receipt says so) — only a missing/unreachable bridge is a
//! task error. Safety policy (allowlist, password/payment blocking,
//! emergency stop) is enforced on the phone, in the app, because
//! only the phone knows what is actually on its screen.

use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;

use crate::proto::{JOB_QUEUED, Job, TASK_PHONE_USE, Task};
use crate::workload::{AggregateOut, ENC_JSON, Preset, get_param};

pub struct PhoneUse;

/// Hard cap on one command payload; actions are small JSON.
pub const MAX_INPUT: usize = 256 << 10;
/// Hard cap on actions per command, so one job cannot script a phone
/// for unbounded time. The hub sends the next command when it wants
/// more (and gets a receipt in between).
pub const MAX_ACTIONS: usize = 64;

const ACTION_TYPES: [&str; 11] = [
    "open_app",
    "tap",
    "long_press",
    "tap_text",
    "type",
    "scroll",
    "swipe",
    "read_screen",
    "quick_settings",
    "back",
    "home",
    // "wait" is the 12th; kept separate so the array above stays the
    // screen-touching set. See is_known_action.
];

fn is_known_action(kind: &str) -> bool {
    ACTION_TYPES.contains(&kind) || kind == "wait"
}

/// Bridge file the agent was started with (the Android app passes its
/// data dir through the JNI bridge). Process-global because presets
/// are constructed by the registry, not by the agent; one agent per
/// process is the supported shape. `VIBE_PHONE_USE_BRIDGE` overrides
/// for CLI/desktop testing.
static BRIDGE_FILE: Mutex<Option<PathBuf>> = Mutex::new(None);

/// Called by the agent at startup with `<data_dir>/phone_use_bridge.json`.
pub fn set_bridge_file(path: PathBuf) {
    *BRIDGE_FILE.lock().unwrap() = Some(path);
}

fn bridge_file() -> Option<PathBuf> {
    if let Ok(p) = std::env::var("VIBE_PHONE_USE_BRIDGE")
        && !p.trim().is_empty()
    {
        return Some(PathBuf::from(p));
    }
    BRIDGE_FILE.lock().unwrap().clone()
}

/// Validate a command payload's shape. Coordinator-side (split) and
/// reused by the LAN route so a malformed command is rejected before
/// it reaches the phone. The phone re-validates everything anyway.
pub fn validate_payload(input: &[u8]) -> anyhow::Result<serde_json::Value> {
    anyhow::ensure!(
        input.len() <= MAX_INPUT,
        "phone_use: payload exceeds {MAX_INPUT} bytes"
    );
    let value: serde_json::Value = serde_json::from_slice(input)
        .map_err(|e| anyhow::anyhow!("phone_use: payload is not valid JSON: {e}"))?;
    let obj = value
        .as_object()
        .ok_or_else(|| anyhow::anyhow!("phone_use: payload must be a JSON object"))?;
    let actions = obj
        .get("actions")
        .and_then(|a| a.as_array())
        .ok_or_else(|| anyhow::anyhow!("phone_use: payload needs an \"actions\" array"))?;
    anyhow::ensure!(
        !actions.is_empty(),
        "phone_use: \"actions\" must not be empty"
    );
    anyhow::ensure!(
        actions.len() <= MAX_ACTIONS,
        "phone_use: at most {MAX_ACTIONS} actions per command, got {}",
        actions.len()
    );
    for (i, action) in actions.iter().enumerate() {
        let kind = action
            .get("type")
            .and_then(|t| t.as_str())
            .ok_or_else(|| anyhow::anyhow!("phone_use: action {i} has no string \"type\""))?;
        anyhow::ensure!(
            is_known_action(kind),
            "phone_use: action {i} has unknown type {kind:?}"
        );
    }
    Ok(value)
}

/// Forward one command payload to the phone app through the bridge
/// file and return the receipt bytes. `path` is the app route:
/// `/phone-use`, `/phone-use/status` or `/phone-use/stop`.
/// A receipt with `ok: false` (refused/stopped/busy) is returned as
/// bytes, not an error — only transport/config failures error.
pub fn forward(bridge: &Path, path: &str, payload: &[u8]) -> anyhow::Result<Vec<u8>> {
    let raw = std::fs::read(bridge).map_err(|e| {
        anyhow::anyhow!(
            "phone_use: bridge file {} unreadable ({e}) — Phone Use is off or \
             the app is not running on this node",
            bridge.display()
        )
    })?;
    let cfg: serde_json::Value = serde_json::from_slice(&raw)
        .map_err(|e| anyhow::anyhow!("phone_use: bridge file is not valid JSON: {e}"))?;
    let base = cfg
        .get("url")
        .and_then(|u| u.as_str())
        .ok_or_else(|| anyhow::anyhow!("phone_use: bridge file has no \"url\""))?
        .trim_end_matches('/');
    // The bridge must stay on this device: refuse a bridge file that
    // points anywhere but loopback, so a tampered file cannot turn
    // the agent into a proxy that types into someone else's phone.
    anyhow::ensure!(
        base.starts_with("http://127.0.0.1:") || base.starts_with("http://localhost:"),
        "phone_use: bridge url {base:?} is not loopback; refusing"
    );
    let token = cfg
        .get("token")
        .and_then(|t| t.as_str())
        .ok_or_else(|| anyhow::anyhow!("phone_use: bridge file has no \"token\""))?;
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(150))
        .build();
    let url = format!("{base}{path}");
    let response = if path.ends_with("/status") {
        agent.get(&url).set("X-Phone-Use-Token", token).call()
    } else {
        agent
            .post(&url)
            .set("Content-Type", "application/json")
            .set("X-Phone-Use-Token", token)
            .send_bytes(payload)
    };
    match response {
        Ok(resp) => {
            let mut body = Vec::new();
            use std::io::Read;
            resp.into_reader()
                .take((MAX_INPUT * 4 + 1) as u64)
                .read_to_end(&mut body)?;
            Ok(body)
        }
        // The app answers refusals with a receipt body and a 4xx;
        // that receipt is the result the hub needs, not an error.
        Err(ureq::Error::Status(code, resp)) if code < 500 => {
            let mut body = Vec::new();
            use std::io::Read;
            let _ = resp
                .into_reader()
                .take((MAX_INPUT * 4 + 1) as u64)
                .read_to_end(&mut body);
            if body.is_empty() {
                anyhow::bail!("phone_use: app refused with HTTP {code} and no receipt");
            }
            Ok(body)
        }
        Err(e) => Err(anyhow::anyhow!(
            "phone_use: could not reach the Phone Use service on this node: {e}"
        )),
    }
}

impl Preset for PhoneUse {
    fn name(&self) -> &'static str {
        TASK_PHONE_USE
    }
    fn describe(&self) -> &'static str {
        "control an Android phone via accessibility (open app/tap/type/scroll/read screen/quick settings) → receipt JSON"
    }

    fn validate(&self, params: &BTreeMap<String, f64>) -> anyhow::Result<Job> {
        // Accepted for forward compatibility; the phone enforces its
        // own per-command limits regardless.
        let _ = get_param(params, "timeout_secs", 120.0);
        Ok(Job {
            id: String::new(),
            kind: self.name().into(),
            status: JOB_QUEUED.into(),
            // Only a node whose user turned Phone Use live (and
            // granted accessibility) advertises this; the coordinator
            // enforces it at lease time.
            required_capability: Some("phone_use".into()),
            // Side effects on a real phone: never replicate.
            replicate: false,
            ..Default::default()
        })
    }

    fn split(&self, job: &Job) -> anyhow::Result<Vec<Task>> {
        let input = job
            .input
            .as_ref()
            .ok_or_else(|| anyhow::anyhow!("phone_use: job has no input payload"))?;
        let payload = validate_payload(input)?;
        let actions = payload["actions"].as_array().map(|a| a.len()).unwrap_or(0);
        Ok(vec![Task {
            id: format!("{}-phone", job.id),
            job_id: job.id.clone(),
            kind: self.name().into(),
            input: Some(input.clone()),
            count: actions as i64,
            // Generous lease estimate: gestures, app launches and
            // quick-settings panels are slow, and a lease expiry
            // mid-sequence would requeue side effects. The phone
            // dedupes by command_id (defaulting to this task id).
            est_millis: 30_000 + actions as i64 * 5_000,
            ..Default::default()
        }])
    }

    fn execute(&self, t: &Task) -> anyhow::Result<(Vec<u8>, &'static str)> {
        let input = t
            .input
            .as_ref()
            .ok_or_else(|| anyhow::anyhow!("phone_use: task has no input payload"))?;
        let mut payload = validate_payload(input)?;
        // Idempotency: if the coordinator requeues this task after a
        // lease expiry, the phone must not repeat the actions. The
        // task id is stable across requeues, so it is the default
        // command_id.
        let obj = payload.as_object_mut().expect("validated object");
        let has_id = obj
            .get("command_id")
            .and_then(|v| v.as_str())
            .is_some_and(|s| !s.trim().is_empty());
        if !has_id {
            obj.insert("command_id".into(), serde_json::Value::String(t.id.clone()));
        }
        let bridge = bridge_file().ok_or_else(|| {
            anyhow::anyhow!(
                "phone_use: no bridge configured on this node (Phone Use \
                 only runs inside the Android Worker/Chat app)"
            )
        })?;
        let receipt = forward(&bridge, "/phone-use", &serde_json::to_vec(&payload)?)?;
        Ok((receipt, ENC_JSON))
    }

    fn aggregate(
        &self,
        _job: &Job,
        order: &[String],
        results: &BTreeMap<String, Vec<u8>>,
    ) -> anyhow::Result<AggregateOut> {
        anyhow::ensure!(
            order.len() == 1,
            "phone_use: expected exactly one task, got {}",
            order.len()
        );
        let receipt = results
            .get(&order[0])
            .ok_or_else(|| anyhow::anyhow!("phone_use: missing receipt for {}", order[0]))?;
        // Prove the artifact is the receipt JSON the hub will parse.
        let _: serde_json::Value = serde_json::from_slice(receipt)
            .map_err(|e| anyhow::anyhow!("phone_use: receipt is not valid JSON: {e}"))?;
        Ok((receipt.clone(), "application/json".into(), ".json".into()))
    }

    fn result_size(&self, _t: &Task) -> usize {
        0
    }

    fn verify_replica(&self, _primary: &[u8], _replica: &[u8]) -> bool {
        // Never replicated (side effects); a replica receipt can
        // never verify another.
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpListener;

    fn job_with(input: &[u8]) -> Job {
        Job {
            id: "job-1".into(),
            kind: TASK_PHONE_USE.into(),
            input: Some(input.to_vec()),
            ..Default::default()
        }
    }

    #[test]
    fn validate_stamps_capability_and_no_replicate() {
        let job = PhoneUse.validate(&BTreeMap::new()).unwrap();
        assert_eq!(job.required_capability.as_deref(), Some("phone_use"));
        assert!(!job.replicate);
    }

    #[test]
    fn split_single_task_and_payload_validation() {
        let tasks = PhoneUse
            .split(&job_with(
                br#"{"actions":[{"type":"open_app","package":"com.example"},{"type":"read_screen"}]}"#,
            ))
            .unwrap();
        assert_eq!(tasks.len(), 1);
        assert_eq!(tasks[0].id, "job-1-phone");
        assert_eq!(tasks[0].count, 2);

        assert!(PhoneUse.split(&job_with(br#"{"actions":[]}"#)).is_err());
        assert!(
            PhoneUse
                .split(&job_with(br#"{"actions":[{"type":"rm_rf"}]}"#))
                .is_err()
        );
        assert!(PhoneUse.split(&job_with(b"not json")).is_err());
        let many = format!(
            "{{\"actions\":[{}]}}",
            vec!["{\"type\":\"wait\",\"ms\":1}"; MAX_ACTIONS + 1].join(",")
        );
        assert!(PhoneUse.split(&job_with(many.as_bytes())).is_err());
    }

    /// One-shot loopback HTTP server standing in for the Android app:
    /// captures the request, replies with a receipt.
    fn mock_app(receipt: &'static str) -> (u16, std::thread::JoinHandle<String>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let handle = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut buf = Vec::new();
            let mut chunk = [0u8; 4096];
            // Read headers, then exactly Content-Length body bytes.
            let mut header_end = None;
            while header_end.is_none() {
                let n = stream.read(&mut chunk).unwrap();
                if n == 0 {
                    break;
                }
                buf.extend_from_slice(&chunk[..n]);
                header_end = buf.windows(4).position(|w| w == b"\r\n\r\n").map(|p| p + 4);
            }
            let header_end = header_end.unwrap();
            let headers = String::from_utf8_lossy(&buf[..header_end]).into_owned();
            let len: usize = headers
                .lines()
                .find_map(|l| {
                    l.to_lowercase()
                        .strip_prefix("content-length:")
                        .map(|v| v.trim().parse().unwrap())
                })
                .unwrap_or(0);
            while buf.len() < header_end + len {
                let n = stream.read(&mut chunk).unwrap();
                if n == 0 {
                    break;
                }
                buf.extend_from_slice(&chunk[..n]);
            }
            let request = String::from_utf8_lossy(&buf).into_owned();
            let response = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                receipt.len(),
                receipt
            );
            stream.write_all(response.as_bytes()).unwrap();
            request
        });
        (port, handle)
    }

    #[test]
    fn execute_forwards_with_task_id_as_command_id() {
        let (port, handle) = mock_app(r#"{"ok":true,"results":[]}"#);
        let dir = tempfile::tempdir().unwrap();
        let bridge = dir.path().join("phone_use_bridge.json");
        std::fs::write(
            &bridge,
            format!(r#"{{"url":"http://127.0.0.1:{port}","token":"sekret"}}"#),
        )
        .unwrap();
        set_bridge_file(bridge);
        let task = Task {
            id: "job-9-phone".into(),
            job_id: "job-9".into(),
            kind: TASK_PHONE_USE.into(),
            input: Some(br#"{"actions":[{"type":"read_screen"}]}"#.to_vec()),
            ..Default::default()
        };
        let (receipt, enc) = PhoneUse.execute(&task).unwrap();
        assert_eq!(enc, ENC_JSON);
        assert_eq!(receipt, br#"{"ok":true,"results":[]}"#.to_vec());
        let request = handle.join().unwrap();
        assert!(request.starts_with("POST /phone-use "));
        assert!(request.to_lowercase().contains("x-phone-use-token: sekret"));
        assert!(request.contains(r#""command_id":"job-9-phone""#));
    }

    #[test]
    fn forward_refuses_non_loopback_bridge() {
        let dir = tempfile::tempdir().unwrap();
        let bridge = dir.path().join("phone_use_bridge.json");
        std::fs::write(
            &bridge,
            r#"{"url":"http://192.168.1.50:20131","token":"x"}"#,
        )
        .unwrap();
        let err = forward(&bridge, "/phone-use", b"{}").unwrap_err();
        assert!(err.to_string().contains("not loopback"), "{err}");
    }
}
