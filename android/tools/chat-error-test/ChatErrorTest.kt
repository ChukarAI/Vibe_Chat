import com.vibelocal.app.core.KnownError
import com.vibelocal.app.core.classifyKnownError
import com.vibelocal.app.core.cleanChatErrorDetail
import com.vibelocal.app.core.isContextOverflowError
import com.vibelocal.app.core.isLengthLimitError

var passed = 0
var failed = 0

fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL: $name $extra")
    }
}

fun main() {
    // The exact 2026-12-13 screenshot error shape.
    val screenshot = "llama-server returned an empty reply (finish_reason: length): " +
        "7.21.492.824 I slot print_timing: id 0 | task 0 | prompt eval time = " +
        "20678.21 ms / 713 tokens ( 29.00 ms per token, 34.48 tokens per second) | " +
        "7.21.492.855 I slot print_timing: id 0 | task 0 | eval time = " +
        "415124.10 ms / 1024 tokens"
    check("screenshot is length", isLengthLimitError(screenshot))
    val cleaned = cleanChatErrorDetail(screenshot)
    check("no print_timing", !cleaned.contains("print_timing"), cleaned)
    check("no eval time", !cleaned.contains("eval time"), cleaned)
    check("no timing numbers", !cleaned.contains("415124"), cleaned)
    check("clean length detail", cleaned == "reply hit the length limit", cleaned)

    // New engine message.
    val engineMsg = "reply hit the length limit before any answer text was " +
        "produced (finish_reason: length)"
    check("engine msg is length", isLengthLimitError(engineMsg))

    // Real server error survives, timing tail does not.
    val http = "bitnet-server chat request failed (HTTP 400): chat template " +
        "not supported | 7.21.492.824 I slot print_timing: id 0 | eval time = 12 ms"
    val httpClean = cleanChatErrorDetail(http)
    check("real cause kept", httpClean.contains("chat template not supported"), httpClean)
    check("timing dropped", !httpClean.contains("print_timing"), httpClean)
    check("not length", !isLengthLimitError(http))

    // URLs and paths dropped.
    val withUrl = "chat request failed: connect http://127.0.0.1:20130/v1 failed /data/user/0/x"
    val urlClean = cleanChatErrorDetail(withUrl)
    check("url dropped", !urlClean.contains("127.0.0.1"), urlClean)
    check("path dropped", !urlClean.contains("/data"), urlClean)

    // Pure noise cleans to empty.
    val noise = "chat request failed: 7.21.492.824 I slot print_timing: id 0 | task 0"
    check("pure noise empty", cleanChatErrorDetail(noise).isEmpty(), cleanChatErrorDetail(noise))

    // The exact 2026-12-14 screenshot shape: gpt2's 1024 window
    // overflowed, raw server message + stderr tail in the chat.
    val overflow = "chat request failed: request (1055 tokens) exceeds the " +
        "available context size (1024 tokens), try increasing it: " +
        "0.26.118.009 I slot release: id 0 stop processing: ntokens = 1023, " +
        "truncated = 1 task -1 selected slot by LCP similarity, " +
        "fsim_best = 0.374 (> 0.10)"
    check("screenshot is overflow", isContextOverflowError(overflow))
    check("overflow is not length", !isLengthLimitError(overflow))
    val overflowClean = cleanChatErrorDetail(overflow)
    check("no slot tail", !overflowClean.contains("slot"), overflowClean)
    check("no token counts", !overflowClean.contains("1055"), overflowClean)
    check(
        "clean overflow detail",
        overflowClean == "conversation too long for this model's context window",
        overflowClean,
    )
    check("real cause not overflow", !isContextOverflowError(http))

    // Known-cause classification for localized errors.
    check("mmproj hint", classifyKnownError(
        "image input is not supported - hint: provide the mmproj") ==
        KnownError.IMAGE_UNSUPPORTED)
    check("oom", classifyKnownError("failed to allocate: out of memory") ==
        KnownError.OUT_OF_MEMORY)
    check("timeout", classifyKnownError("request timed out") ==
        KnownError.TIMEOUT)
    check("hf token", classifyKnownError(
        "This model needs a Hugging Face token, or the token was rejected.") ==
        KnownError.DOWNLOAD_TOKEN)
    check("download 404", classifyKnownError(
        "The file moved on Hugging Face (404).") ==
        KnownError.DOWNLOAD_NOT_FOUND)
    check("integrity", classifyKnownError(
        "Downloaded file failed its integrity check and was deleted.") ==
        KnownError.DOWNLOAD_INTEGRITY)
    check("interrupted", classifyKnownError(
        "Download ended early at 10 of 99 bytes") ==
        KnownError.DOWNLOAD_INTERRUPTED)
    check("network", classifyKnownError("Unable to resolve host") ==
        KnownError.NETWORK)
    check("unknown stays unknown", classifyKnownError("chat template not supported") ==
        KnownError.UNKNOWN)
    check("tucy tokenizer missing", classifyKnownError(
        "Tucy needs tokenizer.json beside the .sdt file") ==
        KnownError.TUCY_TOKENIZER_MISSING)
    check("tucy runner exited", classifyKnownError(
        "Tucy runner exited during load (exit 1): tucy chat failed: bad file") ==
        KnownError.TUCY_RUNNER_FAILED)
    check("model corrupt", classifyKnownError(
        "unexpected end of file while reading tensor") ==
        KnownError.MODEL_FILE_CORRUPT)

    println("chat-error-check: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
