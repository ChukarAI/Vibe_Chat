package com.vibelocal.app.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.vibelocal.app.R
import com.vibelocal.app.core.ModelCandidate
import com.vibelocal.app.ui.common.localizedErrorCause
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads candidate models: Hugging Face over HTTPS (Rust
 * downloader / DownloadManager) or, when the candidate carries a
 * magnet URI and the user picks it, BitTorrent via the Rust
 * downloader only.
 *
 * DownloadManager can only write to external/app-external locations, so files
 * land in getExternalFilesDir("vibe_downloads") first and are then moved into
 * "<dataDir>/models" (internal storage or SAF USB OTG root) by [DataDirManager].
 *
 * Security: HF downloads only accept URLs starting with
 * https://huggingface.co/, and the HF token is only ever sent to
 * Hugging Face hosts — never to magnet peers or trackers.
 */
class DownloadController(
    private val context: Context,
    private val dataDirs: DataDirManager,
    private val scope: CoroutineScope,
    /**
     * The configured Hugging Face token, read fresh on every download so a
     * token change applies without restart. `null` when none is set.
     * Sent only to Hugging Face hosts, per [DownloadAuth]: never leak it
     * to another host (a foreign host answers 401 to an HF token).
     */
    private val hfToken: () -> String? = { null },
    private val hfApi: HfApi = HfApi(),
) {

    enum class Status { QUEUED, RUNNING, IMPORTING, DONE, FAILED, PAUSED }

    /** Where a download fetches its bytes from. */
    enum class DownloadSource { HUGGING_FACE, MAGNET }

    data class DownloadState(
        val filename: String,
        val status: Status,
        /** 0..1 when the total size is known, null while indeterminate. */
        val progress: Float?,
        val message: String? = null,
        val modelPath: String? = null,
    )

    private val manager =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    private val plans = DownloadPlanStore(dataDirs)
    private val downloader = ResumableDownloader()

    /** Interrupted downloads restored from disk (paused, with Resume). */
    private val _interrupted = MutableStateFlow<List<InterruptedDownload>>(emptyList())
    val interrupted: StateFlow<List<InterruptedDownload>> = _interrupted.asStateFlow()

    init {
        scope.launch { refreshInterrupted() }
    }

    private val activeIds = ConcurrentHashMap<String, Long>()
    private val jobs = ConcurrentHashMap<String, Job>()

    /**
     * The candidate that started each download, kept so a failed download
     * can be retried after the detail sheet that started it is closed.
     * Keyed by the sanitized filename, same as [_states].
     */
    private val meta = ConcurrentHashMap<String, ModelCandidate>()

    /**
     * The source each download was started with, keyed like [meta],
     * so [retry] reuses the user's choice instead of silently
     * switching back to Hugging Face.
     */
    private val sources = ConcurrentHashMap<String, DownloadSource>()

    /**
     * Total size learned from progress for a magnet plan saved
     * with size 0 (unknown until metadata), so the interrupted
     * record can still show real numbers.
     */
    private val learnedTotals = ConcurrentHashMap<String, Long>()

    /**
     * Enqueues a download from [source]. Returns null on success, or
     * a user-facing error string when the request was refused.
     *
     * A saved plan is reused only when it matches the chosen
     * source; switching source resolves/saves a fresh plan for the
     * new source and keeps the partial file (the Rust downloader
     * piece-verifies it for magnet, Range-resumes for HF).
     */
    fun start(
        candidate: ModelCandidate,
        source: DownloadSource = DownloadSource.HUGGING_FACE,
    ): String? {
        // Magnet validation happens up front so a bad link or a
        // missing native library is refused synchronously, with a
        // plain message, instead of failing inside the job.
        val magnetUri = if (source == DownloadSource.MAGNET) {
            val raw = candidate.magnetUri
                ?: return context.getString(R.string.magnet_invalid)
            val normalized = MagnetUri.normalized(raw.trim())
                ?: return context.getString(R.string.magnet_invalid)
            val sha = candidate.sha256?.trim()?.lowercase()
            if (!sha.isNullOrEmpty() && !SHA256_HEX.matches(sha)) {
                return context.getString(R.string.magnet_invalid)
            }
            if (!RustDownloader.isAvailable) {
                return context.getString(R.string.magnet_unavailable)
            }
            normalized
        } else {
            if (!candidate.isDownloadUrlTrusted) {
                return context.getString(R.string.download_invalid_url)
            }
            null
        }
        // No models folder, no download: importing at the end would
        // fail after gigabytes — refuse up front instead (drive
        // unplugged). The saved folder is kept, so replugging restores it.
        if (dataDirs.modelsFolderInfo().state == DataDirManager.ModelsFolderState.UNAVAILABLE) {
            return context.getString(R.string.models_folder_unavailable_short)
        }
        // The filename comes from the HF API (a repo sibling name) and may
        // carry a directory component; flatten it to a bare name so neither
        // the staging path nor the DownloadManager destination can escape.
        val filename = DataDirManager.sanitizeModelFilename(candidate.filename)
            ?: return context.getString(R.string.common_unknown_error)
        if (activeIds.containsKey(filename)) return null
        if (jobs.containsKey(filename)) return null
        if (dataDirs.listModels().any { it.name == filename }) {
            return context.getString(R.string.download_already_exists)
        }
        meta[filename] = candidate
        sources[filename] = source
        if (magnetUri != null) {
            // The magnet plan is fully determined by the candidate:
            // no resolution round-trip. Saving it replaces any HF
            // plan for this filename; the partial file stays and
            // the Rust side piece-verifies what is already there.
            put(filename, DownloadState(filename, Status.QUEUED, 0f))
            jobs[filename] = scope.launch {
                try {
                    val file = PlannedFile(
                        url = magnetUri,
                        savePath = filename,
                        size = candidate.sizeBytes.coerceAtLeast(0),
                        sha256 = candidate.sha256?.trim()?.lowercase() ?: "",
                        source = PlanSource(
                            PlannedFile.MAGNET_REPO,
                            // normalized() only succeeds with a valid
                            // infohash, so this cannot be null.
                            MagnetUri.infoHashHex(magnetUri)!!,
                            filename,
                        ),
                        purpose = if (filename.contains("mmproj", ignoreCase = true)) {
                            "mmproj"
                        } else {
                            "model"
                        },
                        resumeKey = null,
                        modelId = candidate.hfRepo,
                    )
                    plans.savePlan(filename, DownloadPlan(files = listOf(file)))
                    runPlannedDownload(filename, file)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(filename, localizedErrorCause(context, e.message))
                } finally {
                    if (jobs[filename] === currentCoroutineContext()[Job]) {
                        jobs.remove(filename)
                    }
                }
            }
            return null
        }
        if (RustDownloader.isAvailable) {
            // Rust weak-network downloader: resolve+pin the plan
            // first, then download with Range resume / stall
            // detection / backoff retries. An existing partial+plan
            // resumes instead of restarting. Only when the Hub will
            // not pin the file do we fall back to DownloadManager.
            put(filename, DownloadState(filename, Status.QUEUED, 0f))
            jobs[filename] = scope.launch {
                try {
                    val existing = plans.loadPlan(filename)?.files
                        ?.find { it.savePath == filename }
                    // Reuse the saved plan only when it is an HF
                    // plan; a magnet plan means the user switched
                    // source, so resolve a fresh HF plan instead.
                    val file = existing?.takeIf { !it.isMagnet } ?: run {
                        resolveAndSavePlan(candidate, filename)
                        plans.loadPlan(filename)?.files
                            ?.find { it.savePath == filename && !it.isMagnet }
                    }
                    when {
                        file != null -> runPlannedDownload(filename, file)
                        existing != null -> {
                            // Switched from magnet, but the Hub will
                            // not pin the file. DownloadManager
                            // would delete the partial, so fail
                            // honestly and keep partial + magnet
                            // plan for a magnet retry.
                            fail(
                                filename,
                                context.getString(R.string.download_source_switch_failed),
                            )
                        }
                        else -> startViaDownloadManager(candidate, filename)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(filename, localizedErrorCause(context, e.message))
                } finally {
                    // startViaDownloadManager replaces jobs[filename]
                    // with its poll job; only remove our own entry.
                    if (jobs[filename] === currentCoroutineContext()[Job]) {
                        jobs.remove(filename)
                    }
                }
            }
            return null
        }
        return startViaDownloadManager(candidate, filename)
    }

    /**
     * Starts a download from a user-pasted magnet link. The file
     * lands under [filename] (a bare `.gguf` name) and is verified
     * by torrent piece hashes, plus SHA-256 when [sha256] is given
     * (empty means not given). Returns null on success, or a
     * user-facing error string.
     */
    fun startMagnet(magnetUri: String, filename: String, sha256: String): String? {
        val uri = magnetUri.trim()
        val name = filename.trim()
        val sha = sha256.trim().lowercase()
        // The typed name must already be a bare .gguf filename:
        // sanitizing must be a no-op, so a path like "a/b.gguf" is
        // refused instead of silently renamed.
        if (DataDirManager.sanitizeModelFilename(name) != name ||
            name.length <= ".gguf".length ||
            !name.endsWith(".gguf", ignoreCase = true) ||
            (sha.isNotEmpty() && !SHA256_HEX.matches(sha)) ||
            MagnetUri.infoHashHex(uri) == null
        ) {
            return context.getString(R.string.magnet_invalid)
        }
        val candidate = ModelCandidate(
            modelId = name.dropLast(".gguf".length),
            hfRepo = PlannedFile.MAGNET_REPO,
            filename = name,
            quant = "",
            family = "dense",
            totalParamsB = 0.0,
            activeParamsB = 0.0,
            // Unknown until the torrent metadata arrives.
            sizeBytes = 0,
            downloadUrl = uri,
            estRamMb = 0,
            fit = "ram",
            ngl = 0,
            reasons = emptyList(),
            estSpeedupVsDense7b = 0.0,
            magnetUri = uri,
            sha256 = sha.ifEmpty { null },
        )
        return start(candidate, DownloadSource.MAGNET)
    }

    /** Fresh download via the system DownloadManager (fallback when
     *  the Rust downloader or a pinned plan is unavailable). */
    private fun startViaDownloadManager(candidate: ModelCandidate, filename: String): String? {
        return try {
            // Clear any stale partial file from a previous attempt.
            stagingDir().resolve(filename).delete()
            val request = DownloadManager.Request(Uri.parse(candidate.downloadUrl))
                .setTitle(filename)
                .setDescription(context.getString(R.string.app_name))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setDestinationInExternalFilesDir(context, STAGING_DIR, filename)
            // Gated models need the HF token; attach it only when the URL
            // is a Hugging Face URL (DownloadAuth.buildAuthHeaders).
            // Caveat (unverified on-device): DownloadManager follows the
            // resolve-URL redirect to the file CDN itself; whether the
            // header survives that redirect needs a device check against
            // a gated model.
            for ((name, value) in DownloadAuth.buildAuthHeaders(
                listOf(candidate.downloadUrl),
                hfToken(),
            )) {
                request.addRequestHeader(name, value)
            }
            val id = manager.enqueue(request)
            activeIds[filename] = id
            meta[filename] = candidate
            put(filename, DownloadState(filename, Status.QUEUED, 0f))
            jobs[filename] = scope.launch { poll(filename, id) }
            // Save the plan in the background: pin the repo commit and
            // the file's size/hash so a later interruption can resume
            // onto exactly this revision. A failed resolve leaves no
            // plan — resume then falls back to a fresh download.
            scope.launch { resolveAndSavePlan(candidate, filename) }
            null
        } catch (e: Exception) {
            localizedErrorCause(context, e.message)
        }
    }

    /**
     * Resolves one file for its saved plan (design doc §4 step 2).
     * Refuses to save a plan when the Hub will not pin the file —
     * a plan without a commit + hash is unverifiable.
     */
    private suspend fun resolveAndSavePlan(candidate: ModelCandidate, filename: String) {
        val resolved = hfApi.resolveFile(candidate.hfRepo, candidate.filename, hfToken())
            .getOrNull() ?: return
        val file = PlannedFile(
            url = "https://huggingface.co/${candidate.hfRepo}/resolve/${resolved.commit}/${candidate.filename}",
            savePath = filename,
            size = resolved.sizeBytes,
            sha256 = resolved.sha256,
            source = PlanSource(candidate.hfRepo, resolved.commit, candidate.filename),
            purpose = if (candidate.filename.contains("mmproj", ignoreCase = true)) "mmproj" else "model",
            resumeKey = null,
            modelId = candidate.hfRepo,
        )
        runCatching { plans.savePlan(filename, DownloadPlan(files = listOf(file))) }
    }

    /**
     * Resumes an interrupted download from its saved plan (design doc
     * §4). No plan → a fresh `DownloadManager` download when the
     * candidate is still remembered, else an honest failure. A saved
     * plan is used verbatim — never re-resolved — so the resumed bytes
     * belong to the same pinned revision. Restored downloads never
     * auto-start: this only runs from an explicit Resume action.
     */
    fun resume(filename: String) {
        if (jobs.containsKey(filename)) return // already running
        jobs[filename] = scope.launch {
            try {
                resumeInternal(filename)
            } finally {
                jobs.remove(filename)
            }
        }
    }

    private suspend fun resumeInternal(filename: String) {
        val plan = plans.loadPlan(filename)
        val file = plan?.files?.find { it.savePath == filename } ?: plan?.files?.firstOrNull()
        if (file == null) {
            // No plan: the unpinned-revision refusal applies to
            // re-resolution, so fall back to a fresh download when the
            // candidate is still remembered — never guess a revision.
            val candidate = meta[filename]
            if (candidate != null) {
                start(candidate, sources[filename] ?: DownloadSource.HUGGING_FACE)
            } else {
                put(
                    filename,
                    DownloadState(
                        filename, Status.FAILED, null,
                        context.getString(R.string.download_resume_no_plan),
                    ),
                )
            }
            return
        }
        // Remember the plan's source (and rebuild a candidate when
        // this process never started the download, e.g. after a
        // relaunch) so a later Retry reuses the same source.
        sources[filename] =
            if (file.isMagnet) DownloadSource.MAGNET else DownloadSource.HUGGING_FACE
        if (meta[filename] == null) {
            meta[filename] = ModelCandidate(
                modelId = file.modelId,
                hfRepo = file.modelId,
                filename = if (file.isMagnet) file.savePath else file.source.path,
                quant = "",
                family = "dense",
                totalParamsB = 0.0,
                activeParamsB = 0.0,
                sizeBytes = file.size,
                downloadUrl = file.url,
                estRamMb = 0,
                fit = "ram",
                ngl = 0,
                reasons = emptyList(),
                estSpeedupVsDense7b = 0.0,
                sizeSource = if (file.size > 0) "measured" else "estimated",
                magnetUri = if (file.isMagnet) file.url else null,
                sha256 = file.sha256.ifEmpty { null },
            )
        }
        runPlannedDownload(filename, file)
    }

    /**
     * Downloads one planned file into staging and imports it.
     * Prefers the Rust weak-network downloader; falls back to the
     * Kotlin [ResumableDownloader] when the native library is
     * unavailable. A magnet plan has no Kotlin fallback: without
     * the native library it pauses with an honest message instead.
     * Failure keeps partial + plan (paused, resumable) except a
     * hash mismatch, which deletes both.
     */
    private suspend fun runPlannedDownload(filename: String, file: PlannedFile) {
        learnedTotals.remove(filename)
        put(filename, DownloadState(filename, Status.RUNNING, 0f, context.getString(R.string.download_resume_starting)))
        val partial = stagingDir().resolve(filename)
        // Auth headers must never go to magnet peers/trackers.
        // DownloadAuth already returns empty for non-HF URLs; the
        // explicit guard keeps that true even if its rules change.
        val headers = if (file.isMagnet) {
            emptyMap()
        } else {
            DownloadAuth.buildAuthHeaders(listOf(file.url), hfToken())
        }
        val onProgress: (Long, Long) -> Unit = { done, total ->
            if (total > 0) learnedTotals[filename] = total
            val progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            put(filename, DownloadState(filename, Status.RUNNING, progress))
        }
        val onStage: (ResumeStage, Int) -> Unit = { stage, attempt ->
            val message = when (stage) {
                ResumeStage.CONNECTING -> context.getString(R.string.download_resume_connecting)
                ResumeStage.FINDING_PEERS -> context.getString(R.string.magnet_finding_peers)
                ResumeStage.RETRYING -> context.getString(
                    R.string.download_retrying_attempt,
                    attempt + 1,
                )
                ResumeStage.STALLED -> context.getString(R.string.download_resume_stalled)
            }
            val current = _states.value[filename]
            put(filename, DownloadState(filename, Status.RUNNING, current?.progress, message))
        }
        val rustResult = RustDownloader.download(
            id = filename,
            planned = file,
            partial = partial,
            authHeaders = headers,
            onProgress = onProgress,
            onStage = onStage,
        )
        if (rustResult == null && file.isMagnet) {
            // Native library unavailable: nothing else here speaks
            // BitTorrent, so pause honestly. Partial + plan stay,
            // and Resume works once the library is present.
            recordInterruptedFor(filename)
            val current = _states.value[filename]
            put(
                filename,
                DownloadState(
                    filename, Status.PAUSED, current?.progress,
                    context.getString(R.string.magnet_unavailable),
                ),
            )
            return
        }
        val result = rustResult ?: downloader.download(
            planned = file,
            partial = partial,
            authHeaders = headers,
            onProgress = onProgress,
            onStage = onStage,
        )
        result.fold(
            onSuccess = { completed ->
                put(filename, DownloadState(filename, Status.IMPORTING, 1f))
                val imported = dataDirs.importModel(completed, filename)
                imported.fold(
                    onSuccess = { model ->
                        put(
                            filename,
                            DownloadState(
                                filename, Status.DONE, 1f,
                                context.getString(R.string.download_complete),
                                model.path,
                            ),
                        )
                        plans.deletePlan(filename)
                        plans.removeInterrupted(filename)
                        refreshInterrupted()
                    },
                    onFailure = { e ->
                        // A hash-verified file that is not a GGUF cannot
                        // be fixed by resuming: drop the plan, fail.
                        plans.deletePlan(filename)
                        plans.removeInterrupted(filename)
                        refreshInterrupted()
                        fail(
                            filename,
                            context.getString(
                                R.string.download_import_failed,
                                localizedErrorCause(context, e.message),
                            ),
                        )
                    },
                )
            },
            onFailure = { e ->
                val failed = e as? ResumeFailed
                if (failed?.hashMismatch == true) {
                    plans.deletePlan(filename)
                    plans.removeInterrupted(filename)
                    refreshInterrupted()
                    fail(filename, localizedErrorCause(context, e.message))
                } else {
                    // The partial + plan are kept: pause with Resume.
                    recordInterruptedFor(filename)
                    val current = _states.value[filename]
                    put(
                        filename,
                        DownloadState(
                            filename, Status.PAUSED, current?.progress,
                            localizedErrorCause(context, e.message),
                        ),
                    )
                }
            },
        )
    }

    /** Reloads the interrupted list, dropping records whose plan is gone. */
    private suspend fun refreshInterrupted() {
        val records = plans.loadInterrupted()
        val kept = mutableListOf<InterruptedDownload>()
        for (record in records) {
            if (plans.loadPlan(record.id) != null) {
                kept += record
            } else {
                plans.removeInterrupted(record.id)
            }
        }
        _interrupted.value = kept
    }

    /**
     * Writes (or refreshes) the interrupted record for a download
     * whose plan exists, from its current progress. No plan → no
     * record: a bare partial is unverifiable and never resumes.
     */
    private suspend fun recordInterruptedFor(filename: String) {
        val plan = plans.loadPlan(filename) ?: return
        val file = plan.files.find { it.savePath == filename } ?: plan.files.firstOrNull() ?: return
        val current = _states.value[filename]
        // A magnet plan may be saved with size 0; use the total
        // learned from progress when there is one.
        val total = if (file.size > 0) file.size else learnedTotals[filename] ?: 0L
        val done = ((current?.progress ?: 0f) * total).toLong().coerceIn(0, total)
        plans.recordInterrupted(
            InterruptedDownload(
                id = filename,
                name = filename,
                current = done,
                total = total,
                progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f,
                resume = ResumeInfo(
                    modelPath = filename,
                    mmprojPath = null,
                    modelSha256 = file.sha256.ifEmpty { null },
                    mmprojSha256 = null,
                    modelSize = total.takeIf { it > 0 },
                    mmprojSize = null,
                ),
            ),
        )
        refreshInterrupted()
    }

    /**
     * Re-starts a failed download from the candidate remembered in [start],
     * from the same source it was started with. Returns null on success,
     * or a user-facing error string. Without this the Retry button could
     * never work: the detail sheet that held the candidate is closed when
     * a download fails.
     */
    fun retry(filename: String): String? {
        val candidate = meta[filename] ?: return context.getString(R.string.common_unknown_error)
        return start(candidate, sources[filename] ?: DownloadSource.HUGGING_FACE)
    }

    fun cancel(filename: String) {
        RustDownloader.cancel(filename)
        activeIds[filename]?.let { manager.remove(it) }
        jobs[filename]?.cancel()
        activeIds.remove(filename)
        jobs.remove(filename)
        scope.launch {
            // DownloadManager.remove deletes the DM partial, but the
            // plan pins the revision + hash, so resume restarts from 0
            // onto the same revision — the record keeps that alive.
            recordInterruptedFor(filename)
            if (plans.loadPlan(filename) != null) {
                val current = _states.value[filename]
                put(
                    filename,
                    DownloadState(
                        filename, Status.PAUSED, current?.progress,
                        context.getString(R.string.download_paused),
                    ),
                )
            } else {
                meta.remove(filename)
                sources.remove(filename)
                put(filename, DownloadState(filename, Status.FAILED, null, context.getString(R.string.download_canceled)))
            }
        }
    }

    fun clearFinished() {
        _states.update { current ->
            current.filterValues { it.status == Status.RUNNING || it.status == Status.QUEUED || it.status == Status.IMPORTING }
        }
    }

    private fun stagingDir(): File =
        (context.getExternalFilesDir(STAGING_DIR) ?: File(context.filesDir, STAGING_DIR))
            .apply { mkdirs() }

    private suspend fun poll(filename: String, id: Long) {
        var terminal = false
        try {
            while (!terminal) {
                delay(POLL_INTERVAL_MS)
                val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                if (cursor == null) {
                    fail(filename, context.getString(R.string.download_entry_gone))
                    terminal = true
                    continue
                }
                cursor.use { c ->
                    if (!c.moveToFirst()) {
                        fail(filename, context.getString(R.string.download_entry_gone))
                        terminal = true
                        return@use
                    }
                    val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val soFar = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    when (status) {
                        DownloadManager.STATUS_PENDING,
                        DownloadManager.STATUS_PAUSED,
                        DownloadManager.STATUS_RUNNING,
                        -> {
                            val progress = if (total > 0) (soFar.toFloat() / total).coerceIn(0f, 1f) else null
                            put(filename, DownloadState(filename, Status.RUNNING, progress))
                        }

                        DownloadManager.STATUS_SUCCESSFUL -> {
                            terminal = true
                            put(filename, DownloadState(filename, Status.IMPORTING, 1f))
                            val staged = stagingDir().resolve(filename)
                            if (!staged.exists() || staged.length() == 0L) {
                                fail(filename, context.getString(R.string.download_file_missing))
                            } else {
                                val imported = dataDirs.importModel(staged, filename)
                                imported.fold(
                                    onSuccess = { model ->
                                        put(
                                            filename,
                                            DownloadState(
                                                filename, Status.DONE, 1f,
                                                context.getString(R.string.download_complete),
                                                model.path,
                                            ),
                                        )
                                        plans.deletePlan(filename)
                                        plans.removeInterrupted(filename)
                                        refreshInterrupted()
                                    },
                                    onFailure = { e ->
                                        // The file arrived but is not a
                                        // usable GGUF: no resume can fix
                                        // it — drop the plan, fail.
                                        plans.deletePlan(filename)
                                        plans.removeInterrupted(filename)
                                        refreshInterrupted()
                                        fail(
                                            filename,
                                            context.getString(
                                R.string.download_import_failed,
                                localizedErrorCause(context, e.message),
                            ),
                                        )
                                    },
                                )
                            }
                        }

                        DownloadManager.STATUS_FAILED -> {
                            terminal = true
                            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            val current = _states.value[filename]
                            recordInterruptedFor(filename)
                            if (plans.loadPlan(filename) != null) {
                                put(
                                    filename,
                                    DownloadState(
                                        filename, Status.PAUSED, current?.progress,
                                        context.getString(R.string.download_failed, reasonText(reason)),
                                    ),
                                )
                            } else {
                                fail(filename, context.getString(R.string.download_failed, reasonText(reason)))
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(filename, localizedErrorCause(context, e.message))
        } finally {
            activeIds.remove(filename)
            jobs.remove(filename)
        }
    }

    private fun fail(filename: String, message: String) {
        put(filename, DownloadState(filename, Status.FAILED, null, message))
    }

    private fun put(filename: String, state: DownloadState) {
        _states.update { current ->
            val old = current[filename]
            // The 500 ms poll must not recompose readers when
            // nothing meaningful moved.
            if (old != null && old.status == state.status &&
                old.message == state.message &&
                kotlin.math.abs((old.progress ?: -1f) - (state.progress ?: -1f)) < 0.002f
            ) {
                current
            } else {
                current + (filename to state)
            }
        }
    }

    private fun reasonText(reason: Int): String = when (reason) {
        DownloadManager.ERROR_FILE_ERROR ->
            context.getString(R.string.download_reason_storage)
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE ->
            context.getString(R.string.download_reason_http_code)
        DownloadManager.ERROR_HTTP_DATA_ERROR ->
            context.getString(R.string.download_reason_http_data)
        DownloadManager.ERROR_TOO_MANY_REDIRECTS ->
            context.getString(R.string.download_reason_redirects)
        DownloadManager.ERROR_INSUFFICIENT_SPACE ->
            context.getString(R.string.download_reason_space)
        DownloadManager.ERROR_DEVICE_NOT_FOUND ->
            context.getString(R.string.download_reason_device_not_found)
        DownloadManager.ERROR_CANNOT_RESUME ->
            context.getString(R.string.download_reason_cannot_resume)
        else -> context.getString(R.string.download_reason_code, reason)
    }

    companion object {
        private const val STAGING_DIR = "vibe_downloads"
        private const val POLL_INTERVAL_MS = 500L
        private val SHA256_HEX = Regex("[0-9a-f]{64}")
    }
}