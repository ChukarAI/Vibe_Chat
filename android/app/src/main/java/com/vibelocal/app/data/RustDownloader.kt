package com.vibelocal.app.data

import com.vibelocal.app.core.DownloadCallback
import com.vibelocal.app.core.NativeLib
import com.vibelocal.app.core.VibeLocalBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Kotlin face of the Rust weak-network downloader
 * (`vibe-local-download::fetcher`, via JNI `downloadFile`).
 *
 * One connection, Range-resume from the partial's exact length,
 * stall/slow-drip detection, exponential backoff with jitter, and
 * retries that only give up after a long run of attempts with no
 * real progress — a connection that keeps dying but keeps
 * delivering bytes never surfaces an error. The partial is fsynced
 * periodically and SHA-256-verified against the plan before
 * success. Auth headers are re-attached per redirect hop only to
 * Hugging Face hosts (enforced in Rust).
 *
 * A magnet plan's `url` is a magnet URI instead: the Rust side
 * fetches the torrent metadata and pieces from peers, verifying
 * piece hashes (and SHA-256 when the plan carries one). Size may
 * be 0 and sha256 empty until the metadata is known; both are
 * then omitted from the spec. There is no Kotlin fallback for
 * magnet plans — the caller fails honestly when this returns
 * null for one.
 *
 * Returns null when the native library is unavailable, so the
 * caller can fall back to the Kotlin [ResumableDownloader] /
 * DownloadManager path instead of failing.
 */
object RustDownloader {

    val isAvailable: Boolean get() = NativeLib.isAvailable

    /**
     * Blocking native download on the IO dispatcher. [id] keys the
     * native cancel flag (see [cancel]). Progress/stage callbacks
     * run on the native worker thread; keep them cheap.
     */
    suspend fun download(
        id: String,
        planned: PlannedFile,
        partial: File,
        authHeaders: Map<String, String>,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onStage: (stage: ResumeStage, attempt: Int) -> Unit,
    ): Result<File>? {
        if (!NativeLib.isAvailable) return null
        val specJson = JSONObject()
            .put("id", id)
            .put("url", planned.url)
            .put("dest", partial.absolutePath)
        // Unknown size / hash (magnet plan before metadata) are
        // omitted rather than sent as 0 / "".
        if (planned.size > 0) specJson.put("size", planned.size)
        if (planned.sha256.isNotEmpty()) specJson.put("sha256", planned.sha256)
        val spec = specJson
            .put("headers", JSONObject(authHeaders))
            .toString()
        val callback = object : DownloadCallback {
            override fun onProgress(done: Long, total: Long, stage: String, attempt: Int): Boolean {
                when (stage) {
                    "connecting" -> onStage(ResumeStage.CONNECTING, attempt)
                    "finding_peers" -> onStage(ResumeStage.FINDING_PEERS, attempt)
                    "retrying" -> onStage(ResumeStage.RETRYING, attempt)
                    "stalled" -> onStage(ResumeStage.STALLED, attempt)
                    // "downloading" / "verifying" carry byte counts.
                    else -> onProgress(done, if (total > 0) total else planned.size)
                }
                return true
            }
        }
        return withContext(Dispatchers.IO) {
            val raw = try {
                VibeLocalBridge.downloadFile(spec, callback)
            } catch (t: Throwable) {
                // UnsatisfiedLinkError on an older .so, etc.: let the
                // caller fall back instead of failing the download.
                return@withContext null
            }
            // The native call is not coroutine-cancellable; the
            // cancel flag (see [cancel]) stops it, and a cancelled
            // coroutine surfaces here instead of a fake success.
            currentCoroutineContext().ensureActive()
            val envelope = runCatching { JSONObject(raw) }.getOrNull()
                ?: return@withContext Result.failure(ResumeFailed("Native downloader returned no result"))
            if (envelope.optBoolean("ok")) {
                Result.success(partial)
            } else {
                val message = envelope.optString("error").ifBlank { "Download failed" }
                when (envelope.optString("kind")) {
                    "cancelled" -> throw CancellationException(message)
                    "hash_mismatch" -> Result.failure(ResumeFailed(message, hashMismatch = true))
                    else -> Result.failure(ResumeFailed(message))
                }
            }
        }
    }

    /** Stops the in-flight native download [id]; the partial is kept. */
    fun cancel(id: String) {
        if (!NativeLib.isAvailable) return
        runCatching { VibeLocalBridge.cancelDownload(id) }
    }
}
