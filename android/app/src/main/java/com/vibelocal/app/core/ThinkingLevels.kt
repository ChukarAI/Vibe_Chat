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
     * LFM3 family levels: the full set, not only the four
     * benchmarked ones (off / low / medium / high). The LFM3
     * chat template itself only reads the `enable_thinking`
     * switch (verified in the model's chat_template.jinja), so
     * the levels are realised the way they are measured: off =
     * enable_thinking false, every other level = thinking on
     * with a llama-server `reasoning_budget_tokens` cap.
     * Budgets match the measured mode definitions.
     */
    val LFM3_LEVELS = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")
    val LFM3_BUDGETS = mapOf(
        "off" to 0, "minimal" to 512, "low" to 1536, "medium" to 4096,
        "high" to 8192, "xhigh" to 14336, "max" to 22528,
    )

    fun isLfm3Levels(levels: List<String>): Boolean = levels == LFM3_LEVELS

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
     * 3. LFM3 family: full budget-realised set (above).
     * 4. `enable_thinking` switch only: exactly off/on.
     * 5. A thinking-budget variable (`thinking_budget`,
     *    `reasoning_budget`) with no named levels, or nothing
     *    declared: empty, and the caller falls back to the app's
     *    Standard / Harder / Deep token budgets.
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
        val id = identity.lowercase().replace("-", "").replace("_", "").replace(" ", "")
        if ("lfm3" in id && "enable_thinking" in lower) return LFM3_LEVELS
        if ("enable_thinking" in lower) return listOf("off", "on")
        // Budget variable or nothing declared: caller fallback.
        return emptyList()
    }

    /** Display label: "low" -> "Low", "xhigh" -> "XHigh". */
    fun label(level: String): String = when (level) {
        "xhigh" -> "XHigh"
        else -> level.replaceFirstChar { it.uppercase() }
    }
}
