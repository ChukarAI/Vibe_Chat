import com.vibelocal.app.core.cleanChatErrorDetail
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

    println("chat-error-check: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
