package com.vibelocal.app.core

/**
 * Backend choice for a device-benchmark run (user, 2026-12-15):
 * CPU / Vulkan / NPU where the device and the packaged engine
 * actually support them. Availability is honest, never assumed:
 *
 * - CPU always runs.
 * - Vulkan is NOT compiled into the packaged Android llama-server
 *   (the Hexagon CI build sets GGML_VULKAN=OFF and the shipped
 *   .so carries no Vulkan symbols), so on Android it is shown
 *   disabled with that reason instead of silently measuring CPU
 *   under a Vulkan label. [vulkanInBuild] exists so a future
 *   Vulkan-packaged engine flips one flag.
 * - NPU is the Snapdragon Hexagon path: it needs the FastRPC
 *   node (see [detectNpuLabel]) and a quant the Hexagon backend
 *   is routed for — the same whitelist the engine enforces
 *   (`HEXAGON_QUANTS` in crates/vibe-local-engine/src/hexagon.rs).
 *   A MediaTek phone honestly gets "not detected".
 */
enum class BenchmarkBackend(val wire: String) {
    CPU("cpu"),
    VULKAN("vulkan"),
    NPU("npu"),
}

/** Why a backend cannot run this benchmark; shown under the selector. */
enum class BenchmarkBackendUnavailable {
    VULKAN_NOT_IN_BUILD,
    NPU_NOT_DETECTED,
    NPU_QUANT_UNSUPPORTED,
}

data class BenchmarkBackendOption(
    val backend: BenchmarkBackend,
    val unavailable: BenchmarkBackendUnavailable? = null,
) {
    val available: Boolean get() = unavailable == null
}

/** Quants routed to the Hexagon backend; mirrors the engine whitelist. */
val HEXAGON_BENCHMARK_QUANTS = setOf("Q4_0", "Q8_0", "MXFP4", "F32")

fun benchmarkBackendOptions(
    npuDetected: Boolean,
    quant: String?,
    vulkanInBuild: Boolean = false,
): List<BenchmarkBackendOption> = listOf(
    BenchmarkBackendOption(BenchmarkBackend.CPU),
    BenchmarkBackendOption(
        BenchmarkBackend.VULKAN,
        unavailable = if (vulkanInBuild) {
            null
        } else {
            BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD
        },
    ),
    BenchmarkBackendOption(
        BenchmarkBackend.NPU,
        unavailable = when {
            !npuDetected -> BenchmarkBackendUnavailable.NPU_NOT_DETECTED
            quant?.uppercase() !in HEXAGON_BENCHMARK_QUANTS ->
                BenchmarkBackendUnavailable.NPU_QUANT_UNSUPPORTED
            else -> null
        },
    ),
)

/**
 * The default selection is the current behaviour: before the
 * selector existed a run auto-used the Hexagon NPU when detected
 * with a supported quant (and the Settings NPU toggle on), and
 * CPU otherwise. The selector only makes that choice explicit.
 */
fun defaultBenchmarkBackend(
    options: List<BenchmarkBackendOption>,
    npuEnabled: Boolean,
): BenchmarkBackend {
    val npu = options.firstOrNull { it.backend == BenchmarkBackend.NPU }
    return if (npuEnabled && npu?.available == true) {
        BenchmarkBackend.NPU
    } else {
        BenchmarkBackend.CPU
    }
}
