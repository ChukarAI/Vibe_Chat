package com.vibelocal.app.core

/**
 * One-line preview of a finished reply for the background
 * notification (user, 2026-12-21). Pure Kotlin, no Android
 * dependency, so the cleaning rules are unit-testable.
 *
 * Markdown machinery is stripped, not rendered: heading and
 * quote markers, emphasis/code ticks and link syntax would
 * read as noise in a notification shade. Whitespace collapses
 * to single spaces and the result is capped, so a long reply
 * never becomes a wall of text. Null when nothing readable
 * remains (the caller falls back to a generic line).
 */
fun replyPreview(reply: String, maxChars: Int = 160): String? {
    val cleaned = reply
        .lineSequence()
        .map { line ->
            line.trim()
                .trimStart('#', '>', '-', '*', '+', ' ')
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .replace(Regex("""\[([^\]]+)\]\([^)]*\)"""), "$1")
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (cleaned.isEmpty()) return null
    if (cleaned.length <= maxChars) return cleaned
    val cut = cleaned.take(maxChars)
    val lastSpace = cut.lastIndexOf(' ')
    val head = if (lastSpace > maxChars / 2) cut.take(lastSpace) else cut
    return head.trimEnd() + "…"
}
