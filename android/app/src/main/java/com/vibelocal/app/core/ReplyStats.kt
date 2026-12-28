package com.vibelocal.app.core

/**
 * Pure reply-statistics aggregation (no Android dependency, so
 * `android/tools/reply-stats-test/` can check it on the JVM).
 */

/**
 * The decode rate of several generation rounds combined (the
 * tool-calling loop): total generated tokens over total decode
 * time. Each part is (rate tok/s, generated tokens — visible
 * plus thinking). A round's decode time is tokens / rate, so
 * the combined rate is the token-weighted harmonic mean, NOT
 * the arithmetic one: 10 tokens at 10 tok/s plus 10 at 1 tok/s
 * took 11 s for 20 tokens (1.8 tok/s), where the arithmetic
 * weighted mean claims 5.5. Parts with no usable rate or token
 * count are dropped; null when nothing usable remains.
 */
fun aggregateDecodeTokensPerSec(parts: List<Pair<Double, Long>>): Double? {
    var totalTokens = 0L
    var totalSecs = 0.0
    for ((rate, tokens) in parts) {
        if (rate > 0.0 && rate.isFinite() && tokens > 0L) {
            totalTokens += tokens
            totalSecs += tokens / rate
        }
    }
    return if (totalTokens > 0L && totalSecs > 0.0) {
        totalTokens / totalSecs
    } else {
        null
    }
}

/** Chat decode window at/above this many seconds is recorded
 * as sustained; shorter is a burst. This is a chat-metadata
 * label, not the 60 s Auto-tune sustained benchmark: it stops
 * a 3 s burst rate being compared with a 40 s throttled run as
 * if both measured the same thing. The exact decode seconds
 * are recorded beside it either way. */
const val SUSTAINED_DECODE_SECS: Double = 30.0

fun isSustainedDecode(decodeSecs: Double?): Boolean =
    decodeSecs != null && decodeSecs.isFinite() &&
        decodeSecs >= SUSTAINED_DECODE_SECS

/** Rate from its recorded basis, so displayed tok/s always
 * equals decode tokens / decode seconds. */
fun decodeTokensPerSec(decodeTokens: Long?, decodeSecs: Double?): Double? =
    if (decodeTokens != null && decodeTokens > 0L &&
        decodeSecs != null && decodeSecs.isFinite() && decodeSecs > 0.0
    ) {
        decodeTokens / decodeSecs
    } else {
        null
    }
