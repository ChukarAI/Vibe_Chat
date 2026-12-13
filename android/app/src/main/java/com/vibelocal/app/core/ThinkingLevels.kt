package com.vibelocal.app.core

/**
 * A model's own thinking levels, detected from its GGUF metadata
 * and embedded chat template — never invented. Some templates
 * take a `reasoning_effort` variable with named levels (the
 * harmony-style templates spell out low / medium / high); when
 * the template or metadata names such levels, the picker wheel
 * shows the model's own labels and the chosen value is sent to
 * the server. Otherwise the caller falls back to the app's
 * Standard / Harder / Deep budgets.
 */
object ThinkingLevels {
    /** Canonical order, weakest first. */
    val ORDER = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

    /**
     * Detect levels from the chat template text plus any metadata
     * values whose key mentions reasoning/thinking/effort.
     * Conservative: the template must actually reference an effort
     * variable (or a "Reasoning:" slot) before bare level words
     * count, so a template that merely contains the word "high"
     * in prose yields no levels. Returns empty when the model
     * declares none.
     */
    fun detect(chatTemplate: String?, metadataValues: Collection<String>): List<String> {
        val found = sortedSetOf<String>(compareBy { ORDER.indexOf(it) })
        val template = chatTemplate.orEmpty()
        val lower = template.lowercase()
        val referencesEffort = "reasoning_effort" in lower ||
            "reasoning effort" in lower ||
            "thinking_effort" in lower ||
            "thinking_level" in lower ||
            "reasoning:" in lower
        if (referencesEffort) {
            for (level in ORDER) {
                // Quoted ('low' / "low") or bare word near the
                // effort reference — quoted is how templates
                // enumerate the accepted values.
                if ("'$level'" in lower || "\"$level\"" in lower ||
                    Regex("""\b$level\b""").containsMatchIn(lower)
                ) {
                    found += level
                }
            }
        }
        // Metadata values from reasoning/thinking keys are explicit
        // declarations, so bare tokens there count directly.
        for (value in metadataValues) {
            val v = value.lowercase()
            for (level in ORDER) {
                if (Regex("""\b$level\b""").containsMatchIn(v)) found += level
            }
        }
        if (found.size >= 2) return found.toList()
        // No effort levels, but a thinking switch: some templates
        // (e.g. LFM3) only read `enable_thinking` — thinking is
        // on by default and can be switched off, with no levels
        // in between. That on/off is the model's own control, so
        // the wheel shows exactly that instead of invented levels.
        if ("enable_thinking" in lower) return listOf("off", "on")
        return emptyList()
    }

    /** Display label: "low" -> "Low", "xhigh" -> "XHigh". */
    fun label(level: String): String = when (level) {
        "xhigh" -> "XHigh"
        else -> level.replaceFirstChar { it.uppercase() }
    }
}
