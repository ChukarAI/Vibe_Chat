package com.vibelocal.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.os.Build
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.core.DeviceSpeedStat
import com.vibelocal.app.data.DownloadController
import com.vibelocal.app.util.DeviceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** UI state for the onboarding model step. */
data class OnboardingUiState(
    /** True while the first hardware scan / model listing runs. */
    val loading: Boolean = true,
    /** Free RAM in MB, from the real device scan; null when unknown. */
    val ramFreeMb: Long? = null,
    /** Total RAM in MB, from the real device scan; null when unknown. */
    val ramTotalMb: Long? = null,
    /**
     * RAM-bucket tier id from the scan (`ram_4` … `ram_16_plus`); empty
     * when the phone is below the ~3.5 GiB floor and gets no recommendation.
     */
    val tier: String = "",
    /** Scan failure message, if the fit check could not run. */
    val error: String? = null,
    /** Filenames of catalog models already in the models folder. */
    val downloadedFilenames: Set<String> = emptySet(),
    /** The model whose download just finished (for the strip). */
    val lastCompletedName: String? = null,
    /** A download error to surface on the step, if any. */
    val downloadError: String? = null,
    /** Real device identity shown on the consent step: exactly
     *  what would be sent to the Vibe Bench server, nothing
     *  else. Read from Build / the SoC table, never invented. */
    val deviceModel: String = Build.MODEL ?: "",
    val deviceLabel: String = DeviceProfile.deviceLabel,
    val socChip: String? = DeviceProfile.socChip(),
    /** True only after the user tapped "Check my phone" and
     *  the hardware-matrix request finished (rows or none). */
    val communityChecked: Boolean = false,
    val communityLoading: Boolean = false,
    /** Community speed/score rows for this phone, empty when
     *  unchecked or when the server has no row yet. */
    val communityStats: List<DeviceSpeedStat> = emptyList(),
    /** On-device model paths by filename (for Auto-tune). */
    val downloadedPaths: Map<String, String> = emptyMap(),
)

class OnboardingViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    /** Live download states, keyed by filename (see DownloadController). */
    val downloads: StateFlow<Map<String, DownloadController.DownloadState>> =
        container.downloads.states

    private var loaded = false
    private var observedDone = emptySet<String>()

    init {
        // When a download finishes, the file lands in the models folder:
        // refresh the on-device list so its row flips to "Use {{name}}"
        // and the strip can say "{{name}} is ready".
        viewModelScope.launch {
            downloads.collect { states ->
                val doneNow = states
                    .filterValues { it.status == DownloadController.Status.DONE }
                    .keys
                val fresh = doneNow - observedDone
                if (fresh.isNotEmpty()) {
                    observedDone = doneNow
                    val name = MOBILE_CATALOG_ANDROID
                        .firstOrNull { it.filename in fresh }?.name
                    refreshDownloaded()
                    if (name != null) {
                        _state.update { it.copy(lastCompletedName = name) }
                    }
                }
            }
        }
    }

    /** Hardware scan + on-device model listing; safe to call repeatedly. */
    fun load() {
        if (loaded) return
        loaded = true
        viewModelScope.launch {
            val result = container.repository.scanHardware()
            refreshDownloaded()
            result.fold(
                onSuccess = { info ->
                    _state.update {
                        it.copy(
                            loading = false,
                            ramFreeMb = info.ramFreeMb,
                            ramTotalMb = info.ramTotalMb,
                            tier = info.tier,
                            error = null,
                        )
                    }
                },
                onFailure = { exception ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = exception.message
                                ?: container.appContext.getString(R.string.onboarding_scan_failed),
                        )
                    }
                },
            )
        }
    }

    fun refreshDownloaded() {
        viewModelScope.launch(Dispatchers.IO) {
            val models = runCatching { container.dataDirs.listModels() }
                .getOrDefault(emptyList())
            _state.update {
                it.copy(
                    downloadedFilenames = models.map { m -> m.name }.toSet(),
                    downloadedPaths = models.associate { m -> m.name to m.path },
                )
            }
        }
    }

    /**
     * The consent-gated community check: sends ONLY the device
     * model code and chip name shown on the consent step to the
     * Vibe Bench hardware matrix, and keeps the returned
     * speed/score rows for the model and Auto-tune steps.
     * Called from the user's explicit tap, never automatically.
     */
    fun checkCommunity() {
        if (_state.value.communityLoading || _state.value.communityChecked) return
        _state.update { it.copy(communityLoading = true) }
        viewModelScope.launch {
            val stats = container.deviceBenchmark.deviceStats(
                _state.value.deviceModel,
                _state.value.socChip ?: "",
            )
            _state.update {
                it.copy(
                    communityLoading = false,
                    communityChecked = true,
                    communityStats = stats,
                )
            }
        }
    }

    /** Community row for a catalog entry, exact repo+quant. */
    fun statFor(entry: MobileCatalogEntry): DeviceSpeedStat? =
        _state.value.communityStats.firstOrNull {
            it.matchesCatalog(entry.repo, entry.quant)
        }

    /** On-device path of a downloaded catalog entry, if any. */
    fun modelPath(entry: MobileCatalogEntry): String? =
        _state.value.downloadedPaths[entry.filename]

    /**
     * Short survey -> the real profile the model reads: picks
     * merge into interests, the answer style into notes, the
     * name into call-name only when it is still blank. Local
     * only; nothing is uploaded.
     */
    fun saveSurvey(name: String, picks: List<String>, style: String?) {
        viewModelScope.launch {
            runCatching {
                val profile = container.profile.load()
                container.profile.save(
                    profile.copy(
                        callName = profile.callName.ifBlank { name.trim() },
                        interests = mergeInterests(profile.interests, picks),
                        notes = mergeStyleNote(profile.notes, style),
                    ),
                )
            }
        }
    }

    fun isDownloaded(entry: MobileCatalogEntry): Boolean =
        entry.filename in _state.value.downloadedFilenames

    /**
     * RAM the device needs free to load this model: the whole file
     * (model + mmproj for vision) plus the engine's 512 MB safety margin.
     */
    fun ramNeedMb(entry: MobileCatalogEntry): Long =
        entry.totalSizeBytes / (1024 * 1024) + 512

    /** True when the device's free RAM covers the model's need. */
    fun fits(entry: MobileCatalogEntry): Boolean? {
        val free = _state.value.ramFreeMb ?: return null
        return ramNeedMb(entry) <= free
    }

    /**
     * Starts the download for an entry: the model file, then the vision
     * projector when the entry has one. Returns an error message when the
     * model itself could not start; a projector that is already on disk
     * (or fails to start) never blocks the model download.
     */
    fun download(entry: MobileCatalogEntry): String? {
        val error = container.downloads.start(entry.toCandidate(container.appContext))
        if (error != null) {
            _state.update { it.copy(downloadError = error) }
            return error
        }
        _state.update { it.copy(lastCompletedName = null, downloadError = null) }
        entry.toMmprojCandidate()?.let { container.downloads.start(it) }
        return null
    }

    fun cancelDownload(filename: String) {
        container.downloads.cancel(filename)
    }

    fun clearDownloadError() {
        _state.update { it.copy(downloadError = null) }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            OnboardingViewModel(container) as T
    }
}
