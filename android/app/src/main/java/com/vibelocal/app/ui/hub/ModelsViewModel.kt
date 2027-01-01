package com.vibelocal.app.ui.hub

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.ui.common.localizedErrorCause
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.GridApiProvider
import com.vibelocal.app.core.InspectExportFormat
import com.vibelocal.app.core.inspectExportStem
import com.vibelocal.app.core.renderInspectExport
import com.vibelocal.app.core.ModelCandidate
import com.vibelocal.app.core.MmprojMatch
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.formatGridApiProviders
import com.vibelocal.app.core.normalizeGridCapability
import com.vibelocal.app.core.parseGridApiProviders
import com.vibelocal.app.data.DataDirManager
import com.vibelocal.app.data.DownloadController
import com.vibelocal.app.data.HfApi
import com.vibelocal.app.data.HfFile
import com.vibelocal.app.data.HfModel
import com.vibelocal.app.data.HfSort
import com.vibelocal.app.ui.onboarding.MobileCatalogEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ModelsUiState(
    val models: List<ModelFile> = emptyList(),
    /** Current models folder: path, where it came from, usable or not. */
    val folderInfo: DataDirManager.ModelsFolderInfo? = null,
    val downloads: List<DownloadController.DownloadState> = emptyList(),
    val searchQuery: String = "",
    val searchSort: HfSort = HfSort.DOWNLOADS,
    val searchResults: List<HfModel> = emptyList(),
    val searching: Boolean = false,
    val searchError: String? = null,
    val searchNeedsToken: Boolean = false,
    val detailRepoId: String? = null,
    val detailFiles: List<HfFile> = emptyList(),
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val detailNeedsToken: Boolean = false,
    val inspectJson: String? = null,
    val inspectError: String? = null,
    /** Display path of the last Inspect export, when saved. */
    val inspectExportedPath: String? = null,
    val inspectExportFailed: Boolean = false,
    val message: String? = null,
    val remoteHost: String = "",
    val remoteToken: String = "",
    /** API providers (Models → API tab). Same store as
     * Settings → API providers and the Grid screen. */
    val apiProviders: List<GridApiProvider> = emptyList(),
    /** A local import that found a model with the same name already. */
    val importConflict: ImportConflict? = null,
    /** Curated-catalog search text (local filter, no network). */
    val catalogQuery: String = "",
    /** Hide catalog entries that need more RAM than the phone has free. */
    val catalogFitOnly: Boolean = false,
    /** Free RAM in MB, read from ActivityManager (the fit check input). */
    val freeRamMb: Long = 0L,
    /** "Load a model from a file…" status: message + 0..1 copy progress,
     * null when idle. Shown while a USB/SD file loads or copies. */
    val fileLoadMessage: String? = null,
    val fileLoadProgress: Float? = null,
    /** Community measured speed on this device, by model repo id.
     *  Empty until the server has rows for this device — never faked. */
    val deviceStats: List<com.vibelocal.app.core.DeviceSpeedStat> = emptyList(),
    /** Public Vibe Bench quality ranks, matched by repo + quant. */
    val vibeBenchRanks: List<com.vibelocal.app.core.VibeBenchRank> = emptyList(),
    /** Models catalog: exact measured Vibe Bench configs only,
     * resolved to their real Hugging Face files. Never the old
     * static catalog and never an estimated leaderboard row. */
    val catalogEntries: List<MobileCatalogEntry> = emptyList(),
    val catalogLoading: Boolean = true,
    val catalogLoadFailed: Boolean = false,
)

/** A picked file whose name collides with an existing model. */
data class ImportConflict(val uri: Uri, val filename: String)

enum class ImportChoice { REPLACE, KEEP_BOTH, CANCEL }

class ModelsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(
        ModelsUiState(
            remoteHost = container.prefs.remoteHost,
            apiProviders = parseGridApiProviders(
                container.prefs.gridApiProviders,
            ),
            folderInfo = container.dataDirs.modelsFolderInfo(),
        ),
    )
    val state: StateFlow<ModelsUiState> = _state.asStateFlow()

    private val hf = container.hfApi

    /** The in-flight search / detail request; a new one cancels the old so
     *  a slow earlier response can never overwrite fresher results. */
    private var searchJob: Job? = null
    private var detailJob: Job? = null

    init {
        refreshModels()
        refreshFreeRam()
        viewModelScope.launch {
            val stats = container.deviceBenchmark.deviceStats(
                android.os.Build.MODEL ?: "",
                "",
            )
            if (stats.isNotEmpty()) _state.update { it.copy(deviceStats = stats) }
        }
        viewModelScope.launch {
            val ranks = container.deviceBenchmark.vibeBenchRanks()
            if (ranks.isNotEmpty()) {
                _state.update { it.copy(vibeBenchRanks = ranks) }
            }
        }
        viewModelScope.launch { loadBenchmarkCatalog() }
        viewModelScope.launch {
            container.downloads.states.collect { states ->
                _state.update {
                    it.copy(downloads = states.values.sortedBy { d -> d.filename.lowercase() })
                }
            }
        }
    }

    private fun catalogCacheFile() =
        File(container.dataDirs.dataDirPath, "vibe_bench_catalog_cache.json")

    private suspend fun cachedCatalog(): List<MobileCatalogEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray(catalogCacheFile().readText())
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id")
                    val size = o.optLong("sizeBytes", 0L)
                    if (!id.contains("/") || size <= 0) {
                        null
                    } else {
                        MobileCatalogEntry(
                            id = id,
                            name = o.optString("name").ifBlank {
                                id.substringBeforeLast("/").substringAfterLast("/")
                            },
                            descriptionRes = R.string.models_benchmarked_desc,
                            sizeBytes = size,
                            mmprojId = o.optString("mmprojId")
                                .takeIf { it.isNotBlank() },
                            mmprojSizeBytes = o.optLong("mmprojSizeBytes")
                                .takeIf { it > 0 },
                            forceCpu = false,
                            supportsThinking = o.optBoolean("supportsThinking"),
                            badges = o.optJSONArray("badges")?.let { badges ->
                                (0 until badges.length()).mapNotNull {
                                    badges.optString(it).takeIf { b -> b.isNotBlank() }
                                }
                            } ?: emptyList(),
                            isOnboarding = false,
                            sha256 = o.optString("sha256").takeIf { it.isNotBlank() },
                            paramsLabel = o.optString("paramsLabel")
                                .takeIf { it.isNotBlank() },
                            quantLabel = o.optString("quantLabel")
                                .takeIf { it.isNotBlank() },
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

    private suspend fun cacheCatalog(entries: List<MobileCatalogEntry>) =
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray()
                entries.forEach { entry ->
                    arr.put(
                        JSONObject()
                            .put("id", entry.id)
                            .put("name", entry.name)
                            .put("sizeBytes", entry.sizeBytes)
                            .put("supportsThinking", entry.supportsThinking)
                            .put("badges", JSONArray(entry.badges))
                            .put("sha256", entry.sha256 ?: "")
                            .put("paramsLabel", entry.paramsLabel ?: "")
                            .put("quantLabel", entry.quantLabel ?: "")
                            .put("mmprojId", entry.mmprojId ?: "")
                            .put(
                                "mmprojSizeBytes",
                                entry.mmprojSizeBytes ?: 0L,
                            ),
                    )
                }
                catalogCacheFile().writeText(arr.toString())
            }
            Unit
        }

    /**
     * Builds the Models catalog from the live public Vibe Bench
     * leaderboard only. Each measured config is resolved against
     * its Hugging Face repo so the card shows the exact file's
     * real size and SHA-256; a config whose file cannot be
     * resolved is left out rather than shown with invented data.
     * The last resolved catalog is cached for offline opening;
     * a successful refresh replaces it wholesale, so a model
     * removed from the leaderboard leaves the catalog too.
     */
    private suspend fun loadBenchmarkCatalog() {
        val cached = cachedCatalog()
        if (cached.isNotEmpty()) {
            _state.update {
                it.copy(catalogEntries = cached, catalogLoading = false)
            }
        }
        val configs = container.deviceBenchmark.vibeBenchCatalogConfigs()
        if (configs.isEmpty()) {
            _state.update {
                it.copy(
                    catalogLoading = false,
                    catalogLoadFailed = cached.isEmpty(),
                )
            }
            return
        }
        val filesByRepo = configs.map { it.modelId }.distinct()
            .associateWith { repo ->
                hf.modelFiles(repo, hfToken()).getOrNull()?.files
                    ?.associateBy { it.filename } ?: emptyMap()
            }
        val entries = configs.mapNotNull { config ->
            val file = filesByRepo[config.modelId]?.get(config.filename)
                ?: return@mapNotNull null
            val size = file.sizeBytes?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val name = config.modelId.substringAfterLast("/")
                .removeSuffix("-GGUF").removeSuffix("_GGUF")
                .removeSuffix("-gguf").removeSuffix("_gguf")
            // Multimodal configs (LFM3-Omni, VL families) need
            // their mmproj projector from the same repo, or the
            // downloaded model can never see images. Pair with
            // the same conservative matcher the loader uses.
            val repoFiles = filesByRepo[config.modelId].orEmpty()
            val mmprojName = MmprojMatch.findFor(
                config.filename,
                repoFiles.keys.toList(),
            )
            val mmprojFile = mmprojName?.let { repoFiles[it] }
            MobileCatalogEntry(
                id = "${config.modelId}/${config.filename}",
                name = name,
                descriptionRes = R.string.models_benchmarked_desc,
                sizeBytes = size,
                mmprojId = mmprojName?.let {
                    "${config.modelId}/$it"
                },
                mmprojSizeBytes = mmprojFile?.sizeBytes
                    ?.takeIf { it > 0 },
                forceCpu = false,
                supportsThinking = config.supportsThinking,
                badges = listOfNotNull(
                    config.quant,
                    "vision".takeIf { mmprojName != null },
                    "thinking".takeIf { config.supportsThinking },
                ),
                isOnboarding = false,
                sha256 = file.sha256,
                paramsLabel = config.totalParamsB?.let {
                    "%.1fB".format(java.util.Locale.US, it)
                },
                quantLabel = config.quant,
            )
        }
        if (entries.isEmpty()) {
            _state.update {
                it.copy(
                    catalogLoading = false,
                    catalogLoadFailed = cached.isEmpty(),
                )
            }
            return
        }
        val complete = entries.size == configs.size
        val shown = if (complete) {
            entries
        } else {
            entries + cached.filter { c -> entries.none { it.id == c.id } }
        }
        if (complete) cacheCatalog(entries)
        _state.update {
            it.copy(
                catalogEntries = shown,
                catalogLoading = false,
                catalogLoadFailed = false,
            )
        }
    }

    /** Free RAM for the catalog fit check (spec §2.3 "Only show models
     * that fit"). Read on entry and on refresh; a download does not
     * change it, but a model load does. */
    fun refreshFreeRam() {
        val am = container.appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        _state.update { it.copy(freeRamMb = info.availMem / (1024L * 1024L)) }
    }

    fun setCatalogQuery(query: String) {
        _state.update { it.copy(catalogQuery = query) }
    }

    fun setCatalogFitOnly(fitOnly: Boolean) {
        _state.update { it.copy(catalogFitOnly = fitOnly) }
    }

    /** True when the catalog entry's estimated RAM need fits in free RAM. */
    fun entryFits(entry: MobileCatalogEntry): Boolean =
        entry.totalSizeBytes / (1024L * 1024L) + 512L <= _state.value.freeRamMb

    /**
     * Downloads a curated-catalog entry (and its mmproj when
     * [withVision] and one exists). The candidate URL is the Hugging
     * Face resolve URL for the catalog file, so the DownloadController's
     * https://huggingface.co/ trust check passes. With [useMagnet]
     * the model file comes from the entry's magnet URI instead;
     * the mmproj still comes from Hugging Face.
     */
    fun downloadCatalogEntry(
        entry: MobileCatalogEntry,
        withVision: Boolean,
        useMagnet: Boolean = false,
    ) {
        val source = if (useMagnet) {
            DownloadController.DownloadSource.MAGNET
        } else {
            DownloadController.DownloadSource.HUGGING_FACE
        }
        val error = container.downloads.start(entry.toCandidate(container.appContext), source)
        if (error != null) {
            _state.update { it.copy(message = error) }
            return
        }
        if (withVision) {
            entry.toMmprojCandidate()?.let { mmproj ->
                container.downloads.start(mmproj)
            }
        }
    }

    /** Downloads only the missing mmproj for an already-downloaded
     * catalog model, so a vision model fetched before pairing (or
     * whose projector download failed) is not a dead end. */
    fun downloadCatalogMmproj(entry: MobileCatalogEntry) {
        val mmproj = entry.toMmprojCandidate() ?: return
        val error = container.downloads.start(mmproj)
        if (error != null) {
            _state.update { it.copy(message = error) }
        }
    }

    /**
     * Downloads a model from a user-pasted magnet link, saved as
     * [filename]. [sha256] may be empty (piece hashes still
     * verify). A refusal surfaces in [ModelsUiState.message].
     */
    fun addMagnet(magnetUri: String, filename: String, sha256: String) {
        val error = container.downloads.startMagnet(magnetUri, filename, sha256)
        if (error != null) {
            _state.update { it.copy(message = error) }
        }
    }

    fun refreshModels() {
        // Re-read the remote host/token too: they can change in the
        // Settings screen or in this screen's remote-server dialog while
        // this ViewModel lives. The folder is re-resolved as well: the
        // permission can change in system Settings and a drive can be
        // unplugged at any time — and a .gguf dropped into the folder
        // by hand appears here, because listModels() re-reads the
        // folder on every call.
        _state.update {
            it.copy(
                models = container.repository.listModels(),
                folderInfo = container.dataDirs.modelsFolderInfo(),
                remoteHost = container.prefs.remoteHost,
                remoteToken = container.prefs.remoteToken,
                apiProviders = parseGridApiProviders(
                    container.prefs.gridApiProviders,
                ),
            )
        }
    }

    /** Persists a folder picked with the SAF folder picker. */
    fun useModelsFolder(uri: Uri) {
        val ok = container.dataDirs.useModelsFolder(uri)
        refreshModels()
        if (!ok) {
            _state.update {
                it.copy(message = container.appContext.getString(R.string.models_folder_pick_failed))
            }
        }
    }

    /** Drops the custom models folder; the default precedence applies. */
    fun clearModelsFolder() {
        container.dataDirs.clearModelsFolder()
        refreshModels()
    }

    // ---------------------------------------------------------------- search

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setSearchSort(sort: HfSort) {
        _state.update { it.copy(searchSort = sort) }
        search()
    }

    fun search() {
        val query = _state.value.searchQuery.trim()
        if (query.isEmpty()) return
        val sort = _state.value.searchSort
        _state.update { it.copy(searching = true, searchError = null, searchNeedsToken = false) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val result = hf.searchModels(query, sort, token = hfToken())
            result.fold(
                onSuccess = { models ->
                    _state.update { it.copy(searching = false, searchResults = models) }
                },
                onFailure = { e ->
                    val needsToken = e.message == "HF_TOKEN_REQUIRED"
                    _state.update {
                        it.copy(
                            searching = false,
                            searchResults = emptyList(),
                            searchNeedsToken = needsToken,
                            searchError = if (needsToken) null else localizedErrorCause(container.appContext, e.message),
                        )
                    }
                },
            )
        }
    }

    // ---------------------------------------------------------------- detail

    fun openDetail(repoId: String) {
        _state.update {
            it.copy(detailRepoId = repoId, detailFiles = emptyList(), detailError = null, detailNeedsToken = false, detailLoading = true)
        }
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            val result = hf.modelFiles(repoId, hfToken())
            result.fold(
                onSuccess = { detail ->
                    _state.update { it.copy(detailLoading = false, detailFiles = detail.files) }
                },
                onFailure = { e ->
                    val needsToken = e.message == "HF_TOKEN_REQUIRED"
                    _state.update {
                        it.copy(
                            detailLoading = false,
                            detailNeedsToken = needsToken,
                            detailError = if (needsToken) null else localizedErrorCause(container.appContext, e.message),
                        )
                    }
                },
            )
        }
    }

    fun closeDetail() {
        _state.update { it.copy(detailRepoId = null, detailFiles = emptyList(), detailError = null) }
    }

    // -------------------------------------------------------------- downloads

    /**
     * Starts a DownloadManager download of a GGUF file. Only public
     * https://huggingface.co/ URLs are accepted (the controller enforces
     * this); gated files therefore fail here with a plain message.
     */
    fun downloadFile(repoId: String, file: HfFile) {
        val candidate = ModelCandidate(
            modelId = repoId,
            hfRepo = repoId,
            filename = file.filename,
            quant = HfApi.quantFromFilename(file.filename),
            family = "dense",
            totalParamsB = 0.0,
            activeParamsB = 0.0,
            // The HF API file list reports the real file size, so a
            // known size is measured, not a bits-per-weight estimate
            // (Wave G). An unknown size (null) is not measured either.
            sizeBytes = file.sizeBytes ?: 0L,
            downloadUrl = "https://huggingface.co/$repoId/resolve/main/${file.filename}",
            estRamMb = 0L,
            fit = "ram",
            ngl = 0,
            reasons = emptyList(),
            estSpeedupVsDense7b = 0.0,
            sizeSource = if (file.sizeBytes != null) "measured" else "estimated",
        )
        val error = container.downloads.start(candidate)
        if (error != null) {
            _state.update { it.copy(message = error) }
        } else {
            closeDetail()
        }
    }

    fun cancelDownload(filename: String) {
        container.downloads.cancel(filename)
    }

    /**
     * Pause: stops the system download but keeps the pinned plan,
     * so Resume restarts the same revision (the existing
     * interrupted-download mechanism — DownloadManager has no true
     * byte-level pause, and this does not pretend otherwise).
     */
    fun pauseDownload(filename: String) {
        container.downloads.cancel(filename)
    }

    /**
     * Re-enqueues a failed download. The candidate lives in the
     * [DownloadController] (the detail sheet that started it is closed by
     * the time a download fails), so this works from the downloads list.
     */
    fun retryDownload(filename: String) {
        val error = container.downloads.retry(filename)
        if (error != null) {
            _state.update { it.copy(message = error) }
        }
    }

    fun resumeDownload(filename: String) {
        container.downloads.resume(filename)
    }

    fun clearFinishedDownloads() {
        container.downloads.clearFinished()
    }

    // ------------------------------------------------------------ local add

    /**
     * Imports a GGUF picked with the system file picker: copies the picked
     * content to a temp file, then hands it to DataDirManager (internal
     * storage or the SAF USB root). Only .gguf files are accepted; the
     * manager also verifies the GGUF magic header. The temp file is
     * deleted in all cases (success or failure).
     *
     * When a model with the same name already exists, nothing is
     * overwritten: the screen shows a Replace / Keep both / Cancel
     * dialog and the import continues in [resolveImportConflict].
     */
    fun importLocal(uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val rawName = displayNameOf(uri)
                ?: uri.lastPathSegment?.substringAfterLast("/")?.takeIf { it.isNotBlank() }
            val filename = rawName
                ?.takeIf { it.endsWith(".gguf", ignoreCase = true) }
                ?.let { DataDirManager.sanitizeModelFilename(it) }
            if (filename == null) {
                _state.update {
                    it.copy(message = container.appContext.getString(R.string.models_import_failed))
                }
                onDone(false)
                return@launch
            }
            if (container.repository.listModels().any { it.name.equals(filename, ignoreCase = true) }) {
                _state.update { it.copy(importConflict = ImportConflict(uri, filename)) }
                return@launch // onDone is called by resolveImportConflict
            }
            val failureReason = doImport(uri, filename)
            val ok = failureReason == null
            if (ok) refreshModels()
            _state.update { it.copy(message = if (ok) null else failureReason) }
            onDone(ok)
        }
    }

    /** Continues a conflicted import with the user's choice. */
    fun resolveImportConflict(choice: ImportChoice, onDone: (Boolean) -> Unit) {
        val conflict = _state.value.importConflict ?: run { onDone(false); return }
        _state.update { it.copy(importConflict = null) }
        if (choice == ImportChoice.CANCEL) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val filename = when (choice) {
                ImportChoice.REPLACE -> conflict.filename
                ImportChoice.KEEP_BOTH -> {
                    // name_1.gguf, name_2.gguf, ... until the name is free.
                    val base = conflict.filename.substringBeforeLast(".")
                    var n = 1
                    var candidate: String
                    do {
                        candidate = "${base}_$n.gguf"
                        n++
                    } while (container.repository.listModels().any {
                        it.name.equals(candidate, ignoreCase = true)
                    })
                    candidate
                }
                ImportChoice.CANCEL -> conflict.filename // unreachable
            }
            val failureReason = doImport(conflict.uri, filename)
            val ok = failureReason == null
            if (ok) refreshModels()
            _state.update { it.copy(message = if (ok) null else failureReason) }
            onDone(ok)
        }
    }

    /**
     * Copies the picked content to a temp file and imports it. Returns
     * null on success, or the failure reason. The temp file is deleted
     * in all cases. When [onProgress] is given, the copy reports 0..1
     * (null while the size is unknown) — used by load-from-file so a
     * multi-gigabyte copy is never silent.
     */
    private suspend fun doImport(
        uri: Uri,
        filename: String,
        onProgress: ((Float?) -> Unit)? = null,
    ): String? {
        var temp: File? = null
        var failureReason: String? = null
        val ok = runCatching {
            temp = withContext(Dispatchers.IO) {
                val f = File(container.appContext.cacheDir, "import-$filename")
                val total = sizeOf(uri)
                container.appContext.contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { output ->
                        if (onProgress == null) {
                            input.copyTo(output)
                        } else {
                            val buffer = ByteArray(256 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                done += n
                                if (total != null && total > 0) {
                                    onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                                }
                            }
                            onProgress(1f)
                        }
                    }
                } ?: return@withContext null
                f
            } ?: return@runCatching false
            val imported = withContext(Dispatchers.IO) {
                container.dataDirs.importModel(temp!!, filename)
            }
            imported.exceptionOrNull()?.let {
                failureReason = localizedErrorCause(container.appContext, it.message)
            }
            imported.isSuccess
        }.getOrDefault(false)
        withContext(Dispatchers.IO) { runCatching { temp?.delete() } }
        return if (ok) null else failureReason
            ?: container.appContext.getString(R.string.models_import_failed)
    }

    /** Size of a picked file, when the provider reports one. */
    private fun sizeOf(uri: Uri): Long? {
        return runCatching {
            container.appContext.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE))
                        .takeIf { it > 0 }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun displayNameOf(uri: Uri): String? {
        return runCatching {
            container.appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    // -------------------------------------------------------------- inspect

    private var inspectJob: Job? = null

    // The full inspection behind the (display-capped) dialog
    // text, kept for export so JSON/TXT/MD are never truncated.
    private var inspectInfo: JSONObject? = null
    private var inspectModelName: String = ""

    fun inspect(path: String) {
        inspectJob?.cancel()
        inspectInfo = null
        inspectModelName = _state.value.models
            .firstOrNull { it.path == path }?.name
            ?: File(path).name
        _state.update {
            it.copy(
                inspectJson = null,
                inspectError = null,
                inspectExportedPath = null,
                inspectExportFailed = false,
            )
        }
        inspectJob = viewModelScope.launch {
            // Native inspect of a large GGUF must never pin the
            // dialog forever: bounded wait, Close cancels, and
            // the pretty-print runs off the main thread capped
            // so one huge Text cannot hang composition.
            val result = withTimeoutOrNull(15_000) {
                container.repository.inspectGguf(path)
            }
            if (result == null) {
                _state.update {
                    it.copy(
                        inspectJson = null,
                        inspectError = localizedErrorCause(container.appContext, "inspect timed out"),
                    )
                }
                return@launch
            }
            result.fold(
                onSuccess = { json ->
                    val pretty = withContext(Dispatchers.Default) {
                        val text = json.toString(2)
                        if (text.length > 200_000) {
                            text.take(200_000) + "\n…"
                        } else {
                            text
                        }
                    }
                    inspectInfo = json
                    _state.update { it.copy(inspectJson = pretty, inspectError = null) }
                },
                onFailure = { e ->
                    _state.update { it.copy(inspectJson = null, inspectError = localizedErrorCause(container.appContext, e.message)) }
                },
            )
        }
    }

    fun clearInspect() {
        inspectJob?.cancel()
        inspectJob = null
        inspectInfo = null
        _state.update {
            it.copy(
                inspectJson = null,
                inspectError = null,
                inspectExportedPath = null,
                inspectExportFailed = false,
            )
        }
    }

    /**
     * Exports the current inspection as JSON, TXT or MD into
     * the Inspect subfolder of the models folder ("Vibe Chat"
     * by default). The saved display path, or the failure, is
     * shown inside the dialog.
     */
    fun exportInspect(format: InspectExportFormat) {
        val info = inspectInfo ?: return
        val modelName = inspectModelName
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val content = renderInspectExport(modelName, info, format)
                container.dataDirs.writeInspectExport(
                    stem = inspectExportStem(modelName),
                    extension = format.extension,
                    mimeType = format.mimeType,
                    content = content,
                )
            }
            _state.update {
                it.copy(
                    inspectExportedPath = saved,
                    inspectExportFailed = saved == null,
                )
            }
        }
    }

    /**
     * Renames a model file (every copy) from the Hub row. A
     * loaded model is refused: the engine holds its path, and
     * renaming under it would strand the loaded state. Saved
     * paths that pointed at the old name (picker order, last
     * loaded, draft, projector) follow the file.
     */
    fun renameModel(model: ModelFile, newName: String) {
        viewModelScope.launch {
            val loaded = container.repository.status()
                .getOrNull()?.loadedModel
            if (loaded != null &&
                (loaded == model.path ||
                    File(loaded).name.equals(
                        model.name,
                        ignoreCase = true,
                    ))
            ) {
                _state.update {
                    it.copy(
                        message = container.appContext.getString(
                            R.string.models_rename_loaded,
                        ),
                    )
                }
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                container.dataDirs.renameModel(model.name, newName)
            }
            result.fold(
                onSuccess = { renamed ->
                    fun follow(path: String?): String? =
                        path?.let {
                            if (File(it).name.equals(
                                    model.name,
                                    ignoreCase = true,
                                )
                            ) {
                                File(File(it).parentFile, renamed).path
                            } else {
                                it
                            }
                        }
                    container.prefs.modelOrderPaths =
                        container.prefs.modelOrderPaths
                            .map { follow(it) ?: it }
                    container.prefs.lastLoadedModelPath =
                        follow(container.prefs.lastLoadedModelPath)
                    container.prefs.draftModelPath =
                        follow(container.prefs.draftModelPath)
                    container.prefs.defaultMmprojPath =
                        follow(container.prefs.defaultMmprojPath)
                    refreshModels()
                    _state.update {
                        it.copy(
                            message = container.appContext.getString(
                                R.string.models_renamed,
                                renamed,
                            ),
                        )
                    }
                },
                onFailure = { e ->
                    val res = if (e.message == "rename_exists") {
                        R.string.models_rename_exists
                    } else {
                        R.string.models_rename_failed
                    }
                    _state.update {
                        it.copy(
                            message = container.appContext
                                .getString(res),
                        )
                    }
                },
            )
        }
    }

    fun deleteModel(model: ModelFile) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.dataDirs.deleteModel(model.name) }
            refreshModels()
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /**
     * Loads a local model with the defaults from Settings (GPU layers,
     * context, draft model). The memory guard still applies.
     */
    /** Cancel the in-flight load (Models page row + picker
     *  share the repository load, so either cancel works). */
    fun cancelLoad() {
        container.repository.cancelLoad()
    }

    fun loadModel(path: String, onDone: (Boolean) -> Unit) {
        val model = _state.value.models.firstOrNull { it.path == path }
        if (model == null) {
            onDone(false)
            return
        }
        loadModelAt(path, model.sizeBytes, onDone)
    }

    /**
     * Loads a .gguf picked with the system file picker — "Load a model
     * from a file…". Three cases, always stated honestly in the UI:
     *  - already in the models folder: load that copy, no re-copy;
     *  - a plain filesystem path exists (file://, or an external-storage
     *    document whose id parses to a volume path — USB drive, SD card,
     *    shared storage): load DIRECTLY from that path, no copy;
     *  - no plain path (content URI from another provider): copy it
     *    into the models folder first, WITH visible progress
     *    ("Copying model to device…"), then load the copy. Never
     *    silently copy gigabytes, never claim direct loading when a
     *    copy happened.
     */
    fun loadFromFile(uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val rawName = displayNameOf(uri)
                ?: uri.lastPathSegment?.substringAfterLast("/")?.takeIf { it.isNotBlank() }
            val filename = rawName
                ?.takeIf { it.endsWith(".gguf", ignoreCase = true) }
                ?.let { DataDirManager.sanitizeModelFilename(it) }
            if (filename == null) {
                _state.update {
                    it.copy(message = container.appContext.getString(R.string.models_import_failed))
                }
                onDone(false)
                return@launch
            }
            container.repository.listModels()
                .firstOrNull { it.name.equals(filename, ignoreCase = true) }
                ?.let { existing ->
                    _state.update {
                        it.copy(fileLoadMessage = container.appContext.getString(R.string.models_load_already_here))
                    }
                    loadModelAt(existing.path, existing.sizeBytes) { ok ->
                        _state.update { it.copy(fileLoadMessage = null, fileLoadProgress = null) }
                        onDone(ok)
                    }
                    return@launch
                }
            val directPath = DataDirManager.resolvePickedFilePath(uri)
            if (directPath != null) {
                val size = File(directPath).length()
                _state.update {
                    it.copy(
                        fileLoadMessage = container.appContext.getString(
                            R.string.models_load_direct,
                            DataDirManager.friendlyPath(directPath),
                        ),
                    )
                }
                loadModelAt(directPath, size) { ok ->
                    _state.update { it.copy(fileLoadMessage = null, fileLoadProgress = null) }
                    onDone(ok)
                }
                return@launch
            }
            _state.update {
                it.copy(
                    fileLoadMessage = container.appContext.getString(R.string.models_load_copying),
                    // Null until the first chunk reports a real fraction:
                    // the screen shows a spinner, not a stuck 0% bar,
                    // when the provider reports no size.
                    fileLoadProgress = null,
                )
            }
            val failureReason = doImport(uri, filename) { progress ->
                _state.update { it.copy(fileLoadProgress = progress) }
            }
            if (failureReason != null) {
                _state.update {
                    it.copy(fileLoadMessage = null, fileLoadProgress = null, message = failureReason)
                }
                onDone(false)
                return@launch
            }
            refreshModels()
            val imported = _state.value.models
                .firstOrNull { it.name.equals(filename, ignoreCase = true) }
            if (imported == null) {
                _state.update {
                    it.copy(
                        fileLoadMessage = null,
                        fileLoadProgress = null,
                        message = container.appContext.getString(R.string.models_load_copy_failed),
                    )
                }
                onDone(false)
                return@launch
            }
            loadModelAt(imported.path, imported.sizeBytes) { ok ->
                _state.update { it.copy(fileLoadMessage = null, fileLoadProgress = null) }
                onDone(ok)
            }
        }
    }

    /**
     * Loads the model at [path] with the defaults from Settings. The
     * memory guard applies to every load, including files
     * loaded directly from a USB drive or SD card. [sizeBytes] is the
     * file's size (the memory guard's input) — the caller reads it
     * from the file, since an external file is not in the models list.
     */
    private fun loadModelAt(path: String, sizeBytes: Long, onDone: (Boolean) -> Unit) {
        if (!container.memoryGuard.canLoadModel(sizeBytes)) {
            _state.update {
                it.copy(
                    message = container.appContext.getString(
                        R.string.chat_load_blocked_memory,
                        container.memoryGuard.state.value.availMb,
                        sizeBytes / (1024L * 1024L),
                    ),
                )
            }
            onDone(false)
            return
        }
        viewModelScope.launch {
            val result = container.repository.loadModelWithDefaults(
                path,
                backend = null,
                ngl = container.prefs.defaultNgl,
                ctx = container.prefs.defaultCtx,
                draftModelPath = container.prefs.draftModelPath,
                mmprojPath = null,
                embedding = false,
            )
            result.fold(
                onSuccess = {
                    container.idleTimer.arm()
                    container.idleTimer.touch()
                    container.prefs.lastLoadedModelPath = path
                    onDone(true)
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(
                            message = container.appContext.getString(
                                R.string.chat_load_failed,
                                localizedErrorCause(
                                    container.appContext, e.message,
                                ),
                            ),
                        )
                    }
                    onDone(false)
                },
            )
        }
    }

    /**
     * Configures the single remote model server (URL + optional API key).
     * The engine keeps exactly one remote host: it is the HTTP fallback
     * used when the native library is unavailable. The name/timeout of a
     * per-server entry have no slot in this engine and are not stored.
     */
    fun setRemoteHost(url: String, apiKey: String?): Boolean {
        val ok = container.repository.setRemoteHost(url)
        if (!ok) {
            _state.update { it.copy(message = container.appContext.getString(R.string.models_remote_invalid_url)) }
            return false
        }
        container.repository.setRemoteToken(apiKey?.trim() ?: "")
        _state.update {
            it.copy(
                remoteHost = container.prefs.remoteHost,
                remoteToken = container.prefs.remoteToken,
            )
        }
        return true
    }

    /** Add an API provider; false = invalid, nothing stored.
     * Same validation and store as Settings → API providers. */
    fun addApiProvider(
        name: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        capabilitiesCsv: String,
    ): Boolean {
        val capabilities = capabilitiesCsv.split(',')
            .mapNotNull { normalizeGridCapability(it) }.toSet()
        val url = baseUrl.trim().trimEnd('/')
        if (name.isBlank() || url.isBlank() || model.isBlank() ||
            capabilities.isEmpty() ||
            !(url.startsWith("https://") || url.startsWith("http://"))
        ) return false
        val next = _state.value.apiProviders + GridApiProvider(
            name = name.trim(), baseUrl = url, apiKey = apiKey.trim(),
            model = model.trim(), capabilities = capabilities,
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

    private fun hfToken(): String? = container.prefs.hfToken.takeIf { it.isNotBlank() }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                ModelsViewModel(app.container)
            }
        }
    }
}
