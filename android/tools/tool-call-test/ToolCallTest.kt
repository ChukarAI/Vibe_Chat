package com.vibelocal.app.core

// Standalone check for core/ToolCall.kt: the strict
// <tool_call> marker protocol for connector tools.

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
    val allowed = setOf("gallery_search", "calendar_upcoming", "contacts_search")

    val call = parseToolCall(
        """<tool_call>{"tool":"gallery_search","arguments":{"query":"beach","limit":10}}</tool_call>""",
        allowed,
    )
    check("basic call parses", call?.tool == "gallery_search")
    check("string arg", call?.stringArg("query") == "beach")
    check("int arg", call?.intArg("limit", 5, 1..30) == 10)
    check(
        "int arg clamps",
        parseToolCall(
            """<tool_call>{"tool":"gallery_search","arguments":{"limit":999}}</tool_call>""",
            allowed,
        )?.intArg("limit", 5, 1..30) == 30,
    )
    check(
        "no arguments object",
        parseToolCall(
            """<tool_call>{"tool":"calendar_upcoming"}</tool_call>""",
            allowed,
        )?.arguments?.isEmpty() == true,
    )
    check(
        "escaped string arg",
        parseToolCall(
            """<tool_call>{"tool":"contacts_search","arguments":{"query":"a \"b\" c"}}</tool_call>""",
            allowed,
        )?.stringArg("query") == "a \"b\" c",
    )
    check(
        "whitespace around block ok",
        parseToolCall(
            "  <tool_call>{\"tool\":\"calendar_upcoming\",\"arguments\":{\"days\":7}}</tool_call>\n",
            allowed,
        )?.intArg("days", 1, 1..30) == 7,
    )

    // Fail-closed: anything else is a normal reply.
    check(
        "prose before marker rejected",
        parseToolCall(
            """Let me check. <tool_call>{"tool":"gallery_search","arguments":{}}</tool_call>""",
            allowed,
        ) == null,
    )
    check(
        "unknown tool rejected",
        parseToolCall(
            """<tool_call>{"tool":"gmail_search","arguments":{}}</tool_call>""",
            allowed,
        ) == null,
    )
    check(
        "disabled tool rejected",
        parseToolCall(
            """<tool_call>{"tool":"gallery_search","arguments":{}}</tool_call>""",
            setOf("calendar_upcoming"),
        ) == null,
    )
    check(
        "malformed json rejected",
        parseToolCall("<tool_call>{tool: gallery}</tool_call>", allowed) == null,
    )
    check(
        "nested argument rejected",
        parseToolCall(
            """<tool_call>{"tool":"gallery_search","arguments":{"filter":{"a":1}}}</tool_call>""",
            allowed,
        ) == null,
    )
    check("plain reply is not a call", parseToolCall("Hello!", allowed) == null)
    check(
        "unicode escape in arg",
        parseToolCall(
            """<tool_call>{"tool":"contacts_search","arguments":{"query":"S\u00e4ra"}}</tool_call>""",
            allowed,
        )?.stringArg("query") == "Sära",
    )
    // Unknown/malformed blocks are still machinery: the chat
    // replaces the whole wrapper instead of storing it raw.
    check(
        "unknown tool is still a wrapper",
        isToolCallWrapper(
            """<tool_call>{"tool":"gmail_search","arguments":{}}</tool_call>""",
        ),
    )
    check(
        "embedded block is a wrapper",
        isToolCallWrapper("Here is <tool_call>{}</tool_call> for you"),
    )

    check(
        "prose around one block parses",
        parseToolCall(
            "باشه <tool_call>{\"tool\":\"web_search\"," +
                "\"arguments\":{\"query\":\"قیمت دلار\"}}</tool_call>",
            setOf("web_search"),
        )?.stringArg("query") == "قیمت دلار",
    )
    check(
        "two blocks refused",
        parseToolCall(
            "<tool_call>{\"tool\":\"web_search\",\"arguments\":{}}</tool_call>" +
                "<tool_call>{\"tool\":\"web_search\",\"arguments\":{}}</tool_call>",
            setOf("web_search"),
        ) == null,
    )
    check("streaming prefix", looksLikeToolCallStart("<tool"))
    check("streaming full marker", looksLikeToolCallStart("<tool_call>{"))
    check("streaming prose", !looksLikeToolCallStart("Hello <tool_call>"))

    val prompt = toolPrompt(
        listOf(ToolSpec("gallery_search", "Search photos.", "{\"query\":\"beach\"}")),
    )
    check(
        "prompt teaches marker + tool",
        prompt.contains("<tool_call>") && prompt.contains("gallery_search"),
    )

    println("tool-call: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
