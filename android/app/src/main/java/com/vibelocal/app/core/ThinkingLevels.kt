package com.vibelocal.app.core

/**
 * A model's own thinking levels, detected from its GGUF metadata
 * and embedded chat template — never invented, with one named
 * exception: the LFM3 set below is an app budget scale, not a
 * native level set, and is labelled as a token budget wherever
 * it is reported. Some templates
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
     * Budgets match the measured mode definitions, which are
     * defined per context tier — the 22,528-token max budget is
     * the 32k-context definition, not a budget that fits the
     * app's default 4,096-token window. [budgetFor] therefore
     * takes the loaded context and returns that tier's budget,
     * so every level stays distinct and reachable at the
     * context the model was actually loaded with.
     */
    val LFM3_LEVELS = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")

    fun isLfm3Levels(levels: List<String>): Boolean = levels == LFM3_LEVELS

    /**
     * Reasoning-token budget for an LFM3 [level] at a loaded
     * context of [contextTokens]: the measured tier table
     * (32k / 24k / 16k / 8k / below), capped so the budget plus
     * a 1,024-token answer and a minimal prompt still fit the
     * window. At the default 4,096 context the levels are
     * 256 / 512 / 1,024 / 1,536 / 2,048 / 2,560 — distinct,
     * where the fixed 32k table put medium and above beyond
     * the whole window. Unknown level = 0.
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
        // Voltron is an LFM3-1.7B finetune (Akahsizrr) with
        // the same template/switch, so it gets the same
        // budget-realised level set as its base.
        if (("lfm3" in id || "voltron" in id) && "enable_thinking" in lower) return LFM3_LEVELS
        if ("enable_thinking" in lower) return listOf("off", "on")
        // Budget variable or nothing declared: caller fallback.
        return emptyList()
    }

    /**
     * Canonical stored label for a budget-realised level: the
     * app token budget actually sent, e.g. "budget:512". LFM3's
     * template only reads enable_thinking, so reporting "Low"
     * in message details would present an app cap as a native
     * model level. Display code parses this back and localises
     * it as an app thinking budget. Off stays "off": that one
     * is the model's native switch.
     */
    fun budgetLabel(budgetTokens: Int): String = "budget:$budgetTokens"

    /** Token count from a [budgetLabel], null for any other label. */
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
