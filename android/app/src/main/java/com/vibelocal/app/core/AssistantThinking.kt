package com.vibelocal.app.core

/**
 * How much a profile lets the model think before answering.
 *
 * Most people open Vibe Chat for everyday help, and a plain
 * "Hi" / "how are you" / "what is your name" must not burn
 * minutes of thinking on a phone (user, 2026-12-28). The
 * Everyday Help profile therefore carries the "light" mode:
 * simple turns get no or little reasoning, while anything
 * that actually needs intelligence keeps the full budget —
 * connector/tool turns, attachments, code, maths and long
 * or analytical prompts are never capped, and a user who
 * explicitly raised thinking (Think harder / Pro wheel)
 * always wins over the profile. Emoji reactions and the
 * expressiveness machinery are untouched: only the
 * reasoning effort/budget changes, never the prompt.
 *
 * "standard" profiles behave exactly as before this existed.
 * "deep" profiles (Code Helper) start chats with Think
 * harder on; the user can still switch it off per chat.
 */
object AssistantThinking {

    const val LIGHT = "light"
    const val STANDARD = "standard"
    const val DEEP = "deep"

    val MODES = listOf(LIGHT, STANDARD, DEEP)

    /** Reasoning cap for an ordinary everyday question. */
    const val EVERYDAY_CAP = 256

    /** At or below this length a non-complex turn is trivial:
     * greeting, identity, small talk, one short question. */
    private const val TRIVIAL_CHARS = 80

    /** Above this length the prompt is work, not small talk:
     * never cap it, whatever the profile. */
    private const val EVERYDAY_CHARS = 700

    // Work that must keep full thinking even in the light
    // profile. English + Persian (the two UI languages the
    // user writes in); other languages fall back to the
    // length rules, which still cap only short turns.
    private val COMPLEX_WORDS = listOf(
        "code", "coding", "function", "debug", "bug", "program",
        "script", "algorithm", "compile", "regex", "sql",
        "math", "maths", "calculate", "equation", "proof",
        "prove", "integral", "derivative", "probability",
        "analyze", "analyse", "compare", "strategy", "essay",
        "step by step", "think hard", "think deeply",
        "کد", "برنامه", "باگ", "ریاضی", "محاسبه", "معادله",
        "اثبات", "تحلیل", "مقایسه", "الگوریتم", "حل کن",
    )

    /**
     * The reasoning-token cap for this turn under [mode], or
     * null when thinking must stay exactly as the user and
     * the model levels already decided. 0 = thinking off.
     */
    fun reasoningCap(
        mode: String,
        prompt: String,
        toolsRelevant: Boolean,
        hasAttachments: Boolean,
        userRaisedThinking: Boolean,
    ): Int? {
        if (mode != LIGHT) return null
        // The user's explicit Think harder / Pro pick wins.
        if (userRaisedThinking) return null
        // Connector intelligence must not drop: a turn that
        // may call tools (gallery, calendar, Phone Use, web,
        // smart home, Grid...) keeps full thinking, as does
        // any turn carrying files or images to reason over.
        if (toolsRelevant || hasAttachments) return null
        val text = prompt.trim()
        if (text.isEmpty()) return 0
        if (text.length > EVERYDAY_CHARS) return null
        if (isComplex(text)) return null
        return if (text.length <= TRIVIAL_CHARS) 0 else EVERYDAY_CAP
    }

    private fun isComplex(text: String): Boolean {
        if ("```" in text || "`" in text) return true
        // Arithmetic: a digit, an operator, a digit ("2+2",
        // "15% of 240" is caught by the word rules only when
        // phrased as calculation; plain percentages in a
        // short everyday question stay light).
        if (Regex("""\d\s*[+\-*/=^]\s*\d""").containsMatchIn(text)) {
            return true
        }
        val lower = text.lowercase()
        return COMPLEX_WORDS.any { word ->
            if (word.all { it.code < 128 }) {
                // Whole-word for Latin so "decode" or "encode"
                // in small talk does not read as coding work;
                // phrases match as-is.
                if (' ' in word) {
                    word in lower
                } else {
                    Regex("""\b${Regex.escape(word)}\b""")
                        .containsMatchIn(lower)
                }
            } else {
                word in text
            }
        }
    }
}
