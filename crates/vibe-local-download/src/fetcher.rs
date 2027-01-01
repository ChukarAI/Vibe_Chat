//! Light, weak-network-first file downloader.
//!
//! Built for model files (hundreds of MB to several GB) on bad
//! connections: the partial file on disk is the state, every attempt
//! resumes from its exact length with a `Range` request, and a
//! dropped / stalled / reset connection is a retry, never an error
//! the user has to act on. Only a long run of attempts that make no
//! real progress (or a hard HTTP answer like 401/404) gives up, and
//! even then the partial is kept for a later resume.
//!
//! Deliberately light: one connection, one 128 KiB buffer, no async
//! runtime. `ureq` + rustls are already in the workspace.
//!
//! Rules:
//! * `206` + matching `Content-Range` appends; a mismatch is a hard
//!   error (never append onto the wrong file). `200` (Range ignored)
//!   restarts from 0. `416` with a whole partial is completion.
//! * `408/425/429/5xx`, connect/read timeouts, resets and short
//!   bodies retry with exponential backoff + jitter; `Retry-After`
//!   is honoured. An attempt that gains >= 1 MiB resets the failure
//!   counter, so a connection that keeps dying but keeps delivering
//!   never errors out.
//! * Stall detection: a read that produces nothing for
//!   `read_timeout` drops the connection and resumes; a slow drip
//!   below `min_window_bytes` per `window` does the same.
//! * The partial is `fsync`ed periodically, so a process kill or a
//!   flat battery loses at most the last few MB, and resume never
//!   trusts bytes that were only in the page cache... (the length on
//!   disk after a kill is whatever the OS kept; SHA-256 verification
//!   at the end catches any hole).
//! * Auth headers follow the crate's HF rule per redirect hop: they
//!   are re-attached only while the target is a Hugging Face host.
//! * When `sha256` is known the finished file is verified before
//!   success is reported; a mismatch deletes the file.

use std::fs::OpenOptions;
use std::io::{Read, Write};
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use sha2::{Digest, Sha256};

use crate::is_hugging_face_url;

/// What to fetch. `dest` is the partial/final file itself: an
/// existing file there is resumed from its length.
#[derive(Debug, Clone)]
pub struct DownloadSpec {
    pub url: String,
    pub dest: PathBuf,
    /// Expected total size when known (pinned plan). `None` accepts
    /// whatever the server reports.
    pub expected_size: Option<u64>,
    /// Expected SHA-256 (hex) when known.
    pub sha256: Option<String>,
    /// Extra headers (e.g. `Authorization`). Sent only to Hugging
    /// Face hosts, re-evaluated on every redirect hop.
    pub headers: Vec<(String, String)>,
}

/// Tuning. Defaults target weak mobile networks.
#[derive(Debug, Clone)]
pub struct DownloadOptions {
    pub connect_timeout: Duration,
    /// No bytes for this long = stalled connection, drop + resume.
    pub read_timeout: Duration,
    /// Slow-drip guard: fewer than `min_window_bytes` in `window`
    /// (while more remains) = drop + resume.
    pub window: Duration,
    pub min_window_bytes: u64,
    /// Consecutive attempts gaining < 1 MiB before giving up.
    /// Attempts that deliver real progress reset this, so the cap
    /// only bites on a truly dead network.
    pub max_stalled_attempts: u32,
    pub backoff_base: Duration,
    pub backoff_max: Duration,
    pub max_redirects: u32,
}

impl Default for DownloadOptions {
    fn default() -> Self {
        Self {
            connect_timeout: Duration::from_secs(10),
            read_timeout: Duration::from_secs(15),
            window: Duration::from_secs(30),
            min_window_bytes: 64 * 1024,
            max_stalled_attempts: 60,
            backoff_base: Duration::from_secs(1),
            backoff_max: Duration::from_secs(30),
            max_redirects: 8,
        }
    }
}

/// Stage of the download, for UI text. Byte counts travel separately
/// in the progress callback.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Stage {
    FindingPeers,
    Connecting,
    Downloading,
    Retrying,
    Stalled,
    Verifying,
}

impl Stage {
    pub fn as_str(&self) -> &'static str {
        match self {
            Stage::FindingPeers => "finding_peers",
            Stage::Connecting => "connecting",
            Stage::Downloading => "downloading",
            Stage::Retrying => "retrying",
            Stage::Stalled => "stalled",
            Stage::Verifying => "verifying",
        }
    }
}

/// `(downloaded, total_or_0, stage, attempt) -> keep_going`.
/// Called at most every ~200 ms while bytes flow, and on every
/// stage change. Returning `false` cancels (partial kept).
pub type ProgressCallback = Arc<dyn Fn(u64, u64, Stage, u32) -> bool + Send + Sync>;

#[derive(Debug, Clone)]
pub struct DownloadOutcome {
    pub bytes: u64,
    pub attempts: u32,
    pub resumed_from: u64,
}

#[derive(Debug)]
pub enum DownloadError {
    /// User cancelled; partial kept.
    Cancelled,
    /// Hard failure (auth, 404, range mismatch, hash mismatch...).
    /// `hash_mismatch` means the file was deleted and any saved plan
    /// for it must go too.
    Hard {
        message: String,
        hash_mismatch: bool,
    },
    /// Network stayed dead through every retry; partial kept.
    Exhausted { message: String, attempts: u32 },
}

impl std::fmt::Display for DownloadError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            DownloadError::Cancelled => write!(f, "download cancelled"),
            DownloadError::Hard { message, .. } => write!(f, "{message}"),
            DownloadError::Exhausted { message, .. } => write!(f, "{message}"),
        }
    }
}

impl std::error::Error for DownloadError {}

pub(crate) fn hard(message: impl Into<String>) -> DownloadError {
    DownloadError::Hard {
        message: message.into(),
        hash_mismatch: false,
    }
}

/// One attempt's result: bytes gained, or a retryable failure.
enum Attempt {
    /// Stream ended; bytes now on disk and the real total when the
    /// server declared one (Content-Length / Content-Range), even
    /// when the plan pinned no expected size.
    Ended(u64, Option<u64>),
    /// Retryable failure; bytes gained before it (for the
    /// progress-resets-failure-counter rule) and an optional
    /// server-provided delay.
    Retry {
        gained: u64,
        retry_after: Option<Duration>,
        why: String,
    },
}

const CHUNK: usize = 128 * 1024;
const PROGRESS_EVERY: Duration = Duration::from_millis(200);
const FSYNC_EVERY_BYTES: u64 = 4 * 1024 * 1024;
const FSYNC_EVERY: Duration = Duration::from_secs(5);
/// An attempt gaining at least this counts as real progress.
const PROGRESS_RESET_BYTES: u64 = 1024 * 1024;

/// Download `spec`, resuming any existing partial at `spec.dest`.
/// Blocking; run it on a worker thread. `cancel` is polled per chunk
/// and during backoff sleeps.
pub fn download(
    spec: &DownloadSpec,
    options: &DownloadOptions,
    cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
) -> Result<DownloadOutcome, DownloadError> {
    if spec.url.trim_start().starts_with("magnet:?") {
        return crate::magnet::download_magnet(spec, options, cancel, progress);
    }
    if let Some(parent) = spec.dest.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| hard(format!("cannot create download folder: {e}")))?;
    }
    let mut have = file_len(&spec.dest);
    if let Some(size) = spec.expected_size
        && have > size
    {
        // Longer than the plan: wrong revision or corruption.
        let _ = std::fs::remove_file(&spec.dest);
        have = 0;
    }
    let resumed_from = have;
    if let Some(size) = spec.expected_size
        && have == size
        && size > 0
    {
        verify(spec, progress)?;
        return Ok(DownloadOutcome {
            bytes: have,
            attempts: 0,
            resumed_from,
        });
    }

    let agent = ureq::AgentBuilder::new()
        .timeout_connect(options.connect_timeout)
        .timeout_read(options.read_timeout)
        .redirects(0) // manual: the auth-header rule is per hop
        .build();

    let mut attempt: u32 = 0;
    let mut stalled_attempts: u32 = 0;
    let mut last_why: String;
    report(
        progress,
        have,
        spec.expected_size.unwrap_or(0),
        Stage::Connecting,
        0,
    );

    loop {
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }
        attempt += 1;
        have = file_len(&spec.dest);
        if let Some(size) = spec.expected_size
            && have >= size
        {
            verify(spec, progress)?;
            return Ok(DownloadOutcome {
                bytes: have,
                attempts: attempt,
                resumed_from,
            });
        }
        let have_before = have;
        match attempt_once(&agent, spec, options, have, cancel, progress, attempt) {
            Ok(Attempt::Ended(now, known_total)) => {
                have = now;
                let complete = match spec.expected_size.or(known_total) {
                    Some(size) => have >= size,
                    // No plan size and the server declared no length:
                    // an ended body is all there is to trust.
                    None => true,
                };
                if complete {
                    verify(spec, progress)?;
                    return Ok(DownloadOutcome {
                        bytes: have,
                        attempts: attempt,
                        resumed_from,
                    });
                }
                // Short body: only real progress resets the stall
                // counter. A server that keeps closing short with
                // zero/few bytes must eventually exhaust, not loop.
                if now.saturating_sub(have_before) >= PROGRESS_RESET_BYTES {
                    stalled_attempts = 0;
                } else {
                    stalled_attempts += 1;
                    if stalled_attempts >= options.max_stalled_attempts {
                        return Err(DownloadError::Exhausted {
                            message: "download kept ending short; partial file kept for resume"
                                .into(),
                            attempts: attempt,
                        });
                    }
                }
                sleep_backoff(options, 0, None, cancel)?;
                report(
                    progress,
                    have,
                    spec.expected_size.or(known_total).unwrap_or(0),
                    Stage::Retrying,
                    attempt,
                );
            }
            Ok(Attempt::Retry {
                gained,
                retry_after,
                why,
            }) => {
                last_why = why;
                if gained >= PROGRESS_RESET_BYTES {
                    stalled_attempts = 0;
                } else {
                    stalled_attempts += 1;
                }
                if stalled_attempts >= options.max_stalled_attempts {
                    return Err(DownloadError::Exhausted {
                        message: format!(
                            "download kept failing ({last_why}); partial file kept for resume"
                        ),
                        attempts: attempt,
                    });
                }
                report(
                    progress,
                    file_len(&spec.dest),
                    spec.expected_size.unwrap_or(0),
                    Stage::Retrying,
                    attempt,
                );
                sleep_backoff(options, stalled_attempts, retry_after, cancel)?;
            }
            Err(e) => return Err(e),
        }
    }
}

fn file_len(path: &std::path::Path) -> u64 {
    std::fs::metadata(path).map(|m| m.len()).unwrap_or(0)
}

fn report(progress: Option<&ProgressCallback>, done: u64, total: u64, stage: Stage, attempt: u32) {
    if let Some(cb) = progress {
        cb(done, total, stage, attempt);
    }
}

/// Exponential backoff with deterministic jitter (no rand dependency):
/// base * 2^n capped, plus up to +25% from a cheap hash of the
/// attempt and the clock. `Retry-After` wins when larger.
pub(crate) fn sleep_backoff(
    options: &DownloadOptions,
    stalled_attempts: u32,
    retry_after: Option<Duration>,
    cancel: &AtomicBool,
) -> Result<(), DownloadError> {
    let shift = stalled_attempts.min(6);
    let mut delay = options.backoff_base.saturating_mul(1u32 << shift);
    if delay > options.backoff_max {
        delay = options.backoff_max;
    }
    let seed = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.subsec_nanos() as u64)
        .unwrap_or(0)
        ^ (stalled_attempts as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let jitter = delay.as_millis() as u64 / 4;
    if jitter > 0 {
        delay += Duration::from_millis(seed % jitter);
    }
    if let Some(ra) = retry_after {
        delay = delay.max(ra.min(Duration::from_secs(120)));
    }
    let deadline = Instant::now() + delay;
    while Instant::now() < deadline {
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }
        std::thread::sleep(Duration::from_millis(100).min(deadline - Instant::now()));
    }
    Ok(())
}

fn attempt_once(
    agent: &ureq::Agent,
    spec: &DownloadSpec,
    options: &DownloadOptions,
    have: u64,
    cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
    attempt: u32,
) -> Result<Attempt, DownloadError> {
    let mut url = spec.url.clone();
    let mut redirects = 0u32;
    loop {
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }
        let mut req = agent.get(&url).set("Accept", "*/*");
        // Identity encoding: a gzip body would break Range offsets.
        req = req.set("Accept-Encoding", "identity");
        if have > 0 {
            req = req.set("Range", &format!("bytes={have}-"));
        }
        if is_hugging_face_url(url.clone()).unwrap_or(false) {
            for (name, value) in &spec.headers {
                req = req.set(name, value);
            }
        }
        let resp = match req.call() {
            Ok(r) => r,
            Err(ureq::Error::Status(code, r)) => {
                return status_outcome(code, &r, have, spec);
            }
            Err(ureq::Error::Transport(t)) => {
                return Ok(Attempt::Retry {
                    gained: 0,
                    retry_after: None,
                    why: format!("{t}"),
                });
            }
        };
        let code = resp.status();
        match code {
            301 | 302 | 303 | 307 | 308 => {
                let location = resp.header("Location").map(str::to_string);
                // Drain nothing: dropping the response closes it.
                drop(resp);
                redirects += 1;
                let Some(location) = location.filter(|l| !l.is_empty()) else {
                    return Err(hard("redirect without a location while downloading"));
                };
                if redirects > options.max_redirects {
                    return Err(hard("too many redirects while downloading"));
                }
                let next = resolve_redirect(&url, &location)
                    .ok_or_else(|| hard("unusable redirect location while downloading"))?;
                // Never silently downgrade an https download to
                // cleartext on a redirect hop.
                if url.starts_with("https://") && next.starts_with("http://") {
                    return Err(hard("download redirect downgraded https to http; refusing"));
                }
                url = next;
            }
            200 => {
                // Range ignored (or fresh download): restart from 0
                // and take the whole body. A known size that
                // disagrees with Content-Length means the pinned
                // revision moved; the hash check is the final guard,
                // but refuse early when both are known and differ.
                if let (Some(size), Some(len)) = (
                    spec.expected_size,
                    resp.header("Content-Length")
                        .and_then(|v| v.parse::<u64>().ok()),
                ) && len != size
                {
                    return Err(hard(format!(
                        "server file is {len} bytes, plan expects {size}; not downloading a different revision"
                    )));
                }
                if have > 0 {
                    let _ = std::fs::remove_file(&spec.dest);
                }
                let known_total = spec.expected_size.or_else(|| {
                    resp.header("Content-Length")
                        .and_then(|v| v.parse::<u64>().ok())
                        .filter(|len| *len > 0)
                });
                return stream_body(
                    resp,
                    spec,
                    options,
                    StreamState {
                        start_have: 0,
                        known_total,
                        attempt,
                    },
                    cancel,
                    progress,
                );
            }
            206 => {
                let range = resp.header("Content-Range").unwrap_or("").to_string();
                let Some((start, _end, total)) = parse_content_range(&range) else {
                    return Err(hard("server sent no usable Content-Range while resuming"));
                };
                if start != have {
                    return Err(hard(format!(
                        "Content-Range starts at {start}, partial holds {have}; refusing to append"
                    )));
                }
                if let Some(size) = spec.expected_size
                    && total != size
                {
                    return Err(hard(format!(
                        "server file is {total} bytes, plan expects {size}; refusing to append"
                    )));
                }
                let known_total = spec.expected_size.or(Some(total).filter(|n| *n > 0));
                return stream_body(
                    resp,
                    spec,
                    options,
                    StreamState {
                        start_have: have,
                        known_total,
                        attempt,
                    },
                    cancel,
                    progress,
                );
            }
            _ => return status_outcome(code, &resp, have, spec),
        }
    }
}

fn status_outcome(
    code: u16,
    resp: &ureq::Response,
    have: u64,
    spec: &DownloadSpec,
) -> Result<Attempt, DownloadError> {
    match code {
        416 => {
            // Range not satisfiable: whole partial = done, short
            // partial = the server's file shrank under the plan.
            if let Some(size) = spec.expected_size {
                if have >= size {
                    Ok(Attempt::Ended(have, spec.expected_size))
                } else {
                    Err(hard(
                        "server reports this revision is shorter than the saved plan (416)",
                    ))
                }
            } else {
                Ok(Attempt::Ended(have, spec.expected_size))
            }
        }
        401 | 403 => Err(hard(
            "this model needs a Hugging Face token, or the token was rejected; partial kept",
        )),
        404 => Err(hard("the file moved on Hugging Face (404); partial kept")),
        408 | 425 | 429 | 500..=599 => Ok(Attempt::Retry {
            gained: 0,
            retry_after: resp
                .header("Retry-After")
                .and_then(|v| v.trim().parse::<u64>().ok())
                .map(Duration::from_secs),
            why: format!("HTTP {code}"),
        }),
        _ => Err(hard(format!("download failed with HTTP {code}"))),
    }
}

struct StreamState {
    start_have: u64,
    known_total: Option<u64>,
    attempt: u32,
}

fn stream_body(
    resp: ureq::Response,
    spec: &DownloadSpec,
    options: &DownloadOptions,
    state: StreamState,
    cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
) -> Result<Attempt, DownloadError> {
    let StreamState {
        start_have,
        known_total,
        attempt,
    } = state;
    let total = known_total.unwrap_or(0);
    let mut reader = resp.into_reader();
    let mut file = OpenOptions::new()
        .create(true)
        .append(true)
        .open(&spec.dest)
        .map_err(|e| hard(format!("cannot open partial file: {e}")))?;
    let mut have = start_have;
    let mut buf = vec![0u8; CHUNK];
    let mut last_report = Instant::now() - PROGRESS_EVERY;
    let mut last_sync = Instant::now();
    let mut since_sync: u64 = 0;
    let mut window_start = Instant::now();
    let mut window_bytes: u64 = 0;
    report(progress, have, total, Stage::Downloading, attempt);
    loop {
        if cancel.load(Ordering::Relaxed) {
            let _ = file.sync_data();
            return Err(DownloadError::Cancelled);
        }
        let n = match reader.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => n,
            Err(e) => {
                let _ = file.sync_data();
                let stalled = e.kind() == std::io::ErrorKind::TimedOut
                    || e.kind() == std::io::ErrorKind::WouldBlock;
                if stalled {
                    report(progress, have, total, Stage::Stalled, attempt);
                }
                return Ok(Attempt::Retry {
                    gained: have - start_have,
                    retry_after: None,
                    why: if stalled {
                        "connection stalled".into()
                    } else {
                        format!("connection dropped: {e}")
                    },
                });
            }
        };
        file.write_all(&buf[..n])
            .map_err(|e| hard(format!("cannot write partial file (storage full?): {e}")))?;
        have += n as u64;
        since_sync += n as u64;
        window_bytes += n as u64;
        if let Some(size) = known_total
            && have > size
        {
            return Err(hard(format!(
                "server sent more bytes than declared ({have} of {size})"
            )));
        }
        if since_sync >= FSYNC_EVERY_BYTES || last_sync.elapsed() >= FSYNC_EVERY {
            let _ = file.sync_data();
            since_sync = 0;
            last_sync = Instant::now();
        }
        // Slow-drip guard: alive but useless. Reconnecting resumes
        // from `have`, so this only costs a handshake.
        if window_start.elapsed() >= options.window {
            let remaining_known = known_total.map(|s| s.saturating_sub(have));
            if window_bytes < options.min_window_bytes
                && remaining_known
                    .map(|r| r > options.min_window_bytes)
                    .unwrap_or(true)
            {
                let _ = file.sync_data();
                report(progress, have, total, Stage::Stalled, attempt);
                return Ok(Attempt::Retry {
                    gained: have - start_have,
                    retry_after: None,
                    why: "connection too slow, reconnecting".into(),
                });
            }
            window_start = Instant::now();
            window_bytes = 0;
        }
        if last_report.elapsed() >= PROGRESS_EVERY {
            last_report = Instant::now();
            if let Some(cb) = progress
                && !cb(have, total, Stage::Downloading, attempt)
            {
                let _ = file.sync_data();
                return Err(DownloadError::Cancelled);
            }
        }
    }
    file.sync_data()
        .map_err(|e| hard(format!("cannot flush partial file: {e}")))?;
    report(progress, have, total, Stage::Downloading, attempt);
    Ok(Attempt::Ended(have, known_total))
}

fn verify(spec: &DownloadSpec, progress: Option<&ProgressCallback>) -> Result<(), DownloadError> {
    verify_path(&spec.dest, spec, progress)
}

/// SHA-256 verification of `path` against the plan in `spec`
/// (no-op when the plan pins no hash). A mismatch deletes `path`.
/// Shared with the magnet source, which verifies its `.part`
/// before moving it into place.
pub(crate) fn verify_path(
    path: &std::path::Path,
    spec: &DownloadSpec,
    progress: Option<&ProgressCallback>,
) -> Result<(), DownloadError> {
    let Some(expected) = &spec.sha256 else {
        return Ok(());
    };
    report(
        progress,
        file_len(path),
        spec.expected_size.unwrap_or(0),
        Stage::Verifying,
        0,
    );
    let mut file =
        std::fs::File::open(path).map_err(|e| hard(format!("cannot read downloaded file: {e}")))?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; CHUNK];
    loop {
        let n = file
            .read(&mut buf)
            .map_err(|e| hard(format!("cannot read downloaded file: {e}")))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    let actual: String = hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    if !actual.eq_ignore_ascii_case(expected.trim()) {
        let _ = std::fs::remove_file(path);
        return Err(DownloadError::Hard {
            message: "downloaded file failed its integrity check and was deleted".into(),
            hash_mismatch: true,
        });
    }
    Ok(())
}

/// `bytes <start>-<end>/<total>`; `*` total is not accepted (a plan
/// resume must know the total to trust the append).
fn parse_content_range(value: &str) -> Option<(u64, u64, u64)> {
    let rest = value.trim().strip_prefix("bytes ")?;
    let (range, total) = rest.split_once('/')?;
    let (start, end) = range.split_once('-')?;
    Some((
        start.trim().parse().ok()?,
        end.trim().parse().ok()?,
        total.trim().parse().ok()?,
    ))
}

fn resolve_redirect(base: &str, location: &str) -> Option<String> {
    if location.starts_with("http://") || location.starts_with("https://") {
        return Some(location.to_string());
    }
    let base_url = url::Url::parse(base).ok()?;
    base_url.join(location).ok().map(|u| u.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{BufRead, BufReader};
    use std::net::TcpListener;

    fn spec(dest: PathBuf, url: String, body: &[u8]) -> DownloadSpec {
        DownloadSpec {
            url,
            dest,
            expected_size: Some(body.len() as u64),
            sha256: Some(hex(&Sha256::digest(body))),
            headers: vec![],
        }
    }

    fn hex(bytes: &[u8]) -> String {
        bytes.iter().map(|b| format!("{b:02x}")).collect()
    }

    fn fast_options() -> DownloadOptions {
        DownloadOptions {
            connect_timeout: Duration::from_secs(2),
            read_timeout: Duration::from_millis(400),
            window: Duration::from_millis(600),
            min_window_bytes: 1024,
            max_stalled_attempts: 10,
            backoff_base: Duration::from_millis(10),
            backoff_max: Duration::from_millis(50),
            max_redirects: 5,
        }
    }

    /// Scripted server: each connection gets the next handler.
    fn serve(handlers: Vec<Handler>) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        std::thread::spawn(move || {
            for handler in handlers {
                let (mut stream, _) = listener.accept().unwrap();
                let mut reader = BufReader::new(stream.try_clone().unwrap());
                let mut request = String::new();
                loop {
                    let mut line = String::new();
                    if reader.read_line(&mut line).unwrap() == 0 || line == "\r\n" {
                        break;
                    }
                    request.push_str(&line);
                }
                handler(&request, &mut stream);
            }
        });
        format!("http://{addr}/model.gguf")
    }

    type Handler = Box<dyn FnOnce(&str, &mut std::net::TcpStream) + Send>;

    fn range_of(request: &str) -> u64 {
        request
            .lines()
            .find_map(|l| {
                l.to_ascii_lowercase()
                    .strip_prefix("range: bytes=")
                    .map(str::to_string)
            })
            .and_then(|v| v.trim_end_matches('-').trim().parse().ok())
            .unwrap_or(0)
    }

    fn body() -> Vec<u8> {
        (0..300_000u32).map(|i| (i % 251) as u8).collect()
    }

    #[test]
    fn drop_mid_body_resumes_with_range() {
        let data = body();
        let d1 = data.clone();
        let d2 = data.clone();
        let url = serve(vec![
            // First: promise everything, drop after 100 KB.
            Box::new(move |req, stream| {
                assert_eq!(range_of(req), 0);
                let head = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    d1.len()
                );
                stream.write_all(head.as_bytes()).unwrap();
                stream.write_all(&d1[..100_000]).unwrap();
            }),
            // Second: must resume exactly at 100_000.
            Box::new(move |req, stream| {
                let start = range_of(req);
                assert_eq!(start, 100_000);
                let head = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    start,
                    d2.len() - 1,
                    d2.len(),
                    d2.len() - start as usize
                );
                stream.write_all(head.as_bytes()).unwrap();
                stream.write_all(&d2[start as usize..]).unwrap();
            }),
        ]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        let outcome = download(
            &spec(dest.clone(), url, &data),
            &fast_options(),
            &AtomicBool::new(false),
            None,
        )
        .unwrap();
        assert_eq!(outcome.bytes, data.len() as u64);
        assert_eq!(std::fs::read(&dest).unwrap(), data);
    }

    #[test]
    fn unknown_plan_size_reports_server_total_and_resumes_short_body() {
        let data = body();
        let d1 = data.clone();
        let d2 = data.clone();
        let url = serve(vec![
            Box::new(move |_req, stream| {
                let head = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    d1.len()
                );
                stream.write_all(head.as_bytes()).unwrap();
                stream.write_all(&d1[..100_000]).unwrap();
            }),
            Box::new(move |req, stream| {
                let start = range_of(req);
                assert_eq!(start, 100_000);
                let head = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    start,
                    d2.len() - 1,
                    d2.len(),
                    d2.len() - start as usize
                );
                stream.write_all(head.as_bytes()).unwrap();
                stream.write_all(&d2[start as usize..]).unwrap();
            }),
        ]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        let totals = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
        let seen = totals.clone();
        let progress: ProgressCallback =
            std::sync::Arc::new(move |_done, total, _stage, _attempt| {
                seen.lock().unwrap().push(total);
                true
            });
        let mut plan = spec(dest.clone(), url, &data);
        plan.expected_size = None;
        plan.sha256 = None;
        let outcome = download(
            &plan,
            &fast_options(),
            &AtomicBool::new(false),
            Some(&progress),
        )
        .unwrap();
        assert_eq!(outcome.bytes, data.len() as u64);
        assert_eq!(std::fs::read(&dest).unwrap(), data);
        assert!(
            totals.lock().unwrap().contains(&(data.len() as u64)),
            "server-declared total must reach progress"
        );
    }

    #[test]
    fn range_ignored_restarts_from_zero() {
        let data = body();
        let d = data.clone();
        let url = serve(vec![Box::new(move |_req, stream| {
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                d.len()
            );
            stream.write_all(head.as_bytes()).unwrap();
            stream.write_all(&d).unwrap();
        })]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        std::fs::write(&dest, &data[..50_000]).unwrap();
        let outcome = download(
            &spec(dest.clone(), url, &data),
            &fast_options(),
            &AtomicBool::new(false),
            None,
        )
        .unwrap();
        assert_eq!(outcome.resumed_from, 50_000);
        assert_eq!(std::fs::read(&dest).unwrap(), data);
    }

    #[test]
    fn server_errors_retry_then_succeed() {
        let data = body();
        let d = data.clone();
        let url = serve(vec![
            Box::new(|_req, stream| {
                stream
                    .write_all(b"HTTP/1.1 503 Service Unavailable\r\nRetry-After: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    .unwrap();
            }),
            Box::new(move |_req, stream| {
                let head = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    d.len()
                );
                stream.write_all(head.as_bytes()).unwrap();
                stream.write_all(&d).unwrap();
            }),
        ]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        download(
            &spec(dest.clone(), url, &data),
            &fast_options(),
            &AtomicBool::new(false),
            None,
        )
        .unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), data);
    }

    #[test]
    fn hash_mismatch_deletes_and_reports() {
        let data = body();
        let d = data.clone();
        let url = serve(vec![Box::new(move |_req, stream| {
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                d.len()
            );
            stream.write_all(head.as_bytes()).unwrap();
            stream.write_all(&d).unwrap();
        })]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        let mut s = spec(dest.clone(), url, &data);
        s.sha256 = Some("00".repeat(32));
        match download(&s, &fast_options(), &AtomicBool::new(false), None) {
            Err(DownloadError::Hard {
                hash_mismatch: true,
                ..
            }) => {}
            other => panic!("expected hash mismatch, got {other:?}"),
        }
        assert!(!dest.exists());
    }

    #[test]
    fn dead_network_exhausts_and_keeps_partial() {
        // Nothing listens: every connect is refused.
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        drop(listener);
        let data = body();
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        std::fs::write(&dest, &data[..10_000]).unwrap();
        let mut opts = fast_options();
        opts.max_stalled_attempts = 3;
        match download(
            &spec(dest.clone(), format!("http://{addr}/m"), &data),
            &opts,
            &AtomicBool::new(false),
            None,
        ) {
            Err(DownloadError::Exhausted { .. }) => {}
            other => panic!("expected exhausted, got {other:?}"),
        }
        assert_eq!(file_len(&dest), 10_000);
    }

    #[test]
    fn cancel_keeps_partial() {
        let data = body();
        let d = data.clone();
        let url = serve(vec![Box::new(move |_req, stream| {
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                d.len()
            );
            stream.write_all(head.as_bytes()).unwrap();
            stream.write_all(&d[..10_000]).unwrap();
            std::thread::sleep(Duration::from_secs(2));
        })]);
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("m.gguf");
        let cancel = Arc::new(AtomicBool::new(false));
        let flag = cancel.clone();
        std::thread::spawn(move || {
            std::thread::sleep(Duration::from_millis(150));
            flag.store(true, Ordering::Relaxed);
        });
        match download(
            &spec(dest.clone(), url, &data),
            &fast_options(),
            &cancel,
            None,
        ) {
            Err(DownloadError::Cancelled) => {}
            other => panic!("expected cancelled, got {other:?}"),
        }
        assert!(file_len(&dest) <= 10_000);
    }
}
