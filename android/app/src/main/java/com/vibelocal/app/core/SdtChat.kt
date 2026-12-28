package com.vibelocal.app.core

/**
 * SDT chat rules, pure Kotlin so the standalone check in
 * android/tools/sdt-chat-test runs the real code.
 *
 * An SDT model (GGUF `sdt.format_version`, qwen3 architecture) is
 * served by the SDT-patched libbitnet_server.so on CPU only and
 * reports engine [SDT_ENGINE]. Its prefill is slow enough that the
 * normal chat payload is the bug: system prompt, profile,
 * connector tool teaching, reaction invite and agent machinery
 * once held the phone in an empty Thinking state for 300 s before
 * the first token. SDT therefore gets none of that machinery:
 * one short direct-answer system turn (a bare "Hi" with no
 * system left the degraded quant free-associating into long
 * math think on device), a short recent conversation,
 * thinking off, and a short
 * reply cap. The engine enforces the same caps again
 * (crates/vibe-local-engine), so no other client can re-inflate
 * the prompt either.
 */

/** Engine name the supervisor reports for an SDT load. */
const val SDT_ENGINE: String = "sdt-server"

/** The one short system turn SDT chat carries. Mirrors
 * `SDT_SYSTEM_PROMPT` in the engine. */
const val SDT_SYSTEM_PROMPT: String =
    "You are a helpful assistant. Answer directly and briefly. Do not think aloud."

/** Short reply cap for SDT chat, in tokens. */
const val SDT_MAX_TOKENS: Int = 256

/** Most recent turns an SDT payload may carry. */
const val SDT_MAX_TURNS: Int = 6

/** Hard cap on total SDT payload content, in characters. */
const val SDT_MAX_PROMPT_CHARS: Int = 2400

/** Hard cap on one SDT payload turn, in characters. */
const val SDT_MAX_TURN_CHARS: Int = 1200

/** One turn as the SDT payload sees it (role + visible text). */
data class SdtChatTurn(
    val role: String,
    val content: String,
)

/** True when [engine] is the SDT sidecar. */
fun isSdtEngine(engine: String?): Boolean = engine == SDT_ENGINE

/**
 * The minimal SDT payload turns for [turns]: the short system
 * turn, then user and assistant turns only (pal, tool and
 * error machinery never rides),
 * at most the [SDT_MAX_TURNS] most recent, at most
 * [SDT_MAX_PROMPT_CHARS] characters in total and
 * [SDT_MAX_TURN_CHARS] per turn.
 *
 * The newest turn is budgeted first, so the question being asked
 * always survives; older turns fill what remains and drop out
 * whole when almost nothing is left, rather than arriving as a
 * meaningless fragment. A truncated user turn keeps its tail
 * (the actual ask usually ends the message, after any quoted
 * file block); a truncated assistant turn keeps its head.
 * Thinking blocks stored in an old assistant reply are stripped:
 * they are not conversation, and re-prefilling them is exactly
 * the cost this path exists to avoid. Consecutive turns from the
 * same role merge into one, so the chat template always sees
 * alternating roles.
 */
fun sdtChatTurns(turns: List<SdtChatTurn>): List<SdtChatTurn> {
    val recent = turns
        .filter { it.role == "user" || it.role == "assistant" }
        .map { turn ->
            val text = if (turn.role == "assistant") {
                stripThinkBlocks(turn.content)
            } else {
                turn.content
            }
            SdtChatTurn(turn.role, text.trim())
        }
        .filter { it.content.isNotEmpty() }
        .takeLast(SDT_MAX_TURNS)
    if (recent.isEmpty()) return emptyList()

    // Reserve room for merge separators, the system turn and
    // the /no_think suffix: the hard cap holds for the whole
    // payload, not just the conversation turns.
    var remaining = SDT_MAX_PROMPT_CHARS - 2 * (SDT_MAX_TURNS - 1) -
        SDT_SYSTEM_PROMPT.length - "\n/no_think".length
    val kept = ArrayDeque<SdtChatTurn>()
    for ((index, turn) in recent.withIndex().reversed()) {
        if (remaining <= 0) break
        val allowance = minOf(SDT_MAX_TURN_CHARS, remaining) -
            if (index == recent.lastIndex && turn.role == "user") {
                "\n/no_think".length
            } else {
                0
            }
        // An older turn that would arrive as a tiny fragment is
        // dropped whole; the newest turn always rides, however
        // short the budget left for it is.
        if (index != recent.lastIndex && allowance < 80 &&
            turn.content.length > allowance
        ) {
            continue
        }
        val content = when {
            turn.content.length <= allowance -> turn.content
            turn.role == "user" -> turn.content.takeLast(allowance).trim()
            else -> turn.content.take(allowance).trim()
        }
        if (content.isEmpty()) continue
        remaining -= content.length
        kept.addFirst(SdtChatTurn(turn.role, content))
    }

    val merged = mutableListOf(SdtChatTurn("system", SDT_SYSTEM_PROMPT))
    for (turn in kept) {
        val last = merged.lastOrNull()
        if (last != null && last.role == turn.role) {
            merged[merged.lastIndex] =
                SdtChatTurn(turn.role, last.content + "\n\n" + turn.content)
        } else {
            merged += turn
        }
    }
    // Qwen3 soft switch on the newest user turn, beside
    // enable_thinking=false and reasoning budget 0.
    val lastUser = merged.indexOfLast { it.role == "user" }
    if (lastUser >= 0 && "/no_think" !in merged[lastUser].content) {
        merged[lastUser] = merged[lastUser].copy(
            content = merged[lastUser].content + "\n/no_think",
        )
    }
    return merged
}

/** Remove `<think>...</think>` blocks, and an unclosed trailing
 * `<think>` with everything after it. */
private fun stripThinkBlocks(text: String): String {
    var out = text
    while (true) {
        val start = out.indexOf("<think>")
        if (start < 0) break
        val end = out.indexOf("</think>", start)
        out = if (end < 0) {
            out.substring(0, start)
        } else {
            out.substring(0, start) + out.substring(end + "</think>".length)
        }
    }
    return out
}
