package com.vibelocal.app.core

// Standalone check for core/ContextBudget.kt. ChatRoles lives in
// core/Models.kt in the app; the stub here carries the same values
// so the copied file compiles without the Android tree.
object ChatRoles {
    const val USER = "user"
    const val ASSISTANT = "assistant"
    const val SYSTEM = "system"
}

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
    // Limit: engine wins, setting is the fallback, never unknown
    // while a setting exists.
    check("engine limit wins", contextLimitTokens(8192, 4096) == 8192)
    check("setting fallback", contextLimitTokens(null, 4096) == 4096)
    check("zero engine ignored", contextLimitTokens(0, 4096) == 4096)
    check("no limit at all", contextLimitTokens(null, 0) == null)

    // Estimates.
    check("empty estimate", estimateTokens("") == 0L)
    check("latin estimate", estimateTokens("a".repeat(400)) == 100L)
    check("persian denser", estimateTokens("ا".repeat(400)) == 200L)

    // Usage from real prompt tokens + completion + later estimate.
    val measured = listOf(
        ContextTurn("user", "hi"),
        ContextTurn("assistant", "hello", promptTokens = 1000, completionTokens = 50),
    )
    val u1 = contextUsage(measured)
    check("measured usage", u1.usedTokens == 1050L && !u1.estimated)
    val u2 = contextUsage(measured + ContextTurn("user", "a".repeat(400)))
    check("later turn estimated", u2.usedTokens == 1050L + 104L && u2.estimated)

    // Usage with no measured reply is an estimate.
    val u3 = contextUsage(listOf(ContextTurn("user", "a".repeat(400))))
    check("pure estimate", u3.usedTokens == 104L && u3.estimated)

    // Compressed summary replaces covered turns.
    val long = (1..10).map {
        ContextTurn(if (it % 2 == 1) "user" else "assistant", "a".repeat(400))
    }
    val u4 = contextUsage(long, summary = "s".repeat(40), compressedCount = 8)
    check(
        "summary replaces history",
        u4.usedTokens == 18L + 2L * 104L && u4.estimated,
    )

    // Compression plan keeps a tail within ~40% and the newest turn.
    val plan = planCompression(long, limit = 1000)
    check("plan exists", plan != null)
    check(
        "plan keeps newest",
        plan != null && plan.compressCount in 1 until long.size,
    )
    val kept = if (plan != null) long.drop(plan.compressCount) else long
    check(
        "kept tail fits budget-ish",
        kept.sumOf { estimateTurnTokens(it) } <= 500L,
    )
    check("no plan for tiny history", planCompression(long.take(2), 1000) == null)
    check(
        "no plan when all fits tail",
        planCompression(long.take(3), limit = 100000) == null,
    )

    // Trim fallback drops oldest until under target, keeps newest.
    val trim = planTrim(long, limit = 1000)
    check("trim drops some", trim in 1 until long.size)
    check(
        "trim fits target",
        long.drop(trim).sumOf { estimateTurnTokens(it) } <= 700L,
    )
    check("trim no-op when fits", planTrim(long, limit = 100000) == 0)

    // Tool-result trimming to a token budget.
    check(
        "trim text no-op when fits",
        trimTextToTokenBudget("hello", 100) == "hello",
    )
    val trimmed = trimTextToTokenBudget("a".repeat(4000), 128)
    check(
        "trim text fits budget",
        estimateTokens(trimmed) <= 128,
    )
    check("trim text keeps head", trimmed.startsWith("aaaa"))
    check(
        "trim text notes truncation",
        "truncated" in trimmed,
    )
    check(
        "trim text zero budget",
        trimTextToTokenBudget("hello", 0) == "",
    )
    val trimmedFa = trimTextToTokenBudget("ا".repeat(4000), 128)
    check(
        "trim text denser script fits",
        estimateTokens(trimmedFa) <= 128,
    )

    println("context-budget: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
