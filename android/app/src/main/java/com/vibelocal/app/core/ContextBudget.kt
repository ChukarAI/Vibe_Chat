package com.vibelocal.app.core

/**
 * Context-window accounting for the chat ⋯ menu and auto-compress
 * (user, 2026-12-13). Pure Kotlin, no Android dependency, so the
 * standalone check in android/tools/context-budget-test runs the
 * real code.
 *
 * The limit is never "unknown" while a context-length setting
 * exists: the engine's reported `context_tokens` wins when present,
 * otherwise the user's context-length setting (AppPrefs.defaultCtx,
 * default 4096) is the limit the model was loaded with.
 *
 * Usage is the last reply's real prompt tokens when the engine
 * reported them (plus that reply's completion and an estimate of
 * any turns after it); with no reported usage it is estimated from
 * the history text and labelled an estimate in the UI — never
 * presented as a measured number.
 */

/** One turn as the budget sees it (role + visible text + usage). */
data class ContextTurn(
    val role: String,
    val content: String,
    val promptTokens: Long? = null,
    val completionTokens: Long? = null,
)

/** Used tokens + whether any part of the number is an estimate. */
data class ContextUsage(val usedTokens: Long, val estimated: Boolean)

/** Fraction of the limit at which auto-compress runs before a send. */
const val AUTO_COMPRESS_THRESHOLD = 0.80

/**
 * Rough token estimate for [text]: ~4 characters per token for
 * Latin text, denser for non-Latin scripts (Persian/Arabic/CJK
 * tokenise closer to 2 characters per token on the small models
 * this app runs). Deliberately a slight over-estimate so
 * auto-compress errs early rather than overflowing the window.
 */
fun estimateTokens(text: String): Long {
    if (text.isEmpty()) return 0L
    var latin = 0L
    var dense = 0L
    var other = 0L
    for (ch in text) {
        when {
            // Digits and table/code punctuation tokenise much
            // denser than prose: a Vibe Bench markdown table
            // estimated at 4 chars/token under-counted the
            // prompt and the reply hit the length limit with
            // no answer room (2026-12-14).
            ch.isDigit() || ch in "|#*_`[](){}<>=+\\/@%&$~^" -> dense++
            ch.code < 0x250 -> latin++
            else -> other++
        }
    }
    return (latin + 3) / 4 + (dense + 1) / 2 + (other + 1) / 2
}

/** Per-turn estimate including chat-template overhead. */
fun estimateTurnTokens(turn: ContextTurn): Long =
    estimateTokens(turn.content) + 4L

/**
 * [text] cut to fit [maxTokens] estimated tokens, with a plain
 * truncation note when anything was dropped. Tool results are
 * the unbounded input here: sixteen phone-control rounds of
 * 4,000-char screen reads overflow a 4k window many times
 * over, so each result is trimmed to the budget the payload
 * actually has left (see ChatViewModel's tool loop) instead
 * of failing the whole reply with a context error. The head
 * is kept — tool results put their summary line first.
 */
fun trimTextToTokenBudget(text: String, maxTokens: Long): String {
    if (maxTokens <= 0L) return ""
    if (estimateTokens(text) <= maxTokens) return text
    val note = "\n[truncated to fit the context window]"
    val noteTokens = estimateTokens(note)
    if (maxTokens <= noteTokens) {
        // No room for content plus the note; a bare marker is
        // still more honest than a silent empty result.
        return "[truncated]"
    }
    // Longest prefix whose estimate plus the note fits. The
    // estimate is monotonic in prefix length, so binary search.
    var lo = 0
    var hi = text.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (estimateTokens(text.substring(0, mid)) + noteTokens <=
            maxTokens
        ) {
            lo = mid
        } else {
            hi = mid - 1
        }
    }
    return text.substring(0, lo).trimEnd() + note
}

/**
 * The effective context limit: engine-reported first, then the
 * user's context-length setting. Null only when neither exists
 * (the setting always exists in the app, so the menu always has
 * a real limit to show).
 */
fun contextLimitTokens(engineTokens: Int?, settingTokens: Int): Int? =
    engineTokens?.takeIf { it > 0 } ?: settingTokens.takeIf { it > 0 }

/**
 * How full the window is for [turns] (visible history, errors
 * excluded by the caller), given the compressed [summary] that
 * replaces the first [compressedCount] turns in the payload.
 */
fun contextUsage(
    turns: List<ContextTurn>,
    summary: String? = null,
    compressedCount: Int = 0,
): ContextUsage {
    val live = if (summary != null && compressedCount in 1..turns.size) {
        turns.drop(compressedCount)
    } else {
        turns
    }
    val summaryTokens = if (summary != null && compressedCount in 1..turns.size) {
        estimateTokens(summary) + 8L
    } else {
        0L
    }
    // Last reply with real usage: its prompt was the whole window
    // at that turn. Add its completion + estimates of later turns.
    val lastMeasured = live.indexOfLast {
        it.role == ChatRoles.ASSISTANT && (it.promptTokens ?: 0L) > 0L
    }
    if (lastMeasured >= 0) {
        val measured = live[lastMeasured]
        var used = (measured.promptTokens ?: 0L) + (measured.completionTokens ?: 0L)
        var estimated = summaryTokens > 0L
        // The measured prompt already covered the summary when the
        // summary predates it; when compression happened after the
        // measured reply the prompt covered the raw history instead,
        // so counting the summary again only over-estimates a
        // little — safe for the compress trigger.
        used += summaryTokens
        for (i in lastMeasured + 1 until live.size) {
            used += estimateTurnTokens(live[i])
            estimated = true
        }
        return ContextUsage(used, estimated)
    }
    var used = summaryTokens
    for (turn in live) used += estimateTurnTokens(turn)
    return ContextUsage(used, estimated = true)
}

/**
 * Where to split [turns] for compression: the first
 * [CompressionPlan.compressCount] turns (beyond the already
 * compressed [alreadyCompressed]) are summarised, the rest stay
 * verbatim. The kept tail fits roughly [keepFraction] of [limit]
 * and always includes the newest turn; the split never separates
 * a user turn from the assistant reply right after it when that
 * can be avoided. Null when there is nothing worth compressing.
 */
data class CompressionPlan(val compressCount: Int)

fun planCompression(
    turns: List<ContextTurn>,
    limit: Int,
    alreadyCompressed: Int = 0,
    keepFraction: Double = 0.40,
): CompressionPlan? {
    if (limit <= 0 || turns.size < 3) return null
    val start = alreadyCompressed.coerceIn(0, turns.size)
    val keepBudget = (limit * keepFraction).toLong()
    var tailTokens = 0L
    var split = turns.size
    // Walk from the newest turn backwards, keeping turns while
    // they fit the tail budget; the newest turn is always kept.
    for (i in turns.lastIndex downTo start) {
        val cost = estimateTurnTokens(turns[i])
        if (i < turns.lastIndex && tailTokens + cost > keepBudget) break
        tailTokens += cost
        split = i
    }
    // Do not split between a user turn and its reply: if the kept
    // tail starts with an assistant turn whose user turn would be
    // summarised, keep that user turn too when there is room in
    // the history to do so.
    if (split > start && split < turns.size &&
        turns[split].role == ChatRoles.ASSISTANT &&
        turns[split - 1].role == ChatRoles.USER
    ) {
        split -= 1
    }
    if (split <= start) return null
    return CompressionPlan(compressCount = split)
}

/**
 * Honest fallback when summarising fails: how many leading turns
 * (beyond [alreadyCompressed]) to drop from the payload so the
 * estimate fits [targetFraction] of [limit]. The newest turn is
 * never dropped. Returns the new compressed count (the dropped
 * turns are covered by a plain "earlier messages omitted" note,
 * not a fake summary).
 */
fun planTrim(
    turns: List<ContextTurn>,
    limit: Int,
    alreadyCompressed: Int = 0,
    summaryTokens: Long = 0L,
    targetFraction: Double = 0.70,
    targetTokens: Long? = null,
): Int {
    if (limit <= 0) return alreadyCompressed
    val target = targetTokens ?: (limit * targetFraction).toLong()
    var count = alreadyCompressed.coerceIn(0, turns.size)
    fun estimate(): Long =
        summaryTokens + turns.drop(count).sumOf { estimateTurnTokens(it) }
    while (count < turns.lastIndex && estimate() > target) count++
    return count
}
