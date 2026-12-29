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
import com.vibelocal.app.core.AUTOTUNE_COOLDOWN_EXPECTED_SECS
import com.vibelocal.app.core.AUTOTUNE_COOLDOWN_MAX_SECS
import com.vibelocal.app.core.autotuneCooldownNeeded
import com.vibelocal.app.core.AUTOTUNE_PROBE_SECS
import com.vibelocal.app.core.AUTOTUNE_REPROBE_SECS
import com.vibelocal.app.core.AUTOTUNE_RETRY_PHASE_MAX_SECS
import com.vibelocal.app.core.autotuneOutlierSetups
import com.vibelocal.app.core.AutotuneBestKey
import com.vibelocal.app.core.autotuneMeasurementValid
import com.vibelocal.app.core.AUTOTUNE_SUSTAINED_SECS
import com.vibelocal.app.core.AUTOTUNE_SWEEP_ORDER
import com.vibelocal.app.core.AUTOTUNE_WARMUP_SECS
import com.vibelocal.app.core.AutotuneSetup
import com.vibelocal.app.core.autotuneDefaultThreads
import com.vibelocal.app.core.autotuneDefaultsFor
import com.vibelocal.app.core.autotuneThreadCandidates
import com.vibelocal.app.core.coolestAutotuneSetup
import com.vibelocal.app.core.fastestAutotuneSetup
import com.vibelocal.app.core.HYBRID_GPU_FRACTIONS
import com.vibelocal.app.core.DraftBackend
import com.vibelocal.app.core.SPECULATIVE_DRAFT_LENGTHS
import com.vibelocal.app.core.SpeculativePoint
import com.vibelocal.app.core.bestSpeculativePoint
import com.vibelocal.app.core.autotuneBackendFor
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
import com.vibelocal.app.core.SdtSpeedResult
import com.vibelocal.app.core.parseSdtBenchJson
import com.vibelocal.app.core.sdtModelPairs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.vibelocal.app.data.GenerationSettings
import com.vibelocal.app.data.VibeBenchRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One Auto-tune sweep point as shown on screen. */
data class AutotunePointUi(
    val requestedFraction: Double,
    val result: VibeBenchResult?,
    val error: String? = null,
    /** CPU threads this point loaded with. */
    val threads: Int = 0,
    /** Battery temperature rise over the point, °C, when reported. */
    val tempRiseC: Double? = null,
    /** OS thermal severity at point end (0 nominal .. 3 critical). */
    val thermalRank: Int = 0,
    /** Stage that measured it: split / threads / sustained. */
    val stage: String = "split",
) {
    fun toSetup(): AutotuneSetup? = result?.let {
        AutotuneSetup(
            requestedFraction = requestedFraction,
            threads = threads,
            prefillTokS = it.prefillTps,
            decodeTokS = it.decodeTps,
            complete = autotuneMeasurementValid(
                it.complete, it.prefillTps, it.decodeTps,
                it.prefillTokens, it.decodeTokens,
            ),
            tempRiseC = tempRiseC,
            thermalRank = thermalRank,
        )
    }
}

/** One speculative sweep point as shown on screen. */
data class SpeculativePointUi(
    val draftMax: Int,
    val result: VibeBenchResult?,
    val error: String? = null,
    val stage: String = "probe",
) {
    fun toPoint(): SpeculativePoint? = result?.let {
        SpeculativePoint(draftMax, it.prefillTps, it.decodeTps, it.complete)
    }
}

/** One leg of the SDT n-gram same-prompt test. */
data class NgramTestResultUi(
    val enabled: Boolean,
    val decodeTokS: Double?,
    val prefillTokS: Double?,
    val decodeTokens: Long?,
    val decodeSecs: Double?,
    val draftProposed: Long?,
    val draftAccepted: Long?,
    val outputChars: Int,
) {
    val draftRejected: Long?
        get() = if (draftProposed != null && draftAccepted != null) {
            draftProposed - draftAccepted
        } else {
            null
        }
    val acceptancePct: Double?
        get() = if (draftProposed != null && draftProposed > 0 &&
            draftAccepted != null
        ) {
            draftAccepted * 100.0 / draftProposed
        } else {
            null
        }
}

/** One Tucy loop leg of the final-file phone test. */
data class TucyLoopResultUi(
    val loops: Int,
    val decodeTokS: Double,
    val prefillTokS: Double,
    val generatedTokens: Int,
    val stop: String,
    val outputIds: String,
)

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
    /** Main-model backend for the Speculative tool in Settings
     *  (CPU/GPU/manual Hybrid/NPU). Kept apart from [backend] so
     *  the Benchmark screen's plain CPU/GPU/NPU choice and the
     *  Settings tools never leak into each other's runs. */
    val toolBackend: BenchmarkBackend = BenchmarkBackend.CPU,
    /** Requested GPU layer fraction for a manual Hybrid run
     *  (25/50/75%, Pro mode only); the result reports the
     *  measured fraction. */
    val hybridFraction: Double = 0.5,
    /** Pro mode (My Profile): manual Hybrid fraction is a
     *  Pro-only control; everyone else gets Auto-tune. */
    val proMode: Boolean = false,
    /** Pro-only manual single-fraction Hybrid instead of the
     *  Auto-tune sweep. */
    val manualHybrid: Boolean = false,
    /** Sweep points measured so far, sorted by fraction. */
    val autotunePoints: List<AutotunePointUi> = emptyList(),
    /** Exact point allowed to carry the "best" label. */
    val autotuneBestKey: AutotuneBestKey? = null,
    /** Honest sweep note (thermal stop, skipped points). */
    val autotuneNote: String? = null,
    /** Current Auto-tune stage label while running. */
    val autotuneStage: String? = null,
    /** Fastest setup card (sustained winner measurement). */
    val autotuneFastest: AutotunePointUi? = null,
    /** Coolest setup card (probe points only). */
    val autotuneCoolest: AutotunePointUi? = null,
    /** Which card was applied to defaults: fastest / coolest. */
    val autotuneApplied: String? = null,
    /** Pro speculative decoding for the next run. */
    val speculativeEnabled: Boolean = false,
    val draftPath: String? = null,
    val draftLength: Int = 4,
    val draftBackend: DraftBackend = DraftBackend.CPU,
    /** Sweep draft lengths 2/4/6/8 instead of one length. */
    val speculativeSweep: Boolean = false,
    val speculativePoints: List<SpeculativePointUi> = emptyList(),
    val speculativeBestLength: Int? = null,
    val speculativeStage: String? = null,
    val speculativeNote: String? = null,
    /** Which surface the result on screen belongs to:
     *  speed_test = Benchmark, autotune/speculative = the
     *  Settings → Performance tools. */
    val resultRunType: String = "speed_test",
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
    val sdtRunning: Boolean = false,
    val sdtStage: String? = null,
    val sdtResults: List<SdtSpeedResult> = emptyList(),
    val sdtError: String? = null,
    /** SDT n-gram mode: auto (default, ordinary chat off,
     *  code/edit on), on, or off. */
    val sdtNgramMode: String = "auto",
    val ngramTestRunning: Boolean = false,
    val ngramTestStage: String? = null,
    val ngramTestResults: List<NgramTestResultUi> = emptyList(),
    val ngramTestError: String? = null,
    val tucyTestRunning: Boolean = false,
    val tucyTestStage: String? = null,
    val tucyTestResults: List<TucyLoopResultUi> = emptyList(),
    val tucyTestError: String? = null,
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
                        hardwareSummary = container.appContext.getString(
                            R.string.vb_hardware_summary,
                            hw.cpuModel, hw.cpuCores, hw.ramTotalMb,
                            hw.preferredBackend,
                        ),
                    )
                }
            }
        }
    }

    /**
     * SDT phone speed test, inside the app with the packaged
     * SDT llama-bench engine. Same binary and settings for the
     * shape-identical SDT PTQ file and Q4_K_M of the same size:
     * pp128, tg64, three repeats, 2 then 4 threads. Speed only;
     * PTQ quality is not checkpoint quality.
     */
    fun runSdtSpeedTest() {
        if (_state.value.running || _state.value.sdtRunning) return
        val pairs = sdtModelPairs(_state.value.models)
        if (pairs.isEmpty()) {
            _state.update {
                it.copy(sdtError = container.appContext.getString(R.string.vb_sdt_missing))
            }
            return
        }
        val binary = File(
            container.appContext.applicationInfo.nativeLibraryDir ?: "",
            "libllama_bench_sdt.so",
        )
        if (!binary.exists()) {
            _state.update {
                it.copy(sdtError = container.appContext.getString(R.string.vb_sdt_no_engine))
            }
            return
        }
        _state.update {
            it.copy(sdtRunning = true, sdtResults = emptyList(), sdtError = null)
        }
        viewModelScope.launch {
            try {
                container.repository.unloadModel()
                val results = mutableListOf<SdtSpeedResult>()
                for (pair in pairs) {
                    for ((kind, model) in listOf("SDT" to pair.sdt, "Q4_K_M" to pair.q4)) {
                            _state.update {
                                it.copy(
                                    sdtStage = container.appContext.getString(
                                        R.string.vb_sdt_stage,
                                        pair.sizeLabel, kind, "2/4",
                                    ),
                                )
                            }
                            val started = System.nanoTime()
                            val output = withContext(Dispatchers.IO) {
                                val outFile = File.createTempFile("sdt-bench", ".log")
                                val process = ProcessBuilder(
                                    binary.absolutePath,
                                    "-m", model.path,
                                    "-p", "128",
                                    "-n", "64",
                                    "-r", "3",
                                    "-t", "2,4",
                                    "-o", "json",
                                ).redirectErrorStream(true).redirectOutput(outFile).start()
                                try {
                                    val finished = process.waitFor(
                                        20, java.util.concurrent.TimeUnit.MINUTES,
                                    )
                                    if (!finished) {
                                        process.destroyForcibly()
                                        error("SDT speed test timed out")
                                    }
                                    val text = outFile.readText()
                                    check(process.exitValue() == 0) { text.takeLast(800) }
                                    text
                                } finally {
                                    if (process.isAlive) process.destroyForcibly()
                                    outFile.delete()
                                }
                            }
                            results += parseSdtBenchJson(
                                output, pair.sizeLabel, kind,
                                (System.nanoTime() - started) / 1e9,
                            )
                            _state.update { it.copy(sdtResults = results.toList()) }
                    }
                }
                _state.update { it.copy(sdtRunning = false, sdtStage = null) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        sdtRunning = false,
                        sdtStage = null,
                        sdtError = e.message ?: container.appContext.getString(
                            R.string.common_unknown_error,
                        ),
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

    fun setHybridFraction(fraction: Double) {
        // Manual fraction is Pro-only; Auto-tune is the
        // primary path for everyone else.
        if (_state.value.proMode && fraction in HYBRID_GPU_FRACTIONS) {
            _state.update { it.copy(hybridFraction = fraction) }
        }
    }

    fun setManualHybrid(manual: Boolean) {
        if (_state.value.proMode) {
            _state.update { it.copy(manualHybrid = manual) }
        }
    }

    fun setSpeculativeEnabled(enabled: Boolean) {
        if (_state.value.proMode) {
            _state.update { it.copy(speculativeEnabled = enabled) }
        }
    }

    fun setDraftPath(path: String?) {
        if (_state.value.proMode) {
            // DFlash2 drafts a 15-token block.
            val length = if (path?.contains("dflash2", ignoreCase = true) == true) {
                15
            } else {
                _state.value.draftLength
            }
            _state.update { it.copy(draftPath = path, draftLength = length) }
            path?.let {
                container.prefs.draftModelPath = it
                container.prefs.draftLength = length
            }
        }
    }

    fun setDraftLength(length: Int) {
        if (_state.value.proMode && length in SPECULATIVE_DRAFT_LENGTHS) {
            _state.update { it.copy(draftLength = length) }
            container.prefs.draftLength = length
        }
    }

    fun setDraftBackend(backend: DraftBackend) {
        if (_state.value.proMode) {
            _state.update { it.copy(draftBackend = backend) }
            container.prefs.draftBackend = backend.wire
        }
    }

    fun setSpeculativeSweep(sweep: Boolean) {
        if (_state.value.proMode) {
            _state.update { it.copy(speculativeSweep = sweep) }
        }
    }

    fun setSdtNgramMode(mode: String) {
        container.prefs.sdtNgramMode = mode
        _state.update {
            it.copy(sdtNgramMode = container.prefs.sdtNgramMode)
        }
    }

    /**
     * Same-prompt SDT n-gram A/B: the exact same messages and
     * sampling run once with n-gram off, once on (a reload each,
     * since spec_type is a load-time server argument), then the
     * stored mode state is restored with a final load. Every
     * leg is logged under VibeNgramTest with its verify cost
     * (proposed / accepted / rejected draft tokens).
     */
    fun runSdtNoDraftTest() = runNgramSamePromptTest(listOf(false))

    fun runFinalSamePromptTest() =
        runNgramSamePromptTest(listOf(false, true))

    private fun runNgramSamePromptTest(legs: List<Boolean>) {
        val s = _state.value
        val path = s.selectedPath ?: return
        if (s.running || s.ngramTestRunning || s.tucyTestRunning) return
        _state.update {
            it.copy(
                ngramTestRunning = true,
                ngramTestStage = null,
                ngramTestResults = emptyList(),
                ngramTestError = null,
            )
        }
        viewModelScope.launch {
            val results = mutableListOf<NgramTestResultUi>()
            var started = false
            try {
                if (!container.repository.isSdtModel(path)) {
                    _state.update {
                        it.copy(
                            ngramTestError = container.appContext
                                .getString(R.string.vb_ngram_not_sdt),
                        )
                    }
                    return@launch
                }
                for (enabled in legs) {
                    started = true
                    _state.update {
                        it.copy(
                            ngramTestStage = container.appContext.getString(
                                if (enabled) {
                                    R.string.vb_ngram_stage_on
                                } else {
                                    R.string.vb_ngram_stage_off
                                },
                            ),
                        )
                    }
                    container.repository.loadModelWithDefaults(
                        path = path,
                        backend = "cpu",
                        ngl = 0,
                        ctx = 4096,
                        sdtNgramEnabled = enabled,
                    ).getOrThrow()
                    val stats = container.repository.chatDetailed(
                        ngramTestMessages(),
                        stripThink = true,
                        sampling = GenerationSettings(
                            temperature = 0.7f,
                            topP = 0.8f,
                            topK = 20,
                            repeatPenalty = 1.0f,
                            maxTokens = 128,
                            seed = 42,
                        ),
                    ).getOrThrow()
                    val result = NgramTestResultUi(
                        enabled = enabled,
                        decodeTokS = stats.tokensPerSec,
                        prefillTokS = stats.prefillTokensPerSec,
                        decodeTokens = stats.decodeTokens,
                        decodeSecs = stats.decodeSecs,
                        draftProposed = stats.draftTokens,
                        draftAccepted = stats.draftAccepted,
                        outputChars = stats.content.length,
                    )
                    if (!enabled && (result.draftProposed ?: 0L) > 0L) {
                        error(
                            "SDT no-draft leg proposed " +
                                "${result.draftProposed} draft tokens",
                        )
                    }
                    results += result
                    android.util.Log.i(
                        "VibeNgramTest",
                        "ngram=${if (enabled) "on" else "off"} " +
                            "decode_tok_s=${result.decodeTokS} " +
                            "prefill_tok_s=${result.prefillTokS} " +
                            "decode_tokens=${result.decodeTokens} " +
                            "decode_secs=${result.decodeSecs} " +
                            "draft_proposed=${result.draftProposed} " +
                            "draft_accepted=${result.draftAccepted} " +
                            "draft_rejected=${result.draftRejected} " +
                            "acceptance_pct=${result.acceptancePct} " +
                            "output_chars=${result.outputChars}",
                    )
                    _state.update { it.copy(ngramTestResults = results.toList()) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(ngramTestError = e.message ?: e.toString())
                }
            } finally {
                if (started) {
                    // Leave the model as the stored mode says
                    // (auto restores ordinary-chat off).
                    runCatching {
                        container.repository.loadModelWithDefaults(
                            path = path,
                            backend = "cpu",
                            ngl = 0,
                            ctx = 4096,
                        )
                    }
                }
                _state.update {
                    it.copy(ngramTestRunning = false, ngramTestStage = null)
                }
            }
        }
    }

    /**
     * Tucy final-file phone test: the packaged native runner loads
     * tucy_next_final_rans.sdt from the models folder and runs the
     * same fixed English prompt at loop1, loop2 and loop4. Load,
     * prefill and decode stay separate; no draft path exists.
     */
    fun runTucyLoopsTest() {
        val s = _state.value
        if (s.running || s.ngramTestRunning || s.tucyTestRunning) return
        val binary = File(
            container.appContext.applicationInfo.nativeLibraryDir ?: "",
            "libtucy_phone_test.so",
        )
        if (!binary.exists()) {
            _state.update {
                it.copy(
                    tucyTestError = container.appContext
                        .getString(R.string.vb_tucy_no_engine),
                )
            }
            return
        }
        val model = findTucyFinalModel()
        if (model == null) {
            _state.update {
                it.copy(
                    tucyTestError = container.appContext
                        .getString(R.string.vb_tucy_missing),
                )
            }
            return
        }
        _state.update {
            it.copy(
                tucyTestRunning = true,
                tucyTestStage = container.appContext
                    .getString(R.string.vb_tucy_stage_loading),
                tucyTestResults = emptyList(),
                tucyTestError = null,
            )
        }
        viewModelScope.launch {
            try {
                container.repository.unloadModel()
                val results = mutableListOf<TucyLoopResultUi>()
                withContext(Dispatchers.IO) {
                    val process = ProcessBuilder(
                        binary.absolutePath,
                        model.absolutePath,
                        "32",
                        "2",
                    ).redirectErrorStream(true).start()
                    try {
                        val reader = process.inputStream.bufferedReader()
                        var line = reader.readLine()
                        while (line != null) {
                            android.util.Log.i("VibeTucyTest", line)
                            val json = runCatching {
                                org.json.JSONObject(line)
                            }.getOrNull()
                            when (json?.optString("event")) {
                                "loaded" -> _state.update {
                                    it.copy(
                                        tucyTestStage =
                                            container.appContext.getString(
                                                R.string.vb_tucy_loaded,
                                                json.optDouble("load_secs"),
                                                json.optDouble(
                                                    "precompute_secs",
                                                ),
                                            ),
                                    )
                                }
                                "result" -> {
                                    results += TucyLoopResultUi(
                                        loops = json.optInt("loops"),
                                        decodeTokS =
                                            json.optDouble("decode_tok_s"),
                                        prefillTokS =
                                            json.optDouble("prefill_tok_s"),
                                        generatedTokens = json.optInt(
                                            "generated_tokens",
                                        ),
                                        stop = json.optString("stop"),
                                        outputIds =
                                            json.optJSONArray("output_ids")
                                                ?.toString() ?: "[]",
                                    )
                                    _state.update {
                                        it.copy(
                                            tucyTestResults =
                                                results.toList(),
                                            tucyTestStage =
                                                container.appContext
                                                    .getString(
                                                        R.string
                                                            .vb_tucy_stage,
                                                        json.optInt("loops"),
                                                    ),
                                        )
                                    }
                                }
                            }
                            line = reader.readLine()
                        }
                        check(process.waitFor() == 0) {
                            "Tucy phone test exited " +
                                process.exitValue()
                        }
                        check(results.map { it.loops } == listOf(1, 2, 4)) {
                            "Tucy phone test returned " +
                                results.map { it.loops }
                        }
                    } finally {
                        if (process.isAlive) process.destroyForcibly()
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(tucyTestError = e.message ?: e.toString())
                }
            } finally {
                _state.update {
                    it.copy(tucyTestRunning = false, tucyTestStage = null)
                }
            }
        }
    }

    private fun findTucyFinalModel(): File? {
        val roots = linkedSetOf<File>()
        _state.value.models.forEach { model ->
            File(model.path).parentFile?.let { parent ->
                roots += parent
                parent.parentFile?.let { roots += it }
            }
        }
        roots += File("/storage/emulated/0/Vibe Chat")
        roots += File("/storage/emulated/0/Vibe Local")
        val exact = roots.flatMap { root ->
            listOf(
                File(root, "tucy_next_final_rans.sdt"),
                File(root, "Chat models/tucy_next_final_rans.sdt"),
            )
        }.firstOrNull { it.isFile }
        if (exact != null) return exact
        return roots.asSequence()
            .flatMap { root ->
                root.walkTopDown().maxDepth(2).asSequence()
            }
            .firstOrNull {
                it.isFile && it.name.endsWith(".sdt", true) &&
                    it.name.contains("tucy", true)
            }
    }

    /** The one fixed prompt both legs run: repetitive code/edit
     *  text, the shape n-gram acceptance was measured on. */
    private fun ngramTestMessages(): org.json.JSONArray {
        val block = "fun total(items: List<Int>): Int {\n" +
            "    var sum = 0\n" +
            "    for (item in items) { sum += item }\n" +
            "    return sum\n}\n"
        val prompt = "Rewrite this function three times, each time " +
            "renaming total to sumAll, sumValues, then grandTotal, " +
            "keeping the body identical:\n\n" + block.repeat(3)
        return org.json.JSONArray().put(
            org.json.JSONObject()
                .put("role", "user")
                .put("content", prompt),
        )
    }

    fun setBackend(backend: BenchmarkBackend) {
        // Benchmark is plain CPU/GPU/NPU only (user, 2026-12-18):
        // Auto-tune/Hybrid moved to Settings → Performance, so a
        // Hybrid pick can never arm a sweep from this screen.
        if (backend == BenchmarkBackend.HYBRID) return
        _state.update { state ->
            val option = state.backendOptions.firstOrNull { it.backend == backend }
            if (option?.available == true) state.copy(backend = backend) else state
        }
    }

    /** Main backend for the Settings Speculative tool; Hybrid
     *  here means the manual fraction, never the Auto-tune sweep. */
    fun setToolBackend(backend: BenchmarkBackend) {
        _state.update { state ->
            val option = state.backendOptions.firstOrNull { it.backend == backend }
            if (option?.available == true) {
                state.copy(toolBackend = backend)
            } else {
                state
            }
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
                current.backend != BenchmarkBackend.HYBRID &&
                options.firstOrNull { it.backend == current.backend }?.available == true
            current.copy(
                proMode = container.prefs.proMode,
                sdtNgramMode = container.prefs.sdtNgramMode,
                speculativeEnabled = if (initial) {
                    container.prefs.proMode && container.prefs.speculativeEnabled
                } else {
                    current.speculativeEnabled && container.prefs.proMode
                },
                draftPath = if (initial) {
                    container.prefs.draftModelPath
                } else {
                    current.draftPath
                },
                draftLength = if (initial) {
                    container.prefs.draftLength
                } else {
                    current.draftLength
                },
                draftBackend = if (initial) {
                    DraftBackend.fromWire(container.prefs.draftBackend)
                } else {
                    current.draftBackend
                },
                manualHybrid = current.manualHybrid && container.prefs.proMode,
                toolBackend = current.toolBackend.takeIf { tool ->
                    options.firstOrNull { it.backend == tool }?.available == true
                } ?: BenchmarkBackend.CPU,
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

    /** Battery temperature in °C when the device reports it
     *  (EXTRA_TEMPERATURE is tenths of a degree); null otherwise —
     *  never guessed for the Coolest card. */
    private fun batteryTempC(): Double? {
        val battery = container.appContext.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        ) ?: return null
        val tenths = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (tenths == Int.MIN_VALUE) null else tenths / 10.0
    }

    private fun thermalRank(): Int = when (thermalState()) {
        "nominal" -> 0
        "fair" -> 1
        "serious" -> 2
        "critical" -> 3
        else -> 0
    }

    /**
     * Apply a Fastest/Coolest card as the chat-load defaults
     * (backend override + actual GPU layers + CPU threads).
     * Explicit tap only — Auto-tune never changes defaults by
     * itself.
     */
    fun applyAutotuneDefaults(coolest: Boolean) {
        val s = _state.value
        val card = if (coolest) s.autotuneCoolest else s.autotuneFastest
        card ?: return
        val defaults = autotuneDefaultsFor(
            requestedFraction = card.requestedFraction,
            actualLayersOffloaded = card.result?.gpuLayersOffloaded,
            threads = card.threads,
        )
        container.prefs.defaultBackendOverride = defaults.backendOverride
        container.prefs.defaultNgl = defaults.ngl
        container.prefs.defaultNThreads = defaults.threads
        _state.update {
            it.copy(autotuneApplied = if (coolest) "coolest" else "fastest")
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
        runType: String = "speed_test",
        // Auto-tune endpoints: CPU best reports fraction 0 and
        // 0/total layers (total from a GPU sweep point); full
        // GPU reports its measured fraction/layers.
        gpuFractionOverride: Double? = null,
        gpuLayersOffloadedOverride: Int? = null,
        gpuLayersTotalOverride: Int? = null,
        threadsOverride: Int? = null,
    ): Pair<String?, String?> {
        val results = BenchmarkResults(
            prefillTokS = result.prefillTps,
            decodeTokS = result.decodeTps,
            ttftMs = result.ttftMs,
            peakRamMb = result.peakRamMb.toDouble(),
            decodeTokens = result.decodeTokens,
            prefillTokens = result.prefillTokens,
        )
        if (!results.complete) return null to
            container.appContext.getString(R.string.vb_block_too_few_tokens)
        val entry = entryJson?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            ?: return null to
                container.appContext.getString(R.string.vb_block_model_identity)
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
            ?: return null to
                container.appContext.getString(R.string.vb_block_app_version)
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
                    threads = threadsOverride ?: result.nThreads,
                    ctxSize = result.ctxSize,
                    kvCacheQuant = null,
                    flashAttn = null,
                    npuAvailable = runCatching { detectNpuLabel() }.getOrNull() != null,
                    // Hexagon loads offload every layer (ngl 99);
                    // hybrid reports its measured partial
                    // fraction; CPU/full GPU report none rather
                    // than a guessed number.
                    offloadFraction = when (result.backend) {
                        "hexagon" -> 1.0
                        "hybrid" -> result.gpuOffloadFraction
                        else -> gpuFractionOverride
                    },
                    gpuOffloadFraction = gpuFractionOverride
                        ?: result.gpuOffloadFraction,
                    gpuLayersOffloaded = gpuLayersOffloadedOverride
                        ?: result.gpuLayersOffloaded,
                    gpuLayersTotal = gpuLayersTotalOverride
                        ?: result.gpuLayersTotal,
                    speculative = result.speculative,
                    draftModel = result.draftModel,
                    draftMax = result.draftMax,
                    draftBackend = result.draftBackend,
                    draftTokens = result.draftTokens,
                    draftAccepted = result.draftAccepted,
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
                    runType = runType,
                    durationS = result.durationS,
                ),
                results = results,
            )
        }
        return payload.getOrNull() to payload.exceptionOrNull()?.message
    }

    /** Which surface a run belongs to (user, 2026-12-18):
     *  Benchmark is the plain speed run; Auto-tune and
     *  Speculative live in Settings → Performance. The mode is
     *  explicit at the call site so leftover tool state can
     *  never turn a Benchmark run into a sweep. */
    private enum class BenchRunMode { BENCHMARK, AUTOTUNE, SPECULATIVE }

    fun runBenchmark() = run(BenchRunMode.BENCHMARK)

    fun runAutotuneTool() = run(BenchRunMode.AUTOTUNE)

    fun runSpeculativeTool() = run(BenchRunMode.SPECULATIVE)

    private fun run(mode: BenchRunMode) {
        val s = _state.value
        val path = s.selectedPath
        if (path == null) {
            _state.update { it.copy(error = container.appContext.getString(R.string.vb_select_model_first)) }
            return
        }
        if (s.running || s.sdtRunning) return
        val manualHybrid = mode == BenchRunMode.AUTOTUNE &&
            s.proMode && s.manualHybrid
        val autotune = mode == BenchRunMode.AUTOTUNE && !manualHybrid
        val speculative = mode == BenchRunMode.SPECULATIVE
        // The backend this run actually loads on. Auto-tune and
        // manual Hybrid are Hybrid by definition; Speculative
        // uses its own Settings selector; Benchmark never Hybrid.
        val effectiveBackend = when (mode) {
            BenchRunMode.AUTOTUNE -> BenchmarkBackend.HYBRID
            BenchRunMode.SPECULATIVE -> s.toolBackend
            BenchRunMode.BENCHMARK -> s.backend
                .takeIf { it != BenchmarkBackend.HYBRID }
                ?: BenchmarkBackend.CPU
        }
        if (mode == BenchRunMode.AUTOTUNE) {
            val hybrid = s.backendOptions
                .firstOrNull { it.backend == BenchmarkBackend.HYBRID }
            if (hybrid?.available != true) {
                _state.update {
                    it.copy(
                        error = container.appContext.getString(
                            if (hybrid?.unavailable ==
                                com.vibelocal.app.core.BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL
                            ) {
                                R.string.vb_backend_hybrid_bitnet
                            } else {
                                R.string.vb_backend_hybrid_unavailable
                            },
                        ),
                    )
                }
                return
            }
        }
        if (speculative) {
            if (!s.proMode || !s.speculativeEnabled) return
            val draft = s.draftPath
            if (draft.isNullOrBlank() || draft == path ||
                s.models.none { it.path == draft }
            ) {
                _state.update {
                    it.copy(
                        error = container.appContext
                            .getString(R.string.vb_speculative_pick_draft),
                    )
                }
                return
            }
            val mainModel = s.models.firstOrNull { it.path == path }
            val draftModel = s.models.firstOrNull { it.path == draft }
            if ((mainModel != null &&
                    isBitNetModel(s.modelArchitectures[mainModel.path], mainModel.name)) ||
                (draftModel != null &&
                    isBitNetModel(s.modelArchitectures[draftModel.path], draftModel.name))
            ) {
                _state.update {
                    it.copy(
                        error = container.appContext
                            .getString(R.string.vb_speculative_bitnet),
                    )
                }
                return
            }
            if (effectiveBackend == BenchmarkBackend.NPU) {
                _state.update {
                    it.copy(
                        error = container.appContext
                            .getString(R.string.vb_speculative_npu),
                    )
                }
                return
            }
        }
        // Snapshot the run's own backend into the state the
        // sweep/single paths read, so they never see the other
        // surface's selector.
        val runState = s.copy(backend = effectiveBackend)
        _state.update {
            it.copy(
                running = true, result = null, error = null,
                submitted = false, entryJson = null,
                payloadPreview = null, payloadBlockReason = null, deviceScore = null,
                queuedRetryDelivered = null,
                // Only the tool that is running clears its own
                // points; the other tool's last sweep stays.
                autotunePoints = if (mode == BenchRunMode.AUTOTUNE) {
                    emptyList()
                } else {
                    it.autotunePoints
                },
                autotuneBestKey = if (mode == BenchRunMode.AUTOTUNE) {
                    null
                } else {
                    it.autotuneBestKey
                },
                autotuneNote = if (mode == BenchRunMode.AUTOTUNE) {
                    null
                } else {
                    it.autotuneNote
                },
                autotuneStage = null,
                autotuneFastest = if (mode == BenchRunMode.AUTOTUNE) {
                    null
                } else {
                    it.autotuneFastest
                },
                autotuneCoolest = if (mode == BenchRunMode.AUTOTUNE) {
                    null
                } else {
                    it.autotuneCoolest
                },
                autotuneApplied = if (mode == BenchRunMode.AUTOTUNE) {
                    null
                } else {
                    it.autotuneApplied
                },
                speculativePoints = if (speculative) {
                    emptyList()
                } else {
                    it.speculativePoints
                },
                speculativeBestLength = if (speculative) {
                    null
                } else {
                    it.speculativeBestLength
                },
                speculativeStage = null,
                speculativeNote = if (speculative) {
                    null
                } else {
                    it.speculativeNote
                },
                // Which surface shows the result: manual Hybrid
                // is a Settings tool run even though its payload
                // run_type stays speed_test.
                resultRunType = when (mode) {
                    BenchRunMode.AUTOTUNE -> "autotune"
                    BenchRunMode.SPECULATIVE -> "speculative"
                    BenchRunMode.BENCHMARK -> "speed_test"
                },
            )
        }
        val conditionsStart = sampleConditions()
        if (autotune) {
            runAutotune(runState, path, conditionsStart)
            return
        }
        if (speculative && s.speculativeSweep) {
            runSpeculativeSweep(runState, path, conditionsStart)
            return
        }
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
            val result = container.repository.runVibeBench(
                path,
                s.budgetSecs,
                effectiveBackend,
                gpuOffloadFraction = if (effectiveBackend == BenchmarkBackend.HYBRID) {
                    s.hybridFraction
                } else {
                    null
                },
                draftPath = if (speculative) s.draftPath else null,
                draftMax = if (speculative) s.draftLength else null,
                draftBackend = if (speculative) s.draftBackend.wire else null,
            )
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
                            runType = if (speculative) {
                                "speculative"
                            } else {
                                "speed_test"
                            },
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
     * Auto-tune "Best setup" (primary Hybrid path, ~4 minutes),
     * staged so each stage narrows one variable:
     *  1. split — 0/25/50/75/100% GPU layers, 15 s probes at the
     *     engine-default thread count, interleaved order
     *     (50/0/100/25/75) against thermal drift;
     *  2. threads — the winning split at one step below/above the
     *     default thread count (8 cores: 2 and 6 around 4);
     *  3. sustained — the overall winner re-run for 60 s; those
     *     sustained numbers are the result/payload, not a burst.
     * Mitigations: discarded Hybrid warmup first (Vulkan shader
     * compile), thermal gate before every point (wait up to 60 s
     * out of serious/critical, else stop and keep what measured),
     * a cooldown back toward sweep-start temperature before each
     * thread point and the sustained run (they otherwise measure
     * on the hottest phone of the sweep and the throttled
     * sustained prefill is what gets submitted), unload between
     * points (RAM), failed point skipped. Before the winner is
     * picked, skipped points retry once and outlier points
     * (>40% workload from both neighbours, or a thread endpoint
     * with one collapsed component) retest once, sharing
     * a five-minute cap including cooldowns; both measurements
     * stay on screen and ranking collapses them (mean workload
     * when they agree, the controlled retest when they diverge;
     * worst heat either way). The submitted payload
     * conditions are sampled at the sustained point itself, not
     * at sweep start, so its thermal label is honest.
     * Fastest card = sustained winner; Coolest card = probe point
     * with the lowest end thermal state, then smallest battery
     * temperature rise. run_type "autotune", Run Score only.
     * Manual fraction choice stays Pro-only (see run()).
     */
    private fun runAutotune(
        s: VibeBenchUiState,
        path: String,
        conditionsStart: RunConditions,
    ) {
        viewModelScope.launch {
            _progress.value = 0f
            val cores = hardware?.cpuCores?.takeIf { it > 0 }
                ?: Runtime.getRuntime().availableProcessors()
            val defaultThreads = autotuneDefaultThreads(cores)
            val threadCandidates = autotuneThreadCandidates(cores)
                .filter { it != defaultThreads }
            // Cooldowns before the thread points + sustained run
            // are expected work, not progress-bar surprises.
            var totalBudgetSecs = AUTOTUNE_WARMUP_SECS +
                (AUTOTUNE_SWEEP_ORDER.size + threadCandidates.size) *
                AUTOTUNE_PROBE_SECS + AUTOTUNE_SUSTAINED_SECS +
                (threadCandidates.size + 1) *
                AUTOTUNE_COOLDOWN_EXPECTED_SECS
            val sweepStartTempC = batteryTempC()
            val ticker: Job = launch {
                var elapsedSecs = 0
                while (isActive) {
                    delay(2_000)
                    elapsedSecs += 2
                    _progress.value = (elapsedSecs.toFloat() / totalBudgetSecs)
                        .coerceIn(0f, 0.99f)
                }
            }
            container.idleTimer.touch()
            fun stageLabel(resId: Int) {
                _state.update {
                    it.copy(autotuneStage = container.appContext.getString(resId))
                }
            }
            // Shader warmup, discarded.
            stageLabel(R.string.vb_autotune_stage_warmup)
            container.repository.runVibeBench(
                path,
                AUTOTUNE_WARMUP_SECS,
                BenchmarkBackend.HYBRID,
                gpuOffloadFraction = 0.5,
                nThreads = defaultThreads,
                smallProbe = true,
            )
            container.repository.unloadModel()

            val outcomes = mutableMapOf<Pair<Double, Int>, VibeRepositoryOutcome>()
            val pointsUi = mutableListOf<AutotunePointUi>()
            var thermalStopped = false

            suspend fun runPoint(
                fraction: Double,
                threads: Int,
                budgetSecs: Int,
                stage: String,
                cooldownMaxSecs: Int = AUTOTUNE_COOLDOWN_MAX_SECS,
            ): AutotunePointUi? {
                if (stage in setOf("threads", "sustained", "retry", "retest")) {
                    // Cooldown: thread points compare against a
                    // default measured earlier on a cooler phone,
                    // and the sustained numbers are the submitted
                    // ones — both must start near sweep-start
                    // temperature, not at peak sweep heat.
                    var cooledSecs = 0
                    while (autotuneCooldownNeeded(
                            thermalState(), batteryTempC(), sweepStartTempC,
                        ) && cooledSecs < cooldownMaxSecs
                    ) {
                        stageLabel(R.string.vb_autotune_stage_cooldown)
                        delay(5_000)
                        cooledSecs += 5
                        if (cooledSecs > AUTOTUNE_COOLDOWN_EXPECTED_SECS) {
                            totalBudgetSecs += 5
                        }
                    }
                    // Restore the stage label the cooldown replaced.
                    stageLabel(
                        when (stage) {
                            "threads" -> R.string.vb_autotune_stage_threads
                            "retry" -> R.string.vb_autotune_stage_retry
                            "retest" -> R.string.vb_autotune_stage_retest
                            else -> R.string.vb_autotune_stage_sustained
                        },
                    )
                }
                var waitedSecs = 0
                while (thermalState() in setOf("serious", "critical") &&
                    waitedSecs < AUTOTUNE_THERMAL_WAIT_SECS
                ) {
                    delay(5_000)
                    waitedSecs += 5
                }
                if (thermalState() in setOf("serious", "critical")) {
                    thermalStopped = true
                    return null
                }
                val backend = autotuneBackendFor(fraction)
                val tempStart = batteryTempC()
                // Conditions at this point (after any cooldown):
                // the payload of the sustained/probe winner must
                // carry the thermal state it actually measured
                // under, not the sweep-start state.
                val pointConditions = sampleConditions()
                suspend fun attempt(budget: Int) =
                    container.repository.runVibeBench(
                        path,
                        budget,
                        backend,
                        gpuOffloadFraction =
                            if (backend == BenchmarkBackend.HYBRID) {
                                fraction
                            } else {
                                null
                            },
                        nThreads = threads,
                        smallProbe = stage != "sustained",
                    ).also {
                        // RAM: unload between attempts/points,
                        // never two resident.
                        container.repository.unloadModel()
                    }
                fun valid(result: VibeBenchResult) =
                    autotuneMeasurementValid(
                        result.complete, result.prefillTps,
                        result.decodeTps, result.prefillTokens,
                        result.decodeTokens,
                    )
                var outcome = attempt(budgetSecs)
                // Slow GPU prefill can eat a 15 s probe before
                // any measured decode window exists, yielding
                // decode 0. That is an invalid sample, not a
                // speed: re-probe once with a longer budget.
                // Sustained already has 60 s, so no re-probe.
                if (stage != "sustained" &&
                    outcome.getOrNull()?.let { !valid(it.result) } == true
                ) {
                    totalBudgetSecs += AUTOTUNE_REPROBE_SECS
                    outcome = attempt(AUTOTUNE_REPROBE_SECS)
                }
                val tempEnd = batteryTempC()
                val point = outcome.fold(
                    onSuccess = { o ->
                        if (!valid(o.result)) {
                            // Still invalid after re-probe: show
                            // skipped, never decode 0, and keep
                            // it out of ranking/outcomes.
                            AutotunePointUi(
                                fraction, null,
                                container.appContext.getString(
                                    R.string.vb_autotune_point_invalid_detail,
                                    o.result.prefillTokens,
                                    o.result.decodeTokens,
                                    o.result.prefillTps,
                                    o.result.decodeTps,
                                ),
                                threads = threads,
                                stage = stage,
                            )
                        } else {
                            outcomes[fraction to threads] =
                                VibeRepositoryOutcome(
                                    o.result, o.entryJson, pointConditions,
                                )
                            AutotunePointUi(
                                fraction, o.result,
                                threads = threads,
                                tempRiseC =
                                    if (tempStart != null && tempEnd != null) {
                                        tempEnd - tempStart
                                    } else {
                                        null
                                    },
                                thermalRank = thermalRank(),
                                stage = stage,
                            )
                        }
                    },
                    onFailure = { e ->
                        AutotunePointUi(
                            fraction, null,
                            e.message ?: container.appContext
                                .getString(R.string.common_unknown_error),
                            threads = threads,
                            stage = stage,
                        )
                    },
                )
                pointsUi += point
                _state.update {
                    it.copy(
                        autotunePoints = pointsUi.sortedWith(
                            compareBy({ p -> p.requestedFraction }, { p -> p.threads }),
                        ),
                    )
                }
                return point
            }

            // Stage 1: GPU split at default threads.
            stageLabel(R.string.vb_autotune_stage_split)
            for (fraction in AUTOTUNE_SWEEP_ORDER) {
                runPoint(fraction, defaultThreads, AUTOTUNE_PROBE_SECS, "split")
                if (thermalStopped) break
            }
            val splitWinner = fastestAutotuneSetup(
                pointsUi.mapNotNull { it.toSetup() },
            )
            // Stage 2: thread counts at the winning split.
            if (splitWinner != null && !thermalStopped) {
                stageLabel(R.string.vb_autotune_stage_threads)
                for (threads in threadCandidates) {
                    runPoint(
                        splitWinner.requestedFraction, threads,
                        AUTOTUNE_PROBE_SECS, "threads",
                    )
                    if (thermalStopped) break
                }
            }
            // End of sweep, before the winner is picked:
            // second chances under one five-minute cap
            // (cooldowns included). Skipped points retry once
            // — a transient failure/invalid sample should not
            // bias the per-SoC picture — then outlier points
            // (>40% workload away from both neighbours)
            // retest once, keeping both measurements for
            // ranking. A thermal stop earlier does not cancel
            // this: the cooldown is exactly what may clear it.
            val retryPhaseStartMs = System.currentTimeMillis()
            fun retryRemainingSecs(): Int = (
                AUTOTUNE_RETRY_PHASE_MAX_SECS -
                    (System.currentTimeMillis() - retryPhaseStartMs) / 1000
                ).toInt().coerceAtLeast(0)
            val skippedPoints = pointsUi
                .filter { it.result == null && it.stage != "sustained" }
                .distinctBy { it.requestedFraction to it.threads }
            if (skippedPoints.isNotEmpty()) {
                stageLabel(R.string.vb_autotune_stage_retry)
                totalBudgetSecs += minOf(
                    AUTOTUNE_RETRY_PHASE_MAX_SECS,
                    skippedPoints.size *
                        (AUTOTUNE_PROBE_SECS + AUTOTUNE_COOLDOWN_EXPECTED_SECS),
                )
                thermalStopped = false
                for (point in skippedPoints) {
                    if (retryRemainingSecs() <= AUTOTUNE_PROBE_SECS) break
                    runPoint(
                        point.requestedFraction, point.threads,
                        AUTOTUNE_PROBE_SECS, "retry",
                        cooldownMaxSecs = (retryRemainingSecs() -
                            AUTOTUNE_PROBE_SECS).coerceAtLeast(0),
                    )
                    if (thermalStopped) break
                }
            }
            val outlierSetups = autotuneOutlierSetups(
                pointsUi.filter { it.stage != "sustained" }
                    .mapNotNull { it.toSetup() },
            )
            if (outlierSetups.isNotEmpty() && !thermalStopped) {
                stageLabel(R.string.vb_autotune_stage_retest)
                totalBudgetSecs += minOf(
                    retryRemainingSecs(),
                    outlierSetups.size *
                        (AUTOTUNE_PROBE_SECS + AUTOTUNE_COOLDOWN_EXPECTED_SECS),
                )
                for (setup in outlierSetups) {
                    if (retryRemainingSecs() <= AUTOTUNE_PROBE_SECS) break
                    runPoint(
                        setup.requestedFraction, setup.threads,
                        AUTOTUNE_PROBE_SECS, "retest",
                        cooldownMaxSecs = (retryRemainingSecs() -
                            AUTOTUNE_PROBE_SECS).coerceAtLeast(0),
                    )
                    if (thermalStopped) break
                }
            }
            val probeSetups = pointsUi
                .filter { it.stage != "sustained" }
                .mapNotNull { it.toSetup() }
            val winner = fastestAutotuneSetup(probeSetups)
            val coolestSetup = coolestAutotuneSetup(probeSetups)
            val coolestCard = coolestSetup?.let { setup ->
                // Latest measurement of the setup (retest/retry
                // supersedes the original for display; ranking
                // already collapsed both).
                pointsUi.lastOrNull {
                    it.requestedFraction == setup.requestedFraction &&
                        it.threads == setup.threads && it.result != null
                }
            }
            if (winner == null) {
                ticker.cancel()
                _state.update {
                    it.copy(
                        running = false,
                        autotuneStage = null,
                        error = container.appContext
                            .getString(R.string.vb_autotune_failed),
                        autotuneNote = if (thermalStopped) {
                            container.appContext
                                .getString(R.string.vb_autotune_thermal_stop)
                        } else {
                            null
                        },
                    )
                }
                return@launch
            }
            // Stage 3: sustained winner. A failed/incomplete
            // sustained run falls back to the winner's probe
            // numbers with an honest note — never invented.
            val probeOutcome = outcomes[winner.requestedFraction to winner.threads]
            stageLabel(R.string.vb_autotune_stage_sustained)
            val sustainedPoint = if (thermalStopped) {
                null
            } else {
                runPoint(
                    winner.requestedFraction, winner.threads,
                    AUTOTUNE_SUSTAINED_SECS, "sustained",
                )
            }
            ticker.cancel()
            val sustainedValid = sustainedPoint?.result?.let {
                autotuneMeasurementValid(
                    it.complete, it.prefillTps, it.decodeTps,
                    it.prefillTokens, it.decodeTokens,
                )
            } == true
            val sustainedOutcome = sustainedPoint
                ?.takeIf { sustainedValid }
                ?.let { outcomes[winner.requestedFraction to winner.threads] }
            val bestOutcome = sustainedOutcome ?: probeOutcome
            if (bestOutcome == null) {
                _state.update {
                    it.copy(
                        running = false,
                        autotuneStage = null,
                        error = container.appContext
                            .getString(R.string.vb_autotune_failed),
                    )
                }
                return@launch
            }
            val result = bestOutcome.result
            val fastestCard = sustainedPoint?.takeIf { sustainedValid }
                ?: pointsUi.lastOrNull {
                    it.requestedFraction == winner.requestedFraction &&
                        it.threads == winner.threads && it.result != null
                }
            val totalLayers = outcomes.values
                .firstNotNullOfOrNull { it.result.gpuLayersTotal }
            val fractionOverride = when (winner.requestedFraction) {
                0.0 -> 0.0
                1.0 -> result.gpuOffloadFraction ?: 1.0
                else -> result.gpuOffloadFraction
            }
            val layersOffloadedOverride = when (winner.requestedFraction) {
                0.0 -> 0
                else -> result.gpuLayersOffloaded
            }
            // A setup recovered by its retry is not skipped,
            // and a setup skipped twice counts once.
            val measuredKeys = pointsUi
                .filter { it.result != null }
                .map { it.requestedFraction to it.threads }.toSet()
            val skipped = pointsUi
                .filter { it.result == null && it.stage != "sustained" }
                .map { it.requestedFraction to it.threads }
                .distinct().count { it !in measuredKeys }
            _state.update {
                it.copy(
                    running = false,
                    autotuneStage = null,
                    result = result,
                    entryJson = bestOutcome.entryJson,
                    autotuneBestKey = AutotuneBestKey(
                        winner.requestedFraction, winner.threads,
                        if (sustainedValid) "sustained" else
                            (fastestCard?.stage ?: "split"),
                    ),
                    autotuneFastest = fastestCard,
                    autotuneCoolest = coolestCard,
                    autotuneNote = when {
                        thermalStopped -> container.appContext
                            .getString(R.string.vb_autotune_thermal_stop)
                        sustainedOutcome == null -> container.appContext
                            .getString(R.string.vb_autotune_sustained_failed)
                        skipped > 0 -> container.appContext.getString(
                            R.string.vb_autotune_skipped, skipped,
                        )
                        else -> null
                    },
                )
            }
            viewModelScope.launch {
                val (preview, blockReason) = buildPayload(
                    result,
                    bestOutcome.entryJson,
                    // Sustained/probe point conditions, not sweep
                    // start: the thermal label must describe the
                    // measurement being submitted.
                    bestOutcome.conditions ?: conditionsStart,
                    runModel = s.models.firstOrNull { it.path == path },
                    runTier = BenchmarkTier.AUTOTUNE,
                    runType = "autotune",
                    gpuFractionOverride = fractionOverride,
                    gpuLayersOffloadedOverride = layersOffloadedOverride,
                    gpuLayersTotalOverride = result.gpuLayersTotal ?: totalLayers,
                    threadsOverride = winner.threads,
                )
                _state.update {
                    if (it.result === result) {
                        it.copy(payloadPreview = preview, payloadBlockReason = blockReason)
                    } else {
                        it
                    }
                }
            }
            viewModelScope.launch {
                _state.update { it.copy(queuedCount = container.deviceBenchmark.queued().size) }
            }
            container.idleTimer.arm()
            viewModelScope.launch {
                container.benchmarkHistory.add(result)
                refreshHistory()
            }
        }
    }


    /**
     * Speculative draft-length sweep (Pro): 15 s probes at
     * lengths 2/4/6/8 (interleaved 4/8/2/6 against thermal
     * drift), then the winner re-runs sustained for 60 s and
     * those numbers are the result. run_type "speculative",
     * Run Score only — a draft config is never the Device
     * Score reference. Failed points are skipped honestly;
     * a failed sustained run falls back to the winner probe
     * with a note. Thermal gate before every point.
     */
    private fun runSpeculativeSweep(
        s: VibeBenchUiState,
        path: String,
        conditionsStart: RunConditions,
    ) {
        viewModelScope.launch {
            _progress.value = 0f
            var totalBudgetSecs =
                SPECULATIVE_DRAFT_LENGTHS.size * AUTOTUNE_PROBE_SECS +
                    AUTOTUNE_SUSTAINED_SECS +
                    AUTOTUNE_COOLDOWN_EXPECTED_SECS
            val sweepStartTempC = batteryTempC()
            val ticker: Job = launch {
                var elapsedSecs = 0
                while (isActive) {
                    delay(2_000)
                    elapsedSecs += 2
                    _progress.value = (elapsedSecs.toFloat() / totalBudgetSecs)
                        .coerceIn(0f, 0.99f)
                }
            }
            container.idleTimer.touch()
            val outcomes = mutableMapOf<Int, VibeRepositoryOutcome>()
            val pointsUi = mutableListOf<SpeculativePointUi>()
            var thermalStopped = false

            suspend fun runPoint(
                draftMax: Int,
                budgetSecs: Int,
                stage: String,
            ): SpeculativePointUi? {
                if (stage == "sustained") {
                    // Same cooldown as Auto-tune: the sustained
                    // numbers are the submitted ones and must not
                    // measure at peak sweep heat.
                    var cooledSecs = 0
                    while (autotuneCooldownNeeded(
                            thermalState(), batteryTempC(), sweepStartTempC,
                        ) && cooledSecs < AUTOTUNE_COOLDOWN_MAX_SECS
                    ) {
                        _state.update {
                            it.copy(
                                speculativeStage = container.appContext
                                    .getString(
                                        R.string.vb_autotune_stage_cooldown,
                                    ),
                            )
                        }
                        delay(5_000)
                        cooledSecs += 5
                        if (cooledSecs > AUTOTUNE_COOLDOWN_EXPECTED_SECS) {
                            totalBudgetSecs += 5
                        }
                    }
                }
                var waitedSecs = 0
                while (thermalState() in setOf("serious", "critical") &&
                    waitedSecs < AUTOTUNE_THERMAL_WAIT_SECS
                ) {
                    delay(5_000)
                    waitedSecs += 5
                }
                if (thermalState() in setOf("serious", "critical")) {
                    thermalStopped = true
                    return null
                }
                _state.update {
                    it.copy(
                        speculativeStage = container.appContext.getString(
                            if (stage == "sustained") {
                                R.string.vb_speculative_stage_sustained
                            } else {
                                R.string.vb_speculative_stage_probe
                            },
                            draftMax,
                        ),
                    )
                }
                val pointConditions = sampleConditions()
                val outcome = container.repository.runVibeBench(
                    path,
                    budgetSecs,
                    s.backend,
                    gpuOffloadFraction =
                        if (s.backend == BenchmarkBackend.HYBRID) {
                            s.hybridFraction
                        } else {
                            null
                        },
                    draftPath = s.draftPath,
                    draftMax = draftMax,
                    draftBackend = s.draftBackend.wire,
                    smallProbe = stage != "sustained",
                )
                container.repository.unloadModel()
                val point = outcome.fold(
                    onSuccess = { o ->
                        outcomes[draftMax] = VibeRepositoryOutcome(
                            o.result, o.entryJson, pointConditions,
                        )
                        SpeculativePointUi(draftMax, o.result, stage = stage)
                    },
                    onFailure = { e ->
                        SpeculativePointUi(
                            draftMax,
                            null,
                            e.message ?: container.appContext
                                .getString(R.string.common_unknown_error),
                            stage = stage,
                        )
                    },
                )
                pointsUi += point
                _state.update {
                    it.copy(
                        speculativePoints =
                            pointsUi.sortedBy { p -> p.draftMax },
                    )
                }
                return point
            }

            for (draftMax in listOf(4, 8, 2, 6)) {
                runPoint(draftMax, AUTOTUNE_PROBE_SECS, "probe")
                if (thermalStopped) break
            }
            val winner = bestSpeculativePoint(
                pointsUi.mapNotNull { it.toPoint() },
            )
            if (winner == null) {
                ticker.cancel()
                _state.update {
                    it.copy(
                        running = false,
                        speculativeStage = null,
                        error = container.appContext
                            .getString(R.string.vb_speculative_failed),
                        speculativeNote = if (thermalStopped) {
                            container.appContext
                                .getString(R.string.vb_autotune_thermal_stop)
                        } else {
                            null
                        },
                    )
                }
                return@launch
            }
            val probeOutcome = outcomes[winner.draftMax]
            val sustainedPoint = if (thermalStopped) {
                null
            } else {
                runPoint(
                    winner.draftMax,
                    AUTOTUNE_SUSTAINED_SECS,
                    "sustained",
                )
            }
            ticker.cancel()
            val sustainedOutcome = sustainedPoint
                ?.takeIf { it.result?.complete == true }
                ?.let { outcomes[winner.draftMax] }
            val bestOutcome = sustainedOutcome ?: probeOutcome
            if (bestOutcome == null) {
                _state.update {
                    it.copy(
                        running = false,
                        speculativeStage = null,
                        error = container.appContext
                            .getString(R.string.vb_speculative_failed),
                    )
                }
                return@launch
            }
            val result = bestOutcome.result
            val skipped = pointsUi.count {
                it.result == null && it.stage != "sustained"
            }
            _state.update {
                it.copy(
                    running = false,
                    speculativeStage = null,
                    result = result,
                    entryJson = bestOutcome.entryJson,
                    speculativeBestLength = winner.draftMax,
                    speculativeNote = when {
                        thermalStopped -> container.appContext
                            .getString(R.string.vb_autotune_thermal_stop)
                        sustainedOutcome == null ->
                            container.appContext.getString(
                                R.string.vb_speculative_sustained_failed,
                            )
                        skipped > 0 -> container.appContext.getString(
                            R.string.vb_autotune_skipped, skipped,
                        )
                        else -> null
                    },
                )
            }
            // Applying the winner as the chat draft length is
            // the user's explicit choice in Pro settings; the
            // sweep itself changes no defaults.
            viewModelScope.launch {
                val (preview, blockReason) = buildPayload(
                    result,
                    bestOutcome.entryJson,
                    bestOutcome.conditions ?: conditionsStart,
                    runModel = s.models.firstOrNull { it.path == path },
                    runTier = BenchmarkTier.AUTOTUNE,
                    runType = "speculative",
                )
                _state.update {
                    if (it.result === result) {
                        it.copy(
                            payloadPreview = preview,
                            payloadBlockReason = blockReason,
                        )
                    } else {
                        it
                    }
                }
            }
            viewModelScope.launch {
                _state.update {
                    it.copy(
                        queuedCount =
                            container.deviceBenchmark.queued().size,
                    )
                }
            }
            container.idleTimer.arm()
            viewModelScope.launch {
                container.benchmarkHistory.add(result)
                refreshHistory()
            }
        }
    }

    private data class VibeRepositoryOutcome(
        val result: VibeBenchResult,
        val entryJson: String?,
        /** Conditions sampled at this point's start (sweeps);
         *  null for single runs, whose conditions are the run's. */
        val conditions: RunConditions? = null,
    )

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
                    // Auto-tune and manual Hybrid are Run Score
                    // only, whatever kind the server echoes.
                    deviceScore = if (outcome.isSuccess) {
                        outcome.getOrNull()?.let { score ->
                            if (s.resultRunType == "autotune" ||
                                s.resultRunType == "speculative" ||
                                s.result?.speculative == true ||
                                s.result?.backend == "hybrid"
                            ) {
                                score.copy(kind = "run")
                            } else {
                                score
                            }
                        }
                    } else {
                        null
                    },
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
        const val AUTOTUNE_THERMAL_WAIT_SECS = 60

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                VibeBenchViewModel(app.container)
            }
        }
    }
}