package com.vibelocal.app.ui.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.GridBleDevice
import com.vibelocal.app.core.GridBleTransport
import com.vibelocal.app.core.GridForegroundService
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
    /** User's first-choice node id for chat ("" = no preference). */
    val preferredNodeId: String = "",
    // Nearby (BLE) discovery + pairing.
    val bleDevices: List<GridBleDevice> = emptyList(),
    val bleScanning: Boolean = false,
    val bleAdvertising: Boolean = false,
    val bleError: String? = null,
    val bleSelectedAddress: String? = null,
    val blePairingCode: String? = null,
    val blePairedAddresses: Set<String> = emptySet(),
    // Chat on the grid (non-streaming llm_batch round trip).
    val chatPhase: GridChatPhase = GridChatPhase.IDLE,
    val chatJobId: String? = null,
    val chatAnswer: String? = null,
    val chatError: String? = null,
    // Transport measurement (BLE vs Wi-Fi), CSV log lines.
    val transportRunning: Boolean = false,
    val transportLog: String = "",
) {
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

    private val _state = MutableStateFlow(
        GridUiState(
            coordinator = container.prefs.gridCoordinator,
            key = container.prefs.gridKey,
            workers = container.prefs.gridWorkers,
            hubMode = container.prefs.gridHubMode,
            displayName = container.prefs.gridDisplayName,
            wifiApproved = container.prefs.gridWifiApproved,
            alwaysReady = container.prefs.gridAlwaysReady,
            preferredNodeId = container.prefs.gridPreferredNodeId,
        )
    )
    val state: StateFlow<GridUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    fun setCoordinator(url: String) {
        val normalized = normalizeCoordinator(url)
        container.prefs.gridCoordinator = normalized
        _state.update { it.copy(coordinator = normalized) }
    }



    fun setKey(key: String) {
        container.prefs.gridKey = key.trim()
        _state.update { it.copy(key = key.trim()) }
    }

    fun setWorkers(n: Int) {
        container.prefs.gridWorkers = n
        _state.update { it.copy(workers = n.coerceIn(1, 16)) }
    }

    fun toggleCapability(label: String) {
        _state.update {
            it.copy(
                capabilities = if (label in it.capabilities) it.capabilities - label else it.capabilities + label,
            )
        }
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

    fun setAlwaysReady(ready: Boolean) {
        container.prefs.gridAlwaysReady = ready
        _state.update { it.copy(alwaysReady = ready) }
    }

    /**
     * User priority: tap a device to make it the first choice
     * for chat (PC first, phone if the PC is off); tap it again
     * to clear the preference. Persisted across launches.
     */
    fun togglePreferredNode(nodeId: String) {
        val next = if (_state.value.preferredNodeId == nodeId) "" else nodeId
        container.prefs.gridPreferredNodeId = next
        _state.update { it.copy(preferredNodeId = next) }
    }

    // ---------------------------------------------------- nearby (BLE)

    private val ble: GridBleTransport by lazy { GridBleTransport(container.appContext) }

    fun bleHasPermissions(): Boolean = ble.hasPermissions()

    fun bleRequiredPermissions(): Array<String> = ble.requiredPermissions()

    fun blePermissionDenied() {
        _state.update { it.copy(bleError = "permission_denied", bleScanning = false) }
    }

    fun startBleScan() {
        if (_state.value.bleScanning) return
        _state.update { it.copy(bleError = null, bleDevices = emptyList()) }
        ble.startScan { device ->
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
        }.onFailure { e ->
            _state.update { it.copy(bleScanning = false, bleError = e.message ?: "Bluetooth scan failed") }
        }
    }

    fun stopBleScan() {
        ble.stopScan()
        _state.update { it.copy(bleScanning = false) }
    }

    fun setBleAdvertising(on: Boolean) {
        if (!on) {
            ble.stopAdvertising()
            _state.update { it.copy(bleAdvertising = false) }
            return
        }
        val name = _state.value.displayName.ifBlank { "Vibe device" }
        ble.startAdvertising(name)
            .onSuccess { _state.update { it.copy(bleAdvertising = true, bleError = null) } }
            .onFailure { e ->
                _state.update { it.copy(bleAdvertising = false, bleError = e.message ?: "Bluetooth advertising failed") }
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
        viewModelScope.launch {
            _state.update { it.copy(transportRunning = true, transportLog = "transport,bytes,ms,mbps,status,error\n") }
            fun log(line: String) = _state.update { it.copy(transportLog = it.transportLog + line + "\n") }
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
                for (size in sizes.dropLast(1)) {
                    log(measureBle(bleAddress, size))
                }
            } else {
                log("# ble skipped: select and pair a nearby device first")
            }
            log("# battery_end_pct=${batteryPct()}")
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
                val out = socket.getOutputStream()
                out.write(java.nio.ByteBuffer.allocate(8).putLong(size.toLong()).array())
                out.write(payload)
                out.flush()
                val reply = socket.getInputStream().bufferedReader().readLine()
                check(reply == "OK") { "unexpected reply: $reply" }
            }
            val ms = (System.nanoTime() - start) / 1e6
            "wifi,$size,${"%.1f".format(ms)},${"%.3f".format(size * 8 / 1e6 / (ms / 1000))},ok,"
        } catch (e: Exception) {
            val ms = (System.nanoTime() - start) / 1e6
            "wifi,$size,${"%.1f".format(ms)},0,failed,${e.message?.replace(',', ';')}"
        }
    }

    private suspend fun measureBle(address: String, size: Int): String {
        val payload = "a".repeat(size)
        val start = System.nanoTime()
        val result = suspendCancellableCoroutine<Result<String>> { cont ->
            ble.sendText(address, payload) { r -> if (cont.isActive) cont.resume(r) }
        }
        val ms = (System.nanoTime() - start) / 1e6
        return if (result.isSuccess) {
            "ble,$size,${"%.1f".format(ms)},${"%.3f".format(size * 8 / 1e6 / (ms / 1000))},ok,"
        } else {
            "ble,$size,${"%.1f".format(ms)},0,failed,${result.exceptionOrNull()?.message?.replace(',', ';')}"
        }
    }

    // ---------------------------------------------------- chat on grid

    private var chatJob: Job? = null

    /**
     * One prompt to the grid as a single llm_batch job
     * (required_capability=llm, meta priority_nodes=<preferred>
     * when the user picked a first-choice device), then poll
     * the job until done/failed (bounded ~4 minutes) and show
     * the artifact's answer. Non-streaming by design — the UI
     * labels it as such.
     */
    fun sendGridChat(prompt: String) {
        val text = prompt.trim()
        if (text.isEmpty() || _state.value.chatPhase == GridChatPhase.SUBMITTING ||
            _state.value.chatPhase == GridChatPhase.WAITING
        ) return
        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            _state.update {
                it.copy(chatPhase = GridChatPhase.SUBMITTING, chatAnswer = null, chatError = null, chatJobId = null)
            }
            val meta = JSONObject()
            val preferred = _state.value.preferredNodeId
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
                _state.update {
                    it.copy(
                        chatPhase = GridChatPhase.FAILED,
                        chatError = submitted.exceptionOrNull()?.message ?: "coordinator did not return a job id",
                    )
                }
                return@launch
            }
            _state.update { it.copy(chatPhase = GridChatPhase.WAITING, chatJobId = jobId) }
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
                        _state.update {
                            it.copy(
                                chatPhase = if (artifact.isSuccess) GridChatPhase.DONE else GridChatPhase.FAILED,
                                chatAnswer = artifact.getOrNull()?.let { raw -> stripLlmReport(raw) },
                                chatError = artifact.exceptionOrNull()?.message,
                            )
                        }
                        refresh(silent = true)
                        return@launch
                    }
                    "failed", "cancelled" -> {
                        _state.update {
                            it.copy(
                                chatPhase = GridChatPhase.FAILED,
                                chatError = jobError.ifEmpty { "job $jobState" },
                            )
                        }
                        refresh(silent = true)
                        return@launch
                    }
                }
            }
            _state.update { it.copy(chatPhase = GridChatPhase.TIMED_OUT) }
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
        )
    }

    fun refresh(silent: Boolean = false) {
        viewModelScope.launch {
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
        }
    }

    fun startAgent() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridAgentStart(_state.value.workers, _state.value.capabilities.toList())
                .onSuccess { data ->
                    GridForegroundService.start(container.appContext)
                    _state.update {
                        it.copy(agentRunning = true, agentNodeId = data.optString("node_id"), busy = false)
                    }
                    refresh()
                }
                .onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun stopAgent() {
        viewModelScope.launch {
            container.repository.gridAgentStop()
            _state.update { it.copy(agentRunning = false, agentNodeId = null) }
            if (!_state.value.coordinatorRunning) GridForegroundService.stop(container.appContext)
            refresh()
        }
    }

    fun startCoordinator(addr: String, protectArtifacts: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            container.repository.gridCoordinatorStart(addr, protectArtifacts)
                .onSuccess { data ->
                    GridForegroundService.start(container.appContext)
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
                .onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun stopCoordinator() {
        viewModelScope.launch {
            container.repository.gridCoordinatorStop()
            _state.update { it.copy(coordinatorRunning = false, coordinatorPort = null, coordinatorLanUrl = null) }
            if (!_state.value.agentRunning) GridForegroundService.stop(container.appContext)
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
        super.onCleared()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                GridViewModel(app.container)
            }
        }
    }
}