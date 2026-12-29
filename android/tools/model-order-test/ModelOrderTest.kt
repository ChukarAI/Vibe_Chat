package com.vibelocal.app.core

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}

fun main() {
    val models = listOf("a.gguf", "b.gguf", "c.gguf", "d.gguf")
    check(
        "saved order first",
        orderBySavedModelPaths(models, listOf("c.gguf", "a.gguf")) { it } ==
            listOf("c.gguf", "a.gguf", "b.gguf", "d.gguf"),
    )
    check(
        "missing and duplicate saved paths skipped",
        orderBySavedModelPaths(
            models,
            listOf("gone.gguf", "b.gguf", "b.gguf"),
        ) { it } == listOf("b.gguf", "a.gguf", "c.gguf", "d.gguf"),
    )
    check(
        "no saved order keeps repository order",
        orderBySavedModelPaths(models, emptyList()) { it } == models,
    )
    check(
        "move down",
        moveModelPath(models, "a.gguf", 2) ==
            listOf("b.gguf", "c.gguf", "a.gguf", "d.gguf"),
    )
    check(
        "move up clamps",
        moveModelPath(models, "c.gguf", -5) ==
            listOf("c.gguf", "a.gguf", "b.gguf", "d.gguf"),
    )
    check(
        "move unknown is a no-op",
        moveModelPath(models, "gone.gguf", 0) == models,
    )
    println("model-order: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
