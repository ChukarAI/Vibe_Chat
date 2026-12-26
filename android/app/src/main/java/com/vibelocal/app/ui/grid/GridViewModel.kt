package com.vibelocal.app.ui.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.GridBleDevice
import com.vibelocal.app.core.GridBleTransport
import com.vibelocal.app.core.GridApiProvider
import com.vibelocal.app.core.GridForegroundService
import com.vibelocal.app.core.formatGridApiProviders
import com.vibelocal.app.core.normalizeGridCapability
import com.vibelocal.app.core.parseGridApiProviders
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import org.json.JSONObject

/** One expert shard of the fleet MoE plan. */
data class GridShard(
    val shardId: String,
    val expertStart: Int,
    val expertEnd: Int,
    val nodeId: String,
    val nodeName: String,
    val sizeMb: Double,
    val role: String,
    val heat: Double,
    val status: String,
)

data class GridPlan(
    val modelId: String,
    val routedExperts: Int,
    val expertsPerToken: Int,
    val backboneNode: String,
    val estDecodeTps: Double,
    val estSpeedup: Double,
    val wifiRttMs: Double,
    val quant: String,
    val context: Int,
    val shards: List<GridShard>,
    val draftNodes: List<String>,
    val warnings: List<String>,
) {
    companion object {
        fun fromJson(o: JSONObject): GridPlan {
            val shards = mutableListOf<GridShard>()
            val arr = o.optJSONArray("shards")
            if (arr != null) for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                shards.add(
                    GridShard(
                        shardId = s.optString("shard_id"),
                        expertStart = s.optInt("expert_start"),
                        expertEnd = s.optInt("expert_end"),
                        nodeId = s.optString("node_id"),
                        nodeName = s.optString("node_name"),
                        sizeMb = s.optDouble("size_mb", 0.0),
                        role = s.optString("role"),
                        heat = s.optDouble("heat", 0.0),
                        status = s.optString("status"),
                    )
                )
            }
            val drafts = mutableListOf<String>()
            val da = o.optJSONArray("draft_nodes")
            if (da != null) for (i in 0 until da.length()) drafts.add(da.optString(i))
            val warnings = mutableListOf<String>()
            val wa = o.optJSONArray("warnings")
            if (wa != null) for (i in 0 until wa.length()) warnings.add(wa.optString(i))
            return GridPlan(
                modelId = o.optString("model_id"),
                routedExperts = o.optInt("routed_experts", 64),
                expertsPerToken = o.optInt("experts_per_token", 8),
                backboneNode = o.optString("backbone_node"),
                estDecodeTps = o.optDouble("est_decode_tps", 0.0),
                estSpeedup = o.optDouble("est_speedup_vs_single_node", 0.0),
                wifiRttMs = o.optDouble("wifi_rtt_ms", 0.0),
                quant = o.optString("quant"),
                context = o.optInt("context", 4096),
                shards = shards,
                draftNodes = drafts,
                warnings = warnings,
            )
        }
    }
}

/** One model a device offers, by task. [loaded] = resident now;
 * otherwise it loads on demand, one at a time. [alwaysReady] is
 * the owner's opt-in to keep it resident despite battery/RAM. */
data class GridModelInfo(
    val name: String,
    val task: String,
    val loaded: Boolean,
    val alwaysReady: Boolean,
)

data class GridNode(
    val id: String,
    val name: String,
    val os: String,
    val arch: String,
    val cores: Int,
    val memMb: Long,
    val batteryPct: Int,
    val onBattery: Boolean,
    val tempC: Double,
    val hasLlm: Boolean,
    val online: Boolean,
    val paused: String,
    val speedFactor: Double,
    val done: Long,
    val failed: Long,
    // Device-list fields (hub/node spec). All optional on the
    // wire: older nodes send none of them and still show.
    /** phone | pc | laptop | server | sensor ("" = unknown). */
    val deviceKind: String = "",
    /** Owner-chosen name; falls back to [name], then [id]. */
    val displayName: String = "",
    /** Roles this device can serve: llm, vision, stt, … */
    val capabilities: List<String> = emptyList(),
    /** Models on this device, each with its task. */
    val models: List<GridModelInfo> = emptyList(),
    /** True when this device can take the hub role. */
    val hubCapable: Boolean = false,
    /** Stable node UUID across coordinator restarts ("" on old
     * nodes); [id] is the coordinator's ephemeral "n3"-style id. */
    val uuid: String = "",
    val priority: Int = 0,
    val sleeping: Boolean = false,
    val logs: List<String> = emptyList(),
    val pendingCommands: Int = 0,
    val running: Int = 0,
    val lastSeen: String = "",
) {
    val label: String get() = displayName.ifEmpty { name.ifEmpty { id } }
}

/** Chat-on-grid lifecycle; the screen maps these to strings. */
enum class GridChatPhase { IDLE, SUBMITTING, WAITING, DONE, FAILED, TIMED_OUT }

data class GridJob(
    val id: String,
    val kind: String,
    val status: String,
    val tasksDone: Int,
    val tasksTotal: Int,
    val etaSeconds: Long,
    val waiting: String,
    val error: String,
    val replicate: Boolean,
)

/** One Grid chat prompt and its job's state. */
data class GridChatEntry(
    val id: Long,
    val prompt: String,
    val phase: GridChatPhase = GridChatPhase.SUBMITTING,
    val jobId: String? = null,
    val answer: String? = null,
    val error: String? = null,
)

data class GridUiState(
    val coordinator: String = "",
    val key: String = "",
    val workers: Int = 2,
    /** Explicit capability labels to advertise; empty = auto-detect. */
    val capabilities: Set<String> = emptySet(),
    /** Coordinator base URLs found by the last LAN discovery run. */
    val discoveredUrls: List<String> = emptyList(),
    val discovering: Boolean = false,
    /** Set after a discovery run that found nobody. */
    val discoverNote: String? = null,
    val agentRunning: Boolean = false,
    val agentNodeId: String? = null,
    val coordinatorRunning: Boolean = false,
    val coordinatorPort: Int? = null,
    val nodes: List<GridNode> = emptyList(),
    val jobs: List<GridJob> = emptyList(),
    val plan: GridPlan? = null,
    val planModel: String = MOE_MODELS[0],
    val planContext: Int = 4096,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val submitStatus: String? = null,
    val artifactJobId: String? = null,
    val artifactText: String? = null,
    val coordinatorLanUrl: String? = null,
    // Grid setup (hub/node spec), persisted in AppPrefs.
    /** True = this device is the hub (full UI); false = node. */
    val hubMode: Boolean = true,
    val displayName: String = "",
    /** Standing approval for large Wi-Fi transfers. */
    val wifiApproved: Boolean = false,
    /** Opt-in: keep models resident instead of load-on-request. */
    val alwaysReady: Boolean = false,
    /** User's first-choice node for chat, by stable node UUID
     * ("" = no preference). Older builds stored the ephemeral
     * node id here; [isPreferredNode] still matches that while
     * the id is current. */
    val preferredNodeUuid: String = "",
    // Nearby (BLE) discovery + pairing.
    val bleDevices: List<GridBleDevice> = emptyList(),
    val bleScanning: Boolean = false,
    val bleAdvertising: Boolean = false,
    val bleError: String? = null,
    val bleSelectedAddress: String? = null,
    val blePairingCode: String? = null,
    val blePairedAddresses: Set<String> = emptySet(),
    // Chat on the grid (non-streaming llm_batch round trips).
    // Any number run at once: the remote device shares its
    // speed between them, the phone imposes no slot cap.
    val chatEntries: List<GridChatEntry> = emptyList(),
    /** User-added API providers (external fallback for the
     * chat model's grid_run; local devices always run first).
     * Keys ride in these objects but are never displayed. */
    val apiProviders: List<GridApiProvider> = emptyList(),
    // Transport measurement (BLE vs Wi-Fi), CSV log lines.
    val nodeCommandStatus: String? = null,
    val alwaysOn: Boolean = false,
    val batteryExempt: Boolean = false,
    val transportRunning: Boolean = false,
    val transportLog: String = "",
) {
    /** True when [node] is the user's first choice, by UUID or
     * by a legacy stored ephemeral id. */
    fun isPreferredNode(node: GridNode): Boolean =
        preferredNodeUuid.isNotEmpty() &&
            (preferredNodeUuid == node.uuid || preferredNodeUuid == node.id)

    /** The preferred node as currently listed, if present. */
    val preferredNode: GridNode? get() = nodes.firstOrNull { isPreferredNode(it) }

    companion object {
        /** Capability labels the worker can advertise (Wave 4 Task 2). */
        val CAPABILITY_OPTIONS = listOf("llm", "vision", "embed_rag")

        val MOE_MODELS = listOf(
            "OLMoE-1B-7B-0924-Instruct",
            "Granite-3.1-3B-A800M-Instruct",
            "Qwen1.5-MoE-A2.7B-Chat",
            "DeepSeek-V2-Lite-16B",
        )
    }
}

fun normalizeCoordinator(url: String): String {
    val u = url.trim().trimEnd('/')
    return if (u.isEmpty() || u.contains("://")) u else "http://$u"
}

class GridViewModel(private val container: AppContainer) : ViewModel() {

    private val ble: GridBleTransport by lazy { GridBleTransport(container.appContext) }

    private val _state = MutableStateFlow(
        GridUiState(
            coordinator = container.prefs.gridCoordinator,
            key = container.prefs.gridKey,
            workers = container.prefs.gridWorkers,
            capabilities = container.prefs.gridCapabilities
                .filter { it in GridUiState.CAPABILITY_OPTIONS }
                .toSet(),
            hubMode = container.prefs.gridHubMode,
            displayName = container.prefs.gridDisplayName,
            wifiApproved = container.prefs.gridWifiApproved,
            alwaysReady = container.prefs.gridAlwaysReady,
            preferredNodeUuid = container.prefs.gridPreferredNodeId,
            blePairedAddresses = ble.listPaired(),
            alwaysOn = container.prefs.gridAlwaysOn,
            apiProviders = parseGridApiProviders(
                container.prefs.gridApiProviders,
            ),
        )
    )
    val state: StateFlow<GridUiState> = _state.asStateFlow()

    init {
        // Async BLE failures (scan/advertise start rejected after
        // the synchronous call succeeded): flip the UI state off
        // and surface the error instead of spinning forever.
        ble.onAsyncError = { message ->
            if (message.contains("advertising")) {
                _state.update { it.copy(bleAdvertising = false, bleError = message) }
            } else {
                scanJob?.cancel()
                scanJob = null
                pruneBleDevices()
                _state.update { it.copy(bleScanning = false, bleError = message) }
            }
        }
        // Scanning is a foreground activity: stop it when the app
        // is backgrounded, even if this tab stays composed.
        viewModelScope.launch {
            container.appForeground.collect { foreground ->
                if (!foreground && _state.value.bleScanning) stopBleScan()
            }
        }
    }

    private var pollJob: Job? = null

    /**
     * Add one API provider. Returns false (nothing stored)
     * when a required field is blank or no capability label is
     * recognised — the form says so instead of storing a
     * provider grid_run could never route to.
     */
    fun addApiProvider(
        name: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        capabilitiesCsv: String,
    ): Boolean {
        val capabilities = capabilitiesCsv.split(',')
            .mapNotNull { normalizeGridCapability(it) }
            .toSet()
        val url = baseUrl.trim().trimEnd('/')
        if (name.isBlank() || url.isBlank() || model.isBlank() ||
            capabilities.isEmpty() ||
            !(url.startsWith("https://") || url.startsWith("http://"))
        ) {
            return false
        }
        val next = _state.value.apiProviders + GridApiProvider(
            name = name.trim(),
            baseUrl = url,
            apiKey = apiKey.trim(),
            model = model.trim(),
            capabilities = capabilities,
        )
        container.prefs.gridApiProviders = formatGridApiProviders(next)
        _state.update { it.copy(apiProviders = next) }
        return true
    }

    fun removeApiProvider(provider: GridApiProvider) {
        val next = _state.value.apiProviders - provider
        container.prefs.gridApiProviders = formatGridApiProviders(next)
        _state.update { it.copy(apiProviders = next) }
    }

    fun setCoordinator(url: String) {
        val normalized = normalizeCoordinator(url)
        container.prefs.gridCoordinator = normalized
        _state.update { it.copy(coordinator = normalized) }
    }



    fun setKey(key: String) {
        container.prefs.gridKey = key.trim()
        _state.update { it.copy(key = key.trim()) }
    }

    /**
     * Typing drafts: persisted (normalized/trimmed) so actions
     * that read prefs — start worker/coordinator, refresh — see
     * what the user typed, but state is left alone so the text
     * field never fights normalization mid-keystroke. Blur or
     * Connect commits via [setCoordinator]/[setKey].
     */
    fun setCoordinatorDraft(url: String) {
        container.prefs.gridCoordinator = normalizeCoordinator(url)
    }

    fun setKeyDraft(key: String) {
        container.prefs.gridKey = key.trim()
    }

    fun setWorkers(n: Int) {
        container.prefs.gridWorkers = n
        _state.update { it.copy(workers = n.coerceIn(1, 16)) }
    }

    fun toggleCapability(label: String) {
        val next = if (label in _state.value.capabilities) {
            _state.value.capabilities - label
        } else {
            _state.value.capabilities + label
        }
        container.prefs.gridCapabilities = next
        _state.update { it.copy(capabilities = next) }
    }

    // ---------------------------------------------------- grid setup

    fun setHubMode(hub: Boolean) {
        container.prefs.gridHubMode = hub
        _state.update { it.copy(hubMode = hub) }
    }

    fun setDisplayName(name: String) {
        container.prefs.gridDisplayName = name
        _state.update { it.copy(displayName = name) }
    }

    fun setWifiApproved(approved: Boolean) {
        container.prefs.gridWifiApproved = approved
        _state.update { it.copy(wifiApproved = approved) }
    }

    fun setAlwaysOn(on: Boolean) {
        container.prefs.gridAlwaysOn = on
        _state.update {
            it.copy(
                alwaysOn = on,
                batteryExempt = com.vibelocal.app.core.GridAlwaysOnReceiver
                    .batteryExempt(container.appContext),
            )
        }
        if (on) {
            runCatching { GridForegroundService.start(container.appContext) }
            com.vibelocal.app.core.GridAlwaysOnReceiver.scheduleWatchdog(container.appContext)
        } else {
            com.vibelocal.app.core.GridAlwaysOnReceiver.cancelWatchdog(container.appContext)
            stopForegroundServiceIfIdle()
        }
    }

    fun wifiTile() {
        viewModelScope.launch(Dispatchers.IO) {
            val service = com.vibelocal.app.data.PhoneControlService.instance
            val result = service?.wifiTile(null)
                ?: "Phone Use accessibility service is not running."
            _state.update { it.copy(nodeCommandStatus = result) }
        }
    }

    fun refreshBatteryExempt() {
        _state.update {
            it.copy(batteryExempt = com.vibelocal.app.core.GridAlwaysOnReceiver
                .batteryExempt(container.appContext))
        }
    }

    fun setAlwaysReady(ready: Boolean) {
        container.prefs.gridAlwaysReady = ready
        _state.update { it.copy(alwaysReady = ready) }
    }

    /**
     * User priority: tap a device to make it the first choice
     * for chat (PC first, phone if the PC is off); tap it again
     * to clear the preference. Persisted by stable node UUID
     * (falling back to the ephemeral id for old nodes without
     * one) so the preference survives coordinator restarts that
     * renumber nodes; resolved back to the current id at submit.
     */
    fun togglePreferredNode(node: GridNode) {
        val key = node.uuid.ifEmpty { node.id }
        if (key.isEmpty()) return
        val next = if (_state.value.isPreferredNode(node)) "" else key
        container.prefs.gridPreferredNodeId = next
        _state.update { it.copy(preferredNodeUuid = next) }
    }

    // ---------------------------------------------------- nearby (BLE)

    // Per-action permission sets: scanning must not demand the
    // advertise permission and vice versa.
    fun bleHasScanPermissions(): Boolean = ble.hasScanPermissions()

    fun bleScanPermissions(): Array<String> = ble.scanPermissions().toTypedArray()

    fun bleHasAdvertisePermissions(): Boolean = ble.hasAdvertisePermissions()

    fun bleAdvertisePermissions(): Array<String> =
        ble.advertisePermissions().toTypedArray()

    fun blePermissionDenied(action: String = "") {
        _state.update {
            it.copy(
                bleError = "permission_denied",
                bleScanning = if (action == "scan") false else it.bleScanning,
                bleAdvertising = if (action == "advertise") false else it.bleAdvertising,
            )
        }
    }

    /** Last-seen timestamps (elapsed ms) per BLE address, for expiry. */
    private val bleSightings = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var scanJob: Job? = null

    /** Drop devices not seen for [BLE_SIGHTING_EXPIRY_MS]. */
    private fun pruneBleDevices() {
        val cutoff = android.os.SystemClock.elapsedRealtime() - BLE_SIGHTING_EXPIRY_MS
        val expired = bleSightings.filterValues { it < cutoff }.keys
        if (expired.isEmpty()) return
        expired.forEach { bleSightings.remove(it) }
        _state.update { s ->
            s.copy(bleDevices = s.bleDevices.filterNot { it.address in expired })
        }
    }

    fun startBleScan() {
        if (_state.value.bleScanning) return
        bleSightings.clear()
        _state.update { it.copy(bleError = null, bleDevices = emptyList()) }
        ble.startScan { device ->
            bleSightings[device.address] = android.os.SystemClock.elapsedRealtime()
            _state.update { s ->
                val known = s.bleDevices.filterNot { it.address == device.address }
                s.copy(
                    bleDevices = known + device,
                    blePairedAddresses = s.blePairedAddresses +
                        listOfNotNull(device.address.takeIf { ble.isPaired(it) }),
                )
            }
        }.onSuccess {
            _state.update { it.copy(bleScanning = true) }
            // Expire stale sightings while scanning and auto-stop
            // after the timeout: an unbounded scan drains battery
            // and keeps long-gone devices on screen.
            scanJob?.cancel()
            scanJob = viewModelScope.launch {
                var elapsed = 0L
                while (isActive && elapsed < BLE_SCAN_TIMEOUT_MS) {
                    delay(BLE_PRUNE_TICK_MS)
                    elapsed += BLE_PRUNE_TICK_MS
                    pruneBleDevices()
                }
                if (isActive && _state.value.bleScanning) stopBleScan()
            }
        }.onFailure { e ->
            _state.update {
                it.copy(
                    bleScanning = false,
                    bleError = e.message ?: container.appContext
                        .getString(R.string.grid_ble_scan_failed),
                )
            }
        }
    }

    fun stopBleScan() {
        scanJob?.cancel()
        scanJob = null
        ble.stopScan()
        // Keep the just-seen snapshot (pairing may be in
        // progress) but drop anything already stale; the next
        // scan starts from an empty list.
        pruneBleDevices()
        _state.update { it.copy(bleScanning = false) }
    }

    fun setBleAdvertising(on: Boolean) {
        if (!on) {
            ble.stopAdvertising()
            _state.update { it.copy(bleAdvertising = false) }
            return
        }
        val name = _state.value.displayName.ifBlank {
            container.appContext.getString(R.string.grid_ble_default_device_name)
        }
        ble.startAdvertising(name)
            .onSuccess { _state.update { it.copy(bleAdvertising = true, bleError = null) } }
            .onFailure { e ->
                _state.update {
                    it.copy(
                        bleAdvertising = false,
                        bleError = e.message ?: container.appContext
                            .getString(R.string.grid_ble_advertising_failed),
                    )
                }
            }
    }

    /** Tap a nearby device: show the confirmation code that must
     * match the code on that device before pairing. */
    fun selectBleDevice(device: com.vibelocal.app.core.GridBleDevice) {
        val code = device.deviceId?.let { ble.pairingCodeForDevice(it) }
            ?: ble.pairingCodeFor(device.address)
        _state.update {
            it.copy(bleSelectedAddress = device.address, blePairingCode = code)
        }
    }

    fun ownBlePairingCode(): String = ble.ownPairingCode()

    fun confirmBlePairing(address: String) {
        ble.markPaired(address)
        _state.update { it.copy(blePairedAddresses = it.blePairedAddresses + address) }
    }

    // ---------------------------------------------------- transport test

    private var transportJob: Job? = null

    /**
     * Measures BLE vs Wi-Fi transfer time to the PC companion
     * (tools/grid-transport-measure/pc_companion.py) at payload
     * sizes that decide the routing threshold: text, a typical
     * 1024px image, the ~700 KB crossover, and the 1 MiB BLE cap.
     * Wi-Fi needs the PC IP; BLE needs a selected paired device.
     * Log lines are CSV: transport,bytes,ms,mbps,status,error
     * plus battery start/end so energy claims stay honest.
     */
    fun runTransportTest(pcHost: String) {
        if (_state.value.transportRunning) return
        val bleAddress = _state.value.bleSelectedAddress
            ?.takeIf { it in _state.value.blePairedAddresses }
        transportJob = viewModelScope.launch {
            val self = coroutineContext[Job]
            // A cancelled run must not write into a later run's
            // log or clear its running flag (a blocked socket read
            // can outlive cancellation until its timeout).
            fun log(line: String) {
                if (transportJob === self && isActive) {
                    _state.update { it.copy(transportLog = it.transportLog + line + "\n") }
                }
            }
            _state.update { it.copy(transportRunning = true, transportLog = "transport,bytes,ms,mbps,status,error\n") }
            try {
                log("# battery_start_pct=${batteryPct()}")
                val sizes = listOf(2_048, 204_800, 716_800, 1_048_576)
                if (pcHost.isNotBlank()) {
                    for (size in sizes) repeat(3) {
                        log(measureWifi(pcHost.trim(), size))
                    }
                } else {
                    log("# wifi skipped: no PC IP entered")
                }
                if (bleAddress != null) {
                    // Includes the 1 MiB leg: exactly at the BLE
                    // cap (GridBle.MAX_BLE_BYTES), which sendText
                    // accepts.
                    for (size in sizes) {
                        log(measureBle(bleAddress, size))
                    }
                } else {
                    log("# ble skipped: select and pair a nearby device first")
                }
                log("# battery_end_pct=${batteryPct()}")
            } finally {
                if (transportJob === self) {
                    transportJob = null
                    _state.update { it.copy(transportRunning = false) }
                }
            }
        }
    }

    /** Cancel a running transport test (tab hidden / VM cleared). */
    private fun cancelTransportTest() {
        transportJob?.cancel()
        transportJob = null
        if (_state.value.transportRunning) {
            _state.update { it.copy(transportRunning = false) }
        }
    }

    private fun batteryPct(): Int = try {
        val bm = container.appContext.getSystemService(android.os.BatteryManager::class.java)
        bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    } catch (e: Exception) { -1 }

    private suspend fun measureWifi(host: String, size: Int): String = withContext(Dispatchers.IO) {
        val payload = ByteArray(size) { (it % 251).toByte() }
        val start = System.nanoTime()
        try {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress(host, 20133), 5_000)
                // Bound the reply read: a peer that accepts and
                // then stalls must not hang the test forever
                // (coroutine cancellation cannot interrupt it).
                socket.soTimeout = 30_000
                val out = socket.getOutputStream()
                out.write(java.nio.ByteBuffer.allocate(8).putLong(size.toLong()).array())
                out.write(payload)
                out.flush()
                val reply = socket.getInputStream().bufferedReader().readLine()
                check(reply == "OK") { "unexpected reply: $reply" }
            }
            val ms = (System.nanoTime() - start) / 1e6
            "wifi,$size,${"%.1f".format(java.util.Locale.US, ms)},${"%.3f".format(java.util.Locale.US, size * 8 / 1e6 / (ms / 1000))},ok,"
        } catch (e: Exception) {
            val ms = (System.nanoTime() - start) / 1e6
            "wifi,$size,${"%.1f".format(java.util.Locale.US, ms)},0,failed,${e.message?.replace(',', ';')}"
        }
    }

    private suspend fun measureBle(address: String, size: Int): String {
        val payload = "a".repeat(size)
        val start = System.nanoTime()
        val result = suspendCancellableCoroutine<Result<String>> { cont ->
            ble.sendText(address, payload) { r -> if (cont.isActive) cont.resume(r) }
        }
        val ms = (System.nanoTime() - start) / 1e6
        val reply = result.getOrNull()
        // A delivered-but-unhandled message answers "ERROR: ..."
        // (or anything not containing OK): that is a failure,
        // not a successful transfer.
        return if (reply != null && reply.contains("OK") && !reply.startsWith("ERROR")) {
            "ble,$size,${"%.1f".format(java.util.Locale.US, ms)},${"%.3f".format(java.util.Locale.US, size * 8 / 1e6 / (ms / 1000))},ok,"
        } else {
            val why = result.exceptionOrNull()?.message
                ?: "unexpected reply: ${reply?.take(80)}"
            "ble,$size,${"%.1f".format(java.util.Locale.US, ms)},0,failed,${why.replace(',', ';')}"
        }
    }

    // ---------------------------------------------------- chat on grid

    private var chatEntrySeq = 0L

    private fun updateChatEntry(
        id: Long,
        transform: (GridChatEntry) -> GridChatEntry,
    ) {
        _state.update { state ->
            state.copy(
                chatEntries = state.chatEntries.map {
                    if (it.id == id) transform(it) else it
                },
            )
        }
    }

    /**
     * One prompt to the grid as a single llm_batch job
     * (required_capability=llm, meta priority_nodes=<preferred>
     * when the user picked a first-choice device), then poll
     * the job until done/failed (bounded ~4 minutes) and show
     * the artifact's answer. Non-streaming by design — the UI
     * labels it as such. Any number of these run at once: ten
     * chats against a fast PC model all progress together on
     * the remote device, each reply landing whole when its
     * job finishes; the local phone slot limit never applies
     * here.
     */
    fun sendGridChat(prompt: String) {
        val text = prompt.trim()
        if (text.isEmpty()) return
        val entryId = ++chatEntrySeq
        _state.update {
            it.copy(
                chatEntries = it.chatEntries +
                    GridChatEntry(id = entryId, prompt = text),
            )
        }
        viewModelScope.launch {
            val meta = JSONObject()
            // Stored preference is the stable UUID; the
            // coordinator matches priority_nodes against its
            // ephemeral node ids, so resolve against the current
            // fleet list. Preferred device not listed (offline /
            // not yet refreshed): omit and let the coordinator
            // choose rather than pinning a stale id.
            val preferred = _state.value.preferredNode?.id.orEmpty()
            if (preferred.isNotBlank()) meta.put("priority_nodes", preferred)
            val body = JSONObject()
                .put("kind", "llm_batch")
                .put("params", JSONObject())
                .put("meta", meta)
                .put("replicate", false)
                .put("priority", 5)
                .put("required_capability", "llm")
                .put(
                    "input",
                    android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP),
                )
            val submitted = container.repository.gridSubmitJob(body)
            val jobId = submitted.getOrNull()?.optJSONObject("job")?.optString("id").orEmpty()
            if (submitted.isFailure || jobId.isEmpty()) {
                updateChatEntry(entryId) {
                    it.copy(
                        phase = GridChatPhase.FAILED,
                        error = submitted.exceptionOrNull()?.message
                            ?: container.appContext
                                .getString(R.string.grid_coordinator_no_job_id),
                    )
                }
                return@launch
            }
            updateChatEntry(entryId) {
                it.copy(phase = GridChatPhase.WAITING, jobId = jobId)
            }
            refresh(silent = true)
            // Bounded poll: 120 × 2 s. The regular fleet poll keeps
            // the Jobs card honest meanwhile.
            repeat(120) {
                delay(2000)
                val status = container.repository.gridStatus().getOrNull()
                val jobs = status?.optJSONObject("state")?.optJSONArray("jobs")
                var jobState: String? = null
                var jobError = ""
                if (jobs != null) for (i in 0 until jobs.length()) {
                    val j = jobs.optJSONObject(i) ?: continue
                    if (j.optString("id") == jobId) {
                        jobState = j.optString("status")
                        jobError = j.optString("error")
                    }
                }
                when (jobState) {
                    "done" -> {
                        val artifact = container.repository.gridJobArtifact(jobId)
                        updateChatEntry(entryId) {
                            it.copy(
                                phase = if (artifact.isSuccess) {
                                    GridChatPhase.DONE
                                } else {
                                    GridChatPhase.FAILED
                                },
                                answer = artifact.getOrNull()
                                    ?.let { raw -> stripLlmReport(raw) },
                                error = artifact.exceptionOrNull()?.message,
                            )
                        }
                        refresh(silent = true)
                        return@launch
                    }
                    "failed", "cancelled" -> {
                        updateChatEntry(entryId) {
                            it.copy(
                                phase = GridChatPhase.FAILED,
                                error = jobError.ifEmpty { "job $jobState" },
                            )
                        }
                        refresh(silent = true)
                        return@launch
                    }
                }
            }
            updateChatEntry(entryId) {
                it.copy(phase = GridChatPhase.TIMED_OUT)
            }
        }
    }

    /**
     * The llm_batch artifact is a markdown report (header stats,
     * then per-prompt Prompt/Response sections). For a single
     * chat prompt, show just the response; anything unexpected
     * falls back to the raw text.
     */
    private fun stripLlmReport(raw: String): String {
        val marker = "**Response:**"
        val start = raw.indexOf(marker)
        if (start < 0) return raw.trim().take(20000)
        val rest = raw.substring(start + marker.length)
        val end = rest.indexOf("\n---")
        return (if (end >= 0) rest.substring(0, end) else rest).trim().take(20000)
    }


    /** Send one hub control command to a node (load/unload/sleep/...). */
    fun nodeCommand(node: GridNode, kind: String, model: String = "", url: String = "",
                    capabilities: List<String> = emptyList(), priority: Int = 0) {
        viewModelScope.launch {
            val body = JSONObject().put("kind", kind)
            if (model.isNotBlank()) body.put("model", model)
            if (url.isNotBlank()) body.put("url", url)
            if (capabilities.isNotEmpty()) {
                body.put("capabilities", org.json.JSONArray(capabilities))
            }
            if (kind == "set_priority") body.put("priority", priority)
            container.repository.gridNodeCommand(node.id, body)
                .onSuccess {
                    _state.update { it.copy(nodeCommandStatus = "queued:$kind:${node.label}", error = null) }
                    refresh(silent = true)
                }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    /** Small pinned test job for one node (wordcount, priority_nodes). */
    fun nodeTestTask(node: GridNode) {
        viewModelScope.launch {
            val body = JSONObject()
                .put("kind", "wordcount")
                .put("params", JSONObject())
                .put("meta", JSONObject().put("priority_nodes", node.id))
                .put("priority", 5)
                .put("input", android.util.Base64.encodeToString(
                    "vibe grid node test".toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP))
            container.repository.gridSubmitJob(body)
                .onSuccess {
                    _state.update { it.copy(nodeCommandStatus = "test:${node.label}") }
                    refresh(silent = true)
                }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    /** BLE wake/command: small command over BLE, Wi-Fi for large. */
    fun bleNodeCommand(address: String, kind: String) {
        ble.sendText(address, JSONObject().put("grid_command", kind).toString()) { result ->
            _state.update {
                it.copy(
                    nodeCommandStatus = if (result.isSuccess) "ble:$kind" else null,
                    bleError = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    /** UDP-broadcast for LAN coordinators (VIBE_GRID_DISCOVER_V1, :20132). */
    fun discoverCoordinators() {
        viewModelScope.launch {
            _state.update { it.copy(discovering = true, discoverNote = null) }
            container.repository.gridDiscover()
                .onSuccess { urls ->
                    _state.update {
                        it.copy(
                            discovering = false,
                            discoveredUrls = urls,
                            discoverNote = if (urls.isEmpty()) "none" else null,
                        )
                    }
                    if (urls.size == 1) {
                        setCoordinator(urls[0])
                        refresh()
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(discovering = false, error = e.message) }
                }
        }
    }

    fun setPlanModel(model: String) = _state.update { it.copy(planModel = model) }

    fun setPlanContext(ctx: Int) = _state.update { it.copy(planContext = ctx.coerceIn(512, 131072)) }

    /** Called when the tab becomes visible: start polling fleet state. */
    fun onVisible() {
        refresh()
        if (pollJob == null) {
            pollJob = viewModelScope.launch {
                while (isActive) {
                    delay(5000)
                    // Backgrounded: sleep on the flow, refresh
                    // immediately on return.
                    container.appForeground.first { it }
                    if (isActive) refresh(silent = true)
                }
            }
        }
    }

    fun onHidden() {
        pollJob?.cancel()
        pollJob = null
        cancelTransportTest()
        // Scanning is a foreground activity; advertising (if the
        // user turned it on) keeps running so a hub can find us.
        if (_state.value.bleScanning) stopBleScan()
    }

    /**
     * Tolerant node parsing: every device-list field is optional
     * and may sit in `caps` or at node level. Older nodes (no
     * device_kind / display_name / capabilities / models /
     * hub_capable) still parse and show with what they send —
     * `loaded_models` (plain names) stands in for `models`.
     */
    private fun parseNode(n: JSONObject): GridNode {
        val c = n.optJSONObject("caps") ?: JSONObject()
        fun str(key: String): String = c.optString(key).ifEmpty { n.optString(key) }
        fun bool(key: String): Boolean = c.optBoolean(key) || n.optBoolean(key)
        fun stringList(key: String): List<String> {
            val arr = c.optJSONArray(key) ?: n.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotEmpty() } }
        }
        val models = mutableListOf<GridModelInfo>()
        val ma = c.optJSONArray("models") ?: n.optJSONArray("models")
        if (ma != null) for (i in 0 until ma.length()) {
            val m = ma.optJSONObject(i) ?: continue
            val name = m.optString("name")
            if (name.isEmpty()) continue
            models.add(
                GridModelInfo(
                    name = name,
                    task = m.optString("task"),
                    loaded = m.optBoolean("loaded"),
                    alwaysReady = m.optBoolean("always_ready"),
                )
            )
        }
        if (models.isEmpty()) {
            // Legacy shape: resident model names only, task unknown.
            stringList("loaded_models").forEach { name ->
                models.add(GridModelInfo(name = name, task = "", loaded = true, alwaysReady = false))
            }
        }
        return GridNode(
            id = n.optString("id"),
            name = n.optString("name"),
            os = c.optString("os"),
            arch = c.optString("arch"),
            cores = c.optInt("cores"),
            memMb = c.optLong("mem_mb"),
            batteryPct = c.optInt("battery_pct", -1),
            onBattery = c.optBoolean("on_battery"),
            tempC = c.optDouble("temp_c", -1.0),
            hasLlm = c.optBoolean("has_local_llm"),
            online = n.optBoolean("online"),
            paused = n.optString("paused"),
            speedFactor = n.optDouble("speed_factor", 0.0),
            done = n.optLong("done"),
            failed = n.optLong("failed"),
            deviceKind = str("device_kind"),
            displayName = str("display_name"),
            capabilities = stringList("capabilities"),
            models = models,
            hubCapable = bool("hub_capable"),
            uuid = n.optString("node_uuid"),
            priority = n.optInt("priority", 0),
            sleeping = n.optBoolean("sleeping"),
            logs = stringList("logs"),
            pendingCommands = n.optInt("pending_commands", 0),
            running = n.optInt("running", 0),
            lastSeen = n.optString("last_seen"),
        )
    }

    private val refreshInFlight = AtomicBoolean(false)
    private val refreshPending = AtomicBoolean(false)

    fun refresh(silent: Boolean = false) {
        // Single in-flight: the 5 s poll, chat polling and user
        // taps must not stack overlapping status requests (their
        // completions could also land out of order). A dropped
        // non-silent refresh queues one rerun so a user tap still
        // surfaces its result/error.
        if (!refreshInFlight.compareAndSet(false, true)) {
            if (!silent) refreshPending.set(true)
            return
        }
        viewModelScope.launch {
            try {
            if (!silent) _state.update { it.copy(busy = true) }
            container.repository.gridStatus()
                .onSuccess { data ->
                    val st = data.optJSONObject("state") ?: JSONObject()
                    val nodes = mutableListOf<GridNode>()
                    val na = st.optJSONArray("nodes")
                    if (na != null) for (i in 0 until na.length()) {
                        val n = na.optJSONObject(i) ?: continue
                        nodes.add(parseNode(n))
                    }
                    val jobs = mutableListOf<GridJob>()
                    val ja = st.optJSONArray("jobs")
                    if (ja != null) for (i in 0 until ja.length()) {
                        val j = ja.getJSONObject(i)
                        jobs.add(
                            GridJob(
                                id = j.optString("id"),
                                kind = j.optString("kind"),
                                status = j.optString("status"),
                                tasksDone = j.optInt("tasks_done"),
                                tasksTotal = j.optInt("tasks_total"),
                                etaSeconds = j.optLong("eta_seconds"),
                                waiting = j.optString("waiting"),
                                error = j.optString("error"),
                                replicate = j.optBoolean("replicate"),
                            )
                        )
                    }
                    _state.update {
                        it.copy(nodes = nodes, jobs = jobs, connected = true, busy = if (silent) it.busy else false, error = null)
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(connected = false, busy = if (silent) it.busy else false, error = if (silent) it.error else e.message)
                    }
                }
            } finally {
                refreshInFlight.set(false)
                if (refreshPending.getAndSet(false)) refresh(silent = false)
            }
        }
    }

    /**
     * Start the foreground service synchronously on the user's
     * tap, while the app is definitely in the foreground.
     * Starting it later from an async completion risks
     * ForegroundServiceStartNotAllowedException (an
     * IllegalStateException) if the user backgrounded the app
     * meanwhile — and that crash used to escape the callback.
     * Returns false (error surfaced) when it cannot start.
     */
    private fun startForegroundService(): Boolean = try {
        GridForegroundService.start(container.appContext)
        true
    } catch (e: Exception) {
        _state.update {
            it.copy(
                busy = false,
                error = container.appContext.getString(
                    R.string.grid_fgs_start_failed, e.message ?: "?",
                ),
            )
        }
        false
    }

    /** Stop the FGS unless the other role still needs it. */
    private fun stopForegroundServiceIfIdle() {
        val s = _state.value
        if (!s.agentRunning && !s.coordinatorRunning) {
            GridForegroundService.stop(container.appContext)
        }
    }

    fun startAgent() {
        if (_state.value.agentRunning || _state.value.busy) return
        if (!startForegroundService()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridAgentStart(_state.value.workers, _state.value.capabilities.toList())
                .onSuccess { data ->
                    _state.update {
                        it.copy(agentRunning = true, agentNodeId = data.optString("node_id"), busy = false)
                    }
                    refresh()
                }
                .onFailure { e ->
                    _state.update { it.copy(busy = false, error = e.message) }
                    stopForegroundServiceIfIdle()
                }
        }
    }

    fun stopAgent() {
        if (!_state.value.agentRunning || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridAgentStop()
                .onSuccess {
                    _state.update { it.copy(agentRunning = false, agentNodeId = null, busy = false) }
                    stopForegroundServiceIfIdle()
                    refresh()
                }
                .onFailure { e ->
                    // Still running: keep the state (and the Stop
                    // button) honest and surface why.
                    _state.update {
                        it.copy(
                            busy = false,
                            error = e.message ?: container.appContext
                                .getString(R.string.grid_worker_stop_failed),
                        )
                    }
                }
        }
    }

    /**
     * A coordinator on a non-loopback address with an empty
     * fleet key would be open to the whole LAN (the native side
     * refuses that combination). Generate a random key, persist
     * it and show it in state so the user can copy it to the
     * other devices. A typed-but-uncommitted key lives in prefs
     * (draft), so check there, not just state.
     */
    private fun ensureFleetKey() {
        val existing = container.prefs.gridKey
        if (existing.isNotBlank()) {
            if (_state.value.key != existing) {
                _state.update { it.copy(key = existing) }
            }
            return
        }
        val bytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        setKey(bytes.joinToString("") { "%02x".format(java.util.Locale.US, it.toInt() and 0xFF) })
    }

    fun startCoordinator(addr: String, protectArtifacts: Boolean) {
        if (_state.value.coordinatorRunning || _state.value.busy) return
        ensureFleetKey()
        if (!startForegroundService()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridCoordinatorStart(addr, protectArtifacts)
                .onSuccess { data ->
                    val port = data.optInt("port")
                    setCoordinator("http://127.0.0.1:$port")
                    _state.update {
                        it.copy(
                            coordinatorRunning = true, coordinatorPort = port, busy = false,
                            coordinatorLanUrl = lanIp()?.let { ip -> "http://$ip:$port" },
                        )
                    }
                    refresh()
                }
                .onFailure { e ->
                    _state.update { it.copy(busy = false, error = e.message) }
                    stopForegroundServiceIfIdle()
                }
        }
    }

    fun stopCoordinator() {
        if (!_state.value.coordinatorRunning || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridCoordinatorStop()
                .onSuccess {
                    _state.update {
                        it.copy(
                            coordinatorRunning = false, coordinatorPort = null,
                            coordinatorLanUrl = null, busy = false,
                        )
                    }
                    stopForegroundServiceIfIdle()
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            busy = false,
                            error = e.message ?: container.appContext
                                .getString(R.string.grid_coordinator_stop_failed),
                        )
                    }
                }
        }
    }

    private fun lanIp(): String? = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) { null }

    fun fetchArtifact(jobId: String) {
        viewModelScope.launch {
            container.repository.gridJobArtifact(jobId)
                .onSuccess { text ->
                    _state.update { it.copy(artifactJobId = jobId, artifactText = text.take(20000)) }
                }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    fun planMoe() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            val s = _state.value
            container.repository.gridPlanMoe(s.planModel, s.planContext)
                .onSuccess { data ->
                    _state.update { it.copy(plan = GridPlan.fromJson(data), busy = false) }
                }
                .onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun submitJob(kind: String, paramsText: String, input: String, verify: Boolean, replicate: Boolean, priority: Int) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, submitStatus = null, error = null) }
            try {
                val params = JSONObject()
                val meta = JSONObject()
                for (pair in paramsText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                    val eq = pair.indexOf('=')
                    require(eq > 0) { "param must be KEY=value: $pair" }
                    val k = pair.substring(0, eq)
                    val v = pair.substring(eq + 1)
                    if (k in listOf("mode", "model", "format", "model_id", "quant", "gguf_path", "prompt")) {
                        meta.put(k, v)
                    } else {
                        params.put(k, v.toDouble())
                    }
                }
                if (kind == "llm_batch" && verify) meta.put("mode", "verify")
                val requiredCap = when (kind) {
                    "llm_batch" -> "llm"
                    "vision_batch" -> "vision"
                    "embed_batch" -> "embed_rag"
                    else -> null
                }
                val body = JSONObject()
                    .put("kind", kind)
                    .put("params", params)
                    .put("meta", meta)
                    .put("replicate", replicate)
                    .put("priority", priority.coerceIn(0, 10))
                if (requiredCap != null) body.put("required_capability", requiredCap)
                if (kind in listOf("wordcount", "llm_batch", "vision_batch", "embed_batch")) {
                    require(input.isNotBlank()) { "$kind requires input text" }
                    body.put("input", android.util.Base64.encodeToString(input.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP))
                }
                container.repository.gridSubmitJob(body)
                    .onSuccess { resp ->
                        val job = resp.optJSONObject("job")
                        _state.update { it.copy(busy = false, submitStatus = "Submitted ${job?.optString("id") ?: ""}") }
                        refresh()
                    }
                    .onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message) }
            }
        }
    }

    fun cancelJob(jobId: String) {
        viewModelScope.launch {
            container.repository.gridCancelJob(jobId)
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
            refresh()
        }
    }

    override fun onCleared() {
        onHidden()
        // Advertising + GATT server may outlive tab-hidden (a hub
        // can still find us), but not the ViewModel: nothing
        // would ever stop them after this.
        ble.stopAdvertising()
        _state.update { it.copy(bleAdvertising = false) }
        super.onCleared()
    }

    companion object {
        /** Auto-stop BLE scanning after this long. */
        private const val BLE_SCAN_TIMEOUT_MS = 60_000L

        /** Nearby devices unseen for this long expire from the list. */
        private const val BLE_SIGHTING_EXPIRY_MS = 30_000L
        private const val BLE_PRUNE_TICK_MS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                GridViewModel(app.container)
            }
        }
    }
}