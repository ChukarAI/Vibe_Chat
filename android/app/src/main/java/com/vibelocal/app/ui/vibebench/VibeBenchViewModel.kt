package com.vibelocal.app.ui.vibebench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import android.os.Build
import com.vibelocal.app.core.BenchmarkConditions
import com.vibelocal.app.core.BenchmarkConfig
import com.vibelocal.app.core.BenchmarkModelIdentity
import com.vibelocal.app.core.BenchmarkResults
import com.vibelocal.app.core.BenchmarkTier
import com.vibelocal.app.core.DeviceBenchmarkPayload
import com.vibelocal.app.core.DeviceIdentity
import com.vibelocal.app.core.DeviceSpeedStat
import com.vibelocal.app.core.HardwareInfo
import com.vibelocal.app.core.QueuedSubmission
import com.vibelocal.app.util.DeviceProfile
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
    val selectedPath: String? = null,
    val running: Boolean = false,
    val elapsedSecs: Int = 0,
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
    /** Exact payload v2 JSON shown to the user before submission. */
    val payloadPreview: String? = null,
    val queuedCount: Int = 0,
    val deviceStats: List<DeviceSpeedStat> = emptyList(),
)

class VibeBenchViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(VibeBenchUiState())
    val state: StateFlow<VibeBenchUiState> = _state.asStateFlow()

    /** Cached hardware scan used to enrich submitted entries. */
    private var hardware: HardwareInfo? = null

    init {
        refreshModels()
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
    }

    fun select(path: String) {
        _state.update { it.copy(selectedPath = path) }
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

    fun retryQueued() {
        viewModelScope.launch {
            container.deviceBenchmark.retryQueued()
            _state.update { it.copy(queuedCount = container.deviceBenchmark.queued().size) }
        }
    }

    private suspend fun buildPayload(result: VibeBenchResult): String? {
        val results = BenchmarkResults(
            prefillTokS = result.prefillTps,
            decodeTokS = result.decodeTps,
            ttftMs = result.ttftMs,
            peakRamMb = result.peakRamMb.toDouble(),
            decodeTokens = result.decodeTokens,
            prefillTokens = result.prefillTokens,
        )
        if (!results.complete) return null
        val hw = hardware
        val selected = _state.value.models.firstOrNull { it.path == _state.value.selectedPath }
        return DeviceBenchmarkPayload.build(
            installId = container.deviceBenchmark.installId(),
            runUuid = UUID.randomUUID().toString(),
            tier = _state.value.tier,
            device = DeviceIdentity(
                deviceModel = Build.MODEL ?: "unknown",
                deviceName = DeviceProfile.deviceLabel,
                socChip = hw?.cpuModel ?: "unknown",
                ramGb = ((hw?.ramTotalMb ?: 0L) / 1024).toInt(),
                osVersion = Build.VERSION.RELEASE ?: "unknown",
                appVersion = runCatching {
                    container.appContext.packageManager
                        .getPackageInfo(container.appContext.packageName, 0).versionName
                }.getOrNull() ?: "unknown",
                engineBuild = result.engine,
            ),
            config = BenchmarkConfig(
                backend = result.backend,
                engine = result.engine,
                threads = null,
                ctxSize = null,
                kvCacheQuant = null,
                flashAttn = null,
                npuAvailable = false,
                offloadFraction = null,
            ),
            model = BenchmarkModelIdentity(
                modelId = null,
                filename = selected?.name ?: result.model,
                quant = null,
                ggufSha256Prefix = null,
                fileSizeBytes = selected?.sizeBytes ?: 0L,
                architecture = null,
            ),
            conditions = BenchmarkConditions(
                batteryPctStart = null,
                charging = null,
                thermalStateStart = null,
                thermalStateEnd = null,
                durationS = result.durationS,
            ),
            results = results,
        )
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
            it.copy(running = true, elapsedSecs = 0, result = null, error = null, submitted = false, entryJson = null)
        }
        viewModelScope.launch {
            val ticker: Job = launch {
                while (isActive) {
                    delay(1_000)
                    _state.update { st -> st.copy(elapsedSecs = st.elapsedSecs + 1) }
                }
            }
            container.idleTimer.touch()
            val result = container.repository.runVibeBench(path, s.budgetSecs)
            ticker.cancel()
            result.fold(
                onSuccess = { outcome ->
                    val preview = buildPayload(outcome.result)
                    _state.update {
                        it.copy(running = false, result = outcome.result, entryJson = outcome.entryJson, payloadPreview = preview)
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
                it.copy(error = container.appContext.getString(R.string.vb_run_incomplete))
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