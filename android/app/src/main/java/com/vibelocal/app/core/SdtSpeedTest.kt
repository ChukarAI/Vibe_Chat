package com.vibelocal.app.core

import org.json.JSONArray

/** One measured SDT/Q4_K_M comparison row from llama-bench. */
data class SdtSpeedResult(
    val sizeLabel: String,
    val kind: String,
    val threads: Int,
    val prefillTokS: Double,
    val prefillStdDev: Double,
    val decodeTokS: Double,
    val decodeStdDev: Double,
    /** Load plus overhead seconds, apart from tok/s. */
    val loadSecs: Double = 0.0,
)

/** A same-size SDT PTQ file and its Q4_K_M comparison file. */
data class SdtModelPair(
    val sizeLabel: String,
    val sdt: ModelFile,
    val q4: ModelFile,
)

/**
 * Pair the shape-identical SDT PTQ speed files with Q4_K_M files
 * of the same model size. This is a speed test only: the PTQ
 * files do not carry checkpoint quality.
 */
fun sdtModelPairs(models: List<ModelFile>): List<SdtModelPair> {
    val usable = models.filter { !it.saf && it.path.endsWith(".gguf", true) }
    return listOf("1.7B", "4B").mapNotNull { size ->
        val token = size.lowercase()
        val sdt = usable.firstOrNull {
            val name = it.name.lowercase()
            "sdt" in name && token in name
        }
        val q4 = usable.firstOrNull {
            val name = it.name.lowercase()
            "q4_k_m" in name && token in name && "sdt" !in name
        }
        if (sdt != null && q4 != null) SdtModelPair(size, sdt, q4) else null
    }
}

/** Parse llama-bench `-o json` output for pp128 and tg64. */
fun parseSdtBenchJson(
    json: String,
    sizeLabel: String,
    kind: String,
    wallSecs: Double = 0.0,
): List<SdtSpeedResult> {
    val rows = JSONArray(json.substring(json.indexOf('[')))
    var measuredSecs = 0.0
    for (i in 0 until rows.length()) {
        measuredSecs += rows.getJSONObject(i).optDouble("avg_ns") * 3.0 / 1e9
    }
    val loadSecs = (wallSecs - measuredSecs).coerceAtLeast(0.0)
    return listOf(4, 6).map { threads ->
        var prefill: Pair<Double, Double>? = null
        var decode: Pair<Double, Double>? = null
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (row.optInt("n_threads") != threads) continue
            val value = row.optDouble("avg_ts") to row.optDouble("stddev_ts")
            when {
                row.optInt("n_prompt") == 128 && row.optInt("n_gen") == 0 -> prefill = value
                row.optInt("n_prompt") == 0 && row.optInt("n_gen") == 64 -> decode = value
            }
        }
        val pp = requireNotNull(prefill) { "pp128 result missing" }
        val tg = requireNotNull(decode) { "tg64 result missing" }
        require(pp.first > 0.0 && tg.first > 0.0) { "invalid speed result" }
        SdtSpeedResult(
            sizeLabel = sizeLabel,
            kind = kind,
            threads = threads,
            prefillTokS = pp.first,
            prefillStdDev = pp.second,
            decodeTokS = tg.first,
            decodeStdDev = tg.second,
            loadSecs = loadSecs,
        )
    }
}
