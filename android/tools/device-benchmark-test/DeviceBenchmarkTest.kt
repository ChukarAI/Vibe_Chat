package com.vibelocal.app.core

import java.io.File

/** Contract test: payload v2 golden fixture + queue/validity rules.
 *  The fixture is the app-server contract (design 15.8): changing the
 *  schema must update it deliberately, never silently. */
fun main(args: Array<String>) {
    var passed = 0
    fun check(name: String, cond: Boolean) {
        check(cond) { "FAIL: $name" }
        passed++
    }

    val payload = DeviceBenchmarkPayload.build(
        installId = "11111111-2222-3333-4444-555555555555",
        runUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        tier = BenchmarkTier.STANDARD,
        device = DeviceIdentity(
            deviceModel = "A142", deviceName = "Nothing A142",
            socChip = "Dimensity 7200 Pro", ramGb = 12,
            osVersion = "15", appVersion = "1.0.0", engineBuild = "llama-server",
        ),
        config = BenchmarkConfig(
            backend = "cpu", engine = "llama.cpp", threads = 4, ctxSize = 4096,
            kvCacheQuant = "f16", flashAttn = true,
            npuAvailable = false, offloadFraction = null,
        ),
        model = BenchmarkModelIdentity(
            modelId = "LiquidAI/LFM3-1.7B-GGUF", filename = "LFM3-1.7B-Q4_K_M.gguf",
            quant = "Q4_K_M", ggufSha256Prefix = "abc123",
            fileSizeBytes = 1100000000, architecture = "lfm3",
        ),
        conditions = BenchmarkConditions(
            batteryPctStart = 82, charging = false,
            thermalStateStart = "nominal", thermalStateEnd = "fair",
            durationS = 61.2,
        ),
        results = BenchmarkResults(
            prefillTokS = 96.2, decodeTokS = 7.1, ttftMs = 640.0,
            peakRamMb = 2100.0, decodeTokens = 320, prefillTokens = 512,
        ),
    )

    val golden = File(args[0]).readText().trim()
    check("golden fixture matches", payload == golden)
    check("schema v2", payload.contains("\"schema_version\":2"))
    check("flat compat pp", payload.contains("\"pp_tok_s\":96.2"))
    check("flat compat tg", payload.contains("\"tg_tok_s\":7.1"))
    check("no imei/serial keys", !payload.contains("imei") && !payload.contains("serial"))

    val incomplete = BenchmarkResults(10.0, 2.0, 100.0, 500.0, decodeTokens = 10, prefillTokens = 512)
    check("incomplete gate", !incomplete.complete)
    check(
        "incomplete never builds",
        runCatching {
            DeviceBenchmarkPayload.build(
                "i", "r", BenchmarkTier.QUICK,
                DeviceIdentity("m", "n", "s", 8, osVersion = "15", appVersion = "1", engineBuild = "e"),
                BenchmarkConfig("cpu", "llama.cpp", null, null, null, null, false, null),
                BenchmarkModelIdentity(null, "f.gguf", null, null, 1, null),
                BenchmarkConditions(null, null, null, null, durationS = 1.0),
                incomplete,
            )
        }.isFailure,
    )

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

    println("device-benchmark contract: $passed/$passed passed")
}
