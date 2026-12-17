package com.vibelocal.app.core

import java.io.File

/** Contract test: payload v2 golden fixture + queue/validity rules.
 *  The fixture is the app-server contract (design 15.8): changing the
 *  schema must update it deliberately, never silently.
 *
 *  The flat-field assertions mirror the worker's
 *  handlePostDeviceTelemetry validation exactly: it reads ONLY flat
 *  fields, 400s on missing os_platform/backend/model_id/quant, and
 *  silently defaults ctx_size/thermal_state/run_type/
 *  gguf_sha256_prefix/app_version when absent. Every one of those
 *  must be present flat with the real value, and unknown or
 *  out-of-bounds inputs must refuse to build. */
fun main(args: Array<String>) {
    var passed = 0
    fun check(name: String, cond: Boolean) {
        check(cond) { "FAIL: $name" }
        passed++
    }

    val baseDevice = DeviceIdentity(
        deviceModel = "A142", deviceName = "Nothing Phone (2a)",
        socChip = "MediaTek Dimensity 7200 Pro", ramGb = 12,
        osVersion = "15", appVersion = "1.0.0", engineBuild = "llama-server",
    )
    val baseConfig = BenchmarkConfig(
        backend = "cpu", engine = "llama.cpp", threads = 4, ctxSize = 4096,
        kvCacheQuant = "f16", flashAttn = true,
        npuAvailable = false, offloadFraction = null,
    )
    val baseModel = BenchmarkModelIdentity(
        modelId = "LFM3-1.7B", hfRepoId = "LiquidAI/LFM3-1.7B-GGUF", filename = "LFM3-1.7B-Q4_K_M.gguf",
        quant = "Q4_K_M", ggufSha256Prefix = "abc123def4567890",
        fileSizeBytes = 1100000000, architecture = "lfm3",
    )
    val baseConditions = BenchmarkConditions(
        batteryPctStart = 82, charging = false,
        thermalStateStart = "nominal", thermalStateEnd = "fair",
        durationS = 61.2,
    )
    val baseResults = BenchmarkResults(
        prefillTokS = 96.2, decodeTokS = 7.1, ttftMs = 640.0,
        peakRamMb = 2100.0, decodeTokens = 320, prefillTokens = 512,
    )

    fun build(
        device: DeviceIdentity = baseDevice,
        config: BenchmarkConfig = baseConfig,
        model: BenchmarkModelIdentity = baseModel,
        conditions: BenchmarkConditions = baseConditions,
        results: BenchmarkResults = baseResults,
    ): String = DeviceBenchmarkPayload.build(
        installId = "11111111-2222-3333-4444-555555555555",
        runUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        tier = BenchmarkTier.STANDARD,
        device = device, config = config, model = model,
        conditions = conditions, results = results,
    )

    val payload = build()
    // Flat fields live before the nested "device" object; asserting on
    // that prefix proves they are flat, not merely nested copies.
    val flat = payload.substringBefore(",\"device\":{")

    val golden = File(args[0]).readText().trim()
    check("golden fixture matches", payload == golden)
    check("schema v2", flat.contains("\"schema_version\":2"))
    check("flat pp_tok_s", flat.contains("\"pp_tok_s\":96.2"))
    check("flat tg_tok_s", flat.contains("\"tg_tok_s\":7.1"))
    check("flat ttft_ms", flat.contains("\"ttft_ms\":640"))
    check("flat peak_ram_mb", flat.contains("\"peak_ram_mb\":2100"))
    check("flat device_model", flat.contains("\"device_model\":\"A142\""))
    check("flat device_name", flat.contains("\"device_name\":\"Nothing Phone (2a)\""))
    check("flat soc_chip", flat.contains("\"soc_chip\":\"MediaTek Dimensity 7200 Pro\""))
    check("flat ram_gb", flat.contains("\"ram_gb\":12"))
    check("flat os_platform", flat.contains("\"os_platform\":\"android\""))
    check("flat app_version", flat.contains("\"app_version\":\"1.0.0\""))
    check("flat backend", flat.contains("\"backend\":\"cpu\""))
    check("flat threads integer", flat.contains("\"threads\":4") && !flat.contains("\"threads\":4.0"))
    check("flat model_id (GGUF internal name)", flat.contains("\"model_id\":\"LFM3-1.7B\""))
    check("flat hf_repo_id", flat.contains("\"hf_repo_id\":\"LiquidAI/LFM3-1.7B-GGUF\""))
    check("flat quant", flat.contains("\"quant\":\"Q4_K_M\""))
    check("flat gguf_sha256_prefix", flat.contains("\"gguf_sha256_prefix\":\"abc123def4567890\""))
    check("flat ctx_size (real, not server default 8192)", flat.contains("\"ctx_size\":4096"))
    check("flat run_type", flat.contains("\"run_type\":\"speed_test\""))
    // End thermal state wins over start.
    check("flat thermal_state = end state", flat.contains("\"thermal_state\":\"fair\""))
    check("no imei/serial keys", !payload.contains("imei") && !payload.contains("serial"))
    // Nested curve points carry no ctx: neither the hardcoded 512
    // nor the window size is a depth the rates were measured at.
    check("nested points have no invented ctx",
        payload.contains("\"prefill\":[{\"tok_s\":96.2}]") &&
            payload.contains("\"decode\":[{\"tok_s\":7.1}]") &&
            !payload.contains("\"ctx\":"))

    // Optional identity: unknown values are omitted, never sent
    // as "unknown" and never guessed (manual file = no hf_repo_id).
    val manual = build(
        device = baseDevice.copy(deviceName = null, socChip = "unknown"),
        model = baseModel.copy(hfRepoId = null),
    )
    check("unknown soc_chip omitted", !manual.contains("soc_chip"))
    check("absent device_name omitted", !manual.contains("device_name"))
    check("manual file hf_repo_id omitted", !manual.contains("hf_repo_id"))
    val malformedRepo = build(model = baseModel.copy(hfRepoId = "not a repo"))
    check("malformed hf_repo_id omitted", !malformedRepo.contains("hf_repo_id"))

    // Backend canonicalisation: flat field is the server enum, the
    // true name stays in config.backend.
    val hexagon = build(config = baseConfig.copy(backend = "Hexagon"))
    check("flat backend canonicalised", hexagon.substringBefore(",\"device\":{")
        .contains("\"backend\":\"qnn\""))
    check("config backend verbatim", hexagon.contains("\"config\":{\"backend\":\"Hexagon\""))
    val vulkan = build(config = baseConfig.copy(backend = "Vulkan"))
    check("flat backend lowercased", vulkan.substringBefore(",\"device\":{")
        .contains("\"backend\":\"vulkan\""))

    // Hybrid: backend "hybrid" flat + config, measured fraction
    // flat + config; missing/full fraction refuses to build.
    val hybrid = build(
        config = baseConfig.copy(
            backend = "hybrid", ctxSize = 8192,
            offloadFraction = 14.0 / 29.0,
            gpuOffloadFraction = 14.0 / 29.0,
            gpuLayersOffloaded = 14, gpuLayersTotal = 29,
        ),
    )
    val hybridFlat = hybrid.substringBefore(",\"device\":{")
    check("hybrid flat backend", hybridFlat.contains("\"backend\":\"hybrid\""))
    check("hybrid flat gpu_offload_fraction",
        hybridFlat.contains("\"gpu_offload_fraction\":0.4828"))
    check("hybrid flat ctx locked 8192", hybridFlat.contains("\"ctx_size\":8192"))
    check("hybrid config backend + fraction",
        hybrid.contains("\"config\":{\"backend\":\"hybrid\"") &&
            hybrid.contains("\"gpu_offload_fraction\":0.4828"))

    // Speculative: draft identity + acceptance flat + config,
    // run_type speculative; incomplete identity refuses.
    val speculative = build(
        config = baseConfig.copy(
            ctxSize = 8192,
            speculative = true,
            draftModel = "LFM3-350M-Q4_K_M.gguf",
            draftMax = 4,
            draftBackend = "cpu",
            draftTokens = 100,
            draftAccepted = 63,
        ),
        conditions = baseConditions.copy(runType = "speculative"),
    )
    val specFlat = speculative.substringBefore(",\"device\":{")
    check("speculative flat fields",
        specFlat.contains("\"speculative\":true") &&
            specFlat.contains("\"draft_max\":4") &&
            specFlat.contains("\"draft_backend\":\"cpu\"") &&
            specFlat.contains("\"draft_acceptance_rate\":0.63") &&
            specFlat.contains("\"run_type\":\"speculative\""))
    check("speculative config fields",
        speculative.contains("\"draft_model\":\"LFM3-350M-Q4_K_M.gguf\""))
    check("acceptance rate helper",
        draftAcceptanceRate(100, 63) == 0.63 &&
            draftAcceptanceRate(null, 1) == null &&
            draftAcceptanceRate(4, 9) == null)
    check("sweep best length by workload",
        bestSpeculativePoint(
            listOf(
                SpeculativePoint(2, 40.0, 9.0, true),
                SpeculativePoint(4, 40.0, 12.0, true),
                SpeculativePoint(8, 40.0, 20.0, false),
            ),
        )?.draftMax == 4)

    // Unknown thermal is honest "unknown", never guessed nominal.
    val noThermal = build(conditions = baseConditions.copy(
        thermalStateStart = null, thermalStateEnd = null))
    check("flat thermal_state unknown when unmeasured",
        noThermal.substringBefore(",\"device\":{").contains("\"thermal_state\":\"unknown\""))
    val startOnly = build(conditions = baseConditions.copy(thermalStateEnd = null))
    check("flat thermal_state falls back to start",
        startOnly.substringBefore(",\"device\":{").contains("\"thermal_state\":\"nominal\""))

    // Negative cases: unknown/out-of-bounds must refuse to build, so
    // the run stays local-only instead of 400ing or being completed
    // with fabricated server defaults.
    fun refuses(name: String, block: () -> String) =
        check(name, runCatching(block).isFailure)

    refuses("null model_id refuses") { build(model = baseModel.copy(modelId = null)) }
    refuses("blank model_id refuses") { build(model = baseModel.copy(modelId = " ")) }
    refuses("null quant refuses") { build(model = baseModel.copy(quant = null)) }
    refuses("UNKNOWN quant refuses") { build(model = baseModel.copy(quant = "UNKNOWN")) }
    refuses("null ctx_size refuses") { build(config = baseConfig.copy(ctxSize = null)) }
    refuses("ctx_size below server bound refuses") { build(config = baseConfig.copy(ctxSize = 256)) }
    refuses("ctx_size above server bound refuses") {
        build(config = baseConfig.copy(ctxSize = 2_097_152))
    }
    refuses("null gguf sha refuses") { build(model = baseModel.copy(ggufSha256Prefix = null)) }
    refuses("short gguf sha refuses") { build(model = baseModel.copy(ggufSha256Prefix = "abc123")) }
    refuses("non-hex gguf sha refuses") {
        build(model = baseModel.copy(ggufSha256Prefix = "zzzz1234zzzz1234"))
    }
    refuses("ram_gb 0 refuses") { build(device = baseDevice.copy(ramGb = 0)) }
    refuses("ram_gb above server bound refuses") { build(device = baseDevice.copy(ramGb = 2048)) }
    refuses("tg above mobile ceiling refuses (android)") {
        build(results = baseResults.copy(decodeTokS = 400.0))
    }
    refuses("tg below server bound refuses") { build(results = baseResults.copy(decodeTokS = 0.01)) }
    refuses("pp above server bound refuses") {
        build(results = baseResults.copy(prefillTokS = 60_000.0))
    }
    refuses("ttft above server bound refuses") {
        build(results = baseResults.copy(ttftMs = 700_000.0))
    }
    refuses("peak_ram 0 (unmeasured) refuses") {
        build(results = baseResults.copy(peakRamMb = 0.0))
    }
    refuses("unknown backend refuses") { build(config = baseConfig.copy(backend = "builtin-microeval")) }
    refuses("hybrid without fraction refuses") {
        build(config = baseConfig.copy(backend = "hybrid"))
    }
    refuses("hybrid full fraction refuses") {
        build(config = baseConfig.copy(backend = "hybrid", gpuOffloadFraction = 1.0))
    }
    refuses("hybrid zero fraction refuses") {
        build(config = baseConfig.copy(backend = "hybrid", gpuOffloadFraction = 0.0))
    }
    refuses("unknown os_platform refuses") { build(device = baseDevice.copy(osPlatform = "amigaos")) }
    refuses("blank app_version refuses") { build(device = baseDevice.copy(appVersion = "")) }
    refuses("unknown thermal_state refuses") {
        build(conditions = baseConditions.copy(thermalStateEnd = "toasty"))
    }
    refuses("speculative without draft identity refuses") {
        build(config = baseConfig.copy(speculative = true))
    }
    refuses("speculative bad length refuses") {
        build(
            config = baseConfig.copy(
                speculative = true, draftModel = "d.gguf",
                draftMax = 3, draftBackend = "cpu",
            ),
        )
    }
    refuses("speculative impossible acceptance refuses") {
        build(
            config = baseConfig.copy(
                speculative = true, draftModel = "d.gguf",
                draftMax = 4, draftBackend = "cpu",
                draftTokens = 4, draftAccepted = 9,
            ),
        )
    }
    refuses("unknown run_type refuses") {
        build(conditions = baseConditions.copy(runType = "synthetic"))
    }

    val incomplete = BenchmarkResults(10.0, 2.0, 100.0, 500.0, decodeTokens = 10, prefillTokens = 512)
    check("incomplete gate", !incomplete.complete)
    refuses("incomplete never builds") { build(results = incomplete) }

    val q1 = QueuedSubmission("run-1", "{}", 1L)
    val queue = SubmissionQueueLogic.enqueue(listOf(q1), q1)
    check("queue dedupes run_uuid", queue.size == 1)
    check("queue remove", SubmissionQueueLogic.remove(queue, "run-1").isEmpty())

    check("tier budgets", BenchmarkTier.QUICK.budgetSecs == 35 &&
        BenchmarkTier.STANDARD.budgetSecs == 100 && BenchmarkTier.FULL.budgetSecs == 240)

    val stat = DeviceSpeedStat("m", "Q4_K_M", 18.4, 16.0, 20.0, samples = 43, estimated = false)
    check("stat verified", stat.verified)
    check("stat line median+samples", stat.displayLine("Galaxy S24").contains("43 users"))
    val est = stat.copy(samples = 3, estimated = true)
    check("estimate labelled", est.displayLine("Galaxy S24").contains("estimate"))

    // Device Score: server value only, parsed tolerantly, never
    // estimated locally (absent/invalid stays absent).
    val score = DeviceScoreParser.parse(
        mapOf(
            "score" to 12345.6,
            "score_version" to 1,
            "kind" to "run",
            "speed_label" to "Fast",
            "components" to mapOf(
                "decode" to mapOf("score" to 8000, "raw" to 7.1, "unit" to "tok/s"),
                "prefill" to 3000,
                "ttft" to mapOf("points" to 1346, "raw_value" to 640, "unit" to "ms"),
            ),
            "raw" to mapOf("decode_tok_s" to 7.1, "peak_ram_mb" to 2100),
        ),
    )
    check("score parsed", score != null && score.formattedScore == "12,346")
    check("score version small print", score?.versionLabel == "Score v1")
    check("score kind run label", score?.kindLabel == "Run Score" && score.isRunKind && !score.isDeviceKind)
    check("score speed label from server", score?.speedLabel == "Fast")
    check("score components", score?.components?.size == 3 &&
        score.components.first().rawValue == 7.1)
    check("score raw not duplicated", score?.raw?.map { it.key } == listOf("peak_ram"))
    val deviceScore = DeviceScoreParser.parse(
        mapOf(
            "total" to "9,876", "version" to 1, "kind" to "device",
            "breakdown" to listOf(
                mapOf("key" to "decode", "points" to 6000, "raw" to 6.5),
            ),
        ),
    )
    check("device kind + list components", deviceScore?.kindLabel == "Device Score" && deviceScore.isDeviceKind &&
        deviceScore.components.single().label == "Decode" &&
        deviceScore.components.single().rawUnit == "tok/s")
    check("plain number score", DeviceScoreParser.parse(5000)?.formattedScore == "5,000")
    // No version stated -> no version label invented.
    check("plain number score has no invented v1",
        DeviceScoreParser.parse(5000)?.versionLabel == null &&
            DeviceScoreParser.parse(mapOf("score" to 5000))?.versionLabel == null)
    // score_kind inside the score object.
    val kinded = DeviceScoreParser.parse(
        mapOf("score" to 7000, "score_kind" to "device", "score_version" to 2),
    )
    check("score_kind + score_version parsed",
        kinded?.kindLabel == "Device Score" && kinded.isDeviceKind &&
            kinded.versionLabel == "Score v2")
    // Envelope: score under device_score, kind/version/label/
    // components as siblings — none of them dropped.
    val envelope = DeviceScoreParser.parse(
        mapOf(
            "device_score" to 12345,
            "score_kind" to "run",
            "score_version" to 1,
            "speed_label" to "Fast",
            "components" to mapOf("decode" to 8000),
            "raw" to mapOf("decode_tok_s" to 7.1),
        ),
    )
    check("envelope siblings parsed",
        envelope?.formattedScore == "12,345" && envelope.isRunKind &&
            envelope.versionLabel == "Score v1" &&
            envelope.speedLabel == "Fast" &&
            envelope.components.single().key == "decode" &&
            envelope.raw.single().rawValue == 7.1)
    // Envelope with a nested score object: nested fields win,
    // siblings fill only gaps, and bare row fields (version/type/
    // label) are not mistaken for score fields.
    val nestedEnvelope = DeviceScoreParser.parse(
        mapOf(
            "device_score" to mapOf(
                "score" to 9000, "kind" to "device", "version" to 3,
            ),
            "score_kind" to "run",
            "speed_label" to "Quick",
            "version" to 99,
            "type" to "run",
            "label" to "Nothing Phone (2a)",
        ),
    )
    check("nested score wins over siblings",
        nestedEnvelope?.isDeviceKind == true &&
            nestedEnvelope.versionLabel == "Score v3" &&
            nestedEnvelope.speedLabel == "Quick")
    val bareSiblings = DeviceScoreParser.parse(
        mapOf(
            "device_score" to 9000,
            "version" to 99, "type" to "device", "label" to "A142",
        ),
    )
    check("bare sibling row fields ignored",
        bareSiblings?.versionLabel == null && bareSiblings?.kindLabel == null &&
            bareSiblings?.speedLabel == null)
    // Fixed bar anchors: decode 5000, prefill 3000, ttft 2000 pts
    // fill the anchor zone; beyond it spills into the overflow
    // lane asymptotically, never implying a cap.
    val half = DeviceScoreBarScale.fill("decode", "Decode", 2500.0)
    check("bar half anchor", half != null &&
        kotlin.math.abs(half.main - 0.425f) < 0.001f && half.overflow == 0f)
    val atAnchor = DeviceScoreBarScale.fill("prefill", "Prefill", 3000.0)
    check("bar at anchor", atAnchor != null &&
        kotlin.math.abs(atAnchor.main - DeviceScoreBarScale.ANCHOR_ZONE) < 0.001f &&
        atAnchor.overflow == 0f)
    val over = DeviceScoreBarScale.fill("ttft", "Time to first token", 4000.0)
    check("bar overflow lane", over != null &&
        kotlin.math.abs(over.main - DeviceScoreBarScale.ANCHOR_ZONE) < 0.001f &&
        kotlin.math.abs(over.overflow - 0.075f) < 0.001f)
    val farOver = DeviceScoreBarScale.fill("decode", "Decode", 50000.0)
    check("bar overflow unbounded", farOver != null &&
        farOver.overflow > (over?.overflow ?: 0f) &&
        farOver.main + farOver.overflow < 1f)
    check("bar unknown component", DeviceScoreBarScale.fill("peak_ram", "Peak RAM", 900.0) == null)
    check("absent score stays absent", DeviceScoreParser.parse(null) == null &&
        DeviceScoreParser.parse(mapOf("kind" to "run")) == null &&
        DeviceScoreParser.parse(-3) == null)
    val scoreOnly = DeviceSpeedStat(
        "LiquidAI/LFM3-1.7B-GGUF", "Q4_K_M", null, null, null,
        samples = 12, estimated = false, deviceScore = deviceScore,
    )
    check("matrix row score line", scoreOnly.displayLine("Nothing Phone (2a)")
        .contains("Device Score 9,876"))
    check("estimated row hides score",
        !scoreOnly.copy(estimated = true).displayLine("Nothing Phone (2a)")
            .contains("9,876"))
    // Catalog matching is repo AND quant: a Q8_0 row never lands
    // on the Q4_K_M card, and an unknown quant never matches.
    check("catalog match same repo+quant",
        scoreOnly.matchesCatalog("LiquidAI/LFM3-1.7B-GGUF", "Q4_K_M"))
    check("catalog match rejects other quant",
        !scoreOnly.matchesCatalog("LiquidAI/LFM3-1.7B-GGUF", "Q8_0"))
    check("catalog match rejects other repo",
        !scoreOnly.matchesCatalog("LiquidAI/LFM3-4B-GGUF", "Q4_K_M"))
    check("catalog match rejects unknown quant",
        !scoreOnly.matchesCatalog("LiquidAI/LFM3-1.7B-GGUF", "unknown") &&
            !scoreOnly.copy(quant = "UNKNOWN")
                .matchesCatalog("LiquidAI/LFM3-1.7B-GGUF", "Q4_K_M"))

    // Backend selector availability: Vulkan needs the packaged
    // binary, API 28+, the Vulkan feature, and a non-BitNet model;
    // NPU quant comes from GGUF metadata when known.
    fun options(
        npu: Boolean = true,
        quant: String? = "Q4_K_M",
        inBuild: Boolean = true,
        sdk: Int = 35,
        feature: Boolean = true,
        bitnet: Boolean = false,
    ) = benchmarkBackendOptions(npu, quant, inBuild, sdk, feature, bitnet)
    fun unavailable(
        opts: List<BenchmarkBackendOption>,
        backend: BenchmarkBackend,
    ) = opts.first { it.backend == backend }.unavailable
    check("vulkan available when all checks pass",
        unavailable(options(), BenchmarkBackend.VULKAN) == null)
    check("vulkan not in build",
        unavailable(options(inBuild = false), BenchmarkBackend.VULKAN) ==
            BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD)
    check("vulkan sdk too old",
        unavailable(options(sdk = 27), BenchmarkBackend.VULKAN) ==
            BenchmarkBackendUnavailable.VULKAN_SDK_TOO_OLD)
    check("vulkan sdk 28 ok",
        unavailable(options(sdk = 28), BenchmarkBackend.VULKAN) == null)
    check("vulkan feature missing",
        unavailable(options(feature = false), BenchmarkBackend.VULKAN) ==
            BenchmarkBackendUnavailable.VULKAN_NOT_SUPPORTED)
    check("vulkan bitnet model",
        unavailable(options(bitnet = true), BenchmarkBackend.VULKAN) ==
            BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL)
    check("hybrid available when vulkan is",
        unavailable(options(), BenchmarkBackend.HYBRID) == null)
    check("hybrid shares vulkan gates",
        unavailable(options(inBuild = false), BenchmarkBackend.HYBRID) ==
            BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD &&
            unavailable(options(sdk = 27), BenchmarkBackend.HYBRID) ==
                BenchmarkBackendUnavailable.VULKAN_SDK_TOO_OLD &&
            unavailable(options(feature = false), BenchmarkBackend.HYBRID) ==
                BenchmarkBackendUnavailable.VULKAN_NOT_SUPPORTED &&
            unavailable(options(bitnet = true), BenchmarkBackend.HYBRID) ==
                BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL)
    check("hybrid fractions", HYBRID_GPU_FRACTIONS == listOf(0.25, 0.5, 0.75))
    // Auto-tune: sweep fractions/order, backend mapping, best
    // by workload time (prefill matters, not decode alone).
    check("autotune fractions",
        AUTOTUNE_GPU_FRACTIONS == listOf(0.0, 0.25, 0.5, 0.75, 1.0))
    check("autotune order interleaved",
        AUTOTUNE_SWEEP_ORDER == listOf(0.5, 0.0, 1.0, 0.25, 0.75) &&
            AUTOTUNE_SWEEP_ORDER.sorted() == AUTOTUNE_GPU_FRACTIONS)
    check("autotune backend mapping",
        autotuneBackendFor(0.0) == BenchmarkBackend.CPU &&
            autotuneBackendFor(0.5) == BenchmarkBackend.HYBRID &&
            autotuneBackendFor(1.0) == BenchmarkBackend.VULKAN)
    val sweep = listOf(
        AutotunePoint(0.0, prefillTokS = 46.8, decodeTokS = 9.3, complete = true),
        AutotunePoint(0.5, prefillTokS = 30.0, decodeTokS = 9.5, complete = true),
        AutotunePoint(1.0, prefillTokS = 12.3, decodeTokS = 9.3, complete = true),
        AutotunePoint(0.25, prefillTokS = 99.0, decodeTokS = 99.0, complete = false),
    )
    check("autotune best by workload, incomplete ignored",
        bestAutotunePoint(sweep)?.requestedFraction == 0.0)
    check("autotune workload seconds",
        kotlin.math.abs(autotuneWorkloadSeconds(512.0, 128.0) - 2.0) < 1e-9)
    // Staged Best setup: budgets ~4 min with loads, thread
    // candidates around the engine default, fastest/coolest
    // cards, apply-defaults mapping (actual layers, not %).
    check("autotune staged budgets",
        AUTOTUNE_WARMUP_SECS == 5 && AUTOTUNE_PROBE_SECS == 15 &&
            AUTOTUNE_REPROBE_SECS == 45 &&
            AUTOTUNE_SUSTAINED_SECS == 60 &&
            BenchmarkTier.AUTOTUNE.budgetSecs == AUTOTUNE_PROBE_SECS)
    check("autotune thread candidates 8 cores",
        autotuneDefaultThreads(8) == 4 &&
            autotuneThreadCandidates(8) == listOf(2, 4, 6) &&
            autotuneThreadCandidates(4) == listOf(1, 2, 3) &&
            autotuneThreadCandidates(16) == listOf(4, 6, 8))
    val setups = listOf(
        AutotuneSetup(0.0, 4, 46.8, 9.3, true, tempRiseC = 1.2, thermalRank = 1),
        AutotuneSetup(0.5, 4, 30.0, 9.5, true, tempRiseC = 0.4, thermalRank = 0),
        AutotuneSetup(0.5, 6, 34.0, 9.8, true, tempRiseC = 0.9, thermalRank = 0),
        AutotuneSetup(1.0, 4, 12.3, 9.3, true, tempRiseC = null, thermalRank = 0),
        AutotuneSetup(0.25, 2, 99.0, 99.0, false, tempRiseC = 0.0, thermalRank = 0),
    )
    check("autotune fastest setup",
        fastestAutotuneSetup(setups)?.let {
            it.requestedFraction == 0.0 && it.threads == 4
        } == true)
    // Fastest tie band: within 5% workload fewer threads wins
    // (same speed, more phone left for the UI); outside the
    // band the measured-fastest setup still wins. Inside the
    // band at equal threads, thermal then sustained data break
    // the tie, and unknown sustained never counts as zero.
    fun tieSetup(
        workloadSecs: Double,
        threads: Int,
        thermalRank: Int = 0,
        tempRiseC: Double? = 0.5,
        sustainedSecs: Double? = null,
        fraction: Double = 0.0,
    ) = AutotuneSetup(
        fraction, threads,
        prefillTokS = 640.0 / workloadSecs,
        decodeTokS = 640.0 / workloadSecs,
        complete = true,
        tempRiseC = tempRiseC,
        thermalRank = thermalRank,
        sustainedWorkloadSeconds = sustainedSecs,
    )
    check("autotune fastest tie within 5pct fewer threads",
        AUTOTUNE_TIE_RATIO == 1.05 &&
            fastestAutotuneSetup(listOf(
                tieSetup(20.0, threads = 6),
                tieSetup(20.8, threads = 2),
            ))?.threads == 2 &&
            fastestAutotuneSetup(listOf(
                tieSetup(20.0, threads = 6),
                tieSetup(21.2, threads = 2),
            ))?.threads == 6)
    check("autotune fastest tie thermal then sustained secondary",
        fastestAutotuneSetup(listOf(
            tieSetup(20.0, threads = 2, thermalRank = 2, tempRiseC = 2.0),
            tieSetup(20.5, threads = 2, thermalRank = 0, tempRiseC = 0.2, fraction = 0.25),
        ))?.thermalRank == 0 &&
            fastestAutotuneSetup(listOf(
                tieSetup(20.0, threads = 2, sustainedSecs = 30.0),
                tieSetup(20.5, threads = 2, sustainedSecs = 25.0, fraction = 0.25),
            ))?.sustainedWorkloadSeconds == 25.0 &&
            fastestAutotuneSetup(listOf(
                tieSetup(20.0, threads = 2, sustainedSecs = null),
                tieSetup(20.5, threads = 2, sustainedSecs = 25.0, fraction = 0.25),
            ))?.sustainedWorkloadSeconds == 25.0)
    check("autotune small probe minimum sample",
        autotuneMeasurementValid(true, 5.9, 9.3, 56, 16) &&
            !autotuneMeasurementValid(true, 5.9, 9.3, 47, 16) &&
            !autotuneMeasurementValid(true, 5.9, 9.3, 56, 15))
    check("autotune decode zero invalid never ranked",
        !autotuneMeasurementValid(true, 12.3, 0.0, 512, 0) &&
            fastestAutotuneSetup(listOf(
                AutotuneSetup(1.0, 4, 12.3, 0.0, true),
                AutotuneSetup(0.0, 4, 46.8, 9.3, true),
            ))?.requestedFraction == 0.0 &&
            coolestAutotuneSetup(listOf(
                AutotuneSetup(1.0, 4, 12.3, 0.0, true, tempRiseC = -1.0),
            )) == null)
    // Cooldown before thread/sustained points: back near
    // sweep-start temperature, serious/critical always waits,
    // no battery reading falls back to the OS thermal state.
    check("autotune cooldown needed until near sweep start temp",
        autotuneCooldownNeeded("nominal", 34.0, 30.0) &&
            autotuneCooldownNeeded("fair", 31.5, 30.0) &&
            !autotuneCooldownNeeded("nominal", 30.9, 30.0) &&
            !autotuneCooldownNeeded("fair", 30.5, 30.0) &&
            autotuneCooldownNeeded("serious", 30.0, 30.0) &&
            autotuneCooldownNeeded("critical", null, null) &&
            autotuneCooldownNeeded("fair", null, null) &&
            !autotuneCooldownNeeded("nominal", null, null) &&
            !autotuneCooldownNeeded(null, null, null) &&
            AUTOTUNE_COOLDOWN_MAX_SECS == 90)
    // End-of-sweep second chances: five-minute shared cap,
    // interior outlier >40% from both neighbours retests,
    // fraction endpoints (real CPU/GPU cliff) never do, a
    // thread endpoint with one collapsed component does, and
    // ranking collapses original+retest by mean workload when
    // they agree — by the controlled retest when they diverge
    // — with worst heat either way.
    check("autotune retry phase cap five minutes",
        AUTOTUNE_RETRY_PHASE_MAX_SECS == 300 &&
            AUTOTUNE_OUTLIER_RATIO == 1.4)
    fun setupAt(fraction: Double, workloadSecs: Double, threads: Int = 4) =
        // Rates back-solved so workload = 512/pp + 128/tg with
        // pp = tg: (512+128)/rate = workload.
        AutotuneSetup(
            fraction, threads,
            prefillTokS = 640.0 / workloadSecs,
            decodeTokS = 640.0 / workloadSecs,
            complete = true,
        )
    check("autotune outlier interior only",
        autotuneOutlierSetups(listOf(
            setupAt(0.0, 20.0), setupAt(0.25, 21.0),
            setupAt(0.5, 40.0), setupAt(0.75, 21.0),
            setupAt(1.0, 60.0),
        )).map { it.requestedFraction } == listOf(0.5) &&
            autotuneOutlierSetups(listOf(
                setupAt(0.0, 20.0), setupAt(0.25, 21.0),
                setupAt(0.5, 25.0), setupAt(0.75, 21.0),
                setupAt(1.0, 22.0),
            )).isEmpty() &&
            autotuneOutlierSetups(listOf(
                setupAt(0.0, 20.0, threads = 2),
                setupAt(0.0, 10.0, threads = 4),
                setupAt(0.0, 20.0, threads = 6),
            )).map { it.threads } == listOf(4) &&
            // Measured 2026-12-17: 2-thread endpoint, prefill
            // collapsed (15.4 vs neighbour 36.0) while decode
            // beat every point (11.1) — inconsistent sample,
            // retests. The 6-thread endpoint (both components
            // at or above its neighbour) does not.
            autotuneOutlierSetups(listOf(
                AutotuneSetup(0.0, 2, 15.4, 11.1, true),
                AutotuneSetup(0.0, 4, 36.0, 4.9, true),
                AutotuneSetup(0.0, 6, 40.0, 9.3, true),
            )).map { it.threads } == listOf(2))
    check("autotune retest collapse mean workload worst heat",
        // Agreeing pair (within 40%): mean workload ranks.
        autotuneCollapseRetests(listOf(
            setupAt(0.5, 20.0).copy(tempRiseC = 0.2, thermalRank = 0),
            setupAt(0.5, 24.0).copy(tempRiseC = 1.5, thermalRank = 1),
            setupAt(0.0, 18.0),
        )).let { collapsed ->
            collapsed.size == 2 &&
                collapsed.first { it.requestedFraction == 0.5 }.let {
                    kotlin.math.abs(it.workloadSeconds - 22.0) < 1e-9 &&
                        it.tempRiseC == 1.5 && it.thermalRank == 1
                }
        } &&
            // Divergent pair: the controlled retest ranks, in
            // both directions — a lucky burst original (10 s)
            // falls to its 30 s retest so the steady 18 s setup
            // wins, and a disturbed slow original (44.8 s, the
            // 15.4-prefill point) rises to its fast retest and
            // beats the 6-thread 26.6 s it actually outruns.
            fastestAutotuneSetup(listOf(
                setupAt(0.5, 10.0), setupAt(0.5, 30.0),
                setupAt(0.0, 18.0),
            ))?.requestedFraction == 0.0 &&
            fastestAutotuneSetup(listOf(
                AutotuneSetup(0.0, 2, 15.4, 11.1, true),
                AutotuneSetup(0.0, 6, 40.0, 9.3, true),
                AutotuneSetup(0.0, 2, 43.0, 11.0, true),
            ))?.threads == 2)
    check("autotune best key exact point only",
        AutotuneBestKey(0.0, 4, "sustained") !=
            AutotuneBestKey(0.0, 4, "split") &&
            AutotuneBestKey(0.0, 4, "sustained") !=
            AutotuneBestKey(0.0, 6, "threads"))
    check("autotune coolest setup thermal then temp rise",
        coolestAutotuneSetup(setups)?.let {
            it.requestedFraction == 0.5 && it.threads == 4
        } == true)
    check("autotune apply defaults mapping",
        autotuneDefaultsFor(0.0, 0, 4) == AutotuneDefaults("cpu", 0, 4) &&
            autotuneDefaultsFor(1.0, 29, 6) ==
                AutotuneDefaults("vulkan", 99, 6) &&
            autotuneDefaultsFor(0.5, 14, 2) ==
                AutotuneDefaults("hybrid", 14, 2))
    // Auto-tune payload: run_type autotune, tier autotune,
    // actual layers flat + config, endpoint fractions allowed.
    val autotune = build(
        config = baseConfig.copy(
            backend = "hybrid", ctxSize = 8192,
            offloadFraction = 14.0 / 29.0,
            gpuOffloadFraction = 14.0 / 29.0,
            gpuLayersOffloaded = 14, gpuLayersTotal = 29,
        ),
        conditions = baseConditions.copy(runType = "autotune"),
    )
    check("autotune threads flat integer",
        autotune.substringBefore(",\"device\":{")
            .contains("\"threads\":4"))
    check("autotune run_type flat",
        autotune.substringBefore(",\"device\":{")
            .contains("\"run_type\":\"autotune\""))
    check("autotune actual layers flat + config",
        autotune.substringBefore(",\"device\":{")
            .contains("\"gpu_layers_offloaded\":14") &&
            autotune.contains("\"gpu_layers_total\":29"))
    val autotuneCpu = build(
        config = baseConfig.copy(
            backend = "cpu", ctxSize = 8192,
            gpuOffloadFraction = 0.0,
            gpuLayersOffloaded = 0, gpuLayersTotal = 29,
        ),
        conditions = baseConditions.copy(runType = "autotune"),
    )
    check("autotune cpu endpoint fraction 0 layers 0/29",
        autotuneCpu.contains("\"gpu_offload_fraction\":0") &&
            autotuneCpu.contains("\"gpu_layers_offloaded\":0"))
    refuses("gpu layers offloaded above total refuses") {
        build(config = baseConfig.copy(
            backend = "hybrid", gpuOffloadFraction = 0.5,
            gpuLayersOffloaded = 30, gpuLayersTotal = 29,
        ))
    }
    check("backend order cpu gpu hybrid npu",
        options().map { it.backend } == listOf(
            BenchmarkBackend.CPU, BenchmarkBackend.VULKAN,
            BenchmarkBackend.HYBRID, BenchmarkBackend.NPU,
        ))
    check("npu mxfp4 supported",
        unavailable(options(quant = "MXFP4"), BenchmarkBackend.NPU) == null)
    check("npu quant unsupported",
        unavailable(options(quant = "Q4_K_M"), BenchmarkBackend.NPU) ==
            BenchmarkBackendUnavailable.NPU_QUANT_UNSUPPORTED)
    check("metadata quant wins over filename",
        benchmarkQuant("Q4_0", "Q4_K_M") == "Q4_0")
    check("unknown metadata quant falls back to filename",
        benchmarkQuant("UNKNOWN", "MXFP4") == "MXFP4" &&
            benchmarkQuant(null, "Q8_0") == "Q8_0" &&
            benchmarkQuant("UNKNOWN", null) == null)
    check("mxfp4 filename tag parsed",
        parseModelDisplayName("gpt-oss-20b-MXFP4.gguf").quant == "MXFP4")
    check("bitnet by architecture",
        isBitNetModel("bitnet", "model.gguf"))
    check("bitnet by filename conventions",
        isBitNetModel(null, "ggml-model-i2_s.gguf") &&
            isBitNetModel("llama", "BitNet-b1.58-2B-4T.gguf") &&
            isBitNetModel(null, "model-tl1.gguf"))
    check("bonsai ternary is not bitnet",
        !isBitNetModel("llama", "Ternary-Bonsai-8B-Q2_0_g64.gguf") &&
            !isBitNetModel(null, "Bonsai-8B-Q1_0.gguf"))

    println("device-benchmark contract: $passed/$passed passed")
}
