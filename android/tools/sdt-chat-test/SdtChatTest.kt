package com.vibelocal.app.core

// Standalone check for core/SdtChat.kt: the minimal SDT payload.
// The profile's first paragraph rides capped with the locks;
// tool and agent machinery must never ride, the recent
// conversation is hard-capped, and the newest question survives.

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
    // Routing: only the SDT sidecar engine name counts.
    check("sdt engine", isSdtEngine("sdt-server"))
    check("bitnet is not sdt", !isSdtEngine("bitnet-server"))
    check("llama is not sdt", !isSdtEngine("llama-server"))
    check("null is not sdt", !isSdtEngine(null))
    check("short reply cap", SDT_MAX_TOKENS == 256)

    // Machinery roles never ride the payload; with no
    // profile the everyday default system rides.
    val machinery = sdtChatTurns(
        listOf(
            SdtChatTurn("system", "You are a pal. Profile: secret."),
            SdtChatTurn("tool", "[Tool result: calendar] busy"),
            SdtChatTurn("user", "hello"),
        ),
    )
    check(
        "tool dropped, default system rides",
        machinery == listOf(
            SdtChatTurn("system", SDT_SYSTEM_PROMPT),
            SdtChatTurn("user", "hello\n/no_think"),
        ),
    )
    check(
        "default system welcomes emoji",
        SDT_SYSTEM_PROMPT.contains("Emoji welcome when fitting"),
    )

    // Everyday Help profile: first paragraph rides capped,
    // tone paragraph does not, locks and emoji welcome ride.
    val everyday = sdtChatTurns(
        listOf(SdtChatTurn("user", "hi")),
        profilePrompt = "You are a friendly everyday assistant on the " +
            "user's phone. Answer directly and briefly; simple questions " +
            "at once, hard ones with the time they need. Say when you " +
            "do not know.\n\nTone: warm and friendly.",
    )
    check(
        "everyday profile rides",
        everyday[0].content.startsWith(
            "You are a friendly everyday assistant",
        ),
    )
    check("tone paragraph dropped", !everyday[0].content.contains("Tone:"))
    check(
        "emoji welcome rides",
        everyday[0].content.contains("Emoji welcome when fitting"),
    )
    check(
        "no-think lock rides",
        everyday[0].content.contains("Do not think aloud"),
    )
    check(
        "system capped",
        everyday[0].content.length <= SDT_MAX_SYSTEM_CHARS,
    )
    check(
        "no marker invite by default",
        !everyday[0].content.contains("[react:"),
    )

    // Reaction invite is one line, only when asked for.
    val invited = sdtChatTurns(
        listOf(SdtChatTurn("user", "hi")),
        inviteReaction = true,
    )
    check(
        "marker invite rides when enabled",
        invited[0].content.contains("[react:❤️]"),
    )
    check(
        "invited system capped",
        invited[0].content.length <= SDT_MAX_SYSTEM_CHARS,
    )

    // Idempotent: an already-locked system passes through
    // once, never re-locked (engine mirror relies on this).
    val locked = sdtSystemPrompt(invited[0].content, inviteReaction = true)
    check("system idempotent", locked == invited[0].content)

    // Only the most recent turns ride, in order.
    val history = (1..10).flatMap { i ->
        listOf(
            SdtChatTurn("user", "question $i"),
            SdtChatTurn("assistant", "answer $i"),
        )
    } + SdtChatTurn("user", "latest question")
    val recent = sdtChatTurns(history)
    check("turn cap", recent.size <= SDT_MAX_TURNS + 1)
    check("newest kept", recent.last().content == "latest question\n/no_think")
    check(
        "oldest dropped",
        recent.none { it.content == "question 1" },
    )

    // Hard character cap over the whole payload, separators
    // included, and per turn.
    val huge = sdtChatTurns(
        listOf(
            SdtChatTurn("user", "a".repeat(5000)),
            SdtChatTurn("assistant", "b".repeat(5000)),
            SdtChatTurn("user", "c".repeat(5000)),
        ),
    )
    check(
        "total char cap",
        huge.sumOf { it.content.length } <= SDT_MAX_PROMPT_CHARS,
    )
    check(
        "per turn char cap",
        huge.all { it.content.length <= SDT_MAX_TURN_CHARS },
    )

    // A truncated newest user turn keeps its tail: the ask at
    // the end of a long quoted block survives.
    val longAsk = sdtChatTurns(
        listOf(SdtChatTurn("user", "x".repeat(4000) + " THE ASK")),
    )
    check("newest tail kept", longAsk.last().content.contains("THE ASK"))
    check(
        "newest capped",
        longAsk.last().content.length <= SDT_MAX_TURN_CHARS,
    )

    // Stored thinking in an old reply is not conversation.
    val thought = sdtChatTurns(
        listOf(
            SdtChatTurn("user", "hi"),
            SdtChatTurn(
                "assistant",
                "<think>secret reasoning</think>Hello there.",
            ),
            SdtChatTurn("user", "again"),
        ),
    )
    check(
        "think block stripped",
        thought[2].content == "Hello there.",
    )
    val unclosed = sdtChatTurns(
        listOf(
            SdtChatTurn("assistant", "Visible.<think>never closed"),
            SdtChatTurn("user", "again"),
        ),
    )
    check("unclosed think stripped", unclosed[1].content == "Visible.")

    // Consecutive same-role turns merge for the chat template.
    val merged = sdtChatTurns(
        listOf(
            SdtChatTurn("user", "one"),
            SdtChatTurn("user", "two"),
            SdtChatTurn("assistant", "reply"),
            SdtChatTurn("user", "three"),
        ),
    )
    check("same role merged", merged.size == 4)
    check("merged content", merged[1].content == "one\n\ntwo")

    // Blank and machinery-only histories produce no payload.
    check("empty history", sdtChatTurns(emptyList()).isEmpty())
    check(
        "blank dropped",
        sdtChatTurns(listOf(SdtChatTurn("user", "   "))).isEmpty(),
    )

    println("sdt-chat-check: $passed passed, $failed failed")
    if (failed > 0) {
        throw IllegalStateException("$failed sdt chat check(s) failed")
    }
}
