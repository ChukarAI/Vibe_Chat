package com.vibelocal.app.core

/**
 * Backend choice for a device-benchmark run (user, 2026-12-15):
 * CPU / GPU (Vulkan) / Hybrid (CPU+GPU partial offload) / NPU
 * where the device and the packaged engine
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
    HYBRID("hybrid"),
    NPU("npu"),
}

/** GPU layer fractions the Hybrid selector offers. */
val HYBRID_GPU_FRACTIONS = listOf(0.25, 0.5, 0.75)

/** Why a backend cannot run this benchmark; shown under the selector. */
enum class BenchmarkBackendUnavailable {
    VULKAN_NOT_IN_BUILD,
    VULKAN_SDK_TOO_OLD,
    VULKAN_NOT_SUPPORTED,
    VULKAN_BITNET_MODEL,
    NPU_BITNET_MODEL,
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
        unavailable = vulkanUnavailable(
            vulkanInBuild, vulkanSdkInt, vulkanFeature, bitNetModel,
        ),
    ),
    // Hybrid is partial Vulkan offload: exactly the same
    // availability gates as full GPU.
    BenchmarkBackendOption(
        BenchmarkBackend.HYBRID,
        unavailable = vulkanUnavailable(
            vulkanInBuild, vulkanSdkInt, vulkanFeature, bitNetModel,
        ),
    ),
    BenchmarkBackendOption(
        BenchmarkBackend.NPU,
        unavailable = when {
            bitNetModel -> BenchmarkBackendUnavailable.NPU_BITNET_MODEL
            !npuDetected -> BenchmarkBackendUnavailable.NPU_NOT_DETECTED
            quant?.uppercase() !in HEXAGON_BENCHMARK_QUANTS ->
                BenchmarkBackendUnavailable.NPU_QUANT_UNSUPPORTED
            else -> null
        },
    ),
)

private fun vulkanUnavailable(
    vulkanInBuild: Boolean,
    vulkanSdkInt: Int,
    vulkanFeature: Boolean,
    bitNetModel: Boolean,
): BenchmarkBackendUnavailable? = when {
    !vulkanInBuild -> BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD
    vulkanSdkInt < VULKAN_MIN_SDK ->
        BenchmarkBackendUnavailable.VULKAN_SDK_TOO_OLD
    !vulkanFeature -> BenchmarkBackendUnavailable.VULKAN_NOT_SUPPORTED
    bitNetModel -> BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL
    else -> null
}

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
    val name = filename.substringAfterLast('/').lowercase()
    // Packing decides, not the family name (mirrors the engine):
    // BitNet-b1.58-...-TQ1_0.gguf is a llama.cpp packing.
    val llamaQuants = listOf(
        "tq1_0", "tq2_0", "q1_0", "q2_0", "q2_k", "q3_k", "q4_k", "q5_k",
        "q6_k", "q8_0", "q4_0", "q4_1", "q5_0", "q5_1", "iq1", "iq2",
        "iq3", "iq4", "bf16", "f16", "f32", "mxfp4",
    )
    if (name.contains("sdt-ptq") || name.contains("sdt_ptq")) return true
    if (llamaQuants.any { name.contains(it) }) return false
    if (architecture?.trim().equals("bitnet", ignoreCase = true)) return true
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

/** Auto-tune sweep fractions (primary Hybrid path): CPU, three
 *  partial splits, full GPU. No split is hardcoded as "best" —
 *  the phone measures all five and picks by workload time. */
val AUTOTUNE_GPU_FRACTIONS = listOf(0.0, 0.25, 0.5, 0.75, 1.0)

/**
 * Sweep execution order, interleaved so thermal drift does not
 * systematically punish the last fractions: mid first (also the
 * shader-warmup point), then the extremes, then the quarters.
 * Results are presented sorted by fraction.
 */
val AUTOTUNE_SWEEP_ORDER = listOf(0.5, 0.0, 1.0, 0.25, 0.75)

/** Backend a sweep fraction runs on. */
fun autotuneBackendFor(fraction: Double): BenchmarkBackend = when (fraction) {
    0.0 -> BenchmarkBackend.CPU
    1.0 -> BenchmarkBackend.VULKAN
    else -> BenchmarkBackend.HYBRID
}

/**
 * Estimated seconds for a representative workload (512-token
 * prefill + 128-token decode) at the measured rates. Lower is
 * better. This ranks sweep points locally only — it is not a
 * score and is never submitted or displayed as one.
 */
fun autotuneWorkloadSeconds(prefillTokS: Double, decodeTokS: Double): Double =
    if (prefillTokS > 0.0 && decodeTokS > 0.0) {
        512.0 / prefillTokS + 128.0 / decodeTokS
    } else {
        Double.POSITIVE_INFINITY
    }

/** One measured sweep point (rates only; the caller keeps the
 *  full result/entry per fraction). */
data class AutotunePoint(
    val requestedFraction: Double,
    val prefillTokS: Double,
    val decodeTokS: Double,
    val complete: Boolean,
) {
    val workloadSeconds: Double
        get() = autotuneWorkloadSeconds(prefillTokS, decodeTokS)
}

/** A sweep measurement is rankable only with a complete sample
 *  and positive finite rates. Probe points use the small
 *  workload (minimum 48 prefill / 16 decode tokens) so slow
 *  hybrid prefill can finish; the sustained winner and the
 *  submitted payload still require the standard sample. Decode
 *  0 is invalid, never a speed. */
fun autotuneMeasurementValid(
    complete: Boolean,
    prefillTokS: Double,
    decodeTokS: Double,
    prefillTokens: Long = Long.MAX_VALUE,
    decodeTokens: Long = Long.MAX_VALUE,
): Boolean = complete &&
    prefillTokS.isFinite() && prefillTokS > 0.0 &&
    decodeTokS.isFinite() && decodeTokS > 0.0 &&
    prefillTokens >= 48 && decodeTokens >= 16

/** Best measured sweep point by workload time; null when no
 *  point produced a valid complete result. */
fun bestAutotunePoint(points: List<AutotunePoint>): AutotunePoint? =
    points.filter {
        autotuneMeasurementValid(it.complete, it.prefillTokS, it.decodeTokS)
    }.minByOrNull { it.workloadSeconds }

/**
 * Staged Auto-tune ("Best setup", ~4 minutes): stage 1 sweeps
 * the GPU split with short probes, stage 2 sweeps CPU thread
 * counts at the winning split, stage 3 re-runs the winner
 * sustained so the submitted numbers are not a burst artefact.
 * Probe budgets: warmup 5 + 5x15 split + 2x15 threads + 60
 * sustained = 170 s of measurement; model loads and thermal
 * waits between points bring the wall clock to about four
 * minutes. Manual fraction/thread choice stays Pro-only.
 */
const val AUTOTUNE_WARMUP_SECS = 5
const val AUTOTUNE_PROBE_SECS = 15
/** One longer re-probe for an invalid probe (e.g. GPU decode 0
 *  because prefill ate the 15 s budget). */
const val AUTOTUNE_REPROBE_SECS = 45
const val AUTOTUNE_SUSTAINED_SECS = 60

/**
 * Thermal cooldown before thread-stage and sustained points.
 * The split stage runs interleaved against drift, but thread
 * points run back-to-back after it and the sustained winner
 * runs last on the hottest phone of the sweep: on the Nothing
 * Phone (2a) the sustained prefill measured 12.9 tok/s against
 * its own probe's 41.9, and that throttled number was the one
 * submitted. Thread/sustained points therefore wait until the
 * phone is back near its sweep-start temperature (battery
 * within [AUTOTUNE_COOLDOWN_TEMP_RISE_C] and no serious/critical
 * OS thermal state), capped so a hot room cannot stall the
 * sweep forever. Past the cap the point still runs, but its
 * payload conditions are sampled at that point, so the row is
 * honestly labelled with the thermal state it measured under.
 */
const val AUTOTUNE_COOLDOWN_MAX_SECS = 90
const val AUTOTUNE_COOLDOWN_EXPECTED_SECS = 20
const val AUTOTUNE_COOLDOWN_TEMP_RISE_C = 1.0

/**
 * End-of-sweep second chances, after the split + thread stages
 * and before the sustained winner, so a recovered point can
 * still win: every skipped point (failed load, invalid sample
 * even after its longer re-probe — transient causes like a
 * thermal spike or a killed server) is retried once, and every
 * outlier point (workload time more than 40% away from the mean
 * of its two neighbours on the fraction or thread axis) is
 * retested once. Both phases share one wall-clock cap of five
 * minutes including their cooldowns, so a bad day cannot stretch
 * the sweep without bound; points the cap leaves unretried stay
 * honestly skipped. A retest never replaces the original: both
 * measurements stay on screen, and ranking collapses them (see
 * [autotuneCollapseRetests]).
 */
const val AUTOTUNE_RETRY_PHASE_MAX_SECS = 300
const val AUTOTUNE_OUTLIER_RATIO = 1.4

/** True while a thread/sustained point should keep cooling. */
fun autotuneCooldownNeeded(
    thermalState: String?,
    batteryTempC: Double?,
    sweepStartTempC: Double?,
): Boolean {
    if (thermalState == "serious" || thermalState == "critical") {
        return true
    }
    if (batteryTempC != null && sweepStartTempC != null) {
        return batteryTempC > sweepStartTempC + AUTOTUNE_COOLDOWN_TEMP_RISE_C
    }
    // No battery temperature to compare: a fair (light-throttling)
    // OS state is the only heat signal left.
    return thermalState == "fair"
}

/** Engine default decode threads: half the cores, capped at 6,
 *  mirroring `resolve_threads` in the engine supervisor. */
fun autotuneDefaultThreads(cores: Int): Int =
    (cores / 2).coerceIn(1, 6)

/**
 * Thread counts stage 2 measures at the winning split: the
 * engine default (already measured in stage 1) plus one step
 * below and one above, never using every core (the UI and the
 * GPU driver need a core too). 8 cores -> 2 / 4 / 6.
 */
fun autotuneThreadCandidates(cores: Int): List<Int> {
    val default = autotuneDefaultThreads(cores)
    val ceiling = (cores - 1).coerceAtLeast(1)
    return listOf(
        (default - 2).coerceAtLeast(1),
        default,
        (default + 2).coerceAtMost(ceiling),
    ).distinct().sorted()
}

/** One measured Auto-tune setup (split + threads). Temperature
 *  rise is battery temperature end-start in °C when the device
 *  reports it; thermal rank is the OS thermal state severity
 *  (0 nominal .. 3 critical) at the end of the point. */
data class AutotuneSetup(
    val requestedFraction: Double,
    val threads: Int,
    val prefillTokS: Double,
    val decodeTokS: Double,
    val complete: Boolean,
    val tempRiseC: Double? = null,
    val thermalRank: Int = 0,
    /** Ranked workload when this setup collapses an original
     *  measurement plus its outlier retest: the mean of both
     *  workload times, which the mean rates alone would not
     *  reproduce. Null for a single measurement. */
    val rankedWorkloadSeconds: Double? = null,
    /** Sustained (60 s) workload seconds when this setup has a
     *  sustained measurement; secondary ranking data only.
     *  Null for probe-only setups — unknown never ranks as 0. */
    val sustainedWorkloadSeconds: Double? = null,
) {
    val workloadSeconds: Double
        get() = rankedWorkloadSeconds
            ?: autotuneWorkloadSeconds(prefillTokS, decodeTokS)
    val valid: Boolean
        get() = autotuneMeasurementValid(complete, prefillTokS, decodeTokS)
}

/** Exact identity of the single point that may carry the
 *  "best" label. Fraction alone is not enough: thread-stage
 *  and sustained points share the winning fraction. */
data class AutotuneBestKey(
    val requestedFraction: Double,
    val threads: Int,
    val stage: String,
)

/**
 * Valid setups whose workload time deviates by more than 40%
 * from the mean of their two neighbours — adjacent fractions at
 * the same thread count, or adjacent thread counts at the same
 * fraction. Interior points, plus thread-axis endpoints whose
 * single collapsed component contradicts the other (see below).
 * Fraction endpoints (pure CPU, full GPU) legitimately differ
 * hugely from their single neighbour on some SoCs (hybrid decode
 * collapse on Mali), and retesting a real cliff teaches nothing.
 * A point far from its neighbours is either a transient
 * disturbance or a real non-monotonic sweet spot; one retest
 * tells them apart.
 */
fun autotuneOutlierSetups(setups: List<AutotuneSetup>): List<AutotuneSetup> {
    val valid = autotuneCollapseRetests(setups).filter { it.valid }
    val outliers = linkedMapOf<Pair<Double, Int>, AutotuneSetup>()
    fun scan(axis: List<AutotuneSetup>) {
        // Deviation ratio per interior point. One true outlier
        // contaminates its neighbours' ratios too (their mean
        // includes the outlier), so only a local maximum of
        // deviation retests — the point actually responsible.
        val ratios = DoubleArray(axis.size) { 1.0 }
        for (i in 1 until axis.size - 1) {
            val neighbourMean =
                (axis[i - 1].workloadSeconds + axis[i + 1].workloadSeconds) / 2.0
            // Neighbours must agree with each other first: a
            // point between two wildly different neighbours
            // (e.g. beside the full-GPU cliff) has no coherent
            // baseline to deviate from.
            val neighbourSpread = maxOf(
                axis[i - 1].workloadSeconds, axis[i + 1].workloadSeconds,
            ) / minOf(
                axis[i - 1].workloadSeconds, axis[i + 1].workloadSeconds,
            )
            if (neighbourMean.isFinite() && neighbourMean > 0.0 &&
                axis[i].workloadSeconds.isFinite() &&
                neighbourSpread <= AUTOTUNE_OUTLIER_RATIO
            ) {
                val ratio = axis[i].workloadSeconds / neighbourMean
                ratios[i] = maxOf(ratio, 1.0 / ratio)
            }
        }
        for (i in 1 until axis.size - 1) {
            if (ratios[i] > AUTOTUNE_OUTLIER_RATIO &&
                ratios[i] >= ratios[i - 1] && ratios[i] >= ratios[i + 1]
            ) {
                val point = axis[i]
                outliers[point.requestedFraction to point.threads] = point
            }
        }
    }
    valid.groupBy { it.threads }.values.forEach { sameThreads ->
        scan(sameThreads.sortedBy { it.requestedFraction })
    }
    valid.groupBy { it.requestedFraction }.values.forEach { sameFraction ->
        val axis = sameFraction.sortedBy { it.threads }
        scan(axis)
        // Thread-axis endpoints get one narrower second chance:
        // a single component collapsed >40% against the sole
        // neighbour while the other component matches or beats
        // it is an inconsistent measurement, not thread scaling
        // (a real sweet spot in the middle makes BOTH components
        // worse at the endpoint). Measured case: 2 threads at
        // prefill 15.4 / decode 11.1 beside 4 threads at
        // 36.0 / 4.9 — best decode in the sweep, prefill less
        // than half its neighbour, and as an endpoint it never
        // retested, so the disturbed sample picked the winner.
        // Fraction-axis endpoints stay exempt: the CPU/GPU
        // cliff there is real.
        if (axis.size >= 2) {
            for ((point, neighbour) in listOf(
                axis.first() to axis[1],
                axis.last() to axis[axis.size - 2],
            )) {
                val prefillCollapsed =
                    point.prefillTokS * AUTOTUNE_OUTLIER_RATIO <
                        neighbour.prefillTokS &&
                        point.decodeTokS >= neighbour.decodeTokS
                val decodeCollapsed =
                    point.decodeTokS * AUTOTUNE_OUTLIER_RATIO <
                        neighbour.decodeTokS &&
                        point.prefillTokS >= neighbour.prefillTokS
                if (prefillCollapsed || decodeCollapsed) {
                    outliers[point.requestedFraction to point.threads] =
                        point
                }
            }
        }
    }
    return outliers.values.toList()
}

/**
 * Collapse repeated measurements of one setup (original +
 * outlier retest, or a recovered retry beside a valid point)
 * into the single setup ranking sees. [setups] is in
 * measurement order, so a group's last entry is its retest.
 * Ranking rules: when the measurements agree within the
 * outlier ratio, workload is their MEAN — a lucky fast sample
 * cannot win on its burst alone. When they diverge beyond it,
 * they do not describe the same setup state and the mean is
 * neither: the retest ranks, because it ran after a cooldown
 * under controlled conditions while the original ran amid
 * sweep drift (a disturbed 15.4 tok/s prefill beside a retest
 * at ~43 would otherwise still lose by mean to a setup it
 * actually beats; a lucky burst original likewise falls to
 * its slower retest). Heat is conservative either way (worst
 * thermal rank, largest measured temperature rise), so
 * Coolest never picks a setup on the cooler of two readings.
 * Both raw measurements stay on screen; only ranking
 * collapses. Invalid setups pass through untouched and never
 * rank.
 */
fun autotuneCollapseRetests(setups: List<AutotuneSetup>): List<AutotuneSetup> {
    val (valid, invalid) = setups.partition { it.valid }
    val collapsed = valid
        .groupBy { it.requestedFraction to it.threads }
        .values.map { group ->
            if (group.size == 1) {
                group.single()
            } else {
                val workloads = group.map { it.workloadSeconds }
                val divergent = workloads.max() >
                    workloads.min() * AUTOTUNE_OUTLIER_RATIO
                val retest = group.last()
                AutotuneSetup(
                    requestedFraction = group.first().requestedFraction,
                    threads = group.first().threads,
                    prefillTokS = if (divergent) {
                        retest.prefillTokS
                    } else {
                        group.map { it.prefillTokS }.average()
                    },
                    decodeTokS = if (divergent) {
                        retest.decodeTokS
                    } else {
                        group.map { it.decodeTokS }.average()
                    },
                    complete = true,
                    tempRiseC = group.mapNotNull { it.tempRiseC }.maxOrNull(),
                    thermalRank = group.maxOf { it.thermalRank },
                    rankedWorkloadSeconds = if (divergent) {
                        retest.workloadSeconds
                    } else {
                        workloads.average()
                    },
                    sustainedWorkloadSeconds =
                        group.mapNotNull { it.sustainedWorkloadSeconds }
                            .maxOrNull(),
                )
            }
        }
    return collapsed + invalid
}

/** Workload tie band for Fastest: setups within 5% of the
 *  shortest estimated workload are effectively tied — probe
 *  noise on a phone is larger than that — so the tie breaks
 *  toward the setup that leaves more of the phone free. */
const val AUTOTUNE_TIE_RATIO = 1.05

/**
 * Fastest valid setup by estimated workload time (512-token
 * prefill + 128-token decode), repeated measurements collapsed
 * by [autotuneCollapseRetests]. Ranking order:
 * 1. shortest workload, with a 5% tie band
 *    ([AUTOTUNE_TIE_RATIO]) around the best;
 * 2. inside the band, fewer CPU threads first — the same speed
 *    on fewer threads leaves cores for the UI and its effects
 *    and usually runs cooler;
 * 3. then secondary thermal/sustained data: lower end thermal
 *    state, smaller battery temperature rise (unknown ranks
 *    behind measured), and shorter sustained workload when a
 *    sustained measurement exists (unknown ranks behind
 *    measured, never as zero);
 * 4. finally the raw workload, so a true dead heat still picks
 *    the measured-fastest setup.
 */
fun fastestAutotuneSetup(setups: List<AutotuneSetup>): AutotuneSetup? {
    val valid = autotuneCollapseRetests(setups).filter { it.valid }
    val bestWorkload = valid.minOfOrNull { it.workloadSeconds }
        ?: return null
    return valid
        .filter { it.workloadSeconds <= bestWorkload * AUTOTUNE_TIE_RATIO }
        .minWithOrNull(
            compareBy<AutotuneSetup> { it.threads }
                .thenBy { it.thermalRank }
                .thenBy { it.tempRiseC ?: Double.POSITIVE_INFINITY }
                .thenBy {
                    it.sustainedWorkloadSeconds
                        ?: Double.POSITIVE_INFINITY
                }
                .thenBy { it.workloadSeconds },
        )
}

/**
 * Coolest complete setup: lowest end thermal state first, then
 * smallest battery temperature rise; ties break toward faster.
 * A setup with no temperature reading ranks behind one with a
 * measured rise at the same thermal state — unknown is not
 * treated as zero heat. Repeated measurements collapse first
 * (worst heat reading counts).
 */
fun coolestAutotuneSetup(setups: List<AutotuneSetup>): AutotuneSetup? =
    autotuneCollapseRetests(setups).filter { it.valid }.minWithOrNull(
        compareBy<AutotuneSetup> { it.thermalRank }
            .thenBy { it.tempRiseC ?: Double.POSITIVE_INFINITY }
            .thenBy { it.workloadSeconds },
    )

/** Defaults "Apply best setup" writes: backend override + GPU
 *  layers + CPU threads for fresh chat loads. */
data class AutotuneDefaults(
    val backendOverride: String,
    val ngl: Int,
    val threads: Int,
)

/**
 * Map a winning setup to chat-load defaults. Partial splits
 * apply the ACTUAL measured layer count (not the requested
 * percentage of a different model), full GPU applies 99 (all
 * layers), CPU applies 0.
 */
fun autotuneDefaultsFor(
    requestedFraction: Double,
    actualLayersOffloaded: Int?,
    threads: Int,
): AutotuneDefaults = when {
    requestedFraction <= 0.0 ->
        AutotuneDefaults("cpu", 0, threads)
    requestedFraction >= 1.0 ->
        AutotuneDefaults("vulkan", 99, threads)
    else -> AutotuneDefaults(
        "hybrid",
        (actualLayersOffloaded ?: 0).coerceAtLeast(1),
        threads,
    )
}
