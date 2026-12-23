package com.vibelocal.app.core

/**
 * Device benchmark payload v2 (design 2026-12-14, sections 3/6/12/14).
 * Pure Kotlin: builds the exact JSON the user previews before any
 * submission. Nothing here touches the network or Android APIs, so the
 * contract test runs it standalone against a golden fixture.
 *
 * Privacy: install_id is a random, resettable UUID. No IMEI, serial,
 * phone number or account identifier ever enters the payload.
 */

/** Run tiers with hard wall-clock caps (design section 13). */
enum class BenchmarkTier(val budgetSecs: Int, val label: String) {
    QUICK(35, "Quick"),
    STANDARD(100, "Standard"),
    FULL(240, "Full"),
    /** Auto-tune probe point (split/thread stages, 15 s each;
     *  the sustained winner run is longer — see
     *  AUTOTUNE_SUSTAINED_SECS). Never a Device Score config —
     *  Run Score only. */
    AUTOTUNE(15, "Auto-tune"),
}

data class DeviceIdentity(
    val deviceModel: String,
    /** Commercial name (e.g. "Nothing Phone (2a)"); null when the
     *  device does not report one — omitted, never the board code. */
    val deviceName: String?,
    /** Null when the hardware scan did not identify the SoC; the
     *  payload then omits soc_chip instead of inventing "unknown". */
    val socChip: String?,
    val ramGb: Int,
    val osPlatform: String = "android",
    val osVersion: String,
    val appVersion: String,
    val engineBuild: String,
)

data class BenchmarkConfig(
    val backend: String,
    val engine: String,
    val threads: Int?,
    val ctxSize: Int?,
    val kvCacheQuant: String?,
    val flashAttn: Boolean?,
    val npuAvailable: Boolean,
    val offloadFraction: Double?,
    /** Measured GPU layer fraction for a hybrid run; null
     *  otherwise. Emitted flat + config as
     *  gpu_offload_fraction. */
    val gpuOffloadFraction: Double? = null,
    /** Actual GPU layers offloaded / total from the engine log. */
    val gpuLayersOffloaded: Int? = null,
    val gpuLayersTotal: Int? = null,
    /** Pro speculative run: draft identity + measured
     *  acceptance. speculative runs are Run Score only, never
     *  Device Score (the reference config has no draft). */
    val speculative: Boolean = false,
    val draftModel: String? = null,
    val draftMax: Int? = null,
    val draftBackend: String? = null,
    val draftTokens: Long? = null,
    val draftAccepted: Long? = null,
)

data class BenchmarkModelIdentity(
    val modelId: String?,
    /** Hugging Face repo id, only when the app catalog knows it for
     *  this exact file; null (omitted) for manually added files. */
    val hfRepoId: String? = null,
    val filename: String,
    val quant: String?,
    val ggufSha256Prefix: String?,
    val fileSizeBytes: Long,
    val architecture: String?,
    val modelFormat: String = "gguf",
)

data class BenchmarkConditions(
    val batteryPctStart: Int?,
    val charging: Boolean?,
    val thermalStateStart: String?,
    val thermalStateEnd: String?,
    val runType: String = "speed_test",
    val durationS: Double,
)

data class BenchmarkResults(
    val prefillTokS: Double,
    val decodeTokS: Double,
    val ttftMs: Double,
    val peakRamMb: Double,
    val decodeTokens: Long,
    val prefillTokens: Long,
) {
    /** Minimum sample gate (design 13): below this the run is local-only. */
    val complete: Boolean get() = decodeTokens >= 32 && prefillTokens >= 128
}

object DeviceBenchmarkPayload {
    const val SCHEMA_VERSION = 2
    const val SUBMIT_URL = "https://vibebench-orchestrator.chukarai.workers.dev/api/telemetry/device"

    fun build(
        installId: String,
        runUuid: String,
        tier: BenchmarkTier,
        device: DeviceIdentity,
        config: BenchmarkConfig,
        model: BenchmarkModelIdentity,
        conditions: BenchmarkConditions,
        results: BenchmarkResults,
    ): String {
        require(results.complete) { "incomplete run is never submitted" }

        // Server contract (worker handlePostDeviceTelemetry): the flat
        // fields below are what the endpoint actually reads. It 400s on
        // missing os_platform/backend/model_id/quant and silently
        // defaults ctx_size=8192, thermal_state=unknown,
        // run_type=speed_test, gguf_sha256_prefix/app_version=null when
        // the flat fields are absent — so every one is emitted here
        // from the nested values, and anything unknown or out of the
        // server's bounds refuses to build (run stays local-only)
        // instead of submitting a payload the server rejects or
        // completes with fabricated defaults.
        val osPlatform = device.osPlatform.trim().lowercase()
        require(osPlatform in SERVER_OS_PLATFORMS) { "os_platform not in server enum: $osPlatform" }
        val flatBackend = canonicalBackend(config.backend)
            ?: throw IllegalArgumentException("backend not in server enum: ${config.backend}")
        // Hybrid is only honest with its measured partial
        // fraction; a hybrid payload without one (or with a
        // full/zero fraction) refuses to build.
        val gpuFraction = config.gpuOffloadFraction
        require(
            gpuFraction == null ||
                (gpuFraction.isFinite() && gpuFraction >= 0.0 && gpuFraction <= 1.0),
        ) { "gpu_offload_fraction must be between 0 and 1: $gpuFraction" }
        require(
            flatBackend != "hybrid" ||
                (gpuFraction != null && gpuFraction > 0.0 && gpuFraction < 1.0),
        ) {
            "hybrid run without measured partial gpu_offload_fraction stays local-only"
        }
        val threads = config.threads
        require(threads == null || threads in 1..256) {
            "threads must be an integer in 1..256: $threads"
        }
        val gpuLayersOffloaded = config.gpuLayersOffloaded
        val gpuLayersTotal = config.gpuLayersTotal
        require(
            (gpuLayersOffloaded == null && gpuLayersTotal == null) ||
                (gpuLayersOffloaded != null && gpuLayersTotal != null &&
                    gpuLayersTotal > 0 &&
                    gpuLayersOffloaded in 0..gpuLayersTotal),
        ) { "gpu layers must be offloaded/total with 0 <= offloaded <= total" }
        val modelId = model.modelId?.trim().orEmpty()
        require(modelId.length >= 2) { "model_id unknown; run stays local-only" }
        val quant = model.quant?.trim().orEmpty()
        // The GGUF parser reports the literal "UNKNOWN" when neither
        // general.file_type nor the filename carries a quant tag;
        // that is unknown identity, not a quant.
        require(quant.length >= 2 && !quant.equals("UNKNOWN", ignoreCase = true)) {
            "quant unknown; run stays local-only"
        }
        val ctxSize = config.ctxSize
        require(ctxSize != null && ctxSize in 512..1_048_576) {
            "ctx_size unknown or out of server bounds (512..1048576): $ctxSize"
        }
        val shaPrefix = model.ggufSha256Prefix?.trim()?.lowercase().orEmpty()
        require(SHA_PREFIX.matches(shaPrefix)) {
            "gguf_sha256_prefix unknown or malformed; run stays local-only"
        }
        require(device.deviceModel.trim().length >= 2) { "device_model required (2..80 chars)" }
        require(device.appVersion.isNotBlank()) { "app_version unknown; run stays local-only" }
        require(device.ramGb in 1..1024) { "ram_gb out of server bounds (1..1024): ${device.ramGb}" }
        require(model.filename.isNotBlank()) { "filename required" }
        require(model.fileSizeBytes > 0) { "file_size_bytes unknown; run stays local-only" }
        // Speculative identity must be complete and honest:
        // a speculative payload without draft model/length, or
        // with impossible acceptance counts, stays local-only.
        val draftAcceptance = draftAcceptanceRate(config.draftTokens, config.draftAccepted)
        require(!config.speculative || (
            !config.draftModel.isNullOrBlank() &&
                config.draftMax in SPECULATIVE_DRAFT_LENGTHS &&
                config.draftBackend in listOf("cpu", "vulkan", "hybrid", "hexagon")
            )) {
            "speculative run without complete draft identity stays local-only"
        }
        require(
            (config.draftTokens == null && config.draftAccepted == null) ||
                draftAcceptance != null,
        ) { "draft acceptance counts inconsistent; run stays local-only" }
        val runType = conditions.runType.trim().lowercase()
        require(runType in SERVER_RUN_TYPES) { "run_type not in server enum: $runType" }
        // End state wins (conditions during the run), else start, else
        // honestly "unknown" — never a guessed nominal.
        val thermalState = (conditions.thermalStateEnd ?: conditions.thermalStateStart)
            ?.trim()?.lowercase() ?: "unknown"
        require(thermalState in SERVER_THERMAL_STATES) {
            "thermal_state not in server enum: $thermalState"
        }
        val deviceName = device.deviceName?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
        val socChip = device.socChip?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
        val hfRepoId = model.hfRepoId?.trim()
            ?.takeIf { HF_REPO_ID.matches(it) }
        require(results.prefillTokS.isFinite() && results.prefillTokS in 0.1..50_000.0) {
            "pp_tok_s out of server bounds (0.1..50000): ${results.prefillTokS}"
        }
        require(results.decodeTokS.isFinite() && results.decodeTokS in 0.05..2_000.0) {
            "tg_tok_s out of server bounds (0.05..2000): ${results.decodeTokS}"
        }
        require(osPlatform !in MOBILE_PLATFORMS || results.decodeTokS <= 350.0) {
            "tg_tok_s exceeds plausible mobile ceiling (350): ${results.decodeTokS}"
        }
        require(results.ttftMs.isFinite() && results.ttftMs in 0.0..600_000.0) {
            "ttft_ms out of server bounds (0..600000): ${results.ttftMs}"
        }
        require(results.peakRamMb.isFinite() && results.peakRamMb in 64.0..524_288.0) {
            "peak_ram_mb out of server bounds (64..524288): ${results.peakRamMb}"
        }

        val b = StringBuilder()
        b.append('{')
        b.field("schema_version", SCHEMA_VERSION.toString(), first = true)
        b.field("install_id", installId.json())
        b.field("run_uuid", runUuid.json())
        b.field("tier", tier.name.lowercase().json())
        b.field("provenance", "community".json())
        // Flat compatibility fields: the existing endpoint and
        // hardware-matrix keep working without the nested curves.
        b.field("pp_tok_s", results.prefillTokS.num())
        b.field("tg_tok_s", results.decodeTokS.num())
        b.field("ttft_ms", results.ttftMs.num())
        b.field("peak_ram_mb", results.peakRamMb.num())
        b.field("device_model", device.deviceModel.json())
        deviceName?.let { b.field("device_name", it.json()) }
        socChip?.let { b.field("soc_chip", it.json()) }
        b.field("ram_gb", device.ramGb.toString())
        b.field("os_platform", osPlatform.json())
        b.field("app_version", device.appVersion.json())
        // Flat backend is canonicalised to the server enum; the true
        // backend name stays verbatim in config.backend below.
        b.field("backend", flatBackend.json())
        // Flat integer, not only config.threads: the server reads
        // flat fields and stored null when this was nested-only.
        threads?.let { b.field("threads", it.toString()) }
        gpuFraction?.let { b.field("gpu_offload_fraction", it.num()) }
        gpuLayersOffloaded?.let { b.field("gpu_layers_offloaded", it.toString()) }
        gpuLayersTotal?.let { b.field("gpu_layers_total", it.toString()) }
        if (config.speculative) {
            b.field("speculative", "true")
            b.field("draft_model", config.draftModel!!.json())
            b.field("draft_max", config.draftMax.toString())
            b.field("draft_backend", config.draftBackend!!.json())
            config.draftTokens?.let { b.field("draft_tokens", it.toString()) }
            config.draftAccepted?.let { b.field("draft_accepted", it.toString()) }
            draftAcceptance?.let { b.field("draft_acceptance_rate", it.num()) }
        }
        b.field("engine", config.engine.json())
        b.field("model_id", modelId.json())
        hfRepoId?.let { b.field("hf_repo_id", it.json()) }
        b.field("filename", model.filename.json())
        b.field("quant", quant.json())
        b.field("gguf_sha256_prefix", shaPrefix.json())
        b.field("ctx_size", ctxSize.toString())
        b.field("run_type", runType.json())
        b.field("thermal_state", thermalState.json())

        b.append(",\"device\":{")
        b.field("device_model", device.deviceModel.json(), first = true)
        deviceName?.let { b.field("device_name", it.json()) }
        socChip?.let { b.field("soc_chip", it.json()) }
        b.field("ram_gb", device.ramGb.toString())
        b.field("os_platform", osPlatform.json())
        b.field("os_version", device.osVersion.json())
        b.field("app_version", device.appVersion.json())
        b.field("engine_build", device.engineBuild.json())
        b.append('}')

        b.append(",\"config\":{")
        b.field("backend", config.backend.json(), first = true)
        b.field("engine", config.engine.json())
        threads?.let { b.field("threads", it.toString()) }
        b.field("ctx_size", ctxSize.toString())
        config.kvCacheQuant?.let { b.field("kv_cache_quant", it.json()) }
        config.flashAttn?.let { b.field("flash_attn", it.toString()) }
        b.field("npu_available", config.npuAvailable.toString())
        config.offloadFraction?.let { b.field("offload_fraction", it.num()) }
        gpuFraction?.let { b.field("gpu_offload_fraction", it.num()) }
        gpuLayersOffloaded?.let { b.field("gpu_layers_offloaded", it.toString()) }
        gpuLayersTotal?.let { b.field("gpu_layers_total", it.toString()) }
        if (config.speculative) {
            b.field("speculative", "true")
            b.field("draft_model", config.draftModel!!.json())
            b.field("draft_max", config.draftMax.toString())
            b.field("draft_backend", config.draftBackend!!.json())
            config.draftTokens?.let { b.field("draft_tokens", it.toString()) }
            config.draftAccepted?.let { b.field("draft_accepted", it.toString()) }
            draftAcceptance?.let { b.field("draft_acceptance_rate", it.num()) }
        }
        b.append('}')

        b.append(",\"model\":{")
        b.field("model_id", modelId.json(), first = true)
        hfRepoId?.let { b.field("hf_repo_id", it.json()) }
        b.field("filename", model.filename.json())
        b.field("quant", quant.json())
        b.field("gguf_sha256_prefix", shaPrefix.json())
        b.field("file_size_bytes", model.fileSizeBytes.toString())
        model.architecture?.let { b.field("architecture", it.json()) }
        b.field("model_format", model.modelFormat.json())
        b.append('}')

        b.append(",\"conditions\":{")
        var firstCond = true
        conditions.batteryPctStart?.let { b.field("battery_pct_start", it.toString(), first = firstCond); firstCond = false }
        conditions.charging?.let { b.field("charging", it.toString(), first = firstCond); firstCond = false }
        conditions.thermalStateStart?.let { b.field("thermal_state_start", it.json(), first = firstCond); firstCond = false }
        conditions.thermalStateEnd?.let { b.field("thermal_state_end", it.json(), first = firstCond); firstCond = false }
        b.field("run_type", runType.json(), first = firstCond)
        b.field("duration_s", conditions.durationS.num())
        b.append('}')

        b.append(",\"results\":{")
        b.field("ttft_ms", results.ttftMs.num(), first = true)
        b.field("peak_ram_mb", results.peakRamMb.num())
        // No ctx on the curve points: the measured rates are not
        // taken at a single context depth (prefill is one ~512-token
        // prompt inside the ctx_size window, decode depth grows
        // across chunks), so stamping either 512 or ctx_size here
        // would claim a depth the run never measured at. The real
        // window is already flat + config.ctx_size; the server
        // reads the flat fields and ignores these nested points.
        b.append(",\"prefill\":[{\"tok_s\":").append(results.prefillTokS.num()).append("}]")
        b.append(",\"decode\":[{\"tok_s\":").append(results.decodeTokS.num()).append("}]")
        b.field("decode_tokens", results.decodeTokens.toString())
        b.field("prefill_tokens", results.prefillTokens.toString())
        b.append('}')

        b.append('}')
        return b.toString()
    }

    // Server enums (worker VALID_* sets). Keep in sync deliberately:
    // a value outside them is a 400 or a silently fabricated default.
    private val SERVER_OS_PLATFORMS = setOf("ios", "android", "macos", "windows", "linux")
    private val MOBILE_PLATFORMS = setOf("ios", "android")
    private val SERVER_RUN_TYPES = setOf("speed_test", "passive", "autotune", "speculative")
    private val SERVER_THERMAL_STATES = setOf("nominal", "fair", "serious", "critical", "unknown")
    private val SHA_PREFIX = Regex("^[0-9a-f]{8,64}$")
    private val HF_REPO_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._-]*$")

    /** Map a true backend name to the server enum, or null when it has
     *  no honest equivalent (e.g. the builtin micro-eval fallback is
     *  not a device backend and must never be submitted as one). */
    private fun canonicalBackend(backend: String): String? =
        when (backend.trim().lowercase()) {
            "metal", "vulkan", "hybrid", "opencl", "cuda", "cpu", "qnn", "coreml", "mlx", "sycl" ->
                backend.trim().lowercase()
            "core_ml", "core-ml" -> "coreml"
            "hexagon", "htp" -> "qnn"
            else -> null
        }

    private fun StringBuilder.field(name: String, rawValue: String, first: Boolean = false) {
        if (!first) append(',')
        append('"').append(name).append("\":").append(rawValue)
    }

    private fun String.json(): String {
        val out = StringBuilder("\"")
        for (c in this) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u%04x".format(java.util.Locale.US, c.code)) else out.append(c)
            }
        }
        return out.append('"').toString()
    }

    private fun Double.num(): String =
        if (isFinite()) "%.4f".format(java.util.Locale.US, this).trimEnd('0').trimEnd('.').ifEmpty { "0" } else "0"
}

/** One queued submission; deduped by run_uuid (idempotency, design 12.6). */
data class QueuedSubmission(val runUuid: String, val payloadJson: String, val queuedAtMs: Long)

object SubmissionQueueLogic {
    fun enqueue(existing: List<QueuedSubmission>, item: QueuedSubmission): List<QueuedSubmission> =
        if (existing.any { it.runUuid == item.runUuid }) existing else existing + item

    fun remove(existing: List<QueuedSubmission>, runUuid: String): List<QueuedSubmission> =
        existing.filterNot { it.runUuid == runUuid }
}

/**
 * Server-computed Device Score (score v1). The app never computes
 * or estimates this locally: it is shown only when the server
 * returns it after a submission or in a hardware-matrix row, so an
 * offline/queued run has no score rather than an invented one.
 * [kind] is the server's own label ("device" aggregate vs "run"
 * single submission) and is displayed verbatim-normalised, never
 * inferred. [speedLabel] likewise comes from the server only.
 */
data class DeviceScoreComponent(
    val key: String,
    val label: String,
    val score: Double?,
    val rawValue: Double?,
    val rawUnit: String?,
)

data class DeviceScore(
    val score: Double,
    val version: Int?,
    val kind: String?,
    val speedLabel: String?,
    val components: List<DeviceScoreComponent>,
    val raw: List<DeviceScoreComponent>,
) {
    /** AnTuTu-style grouped integer, e.g. 12,345. */
    val formattedScore: String
        get() = "%,d".format(java.util.Locale.US, kotlin.math.round(score).toLong())

    /** Small print under the big number; null when the server did
     *  not state a version — never an invented "v1". */
    val versionLabel: String? get() = version?.let { "Score v$it" }

    /** Card title follows the server's score_kind, never assumed. */
    val kindLabel: String?
        get() = when (kind?.trim()?.lowercase()) {
            "device" -> "Device Score"
            "run" -> "Run Score"
            else -> kind?.trim()?.takeIf { it.isNotEmpty() }
                ?.replaceFirstChar { it.uppercase() }?.plus(" Score")
        }

    val isDeviceKind: Boolean get() = kind?.trim()?.lowercase() == "device"
    val isRunKind: Boolean get() = kind?.trim()?.lowercase() == "run"
}

/**
 * Fixed bar anchors (points) for score components, so bars are
 * comparable across runs instead of rescaling to the largest
 * component. The anchor fills [ANCHOR_ZONE] of the track; points
 * beyond it spill into the remaining overflow lane, approaching
 * its end asymptotically (1 - anchor/score) — the score is
 * unbounded, so no bar length ever implies a cap.
 */
object DeviceScoreBarScale {
    const val ANCHOR_ZONE = 0.85f

    data class Fill(val main: Float, val overflow: Float)

    fun anchorFor(key: String, label: String): Double? {
        val id = (key + " " + label).lowercase().replace(Regex("[^a-z]"), "")
        return when {
            "decode" in id -> 5000.0
            "prefill" in id -> 3000.0
            "ttft" in id || "firsttoken" in id -> 2000.0
            else -> null
        }
    }

    fun fill(key: String, label: String, score: Double): Fill? {
        val anchor = anchorFor(key, label) ?: return null
        val value = score.coerceAtLeast(0.0)
        val main = (value / anchor).coerceAtMost(1.0) * ANCHOR_ZONE
        val overflow = if (value > anchor) {
            (1.0 - anchor / value) * (1.0f - ANCHOR_ZONE)
        } else {
            0.0
        }
        return Fill(main.toFloat(), overflow.toFloat())
    }
}

/**
 * Tolerant parser for the server's device_score value, which may be
 * a plain number or an object:
 * {score, version|score_version, kind|score_kind, speed_label,
 *  components|breakdown: {decode: {score, raw, unit}, ...} or
 *  [{key|name, score|points, raw|raw_value, unit}],
 *  raw|measurements: {decode_tok_s: 7.1, ...}}
 * It also accepts the envelope the score arrives in — a response or
 * hardware-matrix row carrying the score under `device_score`
 * (number or object) with score_kind / score_version / speed_label /
 * components / raw as SIBLING fields next to it:
 * {device_score: 12345, score_kind: "run", score_version: 1, ...}.
 * Sibling fields fill only what the nested object did not state.
 * Unknown/missing pieces are omitted, never fabricated (in
 * particular no version is invented when none was sent). Input is
 * plain maps/lists/numbers/strings so this stays pure and testable;
 * the data layer converts JSONObject/JSONArray into that shape.
 */
object DeviceScoreParser {
    fun parse(value: Any?): DeviceScore? {
        when (value) {
            is Number -> return value.toDouble().takeIf { it.isFinite() && it > 0 }
                ?.let { DeviceScore(it, null, null, null, emptyList(), emptyList()) }
            is String -> return value.replace(",", "").toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0 }
                ?.let { DeviceScore(it, null, null, null, emptyList(), emptyList()) }
            is Map<*, *> -> Unit
            else -> return null
        }
        @Suppress("UNCHECKED_CAST")
        val map = value as Map<String, Any?>
        // Envelope form: the score itself sits under device_score /
        // device_score_value and its kind/version/label/components
        // may be siblings. The nested value is parsed on its own
        // first and wins field by field; siblings only fill gaps,
        // and only under their score-scoped names — a bare sibling
        // "version"/"type"/"label" belongs to the row or response
        // schema, not to the score.
        val nested = map["device_score"] ?: map["device_score_value"]
        if (nested != null) {
            val base = parse(nested) ?: return null
            val components = base.components.ifEmpty {
                entries(
                    map["components"] ?: map["breakdown"] ?: map["parts"]
                        ?: map["component_scores"] ?: map["score_components"],
                )
            }
            val raw = base.raw.ifEmpty {
                entries(
                    map["raw"] ?: map["raw_numbers"]
                        ?: map["measurements"] ?: map["metrics"],
                    rawOnly = true,
                ).filter { r ->
                    components.none { it.key == r.key && it.rawValue != null }
                }
            }
            return base.copy(
                version = base.version ?: number(
                    map, "score_version", "device_score_version",
                )?.takeIf { it.isFinite() && it >= 1 }?.toInt(),
                kind = base.kind ?: text(
                    map, "score_kind", "device_score_kind", "kind",
                ),
                speedLabel = base.speedLabel ?: text(
                    map, "speed_label", "speedLabel", "rating", "tier_label",
                ),
                components = components,
                raw = raw,
            )
        }
        val score = number(map, "score", "total", "value", "points")
            ?.takeIf { it.isFinite() && it > 0 } ?: return null
        val components = entries(
            map["components"] ?: map["breakdown"] ?: map["parts"]
                ?: map["component_scores"] ?: map["score_components"],
        )
        val raw = entries(
            map["raw"] ?: map["raw_numbers"] ?: map["measurements"] ?: map["metrics"],
            rawOnly = true,
        )
        return DeviceScore(
            score = score,
            version = number(
                map, "score_version", "device_score_version", "version", "v",
            )?.takeIf { it.isFinite() && it >= 1 }?.toInt(),
            kind = text(
                map, "score_kind", "device_score_kind", "kind", "scope", "type",
            ),
            speedLabel = text(map, "speed_label", "speedLabel", "label", "rating", "tier_label"),
            components = components,
            // Raw numbers already attached to a component are not
            // repeated as separate raw rows.
            raw = raw.filter { r -> components.none { it.key == r.key && it.rawValue != null } },
        )
    }

    private fun entries(value: Any?, rawOnly: Boolean = false): List<DeviceScoreComponent> {
        val pairs: List<Pair<String, Any?>> = when (value) {
            is Map<*, *> -> value.entries.mapNotNull { (k, v) ->
                (k as? String)?.let { it to v }
            }
            is List<*> -> value.mapNotNull { item ->
                val m = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val mm = m as Map<String, Any?>
                val key = text(mm, "key", "name", "id", "component") ?: return@mapNotNull null
                key to mm
            }
            else -> emptyList()
        }
        return pairs.mapNotNull { (key, v) ->
            // Raw keys (decode_tok_s) and component keys (decode)
            // name the same measurement; normalise so dedupe works.
            val cleanKey = when (val k = key.trim().lowercase()) {
                "decode_tok_s", "tg_tok_s", "tg" -> "decode"
                "prefill_tok_s", "pp_tok_s", "pp" -> "prefill"
                "ttft_ms" -> "ttft"
                "peak_ram_mb", "ram_mb" -> "peak_ram"
                else -> k
            }
            if (cleanKey.isEmpty()) return@mapNotNull null
            when (v) {
                is Number -> DeviceScoreComponent(
                    key = cleanKey,
                    label = labelFor(cleanKey),
                    score = if (rawOnly) null else v.toDouble().takeIf { it.isFinite() },
                    rawValue = if (rawOnly) v.toDouble().takeIf { it.isFinite() } else null,
                    rawUnit = if (rawOnly) unitFor(cleanKey) else null,
                )
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    val m = v as Map<String, Any?>
                    val componentScore = if (rawOnly) {
                        null
                    } else {
                        number(m, "score", "points", "value", "component_score")
                            ?.takeIf { it.isFinite() }
                    }
                    val rawValue = number(
                        m, "raw", "raw_value", "measurement", "measured",
                        if (rawOnly) "value" else "raw_tok_s",
                    )?.takeIf { it.isFinite() }
                    if (componentScore == null && rawValue == null) {
                        null
                    } else {
                        DeviceScoreComponent(
                            key = cleanKey,
                            label = text(m, "label", "title") ?: labelFor(cleanKey),
                            score = componentScore,
                            rawValue = rawValue,
                            rawUnit = text(m, "unit", "raw_unit") ?: unitFor(cleanKey),
                        )
                    }
                }
                else -> null
            }
        }
    }

    private fun number(map: Map<String, Any?>, vararg keys: String): Double? {
        for (key in keys) {
            when (val v = map[key]) {
                is Number -> return v.toDouble()
                is String -> v.replace(",", "").toDoubleOrNull()?.let { return it }
                else -> Unit
            }
        }
        return null
    }

    private fun text(map: Map<String, Any?>, vararg keys: String): String? {
        for (key in keys) {
            val v = (map[key] as? String)?.trim()
            if (!v.isNullOrEmpty() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }

    fun labelFor(key: String): String = when (key) {
        "decode", "decode_tok_s", "tg", "tg_tok_s", "generation" -> "Decode"
        "prefill", "prefill_tok_s", "pp", "pp_tok_s", "prompt" -> "Prefill"
        "ttft", "ttft_ms", "latency", "first_token" -> "Time to first token"
        "memory", "ram", "peak_ram", "peak_ram_mb" -> "Memory"
        "sustained", "thermal", "stability" -> "Sustained"
        else -> key.replace('_', ' ').replace('-', ' ')
            .replaceFirstChar { it.uppercase() }
    }

    fun unitFor(key: String): String? = when {
        key.endsWith("_tok_s") || key in setOf("decode", "prefill", "tg", "pp") -> "tok/s"
        key.endsWith("_ms") || key == "ttft" -> "ms"
        key.endsWith("_mb") || key in setOf("memory", "ram", "peak_ram") -> "MB"
        key.endsWith("_s") -> "s"
        else -> null
    }
}

/** Community speed row for the Models page: median + sample count,
 *  never a bare mean, never an estimate labelled as measured. A row
 *  may carry a server Device Score with or without a speed median;
 *  neither number is ever derived locally. */
data class DeviceSpeedStat(
    val modelId: String,
    val quant: String,
    val decodeTokSMedian: Double?,
    val decodeTokSP25: Double?,
    val decodeTokSP75: Double?,
    val samples: Int,
    val estimated: Boolean,
    val deviceScore: DeviceScore? = null,
) {
    val verified: Boolean get() = samples >= 5

    /**
     * True only for the catalog entry this row actually measured:
     * same repo AND same quant. Matching the repo alone would put a
     * Q8_0 row's speed/score on the Q4_K_M catalog card (and vice
     * versa). An unknown quant on either side never matches.
     */
    fun matchesCatalog(repoId: String, catalogQuant: String?): Boolean {
        if (!modelId.equals(repoId.trim(), ignoreCase = true)) return false
        val rowQuant = quant.trim().uppercase().replace('-', '_')
        val entryQuant = catalogQuant?.trim()?.uppercase()?.replace('-', '_')
        return rowQuant.isNotEmpty() && rowQuant != "UNKNOWN" &&
            entryQuant != null && entryQuant.isNotEmpty() &&
            entryQuant != "UNKNOWN" && rowQuant == entryQuant
    }

    fun displayLine(deviceName: String): String {
        val parts = mutableListOf<String>()
        decodeTokSMedian?.let { median ->
            parts += "~%.0f tok/s on %s · %d %s".format(
                java.util.Locale.US, median, deviceName, samples,
                if (samples == 1) "user" else "users",
            )
        }
        // An estimated row never presents a score as measured.
        if (!estimated) {
            deviceScore?.let { score ->
                parts += buildString {
                    append(score.kindLabel ?: "Speed Score")
                    append(' ').append(score.formattedScore)
                    score.speedLabel?.let { append(" · ").append(it) }
                }
            }
        }
        val base = parts.joinToString(" · ")
        return if (estimated && base.isNotEmpty()) {
            "$base (estimate from similar devices)"
        } else {
            base
        }
    }
}

/** Public Vibe Bench quality rank for one exact catalog config.
 *  [rank] is the position among public leaderboard configs sorted
 *  by overall score; [score] is that config's overall score. Only
 *  public fields are read by the app, never private-suite data. */
data class VibeBenchRank(
    val modelId: String,
    val quant: String,
    val rank: Int,
    val score: Double,
) {
    fun matchesCatalog(repoId: String, catalogQuant: String?): Boolean {
        if (!modelId.equals(repoId.trim(), ignoreCase = true)) return false
        val rowQuant = quant.trim().uppercase().replace('-', '_')
        val entryQuant = catalogQuant?.trim()?.uppercase()?.replace('-', '_')
        return rowQuant.isNotEmpty() && rowQuant != "UNKNOWN" &&
            entryQuant != null && entryQuant.isNotEmpty() &&
            entryQuant != "UNKNOWN" && rowQuant == entryQuant
    }
}

/** One exact measured config from the public Vibe Bench
 * leaderboard: the repo and GGUF filename that were actually
 * benchmarked, at that quant. Estimated rows never become
 * catalog configs. */
data class VibeBenchCatalogConfig(
    val modelId: String,
    val quant: String,
    val filename: String,
    val totalParamsB: Double?,
    val supportsThinking: Boolean,
    val rank: Int,
    val score: Double,
)
