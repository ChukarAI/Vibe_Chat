package com.vibelocal.app.core

/**
 * Backend choice for a device-benchmark run (user, 2026-12-15):
 * CPU / Vulkan / NPU where the device and the packaged engine
 * actually support them. Availability is honest, never assumed:
 *
 * - CPU always runs.
 * - Vulkan runs the separately packaged GGML_VULKAN=ON
 *   llama-server (libllama_server_vulkan.so); the CPU/Hexagon
 *   binary is unchanged. It is only offered when that binary is
 *   actually packaged, the OS is new enough for it (it is linked
 *   against the API 28 Vulkan stub), the device declares the
 *   Vulkan hardware feature, and the selected model is not a
 *   BitNet model — bitnet.cpp is CPU-only, so a Vulkan run of it
 *   could only ever fall back to CPU under a Vulkan label. If the
 *   Vulkan load still cannot start, the engine falls back to CPU
 *   with a device_note and the benchmark layer refuses to label
 *   that run Vulkan.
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
    VULKAN_SDK_TOO_OLD,
    VULKAN_NOT_SUPPORTED,
    VULKAN_BITNET_MODEL,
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

/**
 * Oldest Android the packaged Vulkan llama-server can load on: CI
 * links it against the NDK's aarch64-linux-android/28 libvulkan
 * stub, so below API 28 the binary may not even start.
 */
const val VULKAN_MIN_SDK = 28

fun benchmarkBackendOptions(
    npuDetected: Boolean,
    quant: String?,
    vulkanInBuild: Boolean,
    vulkanSdkInt: Int,
    vulkanFeature: Boolean,
    bitNetModel: Boolean,
): List<BenchmarkBackendOption> = listOf(
    BenchmarkBackendOption(BenchmarkBackend.CPU),
    BenchmarkBackendOption(
        BenchmarkBackend.VULKAN,
        unavailable = when {
            !vulkanInBuild -> BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD
            vulkanSdkInt < VULKAN_MIN_SDK ->
                BenchmarkBackendUnavailable.VULKAN_SDK_TOO_OLD
            !vulkanFeature -> BenchmarkBackendUnavailable.VULKAN_NOT_SUPPORTED
            bitNetModel -> BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL
            else -> null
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
 * The quant the backend selector judges a model by: the GGUF
 * metadata quant (`general.file_type`, via the inspector) when it
 * is known, else the filename tag. A renamed file must not change
 * the answer, and a file whose metadata quant is UNKNOWN (e.g. an
 * MXFP4 file, whose file_type the inspector does not map yet)
 * still gets its filename tag instead of a false "unsupported".
 */
fun benchmarkQuant(metadataQuant: String?, filenameQuant: String?): String? =
    metadataQuant?.trim()?.uppercase()
        ?.takeIf { it.isNotEmpty() && it != "UNKNOWN" }
        ?: filenameQuant?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

/**
 * True for a model bitnet.cpp serves (CPU-only): GGUF architecture
 * `bitnet`, or the bitnet.cpp file conventions. Mirrors the
 * engine's `route_backend` (crates/vibe-local-engine/src/bitnet.rs)
 * — ternary llama.cpp quants (TQ1_0/TQ2_0, Bonsai Q1_0/Q2_0) are
 * NOT BitNet models and stay Vulkan-eligible.
 */
fun isBitNetModel(architecture: String?, filename: String): Boolean {
    if (architecture?.trim().equals("bitnet", ignoreCase = true)) return true
    val name = filename.substringAfterLast('/').lowercase()
    return name.contains("i2_s") ||
        name.contains("-tl1") ||
        name.contains("_tl1") ||
        name.contains("bitnet-b1.58") ||
        name.contains("bitnet_b1_58")
}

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
