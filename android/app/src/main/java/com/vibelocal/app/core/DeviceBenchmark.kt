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
}

data class DeviceIdentity(
    val deviceModel: String,
    val deviceName: String,
    val socChip: String,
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
)

data class BenchmarkModelIdentity(
    val modelId: String?,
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
        b.field("soc_chip", device.socChip.json())
        b.field("ram_gb", device.ramGb.toString())
        b.field("backend", config.backend.json())
        b.field("engine", config.engine.json())
        b.field("model_id", (model.modelId ?: "").json())
        b.field("filename", model.filename.json())
        b.field("quant", (model.quant ?: "").json())

        b.append(",\"device\":{")
        b.field("device_model", device.deviceModel.json(), first = true)
        b.field("device_name", device.deviceName.json())
        b.field("soc_chip", device.socChip.json())
        b.field("ram_gb", device.ramGb.toString())
        b.field("os_platform", device.osPlatform.json())
        b.field("os_version", device.osVersion.json())
        b.field("app_version", device.appVersion.json())
        b.field("engine_build", device.engineBuild.json())
        b.append('}')

        b.append(",\"config\":{")
        b.field("backend", config.backend.json(), first = true)
        b.field("engine", config.engine.json())
        config.threads?.let { b.field("threads", it.toString()) }
        config.ctxSize?.let { b.field("ctx_size", it.toString()) }
        config.kvCacheQuant?.let { b.field("kv_cache_quant", it.json()) }
        config.flashAttn?.let { b.field("flash_attn", it.toString()) }
        b.field("npu_available", config.npuAvailable.toString())
        config.offloadFraction?.let { b.field("offload_fraction", it.num()) }
        b.append('}')

        b.append(",\"model\":{")
        model.modelId?.let { b.field("model_id", it.json(), first = true) }
        b.field("filename", model.filename.json(), first = model.modelId == null)
        model.quant?.let { b.field("quant", it.json()) }
        model.ggufSha256Prefix?.let { b.field("gguf_sha256_prefix", it.json()) }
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
        b.field("run_type", conditions.runType.json(), first = firstCond)
        b.field("duration_s", conditions.durationS.num())
        b.append('}')

        b.append(",\"results\":{")
        b.field("ttft_ms", results.ttftMs.num(), first = true)
        b.field("peak_ram_mb", results.peakRamMb.num())
        b.append(",\"prefill\":[{\"ctx\":512,\"tok_s\":").append(results.prefillTokS.num()).append("}]")
        b.append(",\"decode\":[{\"ctx\":512,\"tok_s\":").append(results.decodeTokS.num()).append("}]")
        b.field("decode_tokens", results.decodeTokens.toString())
        b.field("prefill_tokens", results.prefillTokens.toString())
        b.append('}')

        b.append('}')
        return b.toString()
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
                else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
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

/** Community speed row for the Models page: median + sample count,
 *  never a bare mean, never an estimate labelled as measured. */
data class DeviceSpeedStat(
    val modelId: String,
    val quant: String,
    val decodeTokSMedian: Double,
    val decodeTokSP25: Double?,
    val decodeTokSP75: Double?,
    val samples: Int,
    val estimated: Boolean,
) {
    val verified: Boolean get() = samples >= 5
    fun displayLine(deviceName: String): String {
        val base = "~%.0f tok/s on %s · %d %s".format(
            java.util.Locale.US, decodeTokSMedian, deviceName, samples,
            if (samples == 1) "user" else "users",
        )
        return if (estimated) "$base (estimate from similar devices)" else base
    }
}
