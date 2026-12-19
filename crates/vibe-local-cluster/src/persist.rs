//! Crash-safe coordinator snapshots: gzipped JSON, version 4 semantics
//! (jobs/tasks/payloads/reclaimed sizes/artifacts/NodeUUID speed profiles).
//! The HTTP wire protocol is compost v0.7.0-compatible; the on-disk format
//! is Vibe Local's JSON+gzip equivalent of compost's gob snapshots (v3-era
//! fields load with zero-value defaults).

use std::collections::BTreeMap;
use std::io::{Read, Write};
use std::path::Path;

use serde::{Deserialize, Serialize};

use crate::proto::{Job, Task};

pub const SNAPSHOT_VERSION: u32 = 4;
const MIN_SUPPORTED: u32 = 3;
/// Cap on decompressed snapshot size: a corrupt/hostile state file must
/// not expand into unbounded memory on load.
pub const MAX_SNAPSHOT_BYTES: u64 = 64 << 20;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PresetSpeedSample {
    pub factor: f64,
    pub n: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LearnedSpeed {
    #[serde(default)]
    pub node_uuid: String,
    #[serde(default)]
    pub name: String,
    pub factor: f64,
    pub n: u32,
    #[serde(default)]
    pub preset_speeds: BTreeMap<String, PresetSpeedSample>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TaskRecord {
    pub task: Task,
    pub state: u8,
    pub attempts: u32,
    #[serde(default)]
    pub epoch: u64,
    #[serde(default)]
    pub pending_from: String,
    #[serde(default)]
    pub pending_from_uuid: String,
    #[serde(default)]
    pub pending_from_ip: String,
    #[serde(default)]
    pub replica_payload: Option<Vec<u8>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct JobRecord {
    pub job: Job,
    pub order: Vec<String>,
    #[serde(default)]
    pub payloads: BTreeMap<String, Vec<u8>>,
    #[serde(default)]
    pub payload_sizes: BTreeMap<String, usize>,
    #[serde(default)]
    pub reclaimed: bool,
    #[serde(default)]
    pub artifact: Option<Vec<u8>>,
    #[serde(default)]
    pub artifact_type: String,
    #[serde(default)]
    pub artifact_ext: String,
    pub tasks: Vec<TaskRecord>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Snapshot {
    pub version: u32,
    pub job_seq: u64,
    #[serde(default)]
    pub id_prefix: String,
    #[serde(default)]
    pub learned_speeds: Vec<LearnedSpeed>,
    pub jobs: Vec<JobRecord>,
}

pub fn save(path: &Path, snap: &Snapshot) -> anyhow::Result<()> {
    if let Some(parent) = path.parent()
        && !parent.as_os_str().is_empty()
    {
        std::fs::create_dir_all(parent)?;
    }
    let json = serde_json::to_vec(snap)?;
    let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
    encoder.write_all(&json)?;
    let compressed = encoder.finish()?;
    // Unique tmp name (pid + counter): concurrent saves — periodic
    // reaper save racing the final shutdown save, or two coordinators
    // pointed at one state file — must not interleave writes into the
    // same tmp file and rename a torn snapshot into place.
    static TMP_COUNTER: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let seq = TMP_COUNTER.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
    let tmp = path.with_extension(format!("tmp-{}-{seq}", std::process::id()));
    let write_tmp = || -> anyhow::Result<()> {
        let mut f = std::fs::File::create(&tmp)?;
        f.write_all(&compressed)?;
        // Flush to disk before the rename so a crash cannot leave the
        // renamed snapshot pointing at unwritten pages.
        f.sync_all()?;
        Ok(())
    };
    if let Err(e) = write_tmp().and_then(|()| std::fs::rename(&tmp, path).map_err(Into::into)) {
        let _ = std::fs::remove_file(&tmp);
        return Err(e);
    }
    Ok(())
}

pub fn load(path: &Path) -> anyhow::Result<Option<Snapshot>> {
    if !path.is_file() {
        return Ok(None);
    }
    let file = std::fs::File::open(path)?;
    let decoder = flate2::read::GzDecoder::new(file);
    let mut json = Vec::new();
    decoder
        .take(MAX_SNAPSHOT_BYTES + 1)
        .read_to_end(&mut json)?;
    if json.len() as u64 > MAX_SNAPSHOT_BYTES {
        anyhow::bail!("snapshot decompresses beyond {MAX_SNAPSHOT_BYTES} bytes — refusing to load");
    }
    let mut snap: Snapshot = serde_json::from_slice(&json)?;
    if snap.version < MIN_SUPPORTED || snap.version > SNAPSHOT_VERSION {
        anyhow::bail!(
            "snapshot version {} unsupported (need {}..={})",
            snap.version,
            MIN_SUPPORTED,
            SNAPSHOT_VERSION
        );
    }
    // job_seq must stay ahead of restored job ids (see Queue::restore,
    // which enforces the same invariant for in-memory snapshots).
    let max_restored_seq = snap
        .jobs
        .iter()
        .filter_map(|rec| {
            rec.job
                .id
                .rsplit_once('-')
                .and_then(|(_, suffix)| suffix.parse::<u64>().ok())
        })
        .max()
        .unwrap_or(0);
    snap.job_seq = snap.job_seq.max(max_restored_seq);
    Ok(Some(snap))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn snapshot_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("state.json.gz");
        let snap = Snapshot {
            version: SNAPSHOT_VERSION,
            job_seq: 7,
            id_prefix: "job".into(),
            learned_speeds: vec![LearnedSpeed {
                node_uuid: "uuid-1".into(),
                name: "pc".into(),
                factor: 1.5,
                n: 4,
                preset_speeds: BTreeMap::from([(
                    "primes".to_string(),
                    PresetSpeedSample { factor: 2.0, n: 3 },
                )]),
            }],
            jobs: vec![JobRecord {
                job: Job {
                    id: "job-1".into(),
                    kind: "primes".into(),
                    status: "done".into(),
                    ..Default::default()
                },
                order: vec!["t1".into()],
                payloads: BTreeMap::from([("t1".to_string(), b"42".to_vec())]),
                payload_sizes: BTreeMap::from([("t1".to_string(), 2usize)]),
                reclaimed: false,
                artifact: Some(b"primes below 100: 25\n".to_vec()),
                artifact_type: "text/plain".into(),
                artifact_ext: ".txt".into(),
                tasks: vec![TaskRecord {
                    task: Task {
                        id: "t1".into(),
                        job_id: "job-1".into(),
                        kind: "primes".into(),
                        ..Default::default()
                    },
                    state: 2,
                    attempts: 1,
                    epoch: 1,
                    pending_from: String::new(),
                    pending_from_uuid: String::new(),
                    pending_from_ip: String::new(),
                    replica_payload: None,
                }],
            }],
        };
        save(&path, &snap).unwrap();
        let loaded = load(&path).unwrap().unwrap();
        assert_eq!(loaded.job_seq, 7);
        assert_eq!(loaded.jobs[0].payloads["t1"], b"42");
        assert_eq!(loaded.learned_speeds[0].factor, 1.5);
        assert!(load(&dir.path().join("missing.gz")).unwrap().is_none());
    }

    #[test]
    fn v3_defaults_load() {
        // v3-era records lack epoch/uuid/artifact fields — zero defaults.
        let json = r#"{"version":3,"job_seq":2,"jobs":[{"job":{"id":"j","kind":"primes","status":"queued","created_at":"","width":0,"height":0,"max_iter":0,"cols":0,"rows":0,"tile_w":0,"tile_h":0,"tasks_total":1,"tasks_done":0},"order":["t"],"tasks":[{"task":{"id":"t","job_id":"j","kind":"primes"},"state":0,"attempts":0}]}]}"#;
        let snap: Snapshot = serde_json::from_str(json).unwrap();
        assert_eq!(snap.version, 3);
        assert_eq!(snap.jobs[0].tasks[0].epoch, 0);
        assert!(snap.jobs[0].artifact.is_none());
    }

    fn minimal_snap(job_seq: u64, job_id: &str) -> Snapshot {
        Snapshot {
            version: SNAPSHOT_VERSION,
            job_seq,
            id_prefix: "job".into(),
            learned_speeds: vec![],
            jobs: vec![JobRecord {
                job: Job {
                    id: job_id.into(),
                    kind: "primes".into(),
                    status: "done".into(),
                    ..Default::default()
                },
                order: vec![],
                payloads: BTreeMap::new(),
                payload_sizes: BTreeMap::new(),
                reclaimed: false,
                artifact: None,
                artifact_type: String::new(),
                artifact_ext: String::new(),
                tasks: vec![],
            }],
        }
    }

    #[test]
    fn save_leaves_no_tmp_and_load_bumps_job_seq() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("state.json.gz");
        // Counter lags the restored id: load must bump it past job-9.
        save(&path, &minimal_snap(2, "job-9")).unwrap();
        save(&path, &minimal_snap(2, "job-9")).unwrap();
        let loaded = load(&path).unwrap().unwrap();
        assert_eq!(loaded.job_seq, 9);
        // No tmp litter from either save.
        let names: Vec<String> = std::fs::read_dir(dir.path())
            .unwrap()
            .map(|e| e.unwrap().file_name().to_string_lossy().into_owned())
            .collect();
        assert_eq!(names, vec!["state.json.gz".to_string()]);
    }

    #[test]
    fn load_rejects_oversized_decompression() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("state.json.gz");
        // >64MiB of zeros compresses tiny but must trip the cap.
        let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        encoder
            .write_all(&vec![0u8; (MAX_SNAPSHOT_BYTES + 1) as usize])
            .unwrap();
        std::fs::write(&path, encoder.finish().unwrap()).unwrap();
        assert!(load(&path).is_err());
    }
}
