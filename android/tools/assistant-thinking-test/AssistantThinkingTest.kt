package com.vibelocal.app.core

private var passed = 0
private var failed = 0
private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}
private fun cap(
    prompt: String,
    mode: String = AssistantThinking.LIGHT,
    tools: Boolean = false,
    attach: Boolean = false,
    raised: Boolean = false,
) = AssistantThinking.reasoningCap(mode, prompt, tools, attach, raised)

fun main() {
    check("hi off", cap("Hi") == 0)
    check("how are you off", cap("how are you?") == 0)
    check("name off", cap("what is your name") == 0)
    check("fa greeting off", cap("سلام، خوبی؟") == 0)
    check("short factual off", cap("What is the capital of France?") == 0)
    check("everyday capped", cap(
        "I have chicken, rice and some vegetables at home and " +
        "about forty minutes. What could I cook tonight that " +
        "is simple and filling for two people?") == 256)
    check("tools keep full thinking", cap("Hi", tools = true) == null)
    check("attachment keeps full", cap("Hi", attach = true) == null)
    check("user raised wins", cap("Hi", raised = true) == null)
    check("standard untouched", cap("Hi", mode = "standard") == null)
    check("deep untouched", cap("Hi", mode = "deep") == null)
    check("code keeps full", cap("write code to sort a list") == null)
    check("fa code keeps full", cap("یک کد بنویس") == null)
    check("math keeps full", cap("what is 234 * 56 + 12") == null)
    check("fence keeps full", cap("look at ```x```") == null)
    check("long keeps full", cap("word ".repeat(200)) == null)
    check("decode not coding", cap("decode this message for me please") == 0)
    println("$passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
