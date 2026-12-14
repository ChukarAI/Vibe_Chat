import com.vibelocal.app.core.ChatMessage
import com.vibelocal.app.core.ChatRoles
import com.vibelocal.app.core.ReplyReference
import com.vibelocal.app.core.resolveReplyTargetIndex

/**
 * Standalone JVM checks for resolveReplyTargetIndex in
 * core/Models.kt (tap a reply's quote, jump to the original).
 * Run with `run-check.sh`.
 */
private var passed = 0
private var failed = 0

private fun check(name: String, actual: Int?, expected: Int?) {
    if (actual == expected) {
        passed++
    } else {
        failed++
        println("FAIL $name\n  expected: $expected\n  actual:   $actual")
    }
}

private fun user(text: String, at: Long? = null) =
    ChatMessage(role = ChatRoles.USER, content = text, createdAtMs = at)

private fun assistant(text: String, at: Long? = null, model: String? = null) =
    ChatMessage(
        role = ChatRoles.ASSISTANT,
        content = text,
        createdAtMs = at,
        modelName = model,
    )

fun main() {
    // Identity: exact timestamp wins over an identical twin.
    val twins = listOf(
        user("same words", at = 100),
        assistant("ok", at = 200),
        user("same words", at = 300),
        assistant("ok", at = 400),
        user("reply", at = 500),
    )
    check(
        "identity picks the quoted twin",
        resolveReplyTargetIndex(
            twins, 4,
            ReplyReference(ChatRoles.USER, "same words", targetCreatedAtMs = 100, targetIndex = 0),
        ),
        0,
    )
    // Identity survives the original being edited afterwards.
    val edited = listOf(
        user("edited words", at = 100),
        user("reply", at = 500),
    )
    check(
        "identity survives edit",
        resolveReplyTargetIndex(
            edited, 1,
            ReplyReference(ChatRoles.USER, "original words", targetCreatedAtMs = 100, targetIndex = 0),
        ),
        0,
    )
    // Deleted original: recorded identity gone -> null, never a
    // lookalike with the same text.
    check(
        "deleted original returns null",
        resolveReplyTargetIndex(
            twins, 4,
            ReplyReference(ChatRoles.USER, "same words", targetCreatedAtMs = 999, targetIndex = 0),
        ),
        null,
    )
    // Same-millisecond messages: recorded index breaks the tie.
    val sameMs = listOf(
        user("a", at = 100),
        user("b", at = 100),
        user("reply", at = 200),
    )
    check(
        "same millisecond uses recorded index",
        resolveReplyTargetIndex(
            sameMs, 2,
            ReplyReference(ChatRoles.USER, "a", targetCreatedAtMs = 100, targetIndex = 0),
        ),
        0,
    )
    // Old reply, no identity: nearest preceding exact match.
    check(
        "legacy nearest exact match",
        resolveReplyTargetIndex(
            twins, 4,
            ReplyReference(ChatRoles.USER, "same words"),
        ),
        2,
    )
    // Legacy excerpt: containing message, same sender only.
    val excerpt = listOf(
        user("the quick brown fox"),
        assistant("the quick brown fox jumps"),
        user("reply"),
    )
    check(
        "legacy excerpt matches assistant",
        resolveReplyTargetIndex(
            excerpt, 2,
            ReplyReference(ChatRoles.ASSISTANT, "brown fox", isExcerpt = true),
        ),
        1,
    )
    // Legacy assistant quote prefers the recorded model.
    val models = listOf(
        assistant("hello", model = "a.gguf"),
        assistant("hello", model = "b.gguf"),
        user("reply"),
    )
    check(
        "legacy prefers model match",
        resolveReplyTargetIndex(
            models, 2,
            ReplyReference(ChatRoles.ASSISTANT, "hello", modelName = "a.gguf"),
        ),
        0,
    )
    // Reply to a reply: the original's shown text has the quote
    // block stripped, and that is what was quoted.
    val nested = listOf(
        user("first"),
        user("> [In reply to my earlier message:]\n> first\n\nsecond")
            .copy(replyTo = ReplyReference(ChatRoles.USER, "first")),
        user("reply"),
    )
    check(
        "reply to a reply matches shown text",
        resolveReplyTargetIndex(
            nested, 2,
            ReplyReference(ChatRoles.USER, "second"),
        ),
        1,
    )
    // Reply to an error bubble: no timestamp, recorded index only.
    val errorReply = listOf(
        assistant("generation failed").copy(isError = true),
        user("reply"),
    )
    check(
        "reply to error bubble resolves by index",
        resolveReplyTargetIndex(
            errorReply, 1,
            ReplyReference(
                ChatRoles.ASSISTANT, "generation failed", targetIndex = 0,
            ),
        ),
        0,
    )
    // Legacy reply to a reply: ref.text is the original's full
    // stored content, quote block included (the send path's shape).
    check(
        "legacy nested reply matches raw content",
        resolveReplyTargetIndex(
            nested, 2,
            ReplyReference(
                ChatRoles.USER,
                "> [In reply to my earlier message:]\n> first\n\nsecond",
            ),
        ),
        1,
    )
    // Nothing matches / nothing before the reply.
    check(
        "no match returns null",
        resolveReplyTargetIndex(
            twins, 4,
            ReplyReference(ChatRoles.USER, "never said"),
        ),
        null,
    )
    check(
        "first message cannot jump",
        resolveReplyTargetIndex(
            twins, 0,
            ReplyReference(ChatRoles.USER, "same words"),
        ),
        null,
    )
    // A match after the reply is never used.
    check(
        "later match ignored",
        resolveReplyTargetIndex(
            listOf(user("reply"), user("same words")),
            0,
            ReplyReference(ChatRoles.USER, "same words"),
        ),
        null,
    )

    println("reply-jump: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
