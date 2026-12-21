package com.vibelocal.app.data

/**
 * Magnet URI parsing for torrent download plans.
 *
 * Only the `xt=urn:btih:` parameter matters here: it carries the
 * torrent infohash, either 40 hex characters or the older 32
 * character base32 form. Everything else in the URI (display name,
 * trackers, …) is passed through untouched for the Rust
 * downloader, which does the actual peer work.
 *
 * [normalized] rewrites the infohash to lowercase hex, so the
 * saved plan and the JNI spec always carry the one form the Rust
 * side accepts (`magnet:?xt=urn:btih:<40hex>`), whatever form the
 * user pasted.
 */
object MagnetUri {

    private val INFOHASH_HEX = Regex("[0-9a-f]{40}")
    private val INFOHASH_BASE32 = Regex("[a-z2-7]{32}")
    private const val BASE32_ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

    /** The infohash of [uri] as 40 lowercase hex chars, or null when invalid. */
    fun infoHashHex(uri: String): String? {
        val xt = xtValue(uri) ?: return null
        val value = xt.lowercase()
        return when {
            INFOHASH_HEX.matches(value) -> value
            INFOHASH_BASE32.matches(value) -> base32ToHex(value)
            else -> null
        }
    }

    /**
     * [uri] with its `xt` infohash rewritten to lowercase hex, or
     * null when [uri] is not a magnet URI with a valid infohash.
     * Other parameters keep their exact original text and order.
     */
    fun normalized(uri: String): String? {
        val hex = infoHashHex(uri) ?: return null
        val query = uri.substringAfter('?', "")
        val params = query.split('&').map { param ->
            if (isBtihXt(param)) "xt=urn:btih:$hex" else param
        }
        return "magnet:?" + params.joinToString("&")
    }

    /** The raw infohash text of the first `xt=urn:btih:` parameter, if any. */
    private fun xtValue(uri: String): String? {
        if (!uri.startsWith("magnet:?", ignoreCase = true)) return null
        val query = uri.substringAfter('?', "")
        for (param in query.split('&')) {
            if (isBtihXt(param)) {
                return param.substringAfter('=')
                    .replace("%3A", ":", ignoreCase = true)
                    .substringAfterLast(':')
            }
        }
        return null
    }

    private fun isBtihXt(param: String): Boolean {
        val eq = param.indexOf('=')
        if (eq <= 0) return false
        if (!param.substring(0, eq).equals("xt", ignoreCase = true)) return false
        val value = param.substring(eq + 1)
            .replace("%3A", ":", ignoreCase = true)
        return value.startsWith("urn:btih:", ignoreCase = true)
    }

    /** 32 base32 chars are exactly 160 bits: 20 bytes, no padding. */
    private fun base32ToHex(value: String): String {
        val out = StringBuilder(40)
        var buffer = 0
        var bits = 0
        for (c in value) {
            buffer = (buffer shl 5) or BASE32_ALPHABET.indexOf(c)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                val byte = (buffer shr bits) and 0xFF
                out.append(byte.toString(16).padStart(2, '0'))
            }
        }
        return out.toString()
    }
}
