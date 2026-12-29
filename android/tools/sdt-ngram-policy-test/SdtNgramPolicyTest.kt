package com.vibelocal.app.core

private var passed = 0
private var failed = 0
private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}

fun main() {
    val auto = SdtNgramPolicy.AUTO
    check("ordinary hi off",
        !SdtNgramPolicy.desired(auto, "Hi"))
    check("ordinary question off",
        !SdtNgramPolicy.desired(auto, "What is the capital of France?"))
    check("talking about code off",
        !SdtNgramPolicy.desired(auto, "What is code?"))
    check("write code on",
        SdtNgramPolicy.desired(auto, "Write code to sort a list"))
    check("fix bug on",
        SdtNgramPolicy.desired(auto, "Fix this bug in the function"))
    check("fenced block on",
        SdtNgramPolicy.desired(auto, "Look:\n```kotlin\nfun x() {}\n```"))
    check("attached code file on",
        SdtNgramPolicy.desired(auto, "Check this\n\n--- Main.kt ---\nfun x() {}"))
    check("edit text on",
        SdtNgramPolicy.desired(auto, "Rewrite this paragraph more clearly"))
    check("code pal on",
        SdtNgramPolicy.desired(auto, "Hi", SdtNgramPolicy.CODE_PAL_ID))
    check("persian code on",
        SdtNgramPolicy.desired(auto, "این کد را اصلاح کن"))
    check("persian ordinary off",
        !SdtNgramPolicy.desired(auto, "سلام، خوبی؟"))
    check("explicit on wins ordinary",
        SdtNgramPolicy.desired(SdtNgramPolicy.ON, "Hi"))
    check("explicit off wins code",
        !SdtNgramPolicy.desired(
            SdtNgramPolicy.OFF, "Write code to sort a list"))
    println("$passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
