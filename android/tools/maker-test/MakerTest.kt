package com.vibelocal.app.core

// Standalone check for core/Maker.kt: organization vs family-name
// resolution, including the Voltron finetune override.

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
    // Voltron: the shipped GGUF's organization names the base
    // maker or the quantizer; the finetune identity must win.
    check(
        "voltron over LiquidAI org",
        makerForModel(
            "LiquidAI",
            "Akahsizrr_voltron-1.3-mini-Q4_K_M.gguf",
        ) == Maker.VOLTRON,
    )
    check(
        "voltron over bartowski org",
        makerForModel(
            "bartowski",
            "Akahsizrr_voltron-1.3-mini-Q4_K_M.gguf",
        ) == Maker.VOLTRON,
    )
    check(
        "voltron by org alone",
        makerForModel("Akahsizrr", "model-Q4_K_M.gguf") == Maker.VOLTRON,
    )
    check(
        "voltron catalog name",
        makerForModel(null, "Voltron-1.3 Mini") == Maker.VOLTRON,
    )
    // The override is Voltron-specific: organization still wins
    // for other models, and family names still resolve alone.
    check(
        "org wins generally",
        makerForModel("LiquidAI", "LFM3-1.7B-Q4_K_M.gguf") ==
            Maker.LIQUID_AI,
    )
    check(
        "family name alone",
        makerForModel(null, "Qwen3-1.7B-Q4_K_M.gguf") == Maker.QWEN,
    )
    // Tucy: pink robot-head mark; the .sdt inspect reports
    // organization ChukarAI, so the family name must win.
    check(
        "tucy over ChukarAI org",
        makerForModel(
            "ChukarAI",
            "tucy_next_final_rans.sdt",
        ) == Maker.TUCY,
    )
    check(
        "tucy display name",
        makerForModel(null, "Tucy A Chat") == Maker.TUCY,
    )
    check(
        "chukarai stays chukarai",
        makerForModel("ChukarAI", "chukar-model.gguf") ==
            Maker.CHUKARAI,
    )
    check(
        "unknown stays unknown",
        makerForModel("null", "mystery-7B.gguf") == null,
    )

    println("MakerTest: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
