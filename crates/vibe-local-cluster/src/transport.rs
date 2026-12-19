//! Transport policy for Vibe Grid device-to-device payloads.
//!
//! Rules (product spec):
//! - BLE carries text / commands / wake signals and 1–2 photos without
//!   asking, while the payload stays under [`BLE_THRESHOLD_BYTES`].
//! - Photo batches, large files and film go over Wi-Fi only, and only
//!   when Wi-Fi was previously approved (pairing time) *and* the user
//!   permits this transfer.
//! - Low battery (< [`LOW_BATTERY_PCT`]%) raises the BLE threshold to
//!   [`BLE_THRESHOLD_LOW_BATTERY_BYTES`] — spinning up Wi-Fi costs more
//!   energy than a longer BLE transfer. Batch/film stay Wi-Fi-only even
//!   then; they are bulk by definition, not by size.
//! - Wi-Fi route preference: home network (mDNS) > Wi-Fi Direct >
//!   hotspot.
//! - Control actions (telling another device to *do* something) always
//!   need explicit user permission, whatever the size or transport.
//!
//! This module only decides; the BLE/Wi-Fi radios themselves live in the
//! platform layer (Android/PC), which feeds availability in and acts on
//! the decision.

/// Payloads strictly below this go over BLE without asking.
pub const BLE_THRESHOLD_BYTES: u64 = 1024 * 1024;
/// BLE threshold when the sending device is low on battery.
pub const BLE_THRESHOLD_LOW_BATTERY_BYTES: u64 = 4 * 1024 * 1024;
/// Battery percent below which the raised threshold applies.
pub const LOW_BATTERY_PCT: i32 = 20;

/// Transport labels advertised in `Caps::transports`.
pub const TRANSPORT_BLE: &str = "ble";
pub const TRANSPORT_WIFI: &str = "wifi";

/// What is being sent; class matters as much as size (a small photo
/// *batch* is still bulk, a control action is sensitive at any size).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum PayloadClass {
    Text,
    Command,
    Wake,
    /// 1–2 photos.
    Photo,
    /// Photo batch — Wi-Fi only regardless of total size.
    Batch,
    File,
    /// Film / video — Wi-Fi only regardless of size.
    Film,
    /// Asking another device to perform an action.
    Control,
}

impl PayloadClass {
    /// Classes that never ride BLE, even when small.
    fn wifi_only(self) -> bool {
        matches!(self, PayloadClass::Batch | PayloadClass::Film)
    }
}

/// A Wi-Fi path between the two devices, in preference order.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum WifiRoute {
    /// Both on the home network, found via mDNS.
    HomeMdns,
    WifiDirect,
    Hotspot,
}

impl WifiRoute {
    /// Preference order, best first.
    pub const PREFERENCE: [WifiRoute; 3] = [
        WifiRoute::HomeMdns,
        WifiRoute::WifiDirect,
        WifiRoute::Hotspot,
    ];

    pub fn as_str(&self) -> &'static str {
        match self {
            WifiRoute::HomeMdns => "home_mdns",
            WifiRoute::WifiDirect => "wifi_direct",
            WifiRoute::Hotspot => "hotspot",
        }
    }
}

/// Inputs to one transport decision.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TransportRequest {
    pub payload_bytes: u64,
    pub class: PayloadClass,
    /// Sending device battery percent; negative = unknown / mains.
    pub battery_pct: i32,
    /// Wi-Fi transfers with this peer were previously approved
    /// (e.g. `Caps::wifi_approved` from pairing).
    pub wifi_approved: bool,
    /// Wi-Fi routes currently reachable; order in the slice is ignored,
    /// [`WifiRoute::PREFERENCE`] decides.
    pub available_routes: Vec<WifiRoute>,
    /// User permitted Wi-Fi for this transfer.
    pub user_wifi_permission: bool,
    /// User permitted this control action (only consulted for
    /// [`PayloadClass::Control`]).
    pub user_control_permission: bool,
}

impl TransportRequest {
    pub fn new(payload_bytes: u64, class: PayloadClass) -> Self {
        TransportRequest {
            payload_bytes,
            class,
            battery_pct: -1,
            wifi_approved: false,
            available_routes: Vec::new(),
            user_wifi_permission: false,
            user_control_permission: false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransportDecision {
    Ble,
    Wifi(WifiRoute),
    /// Wi-Fi is required but not (yet) allowed/available: either it was
    /// never approved, the user has not permitted this transfer, or no
    /// route is reachable — the permission flow is where the user
    /// approves and a route gets established, so all three surface the
    /// same way to the caller.
    NeedsWifiPermission,
    /// Control action without explicit user permission.
    NeedsControlPermission,
}

/// BLE size threshold for a battery level. Unknown/mains (-1) uses the
/// normal threshold; only a known low battery raises it.
pub fn ble_threshold_bytes(battery_pct: i32) -> u64 {
    if (0..LOW_BATTERY_PCT).contains(&battery_pct) {
        BLE_THRESHOLD_LOW_BATTERY_BYTES
    } else {
        BLE_THRESHOLD_BYTES
    }
}

/// Decide how one payload travels. See module docs for the rules.
pub fn choose_transport(req: &TransportRequest) -> TransportDecision {
    // Control is gated on permission first, at any size: a 10-byte
    // "unlock / run this" must never slip through as ordinary BLE text.
    if req.class == PayloadClass::Control && !req.user_control_permission {
        return TransportDecision::NeedsControlPermission;
    }
    if !req.class.wifi_only() && req.payload_bytes < ble_threshold_bytes(req.battery_pct) {
        return TransportDecision::Ble;
    }
    // Wi-Fi path: previously approved AND permitted for this transfer.
    if !req.wifi_approved || !req.user_wifi_permission {
        return TransportDecision::NeedsWifiPermission;
    }
    for route in WifiRoute::PREFERENCE {
        if req.available_routes.contains(&route) {
            return TransportDecision::Wifi(route);
        }
    }
    TransportDecision::NeedsWifiPermission
}

#[cfg(test)]
mod tests {
    use super::*;

    fn wifi_ready(payload_bytes: u64, class: PayloadClass) -> TransportRequest {
        TransportRequest {
            wifi_approved: true,
            user_wifi_permission: true,
            available_routes: vec![WifiRoute::HomeMdns],
            ..TransportRequest::new(payload_bytes, class)
        }
    }

    #[test]
    fn small_text_command_wake_photo_go_ble_without_asking() {
        for class in [
            PayloadClass::Text,
            PayloadClass::Command,
            PayloadClass::Wake,
            PayloadClass::Photo,
            PayloadClass::File,
        ] {
            let req = TransportRequest::new(BLE_THRESHOLD_BYTES - 1, class);
            assert_eq!(choose_transport(&req), TransportDecision::Ble, "{class:?}");
        }
    }

    #[test]
    fn at_threshold_needs_wifi_approval_and_permission() {
        // Exactly 1 MiB is no longer "under ~1 MB".
        let req = TransportRequest::new(BLE_THRESHOLD_BYTES, PayloadClass::Photo);
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
        // Previously approved but no per-transfer permission: still ask.
        let mut req = req.clone();
        req.wifi_approved = true;
        req.available_routes = vec![WifiRoute::HomeMdns];
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
        // Permission now but never previously approved: still ask (the
        // prompt is what records the approval).
        let mut req = TransportRequest::new(BLE_THRESHOLD_BYTES, PayloadClass::Photo);
        req.user_wifi_permission = true;
        req.available_routes = vec![WifiRoute::HomeMdns];
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
        // Both: Wi-Fi.
        let req = wifi_ready(BLE_THRESHOLD_BYTES, PayloadClass::Photo);
        assert_eq!(
            choose_transport(&req),
            TransportDecision::Wifi(WifiRoute::HomeMdns)
        );
    }

    #[test]
    fn batch_and_film_are_wifi_only_even_when_small() {
        for class in [PayloadClass::Batch, PayloadClass::Film] {
            let req = TransportRequest::new(1024, class);
            assert_eq!(
                choose_transport(&req),
                TransportDecision::NeedsWifiPermission,
                "{class:?}"
            );
            let req = wifi_ready(1024, class);
            assert_eq!(
                choose_transport(&req),
                TransportDecision::Wifi(WifiRoute::HomeMdns),
                "{class:?}"
            );
        }
    }

    #[test]
    fn low_battery_raises_ble_threshold() {
        assert_eq!(ble_threshold_bytes(-1), BLE_THRESHOLD_BYTES);
        assert_eq!(ble_threshold_bytes(LOW_BATTERY_PCT), BLE_THRESHOLD_BYTES);
        assert_eq!(
            ble_threshold_bytes(LOW_BATTERY_PCT - 1),
            BLE_THRESHOLD_LOW_BATTERY_BYTES
        );
        assert_eq!(ble_threshold_bytes(0), BLE_THRESHOLD_LOW_BATTERY_BYTES);

        // 2 MiB photo: Wi-Fi normally, BLE at 15% battery.
        let mut req = TransportRequest::new(2 * 1024 * 1024, PayloadClass::Photo);
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
        req.battery_pct = 15;
        assert_eq!(choose_transport(&req), TransportDecision::Ble);
        // ...but the raised threshold still has a ceiling.
        req.payload_bytes = BLE_THRESHOLD_LOW_BATTERY_BYTES;
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
        // Batch stays Wi-Fi-only even on low battery.
        let mut batch = TransportRequest::new(1024, PayloadClass::Batch);
        batch.battery_pct = 5;
        assert_eq!(
            choose_transport(&batch),
            TransportDecision::NeedsWifiPermission
        );
    }

    #[test]
    fn wifi_route_preference_home_then_direct_then_hotspot() {
        let mut req = wifi_ready(8 * 1024 * 1024, PayloadClass::File);
        // Input order must not matter.
        req.available_routes = vec![
            WifiRoute::Hotspot,
            WifiRoute::WifiDirect,
            WifiRoute::HomeMdns,
        ];
        assert_eq!(
            choose_transport(&req),
            TransportDecision::Wifi(WifiRoute::HomeMdns)
        );
        req.available_routes = vec![WifiRoute::Hotspot, WifiRoute::WifiDirect];
        assert_eq!(
            choose_transport(&req),
            TransportDecision::Wifi(WifiRoute::WifiDirect)
        );
        req.available_routes = vec![WifiRoute::Hotspot];
        assert_eq!(
            choose_transport(&req),
            TransportDecision::Wifi(WifiRoute::Hotspot)
        );
        // Approved + permitted but no route reachable: surface the
        // permission/setup flow rather than silently using BLE for bulk.
        req.available_routes = Vec::new();
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsWifiPermission
        );
    }

    #[test]
    fn control_always_needs_permission() {
        // Tiny control payload, Wi-Fi fully approved: still gated.
        let mut req = wifi_ready(16, PayloadClass::Control);
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsControlPermission
        );
        // With permission, small control rides BLE like a command.
        req.user_control_permission = true;
        assert_eq!(choose_transport(&req), TransportDecision::Ble);
        // Wi-Fi permission alone does not substitute for control permission.
        let mut req = TransportRequest::new(16, PayloadClass::Control);
        req.wifi_approved = true;
        req.user_wifi_permission = true;
        assert_eq!(
            choose_transport(&req),
            TransportDecision::NeedsControlPermission
        );
    }
}
