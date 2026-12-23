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
    check(
        "mmproj-model-f16 generic pairs with MiniCPM-V",
        MmprojMatch.findFor(
            "MiniCPM-V-4_5-Q4_K_M.gguf",
            listOf("MiniCPM-V-4_5-Q4_K_M.gguf", "mmproj-model-f16.gguf"),
        ) == "mmproj-model-f16.gguf",
    )
    check(
        "generic pairs despite another model's named projector",
        MmprojMatch.findFor(
            "gemma-4-E2B-it-Q4_K_M.gguf",
            listOf(
                "gemma-4-E2B-it-Q4_K_M.gguf",
                "mmproj-F16.gguf",
                "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
            ),
        ) == "mmproj-F16.gguf",
    )
    check(
        "subset named projector pairs with variant model file",
        MmprojMatch.findFor(
            "LFM2.5-VL-1.6B-Extract-Q4_K_M.gguf",
            listOf(
                "LFM2.5-VL-1.6B-Extract-Q4_K_M.gguf",
                "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
            ),
        ) == "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
    )
    check(
        "qat variant pairs with its named projector",
        MmprojMatch.findFor(
            "gemma-3-4b-it-qat-Q4_0.gguf",
            listOf("gemma-3-4b-it-qat-Q4_0.gguf", "mmproj-gemma-3-4b-it-f16.gguf"),
        ) == "mmproj-gemma-3-4b-it-f16.gguf",
    )
    check(
        "explicit generic projector incompatible with text model",
        !MmprojMatch.isCompatible("LFM3-1.7B-Q4_K_M.gguf", "mmproj-F16.gguf"),
    )
    check(
        "explicit named projector compatible with its model",
        MmprojMatch.isCompatible(
            "LFM2.5-VL-1.6B-Q4_K_M.gguf",
            "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
        ),
    )
    check(
        "explicit projector for another model is incompatible",
        !MmprojMatch.isCompatible(
            "gemma-4-E2B-it-Q4_K_M.gguf",
            "mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
        ),
    )
    check(
        "text sibling does not pair with the vision projector",
        MmprojMatch.findFor(
            "Qwen2.5-3B-Instruct-Q4_K_M.gguf",
            listOf(
                "Qwen2.5-3B-Instruct-Q4_K_M.gguf",
                "mmproj-Qwen2.5-VL-3B-f16.gguf",
            ),
        ) == null,
    )
    check(
        "vision sibling projector incompatible with text model",
        !MmprojMatch.isCompatible(
            "Qwen2.5-3B-Instruct-Q4_K_M.gguf",
            "mmproj-Qwen2.5-VL-3B-f16.gguf",
        ),
    )
    check(
        "vision-named model still pairs with -vision projector",
        MmprojMatch.findFor(
            "llava-v1.6-mistral-7b-Q4_K_M.gguf",
            listOf(
                "llava-v1.6-mistral-7b-Q4_K_M.gguf",
                "mmproj-llava-v1.6-mistral-7b-vision-f16.gguf",
            ),
        ) == "mmproj-llava-v1.6-mistral-7b-vision-f16.gguf",
    )

    check(
        "omni sibling projector does not pair with text model",
        MmprojMatch.findFor(
            "Qwen2.5-7B-Instruct-Q4_K_M.gguf",
            listOf(
                "Qwen2.5-7B-Instruct-Q4_K_M.gguf",
                "mmproj-Qwen2.5-Omni-7B-f16.gguf",
            ),
        ) == null,
    )
    check(
        "size-less projector does not subset-pair",
        MmprojMatch.findFor(
            "Qwen2.5-VL-32B-Q4_K_M.gguf",
            listOf(
                "Qwen2.5-VL-32B-Q4_K_M.gguf",
                "mmproj-Qwen2.5-VL-f16.gguf",
            ),
        ) == null,
    )

    check(
        "LFM3 Omni pairs with its named projector",
        MmprojMatch.findFor(
            "LFM3-Omni-2B-Q4_K_M.gguf",
            listOf(
                "LFM3-Omni-2B-Q4_K_M.gguf",
                "mmproj-LFM3-Omni-2B-Q4_0.gguf",
            ),
        ) == "mmproj-LFM3-Omni-2B-Q4_0.gguf",
    )
    check(
        "LFM3 Omni is a vision model name",
        MmprojMatch.isVisionModelName("LFM3-Omni-2B-Q4_K_M.gguf"),
    )
    check(
        "LFM3 Omni pairs with a generic projector",
        MmprojMatch.findFor(
            "LFM3-Omni-2B-Q4_K_M.gguf",
            listOf("LFM3-Omni-2B-Q4_K_M.gguf", "mmproj-F16.gguf"),
        ) == "mmproj-F16.gguf",
    )
    check(
        "dot-quant Omni pairs with suffix projector",
        MmprojMatch.findFor(
            "LFM3-Omni-2B.Q4_K_M.gguf",
            listOf(
                "LFM3-Omni-2B.Q4_K_M.gguf",
                "LFM3-Omni-2B.mmproj-bf16.gguf",
            ),
        ) == "LFM3-Omni-2B.mmproj-bf16.gguf",
    )

    println("mmproj-match: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
