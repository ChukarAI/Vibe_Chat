package com.vibelocal.app.core

import java.net.URLDecoder

/**
 * Pure helpers for the browser connector: HTML to readable
 * text, search-result extraction, and the public-web guard.
 * Kept Android-free so android/tools/web-text-test can check
 * them standalone.
 */

/** True for hosts the browser tool must never fetch: loopback,
 * private LAN literals and mDNS names. The model picks URLs,
 * so it must not reach the user's own network. */
fun isPrivateHost(host: String): Boolean {
    val h = host.lowercase().trim('[', ']')
    if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan")) {
        return true
    }
    if (h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") ||
        h.startsWith("fd")
    ) {
        return true
    }
    val parts = h.split(".")
    if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
        val a = parts[0].toInt()
        val b = parts[1].toInt()
        return a == 10 || a == 127 || a == 0 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }
    return false
}

private val SCRIPT_STYLE = Regex(
    "(?is)<(script|style|noscript|svg|head)[^>]*>.*?</\\1>",
)
private val BLOCK_TAG = Regex(
    "(?i)</(p|div|li|tr|h[1-6]|article|section|br)>|<br[^>]*>",
)
private val ANY_TAG = Regex("<[^>]+>")
private val MANY_BLANKS = Regex("\n{3,}")

fun htmlToText(html: String): String {
    var text = SCRIPT_STYLE.replace(html, " ")
    text = BLOCK_TAG.replace(text, "\n")
    text = ANY_TAG.replace(text, " ")
    text = decodeEntities(text)
    return text.lines()
        .map { it.trim().replace(Regex("[ \\t]{2,}"), " ") }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .let { MANY_BLANKS.replace(it, "\n\n") }
        .trim()
}

fun decodeEntities(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")
    .replace(Regex("&#(\\d+);")) { m ->
        m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: ""
    }

data class WebSearchHit(val title: String, val url: String, val snippet: String)

private val RESULT_LINK = Regex(
    """<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val RESULT_SNIPPET = Regex(
    """<a[^>]+class="result__snippet"[^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)

/** Parse a DuckDuckGo HTML results page (no API key needed). */
fun parseSearchResults(html: String, limit: Int): List<WebSearchHit> {
    val links = RESULT_LINK.findAll(html).toList()
    val snippets = RESULT_SNIPPET.findAll(html).toList()
    return links.take(limit).mapIndexed { i, m ->
        WebSearchHit(
            title = htmlToText(m.groupValues[2]),
            url = unwrapSearchRedirect(decodeEntities(m.groupValues[1])),
            snippet = snippets.getOrNull(i)
                ?.let { htmlToText(it.groupValues[1]) }
                .orEmpty(),
        )
    }.filter { it.title.isNotBlank() && it.url.startsWith("http") }
}

private fun unwrapSearchRedirect(href: String): String {
    val uddg = Regex("[?&]uddg=([^&]+)").find(href)?.groupValues?.get(1)
        ?: return href
    return runCatching {
        URLDecoder.decode(uddg, "UTF-8")
    }.getOrDefault(href)
}
