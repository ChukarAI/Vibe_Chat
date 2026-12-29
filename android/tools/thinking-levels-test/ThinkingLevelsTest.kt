package com.vibelocal.app.core

// Standalone check for core/ThinkingLevels.kt: level detection
// for unknown models and the per-context-tier LFM3 budgets.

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
    // LFM3: full set, realised by budget, at every tier.
    val lfm3Template = "{% if enable_thinking %}think{% endif %}"
    check(
        "lfm3 full set",
        ThinkingLevels.detect(lfm3Template, emptyList(), "LFM3-1.7B-Q4_K_M") ==
            ThinkingLevels.LFM3_LEVELS,
    )
    check(
        "switch-only model is off/on",
        ThinkingLevels.detect(lfm3Template, emptyList(), "SomeModel-7B") ==
            listOf("off", "on"),
    )
    check(
        "effort template levels",
        ThinkingLevels.detect(
            "Reasoning: {{ reasoning_effort }} " +
                "{% if reasoning_effort == 'low' %}a{% endif %}" +
                "{% if reasoning_effort == 'high' %}b{% endif %}",
            emptyList(),
            "Unknown-9B",
        ) == listOf("low", "high"),
    )
    check(
        "nothing declared is empty",
        ThinkingLevels.detect("{{ messages }}", emptyList(), "Unknown-9B").isEmpty(),
    )

    // Budgets: the measured tier table, distinct at each tier,
    // and budget + answer room fits the window.
    val levels = ThinkingLevels.LFM3_LEVELS.drop(1)
    for (ctx in listOf(4096, 8192, 16384, 24576, 32768)) {
        val budgets = levels.map { ThinkingLevels.budgetFor(it, ctx) }
        check("distinct budgets at $ctx", budgets.distinct().size == budgets.size)
        check("budgets ascending at $ctx", budgets == budgets.sorted())
        check(
            "max budget + answer fits $ctx",
            budgets.last() + 1024 <= ctx,
        )
    }
    check("off is zero", ThinkingLevels.budgetFor("off", 4096) == 0)
    check("unknown level is zero", ThinkingLevels.budgetFor("turbo", 4096) == 0)
    check(
        "default 4k window budgets",
        levels.map { ThinkingLevels.budgetFor(it, 4096) } ==
            listOf(256, 512, 1024, 1536, 2048, 2560),
    )
    check(
        "32k window keeps measured max",
        ThinkingLevels.budgetFor("max", 32768) == 22528,
    )
    check(
        "tiny window still thinks a little",
        ThinkingLevels.budgetFor("max", 1024) == 256,
    )

    // Budget-realised labels: stored as the app token budget,
    // never as a native level name.
    check(
        "budget label roundtrip",
        ThinkingLevels.budgetLabelTokens(ThinkingLevels.budgetLabel(512)) == 512,
    )
    check(
        "native level is not a budget label",
        ThinkingLevels.budgetLabelTokens("low") == null,
    )
    check(
        "zero budget label rejected",
        ThinkingLevels.budgetLabelTokens("budget:0") == null,
    )
    check(
        "garbage budget label rejected",
        ThinkingLevels.budgetLabelTokens("budget:low") == null,
    )

    println("ThinkingLevels: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
