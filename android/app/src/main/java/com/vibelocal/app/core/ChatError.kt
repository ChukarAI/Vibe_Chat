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

/**
 * True when [raw] is a context-overflow rejection: the prompt
 * itself did not fit the loaded window (llama-server: "request
 * (1055 tokens) exceeds the available context size (1024
 * tokens), try increasing it", plus a stderr tail — user
 * screenshot 2026-12-14, gpt2's 1024 window). The raw text and
 * its log tail never belong in the chat.
 */
fun isContextOverflowError(raw: String): Boolean {
    val l = raw.lowercase()
    return (l.contains("context") && l.contains("exceed")) ||
        l.contains("maximum context length") ||
        l.contains("prompt is too long")
}

/**
 * Known failure causes, classified from the raw (English)
 * engine/server/download error so the UI can show the cause
 * in the selected app language (user, 2026-12-26: Hindi UI,
 * English Omni mmproj error). Unknown causes show only the
 * localized base line; the raw text stays in logcat.
 */
enum class KnownError {
    TIMEOUT,
    IMAGE_UNSUPPORTED,
    CONTEXT_OVERFLOW,
    LENGTH_LIMIT,
    OUT_OF_MEMORY,
    MODEL_FILE_MISSING,
    NETWORK,
    SERVER_UNAVAILABLE,
    DOWNLOAD_TOKEN,
    DOWNLOAD_NOT_FOUND,
    DOWNLOAD_INTEGRITY,
    DOWNLOAD_INTERRUPTED,
    TUCY_TOKENIZER_MISSING,
    TUCY_RUNNER_FAILED,
    MODEL_FILE_CORRUPT,
    UNKNOWN,
}

fun classifyKnownError(raw: String): KnownError {
    val l = raw.lowercase()
    return when {
        l.contains("image input is not supported") ||
            (l.contains("mmproj") &&
                (l.contains("not supported") || l.contains("missing") ||
                    l.contains("provide") || l.contains("no mmproj"))) ->
            KnownError.IMAGE_UNSUPPORTED
        isContextOverflowError(raw) -> KnownError.CONTEXT_OVERFLOW
        isLengthLimitError(raw) -> KnownError.LENGTH_LIMIT
        l.contains("timed out") || l.contains("timeout") ->
            KnownError.TIMEOUT
        l.contains("out of memory") || l.contains("oom") ||
            l.contains("cannot allocate") || l.contains("bad_alloc") ||
            l.contains("insufficient memory") || l.contains("not enough memory") ->
            KnownError.OUT_OF_MEMORY
        l.contains("integrity check") || l.contains("hash mismatch") ||
            l.contains("checksum") ->
            KnownError.DOWNLOAD_INTEGRITY
        l.contains("hugging face token") || l.contains("http 401") ||
            l.contains("http 403") || l.contains("401") && l.contains("token") ->
            KnownError.DOWNLOAD_TOKEN
        l.contains("moved on hugging face") || l.contains("http 404") ||
            (l.contains("404") && l.contains("download")) ->
            KnownError.DOWNLOAD_NOT_FOUND
        l.contains("download ended early") ||
            l.contains("download interrupted") ||
            l.contains("partial file kept") ||
            l.contains("too many redirects") ||
            l.contains("content-range") ->
            KnownError.DOWNLOAD_INTERRUPTED
        // Tucy .sdt load shapes (2026-12-31: a lone .sdt file
        // failed with only "unknown cause" because none of
        // these matched a known cause).
        l.contains("tokenizer") &&
            (l.contains("not found") || l.contains("missing") ||
                l.contains("needs")) ->
            KnownError.TUCY_TOKENIZER_MISSING
        l.contains("tucy") &&
            (l.contains("not packaged") ||
                l.contains("exited during load") ||
                l.contains("ended mid-reply") ||
                l.contains("not running") ||
                l.contains("chat failed") ||
                l.contains("reported an error")) ->
            KnownError.TUCY_RUNNER_FAILED
        l.contains("truncated") || l.contains("unexpected end") ||
            l.contains("invalid magic") || l.contains("bad magic") ||
            l.contains("corrupt") ->
            KnownError.MODEL_FILE_CORRUPT
        l.contains("no such file") || l.contains("file not found") ||
            l.contains("model file") && l.contains("missing") ||
            l.contains("failed to open") && l.contains("gguf") ->
            KnownError.MODEL_FILE_MISSING
        l.contains("connection refused") || l.contains("server stopped") ||
            l.contains("server is not running") || l.contains("broken pipe") ||
            l.contains("connection reset") ->
            KnownError.SERVER_UNAVAILABLE
        l.contains("network") || l.contains("unable to resolve host") ||
            l.contains("no internet") || l.contains("connection failed") ||
            l.contains("connectexception") || l.contains("unknownhost") ->
            KnownError.NETWORK
        else -> KnownError.UNKNOWN
    }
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
    if (isContextOverflowError(raw)) {
        return "conversation too long for this model's context window"
    }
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
