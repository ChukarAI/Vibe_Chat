package com.vibelocal.app.core

import java.net.URLDecoder
import java.nio.charset.Charset

/**
 * Pure helpers for the browser connector: HTML to readable
 * text, search-result extraction, and the public-web guard.
 * Kept Android-free so android/tools/web-text-test can check
 * them standalone.
 */

/**
 * True for hosts the browser tool must never fetch. The model
 * picks URLs, so it must not reach the user's own network
 * (SSRF): loopback, private LAN, link-local, CGNAT, multicast
 * and reserved space are all refused, in every literal form a
 * resolver might accept — dotted quad, inet_aton shorthand
 * (`127.1`), a bare integer (`2130706433`), hex/octal parts
 * (`0x7f.1`, `0177.0.0.1`), a trailing dot (`localhost.`),
 * and IPv6 including IPv4-mapped (`::ffff:127.0.0.1`).
 *
 * This is the literal/no-DNS half of the guard. A public name
 * can still RESOLVE to a private address, so the fetcher also
 * resolves every hop and runs each returned address through
 * [isBlockedAddress] before connecting (see DeviceTools).
 * A hostname that merely starts with hex-looking letters
 * (fcbarcelona.com) is a name, not an address, and passes.
 */
fun isPrivateHost(host: String): Boolean {
    var h = host.lowercase().trim()
    if (h.startsWith("[") && h.endsWith("]")) {
        h = h.drop(1).dropLast(1)
    }
    // One trailing dot is the DNS root: localhost. is still
    // localhost, and 127.0.0.1. is still loopback.
    if (h.endsWith(".")) h = h.dropLast(1)
    if (h.isEmpty()) return true
    if (h == "localhost" || h.endsWith(".localhost") ||
        h.endsWith(".local") || h.endsWith(".lan") ||
        h.endsWith(".internal") || h.endsWith(".home.arpa")
    ) {
        return true
    }
    // A percent in a host is either an IPv6 zone id (handled
    // below) or an encoding trick; names never carry one.
    if ('%' in h && ':' !in h) return true
    if (':' in h) {
        val bytes = parseIpv6Literal(h) ?: return true
        return isBlockedAddress(bytes)
    }
    val v4 = parseIpv4Literal(h)
    if (v4 != null) return isBlockedAddress(v4)
    // Numeric-looking but unparseable (overflow, bad shorthand):
    // a resolver might still read it as an address, so refuse
    // rather than hand it to DNS.
    if (looksNumericHost(h)) return true
    // A single label (router, intranet) can only resolve via a
    // local search domain; public pages have a dot.
    if ('.' !in h) return true
    return false
}

/**
 * True when a resolved address (4 or 16 raw bytes, as from
 * InetAddress.getAddress) is not a globally routable public
 * address: private, loopback, link-local, CGNAT, multicast,
 * documentation, benchmarking and reserved ranges, plus the
 * IPv6 forms that embed an IPv4 address (mapped, NAT64,
 * 6to4), judged by the address they embed.
 */
fun isBlockedAddress(bytes: ByteArray): Boolean = when (bytes.size) {
    4 -> isBlockedIpv4(bytes)
    16 -> isBlockedIpv6(bytes)
    else -> true
}

private fun isBlockedIpv4(b: ByteArray): Boolean {
    val a = b[0].toInt() and 0xFF
    val c = b[1].toInt() and 0xFF
    val d = b[2].toInt() and 0xFF
    return when {
        a == 0 -> true // "this host" / software scope
        a == 10 -> true // private
        a == 100 && c in 64..127 -> true // CGNAT shared space
        a == 127 -> true // loopback
        a == 169 && c == 254 -> true // link-local
        a == 172 && c in 16..31 -> true // private
        a == 192 && c == 0 && d == 0 -> true // IETF special registry
        a == 192 && c == 0 && d == 2 -> true // TEST-NET-1
        a == 192 && c == 88 && d == 99 -> true // 6to4 relay (deprecated)
        a == 192 && c == 168 -> true // private
        a == 198 && c in 18..19 -> true // benchmarking
        a == 198 && c == 51 && d == 100 -> true // TEST-NET-2
        a == 203 && c == 0 && d == 113 -> true // TEST-NET-3
        a >= 224 -> true // multicast (224/4) + reserved (240/4, incl. broadcast)
        else -> false
    }
}

private fun isBlockedIpv6(b: ByteArray): Boolean {
    fun u(i: Int) = b[i].toInt() and 0xFF
    val head = (u(0) shl 8) or u(1)
    // IPv4-mapped ::ffff:a.b.c.d and the deprecated
    // IPv4-compatible ::a.b.c.d: judge the embedded address.
    // (:: and ::1 land here too — 0.0.0.0/0.0.0.1 are blocked.)
    if ((0..9).all { u(it) == 0 } &&
        ((u(10) == 0xFF && u(11) == 0xFF) ||
            (u(10) == 0 && u(11) == 0))
    ) {
        return isBlockedIpv4(b.copyOfRange(12, 16))
    }
    // NAT64 well-known prefix 64:ff9b::/96 (and the local-use
    // 64:ff9b:1::/48): the last 32 bits are the real target.
    // A DNS64 network hands these out for public sites, so a
    // public embedded address must pass or every fetch breaks.
    if (head == 0x0064 && u(2) == 0xFF && u(3) == 0x9B) {
        // /96 embeds in the last 32 bits; the local-use /48
        // (64:ff9b:1::) embeds right after the prefix.
        return if (u(4) == 0 && u(5) == 1) {
            isBlockedIpv4(b.copyOfRange(6, 10))
        } else {
            isBlockedIpv4(b.copyOfRange(12, 16))
        }
    }
    // 6to4 2002::/16: bits 16..48 are the relay's IPv4.
    if (head == 0x2002) {
        return isBlockedIpv4(b.copyOfRange(2, 6))
    }
    // Everything outside global unicast 2000::/3 is special:
    // ULA fc00::/7, link-local fe80::/10, multicast ff00::/8,
    // discard 100::/64, site-local (deprecated), and so on.
    if (head and 0xE000 != 0x2000) return true
    // Special ranges inside 2000::/3.
    if (head == 0x2001 && u(2) == 0x0D && u(3) == 0xB8) {
        return true // documentation 2001:db8::/32
    }
    if (head == 0x2001 && u(2) == 0x00) {
        // 2001:0000::/32 Teredo, 2001:0002::/48 benchmarking,
        // 2001:0010::/28 + 2001:0020::/28 ORCHID: none of
        // these is a web server.
        if (u(3) == 0x00 || u(3) == 0x02 ||
            u(3) and 0xF0 == 0x10 || u(3) and 0xF0 == 0x20
        ) {
            return true
        }
    }
    return false
}

/**
 * An IPv4 literal in any inet_aton form, as 4 bytes, or null
 * when [host] is not one. Parts may be decimal, octal (leading
 * 0) or hex (0x); with fewer than 4 parts the last part spans
 * the remaining bytes (`127.1` = 127.0.0.1, a bare integer is
 * the whole address).
 */
private fun parseIpv4Literal(host: String): ByteArray? {
    val parts = host.split(".")
    if (parts.size > 4) return null
    val values = LongArray(parts.size)
    for ((i, part) in parts.withIndex()) {
        values[i] = parseAtonPart(part) ?: return null
    }
    for (i in 0 until parts.size - 1) {
        if (values[i] > 255) return null
    }
    val lastMax = (1L shl (8 * (5 - parts.size))) - 1
    if (values[parts.size - 1] > lastMax) return null
    val bytes = ByteArray(4)
    for (i in 0 until parts.size - 1) {
        bytes[i] = values[i].toByte()
    }
    var rest = values[parts.size - 1]
    for (i in 3 downTo parts.size - 1) {
        bytes[i] = (rest and 0xFF).toByte()
        rest = rest shr 8
    }
    return bytes
}

private fun parseAtonPart(part: String): Long? {
    if (part.isEmpty()) return null
    val (digits, radix) = when {
        part.startsWith("0x") -> part.drop(2) to 16
        part.length > 1 && part.startsWith("0") -> part.drop(1) to 8
        else -> part to 10
    }
    if (digits.isEmpty()) return 0L // the part was exactly "0"
    if (digits.any { it.digitToIntOrNull(radix) == null }) return null
    return digits.toLongOrNull(radix)
}

/** Every label numeric (decimal/hex/octal shaped): a resolver
 * may read it as an address even when our parser refused it. */
private fun looksNumericHost(host: String): Boolean =
    host.split(".").all { part ->
        part.isNotEmpty() && (
            part.all { it.isDigit() } ||
                (part.startsWith("0x") && part.length > 2 &&
                    part.drop(2).all {
                        it.digitToIntOrNull(16) != null
                    })
            )
    }

/**
 * An IPv6 literal (zone id allowed, dropped) as 16 bytes, or
 * null when malformed. The embedded tail may be dotted quad.
 */
private fun parseIpv6Literal(host: String): ByteArray? {
    var h = host.substringBefore('%')
    // An embedded dotted tail (::ffff:127.0.0.1) becomes two
    // hex groups so the group walk below stays uniform.
    val lastColon = h.lastIndexOf(':')
    if (lastColon >= 0 && '.' in h.substring(lastColon)) {
        val tail = parseIpv4Literal(h.substring(lastColon + 1))
            ?: return null
        val hi = ((tail[0].toInt() and 0xFF) shl 8) or
            (tail[1].toInt() and 0xFF)
        val lo = ((tail[2].toInt() and 0xFF) shl 8) or
            (tail[3].toInt() and 0xFF)
        h = h.substring(0, lastColon + 1) +
            hi.toString(16) + ":" + lo.toString(16)
    }
    val halves = h.split("::")
    if (halves.size > 2) return null
    fun groups(text: String): List<Int>? {
        if (text.isEmpty()) return emptyList()
        return text.split(":").map { group ->
            if (group.isEmpty() || group.length > 4) return null
            group.toIntOrNull(16) ?: return null
        }
    }
    val left = groups(halves[0]) ?: return null
    val right = if (halves.size == 2) {
        groups(halves[1]) ?: return null
    } else {
        emptyList()
    }
    val all = when {
        halves.size == 1 -> left.takeIf { it.size == 8 }
        left.size + right.size < 8 ->
            left + List(8 - left.size - right.size) { 0 } + right
        else -> null
    } ?: return null
    val bytes = ByteArray(16)
    for ((i, group) in all.withIndex()) {
        bytes[i * 2] = (group shr 8).toByte()
        bytes[i * 2 + 1] = group.toByte()
    }
    return bytes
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

private val NAMED_ENTITIES = mapOf(
    "nbsp" to " ",
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "hellip" to "…",
    "mdash" to "—",
    "ndash" to "–",
    "lsquo" to "‘",
    "rsquo" to "’",
    "ldquo" to "“",
    "rdquo" to "”",
)

private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);")

/**
 * Single pass, so `&amp;lt;` decodes to the literal text
 * `&lt;` the page meant, not to `<`. Numeric references are
 * code points (hex included), not truncated chars.
 */
fun decodeEntities(s: String): String =
    ENTITY.replace(s) { m ->
        val body = m.groupValues[1]
        when {
            body.startsWith("#x", ignoreCase = true) ->
                body.drop(2).toIntOrNull(16)
                    ?.let { codePointText(it) } ?: m.value
            body.startsWith("#") ->
                body.drop(1).toIntOrNull()
                    ?.let { codePointText(it) } ?: m.value
            else -> NAMED_ENTITIES[body] ?: m.value
        }
    }

private fun codePointText(codePoint: Int): String? =
    if (codePoint in 1..0x10FFFF &&
        codePoint !in 0xD800..0xDFFF
    ) {
        String(Character.toChars(codePoint))
    } else {
        null
    }

private val CHARSET_PARAM = Regex(
    """charset\s*=\s*["']?([A-Za-z0-9._-]+)""",
    RegexOption.IGNORE_CASE,
)

/**
 * Decode a fetched page body. The charset comes from the
 * Content-Type header (Content-Encoding is gzip/br, not a
 * charset — reading it as one silently fell back to UTF-8
 * and mangled e.g. windows-1256 pages), then a BOM, then a
 * `<meta charset>` in the first kilobyte, then UTF-8.
 */
fun decodeWebBytes(bytes: ByteArray, contentType: String?): String {
    val named = contentType
        ?.let { CHARSET_PARAM.find(it)?.groupValues?.get(1) }
        ?: sniffMetaCharset(bytes)
    val charset = named
        ?.let { runCatching { Charset.forName(it) }.getOrNull() }
        ?: Charsets.UTF_8
    // A BOM names its encoding outright; strip it so it does
    // not ride into the text as a stray character.
    val bom = when {
        bytes.startsWith(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())) ->
            3 to Charsets.UTF_8
        bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xFE.toByte())) ->
            2 to Charsets.UTF_16LE
        bytes.startsWith(byteArrayOf(0xFE.toByte(), 0xFF.toByte())) ->
            2 to Charsets.UTF_16BE
        else -> null
    }
    return if (bom != null && named == null) {
        String(bytes, bom.first, bytes.size - bom.first, bom.second)
    } else {
        String(bytes, charset)
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size &&
        prefix.indices.all { this[it] == prefix[it] }

private fun sniffMetaCharset(bytes: ByteArray): String? {
    // The meta tag is ASCII in every encoding worth sniffing,
    // so a Latin-1 view of the head is enough to find it.
    val head = String(
        bytes,
        0,
        minOf(bytes.size, 1024),
        Charsets.ISO_8859_1,
    )
    return CHARSET_PARAM.find(head)?.groupValues?.get(1)
}

data class WebSearchHit(val title: String, val url: String, val snippet: String)

/**
 * DuckDuckGo no-JS search endpoints, in fallback order.
 * The first two are the dedicated html/lite hosts; the
 * last two are the same editions on the main host. A DNS
 * failure (or block page) on one host must not end the
 * search before the others have been tried: on some
 * networks html.duckduckgo.com does not resolve while
 * duckduckgo.com does. [encodedQuery] is already
 * URL-encoded by the caller.
 */
fun duckDuckGoSearchUrls(encodedQuery: String): List<String> = listOf(
    "https://html.duckduckgo.com/html/?q=$encodedQuery",
    "https://lite.duckduckgo.com/lite/?q=$encodedQuery",
    "https://duckduckgo.com/html/?q=$encodedQuery",
    "https://duckduckgo.com/lite/?q=$encodedQuery",
)

private val RESULT_LINK = Regex(
    """<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val RESULT_SNIPPET = Regex(
    """<a[^>]+class="result__snippet"[^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)
// lite.duckduckgo.com shape: the fallback endpoint when the
// html endpoint answers a block/captcha page with no results.
private val LITE_LINK = Regex(
    """<a[^>]+class=['"]result-link['"][^>]+href=['"]([^'"]+)['"][^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val LITE_SNIPPET = Regex(
    """<td[^>]+class=['"]result-snippet['"][^>]*>(.*?)</td>""",
    RegexOption.DOT_MATCHES_ALL,
)

/**
 * Parse a DuckDuckGo HTML results page (no API key needed).
 * Each snippet is taken from its own result's stretch of the
 * page — pairing links and snippets by index across the
 * whole document shifted every snippet after a result that
 * had none onto the wrong title.
 */
fun parseSearchResults(html: String, limit: Int): List<WebSearchHit> {
    val lite = LITE_LINK.findAll(html).toList()
    if (lite.isNotEmpty()) {
        return lite.mapIndexed { i, m ->
            val segmentEnd = lite.getOrNull(i + 1)?.range?.first
                ?: html.length
            val segment = html.substring(m.range.last + 1, segmentEnd)
            WebSearchHit(
                title = htmlToText(m.groupValues[2]),
                url = unwrapSearchRedirect(
                    decodeEntities(m.groupValues[1]),
                ),
                snippet = LITE_SNIPPET.find(segment)
                    ?.let { htmlToText(it.groupValues[1]) }
                    .orEmpty(),
            )
        }.filter { it.title.isNotBlank() && it.url.startsWith("http") }
            .take(limit)
    }
    val links = RESULT_LINK.findAll(html).toList()
    return links.mapIndexed { i, m ->
        val segmentEnd = links.getOrNull(i + 1)?.range?.first
            ?: html.length
        val segment = html.substring(m.range.last + 1, segmentEnd)
        WebSearchHit(
            title = htmlToText(m.groupValues[2]),
            url = unwrapSearchRedirect(decodeEntities(m.groupValues[1])),
            snippet = RESULT_SNIPPET.find(segment)
                ?.let { htmlToText(it.groupValues[1]) }
                .orEmpty(),
        )
    }.filter { it.title.isNotBlank() && it.url.startsWith("http") }
        .take(limit)
}

private fun unwrapSearchRedirect(href: String): String {
    val uddg = Regex("[?&]uddg=([^&]+)").find(href)?.groupValues?.get(1)
        ?: return href
    return runCatching {
        URLDecoder.decode(uddg, "UTF-8")
    }.getOrDefault(href)
}
