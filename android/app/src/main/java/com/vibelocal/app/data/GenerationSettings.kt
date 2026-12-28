package com.vibelocal.app.data

import org.json.JSONObject

/**
 * Sampling controls for a chat session.
 *
 * Every field is nullable: null means "use the model/server default".
 * The preset (stored in [AppPrefs]) is the default for new chats; a session
 * may override any field, and the override is stored with the session.
 *
 * The engine applies these: native mode forwards them through JNI to the
 * engine, which puts them in the llama-server `/v1/chat/completions`
 * body; the HTTP mode forwards them to the remote Vibe-Link server the
 * same way. The builtin-microeval fallback applies only `maxTokens`
 * (it truncates its deterministic reply) and ignores the rest — it
 * cannot sample. `includeThinkingInContext` is a UI-level flag, not a
 * server field, so it is not part of [toSamplingJson].
 *
 * `thinkHarder` is also UI-level, translated by [forSend] into a
 * `maxTokens` override — never sent as its own field. The engine
 * default generation budget is 1024 tokens (JNI `parse_chat_sampling`:
 * absent `max_tokens` means 1024); a reasoning model spends that
 * budget on its `<think>` blocks first, so a bigger budget is the
 * only honest client-side "think harder" lever llama-server honors —
 * there is no thinking-effort parameter in the server API. ON means
 * at least 4096 tokens: thinking models get 4x room to reason before
 * the reply is cut off, other models simply get longer, more complete
 * answers. OFF (auto, the default) leaves the budget at 1024. */
data class GenerationSettings(
    /** 0.0..2.0, null = default. */
    val temperature: Float? = null,
    /** 0..1000, 0 = disabled, null = default. */
    val topK: Int? = null,
    /** 0.0..1.0, null = default. The engine rejects exactly 0.0. */
    val topP: Float? = null,
    /** 0.0..1.0, null = default. */
    val minP: Float? = null,
    /** Max new tokens, null = unlimited (engine cap applies). */
    val maxTokens: Int? = null,
    /** -1 = random, null = default. */
    val seed: Int? = null,
    /** 0.0..2.0, null = default. */
    val repeatPenalty: Float? = null,
    /** -2.0..2.0, null = default. */
    val frequencyPenalty: Float? = null,
    /** -2.0..2.0, null = default. */
    val presencePenalty: Float? = null,
    /** Keep the model's thinking blocks in context. */
    val includeThinkingInContext: Boolean = false,
    /** The simple "Think harder" switch (Pro mode off):
     * OFF = Standard, thinking off; ON = Harder, up to
     * [THINK_HARDER_MAX_TOKENS]. Authoritative in [forSend]
     * whenever Pro mode is off, whatever Pro pick is stored
     * below. See the class KDoc. */
    val thinkHarder: Boolean = false,
    /** Advanced thinking level: 0 Standard, 1 Harder, 2 Deep.
     * The effective level for the current mode: the wheel pick
     * in Pro mode, 0/1 derived from [thinkHarder] outside it. */
    val thinkingLevel: Int = if (thinkHarder) 1 else 0,
    /** The model's own thinking level when it declares one
     * (e.g. "low"/"medium"/"high", or "off"/"on" for an
     * the full LFM3 set), detected from its GGUF chat
     * template. Null = model declares none; the token budget
     * above is the only lever. Sent only when the loaded model
     * still declares this exact value. */
    val reasoningEffort: String? = null,
    /** The stored Pro wheel pick, kept while the simple switch
     * is in use so returning to Pro mode restores it instead
     * of the switch's Standard/Harder. Null = no wheel pick
     * yet (or a save from before this was stored separately;
     * ChatViewModel captures a legacy pick on first use). */
    val proThinkingLevel: Int? = null,
    val proReasoningEffort: String? = null,
    /** llama-server reasoning token cap for budget-realised
     * levels (LFM3 minimal..max). Wire-only, set by [forSend]. */
    val reasoningBudgetTokens: Int? = null,
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        temperature?.let { o.put("temperature", it.toDouble()) }
        topK?.let { o.put("top_k", it) }
        topP?.let { o.put("top_p", it.toDouble()) }
        minP?.let { o.put("min_p", it.toDouble()) }
        maxTokens?.let { o.put("max_tokens", it) }
        seed?.let { o.put("seed", it) }
        repeatPenalty?.let { o.put("repeat_penalty", it.toDouble()) }
        frequencyPenalty?.let { o.put("frequency_penalty", it.toDouble()) }
        presencePenalty?.let { o.put("presence_penalty", it.toDouble()) }
        o.put("include_thinking", includeThinkingInContext)
        o.put("think_harder", thinkHarder)
        o.put("thinking_level", thinkingLevel.coerceIn(0, 2))
        reasoningEffort?.let { o.put("reasoning_effort", it) }
        proThinkingLevel?.let { o.put("pro_thinking_level", it.coerceIn(0, 2)) }
        proReasoningEffort?.let { o.put("pro_reasoning_effort", it) }
        return o
    }

    /**
     * The wire form sent to the engine: the sampling fields only, without
     * `include_thinking` (a UI-level flag, not a server field). Absent
     * fields are omitted, and the engine treats omission as its default.
     */
    fun toSamplingJson(): JSONObject {
        val o = JSONObject()
        temperature?.let { o.put("temperature", it.toDouble()) }
        topK?.let { o.put("top_k", it) }
        topP?.let { o.put("top_p", it.toDouble()) }
        minP?.let { o.put("min_p", it.toDouble()) }
        maxTokens?.let { o.put("max_tokens", it) }
        seed?.let { o.put("seed", it) }
        repeatPenalty?.let { o.put("repeat_penalty", it.toDouble()) }
        frequencyPenalty?.let { o.put("frequency_penalty", it.toDouble()) }
        presencePenalty?.let { o.put("presence_penalty", it.toDouble()) }
        reasoningEffort?.let { o.put("reasoning_effort", it) }
        reasoningBudgetTokens?.let { o.put("reasoning_budget_tokens", it) }
        return o
    }

    /** The settings actually sent to the engine.
     *
     * Pro mode: the wheel pick stands — [thinkingLevel] is the
     * per-reply budget index (an explicitly larger session
     * `maxTokens` is kept) and a stored [reasoningEffort] is
     * sent when the loaded model still declares it.
     *
     * Simple mode ([proMode] false): the switch is
     * authoritative and the stored Pro pick is ignored here
     * (it stays stored for the return to Pro). Standard sends
     * thinking OFF and the engine-default budget; Harder sends
     * thinking ON with at most [THINK_HARDER_MAX_TOKENS] — the
     * number the simple row shows — never a stored Deep
     * 8,192. For a model with its own levels, OFF is its
     * off/none level (else its lowest) and ON is its on/medium
     * level (else a middle one); switch-only templates
     * (enable_thinking, e.g. MiniCPM5) think by default and
     * can spend the whole reply budget inside <think> on a
     * plain "Hi", so Standard must actively send off.
     *
     * The `thinkHarder` flag itself is never sent — the server
     * has no such field. */
    fun forSend(
        modelLevels: List<String> = emptyList(),
        contextTokens: Int = 32768,
        proMode: Boolean,
        promptTokensEstimate: Int = 0,
        // Everyday Help light profile (core AssistantThinking):
        // a reasoning-token cap for this turn only, 0 = off.
        // Null = untouched. The caller already excluded tool
        // turns, attachments and complex prompts; an explicit
        // user raise is re-checked here so it always wins.
        lightReasoningCap: Int? = null,
    ): GenerationSettings {
        val userRaised = if (proMode) {
            thinkingLevel > 0
        } else {
            thinkHarder
        }
        val lightCap = lightReasoningCap?.takeIf { !userRaised }
        val switchOnly = modelLevels == listOf("off", "on")
        val budget = if (proMode) {
            THINKING_LEVEL_BUDGETS[thinkingLevel.coerceIn(0, 2)]
        } else if (thinkHarder) {
            THINK_HARDER_MAX_TOKENS
        } else {
            0
        }
        val effort = if (!proMode) {
            when {
                modelLevels.isEmpty() -> null
                thinkHarder -> when {
                    "on" in modelLevels -> "on"
                    // LFM3 levels are reasoning caps: medium's
                    // cap alone can reach the whole 4,096
                    // reply budget, and the answer room added
                    // below would push the total past what
                    // the simple row shows. Low keeps the
                    // total inside it at every context tier.
                    com.vibelocal.app.core.ThinkingLevels
                        .isLfm3Levels(modelLevels) -> "low"
                    "medium" in modelLevels -> "medium"
                    else -> modelLevels[modelLevels.size / 2]
                }
                else -> when {
                    "off" in modelLevels -> "off"
                    "none" in modelLevels -> "none"
                    else -> modelLevels.first()
                }
            }
        } else {
            // Only send the model's own level when the loaded
            // model still declares it — a level picked for
            // another model must not leak into this one's
            // template. An explicit wheel pick wins; without
            // one, a switch model follows the switch state and
            // a level model gets the same default the wheel
            // displays (medium, else the second level).
            // Sending nothing here was the 2026-12-13 length
            // error: the wheel showed Medium while the model
            // thought at its own uncapped default inside the
            // 1,024-token engine budget and never answered.
            reasoningEffort?.takeIf { it in modelLevels }
                ?: when {
                    switchOnly ->
                        if (thinkingLevel > 0 || thinkHarder) "on" else "off"
                    modelLevels.isEmpty() -> null
                    "medium" in modelLevels -> "medium"
                    else -> modelLevels[minOf(1, modelLevels.lastIndex)]
                }
        }
        // Every named thinking level gets a reasoning cap, not
        // only LFM3's budget-realised set: a named effort alone
        // tells the template how hard to think but nothing
        // stops the thinking at a token count, so a looping
        // small model spends the whole reply budget inside
        // <think> (the 2026-12-13 reaction question: the model
        // understood the 🔥 in its thinking, then hit the
        // length limit before any answer). The cap is the
        // per-context-tier table (the measured LFM3
        // definitions; the 32k table does not fit a 4k
        // window), and the answer room added below keeps at
        // least 1,024 tokens after the cap. "off"/"none"
        // budget to 0 and send no cap.
        val levelBudget = effort?.let {
            com.vibelocal.app.core.ThinkingLevels.budgetFor(it, contextTokens)
        }?.takeIf { it > 0 }
        // Thinking ON for a switch model still needs a cap:
        // uncapped, a 1B reasoner loops in <think> past any
        // max_tokens. Cap reasoning at half the reply budget
        // (level 1: 2048 of 4096; level 2: 4096 of 8192),
        // fitted to the loaded window.
        val switchBudget = if (switchOnly && effort == "on") {
            minOf(maxOf(budget, THINK_HARDER_MAX_TOKENS) / 2,
                maxOf(512, contextTokens - 1536))
        } else {
            null
        }
        // The prompt already occupies part of the window: a
        // reasoning cap sized from the whole context can leave
        // no room to answer when the prompt is a long table /
        // history (2026-12-14 length-limit screenshot). Fit
        // thinking inside what actually remains, keeping at
        // least 512 tokens for the visible answer whenever
        // the window allows it.
        val remaining = if (promptTokensEstimate > 0) {
            contextTokens - promptTokensEstimate - 128
        } else {
            contextTokens
        }
        val reasoningBudget = (levelBudget ?: switchBudget)?.let { cap ->
            minOf(cap, maxOf(0, remaining - 512)).takeIf { it > 0 }
        }
        // Light profile override. Standard alone sent nothing
        // for a model with no declared levels, so it thought
        // at its own default on a plain "Hi" — the light cap
        // always sends an explicit off/low effort plus the
        // token cap, which the engine turns into
        // enable_thinking=false / reasoning_budget_tokens.
        // Answer room below is unchanged, so the reply itself
        // is never shortened, only the thinking before it.
        val lightEffort = when {
            lightCap == null -> effort
            lightCap == 0 -> when {
                "off" in modelLevels -> "off"
                "none" in modelLevels -> "none"
                modelLevels.isEmpty() -> "off"
                else -> modelLevels.first()
            }
            else -> when {
                "low" in modelLevels -> "low"
                switchOnly -> "on"
                modelLevels.isEmpty() -> "low"
                else -> modelLevels.firstOrNull {
                    it != "off" && it != "none"
                } ?: modelLevels.first()
            }
        }
        val lightBudget = when {
            lightCap == null -> reasoningBudget
            lightCap == 0 -> 0
            else -> minOf(lightCap, maxOf(0, remaining - 512))
                .takeIf { it > 0 } ?: 0
        }
        val base = copy(
            reasoningEffort = lightEffort,
            reasoningBudgetTokens = lightBudget,
        )
        // Answer-room floor: with no explicit session budget
        // the reply gets at least 2,048 tokens, not the
        // engine's 1,024 — a model that thinks by default
        // with no declared level to cap or switch off (the
        // unknown-model case) otherwise spends the whole
        // 1,024 thinking and answers nothing. An explicit
        // session maxTokens is the user's own setting and
        // stands unless a thinking cap needs its answer room.
        val floor = if (maxTokens == null) 2048 else 0
        val wanted = maxOf(
            budget,
            floor,
            (lightBudget ?: 0).let { if (it > 0) it + 1024 else 0 },
        )
        // Never ask for more generation than the window can hold
        // beside a minimal prompt; an explicitly larger session
        // maxTokens is the user's own setting and stays.
        val needed = minOf(
            wanted,
            maxOf(256, minOf(contextTokens - 512, remaining)),
        )
        return if (needed > 0) {
            base.copy(maxTokens = minOf(maxOf(maxTokens ?: 0, needed), needed))
        } else {
            base
        }
    }

    companion object {
        /** Generation token budget while "think harder" is on: 4x the
         * engine default of 1024, inside the JNI 1..=8192 range. */
        const val THINK_HARDER_MAX_TOKENS = 4096

        /** Per-reply token budget per advanced thinking level
         * (0 = engine default 1024 stands). 8192 is the JNI cap. */
        val THINKING_LEVEL_BUDGETS = intArrayOf(0, 4096, 8192)

        /**
         * The app's generation defaults: the reference's verified built-in
         * assistant parameters (parity spec §2.2, `useAssistant.ts:61-66`):
         * temperature 0.7, top_p 0.8, top_k 20, repeat_penalty 1.12.
         * Everything else stays null (= the engine's own default).
         * The Vibe Bench probe keeps its own fixed temperature 0.0
         * (deterministic benchmark) and does not use this.
         */
        val DEFAULT = GenerationSettings(
            temperature = 0.7f,
            topK = 20,
            topP = 0.8f,
            repeatPenalty = 1.12f,
        )

        fun fromJson(o: JSONObject?): GenerationSettings {
            if (o == null) return DEFAULT
            return GenerationSettings(
                temperature = if (o.isNull("temperature")) null else o.optDouble("temperature").toFloat().takeIf { !it.isNaN() },
                topK = if (o.isNull("top_k")) null else o.optInt("top_k", -1).takeIf { it >= 0 }?.coerceIn(0, 1000),
                topP = if (o.isNull("top_p")) null else o.optDouble("top_p").toFloat().takeIf { !it.isNaN() },
                minP = if (o.isNull("min_p")) null else o.optDouble("min_p").toFloat().takeIf { !it.isNaN() },
                maxTokens = if (o.isNull("max_tokens")) null else o.optInt("max_tokens", -1).takeIf { it > 0 },
                seed = if (o.isNull("seed")) null else o.optInt("seed"),
                repeatPenalty = if (o.isNull("repeat_penalty")) null else o.optDouble("repeat_penalty").toFloat().takeIf { !it.isNaN() },
                frequencyPenalty = if (o.isNull("frequency_penalty")) null else o.optDouble("frequency_penalty").toFloat().takeIf { !it.isNaN() },
                presencePenalty = if (o.isNull("presence_penalty")) null else o.optDouble("presence_penalty").toFloat().takeIf { !it.isNaN() },
                includeThinkingInContext = o.optBoolean("include_thinking", false),
                thinkHarder = o.optBoolean("think_harder", false),
                thinkingLevel = if (o.has("thinking_level")) {
                    o.optInt("thinking_level", 0).coerceIn(0, 2)
                } else if (o.optBoolean("think_harder", false)) 1 else 0,
                reasoningEffort = o.optString("reasoning_effort")
                    .takeIf { it.isNotBlank() && it != "null" },
                proThinkingLevel = if (o.has("pro_thinking_level")) {
                    o.optInt("pro_thinking_level", 0).coerceIn(0, 2)
                } else {
                    null
                },
                proReasoningEffort = o.optString("pro_reasoning_effort")
                    .takeIf { it.isNotBlank() && it != "null" },
            )
        }

        fun fromJsonString(raw: String?): GenerationSettings {
            if (raw.isNullOrBlank()) return DEFAULT
            return try {
                fromJson(JSONObject(raw))
            } catch (e: Exception) {
                DEFAULT
            }
        }
    }
}
