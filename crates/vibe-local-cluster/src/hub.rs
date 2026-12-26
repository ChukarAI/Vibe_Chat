//! Hub election for Vibe Grid.
//!
//! One device is the hub — the controlling node with the full UI — but
//! the role is transferable, never a single point of failure: any
//! online hub-capable device can take over. Election is deterministic
//! (user-set `hub_priority`, then compute score, then node id) so every
//! device looking at the same node list picks the same hub without a
//! vote. A healthy current hub is kept even if a higher-priority device
//! appears later; transfer happens when the current hub goes offline,
//! disappears, or stops being hub-capable — not on every fluctuation.

use crate::proto::Node;

/// Best hub candidate among `nodes`: online and hub-capable, highest
/// `hub_priority`, then highest compute score, then smallest node id
/// (so ties resolve identically on every device, in any list order).
pub fn elect_hub(nodes: &[Node]) -> Option<&Node> {
    nodes
        .iter()
        .filter(|n| n.online && n.caps.hub_capable)
        .max_by(|a, b| {
            a.caps
                .hub_priority
                .cmp(&b.caps.hub_priority)
                .then_with(|| a.caps.score.total_cmp(&b.caps.score))
                // max_by picks the "greatest"; invert id so the
                // smallest id wins the tie.
                .then_with(|| b.id.cmp(&a.id))
        })
}

/// Resolve who the hub is now, given who it was.
///
/// Keeps `current_hub_id` while that node is present, online and
/// hub-capable (stability over optimality); otherwise transfers to the
/// elected candidate. `None` only when no online hub-capable node
/// exists at all.
pub fn resolve_hub<'a>(nodes: &'a [Node], current_hub_id: Option<&str>) -> Option<&'a Node> {
    if let Some(current) = current_hub_id
        && let Some(node) = nodes
            .iter()
            .find(|n| n.id == current && n.online && n.caps.hub_capable)
    {
        return Some(node);
    }
    elect_hub(nodes)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::proto::{Caps, DeviceKind};
    use std::collections::BTreeMap;

    fn node(id: &str, online: bool, hub_capable: bool, hub_priority: i32, score: f64) -> Node {
        Node {
            id: id.into(),
            node_uuid: String::new(),
            name: id.into(),
            caps: Caps {
                score,
                device_kind: DeviceKind::Pc,
                hub_capable,
                hub_priority,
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
            preset_speeds: BTreeMap::new(),
            paused: String::new(),
            priority: 0,
            sleeping: false,
            logs: Vec::new(),
            pending_commands: 0,
        }
    }

    #[test]
    fn priority_beats_score_and_score_breaks_priority_ties() {
        let nodes = vec![
            node("fast-pc", true, true, 0, 9.0),
            node("phone", true, true, 5, 1.0),
        ];
        // User priority wins over raw speed.
        assert_eq!(elect_hub(&nodes).unwrap().id, "phone");

        let nodes = vec![
            node("slow", true, true, 1, 1.0),
            node("fast", true, true, 1, 4.0),
        ];
        assert_eq!(elect_hub(&nodes).unwrap().id, "fast");
    }

    #[test]
    fn offline_and_incapable_nodes_are_not_elected() {
        let nodes = vec![
            node("offline-phone", false, true, 10, 5.0),
            node("sensor", true, false, 10, 5.0),
            node("pc", true, true, 0, 1.0),
        ];
        assert_eq!(elect_hub(&nodes).unwrap().id, "pc");
        assert!(elect_hub(&nodes[..2]).is_none());
        assert!(elect_hub(&[]).is_none());
    }

    #[test]
    fn ties_resolve_by_id_regardless_of_order() {
        let a = node("a-node", true, true, 0, 2.0);
        let b = node("b-node", true, true, 0, 2.0);
        assert_eq!(elect_hub(&[a.clone(), b.clone()]).unwrap().id, "a-node");
        assert_eq!(elect_hub(&[b, a]).unwrap().id, "a-node");
    }

    #[test]
    fn healthy_current_hub_is_kept() {
        let nodes = vec![
            node("phone", true, true, 0, 1.0),
            node("pc", true, true, 9, 9.0),
        ];
        // The PC outranks the phone, but the phone hub is healthy:
        // no transfer, no flapping.
        assert_eq!(resolve_hub(&nodes, Some("phone")).unwrap().id, "phone");
        // No current hub: elect.
        assert_eq!(resolve_hub(&nodes, None).unwrap().id, "pc");
    }

    #[test]
    fn hub_transfers_when_current_goes_offline_or_vanishes() {
        let mut nodes = vec![
            node("phone", true, true, 5, 1.0),
            node("pc", true, true, 0, 9.0),
        ];
        assert_eq!(resolve_hub(&nodes, Some("phone")).unwrap().id, "phone");
        // Phone drops offline: PC takes over.
        nodes[0].online = false;
        assert_eq!(resolve_hub(&nodes, Some("phone")).unwrap().id, "pc");
        // Phone gone entirely: same transfer.
        nodes.remove(0);
        assert_eq!(resolve_hub(&nodes, Some("phone")).unwrap().id, "pc");
        // Current hub stops being hub-capable: transfer too.
        nodes[0].caps.hub_capable = false;
        assert!(resolve_hub(&nodes, Some("pc")).is_none());
    }
}
