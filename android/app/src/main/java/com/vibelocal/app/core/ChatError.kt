package com.vibelocal.app.core

/**
 * Cleaning for chat failure causes shown to the user (pure Kotlin,
 * no Android dependency — checked standalone in
 * android/tools/chat-error-test).
 *
 * The engine's raw error is a nested blob: anyhow chain, URL,
 * server stderr tail. Only the server's own message belongs in
 * the chat. Routine server log lines — llama-server's per-slot
 * timing printouts above all — are never an error cause: a
 * length-cut empty reply once surfaced two `slot print_timing`
 * lines as the whole error (user screenshot, 2026-12-13).
 */

/** True when [raw] is the length-limit empty/cut reply shape. */
fun isLengthLimitError(raw: String): Boolean {
    val l = raw.lowercase()
    return l.contains("finish_reason: length") ||
        l.contains("finish_reason:length") ||
        l.contains("hit the length limit") ||
        l.contains("(length)")
}

private val LOG_NOISE_MARKERS = listOf(
    "print_timing",
    "prompt eval time",
    "eval time =",
    "tokens per second",
    "slot update_slots",
    "slot launch_slot_",
    "ms per token",
)

/** One `|`-separated stderr segment that is routine log noise. */
private fun isLogNoiseSegment(segment: String): Boolean {
    val l = segment.lowercase()
    if (LOG_NOISE_MARKERS.any { l.contains(it) }) return true
    // Timestamped server log prefix, e.g. "7.21.492.824 I slot …".
    if (Regex("""^\s*\d+\.\d+\.\d+\.\d+\s+[A-Z]\s""").containsMatchIn(segment)) {
        return true
    }
    // Bare timing fragments split off by "|": "id 0", "task 0".
    return Regex("""^\s*(id|task)\s+\d+\s*$""").containsMatchIn(segment)
}

/**
 * The cleaned real cause from a raw engine error, or "" when
 * nothing user-worthy survives cleaning. URLs and filesystem
 * paths are dropped, log-noise segments are dropped, whitespace
 * collapses, and the result is capped.
 */
fun cleanChatErrorDetail(raw: String): String {
    if (isLengthLimitError(raw)) {
        return "reply hit the length limit"
    }
    val afterPrefix = raw
        .substringAfter("chat request failed", raw)
        .substringAfter(": ", "")
        .ifBlank { raw }
    return afterPrefix
        .split("|")
        .filterNot { isLogNoiseSegment(it) }
        .joinToString(" ")
        .replace(Regex("""https?://\S+"""), "")
        .replace(Regex("""/\S+"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim(':', '(', ')', ' ')
        .take(240)
        .trim()
}
