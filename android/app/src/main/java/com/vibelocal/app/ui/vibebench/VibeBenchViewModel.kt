package com.vibelocal.app.ui.vibebench

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.BenchmarkConditions
import com.vibelocal.app.core.BenchmarkConfig
import com.vibelocal.app.core.BenchmarkModelIdentity
import com.vibelocal.app.core.BenchmarkResults
import com.vibelocal.app.core.BenchmarkBackend
import com.vibelocal.app.core.BenchmarkBackendOption
import com.vibelocal.app.core.BenchmarkTier
import com.vibelocal.app.core.benchmarkBackendOptions
import com.vibelocal.app.core.benchmarkQuant
import com.vibelocal.app.core.isBitNetModel
import com.vibelocal.app.core.defaultBenchmarkBackend
import com.vibelocal.app.core.detectNpuLabel
import com.vibelocal.app.core.parseModelDisplayName
import com.vibelocal.app.core.DeviceBenchmarkPayload
import com.vibelocal.app.core.DeviceIdentity
import com.vibelocal.app.core.DeviceScore
import com.vibelocal.app.core.DeviceSpeedStat
import com.vibelocal.app.core.HardwareInfo
import com.vibelocal.app.core.QueuedSubmission
import com.vibelocal.app.ui.onboarding.catalogHfRepoId
import com.vibelocal.app.util.DeviceProfile
import java.io.File
import java.util.UUID
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.VibeBenchResult
import com.vibelocal.app.data.VibeBenchRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VibeBenchUiState(
    val models: List<ModelFile> = emptyList(),
    /** GGUF `general.organization` per model path, for the maker
     *  disc in the selector — same source as the chat picker. */
    val makers: Map<String, String?> = emptyMap(),
    /** GGUF metadata quant / architecture per model path, from the
     *  same inspection as [makers]; the backend selector judges
     *  NPU quant and BitNet-ness by these when known, falling back
     *  to the filename only when metadata is absent/UNKNOWN. */
    val modelQuants: Map<String, String?> = emptyMap(),
    val modelArchitectures: Map<String, String?> = emptyMap(),
    val selectedPath: String? = null,
    val running: Boolean = false,
    val budgetSecs: Int = VibeBenchViewModel.BUDGET_SECS,
    val result: VibeBenchResult? = null,
    val error: String? = null,
    val submitting: Boolean = false,
    val submitted: Boolean = false,
    /** Rust-built leaderboard entry for [result]; the submit payload. */
    val entryJson: String? = null,
    val history: List<VibeBenchRecord> = emptyList(),
    val hardwareSummary: String? = null,
    val tier: BenchmarkTier = BenchmarkTier.STANDARD,
    /** Backend the next run loads on; defaults to the pre-selector
     *  behaviour (Hexagon NPU when detected + supported quant +
     *  Settings toggle on, CPU otherwise). */
    val backend: BenchmarkBackend = BenchmarkBackend.CPU,
    /** CPU/Vulkan/NPU availability for the selected model, with
     *  the honest reason for each unavailable one. */
    val backendOptions: List<BenchmarkBackendOption> = emptyList(),
    /** Exact payload v2 JSON shown to the user before submission. */
    val payloadPreview: String? = null,
    /** Why [payloadPreview] is absent for a finished run (unknown
     *  model identity/ctx/hash, out-of-bounds measurement): the run
     *  stays local-only, and the screen says so honestly. */
    val payloadBlockReason: String? = null,
    val queuedCount: Int = 0,
    /** Queued (old) submissions delivered by the last explicit
     *  retry. Kept apart from [submitted]/[deviceScore], which
     *  describe the run currently on screen only. */
    val queuedRetryDelivered: Int? = null,
    /** Server-computed Device Score, only after the server accepts
     *  a submission and returns one. Never estimated offline. */
    val deviceScore: DeviceScore? = null,
    val deviceStats: List<DeviceSpeedStat> = emptyList(),
)

class VibeBenchViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(VibeBenchUiState())
    val state: StateFlow<VibeBenchUiState> = _state.asStateFlow()

    /**
     * Determinate run progress (0..1) on its own flow: the bar
     * fills from empty toward full over the tier budget (user,
     * 2026-12-16 — no constantly travelling window). Model load
     * time is unknown and sits on top of the budget, so the
     * fraction is capped just below full until the engine
     * actually returns; the result replacing the card is the
     * completion signal. Updated every two seconds so only the
     * progress card recomposes and no per-frame animation
     * competes with the model for CPU while it is measured.
     */
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    /** Cached hardware scan used to enrich submitted entries. */
    private var hardware: HardwareInfo? = null

    /** In-flight maker inspection; a newer refresh cancels it so
     * a stale completion cannot overwrite newer marks. */
    private var makersJob: Job? = null

    /** Packaged Vulkan llama-server present in this build. */
    private val vulkanPackaged: Boolean by lazy {
        val dir = container.appContext.applicationInfo.nativeLibraryDir
        dir != null && File(dir, "libllama_server_vulkan.so").exists()
    }

    /** Device declares the Vulkan hardware feature. */
    private val vulkanFeature: Boolean by lazy {
        runCatching {
            container.appContext.packageManager.hasSystemFeature(
                PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL,
            )
        }.getOrDefault(false)
    }

    init {
        refreshQueuedCount()
        refreshModels()
        refreshBackendOptions(initial = true)
        refreshHistory()
        viewModelScope.launch {
            hardware = container.repository.scanHardware().getOrNull()
            hardware?.let { hw ->
                _state.update {
                    it.copy(
                        hardwareSummary = "${hw.cpuModel} · ${hw.cpuCores} cores · ${hw.ramTotalMb} MB RAM · ${hw.preferredBackend}",
                    )
                }
            }
        }
    }

    fun refreshHistory() {
        viewModelScope.launch {
            _state.update { it.copy(history = container.benchmarkHistory.list()) }
        }
    }

    fun deleteHistory(id: String) {
        viewModelScope.launch {
            container.benchmarkHistory.delete(id)
            refreshHistory()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.benchmarkHistory.clear()
            refreshHistory()
        }
    }

    fun refreshModels() {
        val models = container.repository.listModels()
        _state.update {
            val selected = it.selectedPath?.takeIf { p -> models.any { m -> m.path == p } }
                ?: models.firstOrNull()?.path
            it.copy(models = models, selectedPath = selected)
        }
        // Maker marks for the selector, from each file's GGUF
        // header (organization metadata), exactly like the chat
        // picker. A file that cannot be inspected stays absent
        // and the row falls back to the name / robot mark.
        refreshBackendOptions()
        makersJob?.cancel()
        makersJob = viewModelScope.launch {
            val makers = mutableMapOf<String, String?>()
            val quants = mutableMapOf<String, String?>()
            val architectures = mutableMapOf<String, String?>()
            for (model in models) {
                val json = container.repository.inspectGguf(model.path).getOrNull()
                    ?: continue
                fun clean(value: String?): String? =
                    value?.takeIf { it.isNotBlank() && it != "null" }
                val org = clean(json.optString("organization"))
                    ?: clean(
                        json.optJSONObject("kv")
                            ?.optString("general.organization"),
                    )
                if (org != null) makers[model.path] = org
                // Metadata quant/architecture for the backend
                // selector: a renamed file keeps its real quant,
                // and a BitNet architecture is recognised even
                // under an innocent filename.
                clean(json.optString("quant"))?.let { quants[model.path] = it }
                val arch = clean(json.optString("architecture"))
                    ?: clean(
                        json.optJSONObject("kv")
                            ?.optString("general.architecture"),
                    )
                if (arch != null) architectures[model.path] = arch
            }
            _state.update { state ->
                // Only keep entries for the models still listed —
                // a refresh mid-inspection must not resurrect
                // marks for files that left the folder.
                val current = state.models.mapTo(mutableSetOf()) { it.path }
                state.copy(
                    makers = makers.filterKeys { it in current },
                    modelQuants = quants.filterKeys { it in current },
                    modelArchitectures = architectures.filterKeys { it in current },
                )
            }
            // Metadata may have changed NPU/BitNet availability for
            // the selected model.
            refreshBackendOptions()
        }
    }

    fun select(path: String) {
        _state.update { it.copy(selectedPath = path) }
        refreshBackendOptions()
    }

    fun setBackend(backend: BenchmarkBackend) {
        _state.update { state ->
            val option = state.backendOptions.firstOrNull { it.backend == backend }
            if (option?.available == true) state.copy(backend = backend) else state
        }
    }

    /**
     * Recompute backend availability for the selected model. A
     * selection that just became unavailable (e.g. NPU picked,
     * then a Q4_K_M model chosen) falls back to the default
     * instead of running on a backend the screen calls disabled.
     */
    private fun refreshBackendOptions(initial: Boolean = false) {
        val state = _state.value
        val selected = state.models.firstOrNull { it.path == state.selectedPath }
        val quant = selected?.let {
            benchmarkQuant(
                metadataQuant = state.modelQuants[it.path],
                filenameQuant = parseModelDisplayName(it.name).quant,
            )
        }
        val options = benchmarkBackendOptions(
            npuDetected = runCatching { detectNpuLabel() }.getOrNull() != null,
            quant = quant,
            vulkanInBuild = vulkanPackaged,
            vulkanSdkInt = Build.VERSION.SDK_INT,
            vulkanFeature = vulkanFeature,
            bitNetModel = selected?.let {
                isBitNetModel(state.modelArchitectures[it.path], it.name)
            } ?: false,
        )
        _state.update { current ->
            val keep = !initial &&
                options.firstOrNull { it.backend == current.backend }?.available == true
            current.copy(
                backendOptions = options,
                backend = if (keep) {
                    current.backend
                } else {
                    defaultBenchmarkBackend(options, container.prefs.npuEnabled)
                },
            )
        }
    }

    /** Run length (15/30/60s). Longer runs are more stable; the engine
     *  probe takes the budget as its measurement window. */
    fun setBudgetSecs(seconds: Int) {
        _state.update { it.copy(budgetSecs = seconds.coerceIn(5, 300)) }
    }

    fun setTier(tier: BenchmarkTier) {
        _state.update { it.copy(tier = tier, budgetSecs = tier.budgetSecs) }
    }

    fun resetInstallId() {
        viewModelScope.launch { container.deviceBenchmark.resetInstallId() }
    }

    private fun refreshQueuedCount() {
        viewModelScope.launch {
            _state.update {
                it.copy(queuedCount = container.deviceBenchmark.queued().size)
            }
        }
    }

    fun retryQueued() {
        viewModelScope.launch {
            val delivered = container.deviceBenchmark.retryQueued()
            // A delivered queued submission is an OLD run: it must
            // not mark the run currently on screen as submitted,
            // and its score (discarded in the store) must not be
            // shown under the current result. Only the queue count
            // and the separate delivered note change.
            _state.update {
                it.copy(
                    queuedCount = container.deviceBenchmark.queued().size,
                    queuedRetryDelivered = delivered,
                )
            }
        }
    }

    /** Conditions sampled at run start; end values are read when the
     *  payload is built, right after the run finishes. */
    private data class RunConditions(
        val batteryPctStart: Int?,
        val charging: Boolean?,
        val thermalStateStart: String?,
    )

    private fun sampleConditions(): RunConditions {
        val ctx = container.appContext
        val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return RunConditions(
            batteryPctStart = if (level >= 0 && scale > 0) level * 100 / scale else null,
            charging = if (status >= 0) {
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            } else {
                null
            },
            thermalStateStart = thermalState(),
        )
    }

    /** OS thermal status mapped to the server enum (nominal|fair|
     *  serious|critical|unknown). Null before API 29: the payload
     *  then honestly reports "unknown", never a guessed nominal. */
    private fun thermalState(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val pm = container.appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return null
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "nominal"
            PowerManager.THERMAL_STATUS_LIGHT -> "fair"
            PowerManager.THERMAL_STATUS_MODERATE,
            PowerManager.THERMAL_STATUS_SEVERE -> "serious"
            else -> "critical" // CRITICAL / EMERGENCY / SHUTDOWN
        }
    }

    /**
     * Build the submittable payload, or null + reason when a required
     * value is genuinely unknown. Model identity comes from the
     * Rust-built entry (model_id/quant/architecture/filename/
     * size_bytes read from the GGUF header), ctx_size from the
     * engine result (window the run actually used), and the GGUF
     * hash from the file itself. Nothing is invented: a null here
     * keeps the run local-only instead of sending a payload the
     * server would 400 or complete with fabricated defaults.
     */
    private suspend fun buildPayload(
        result: VibeBenchResult,
        entryJson: String?,
        conditionsStart: RunConditions,
        // The model and tier the run actually used, captured at
        // run start: the selector re-enables when the run ends,
        // and reading the live selection while the payload hashes
        // the GGUF could stamp another model's hash/tier on it.
        runModel: ModelFile?,
        runTier: BenchmarkTier,
    ): Pair<String?, String?> {
        val results = BenchmarkResults(
            prefillTokS = result.prefillTps,
            decodeTokS = result.decodeTps,
            ttftMs = result.ttftMs,
            peakRamMb = result.peakRamMb.toDouble(),
            decodeTokens = result.decodeTokens,
            prefillTokens = result.prefillTokens,
        )
        if (!results.complete) return null to "run collected too few tokens"
        val entry = entryJson?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            ?: return null to "model identity unavailable (no engine entry for this run)"
        fun entryString(key: String): String? =
            entry.optString(key).trim().takeIf { it.isNotBlank() }
        val hw = hardware
        val selected = runModel
        val ramGb = ((hw?.ramTotalMb ?: 0L) / 1024).toInt().takeIf { it > 0 }
            ?: run {
                val am = container.appContext
                    .getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val info = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(info)
                (info.totalMem / (1024L * 1024L * 1024L)).toInt()
            }
        val appVersion = runCatching {
            container.appContext.packageManager
                .getPackageInfo(container.appContext.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return null to "app version unavailable"
        // Hashing a 1-2 GB GGUF runs on IO inside the store and is
        // cached by path+size+mtime; the result card is already shown
        // by the time this completes.
        val shaPrefix = selected?.let { container.deviceBenchmark.ggufSha256Prefix(it.path) }
        val payload = runCatching {
            DeviceBenchmarkPayload.build(
                installId = container.deviceBenchmark.installId(),
                runUuid = UUID.randomUUID().toString(),
                tier = runTier,
                device = DeviceIdentity(
                    deviceModel = Build.MODEL ?: "",
                    deviceName = DeviceProfile.commercialDeviceName(),
                    // Android's SOC_MODEL/manufacturer (ro.soc.model
                    // fallback), not the Rust scan's cpu_model, which
                    // is empty on the Nothing Phone (2a).
                    socChip = DeviceProfile.socChip()
                        ?: hw?.cpuModel?.takeIf {
                            it.isNotBlank() && !it.equals("unknown", ignoreCase = true)
                        },
                    ramGb = ramGb,
                    osVersion = Build.VERSION.RELEASE ?: "unknown",
                    appVersion = appVersion,
                    engineBuild = result.engine,
                ),
                config = BenchmarkConfig(
                    backend = result.backend,
                    engine = result.engine,
                    threads = null,
                    ctxSize = result.ctxSize,
                    kvCacheQuant = null,
                    flashAttn = null,
                    npuAvailable = runCatching { detectNpuLabel() }.getOrNull() != null,
                    // Hexagon loads offload every layer (ngl 99);
                    // CPU/Vulkan report no fraction rather than a
                    // guessed partial number.
                    offloadFraction = if (result.backend == "hexagon") 1.0 else null,
                ),
                model = BenchmarkModelIdentity(
                    modelId = entryString("model_id"),
                    hfRepoId = selected?.let { catalogHfRepoId(it.name, it.sizeBytes) },
                    filename = entryString("filename") ?: selected?.name ?: result.model,
                    quant = entryString("quant"),
                    ggufSha256Prefix = shaPrefix,
                    fileSizeBytes = entry.optLong("size_bytes", 0L).takeIf { it > 0 }
                        ?: selected?.sizeBytes ?: 0L,
                    architecture = entryString("architecture"),
                ),
                conditions = BenchmarkConditions(
                    batteryPctStart = conditionsStart.batteryPctStart,
                    charging = conditionsStart.charging,
                    thermalStateStart = conditionsStart.thermalStateStart,
                    thermalStateEnd = thermalState(),
                    durationS = result.durationS,
                ),
                results = results,
            )
        }
        return payload.getOrNull() to payload.exceptionOrNull()?.message
    }

    fun run() {
        val s = _state.value
        val path = s.selectedPath
        if (path == null) {
            _state.update { it.copy(error = container.appContext.getString(R.string.vb_select_model_first)) }
            return
        }
        if (s.running) return
        _state.update {
            it.copy(
                running = true, result = null, error = null,
                submitted = false, entryJson = null,
                payloadPreview = null, payloadBlockReason = null, deviceScore = null,
                queuedRetryDelivered = null,
            )
        }
        val conditionsStart = sampleConditions()
        viewModelScope.launch {
            _progress.value = 0f
            val ticker: Job = launch {
                var elapsedSecs = 0
                while (isActive) {
                    delay(2_000)
                    elapsedSecs += 2
                    // Budget-based fill, capped below full: load
                    // can run past the tier budget, and the bar
                    // must not claim completion before the result.
                    _progress.value = (elapsedSecs.toFloat() /
                        s.budgetSecs.coerceAtLeast(1))
                        .coerceIn(0f, 0.99f)
                }
            }
            container.idleTimer.touch()
            val result = container.repository.runVibeBench(path, s.budgetSecs, s.backend)
            ticker.cancel()
            result.fold(
                onSuccess = { outcome ->
                    // Show the result first; building the preview may
                    // hash the GGUF (IO, cached) and must not delay it.
                    _state.update {
                        it.copy(running = false, result = outcome.result, entryJson = outcome.entryJson)
                    }
                    viewModelScope.launch {
                        val (preview, blockReason) = buildPayload(
                            outcome.result,
                            outcome.entryJson,
                            conditionsStart,
                            runModel = s.models.firstOrNull { it.path == path },
                            runTier = s.tier,
                        )
                        _state.update {
                            if (it.result === outcome.result) {
                                it.copy(payloadPreview = preview, payloadBlockReason = blockReason)
                            } else {
                                it
                            }
                        }
                    }
                    viewModelScope.launch {
                        _state.update { it.copy(queuedCount = container.deviceBenchmark.queued().size) }
                    }
                    // Vibe Bench leaves the model loaded; arm the idle guard.
                    container.idleTimer.arm()
                    viewModelScope.launch {
                        container.benchmarkHistory.add(outcome.result)
                        refreshHistory()
                    }
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(running = false, error = e.message ?: container.appContext.getString(R.string.common_unknown_error))
                    }
                },
            )
        }
    }

    /**
     * Submit the run under the real device only (HF-1.3). The payload is
     * the entry the engine built for this run — profile id and device
     * string measured from this phone — not a hand-built JSON and never a
     * picked profile. Without an entry (HTTP fallback mode) the honest
     * unavailable error is shown instead.
     */
    fun submit() {
        val s = _state.value
        if (s.result == null) return
        if (s.submitting || s.submitted) return
        val payload = s.payloadPreview
        if (payload == null) {
            _state.update {
                it.copy(
                    error = s.payloadBlockReason?.let { reason ->
                        container.appContext.getString(R.string.vb_payload_blocked, reason)
                    } ?: container.appContext.getString(R.string.vb_run_incomplete),
                )
            }
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val outcome = container.deviceBenchmark.submit(payload)
            if (outcome.isFailure) {
                // Offline: keep it in the local queue for an explicit
                // retry; never auto-send in the background.
                val runUuid = org.json.JSONObject(payload).optString("run_uuid")
                container.deviceBenchmark.enqueue(
                    QueuedSubmission(runUuid, payload, System.currentTimeMillis()),
                )
            }
            _state.update {
                it.copy(
                    submitting = false,
                    submitted = outcome.isSuccess,
                    // Only the server's score; a queued/offline run
                    // keeps deviceScore null (no offline estimate).
                    deviceScore = if (outcome.isSuccess) outcome.getOrNull() else null,
                    queuedCount = container.deviceBenchmark.queued().size,
                    error = outcome.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    companion object {
        const val BUDGET_SECS = 100

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                VibeBenchViewModel(app.container)
            }
        }
    }
}