import com.vibelocal.app.core.AI_REACTION_INVITE
import com.vibelocal.app.core.PipoAnimation
import com.vibelocal.app.core.isOneShot
import com.vibelocal.app.core.oneShotDurationMs
import com.vibelocal.app.core.pipoAnimationForReaction
import com.vibelocal.app.core.shouldInvitePipoMarker
import com.vibelocal.app.core.aiReactionInvite
import com.vibelocal.app.core.QUICK_REACTIONS
import com.vibelocal.app.core.MEANING_GLOSS
import com.vibelocal.app.core.ReactionUsage
import com.vibelocal.app.core.decodeManualOrder
import com.vibelocal.app.core.decodeReactionUsage
import com.vibelocal.app.core.HEART_COLOUR_THEME
import com.vibelocal.app.core.displayReaction
import com.vibelocal.app.core.resolveHeartColour
import com.vibelocal.app.core.encodeManualOrder
import com.vibelocal.app.core.encodeReactionUsage
import com.vibelocal.app.core.normalizeReaction
import com.vibelocal.app.core.orderQuickReactions
import com.vibelocal.app.core.parseAiReactionMarker
import com.vibelocal.app.core.stripStreamingReactionMarker
import com.vibelocal.app.core.streamingReactionMarker
import com.vibelocal.app.core.parseReactionEmoji
import com.vibelocal.app.core.ReactionTurn
import com.vibelocal.app.core.assembleReactionTurns
import com.vibelocal.app.core.reactionNote

/**
 * Standalone JVM checks for core/Reactions.kt (pure Kotlin, no
 * Android dependency). Run with `run-check.sh` — it copies the real
 * Reactions.kt from the repo, compiles both files with kotlinc, and
 * runs this main. Exit code 0 = all pass.
 *
 * These are the rules the round stands on: the exact note format
 * (including the corrected ❤️ gloss — like / agreement /
 * appreciation, NEVER love), the fail-closed marker parser, variant
 * normalisation, and quick-row ordering. Plus the 2026-12-11
 * sparing rules: the invite says react only rarely (most replies
 * none, reacting to every message is wrong). The note teaches the
 * reaction's meaning and its weight: a reaction is a weak signal,
 * the user's own words carry more weight, and the model may refer
 * to it only very lightly, now and then (the corrected rule,
 * 2026-12-11 — the earlier "never comment" wording was too
 * strict, and is asserted gone below).
 */
private var passed = 0
private var failed = 0

private fun check(name: String, actual: Any?, expected: Any?) {
    if (actual == expected) {
        passed++
    } else {
        failed++
        println("FAIL $name\n  expected: $expected\n  actual:   $actual")
    }
}

fun main() {
    // The meaning-and-weight suffix every note carries (see
    // reactionNote): the model must read what the reaction meant,
    // treat it as a weak signal, and may refer to it only very
    // lightly, now and then — the user's corrected rule, 2026-12-11.
    val noteSuffix = ". Read it as a soft hint about how the user felt: a negative reaction " +
        "means they disagreed or did not like it, a positive one means they liked or " +
        "agreed. It is a weak signal — the user's own words always carry more weight " +
        "than a reaction — and you may refer to it only very lightly, now and then. " +
        "If the user asks about their reactions, answer directly and name the emoji they used."

    // --- 1. The note format, quoted exactly ---
    check(
        "note heart",
        reactionNote("❤️", "Hello there"),
        "User reacted ❤️ (like / agreement / appreciation) to your message: 'Hello there'$noteSuffix",
    )
    check(
        "note thumbs",
        reactionNote("👍", "Yes, do it"),
        "User reacted 👍 (agreement / approval) to your message: 'Yes, do it'$noteSuffix",
    )
    check(
        "note funny",
        reactionNote("😂", "joke"),
        "User reacted 😂 (found it funny) to your message: 'joke'$noteSuffix",
    )
    check(
        "note surprised",
        reactionNote("😮", "wow"),
        "User reacted 😮 (surprised) to your message: 'wow'$noteSuffix",
    )
    check(
        "note sad",
        reactionNote("😢", "sorry"),
        "User reacted 😢 (sad / sympathetic) to your message: 'sorry'$noteSuffix",
    )
    check(
        "note thanks",
        reactionNote("🙏", "please help"),
        "User reacted 🙏 (thanks / please) to your message: 'please help'$noteSuffix",
    )
    check(
        "note fire",
        reactionNote("🔥", "great work"),
        "User reacted 🔥 (awesome / impressive) to your message: 'great work'$noteSuffix",
    )
    // The corrected gloss: ❤️ is never "love".
    check("heart gloss has no love", MEANING_GLOSS["❤️"]!!.contains("love"), false)
    check("heart gloss", MEANING_GLOSS["❤️"], "like / agreement / appreciation")
    check("quick set", QUICK_REACTIONS, listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🔥"))

    // --- 1b. The note teaches the meaning and the weight ---
    // The model must READ the reaction — a negative one means the
    // user disagreed / did not like it — treat it as a WEAK signal
    // (the user's own words always carry more weight than a
    // reaction), and may refer to it only very lightly, now and
    // then. The earlier "never comment" wording is gone: it is
    // asserted absent, not just unasserted (the user's corrected
    // rule, 2026-12-11).
    val sampleNote = reactionNote("❤️", "Hello there")
    check("note reads meaning", sampleNote.contains("disagreed or did not like it"), true)
    check("note says weak signal", sampleNote.contains("weak signal"), true)
    check(
        "note words carry more weight",
        sampleNote.contains("user's own words always carry more weight"),
        true,
    )
    check(
        "note allows light reference",
        sampleNote.contains("only very lightly, now and then"),
        true,
    )
    check("note has no never-comment ban", sampleNote.contains("never comment"), false)
    check(
        "note has no do-not-comment ban",
        sampleNote.contains("do not comment on the reaction"),
        false,
    )
    check(
        "note has no only-if-asked rule",
        sampleNote.contains("only refer to it if the user asks about it"),
        false,
    )

    // --- 2. Truncation (200 chars + "…") ---
    val long = "x".repeat(250)
    val note = reactionNote("👍", long)
    check("note truncates", note.contains("'" + "x".repeat(200) + "…'"), true)
    check("note ends with suffix", note.endsWith(noteSuffix), true)
    check("note short kept whole", reactionNote("👍", "short").contains("'short'"), true)

    // --- 3. Extra emoji: raw character, no gloss, no promise ---
    check(
        "note extra",
        reactionNote("😀", "hi"),
        "User reacted 😀 to your message: 'hi'$noteSuffix",
    )
    check("note extra has no gloss parens", reactionNote("😀", "hi").contains("("), false)

    // --- 4. Marker parser: the happy path ---
    check(
        "marker trailing",
        parseAiReactionMarker("That makes sense [react:❤️]"),
        "That makes sense" to "❤️",
    )
    check(
        "marker trailing whitespace",
        parseAiReactionMarker("Done [react:🔥]  \n"),
        "Done" to "🔥",
    )
    check(
        "marker heart without VS16",
        parseAiReactionMarker("Love it [react:❤]"),
        "Love it" to "❤️",
    )
    check(
        "marker last of two",
        parseAiReactionMarker("Hi [react:👍] [react:❤️]"),
        "Hi" to "❤️",
    )
    // On-device LFM3 spelling (2026-12-14): emoji outside the
    // quick seven and a space before the closing bracket.
    check(
        "marker screenshot variant",
        parseAiReactionMarker("How are things going with you? 😊\n[react:😊 ]"),
        "How are things going with you? 😊" to "😊",
    )
    check(
        "marker spacing and case",
        parseAiReactionMarker("Nice [ React : 🔥 ]"),
        "Nice" to "🔥",
    )
    check(
        "marker reaction equals",
        parseAiReactionMarker("Nice [reaction=👍]"),
        "Nice" to "👍",
    )
    check(
        "marker no separator",
        parseAiReactionMarker("Nice [react 😂]"),
        "Nice" to "😂",
    )
    check(
        "marker parentheses",
        parseAiReactionMarker("Nice (react:🙏)"),
        "Nice" to "🙏",
    )
    check(
        "marker double brackets",
        parseAiReactionMarker("Nice [[react:😮]]"),
        "Nice" to "😮",
    )
    check(
        "marker markdown wrapper",
        parseAiReactionMarker("Nice **[react:🔥]**"),
        "Nice" to "🔥",
    )
    check(
        "marker code wrapper",
        parseAiReactionMarker("Nice `[react:🔥]`"),
        "Nice" to "🔥",
    )
    check(
        "marker unbracketed",
        parseAiReactionMarker("Nice\nreact:😊"),
        "Nice" to "😊",
    )
    check(
        "marker full width",
        parseAiReactionMarker("Nice 【react：😊】"),
        "Nice" to "😊",
    )
    check(
        "marker punctuation after",
        parseAiReactionMarker("Nice [react:🔥]."),
        "Nice" to "🔥",
    )
    check(
        "marker tone variant normalised",
        parseAiReactionMarker("Nice [react:👍🏽 ]"),
        "Nice" to "👍",
    )
    check(
        "marker heart colour normalised",
        parseAiReactionMarker("Nice [react:💛]"),
        "Nice" to "❤️",
    )
    check(
        "marker other emoji applied",
        parseAiReactionMarker("Nice [react:💩]"),
        "Nice" to "💩",
    )
    // Same-class variants the loose unbracketed form mangled
    // (audit 2026-12-14): it matched inside these wrappers and
    // left a stray "*[" / "_[" / "~~[" in the bubble.
    check(
        "marker italic wrapper",
        parseAiReactionMarker("Nice *[react:😊]*"),
        "Nice" to "😊",
    )
    check(
        "marker underscore wrapper",
        parseAiReactionMarker("Nice _[react:😊]_"),
        "Nice" to "😊",
    )
    check(
        "marker strikethrough wrapper",
        parseAiReactionMarker("Nice ~~[react:😊]~~"),
        "Nice" to "😊",
    )
    check(
        "marker curly quote wrapper",
        parseAiReactionMarker("Nice “[react:😊]”"),
        "Nice" to "😊",
    )
    check(
        "marker blockquote",
        parseAiReactionMarker("Nice\n> [react:😊]"),
        "Nice" to "😊",
    )
    check(
        "marker zero width after",
        parseAiReactionMarker("Nice [react:😊]\u200B"),
        "Nice" to "😊",
    )
    check(
        "marker ellipsis after",
        parseAiReactionMarker("Nice [react:😊]..."),
        "Nice" to "😊",
    )
    check(
        "marker two spaced emoji",
        parseAiReactionMarker("Nice [react:😊 👍]"),
        "Nice" to "😊",
    )
    check(
        "marker closing bracket truncated",
        parseAiReactionMarker("Nice [react:😊"),
        "Nice" to "😊",
    )
    check(
        "marker quote before kept",
        parseAiReactionMarker("He said \"hi\" [react:😊]"),
        "He said \"hi\"" to "😊",
    )

    // --- 5. Marker parser: fail-closed ---
    val mid = "Hello [react:❤️] world"
    check("marker mid-text untouched", parseAiReactionMarker(mid), mid to null)
    val empty = "Hi [react:]"
    check("marker empty untouched", parseAiReactionMarker(empty), empty to null)
    val word = "Hi [react:love]"
    check("marker word untouched", parseAiReactionMarker(word), word to null)
    val only = "[react:❤️]"
    check("marker-only reply untouched", parseAiReactionMarker(only), only to null)
    val plain = "Just a normal reply."
    check("marker plain untouched", parseAiReactionMarker(plain), plain to null)
    val after = "[react:❤️] trailing text"
    check("marker leading untouched", parseAiReactionMarker(after), after to null)
    val bracket = "Array[0] is first"
    check("marker brackets untouched", parseAiReactionMarker(bracket), bracket to null)
    // Real sentences are not machinery: the unbracketed form
    // only counts on its own line (audit 2026-12-14).
    val sentence = "That was my reaction: 😮"
    check("marker reaction sentence untouched", parseAiReactionMarker(sentence), sentence to null)
    val reactSentence = "Here's how I'd react: 😂"
    check("marker react sentence untouched", parseAiReactionMarker(reactSentence), reactSentence to null)
    val overreact = "Don't overreact:😊"
    check("marker overreact untouched", parseAiReactionMarker(overreact), overreact to null)
    val emojiAfter = "Nice [react:😊] 😊"
    check("marker emoji after untouched", parseAiReactionMarker(emojiAfter), emojiAfter to null)

    // --- 5b. Literalised "no marker" tokens (2026-12-18) ---
    // Told it may end with no marker, the model wrote the
    // decision into the reply: "[no marker]" / "[no marker
    // needed]" at the end of a poem. Stripped, no reaction.
    check(
        "no marker stripped",
        parseAiReactionMarker("A quiet poem ends here.\n[no marker]"),
        "A quiet poem ends here." to null,
    )
    check(
        "no marker needed stripped",
        parseAiReactionMarker("Done [no marker needed]"),
        "Done" to null,
    )
    check(
        "no marker case/wrapper stripped",
        parseAiReactionMarker("Done **[No Marker]**"),
        "Done" to null,
    )
    check(
        "no reaction stripped",
        parseAiReactionMarker("Done (no reaction needed)."),
        "Done" to null,
    )
    check(
        "no marker own line stripped",
        parseAiReactionMarker("Done\nno marker needed"),
        "Done" to null,
    )
    check(
        "no marker after real marker",
        parseAiReactionMarker("Nice [react:🔥] [no marker]"),
        "Nice" to "🔥",
    )
    check(
        "no marker before real marker",
        parseAiReactionMarker("Nice [no marker] [react:🔥]"),
        "Nice" to "🔥",
    )
    val noMarkerMid = "The [no marker] token is machinery"
    check(
        "no marker mid-text untouched",
        parseAiReactionMarker(noMarkerMid),
        noMarkerMid to null,
    )
    val noMarkerSentence = "No marker is needed here."
    check(
        "no marker sentence untouched",
        parseAiReactionMarker(noMarkerSentence),
        noMarkerSentence to null,
    )
    val noMarkerOnly = "[no marker]"
    check(
        "no marker only reply untouched",
        parseAiReactionMarker(noMarkerOnly),
        noMarkerOnly to null,
    )

    // Streaming display: complete tokens stripped, partial
    // tokens held back, real text restored once disambiguated.
    check(
        "stream complete no marker stripped",
        stripStreamingReactionMarker("Poem ends [no marker]"),
        "Poem ends",
    )
    check(
        "stream partial no marker held",
        stripStreamingReactionMarker("Poem ends [no mar"),
        "Poem ends",
    )
    check(
        "stream partial react held",
        stripStreamingReactionMarker("Nice [react:"),
        "Nice",
    )
    check(
        "stream complete react stripped",
        stripStreamingReactionMarker("Nice [react:🔥]"),
        "Nice",
    )
    check(
        "stream disambiguated text shown",
        stripStreamingReactionMarker("See the [notebook]"),
        "See the [notebook]",
    )
    check(
        "stream plain untouched",
        stripStreamingReactionMarker("Just streaming text"),
        "Just streaming text",
    )
    // The on-device flash (2026-12-25): a lone "[" at the end
    // of the reply showed, vanished, and the badge lagged. Every
    // split point of the marker, chunk by chunk, must show the
    // same clean text — no "[" fragment ever — and the reaction
    // is extracted exactly once, as soon as the emoji lands.
    for (marker in listOf(
        "[react:❤️]", "**[react:🔥]**", "(reaction=👍)",
        "【react：😊】", "[no marker]", "[no reaction needed]",
    )) {
        val full = "Nice $marker"
        for (split in 6..full.length) {
            val (shown, _) = streamingReactionMarker(full.substring(0, split))
            check(
                "stream split $marker @$split clean",
                shown,
                "Nice",
            )
        }
    }
    check(
        "stream lone bracket held",
        stripStreamingReactionMarker("What would you like to eat? ["),
        "What would you like to eat?",
    )
    check(
        "stream reaction extracted at emoji",
        streamingReactionMarker("Nice [react:❤️"),
        "Nice" to "❤️",
    )
    check(
        "stream reaction extracted complete",
        streamingReactionMarker("Nice [react:❤️]"),
        "Nice" to "❤️",
    )
    check(
        "stream no reaction before emoji",
        streamingReactionMarker("Nice [react:"),
        "Nice" to null,
    )
    check(
        "stream last marker wins",
        streamingReactionMarker("Nice [react:👍] [react:❤️]"),
        "Nice" to "❤️",
    )
    check(
        "stream complete before partial hidden",
        streamingReactionMarker("Nice [react:👍] [react:"),
        "Nice" to "👍",
    )
    check(
        "stream marker turned mid-text released",
        streamingReactionMarker("Nice [react:❤️] and more"),
        "Nice [react:❤️] and more" to null,
    )
    check(
        "stream unbracketed own line",
        streamingReactionMarker("Nice\nreact:🔥"),
        "Nice" to "🔥",
    )
    for (split in 6.."Nice\nreact:🔥".length) {
        val (shown, _) =
            streamingReactionMarker("Nice\nreact:🔥".substring(0, split))
        check("stream unbracketed split @$split clean", shown, "Nice")
    }
    // Legitimate brackets and words are not eaten once the next
    // characters disambiguate them.
    check(
        "stream link shown",
        stripStreamingReactionMarker("See [react docs](https://example.com)"),
        "See [react docs](https://example.com)",
    )
    check(
        "stream code index shown",
        stripStreamingReactionMarker("value = array[0]"),
        "value = array[0]",
    )
    check(
        "stream code react index shown",
        stripStreamingReactionMarker("value = array[react]"),
        "value = array[react]",
    )
    check(
        "stream react word shown",
        stripStreamingReactionMarker("I react quickly"),
        "I react quickly",
    )
    check(
        "stream invalid marker word shown",
        streamingReactionMarker("Nice [react:foo]"),
        "Nice [react:foo]" to null,
    )

    // --- 6. Variant normalisation (display-only) ---
    check("tone thumbs", normalizeReaction("👍🏽"), "👍")
    check("tone clap", normalizeReaction("👏🏻"), "👏")
    check("heart yellow", normalizeReaction("💛"), "❤️")
    check("heart black", normalizeReaction("🖤"), "❤️")
    check("heart bare", normalizeReaction("❤"), "❤️")
    check("heart vs16", normalizeReaction("❤️"), "❤️")
    check("extra unknown", normalizeReaction("😀"), null)
    // Stored badge values: extra/AI emoji survive reload, variants
    // normalise, words are dropped.
    check("stored ai emoji kept", parseReactionEmoji("😊"), "😊")
    check("stored extra kept", parseReactionEmoji("😀"), "😀")
    check("stored tone normalised", parseReactionEmoji("👍🏽"), "👍")
    check("stored word dropped", parseReactionEmoji("love"), null)
    check("empty unknown", normalizeReaction(""), null)
    check("word unknown", normalizeReaction("love"), null)

    // --- 7. Display variants ---
    check("display tone", displayReaction("👍", 3, "❤️"), "👍🏽")
    check("display no tone", displayReaction("👍", 0, "❤️"), "👍")
    check("display heart", displayReaction("❤️", 0, "💙"), "💙")
    check("display face ignores tone", displayReaction("😂", 4, "💚"), "😂")
    // Theme default: follows the accent heart; manual pick sticks.
    check("heart theme resolves", resolveHeartColour(HEART_COLOUR_THEME, "💙"), "💙")
    check("heart theme follows change", resolveHeartColour(HEART_COLOUR_THEME, "💚"), "💚")
    check("heart manual sticks", resolveHeartColour("💜", "💙"), "💜")
    check("heart manual red sticks", resolveHeartColour("❤️", "🤍"), "❤️")
    check("heart unknown falls back", resolveHeartColour("junk", "💙"), "❤️")
    check("display pink heart", displayReaction("❤️", 0, "🩷"), "🩷")

    // --- 8. Ordering ---
    val usage = mapOf(
        "👍" to ReactionUsage(2, 100L),
        "❤️" to ReactionUsage(2, 200L),
        "🔥" to ReactionUsage(5, 50L),
    )
    check(
        "order auto",
        orderQuickReactions(usage, emptyList(), false),
        listOf("🔥", "❤️", "👍", "😂", "😮", "😢", "🙏"),
    )
    check(
        "order manual",
        orderQuickReactions(emptyMap(), listOf("🔥", "👍", "❤️", "😂", "😮", "😢", "🙏"), true),
        listOf("🔥", "👍", "❤️", "😂", "😮", "😢", "🙏"),
    )
    check(
        "order manual completes missing",
        orderQuickReactions(emptyMap(), listOf("🔥", "👍"), true),
        listOf("🔥", "👍", "❤️", "😂", "😮", "😢", "🙏"),
    )

    // --- 9. Persistence codecs ---
    val encoded = encodeReactionUsage(usage)
    check("usage round-trip", decodeReactionUsage(encoded), usage)
    check("usage garbage", decodeReactionUsage("nonsense"), emptyMap<String, ReactionUsage>())
    check("usage empty", decodeReactionUsage(""), emptyMap<String, ReactionUsage>())
    val order = listOf("🔥", "👍", "❤️", "😂", "😮", "😢", "🙏")
    check("manual round-trip", decodeManualOrder(encodeManualOrder(order)), order)
    check("manual garbage", decodeManualOrder("bogus"), QUICK_REACTIONS)

    // --- 10. The invite ---
    check("invite has marker example", AI_REACTION_INVITE.contains("[react:❤️]"), true)
    check("invite lists all 7", QUICK_REACTIONS.all { AI_REACTION_INVITE.contains(it) }, true)
    check("invite never says love", AI_REACTION_INVITE.contains("love"), false)
    // The invite must not hand the model a phrase it can
    // literalise into a "[no marker]" token (2026-12-18).
    check("invite says add nothing", AI_REACTION_INVITE.contains("add nothing at all"), true)
    check("invite never says no marker", AI_REACTION_INVITE.contains("no marker"), false)
    // The sparing rule (user's rule, 2026-12-11): the model must NOT
    // react to every message — only rarely, only when a reaction
    // genuinely fits, and most replies must have none at all.
    check("invite says only rarely", AI_REACTION_INVITE.contains("only rarely"), true)
    check("invite says most replies none", AI_REACTION_INVITE.contains("no reaction at all"), true)
    check(
        "invite says every message is wrong",
        AI_REACTION_INVITE.contains("reacting to every message is wrong"),
        true,
    )
    check("invite says genuinely", AI_REACTION_INVITE.contains("genuinely calls for one"), true)
    // The invite also tells the model how to read a user reaction
    // (corrected rule, 2026-12-11): understand its meaning, treat
    // it as a weak signal, refer to it only very lightly — and the
    // old "never comment unless asked" ban must be gone.
    check(
        "invite reads reaction meaning",
        AI_REACTION_INVITE.contains("read what it means"),
        true,
    )
    check(
        "invite negative means disagreed",
        AI_REACTION_INVITE.contains("a negative reaction means they disagreed or did not like it"),
        true,
    )
    check("invite says weak signal", AI_REACTION_INVITE.contains("weak signal"), true)
    check(
        "invite words carry more weight",
        AI_REACTION_INVITE.contains("user's own words carry more weight"),
        true,
    )
    check(
        "invite allows light reference",
        AI_REACTION_INVITE.contains("only very lightly, now and then"),
        true,
    )
    check(
        "invite has no never-comment ban",
        AI_REACTION_INVITE.contains("never comment on it unless the user asks about it"),
        false,
    )


    // BitNet payloads carry no reaction notes: the weak-signal
    // paragraph looped the ternary model on device (2026-12-19).
    val bitnetTurns = assembleReactionTurns(
        listOf(
            ReactionTurn("user", "Hi Write me a Poem"),
            ReactionTurn("assistant", "Sure, a poem.", reaction = "❤️"),
            ReactionTurn("user", "Another one please."),
        ),
        includeReactionNotes = false,
    )
    check(
        "bitnet turns have no reaction note",
        bitnetTurns.none { it.second.contains("weak signal") || it.second.contains("Reaction note") },
        true,
    )
    check("bitnet turns keep user text", bitnetTurns.last().second, "Another one please.")

    // --- 11. Payload assembly: notes ride inside the next user turn ---
    // The on-device failure (2026-12-12): note as its own user turn
    // put two user turns in a row and the turn after a ❤️ reaction
    // errored with no reply. Roles must strictly alternate, both
    // reactions must be in context, and the question turn itself
    // must carry the ❤️ note so the model can answer it.
    val payload = assembleReactionTurns(
        listOf(
            ReactionTurn("user", "Hi"),
            ReactionTurn("assistant", "Hey there!", "🔥"),
            ReactionTurn("user", "React on my messages with emojis"),
            ReactionTurn("assistant", "Absolutely!", "❤️"),
            ReactionTurn("user", "which emoji i reacted to you ?"),
        ),
    )
    check(
        "payload roles alternate",
        payload.map { it.first },
        listOf("user", "assistant", "user", "assistant", "user"),
    )
    check("payload fire note in next user turn", payload[2].second.contains("🔥"), true)
    check("payload fire note keeps user words", payload[2].second.contains("React on my messages"), true)
    check("payload heart note in question turn", payload[4].second.contains("❤️"), true)
    check("payload question kept", payload[4].second.contains("which emoji"), true)
    check(
        "payload note says answer directly",
        payload[4].second.contains("answer directly and name the emoji"),
        true,
    )
    // Past reactions stay in context on a later, unrelated turn.
    val later = assembleReactionTurns(
        listOf(
            ReactionTurn("user", "Hi"),
            ReactionTurn("assistant", "Hey there!", "🔥"),
            ReactionTurn("user", "ok"),
            ReactionTurn("assistant", "sure"),
            ReactionTurn("user", "what did I react earlier?"),
        ),
    )
    check("payload past reaction still in context", later.any { it.second.contains("🔥") }, true)
    // Consecutive user follow-ups merge into one turn.
    val followUps = assembleReactionTurns(
        listOf(
            ReactionTurn("user", "first"),
            ReactionTurn("user", "second"),
        ),
    )
    check("payload follow-ups merge", followUps, listOf("user" to "first\n\nsecond"))
    // Reaction with no following user turn: one trailing user note.
    val trailing = assembleReactionTurns(
        listOf(
            ReactionTurn("user", "Hi"),
            ReactionTurn("assistant", "Hey!", "👍"),
        ),
    )
    check("payload trailing roles", trailing.map { it.first }, listOf("user", "assistant", "user"))
    check("payload trailing note", trailing[2].second.contains("👍"), true)

    // --- 12. PIPO marker mapping (agent mode character) ---
    check("pipo laugh marker", pipoAnimationForReaction("😂"), PipoAnimation.LAUGH)
    check("pipo sad marker", pipoAnimationForReaction("😢"), PipoAnimation.SAD)
    check("pipo surprised marker", pipoAnimationForReaction("😮"), PipoAnimation.SURPRISED)
    check("pipo wave marker", pipoAnimationForReaction("🙏"), PipoAnimation.WAVE)
    check("pipo heart marker", pipoAnimationForReaction("❤️"), PipoAnimation.HAPPY)
    check("pipo unknown marker happy", pipoAnimationForReaction("😊"), PipoAnimation.HAPPY)
    check("pipo no marker", pipoAnimationForReaction(null), null)
    check("pipo wake one-shot", PipoAnimation.WAKE.isOneShot, true)
    check("pipo wake duration", PipoAnimation.WAKE.oneShotDurationMs, 1700L)
    check("pipo sleep not one-shot", PipoAnimation.SLEEP.isOneShot, false)
    check("pipo invite agent mode", shouldInvitePipoMarker(true, false, "llama-server"), true)
    check("pipo invite badges only", shouldInvitePipoMarker(false, true, "llama-server"), true)
    check("pipo invite off", shouldInvitePipoMarker(false, false, "llama-server"), false)
    check("pipo invite never bitnet", shouldInvitePipoMarker(true, true, "bitnet-server"), false)
    check("pipo invite never sdt", shouldInvitePipoMarker(true, true, "sdt-server"), false)
    check("pipo invite expressiveness off", shouldInvitePipoMarker(true, true, "llama-server", "off"), false)
    check("pipo invite rare wording", aiReactionInvite("rare").contains("only rarely"), true)
    check("pipo invite balanced wording", aiReactionInvite("balanced").contains("when it fits"), true)
    check("pipo invite expressive wording", aiReactionInvite("expressive").contains("Most of your replies"), true)
    // Rest stillness is the idle default: most of the rotation,
    // and dance/sing never run a full idle tick (2026-12-26).
    check(
        "pipo rest is idle majority",
        com.vibelocal.app.core.PIPO_IDLE_VARIANTS
            .count { it == PipoAnimation.REST } * 2 >
            com.vibelocal.app.core.PIPO_IDLE_VARIANTS.size,
        true,
    )
    check(
        "pipo no dance in idle rotation",
        PipoAnimation.IDLE_DANCE in com.vibelocal.app.core.PIPO_IDLE_VARIANTS,
        false,
    )
    check(
        "pipo no sing in idle rotation",
        PipoAnimation.IDLE_SING in com.vibelocal.app.core.PIPO_IDLE_VARIANTS,
        false,
    )
    check("pipo rest not one-shot", PipoAnimation.REST.isOneShot, false)

    println("reactions-check: $passed passed, $failed failed")
    if (failed > 0) throw IllegalStateException("$failed reaction check(s) failed")
}
