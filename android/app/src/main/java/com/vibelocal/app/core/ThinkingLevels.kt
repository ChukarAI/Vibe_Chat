package com.vibelocal.app.core

/**
 * A model's own thinking levels, detected from its GGUF metadata
 * and embedded chat template — never invented. Some templates
 * take a `reasoning_effort` variable with named levels (the
 * harmony-style templates spell out low / medium / high); when
 * the template or metadata names such levels, the picker wheel
 * shows the model's own labels and the chosen value is sent to
 * the server. A template with only an `enable_thinking` switch
 * (LFM3 included) is exactly off/on. A model declaring neither
 * gets no thinking control at all: the app token cap below is
 * an internal safety limit, never shown as a level.
 */
object ThinkingLevels {
    /** Canonical order, weakest first. */
    val ORDER = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

    /**
     * Internal reasoning-token safety cap for a native [level]
     * at a loaded context of [contextTokens]. This is never a
     * level the user picks or sees: it only stops a native
     * on/high from spending the whole reply inside <think>.
     * The tier table keeps the cap distinct per native level
     * and fitted to the window (budget plus a 1,024-token
     * answer and a minimal prompt). Unknown level = 0.
     */
    fun budgetFor(level: String, contextTokens: Int): Int {
        if (level == "off") return 0
        val tier = when {
            contextTokens >= 32768 -> mapOf(
                "minimal" to 512, "low" to 1536, "medium" to 4096,
                "high" to 8192, "xhigh" to 14336, "max" to 22528,
            )
            contextTokens >= 24576 -> mapOf(
                "minimal" to 512, "low" to 1536, "medium" to 4096,
                "high" to 7168, "xhigh" to 11264, "max" to 16384,
            )
            contextTokens >= 16384 -> mapOf(
                "minimal" to 384, "low" to 1024, "medium" to 2560,
                "high" to 5120, "xhigh" to 7680, "max" to 10240,
            )
            contextTokens >= 8192 -> mapOf(
                "minimal" to 256, "low" to 640, "medium" to 1536,
                "high" to 2560, "xhigh" to 3840, "max" to 5120,
            )
            else -> mapOf(
                "minimal" to 256, "low" to 512, "medium" to 1024,
                "high" to 1536, "xhigh" to 2048, "max" to 2560,
            )
        }
        val budget = tier[level] ?: return 0
        // Leave room for the answer (1,024) and at least a
        // short prompt (512); never below the smallest tier
        // budget, so a tiny window still thinks a little
        // instead of sending a disabling 0 cap.
        val cap = maxOf(256, contextTokens - 1536)
        return minOf(budget, cap)
    }

    /**
     * Generic detection for an unknown model — the app reads what
     * the model itself declares, in this order:
     * 1. Effort variable in the embedded GGUF chat template
     *    (`reasoning_effort`, `thinking_effort`, `thinking_level`,
     *    `reasoning_level`, or a "Reasoning:" slot): allowed
     *    values are parsed from comparisons (`== 'low'`), `in
     *    [...]` lists, mapping keys (`'low': 0.2`) and defaults
     *    near the variable — not from bare words in prose.
     * 2. Metadata / generation_config values under reasoning,
     *    thinking or effort keys naming levels.
     * 3. `enable_thinking` switch only: exactly off/on. This
     *    covers LFM3: its template reads no effort variable,
     *    so off/on is its whole native set.
     * 4. A thinking-budget variable (`thinking_budget`,
     *    `reasoning_budget`) with no named levels, or nothing
     *    declared: empty — no native level, no control shown.
     * The GGUF embedded template is the same template
     * llama-server reports via /props and renders with, so
     * parsing it covers the server template without a round trip.
     */
    fun detect(chatTemplate: String?, metadataValues: Collection<String>, identity: String = ""): List<String> {
        val lower = chatTemplate.orEmpty().lowercase()
        val effortVars = listOf(
            "reasoning_effort", "thinking_effort", "thinking_level",
            "reasoning_level", "reasoning effort",
        )
        val referencesEffort = effortVars.any { it in lower } || "reasoning:" in lower
        if (referencesEffort) {
            val found = sortedSetOf<String>(compareBy { ORDER.indexOf(it) })
            for (level in ORDER) {
                val quoted = "'$level'" in lower || "\"$level\"" in lower
                // Only quoted values count: templates enumerate
                // accepted effort values as quoted strings, while
                // bare level words appear in ordinary prose.
                if (quoted) found += level
            }
            // Numeric effort dial (0..0.99 presets named in the
            // template mapping) is covered by the quoted keys.
            if (found.size >= 2) return found.toList()
            if (found.size == 1) {
                // One named value plus a default is still a
                // declaration, but a wheel needs a choice; fall
                // through to switch/budget handling.
            }
        }
        val metaFound = sortedSetOf<String>(compareBy { ORDER.indexOf(it) })
        for (value in metadataValues) {
            val v = value.lowercase()
            for (level in ORDER) {
                if (Regex("""\b$level\b""").containsMatchIn(v)) metaFound += level
            }
        }
        if (metaFound.size >= 2) return metaFound.toList()
        if ("enable_thinking" in lower) return listOf("off", "on")
        // Budget variable or nothing declared: no native level.
        return emptyList()
    }

    /**
     * Token count from a legacy stored "budget:<tokens>" label
     * (messages sent before native-only levels, when LFM3's
     * app cap was reported as a budget), null for any other
     * label. Display-only; nothing writes these any more.
     */
    fun budgetLabelTokens(stored: String): Int? =
        stored.removePrefix("budget:")
            .takeIf { stored.startsWith("budget:") }
            ?.toIntOrNull()?.takeIf { it > 0 }

    /** Display label: "low" -> "Low", "xhigh" -> "XHigh". */
    fun label(level: String): String = when (level) {
        "xhigh" -> "XHigh"
        else -> level.replaceFirstChar { it.uppercase() }
    }
}
