package com.vibelocal.app.core

import com.vibelocal.app.util.bool
import com.vibelocal.app.util.double
import com.vibelocal.app.util.doubleMap
import com.vibelocal.app.util.firstDouble
import com.vibelocal.app.util.firstString
import com.vibelocal.app.util.int
import com.vibelocal.app.util.long
import com.vibelocal.app.util.str
import com.vibelocal.app.util.stringList
import com.vibelocal.app.util.stringMap
import com.vibelocal.app.util.strOrNull
import com.vibelocal.app.util.toObjectList
import org.json.JSONArray
import org.json.JSONObject

/**
 * Typed mirrors of the Vibe-Link HTTP/JNI payloads. Every value originates
 * from the engine (bridge or HTTP) — nothing here invents hardware numbers.
 * Parsing is defensive: unknown fields are ignored, missing fields get
 * neutral defaults so schema evolution cannot crash the UI.
 */

data class GpuInfo(
    val name: String,
    val vendor: String,
    val vramMb: Long,
    val backend: String,
) {
    companion object {
        fun fromJson(o: JSONObject): GpuInfo = GpuInfo(
            name = o.str("name", "Unknown GPU"),
            vendor = o.str("vendor"),
            vramMb = o.long("vram_mb"),
            backend = o.str("backend"),
        )
    }
}

data class PortableInfo(
    val available: Boolean,
    val root: String?,
) {
    companion object {
        fun fromJson(o: JSONObject): PortableInfo = PortableInfo(
            available = o.bool("available"),
            root = o.strOrNull("root"),
        )
    }
}

data class HardwareInfo(
    val os: String,
    val arch: String,
    val cpuModel: String,
    val cpuCores: Int,
    val cpuFlags: List<String>,
    val ramTotalMb: Long,
    val ramFreeMb: Long,
    val gpus: List<GpuInfo>,
    val preferredBackend: String,
    val tier: String,
    val portable: PortableInfo?,
) {
    companion object {
        fun fromJson(o: JSONObject): HardwareInfo = HardwareInfo(
            os = o.str("os"),
            arch = o.str("arch"),
            cpuModel = o.str("cpu_model"),
            cpuCores = o.int("cpu_cores"),
            cpuFlags = o.stringList("cpu_flags"),
            ramTotalMb = o.long("ram_total_mb"),
            ramFreeMb = o.long("ram_free_mb"),
            gpus = o.optJSONArray("gpus")?.toObjectList()?.map(GpuInfo::fromJson) ?: emptyList(),
            preferredBackend = o.str("preferred_backend"),
            tier = o.str("tier"),
            portable = o.optJSONObject("portable")?.let(PortableInfo::fromJson),
        )
    }
}

data class ModelCandidate(
    val modelId: String,
    val hfRepo: String,
    val filename: String,
    val quant: String,
    /** "moe" or "dense". */
    val family: String,
    val totalParamsB: Double,
    val activeParamsB: Double,
    val sizeBytes: Long,
    val downloadUrl: String,
    val estRamMb: Long,
    /** "vram" or "ram". */
    val fit: String,
    val ngl: Int,
    val reasons: List<String>,
    val estSpeedupVsDense7b: Double,
    /**
     * "measured" when [sizeBytes] is a catalog file size, "estimated"
     * when it is derived from bits-per-weight (Wave G registry
     * refresh). Older payloads omit it and read as estimated.
     */
    val sizeSource: String = "estimated",
    /** Vision projector file from the catalog, null when text-only. */
    val mmprojFilename: String? = null,
    val mmprojSizeBytes: Long = 0L,
    /** Catalog badges (`vision`, `fast`, `thinking`, …); empty for PC-era entries. */
    val badges: List<String> = emptyList(),
    /** The catalog forces this model onto CPU (mobile QAT builds). */
    val forceCpu: Boolean = false,
    /**
     * Magnet URI (`magnet:?xt=urn:btih:<infohash>`) for the same
     * file, when a torrent source is known; null when Hugging Face
     * is the only source. The catalog carries none yet.
     */
    val magnetUri: String? = null,
    /**
     * Expected lowercase hex SHA-256 of the file, when known. A
     * magnet download verifies torrent piece hashes always, and
     * this hash too when present.
     */
    val sha256: String? = null,
) {
    val isMoe: Boolean get() = family.equals("moe", ignoreCase = true)

    /** Only Hugging Face HTTPS URLs are ever handed to DownloadManager. */
    val isDownloadUrlTrusted: Boolean
        get() = downloadUrl.startsWith("https://huggingface.co/")

    companion object {
        fun fromJson(o: JSONObject): ModelCandidate = ModelCandidate(
            modelId = o.str("model_id"),
            hfRepo = o.str("hf_repo"),
            filename = o.str("filename"),
            quant = o.str("quant"),
            family = o.str("family", "dense"),
            totalParamsB = o.double("total_params_b"),
            activeParamsB = o.double("active_params_b"),
            sizeBytes = o.long("size_bytes"),
            downloadUrl = o.str("download_url"),
            estRamMb = o.long("est_ram_mb"),
            fit = o.str("fit", "ram"),
            ngl = o.int("ngl"),
            reasons = o.stringList("reasons"),
            estSpeedupVsDense7b = o.double("est_speedup_vs_dense_7b"),
            sizeSource = o.str("size_source", "estimated"),
            mmprojFilename = o.strOrNull("mmproj_filename"),
            mmprojSizeBytes = o.long("mmproj_size_bytes"),
            badges = o.stringList("badges"),
            forceCpu = o.bool("force_cpu"),
            magnetUri = o.strOrNull("magnet_uri"),
            sha256 = o.strOrNull("sha256"),
        )
    }
}

data class Recommendations(
    val tier: String,
    val rationale: String,
    val candidates: List<ModelCandidate>,
) {
    companion object {
        fun fromJson(o: JSONObject): Recommendations = Recommendations(
            tier = o.str("tier"),
            rationale = o.str("rationale"),
            candidates = o.optJSONArray("candidates")?.toObjectList()
                ?.map(ModelCandidate::fromJson) ?: emptyList(),
        )
    }
}

data class LeaderboardEntry(
    val id: String,
    val modelName: String,
    val modelId: String,
    val hfRepo: String?,
    val downloadUrl: String?,
    val quant: String?,
    val family: String?,
    val backend: String?,
    val device: String?,
    val profile: String?,
    val totalParamsB: Double,
    val activeParamsB: Double,
    val vibeQualityScore: Double,
    val powerPerParameter: Double,
    val paretoOptimal: Boolean,
    val pillarScores: Map<String, Double>,
    val provenance: String?,
) {
    companion object {
        fun fromJson(o: JSONObject): LeaderboardEntry {
            val modelId = o.firstString("model_id", "model", "id") ?: ""
            // Per-pillar scores may arrive as "pillar_scores" or "pillars" object.
            val pillars = o.doubleMap("pillar_scores").ifEmpty { o.doubleMap("pillars") }
            // The server/DB key is "hardware_profile"; older payloads used
            // "profile". Either way this is the profile the entry was
            // measured under — never a selectable list on the phone.
            val profile = o.strOrNull("hardware_profile") ?: o.strOrNull("profile")
            return LeaderboardEntry(
                id = o.firstString("id")
                    ?: (modelId + "|" + (profile ?: "") + "|" + o.str("backend")),
                modelName = o.firstString("model_name", "name", "model", "model_id") ?: modelId,
                modelId = modelId,
                hfRepo = o.strOrNull("hf_repo"),
                downloadUrl = o.firstString("download_url", "hf_url"),
                quant = o.strOrNull("quant"),
                family = o.strOrNull("family"),
                backend = o.strOrNull("backend"),
                device = o.strOrNull("device"),
                profile = profile,
                totalParamsB = o.firstDouble("total_params_b") ?: 0.0,
                activeParamsB = o.firstDouble("active_params_b") ?: 0.0,
                vibeQualityScore = o.firstDouble("vibe_quality_score", "quality_score") ?: 0.0,
                powerPerParameter = o.firstDouble("power_per_parameter") ?: 0.0,
                paretoOptimal = o.bool("pareto_optimal"),
                pillarScores = pillars,
                provenance = o.strOrNull("provenance"),
            )
        }
    }
}

data class LeaderboardData(
    val pillars: List<String>,
    val pillarLabels: Map<String, String>,
    val entries: List<LeaderboardEntry>,
) {
    companion object {
        /** The canonical 10 pillar ids, used when the payload omits the list. */
        val DEFAULT_PILLARS = listOf(
            "code_generation",
            "systems_polyglot",
            "math_reasoning",
            "hard_science_gpqa",
            "instruction_schema",
            "long_context_needle",
            "truthfulness_anti_sycophancy",
            "quant_retention_kl",
            "hardware_throughput",
            "latency_thermal_efficiency",
        )

        fun fromJson(o: JSONObject): LeaderboardData {
            val pillars = o.stringList("pillars").ifEmpty { DEFAULT_PILLARS }
            // The server payload still carries a "profiles" map for the web
            // leaderboard; the phone never reads it (HF-1.2: no picker, the
            // profile is the real device only).
            return LeaderboardData(
                pillars = pillars,
                pillarLabels = o.stringMap("pillar_labels"),
                entries = o.optJSONArray("entries")?.toObjectList()
                    ?.map(LeaderboardEntry::fromJson) ?: emptyList(),
            )
        }
    }
}

data class ThermalInfo(
    val celsius: Double?,
    val state: String,
) {
    companion object {
        fun fromJson(o: JSONObject): ThermalInfo = ThermalInfo(
            celsius = if (o.isNull("celsius")) null else o.optDouble("celsius").takeIf { !it.isNaN() },
            state = o.str("state", "unknown"),
        )
    }
}

data class ServerStatus(
    val ok: Boolean,
    val loadedModel: String?,
    val backend: String?,
    val engine: String?,
    val idleTimeoutSecs: Int,
    val thermal: ThermalInfo?,
    val lan: Boolean,
    val port: Int,
    /** PID of the `llama-server` child process, or null when no
     * model is loaded / the fallback engine runs in-process. */
    val serverPid: Int? = null,
    /** Context window the loaded model runs with, in tokens
     * (auto-picked at load); null when no model is loaded or the
     * server does not report it. */
    val contextTokens: Int? = null,
    /** Compute device: "HTP0" (Snapdragon Hexagon NPU) or "CPU". */
    val device: String? = null,
    /** Why the NPU was not used although Hexagon was detected. */
    val deviceNote: String? = null,
    /** Speculative decoding actually resident (engine status). */
    val speculative: Boolean = false,
    val draftModel: String? = null,
    val draftMax: Int? = null,
    val draftBackend: String? = null,
    /** CPU decode/batch threads the loaded server spawned with. */
    val nThreads: Int? = null,
    val nThreadsBatch: Int? = null,
    /** Performance cores masked to; empty = no mask, null =
     * engine did not report placement. */
    val perfCores: List<Int>? = null,
    /** Actual inference-child nice value, when readable. */
    val inferenceNice: Int? = null,
    /** The loaded model can actually see images (vision projector
     * loaded with it). False for a text-only model: the chat must
     * not send image parts then — llama-server rejects the whole
     * turn with a raw mmproj error. */
    val hasVision: Boolean = false,
    /** Projector has an audio encoder (GGUF-probed): voice goes
     * to the model itself, no external recogniser. */
    val hasAudio: Boolean = false,
    /** Omni model with vision: video attachments are sent as
     * ordered frames instead of blocked. */
    val hasVideo: Boolean = false,
    /** Sidecar spawn to healthy seconds, apart from tok/s. */
    val loadSecs: Double? = null,
) {
    companion object {
        fun fromJson(o: JSONObject): ServerStatus = ServerStatus(
            ok = o.bool("ok", true),
            loadedModel = o.strOrNull("loaded_model"),
            backend = o.strOrNull("backend"),
            engine = o.strOrNull("engine"),
            idleTimeoutSecs = o.int("idle_timeout_secs"),
            thermal = o.optJSONObject("thermal")?.let(ThermalInfo::fromJson),
            lan = o.bool("lan"),
            port = o.int("port"),
            serverPid = if (o.has("server_pid") && !o.isNull("server_pid")) {
                o.optInt("server_pid")
            } else {
                null
            },
            device = o.strOrNull("device"),
            deviceNote = o.strOrNull("device_note"),
            loadSecs = if (o.has("load_secs") && !o.isNull("load_secs")) {
                o.optDouble("load_secs").takeIf { it > 0.0 }
            } else {
                null
            },
            speculative = o.optBoolean("speculative", false),
            draftModel = o.strOrNull("draft_model"),
            draftMax = if (o.has("draft_max") && !o.isNull("draft_max")) {
                o.optInt("draft_max").takeIf { it > 0 }
            } else {
                null
            },
            draftBackend = o.strOrNull("draft_backend"),
            nThreads = if (o.has("n_threads") && !o.isNull("n_threads")) {
                o.optInt("n_threads").takeIf { it > 0 }
            } else {
                null
            },
            nThreadsBatch = if (o.has("n_threads_batch") && !o.isNull("n_threads_batch")) {
                o.optInt("n_threads_batch").takeIf { it > 0 }
            } else {
                null
            },
            perfCores = o.optJSONArray("perf_cores")?.let { arr ->
                (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it >= 0 }
            },
            inferenceNice = if (o.has("inference_nice") && !o.isNull("inference_nice")) {
                o.optInt("inference_nice").takeIf { it in -20..19 }
            } else {
                null
            },
            hasVision = o.bool("has_vision", false),
            hasAudio = o.bool("has_audio", false),
            hasVideo = o.bool("has_video", false),
            contextTokens = if (o.has("context_tokens") && !o.isNull("context_tokens")) {
                o.optInt("context_tokens").takeIf { it > 0 }
            } else {
                null
            },
        )
    }
}

data class VibeBenchResult(
    val model: String,
    val backend: String,
    val engine: String,
    val prefillTps: Double,
    val decodeTps: Double,
    val ttftMs: Double,
    val peakRamMb: Long,
    val durationS: Double,
    val provenance: String,
    val decodeTokens: Long = 0,
    val prefillTokens: Long = 0,
    val complete: Boolean = false,
    /** Context window the run actually used, captured by the engine
     *  before unload. Null when not reported (HTTP fallback, older
     *  engine) — the payload builder then refuses to submit rather
     *  than letting the server default it to 8192. */
    val ctxSize: Int? = null,
    /** Measured GPU layer fraction (hybrid/GPU runs). */
    val gpuOffloadFraction: Double? = null,
    val gpuLayersOffloaded: Int? = null,
    val gpuLayersTotal: Int? = null,
    /** CPU decode threads explicitly loaded for this run
     *  (Auto-tune thread stage); null = engine default. */
    val nThreads: Int? = null,
    /** Speculative run identity + measured acceptance. */
    val speculative: Boolean = false,
    val draftModel: String? = null,
    val draftMax: Int? = null,
    val draftBackend: String? = null,
    val draftTokens: Long? = null,
    val draftAccepted: Long? = null,
) {
    val draftAcceptanceRate: Double?
        get() = draftAcceptanceRate(draftTokens, draftAccepted)

    companion object {
        fun fromJson(o: JSONObject): VibeBenchResult = VibeBenchResult(
            model = o.str("model"),
            backend = o.str("backend"),
            engine = o.str("engine"),
            prefillTps = o.double("prefill_tps"),
            decodeTps = o.double("decode_tps"),
            ttftMs = o.double("ttft_ms"),
            peakRamMb = o.long("peak_ram_mb"),
            durationS = o.double("duration_s"),
            provenance = o.str("provenance", "measured"),
            decodeTokens = o.long("decode_tokens"),
            prefillTokens = o.long("prefill_tokens"),
            complete = o.optBoolean("complete", false),
            ctxSize = if (o.has("ctx_size") && !o.isNull("ctx_size")) {
                o.optInt("ctx_size").takeIf { it > 0 }
            } else {
                null
            },
            gpuOffloadFraction = if (o.has("gpu_offload_fraction") &&
                !o.isNull("gpu_offload_fraction")
            ) {
                o.optDouble("gpu_offload_fraction")
                    .takeIf { it.isFinite() && it >= 0.0 && it <= 1.0 }
            } else {
                null
            },
            gpuLayersOffloaded = if (o.has("gpu_layers_offloaded") &&
                !o.isNull("gpu_layers_offloaded")
            ) {
                o.optInt("gpu_layers_offloaded").takeIf { it >= 0 }
            } else {
                null
            },
            gpuLayersTotal = if (o.has("gpu_layers_total") &&
                !o.isNull("gpu_layers_total")
            ) {
                o.optInt("gpu_layers_total").takeIf { it > 0 }
            } else {
                null
            },
            nThreads = if (o.has("n_threads") && !o.isNull("n_threads")) {
                o.optInt("n_threads").takeIf { it in 1..256 }
            } else {
                null
            },
            speculative = o.optBoolean("speculative", false),
            draftModel = o.strOrNull("draft_model"),
            draftMax = if (o.has("draft_max") && !o.isNull("draft_max")) {
                o.optInt("draft_max").takeIf { it > 0 }
            } else {
                null
            },
            draftBackend = o.strOrNull("draft_backend"),
            draftTokens = if (o.has("draft_tokens") && !o.isNull("draft_tokens")) {
                o.optLong("draft_tokens").takeIf { it > 0 }
            } else {
                null
            },
            draftAccepted = if (o.has("draft_accepted") && !o.isNull("draft_accepted")) {
                o.optLong("draft_accepted").takeIf { it >= 0 }
            } else {
                null
            },
        )
    }
}

/** A .gguf file discovered in the models directory (internal storage or SAF). */
data class ModelFile(
    val name: String,
    /** Filesystem path when known; content URI string for SAF-only files. */
    val path: String,
    val sizeBytes: Long,
    val saf: Boolean,
    /** Chat-capable: shown in the top chat picker. STT/TTS/
     *  image/video category models and lone mmproj projectors
     *  list in Hub but not there. */
    val isChatModel: Boolean = true,
)

/** The engine's answer for one chat turn, beyond the text: usage and
 * timing for the message-details line. One parser handles both
 * shapes — the native ChatReply JSON and the raw llama-server
 * /v1/chat/completions JSON (usage + timings). Anything the shape
 * does not carry stays null; thinking tokens only exist on the
 * native shape (the server strips think blocks before returning). */
data class ChatReplyStats(
    val content: String,
    val promptTokens: Long?,
    val completionTokens: Long?,
    val tokensPerSec: Double?,
    val elapsedSecs: Double?,
    /** Exact numerator/denominator behind [tokensPerSec]
     * (server predicted_n/predicted_ms, or generated/elapsed
     * fallback). Null on old replies. Recorded so the rate
     * audits against token count and time, and a burst window
     * is not compared with a sustained one unlabelled. */
    val decodeTokens: Long? = null,
    val decodeSecs: Double? = null,
    val thinkingTokens: Long?,
    /** Prefill: prompt tokens actually processed, its time and
     * rate (assistant only; null = server reported no timings). */
    val prefillTokens: Long? = null,
    val prefillSecs: Double? = null,
    val prefillTokensPerSec: Double? = null,
    val model: String?,
    /** Server stopped at the token cap with partial text
     * (`finish_reason: "length"`): show it, with an honest note. */
    val truncated: Boolean = false,
    /** The user stopped a streaming reply: [content] is the
     * partial text generated up to the stop (may be empty when
     * stopped before the first visible token). */
    val cancelled: Boolean = false,
    /** Speculative draft proposed/accepted (null = unreported). */
    val draftTokens: Long? = null,
    val draftAccepted: Long? = null,
    /** CPU decode/batch threads the server spawned with. */
    val nThreads: Int? = null,
    val nThreadsBatch: Int? = null,
    /** Performance cores the worker pool was masked to; empty =
     * no mask spawned, null = engine did not report it. */
    val perfCores: List<Int>? = null,
    /** Actual inference-child nice value, when readable. */
    val inferenceNice: Int? = null,
    /** Efficiency cores UI/render threads were moved to during
     * generation; empty = affinity not applied, null = unreported. */
    val uiCores: List<Int>? = null,
)

fun parseChatReply(data: Any?): ChatReplyStats? {
    val o = data as? JSONObject ?: return null
    // A cancelled stream may carry empty content (stopped before
    // the first visible token) — that is a real reply shape, not
    // a parse failure. Anything else without content stays null.
    val content = extractChatContent(o)
        ?: if (o.optBoolean("cancelled", false)) "" else return null
    val usage = o.optJSONObject("usage")
    val timings = o.optJSONObject("timings")
    val promptTokens = if (!o.isNull("prompt_tokens")) {
        o.optLong("prompt_tokens")
    } else {
        usage?.takeUnless { it.isNull("prompt_tokens") }?.optLong("prompt_tokens")
    }
    val completionTokens = if (!o.isNull("tokens_generated")) {
        o.optLong("tokens_generated")
    } else {
        usage?.takeUnless { it.isNull("completion_tokens") }?.optLong("completion_tokens")
    }
    val decodeTokens = when {
        !o.isNull("decode_tokens") ->
            o.optLong("decode_tokens").takeIf { it > 0 }
        timings != null && !timings.isNull("predicted_n") ->
            timings.optLong("predicted_n").takeIf { it > 0 }
        else -> null
    }
    val decodeSecs = when {
        !o.isNull("decode_secs") ->
            o.optDouble("decode_secs").takeIf { it > 0.0 }
        timings != null && !timings.isNull("predicted_ms") ->
            (timings.optDouble("predicted_ms") / 1000.0).takeIf { it > 0.0 }
        else -> null
    }
    // Rate derives from its recorded basis when both halves
    // exist, so tok/s always equals decode tokens / decode
    // seconds in the details line.
    val tokensPerSec = decodeTokensPerSec(decodeTokens, decodeSecs)
        ?: if (!o.isNull("tok_per_sec")) {
            o.optDouble("tok_per_sec").takeIf { it > 0.0 }
        } else {
            null
        }
    val elapsedSecs = if (!o.isNull("elapsed_secs")) {
        o.optDouble("elapsed_secs").takeIf { it > 0.0 }
    } else if (timings != null && !timings.isNull("predicted_ms")) {
        (timings.optDouble("predicted_ms") / 1000.0).takeIf { it > 0.0 }
    } else {
        null
    }
    val thinkingTokens = if (!o.isNull("thinking_tokens")) {
        o.optLong("thinking_tokens").takeIf { it > 0 }
    } else {
        null
    }
    // Prefill amount/time/speed: native fields first, else the
    // raw server timings pair. Amount is tokens processed
    // (prompt_n), not usage prompt_tokens — cached prompt is
    // not re-processed and must not inflate the rate.
    val prefillTokens = when {
        !o.isNull("prefill_tokens") ->
            o.optLong("prefill_tokens").takeIf { it > 0 }
        timings != null && !timings.isNull("prompt_n") ->
            timings.optLong("prompt_n").takeIf { it > 0 }
        else -> null
    }
    val prefillSecs = when {
        !o.isNull("prefill_secs") ->
            o.optDouble("prefill_secs").takeIf { it > 0.0 }
        timings != null && !timings.isNull("prompt_ms") ->
            (timings.optDouble("prompt_ms") / 1000.0).takeIf { it > 0.0 }
        else -> null
    }
    val prefillTokensPerSec = when {
        !o.isNull("prompt_tok_per_sec") ->
            o.optDouble("prompt_tok_per_sec").takeIf { it > 0.0 }
        prefillTokens != null && prefillSecs != null ->
            prefillTokens / prefillSecs
        else -> null
    }
    val model = o.strOrNull("model")
    val truncated = o.optBoolean("truncated", false) ||
        o.optJSONArray("choices")?.optJSONObject(0)
            ?.optString("finish_reason") == "length"
    val cancelled = o.optBoolean("cancelled", false)
    val draftTokens = when {
        !o.isNull("draft_tokens") -> o.optLong("draft_tokens").takeIf { it > 0 }
        timings != null && !timings.isNull("draft_n") ->
            timings.optLong("draft_n").takeIf { it > 0 }
        else -> null
    }
    val draftAccepted = when {
        !o.isNull("draft_accepted") -> o.optLong("draft_accepted").takeIf { it >= 0 }
        timings != null && !timings.isNull("draft_n_accepted") ->
            timings.optLong("draft_n_accepted").takeIf { it >= 0 }
        else -> null
    }
    val nThreads = if (!o.isNull("n_threads")) {
        o.optInt("n_threads").takeIf { it > 0 }
    } else {
        null
    }
    val nThreadsBatch = if (!o.isNull("n_threads_batch")) {
        o.optInt("n_threads_batch").takeIf { it > 0 }
    } else {
        null
    }
    val perfCores = o.optJSONArray("perf_cores")?.let { arr ->
        (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it >= 0 }
    }
    val inferenceNice = if (!o.isNull("inference_nice")) {
        o.optInt("inference_nice").takeIf { it in -20..19 }
    } else {
        null
    }
    val uiCores = o.optJSONArray("ui_cores")?.let { arr ->
        (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it >= 0 }
    }
    return ChatReplyStats(
        content = content,
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        tokensPerSec = tokensPerSec,
        elapsedSecs = elapsedSecs,
        decodeTokens = decodeTokens,
        decodeSecs = decodeSecs,
        thinkingTokens = thinkingTokens,
        prefillTokens = prefillTokens,
        prefillSecs = prefillSecs,
        prefillTokensPerSec = prefillTokensPerSec,
        model = model,
        truncated = truncated,
        cancelled = cancelled,
        draftTokens = draftTokens,
        draftAccepted = draftAccepted,
        nThreads = nThreads,
        nThreadsBatch = nThreadsBatch,
        perfCores = perfCores,
        inferenceNice = inferenceNice,
        uiCores = uiCores,
    )
}

/**
 * One chat turn kept in the UI transcript. Per-message details
 * ([createdAtMs] and below) are recorded when the turn is made and
 * shown on tap under the bubble; they are all optional — messages
 * saved before details existed load with nulls, and the detail line
 * shows only what is actually known, never a fabricated number.
 * Token counts and speeds exist only for assistant replies: the
 * engine reports usage per turn, and there is no per-user-message
 * token count in the data, so user messages show date/time + model
 * only. First-token latency is absent on purpose (non-streaming
 * chat has no first token) and is never shown as 0.
 */
data class ChatMessage(
    val role: String,
    val content: String,
    val isError: Boolean = false,
    /** When this message was recorded, epoch ms. */
    val createdAtMs: Long? = null,
    /** Model that generated this reply (assistant) or was loaded when
     * sent (user). Null when unknown. */
    val modelName: String? = null,
    /** Prompt tokens for the turn — the whole context (assistant only). */
    val promptTokens: Long? = null,
    /** Tokens generated for this reply, visible text only (assistant only). */
    val completionTokens: Long? = null,
    /** Decode speed in tokens/sec (assistant only; null/0 = unknown). */
    val tokensPerSec: Double? = null,
    /** How long the reply took, seconds (assistant only). */
    val elapsedSecs: Double? = null,
    /** Exact decode numerator/denominator behind
     * [tokensPerSec]; null on old messages. */
    val decodeTokens: Long? = null,
    val decodeSecs: Double? = null,
    /** Tokens spent thinking, for thinking models (assistant only;
     * shown only when > 0). */
    val thinkingTokens: Long? = null,
    /** Prefill amount/time/speed for the turn (assistant only;
     * null when the server reported no timings). */
    val prefillTokens: Long? = null,
    val prefillSecs: Double? = null,
    val prefillTokensPerSec: Double? = null,
    /** Speculative draft proposed/accepted for the turn. */
    val draftTokens: Long? = null,
    val draftAccepted: Long? = null,
    /** CPU decode/batch threads the reply ran at (assistant only). */
    val nThreads: Int? = null,
    val nThreadsBatch: Int? = null,
    /** Performance cores masked to (assistant only); empty = no
     * mask, null = not reported for this message. */
    val perfCores: List<Int>? = null,
    /** Actual inference-child nice value (assistant only). */
    val inferenceNice: Int? = null,
    /** Efficiency cores UI/render threads ran on (assistant only). */
    val uiCores: List<Int>? = null,
    /** Thinking level the reply was generated with, display
     * label ("High", "XHigh", "Standard", "Harder", "Deep",
     * "Off", "On" — the level actually sent, captured at send
     * time; assistant only, null for older messages). */
    val thinkingLevel: String? = null,
    /** Sampling settings the reply was generated with (assistant only). */
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val repeatPenalty: Double? = null,
    /** True when this user message was sent with a file attached
     * (image or text file — videos are shown, not sent, so they can
     * never be part of a sent message). Recorded at send time: the
     * file contents ride in [content] as quoted blocks, so the fact
     * would otherwise be lost. Drives the bubble form — a message
     * sent with a file gets the sharper sender-side corner. False
     * for messages saved before this field existed. */
    val hasAttachments: Boolean = false,
    /** Which message this message replies to, if it is a reply.
     * Stored so the bubble can render the "You replied to …" header
     * and the nested quote card from it, instead of showing the raw
     * `> quote` block that is prepended to [content] for the model.
     * Null for messages saved before this field existed (their quote
     * still shows as raw `> quote` text, as before). */
    val replyTo: ReplyReference? = null,
    /**
     * The user's reaction to THIS message (assistant messages only,
     * set from the long-press quick row / double-tap). One reaction
     * per message: tapping another emoji replaces it, tapping the
     * same one removes it. Always the BASE emoji (see
     * [normalizeReaction]) — a skin tone or heart colour is display
     * only and is never stored here. Persisted as `reaction` in
     * session JSON, so it survives export/import and edit. It is
     * metadata, not content: it never appears in the message text,
     * in copy, or in markdown export. The model learns about it
     * only through the plain-text note [reactionNote] inserts into
     * the payload of the NEXT user turn — a reaction alone sends
     * nothing.
     */
    val reaction: String? = null,
    /**
     * The AI's reaction to THIS message (user messages only). Set
     * only by parsing a trailing reaction marker (canonical
     * `[react:<emoji>]` or an accepted variant) off the model's
     * reply (see [parseAiReactionMarker]); a missing or malformed
     * marker leaves this null — never a guessed reaction. The
     * emoji may be outside the quick seven (e.g. 😊). Persisted as
     * `ai_reaction`. The marker
     * itself is never stored, exported, copied, or sent back to
     * the model as content.
     */
    val aiReaction: String? = null,
)

/**
 * Which message a user message replies to. [role] is the quoted
 * message's sender ([ChatRoles.USER] or [ChatRoles.ASSISTANT]);
 * [text] is its full text (the bubble truncates it for display);
 * [modelName] is the quoted assistant message's model file name,
 * shortened for display with [parseModelDisplayName] — null for
 * replies to the user's own messages.
 */
data class ReplyReference(
    val role: String,
    val text: String,
    val modelName: String? = null,
    /** True when [text] is a selected excerpt (Telegram-style
     * quote) rather than the whole message. The send payload
     * labels it as a partial quote so the model knows the user
     * is pointing at that part specifically. */
    val isExcerpt: Boolean = false,
    /** Identity of the quoted message, recorded at reply time so
     * tapping the quote can scroll back to the original even
     * after later messages, deletions above it, or an edit of
     * its text. [targetCreatedAtMs] is the quoted message's own
     * timestamp; [targetIndex] its position when quoted (a
     * tie-breaker / fallback for messages with no timestamp).
     * Both null on replies saved before this existed — those
     * resolve by role + text search instead. */
    val targetCreatedAtMs: Long? = null,
    val targetIndex: Int? = null,
)

/** The text a message shows in its bubble: a reply's stored
 * content starts with the `> quote` block the send path
 * prepends, which the bubble renders as the nested card
 * instead. Mirrors the UI's strip so a reply-to-a-reply still
 * matches its original by the words the user actually saw. */
private fun replyMatchText(message: ChatMessage): String {
    val content = message.content.trim()
    if (message.replyTo == null) return content
    val lines = content.lines()
    var i = 0
    while (i < lines.size && lines[i].startsWith(">")) i++
    if (i == 0) return content
    val rest = lines.drop(i).joinToString("\n").trim()
    return rest.ifBlank { content }
}

/**
 * Finds the message a reply quotes, for tap-to-jump: the index
 * in [messages] of the original, searching only before
 * [replyIndex] (a reply always quotes an earlier message).
 * Identity first — the recorded timestamp (with the recorded
 * index breaking ties between same-millisecond messages) —
 * so duplicates and later edits cannot send the jump to the
 * wrong bubble. A recorded identity that no longer exists
 * (the original was deleted) returns null rather than
 * guessing a lookalike. Replies saved before identity was
 * recorded fall back to the nearest preceding message from
 * the same sender whose shown text is the quoted text (or,
 * for an excerpt, contains it), preferring a model-name
 * match for assistant quotes. Null when nothing matches.
 */
fun resolveReplyTargetIndex(
    messages: List<ChatMessage>,
    replyIndex: Int,
    ref: ReplyReference,
): Int? {
    val limit = minOf(replyIndex, messages.size)
    if (limit <= 0) return null
    val recordedAt = ref.targetCreatedAtMs
    if (recordedAt != null) {
        val matches = (0 until limit).filter { i ->
            messages[i].role == ref.role &&
                messages[i].createdAtMs == recordedAt
        }
        if (matches.isEmpty()) return null
        val recordedIndex = ref.targetIndex
        return if (recordedIndex != null && recordedIndex in matches) {
            recordedIndex
        } else {
            matches.last()
        }
    }
    val quoted = ref.text.trim()
    if (quoted.isBlank()) return null
    fun textMatches(i: Int): Boolean {
        if (messages[i].role != ref.role) return false
        // Error bubbles can be replied to and carry no timestamp,
        // so they must match here or the jump falsely reports the
        // original gone. A reply to a reply records the original's
        // full stored content (quote block included) as ref.text,
        // while its bubble shows the stripped text — match either.
        val shown = replyMatchText(messages[i])
        val raw = messages[i].content.trim()
        return if (ref.isExcerpt) {
            shown.contains(quoted) || raw.contains(quoted)
        } else {
            shown == quoted || raw == quoted
        }
    }
    val recordedIndex = ref.targetIndex
    if (recordedIndex != null && recordedIndex in 0 until limit &&
        textMatches(recordedIndex)
    ) {
        return recordedIndex
    }
    val candidates = (0 until limit).filter(::textMatches)
    if (candidates.isEmpty()) return null
    val modelName = ref.modelName
    if (modelName != null) {
        candidates.lastOrNull { messages[it].modelName == modelName }
            ?.let { return it }
    }
    return candidates.last()
}

object ChatRoles {
    const val USER = "user"
    const val ASSISTANT = "assistant"
    const val SYSTEM = "system"
}

/**
 * Extracts assistant text from a chat payload. Handles the OpenAI shape
 * (choices[0].message.content) as well as simpler {"content": "..."} /
 * {"response": "..."} / plain-string envelopes the bridge may return.
 */
fun extractChatContent(data: Any?): String? = when (data) {
    is String -> data.takeIf { it.isNotBlank() }
    is JSONObject -> {
        val choices = data.optJSONArray("choices")
        val first = choices?.optJSONObject(0)
        val message = first?.optJSONObject("message")
        message?.strOrNull("content")
            ?: first?.strOrNull("text")
            ?: data.firstString("content", "response", "text", "output")
    }
    else -> null
}

/** Builds the OpenAI-style messages array for POST /v1/chat/completions. */
fun buildMessagesArray(history: List<ChatMessage>): JSONArray {
    val arr = JSONArray()
    for (m in history) {
        if (m.isError) continue
        arr.put(JSONObject().put("role", m.role).put("content", m.content))
    }
    return arr
}