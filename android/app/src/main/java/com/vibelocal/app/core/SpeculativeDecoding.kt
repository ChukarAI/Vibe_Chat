package com.vibelocal.app.core

/**
 * Pro speculative decoding (user, 2026-12-16): a small draft
 * model from the same family proposes tokens, the main model
 * verifies them. Controls are Pro-only; everyone else keeps a
 * clean single-model load. The draft length choices and the
 * draft backend names mirror the engine
 * (SPECULATIVE_DRAFT_LENGTHS / draft_backend in
 * crates/vibe-local-engine).
 */
val SPECULATIVE_DRAFT_LENGTHS = listOf(2, 4, 6, 8, 15)

const val SPECULATIVE_DEFAULT_LENGTH = 4

/** Draft compute backend. GPU/Hybrid draft layers only engage
 *  when the main model runs on a GPU backend, Hexagon only
 *  with the Hexagon NPU; the engine
 *  honestly downgrades to CPU otherwise and status reports
 *  what ran. */
enum class DraftBackend(val wire: String) {
    CPU("cpu"),
    GPU("vulkan"),
    HYBRID("hybrid"),
    HEXAGON("hexagon"),
    ;

    companion object {
        fun fromWire(raw: String?): DraftBackend =
            entries.firstOrNull { it.wire == raw?.trim()?.lowercase() } ?: CPU
    }
}

/** Measured acceptance rate, null when the server reported no
 *  draft counts — never estimated. */
fun draftAcceptanceRate(draftTokens: Long?, draftAccepted: Long?): Double? =
    if (draftTokens != null && draftAccepted != null &&
        draftTokens > 0 && draftAccepted in 0..draftTokens
    ) {
        draftAccepted.toDouble() / draftTokens.toDouble()
    } else {
        null
    }

/** One speculative sweep point (draft length + measured rates). */
data class SpeculativePoint(
    val draftMax: Int,
    val prefillTokS: Double,
    val decodeTokS: Double,
    val complete: Boolean,
) {
    val workloadSeconds: Double
        get() = autotuneWorkloadSeconds(prefillTokS, decodeTokS)
}

/** Best measured draft length by representative workload time;
 *  null when no point completed. Ties keep the shorter draft
 *  (less draft compute for the same speed). */
fun bestSpeculativePoint(points: List<SpeculativePoint>): SpeculativePoint? =
    points.filter { it.complete }
        .minWithOrNull(
            compareBy<SpeculativePoint> { it.workloadSeconds }
                .thenBy { it.draftMax },
        )
