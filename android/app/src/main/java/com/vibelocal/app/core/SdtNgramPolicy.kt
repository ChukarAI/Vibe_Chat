package com.vibelocal.app.core

/**
 * When SDT n-gram speculative decoding may run.
 *
 * Ordinary chat is off by default: the measured acceptance on
 * plain conversation does not repay the verify work. Auto mode
 * turns it on only for code/edit work, where repeated text is
 * the shape n-gram acceptance was measured on. An explicit user
 * choice (on or off) always wins over the prompt.
 */
object SdtNgramPolicy {

    const val AUTO = "auto"
    const val ON = "on"
    const val OFF = "off"

    val MODES = listOf(AUTO, ON, OFF)

    /** The Code Helper builtin assistant. */
    const val CODE_PAL_ID = "pal-code"

    fun desired(
        mode: String,
        prompt: String,
        palId: String? = null,
    ): Boolean = when (mode) {
        ON -> true
        OFF -> false
        else -> palId == CODE_PAL_ID || isCodeOrEdit(prompt)
    }

    /**
     * Code/edit work only, not merely talking about code: a
     * fenced block, an attached code file, or an imperative to
     * write/fix/rewrite code or text. A plain question that
     * happens to mention code stays ordinary chat.
     */
    fun isCodeOrEdit(prompt: String): Boolean {
        val text = prompt.trim()
        if (text.isEmpty()) return false
        if ("```" in text) return true
        if (CODE_FILE_HEADER.containsMatchIn(text)) return true
        val lower = text.lowercase()
        if (EDIT_PHRASES.any { it in lower }) return true
        val action = CODE_ACTIONS.any { word ->
            Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(lower)
        }
        val subject = CODE_SUBJECTS.any { word ->
            Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(lower)
        }
        if (action && subject) return true
        // Persian: an imperative plus a code/edit subject.
        val faAction = FA_ACTIONS.any { it in text }
        val faSubject = FA_SUBJECTS.any { it in text }
        return faAction && faSubject
    }

    // Attached-file header the composer writes: --- name.ext ---
    private val CODE_FILE_HEADER = Regex(
        """(?m)^---\s+\S+\.(kt|kts|java|py|js|ts|tsx|jsx|rs|go|c|h|cpp|hpp|cs|swift|php|rb|sh|html|css|xml|json|yaml|yml|toml|sql)\s+---$""",
        RegexOption.IGNORE_CASE,
    )

    private val EDIT_PHRASES = listOf(
        "rewrite this", "edit this", "proofread this",
        "rewrite the", "edit the following",
        "بازنویسی کن", "ویرایش کن", "اصلاح کن",
    )

    private val CODE_ACTIONS = listOf(
        "write", "fix", "edit", "rewrite", "refactor", "debug",
        "implement", "complete", "convert", "translate",
        "generate", "create", "add", "remove", "rename",
        "optimize", "optimise",
    )

    private val CODE_SUBJECTS = listOf(
        "code", "function", "script", "program", "class",
        "bug", "regex", "sql", "kotlin", "python", "rust",
        "javascript", "typescript", "java", "html", "css",
    )

    private val FA_ACTIONS = listOf(
        "بنویس", "درست کن", "اصلاح", "ویرایش", "بازنویسی",
        "دیباگ", "پیاده", "کامل کن", "تبدیل",
    )

    private val FA_SUBJECTS = listOf(
        "کد", "تابع", "برنامه", "باگ", "اسکریپت", "متن",
    )
}
