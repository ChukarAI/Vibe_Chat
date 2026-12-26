//! Placement scoring for Vibe Grid leasing.
//!
//! The scheduler's hard gates (`can_execute` + the job's
//! `required_capability` label check in `lease_batch`) decide *whether* a
//! node may take a task. This module scores *how well* a node fits a
//! capability-tagged task, so the lease scan prefers the best node instead
//! of the first eligible one. Scores are 0.0 (no opinion) unless the task
//! requires a capability this module knows how to place.
//!
//! SDT / ternary rule (spec): ternary LLMs prefer high-bandwidth CPU-LUT
//! or compatible NPU nodes when discrete VRAM is scarce, deliberately
//! freeing PC GPU VRAM for Vision / Image / TTS / Audio workloads. So a
//! CPU/NPU-only node scores above a VRAM-backed node for the same ternary
//! task, and free RAM breaks ties (large ternary weights + KV cache).

use crate::proto::{Caps, Node};

/// Score of this node for a task requiring `required_capability`
/// (`None` = the job stamps no capability). Higher is better; 0.0 means
/// "no opinion, keep existing queue order".
pub fn score_node_for_capability(caps: &Caps, required_capability: Option<&str>) -> f32 {
    match required_capability {
        Some("sdt") | Some("ternary") => score_ternary_node(caps),
        _ => 0.0,
    }
}

/// Whether this node can serve SDT work at all: it advertises the label
/// and its structured device caps back the claim (ternary LUT or NPU).
pub fn node_supports_sdt(caps: &Caps) -> bool {
    if !caps.capabilities.iter().any(|c| c == "sdt") {
        return false;
    }
    match &caps.device {
        Some(dev) => dev.supports_ternary_lut || dev.npu_backend.is_some(),
        None => false,
    }
}

/// Job-meta key carrying the user's preferred node ids for a job, as a
/// comma-separated list in preference order (e.g. `"n3,n1"`).
pub const META_PRIORITY_NODES: &str = "priority_nodes";

/// Parse a [`META_PRIORITY_NODES`] meta value: comma-separated node ids
/// in preference order, whitespace-trimmed, empties dropped, duplicates
/// removed keeping first occurrence.
pub fn parse_priority_nodes(value: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for part in value.split(',') {
        let id = part.trim();
        if !id.is_empty() && !out.iter().any(|seen| seen == id) {
            out.push(id.to_string());
        }
    }
    out
}

/// Whether this node can serve `task` (a model task label: "llm",
/// "vision", "stt", "tts", "image_gen", "embed_rag", ...): it owns a
/// model for the task, advertises the capability label, or — legacy
/// agents — reports a local LLM for "llm".
pub fn node_can_serve_task(caps: &Caps, task: &str) -> bool {
    caps.model_for_task(task).is_some()
        || caps.capabilities.iter().any(|c| c == task)
        || (task == "llm" && caps.has_local_llm)
}

/// Pick the node to run `task` on.
///
/// Only online, unpaused nodes that can serve the task are eligible
/// (a battery/thermal/user pause means the node must not be handed
/// work, however preferred or fast it is). The user's
/// priority list wins first — the earliest listed eligible node is
/// chosen, falling back down the list (and then to unlisted nodes) when
/// a preferred device is offline or cannot serve the task. Among
/// unlisted nodes, one with the model already loaded beats one that
/// would have to load it; then higher compute score; then smallest id
/// so every device resolves ties the same way.
pub fn choose_node_for_task<'a>(
    nodes: &'a [Node],
    task: &str,
    user_priority_node_ids: &[String],
) -> Option<&'a Node> {
    let eligible = |n: &Node| n.online && n.paused.is_empty() && node_can_serve_task(&n.caps, task);
    for preferred_id in user_priority_node_ids {
        if let Some(node) = nodes.iter().find(|n| &n.id == preferred_id && eligible(n)) {
            return Some(node);
        }
    }
    nodes.iter().filter(|n| eligible(n)).max_by(|a, b| {
        a.caps
            .has_loaded_model_for_task(task)
            .cmp(&b.caps.has_loaded_model_for_task(task))
            .then_with(|| a.caps.score.total_cmp(&b.caps.score))
            .then_with(|| b.id.cmp(&a.id))
    })
}

fn score_ternary_node(caps: &Caps) -> f32 {
    let Some(dev) = &caps.device else {
        // No structured caps (old agent): no opinion.
        return 0.0;
    };
    let mut score = 0.0f32;
    if dev.supports_ternary_lut {
        score += 100.0;
    }
    if dev.npu_backend.is_some() {
        score += 80.0;
    }
    // Prefer nodes with no discrete VRAM so PC GPU VRAM stays free for
    // vision / image / TTS work.
    if dev.available_vram_mb == 0 {
        score += 10.0;
    } else {
        score -= 10.0;
    }
    // More free RAM helps large ternary weights + KV; capped so RAM never
    // outweighs the LUT/NPU fit.
    score += (dev.available_ram_mb as f32 / 1024.0).min(16.0);
    score
}

#[cfg(test)]
mod tests {
    use super::*;
    use vibe_local_core::device::{CpuSimdCaps, DeviceCapabilities, NpuKind};

    fn caps_for(lut: bool, npu: Option<NpuKind>, ram_mb: u64, vram_mb: u64) -> Caps {
        Caps {
            cores: 8,
            mem_mb: ram_mb,
            score: 0.0,
            battery_pct: -1,
            on_battery: false,
            temp_c: -1.0,
            arch: "x86_64".to_string(),
            os: "windows".to_string(),
            version: "0.7.0".to_string(),
            has_local_llm: true,
            local_llm_models: vec![],
            capabilities: vec!["llm".to_string(), "sdt".to_string(), "ternary".to_string()],
            device: Some(DeviceCapabilities {
                cpu_simd: CpuSimdCaps {
                    avx2: lut,
                    avx512: false,
                    neon: false,
                    neon_dotprod: false,
                    neon_i8mm: false,
                },
                supports_ternary_lut: lut,
                supports_int8_activations: false,
                npu_backend: npu,
                available_ram_mb: ram_mb,
                available_vram_mb: vram_mb,
                is_mobile_battery: false,
                npu_diagnostics: vec![],
            }),
            loaded_models: vec![],
            ..Default::default()
        }
    }

    fn grid_node(
        id: &str,
        online: bool,
        score: f64,
        models: Vec<crate::proto::GridModelInfo>,
    ) -> Node {
        Node {
            id: id.into(),
            node_uuid: String::new(),
            name: id.into(),
            caps: Caps {
                score,
                models,
                ..Default::default()
            },
            joined_at: String::new(),
            last_seen: String::new(),
            online,
            rate: 0.0,
            running: 0,
            done: 0,
            failed: 0,
            speed_factor: 0.0,
            preset_speeds: std::collections::BTreeMap::new(),
            paused: String::new(),
            priority: 0,
            sleeping: false,
            logs: Vec::new(),
            pending_commands: 0,
        }
    }

    fn model(name: &str, task: &str, loaded: bool) -> crate::proto::GridModelInfo {
        crate::proto::GridModelInfo {
            name: name.into(),
            task: task.into(),
            loaded,
            always_ready: false,
        }
    }

    #[test]
    fn choose_node_prefers_loaded_model_then_score() {
        let nodes = vec![
            grid_node("pc", true, 9.0, vec![model("vision-big", "vision", false)]),
            grid_node(
                "phone",
                true,
                1.0,
                vec![model("vision-small", "vision", true)],
            ),
            grid_node("laptop", true, 5.0, vec![model("llm-7b", "llm", true)]),
        ];
        // Loaded beats faster-but-unloaded; laptop has no vision model.
        assert_eq!(
            choose_node_for_task(&nodes, "vision", &[]).unwrap().id,
            "phone"
        );
        assert_eq!(
            choose_node_for_task(&nodes, "llm", &[]).unwrap().id,
            "laptop"
        );
        // Nobody serves TTS.
        assert!(choose_node_for_task(&nodes, "tts", &[]).is_none());

        // Both loaded: higher score wins.
        let nodes = vec![
            grid_node("phone", true, 1.0, vec![model("v", "vision", true)]),
            grid_node("pc", true, 9.0, vec![model("v", "vision", true)]),
        ];
        assert_eq!(
            choose_node_for_task(&nodes, "vision", &[]).unwrap().id,
            "pc"
        );
    }

    #[test]
    fn choose_node_user_priority_with_offline_fallback() {
        let nodes = vec![
            grid_node("phone", true, 1.0, vec![model("stt", "stt", false)]),
            grid_node("pc", true, 9.0, vec![model("stt", "stt", true)]),
        ];
        // User prefers the phone for STT even though the PC has it
        // loaded and is faster: explicit priority wins.
        let priority = vec!["phone".to_string(), "pc".to_string()];
        assert_eq!(
            choose_node_for_task(&nodes, "stt", &priority).unwrap().id,
            "phone"
        );
        // Preferred device offline: fall back to the next priority...
        let mut nodes = nodes;
        nodes[0].online = false;
        assert_eq!(
            choose_node_for_task(&nodes, "stt", &priority).unwrap().id,
            "pc"
        );
        // ...and to unlisted eligible nodes when no priority is usable.
        let priority = vec!["gone".to_string(), "phone".to_string()];
        assert_eq!(
            choose_node_for_task(&nodes, "stt", &priority).unwrap().id,
            "pc"
        );
        // Preferred online but cannot serve the task: also falls back.
        nodes[0].online = true;
        nodes[0].caps.models.clear();
        let priority = vec!["phone".to_string()];
        assert_eq!(
            choose_node_for_task(&nodes, "stt", &priority).unwrap().id,
            "pc"
        );
    }

    #[test]
    fn choose_node_capability_label_and_legacy_llm() {
        // Capability label without a model list still counts.
        let mut labelled = grid_node("labelled", true, 1.0, vec![]);
        labelled.caps.capabilities = vec!["tts".into()];
        // Legacy compost agent: local LLM flag only.
        let mut legacy = grid_node("legacy", true, 2.0, vec![]);
        legacy.caps.has_local_llm = true;
        legacy.caps.loaded_models = vec!["qwen-7b".into()];
        // Plain compute node serves no model task.
        let plain = grid_node("plain", true, 9.0, vec![]);
        let nodes = vec![plain, legacy, labelled];
        assert_eq!(
            choose_node_for_task(&nodes, "tts", &[]).unwrap().id,
            "labelled"
        );
        assert_eq!(
            choose_node_for_task(&nodes, "llm", &[]).unwrap().id,
            "legacy"
        );
        assert!(choose_node_for_task(&nodes, "vision", &[]).is_none());
    }

    #[test]
    fn choose_node_skips_paused_nodes() {
        let mut phone = grid_node("phone", true, 9.0, vec![model("stt", "stt", true)]);
        phone.paused = "battery 20% (<30%, on battery)".into();
        let pc = grid_node("pc", true, 1.0, vec![model("stt", "stt", false)]);
        let nodes = vec![phone, pc];
        // Paused node loses despite priority, loaded model and score.
        let priority = vec!["phone".to_string()];
        assert_eq!(
            choose_node_for_task(&nodes, "stt", &priority).unwrap().id,
            "pc"
        );
        // All paused: nobody is chosen.
        let mut nodes = nodes;
        nodes[1].paused = "user pause".into();
        assert!(choose_node_for_task(&nodes, "stt", &[]).is_none());
    }

    #[test]
    fn parse_priority_nodes_trims_dedupes_and_drops_empties() {
        assert_eq!(
            parse_priority_nodes(" n3, n1 ,,n3, n2 "),
            vec!["n3".to_string(), "n1".to_string(), "n2".to_string()]
        );
        assert!(parse_priority_nodes("").is_empty());
        assert!(parse_priority_nodes(" , ,").is_empty());
    }

    #[test]
    fn sdt_task_prefers_cpu_only_node_over_vram_node() {
        // Spec example: 16GB RAM + 6GB VRAM Windows PC vs 8GB Android
        // phone (NEON LUT, no VRAM). The phone wins the SDT task so the
        // PC's VRAM stays free for vision work — even though the PC has
        // more RAM.
        let pc = caps_for(true, None, 16384, 6144);
        let phone = caps_for(true, None, 8192, 0);
        let pc_score = score_node_for_capability(&pc, Some("sdt"));
        let phone_score = score_node_for_capability(&phone, Some("sdt"));
        assert!(
            phone_score > pc_score,
            "phone {phone_score} vs PC {pc_score}"
        );
        // Both still beat a node with no ternary support at all.
        let mut no_lut = caps_for(false, None, 32768, 0);
        no_lut.capabilities.retain(|c| c != "sdt" && c != "ternary");
        assert!(score_node_for_capability(&no_lut, Some("sdt")) < pc_score);
    }

    #[test]
    fn npu_node_scores_above_unsupported_node_for_ternary() {
        // CPU LUT is the primary target (100) and NPU secondary (80):
        // both beat a node with neither, and LUT still outranks NPU.
        let cpu = caps_for(true, None, 8192, 0);
        let npu = caps_for(false, Some(NpuKind::QualcommQnn), 8192, 0);
        let plain = caps_for(false, None, 8192, 0);
        let npu_score = score_node_for_capability(&npu, Some("ternary"));
        assert!(npu_score > score_node_for_capability(&plain, Some("ternary")));
        assert!(
            score_node_for_capability(&cpu, Some("ternary")) > npu_score,
            "CPU LUT is the primary ternary target, NPU secondary"
        );
    }

    #[test]
    fn scorer_has_no_opinion_without_device_caps_or_other_caps() {
        let mut pc = caps_for(true, None, 16384, 6144);
        assert_eq!(score_node_for_capability(&pc, Some("vision")), 0.0);
        assert_eq!(score_node_for_capability(&pc, None), 0.0);
        pc.device = None;
        assert_eq!(score_node_for_capability(&pc, Some("sdt")), 0.0);
    }

    #[test]
    fn node_supports_sdt_needs_label_and_device() {
        let pc = caps_for(true, None, 16384, 6144);
        assert!(node_supports_sdt(&pc));
        let mut no_label = caps_for(true, None, 16384, 6144);
        no_label.capabilities.retain(|c| c != "sdt");
        assert!(!node_supports_sdt(&no_label));
        let mut no_device = caps_for(true, None, 16384, 6144);
        no_device.device = None;
        assert!(!node_supports_sdt(&no_device));
    }
}
