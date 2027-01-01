//! Worker agent: join → poll → execute → heartbeat → async gzip upload.
//! All connections are initiated outward (NAT/phone friendly). Battery and
//! thermal guards pause the node; the coordinator never dials in.

use std::collections::BTreeMap;
use std::io::Write;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use base64::Engine;

use crate::node;
use crate::proto::{
    Caps, CommandResult, HeartbeatRequest, JoinRequest, JoinResponse, NodeCommand, PollRequest,
    PollResponse, ResultMsg, Task, TaskLeaseRef,
};
use crate::workload::Registry;

pub const KEY_HEADER: &str = "X-Compost-Key";
const GZIP_THRESHOLD: usize = 4 << 10;
const MAX_PENDING: usize = 256;

#[derive(Clone)]
pub struct AgentConfig {
    pub coordinator: String,
    pub name: String,
    pub key: String,
    pub node_uuid: String,
    pub node_id_file: String,
    pub battery_guard_off: bool,
    pub workers: usize,
    pub heartbeat_every: Duration,
    /// Optional injected caps (Android supplies battery/thermal from Kotlin).
    pub caps_override: Option<Caps>,
    /// Explicit capability labels to advertise ("llm", "vision", ...).
    /// Empty = auto-detect from the local environment.
    pub capabilities: Vec<String>,
    /// Max time to wait for the coordinator on join; zero = retry forever (CLI).
    pub join_timeout: Duration,
    /// In-app display name (spec: separate from Bluetooth/device name).
    pub display_name: String,
    /// This device may act as hub/master (transferable hub).
    pub hub_capable: bool,
    /// User pre-approved Wi-Fi for large Grid transfers.
    pub wifi_approved: bool,
    /// Keep models resident (opt-in); default load-on-request + idle unload.
    pub always_ready: bool,
    /// Phone Use is live on this device (user toggle + accessibility
    /// service connected, asserted by the Android app). Advertises the
    /// `phone_use` capability on top of explicit/auto-detected labels.
    pub phone_use: bool,
    /// `<data_dir>/phone_use_bridge.json` written by the Android app
    /// while Phone Use is live; `phone_use` tasks forward there.
    pub phone_use_bridge_file: String,
}

impl Default for AgentConfig {
    fn default() -> Self {
        AgentConfig {
            coordinator: String::new(),
            name: String::new(),
            key: String::new(),
            node_uuid: String::new(),
            node_id_file: String::new(),
            battery_guard_off: false,
            workers: 2,
            heartbeat_every: Duration::from_secs(5),
            caps_override: None,
            capabilities: Vec::new(),
            join_timeout: Duration::ZERO,
            display_name: String::new(),
            hub_capable: true,
            wifi_approved: false,
            always_ready: false,
            phone_use: false,
            phone_use_bridge_file: String::new(),
        }
    }
}

#[derive(Default)]
struct AgentState {
    id: String,
    pending: Vec<ResultMsg>,
    executing: usize,
    /// Leased tasks not yet executing: sitting in the worker channel or
    /// held because the channel was full. They count toward `running`
    /// so the poll loop cannot over-lease while workers are saturated.
    queued: usize,
    /// Leased tasks that did not fit the worker channel yet. Retried on
    /// the next poll tick instead of blocking the poll loop.
    held: Vec<Task>,
    inflight: BTreeMap<String, u64>,
    upload_err: u32,
    sleeping: bool,
    assigned_capabilities: Option<Vec<String>>,
    command_results: Vec<CommandResult>,
    logs: Vec<String>,
    alert_battery: bool,
    alert_temp: bool,
}

pub struct Agent {
    cfg: AgentConfig,
    state: Mutex<AgentState>,
    stop: Arc<AtomicBool>,
    caps_score: f64,
    registry: Registry,
}

pub struct AgentHandle {
    agent: Arc<Agent>,
    threads: Mutex<Vec<std::thread::JoinHandle<()>>>,
}

impl AgentHandle {
    pub fn stop(&self) {
        self.agent.stop.store(true, Ordering::SeqCst);
        for h in self.threads.lock().unwrap().drain(..) {
            let _ = h.join();
        }
        self.agent.flush_all();
    }

    pub fn node_id(&self) -> String {
        self.agent.state.lock().unwrap().id.clone()
    }
}

impl Drop for AgentHandle {
    fn drop(&mut self) {
        self.stop();
    }
}

/// Accept "host:port", "http://host:port/" etc. — one canonical form.
pub fn normalize_coordinator(url: &str) -> String {
    let u = url.trim().trim_end_matches('/');
    if u.is_empty() || u.contains("://") {
        u.to_string()
    } else {
        format!("http://{u}")
    }
}

fn backoff_full_jitter(attempt: u32) -> Duration {
    let base = Duration::from_secs(1);
    let max_wait = Duration::from_secs(32);
    let ceil = (base * 2u32.pow(attempt.min(5))).min(max_wait);
    let mut buf = [0u8; 8];
    let _ = getrandom::getrandom(&mut buf);
    let r = u64::from_le_bytes(buf) % (ceil.as_millis() as u64 + 1);
    Duration::from_millis(r)
}

/// Start the agent loop on background threads; returns a stoppable handle.
pub fn start_agent(mut cfg: AgentConfig) -> anyhow::Result<Arc<AgentHandle>> {
    cfg.coordinator = normalize_coordinator(&cfg.coordinator);
    anyhow::ensure!(!cfg.coordinator.is_empty(), "--coordinator URL is required");
    cfg.workers = cfg.workers.clamp(1, 16);
    if cfg.heartbeat_every.is_zero() {
        cfg.heartbeat_every = Duration::from_secs(5);
    }
    if cfg.name.is_empty() {
        cfg.name = node::hostname();
    }
    if cfg.node_uuid.is_empty() {
        cfg.node_uuid = node::load_or_create_node_uuid(&cfg.node_id_file);
    }
    if !cfg.phone_use_bridge_file.is_empty() {
        crate::workload::phone_use::set_bridge_file(std::path::PathBuf::from(
            &cfg.phone_use_bridge_file,
        ));
    }
    let score = node::benchmarked();
    let agent = Arc::new(Agent {
        cfg,
        state: Mutex::new(AgentState::default()),
        stop: Arc::new(AtomicBool::new(false)),
        caps_score: score,
        registry: Registry::with_defaults(),
    });

    // Join (blocking with backoff until the coordinator answers or stop).
    agent.join()?;
    agent.restore_assigned_model();
    eprintln!(
        "[agent] {} joined as {} (uuid={})",
        agent.cfg.name,
        agent.state.lock().unwrap().id,
        agent.cfg.node_uuid
    );

    let mut threads = Vec::new();
    // Upload loop.
    {
        let a = Arc::clone(&agent);
        threads.push(
            std::thread::Builder::new()
                .name("grid-agent-upload".into())
                .spawn(move || a.upload_loop())?,
        );
    }
    // Heartbeat loop.
    {
        let a = Arc::clone(&agent);
        threads.push(
            std::thread::Builder::new()
                .name("grid-agent-heartbeat".into())
                .spawn(move || a.heartbeat_loop())?,
        );
    }
    // Worker pool + poll loop.
    let (task_tx, task_rx) = std::sync::mpsc::sync_channel::<Task>(64);
    let task_rx = Arc::new(Mutex::new(task_rx));
    for i in 0..agent.cfg.workers {
        let a = Arc::clone(&agent);
        let rx = Arc::clone(&task_rx);
        threads.push(
            std::thread::Builder::new()
                .name(format!("grid-agent-worker-{i}"))
                .spawn(move || {
                    loop {
                        let t = {
                            let guard = rx.lock().unwrap();
                            guard.recv_timeout(Duration::from_millis(500))
                        };
                        match t {
                            Ok(task) => a.execute(task),
                            Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {
                                if a.stop.load(Ordering::SeqCst) {
                                    return;
                                }
                            }
                            Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => return,
                        }
                    }
                })?,
        );
    }
    {
        let a = Arc::clone(&agent);
        threads.push(
            std::thread::Builder::new()
                .name("grid-agent-poll".into())
                .spawn(move || {
                    while !a.stop.load(Ordering::SeqCst) {
                        let poll_after = if a.congested() {
                            5000
                        } else {
                            a.poll_and_work(&task_tx)
                        };
                        let deadline = std::time::Instant::now()
                            + Duration::from_millis(poll_after.max(200) as u64);
                        while std::time::Instant::now() < deadline && !a.stop.load(Ordering::SeqCst)
                        {
                            std::thread::sleep(Duration::from_millis(100));
                        }
                    }
                })?,
        );
    }

    Ok(Arc::new(AgentHandle {
        agent,
        threads: Mutex::new(threads),
    }))
}

impl Agent {
    fn client(&self) -> ureq::Agent {
        ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(120))
            .build()
    }

    fn authorize(&self, req: ureq::Request) -> ureq::Request {
        if self.cfg.key.is_empty() {
            req
        } else {
            req.set(KEY_HEADER, &self.cfg.key)
        }
    }

    fn detect_caps(&self) -> Caps {
        let mut c = match &self.cfg.caps_override {
            Some(override_caps) => {
                let mut base = node::detect();
                base.battery_pct = override_caps.battery_pct;
                base.on_battery = override_caps.on_battery;
                base.temp_c = override_caps.temp_c;
                if !override_caps.os.is_empty() {
                    base.os = override_caps.os.clone();
                }
                base
            }
            None => node::detect(),
        };
        c.score = self.caps_score;
        if !self.cfg.display_name.is_empty() {
            c.display_name = self.cfg.display_name.clone();
        }
        c.hub_capable = self.cfg.hub_capable;
        c.wifi_approved = self.cfg.wifi_approved;
        for m in &mut c.models {
            m.always_ready = self.cfg.always_ready;
        }
        // Android phones can also speak BLE (GridBle transport in the
        // app); the Rust agent itself only dials Wi-Fi/LAN.
        if c.os == "android" && !c.transports.iter().any(|t| t == "ble") {
            c.transports.push("ble".to_string());
        }
        if let Some(assigned) = &self.state.lock().unwrap().assigned_capabilities {
            c.capabilities = assigned.clone();
        } else if !self.cfg.capabilities.is_empty() {
            c.capabilities.clear();
            for cap in &self.cfg.capabilities {
                let cap = cap.trim().to_lowercase();
                if crate::proto::CAPABILITIES.contains(&cap.as_str())
                    && !c.capabilities.contains(&cap)
                {
                    c.capabilities.push(cap);
                }
            }
        }
        // Phone Use is asserted by the app (live toggle + accessibility
        // connected), never auto-detected from models and never
        // hub-assignable: append it to whichever label set won above,
        // and only while the app says it is live.
        if self.cfg.phone_use && !c.capabilities.iter().any(|cap| cap == "phone_use") {
            c.capabilities.push("phone_use".to_string());
        }
        c
    }

    fn pause_reason(&self, c: &Caps) -> String {
        if c.battery_pct >= 0 && c.on_battery && c.battery_pct < 30 && !self.cfg.battery_guard_off {
            return format!("battery {}% (<30%)", c.battery_pct);
        }
        if c.temp_c > 80.0 {
            return format!("thermal {:.0}°C (>80°C)", c.temp_c);
        }
        if c.os == "android" && c.temp_c > 45.0 {
            return format!("battery thermal {:.0}°C (>45°C Android)", c.temp_c);
        }
        String::new()
    }

    fn join(&self) -> anyhow::Result<()> {
        let started = std::time::Instant::now();
        let mut attempt = 0u32;
        loop {
            if self.stop.load(Ordering::SeqCst) {
                anyhow::bail!("agent stopped before joining");
            }
            let body = JoinRequest {
                name: self.cfg.name.clone(),
                node_uuid: self.cfg.node_uuid.clone(),
                caps: self.detect_caps(),
            };
            let result = self
                .authorize(
                    self.client()
                        .post(&format!("{}/api/v1/join", self.cfg.coordinator)),
                )
                .send_json(serde_json::to_value(&body)?);
            match result {
                Ok(resp) if resp.status() == 200 => {
                    let jr: JoinResponse = resp.into_json()?;
                    if !jr.node_id.is_empty() {
                        self.state.lock().unwrap().id = jr.node_id;
                        return Ok(());
                    }
                }
                // ureq 2.x: >=400 arrives as Err(Status), not Ok.
                Err(ureq::Error::Status(401, _)) => {
                    anyhow::bail!("fleet rejected our key — check the fleet key");
                }
                Err(ureq::Error::Status(code, _)) if code < 500 => {
                    anyhow::bail!("coordinator rejected join (HTTP {code})");
                }
                Ok(resp) => {
                    eprintln!("[agent] join HTTP {}", resp.status());
                }
                Err(e) => {
                    eprintln!("[agent] waiting for coordinator: {e}");
                }
            }
            if !self.cfg.join_timeout.is_zero() && started.elapsed() >= self.cfg.join_timeout {
                anyhow::bail!(
                    "coordinator {} unreachable after {:?} — check the URL and that it is running",
                    self.cfg.coordinator,
                    self.cfg.join_timeout
                );
            }
            let wait = backoff_full_jitter(attempt);
            attempt += 1;
            let deadline = std::time::Instant::now() + wait;
            while std::time::Instant::now() < deadline && !self.stop.load(Ordering::SeqCst) {
                std::thread::sleep(Duration::from_millis(100));
            }
        }
    }

    fn node_id(&self) -> String {
        self.state.lock().unwrap().id.clone()
    }

    fn executing_count(&self) -> usize {
        let s = self.state.lock().unwrap();
        // Queued/held leases count too: they already occupy worker
        // slots, so reporting only executing+pending would let the
        // coordinator lease a fresh batch every poll while the channel
        // backlog grows and lease deadlines tick.
        s.executing + s.queued + s.pending.len()
    }

    /// Move held tasks into the worker channel as far as it accepts
    /// them right now. Never blocks: leftovers stay held (still counted
    /// in `queued`, still heartbeated via `inflight`) for the next tick.
    fn dispatch_held(&self, tx: &std::sync::mpsc::SyncSender<Task>) {
        loop {
            let task = {
                let mut s = self.state.lock().unwrap();
                if s.held.is_empty() {
                    return;
                }
                s.held.remove(0)
            };
            match tx.try_send(task) {
                Ok(()) => {}
                Err(std::sync::mpsc::TrySendError::Full(task)) => {
                    self.state.lock().unwrap().held.insert(0, task);
                    return;
                }
                Err(std::sync::mpsc::TrySendError::Disconnected(task)) => {
                    // Workers are gone (shutdown): un-count the lease so
                    // state stays honest; the coordinator lease expires.
                    let mut s = self.state.lock().unwrap();
                    s.inflight.remove(&task.id);
                    s.queued = s.queued.saturating_sub(1);
                    return;
                }
            }
        }
    }

    fn held_count(&self) -> usize {
        self.state.lock().unwrap().held.len()
    }

    fn congested(&self) -> bool {
        self.state.lock().unwrap().pending.len() >= MAX_PENDING
    }

    fn poll_and_work(self: &Arc<Self>, tx: &std::sync::mpsc::SyncSender<Task>) -> i64 {
        // Drain previously held leases first; while any remain held the
        // workers are saturated, so do not poll for more.
        self.dispatch_held(tx);
        if self.held_count() > 0 {
            return 500;
        }
        let caps = self.detect_caps();
        self.health_alerts(&caps);
        // Clone, do not take: a failed poll must not lose command
        // acks or health logs. They are drained only after the
        // coordinator answers, by exact count so results added
        // meanwhile survive.
        let (command_results, logs) = {
            let st = self.state.lock().unwrap();
            (st.command_results.clone(), st.logs.clone())
        };
        let sent_results = command_results.len();
        let sent_logs = logs.len();
        let body = PollRequest {
            node_id: self.node_id(),
            node_uuid: self.cfg.node_uuid.clone(),
            name: self.cfg.name.clone(),
            paused: if self.state.lock().unwrap().sleeping {
                "sleeping (hub)".to_string()
            } else {
                self.pause_reason(&caps)
            },
            running: self.executing_count(),
            workers: self.cfg.workers,
            caps,
            command_results,
            logs,
        };
        let resp = match self
            .authorize(
                self.client()
                    .post(&format!("{}/api/v1/poll", self.cfg.coordinator)),
            )
            .send_json(serde_json::to_value(&body).unwrap_or_default())
        {
            Ok(r) => r,
            Err(ureq::Error::Status(404, _)) => {
                let _ = self.join();
                return 1000;
            }
            Err(ureq::Error::Status(401, _)) => {
                eprintln!("[agent] fleet rejected our key — check the fleet key");
                return 5000;
            }
            Err(e) => {
                eprintln!("[agent] poll failed: {e}");
                return 2000;
            }
        };
        let pr: PollResponse = match resp.into_json() {
            Ok(p) => p,
            Err(_) => return 2000,
        };
        {
            let mut st = self.state.lock().unwrap();
            let results_to_drop = sent_results.min(st.command_results.len());
            st.command_results.drain(..results_to_drop);
            let logs_to_drop = sent_logs.min(st.logs.len());
            st.logs.drain(..logs_to_drop);
        }
        for cmd in &pr.commands {
            // Long commands (model load/download) run off the poll
            // loop: blocking it starves polls, heartbeat acks and
            // tasks, and the node reads offline after 20 s.
            if matches!(
                cmd.kind.as_str(),
                "load_model" | "download_model" | "restart"
            ) {
                let agent = Arc::clone(self);
                let cmd = cmd.clone();
                let _ = std::thread::Builder::new()
                    .name("grid-agent-command".into())
                    .spawn(move || agent.execute_command(&cmd));
            } else {
                self.execute_command(cmd);
            }
        }
        let list = pr.task_list();
        if list.is_empty() {
            return pr.poll_after_ms.max(500);
        }
        // Register every lease up front: queued count (so the next poll
        // reports them as running) and inflight (so heartbeat renews
        // queued leases too, not just executing ones).
        {
            let mut s = self.state.lock().unwrap();
            for t in list {
                s.inflight.insert(t.id.clone(), t.lease_epoch);
                s.queued += 1;
                s.held.push(t);
            }
        }
        // Non-blocking dispatch; a full channel leaves tasks held for
        // the next tick instead of stalling the poll loop indefinitely.
        self.dispatch_held(tx);
        if self.held_count() > 0 { 500 } else { 0 }
    }

    fn log(&self, line: String) {
        let mut st = self.state.lock().unwrap();
        st.logs.push(line);
        let excess = st.logs.len().saturating_sub(50);
        if excess > 0 {
            st.logs.drain(..excess);
        }
    }

    fn health_alerts(&self, caps: &Caps) {
        let low = caps.battery_pct >= 0 && caps.battery_pct < 20 && caps.on_battery;
        let hot = caps.temp_c > 45.0;
        let mut st = self.state.lock().unwrap();
        if low && !st.alert_battery {
            st.logs
                .push(format!("alert: battery {}%", caps.battery_pct));
        }
        if hot && !st.alert_temp {
            st.logs
                .push(format!("alert: temperature {:.0}C", caps.temp_c));
        }
        st.alert_battery = low;
        st.alert_temp = hot;
    }

    fn model_dirs(&self) -> Vec<std::path::PathBuf> {
        let mut dirs = Vec::new();
        if let Ok(d) = std::env::var("VIBE_MODEL_DIR") {
            dirs.push(d.into());
        }
        if !self.cfg.node_id_file.is_empty()
            && let Some(parent) = std::path::Path::new(&self.cfg.node_id_file).parent()
        {
            dirs.push(parent.join("models"));
        }
        dirs.push("models".into());
        if let Ok(home) = std::env::var("HOME") {
            dirs.push(format!("{home}/models").into());
        }
        dirs.push("/storage/emulated/0/Vibe Chat".into());
        dirs.push("/storage/emulated/0/Vibe Local".into());
        dirs
    }

    fn find_model(&self, name: &str) -> Option<std::path::PathBuf> {
        let direct = std::path::PathBuf::from(name);
        if direct.is_file() {
            return Some(direct);
        }
        let base = std::path::Path::new(name)
            .file_name()?
            .to_string_lossy()
            .into_owned();
        for dir in self.model_dirs() {
            let candidate = dir.join(&base);
            if candidate.is_file() {
                return Some(candidate);
            }
            if let Ok(entries) = std::fs::read_dir(&dir) {
                for e in entries.flatten() {
                    if e.file_name().to_string_lossy().eq_ignore_ascii_case(&base) {
                        return Some(e.path());
                    }
                }
            }
        }
        None
    }

    fn assigned_model_file(&self) -> Option<std::path::PathBuf> {
        if self.cfg.node_id_file.is_empty() {
            return None;
        }
        std::path::Path::new(&self.cfg.node_id_file)
            .parent()
            .map(|p| p.join("assigned-model.txt"))
    }

    fn engine_post(&self, path: &str, body: serde_json::Value) -> Result<String, String> {
        let url = format!("{}{}", node::llm_endpoint(), path);
        let agent = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(600))
            .build();
        match node::llm_post(&agent, &url).send_json(body) {
            Ok(resp) => Ok(format!("HTTP {}", resp.status())),
            Err(ureq::Error::Status(code, resp)) => Err(format!(
                "HTTP {code}: {}",
                resp.into_string()
                    .unwrap_or_default()
                    .chars()
                    .take(200)
                    .collect::<String>()
            )),
            Err(e) => Err(e.to_string()),
        }
    }

    fn load_model_named(&self, name: &str) -> Result<String, String> {
        let path = self
            .find_model(name)
            .ok_or_else(|| format!("model {name} not found on this node"))?;
        let msg = self.engine_post(
            "/api/load",
            serde_json::json!({"path": path.to_string_lossy()}),
        )?;
        if let Some(f) = self.assigned_model_file() {
            let _ = std::fs::write(f, name);
        }
        node::reset_llm_probe_cache();
        Ok(format!("loaded {} ({msg})", path.display()))
    }

    /// Drawer-node recovery: reload the hub-assigned model after
    /// boot/process restart, without anyone touching the phone.
    pub fn restore_assigned_model(&self) {
        if let Some(f) = self.assigned_model_file()
            && let Ok(name) = std::fs::read_to_string(&f)
        {
            let name = name.trim().to_string();
            if !name.is_empty() {
                match self.load_model_named(&name) {
                    Ok(m) => self.log(format!("recovered assigned model: {m}")),
                    Err(e) => self.log(format!("assigned model restore failed: {e}")),
                }
            }
        }
    }

    fn download_model(&self, cmd: &NodeCommand) -> Result<String, String> {
        if !cmd.url.starts_with("https://") {
            return Err("url must be https".into());
        }
        let raw_name = if !cmd.model.is_empty() {
            cmd.model.clone()
        } else {
            cmd.url
                .rsplit('/')
                .next()
                .unwrap_or("model.gguf")
                .split('?')
                .next()
                .unwrap_or("model.gguf")
                .to_string()
        };
        // Basename only, strict whitelist: a hub command must
        // never write outside the models folder (path traversal).
        let name = raw_name
            .rsplit(['/', '\\'])
            .next()
            .unwrap_or("")
            .to_string();
        if name.len() > 128
            || name.starts_with('.')
            || !name.to_lowercase().ends_with(".gguf")
            || !name
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-'))
        {
            return Err("only a plain .gguf filename can be downloaded".into());
        }
        let dir = self.model_dirs().into_iter().next().ok_or("no model dir")?;
        std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
        let dest = dir.join(&name);
        let part = dir.join(format!("{name}.part"));
        // Same weak-network fetcher as the apps: Range resume
        // from the kept partial, retry, stall detection.
        let spec = vibe_local_download::fetcher::DownloadSpec {
            url: cmd.url.clone(),
            dest: part.clone(),
            expected_size: None,
            sha256: None,
            headers: Vec::new(),
        };
        let cancel = std::sync::atomic::AtomicBool::new(false);
        vibe_local_download::fetcher::download(
            &spec,
            &vibe_local_download::fetcher::DownloadOptions::default(),
            &cancel,
            None,
        )
        .map_err(|e| e.to_string())?;
        std::fs::rename(&part, &dest).map_err(|e| e.to_string())?;
        self.load_model_named(&name)
    }

    fn execute_command(&self, cmd: &NodeCommand) {
        let result: Result<String, String> = match cmd.kind.as_str() {
            "load_model" => self.load_model_named(&cmd.model),
            "unload_model" => self
                .engine_post("/api/unload", serde_json::json!({}))
                .map(|m| {
                    node::reset_llm_probe_cache();
                    // Clear the hub assignment too, or the drawer
                    // restore reloads it after the next restart.
                    if let Some(f) = self.assigned_model_file() {
                        let _ = std::fs::remove_file(f);
                    }
                    format!("unloaded ({m})")
                }),
            "download_model" => self.download_model(cmd),
            "sleep" => {
                self.state.lock().unwrap().sleeping = true;
                Ok("sleeping".into())
            }
            "wake" => {
                self.state.lock().unwrap().sleeping = false;
                Ok("awake".into())
            }
            "set_capabilities" => {
                let caps: Vec<String> = cmd
                    .capabilities
                    .iter()
                    .map(|c| c.trim().to_lowercase())
                    .filter(|c| crate::proto::CAPABILITIES.contains(&c.as_str()))
                    .collect();
                self.state.lock().unwrap().assigned_capabilities = Some(caps.clone());
                Ok(format!("capabilities {}", caps.join(",")))
            }
            "set_priority" => Ok(format!("priority {}", cmd.priority)),
            "test" => Ok("node reachable, command channel ok".into()),
            "restart" => {
                // Rejoin with a fresh node id; process-level restart
                // is the Worker app's job (sticky service).
                self.state.lock().unwrap().id.clear();
                match self.join() {
                    Ok(()) => Ok(format!("rejoined as {}", self.node_id())),
                    Err(e) => Err(e.to_string()),
                }
            }
            "remove" => {
                // Ack first: stopping immediately meant the result
                // was never polled back to the coordinator.
                let stop = Arc::clone(&self.stop);
                let _ = std::thread::Builder::new()
                    .name("grid-agent-remove".into())
                    .spawn(move || {
                        std::thread::sleep(Duration::from_secs(3));
                        stop.store(true, Ordering::SeqCst);
                    });
                Ok("leaving fleet".into())
            }
            other => Err(format!("unknown command {other}")),
        };
        let (ok, message) = match result {
            Ok(m) => (true, m),
            Err(e) => (false, e),
        };
        self.state
            .lock()
            .unwrap()
            .command_results
            .push(CommandResult {
                command_id: cmd.id.clone(),
                kind: cmd.kind.clone(),
                ok,
                message,
            });
    }

    fn execute(&self, t: Task) {
        {
            let mut s = self.state.lock().unwrap();
            s.inflight.insert(t.id.clone(), t.lease_epoch);
            s.queued = s.queued.saturating_sub(1);
            s.executing += 1;
        }
        let result =
            std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| self.execute_inner(&t)));
        let res = match result {
            Ok(r) => r,
            Err(_) => ResultMsg {
                task_id: t.id.clone(),
                node_id: self.node_id(),
                lease_epoch: t.lease_epoch,
                error: "panic during task execution".into(),
                millis: 1,
                ..Default::default()
            },
        };
        {
            let mut s = self.state.lock().unwrap();
            s.inflight.remove(&t.id);
            s.executing = s.executing.saturating_sub(1);
            s.pending.push(res);
        }
    }

    fn execute_inner(&self, t: &Task) -> ResultMsg {
        let start = std::time::Instant::now();
        let outcome = match self.registry.get(&t.kind) {
            Some(preset) => preset.execute(t),
            None => Err(anyhow::anyhow!(
                "agent: no preset for kind {:?} (agent older than coordinator?)",
                t.kind
            )),
        };
        let exec_millis = (start.elapsed().as_millis() as i64).max(1);
        let mut res = ResultMsg {
            task_id: t.id.clone(),
            node_id: self.node_id(),
            lease_epoch: t.lease_epoch,
            millis: exec_millis,
            exec_millis,
            ..Default::default()
        };
        match outcome {
            Ok((data, _enc)) => {
                res.data = Some(data);
                eprintln!(
                    "[agent] task {} done in {exec_millis}ms (epoch={})",
                    t.id, t.lease_epoch
                );
            }
            Err(e) => {
                let msg = e.to_string();
                if msg.contains("no preset for kind") {
                    res.unsupported = true;
                }
                res.error = msg;
            }
        }
        res
    }

    fn heartbeat_loop(&self) {
        while !self.stop.load(Ordering::SeqCst) {
            let deadline = std::time::Instant::now() + self.cfg.heartbeat_every;
            while std::time::Instant::now() < deadline && !self.stop.load(Ordering::SeqCst) {
                std::thread::sleep(Duration::from_millis(100));
            }
            let refs: Vec<TaskLeaseRef> = {
                let s = self.state.lock().unwrap();
                s.inflight
                    .iter()
                    .map(|(id, ep)| TaskLeaseRef {
                        task_id: id.clone(),
                        lease_epoch: *ep,
                    })
                    .collect()
            };
            if refs.is_empty() {
                continue;
            }
            let body = HeartbeatRequest {
                node_id: self.node_id(),
                tasks: refs,
            };
            let _ = self
                .authorize(
                    self.client()
                        .post(&format!("{}/api/v1/heartbeat", self.cfg.coordinator)),
                )
                .send_json(serde_json::to_value(&body).unwrap_or_default());
        }
    }

    fn upload_loop(&self) {
        let base_tick = Duration::from_millis(150);
        while !self.stop.load(Ordering::SeqCst) {
            let ok = self.upload_once();
            let wait = if ok {
                self.state.lock().unwrap().upload_err = 0;
                base_tick
            } else {
                let mut s = self.state.lock().unwrap();
                s.upload_err += 1;
                backoff_full_jitter(s.upload_err.min(7)).max(base_tick)
            };
            let deadline = std::time::Instant::now() + wait;
            while std::time::Instant::now() < deadline && !self.stop.load(Ordering::SeqCst) {
                std::thread::sleep(Duration::from_millis(50));
            }
        }
    }

    fn upload_once(&self) -> bool {
        let snapshot: Vec<ResultMsg> = self.state.lock().unwrap().pending.clone();
        for res in snapshot {
            let Ok(mut body) = serde_json::to_vec(&res) else {
                return false;
            };
            let mut use_gzip = false;
            if body.len() > GZIP_THRESHOLD {
                let mut enc =
                    flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
                if enc.write_all(&body).is_ok()
                    && let Ok(compressed) = enc.finish()
                    && compressed.len() < body.len()
                {
                    body = compressed;
                    use_gzip = true;
                }
            }
            let mut req = self
                .client()
                .post(&format!("{}/api/v1/result", self.cfg.coordinator))
                .set("Content-Type", "application/json");
            if use_gzip {
                req = req.set("Content-Encoding", "gzip");
            }
            req = self.authorize(req);
            match req.send_bytes(&body) {
                Ok(_) => self.drop_result(&res.task_id),
                // 409 = coordinator rejected the result as a stale lease
                // (expired/reassigned/cancelled). The result is genuinely
                // worthless now: drop it with a log, never retry-loop.
                Err(ureq::Error::Status(409, _)) => {
                    eprintln!(
                        "[agent] result for {} rejected as stale lease (409) — dropping",
                        res.task_id
                    );
                    self.drop_result(&res.task_id);
                }
                // Poison result (401/413/400): drop, never block the queue.
                Err(ureq::Error::Status(code, _)) if code < 500 => {
                    eprintln!("[agent] result rejected HTTP {code} — dropping");
                    self.drop_result(&res.task_id);
                }
                Err(_) => return false,
            }
        }
        true
    }

    fn drop_result(&self, task_id: &str) {
        let mut s = self.state.lock().unwrap();
        s.pending.retain(|r| r.task_id != task_id);
    }

    fn flush_all(&self) {
        for _ in 0..3 {
            self.upload_once();
            if self.state.lock().unwrap().pending.is_empty() {
                return;
            }
            std::thread::sleep(Duration::from_millis(200));
        }
    }
}

/// Encode a result payload for the wire (base64, Go []byte convention).
pub fn encode_payload(data: &[u8]) -> String {
    base64::engine::general_purpose::STANDARD.encode(data)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::server::{CoordinatorOptions, start_coordinator};

    #[test]
    fn agent_end_to_end_primes() {
        let dir = tempfile::tempdir().unwrap();
        let coord = start_coordinator(CoordinatorOptions {
            addr: "127.0.0.1:0".into(),
            state_path: Some(dir.path().join("state.gz")),
            allow_same_ip_replicate: true,
            ..Default::default()
        })
        .unwrap();
        let base = format!("http://127.0.0.1:{}", coord.port);
        // Submit a primes job first.
        let submit: serde_json::Value = ureq::post(&format!("{base}/api/v1/jobs"))
            .send_json(serde_json::json!({"kind": "primes", "params": {"limit": 200000}}))
            .unwrap()
            .into_json()
            .unwrap();
        let job_id = submit["job"]["id"].as_str().unwrap().to_string();
        // Start a real agent against it.
        let agent = start_agent(AgentConfig {
            coordinator: base.clone(),
            name: "test-agent".into(),
            node_id_file: dir
                .path()
                .join(".vibe-node-id")
                .to_string_lossy()
                .into_owned(),
            workers: 2,
            ..Default::default()
        })
        .unwrap();
        assert!(!agent.node_id().is_empty());
        // Wait for the job to settle.
        let deadline = std::time::Instant::now() + Duration::from_secs(30);
        let mut done = false;
        while std::time::Instant::now() < deadline {
            let st: serde_json::Value = ureq::get(&format!("{base}/api/v1/state"))
                .call()
                .unwrap()
                .into_json()
                .unwrap();
            if let Some(j) = st["jobs"]
                .as_array()
                .unwrap()
                .iter()
                .find(|j| j["id"] == job_id)
                && j["status"] == "done"
            {
                done = true;
                break;
            }
            std::thread::sleep(Duration::from_millis(200));
        }
        agent.stop();
        assert!(done, "agent must complete the primes job");
        // Artifact verifies against the known π value.
        let mut buf = Vec::new();
        ureq::get(&format!("{base}/api/v1/jobs/{job_id}/artifact"))
            .call()
            .unwrap()
            .into_reader()
            .read_to_end(&mut buf)
            .unwrap();
        assert_eq!(
            String::from_utf8_lossy(&buf),
            "primes below 200000: 17984\n"
        );
        coord.shutdown();
    }

    #[test]
    fn backoff_bounds() {
        for attempt in 0..10 {
            let d = backoff_full_jitter(attempt);
            assert!(d <= Duration::from_secs(32));
        }
    }

    #[test]
    fn coordinator_url_normalized() {
        assert_eq!(
            normalize_coordinator("192.168.1.5:7900/"),
            "http://192.168.1.5:7900"
        );
        assert_eq!(normalize_coordinator(" http://h:7900/ "), "http://h:7900");
        assert_eq!(normalize_coordinator(""), "");
    }

    #[test]
    fn join_timeout_is_bounded() {
        let cfg = AgentConfig {
            coordinator: "127.0.0.1:1".into(),
            join_timeout: Duration::from_millis(300),
            ..Default::default()
        };
        let t = std::time::Instant::now();
        assert!(start_agent(cfg).is_err());
        assert!(t.elapsed() < Duration::from_secs(10));
    }

    #[test]
    fn queued_and_held_tasks_count_as_running_and_dispatch_never_blocks() {
        let agent = Agent {
            cfg: AgentConfig::default(),
            state: Mutex::new(AgentState::default()),
            stop: Arc::new(AtomicBool::new(false)),
            caps_score: 1.0,
            registry: Registry::with_defaults(),
        };
        // Simulate two leases registered by poll_and_work.
        {
            let mut s = agent.state.lock().unwrap();
            for id in ["t1", "t2"] {
                s.inflight.insert(id.into(), 1);
                s.queued += 1;
                s.held.push(Task {
                    id: id.into(),
                    lease_epoch: 1,
                    ..Default::default()
                });
            }
        }
        assert_eq!(agent.executing_count(), 2);
        // Channel capacity 1, already full: dispatch must return
        // immediately with both tasks still held + counted + inflight
        // (heartbeat renews them), not block the poll loop.
        let (tx, _rx) = std::sync::mpsc::sync_channel::<Task>(1);
        tx.try_send(Task::default()).unwrap();
        let started = std::time::Instant::now();
        agent.dispatch_held(&tx);
        assert!(started.elapsed() < Duration::from_secs(1));
        assert_eq!(agent.held_count(), 2);
        assert_eq!(agent.executing_count(), 2);
        assert_eq!(agent.state.lock().unwrap().inflight.len(), 2);
        // With room, held tasks drain into the channel (still queued
        // until a worker picks them up).
        let (tx2, rx2) = std::sync::mpsc::sync_channel::<Task>(4);
        agent.dispatch_held(&tx2);
        assert_eq!(agent.held_count(), 0);
        assert_eq!(agent.executing_count(), 2);
        assert_eq!(rx2.try_recv().unwrap().id, "t1");
        assert_eq!(rx2.try_recv().unwrap().id, "t2");
    }

    #[test]
    fn pause_reasons() {
        let agent = Agent {
            cfg: AgentConfig::default(),
            state: Mutex::new(AgentState::default()),
            stop: Arc::new(AtomicBool::new(false)),
            caps_score: 1.0,
            registry: Registry::with_defaults(),
        };
        let mut c = Caps {
            battery_pct: 20,
            on_battery: true,
            temp_c: -1.0,
            ..Default::default()
        };
        assert!(agent.pause_reason(&c).contains("battery 20%"));
        c.battery_pct = 80;
        c.temp_c = 85.0;
        assert!(agent.pause_reason(&c).contains("thermal"));
        c.temp_c = 46.0;
        c.os = "android".into();
        assert!(agent.pause_reason(&c).contains("Android"));
        c.temp_c = 30.0;
        assert!(agent.pause_reason(&c).is_empty());
    }
}
