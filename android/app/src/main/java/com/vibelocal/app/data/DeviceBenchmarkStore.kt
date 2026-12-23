package com.vibelocal.app.data

import com.vibelocal.app.core.DeviceBenchmarkPayload
import com.vibelocal.app.core.DeviceScore
import com.vibelocal.app.core.DeviceScoreParser
import com.vibelocal.app.core.DeviceSpeedStat
import com.vibelocal.app.core.VibeBenchRank
import com.vibelocal.app.core.QueuedSubmission
import com.vibelocal.app.core.SubmissionQueueLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Install identity + offline submission queue for device benchmarks.
 * The install id is random and resettable (reset severs the link to
 * past submissions). Submissions are manual and opt-in only: this
 * store never sends anything by itself; the UI calls [submit] after
 * the user previews the exact payload, and [retryQueued] only from
 * that same explicit action.
 */
class DeviceBenchmarkStore(private val dataDirs: DataDirManager) {

    private fun idFile() = File(dataDirs.dataDirPath, "benchmark_install_id.txt")
    private fun queueFile() = File(dataDirs.dataDirPath, "benchmark_submission_queue.json")
    private fun hashCacheFile() = File(dataDirs.dataDirPath, "benchmark_gguf_hash_cache.json")
    private fun rankCacheFile() = File(dataDirs.dataDirPath, "vibe_bench_rank_cache.json")

    /**
     * First 16 hex chars of the GGUF file's SHA-256, computed on IO
     * (a 1-2 GB model takes seconds; never on the UI thread) and
     * cached by path+size+mtime so repeat runs are instant. Null for
     * SAF/content-URI models and unreadable files: the payload
     * builder then keeps the run local-only instead of submitting an
     * unidentified model file.
     */
    suspend fun ggufSha256Prefix(path: String): String? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext null
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val cache = runCatching {
            JSONObject(hashCacheFile().readText())
        }.getOrDefault(JSONObject())
        cache.optString(key).takeIf { it.isNotBlank() }?.let { return@withContext it }
        val prefix = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(java.util.Locale.US, it) }.take(16)
        }.getOrNull() ?: return@withContext null
        try {
            cache.put(key, prefix)
            hashCacheFile().writeText(cache.toString())
        } catch (_: Exception) {
            // Cache is best-effort; the hash itself is already computed.
        }
        prefix
    }

    suspend fun installId(): String = withContext(Dispatchers.IO) {
        val f = idFile()
        val existing = if (f.isFile) f.readText().trim() else ""
        if (existing.isNotBlank()) existing
        else UUID.randomUUID().toString().also { f.writeText(it) }
    }

    suspend fun resetInstallId(): String = withContext(Dispatchers.IO) {
        UUID.randomUUID().toString().also { idFile().writeText(it) }
    }

    suspend fun queued(): List<QueuedSubmission> = withContext(Dispatchers.IO) {
        val f = queueFile()
        if (!f.isFile) return@withContext emptyList()
        runCatching {
            val arr = JSONObject(f.readText()).optJSONArray("queue") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    QueuedSubmission(
                        runUuid = it.optString("run_uuid"),
                        payloadJson = it.optString("payload"),
                        queuedAtMs = it.optLong("queued_at_ms"),
                    ).takeIf { q -> q.runUuid.isNotBlank() && q.payloadJson.isNotBlank() }
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun enqueue(item: QueuedSubmission) = withContext(Dispatchers.IO) {
        writeQueue(SubmissionQueueLogic.enqueue(queued(), item))
    }

    private fun writeQueue(items: List<QueuedSubmission>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("run_uuid", it.runUuid)
                    .put("payload", it.payloadJson)
                    .put("queued_at_ms", it.queuedAtMs),
            )
        }
        queueFile().writeText(JSONObject().put("queue", arr).toString())
    }

    /**
     * POST one payload. 410 = server kill switch; surfaced honestly.
     * On success returns the server-computed Device Score from the
     * response body, or null when the server sent none — the app
     * never estimates a score locally for an offline/queued run.
     */
    suspend fun submit(payloadJson: String): Result<DeviceScore?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(DeviceBenchmarkPayload.SUBMIT_URL).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payloadJson.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) error("server returned $code")
                val body = runCatching {
                    conn.inputStream.bufferedReader().readText()
                }.getOrDefault("")
                parseDeviceScore(body)
            } finally {
                conn.disconnect()
            }
        }
    }

    /** device_score may sit at the top level or under a result/data
     *  wrapper, with score_kind/score_version/speed_label/components
     *  as sibling fields next to it; the whole envelope is handed to
     *  the parser so those siblings are not dropped. Anything
     *  unparseable is honestly no score. */
    private fun parseDeviceScore(body: String): DeviceScore? {
        if (body.isBlank()) return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val envelopes = listOf(
            root,
            root.optJSONObject("result"),
            root.optJSONObject("data"),
            root.optJSONObject("entry"),
            root.optJSONObject("row"),
        )
        for (envelope in envelopes) {
            // Only an envelope that actually carries a score field:
            // an unrelated "score"/"value" elsewhere in the response
            // must never be dressed up as the Device Score.
            if (envelope == null ||
                (!envelope.has("device_score") && !envelope.has("device_score_value"))
            ) {
                continue
            }
            DeviceScoreParser.parse(jsonToPlain(envelope))?.let { return it }
        }
        return null
    }

    /** JSONObject/JSONArray -> plain maps/lists for the pure parser. */
    private fun jsonToPlain(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { jsonToPlain(value.opt(it)) }
        is JSONArray -> (0 until value.length()).map { jsonToPlain(value.opt(it)) }
        else -> value
    }

    /** Retry queued submissions; successes leave the queue. Returns
     *  how many were delivered. Any score the server returns for a
     *  retried (old) run is deliberately discarded here: it belongs
     *  to that queued run, and surfacing it would attribute it to
     *  whatever run is currently on screen. Called only from
     *  explicit user action. */
    suspend fun retryQueued(): Int = withContext(Dispatchers.IO) {
        var delivered = 0
        var remaining = queued()
        for (item in remaining.toList()) {
            if (submit(item.payloadJson).isSuccess) {
                remaining = SubmissionQueueLogic.remove(remaining, item.runUuid)
                delivered++
            }
        }
        writeQueue(remaining)
        delivered
    }

    /**
     * Community speed rows for this device from the hardware matrix.
     * Tolerant parsing: unknown/missing fields yield no row rather
     * than a fabricated number. Empty list = no data yet (honest).
     */
    suspend fun deviceStats(deviceModel: String, socChip: String): List<DeviceSpeedStat> =
        withContext(Dispatchers.IO) {
            runCatching {
                val q = "device=" + URLEncoder.encode(deviceModel, "UTF-8") +
                    "&soc=" + URLEncoder.encode(socChip, "UTF-8")
                val url = DeviceBenchmarkPayload.SUBMIT_URL
                    .replace("/api/telemetry/device", "/api/hardware-matrix") + "?" + q
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 15_000
                    if (conn.responseCode !in 200..299) return@runCatching emptyList()
                    val root = JSONObject(conn.inputStream.bufferedReader().readText())
                    val rows = root.optJSONArray("rows") ?: root.optJSONArray("matrix") ?: JSONArray()
                    (0 until rows.length()).mapNotNull { i ->
                        val r = rows.optJSONObject(i) ?: return@mapNotNull null
                        val median = r.optDouble(
                            "tg_tok_s_median",
                            r.optDouble("decode_tok_s_median", Double.NaN),
                        ).takeIf { it.isFinite() && it > 0 }
                        // Whole row as envelope: score_kind /
                        // score_version / speed_label may be sibling
                        // fields next to device_score.
                        val score = if (r.has("device_score") ||
                            r.has("device_score_value")
                        ) {
                            DeviceScoreParser.parse(jsonToPlain(r))
                        } else {
                            null
                        }
                        // A row needs at least one real server number.
                        if (median == null && score == null) return@mapNotNull null
                        DeviceSpeedStat(
                            // Catalog cards key on the HF repo id; the
                            // GGUF internal name is the fallback.
                            modelId = r.optString("hf_repo_id")
                                .takeIf { it.isNotBlank() && it != "null" }
                                ?: r.optString("model_id"),
                            quant = r.optString("quant"),
                            decodeTokSMedian = median,
                            decodeTokSP25 = r.optDouble("tg_tok_s_p25", Double.NaN).takeIf { it.isFinite() },
                            decodeTokSP75 = r.optDouble("tg_tok_s_p75", Double.NaN).takeIf { it.isFinite() },
                            samples = r.optInt("samples", r.optInt("sample_count", 0)),
                            estimated = r.optBoolean("estimated", false),
                            deviceScore = score,
                        )
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(emptyList())
        }

    /** Raw public configs leaderboard body, cached 6 h on disk
     * so opening Models does not hit the worker/D1 every time.
     * A stale cache is used when the network fails; no body at
     * all returns null and callers show no invented data. */
    private suspend fun leaderboardBody(): String? =
        withContext(Dispatchers.IO) {
            val cache = rankCacheFile()
            val fresh = cache.isFile &&
                System.currentTimeMillis() - cache.lastModified() < 6 * 60 * 60 * 1000L
            if (fresh) {
                runCatching { cache.readText() }.getOrNull()?.let {
                    return@withContext it
                }
            }
            runCatching {
                val url = DeviceBenchmarkPayload.SUBMIT_URL.replace(
                    "/api/telemetry/device",
                    "/api/leaderboard?view=configs",
                )
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 15_000
                    if (conn.responseCode !in 200..299) {
                        null
                    } else {
                        conn.inputStream.bufferedReader().readText().also {
                            runCatching { cache.writeText(it) }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: runCatching { cache.readText() }.getOrNull()
        }

    private fun leaderboardRows(body: String): List<JSONObject> {
        val trimmed = body.trim()
        val rows = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("rows") ?: root.optJSONArray("configs")
                ?: root.optJSONArray("results")
                ?: root.optJSONArray("leaderboard") ?: JSONArray()
        }
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    private fun rowModelId(row: JSONObject): String =
        row.optString("model_id")
            .takeIf { it.isNotBlank() && it != "null" }
            ?: row.optString("hf_repo_id")

    /**
     * Public Vibe Bench ranks for catalog cards. Rank is the
     * position among configs sorted by overall score. Only
     * model_id, quant and overall_score are read. No match or
     * no network = no rank, never an invented number.
     */
    suspend fun vibeBenchRanks(): List<VibeBenchRank> {
        val body = leaderboardBody() ?: return emptyList()
        return runCatching {
            leaderboardRows(body).filterNot {
                it.optBoolean("is_estimated", false)
            }.mapNotNull { r ->
                val score = r.optDouble("overall_score", Double.NaN)
                val modelId = rowModelId(r)
                val quant = r.optString("quant")
                if (!score.isFinite() || score <= 0 ||
                    modelId.isBlank() || quant.isBlank()
                ) {
                    null
                } else {
                    Triple(modelId, quant, score)
                }
            }.sortedByDescending { it.third }
                .mapIndexed { index, (modelId, quant, score) ->
                    VibeBenchRank(modelId, quant, index + 1, score)
                }
        }.getOrDefault(emptyList())
    }

    /**
     * Exact measured configs for the Models catalog (user,
     * 2026-12-21: only models benchmarked on bench.chukarai.cv).
     * Estimated rows are excluded. Thinking-mode duplicates of
     * the same repo + quant + file collapse to their best
     * score, keeping that config's leaderboard rank.
     */
    suspend fun vibeBenchCatalogConfigs(): List<com.vibelocal.app.core.VibeBenchCatalogConfig> {
        val body = leaderboardBody() ?: return emptyList()
        return runCatching {
            val ranked = leaderboardRows(body).filterNot {
                it.optBoolean("is_estimated", false)
            }.mapNotNull { r ->
                val score = r.optDouble("overall_score", Double.NaN)
                val modelId = rowModelId(r)
                val quant = r.optString("quant")
                if (!score.isFinite() || score <= 0 ||
                    modelId.isBlank() || quant.isBlank()
                ) {
                    null
                } else {
                    r to score
                }
            }.sortedByDescending { it.second }
            val best = linkedMapOf<String, com.vibelocal.app.core.VibeBenchCatalogConfig>()
            ranked.forEachIndexed { index, (r, score) ->
                val modelId = rowModelId(r)
                val quant = r.optString("quant").trim()
                val filename = r.optString("gguf_filename").trim()
                if (!modelId.contains("/") ||
                    !filename.endsWith(".gguf", ignoreCase = true) ||
                    quant.isBlank() || quant.equals("unknown", ignoreCase = true)
                ) {
                    return@forEachIndexed
                }
                val key = "${modelId.lowercase()}|${filename.lowercase()}"
                if (key in best) return@forEachIndexed
                val modes = r.optJSONArray("supported_reasoning_modes")
                val supportsThinking = if (modes != null) {
                    (0 until modes.length()).any {
                        val mode = modes.optString(it).lowercase()
                        mode.isNotBlank() && mode != "off" && mode != "none"
                    }
                } else {
                    val mode = r.optString("reasoning_mode").lowercase()
                    mode.isNotBlank() && mode != "off" && mode != "none"
                }
                best[key] = com.vibelocal.app.core.VibeBenchCatalogConfig(
                    modelId = modelId,
                    quant = quant,
                    filename = filename,
                    totalParamsB = r.optDouble("total_params_b", Double.NaN)
                        .takeIf { it.isFinite() && it > 0 },
                    supportsThinking = supportsThinking,
                    rank = index + 1,
                    score = score,
                )
            }
            best.values.sortedBy { it.rank }
        }.getOrDefault(emptyList())
    }

}
