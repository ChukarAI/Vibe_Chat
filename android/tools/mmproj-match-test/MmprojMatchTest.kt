package com.vibelocal.app.core

// Standalone check for core/MmprojMatch.kt: vision model <->
// mmproj projector pairing from a models-folder listing.

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL: $name")
    }
}

fun main() {
    val folder = listOf(
        "LFM3-1.7B-Q4_K_M.gguf",
        "LFM2.5-VL-1.6B-Q4_K_M.gguf",
        "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
        "MiniCPM5-1B-Q4_K_M.gguf",
        "Ternary-Bonsai-2-2B-Q2_0.gguf",
    )
    check(
        "named projector pairs with its vision model",
        MmprojMatch.findFor("LFM2.5-VL-1.6B-Q4_K_M.gguf", folder) ==
            "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
    )
    check(
        "text model gets no projector",
        MmprojMatch.findFor("LFM3-1.7B-Q4_K_M.gguf", folder) == null,
    )
    check(
        "projector itself gets none",
        MmprojMatch.findFor("mmproj-LFM2.5-VL-1.6b-Q8_0.gguf", folder) == null,
    )
    check(
        "suffix-style projector pairs",
        MmprojMatch.findFor(
            "Bonsai-27B-Q4_K_M.gguf",
            listOf("Bonsai-27B-Q4_K_M.gguf", "Bonsai-27B-mmproj-Q8_0.gguf"),
        ) == "Bonsai-27B-mmproj-Q8_0.gguf",
    )
    check(
        "generic projector pairs with known multimodal family",
        MmprojMatch.findFor(
            "gemma-4-E2B-it-Q4_K_M.gguf",
            listOf("gemma-4-E2B-it-Q4_K_M.gguf", "mmproj-F16.gguf"),
        ) == "mmproj-F16.gguf",
    )
    check(
        "generic projector never pairs with a text model",
        MmprojMatch.findFor(
            "LFM3-1.7B-Q4_K_M.gguf",
            listOf("LFM3-1.7B-Q4_K_M.gguf", "mmproj-F16.gguf"),
        ) == null,
    )
    check(
        "two generic projectors are ambiguous",
        MmprojMatch.findFor(
            "gemma-4-E2B-it-Q4_K_M.gguf",
            listOf("gemma-4-E2B-it-Q4_K_M.gguf", "mmproj-F16.gguf", "mmproj-BF16.gguf"),
        ) == null,
    )
    check(
        "wrong-size named projector does not pair",
        MmprojMatch.findFor(
            "LFM2.5-VL-3B-Q4_K_M.gguf",
            listOf("LFM2.5-VL-3B-Q4_K_M.gguf", "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf"),
        ) == null,
    )
    check(
        "no projector in folder",
        MmprojMatch.findFor("LFM2.5-VL-1.6B-Q4_K_M.gguf", folder - "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf") == null,
    )

    println("mmproj-match: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
