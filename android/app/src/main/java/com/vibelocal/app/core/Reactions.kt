package com.vibelocal.app.core

/**
 * Message reactions (quick reactions round).
 *
 * Pure Kotlin — no Android or org.json dependency — so the parsing,
 * note and ordering rules are unit-testable on the JVM (see
 * `android/tools/reactions-test/`).
 *
 * # The model contract (read before changing any string here)
 *
 * - The quick row is exactly [QUICK_REACTIONS], in that order.
 *   The row is the only set the model is ever told about.
 * - Each fixed emoji has ONE gloss in [MEANING_GLOSS], and the gloss
 *   is deliberately light: where an emoji covers a real social range
 *   the gloss lists the alternatives with " / " and lets the model
 *   infer which one fits from the conversation. Nothing here
 *   over-defines an emoji. In particular ❤️ is NEVER glossed as
 *   "love" (no romantic meaning): it is a like, agreement or
 *   appreciation — the user's own correction (2026-12-11).
 * - A reaction alone sends nothing to the model. Only when the user
 *   sends their NEXT message does the payload carry one plain-text
 *   note per reacted-to assistant message (see [reactionNote]).
 * - The note tells the model to READ the reaction's meaning — a
 *   negative reaction means the user disagreed or did not like
 *   what was said, a positive one means they liked or agreed —
 *   but the reaction is a WEAK signal: it carries less weight
 *   than the user's own words, and their words win on conflict.
 *   The model MAY refer to a reaction very lightly, now and then,
 *   but must not comment on every reaction (the user's rule,
 *   corrected 2026-12-11: his first "never comment" rule was too
 *   strict — the point is understanding the meaning, not silence).
 * - Variants are display-only: a skin-tone 👍🏽 or a coloured heart 💛
 *   is stored and reported as the BASE emoji (👍 / ❤️). The model
 *   never sees a variant.
 */

/** The 7 fixed quick reactions, in quick-row order. */
val QUICK_REACTIONS: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🔥")

/**
 * The one gloss per fixed emoji, used in the context note the model
 * receives. Light by design: ambiguous emoji list their real social
 * range and the model infers from the conversation.
 */
val MEANING_GLOSS: Map<String, String> = mapOf(
    "👍" to "agreement / approval",
    "❤️" to "like / agreement / appreciation",
    "😂" to "found it funny",
    "😮" to "surprised",
    "😢" to "sad / sympathetic",
    "🙏" to "thanks / please",
    "🔥" to "awesome / impressive",
)

/** Hand emoji the skin-tone setting applies to. */
val TONEABLE_HANDS: List<String> = listOf("👍", "👏", "💪", "🤝", "👋", "🤘")

/** Heart colours the heart-colour setting offers (all mean ❤️). */
val HEART_COLOURS: List<String> = listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🩷", "🖤", "🤍", "🤎")

/**
 * Stored heart-colour value meaning "follow the theme accent"
 * (the default, user 2026-12-13: the heart matches the theme
 * unless the user picks a colour by hand). Resolved to the
 * accent's closest heart emoji at display time — see
 * [resolveHeartColour]. A manually picked heart is stored as the
 * emoji itself and never changes with the theme.
 */
const val HEART_COLOUR_THEME: String = "theme"

/**
 * The heart emoji actually shown for a stored heart-colour
 * setting: [HEART_COLOUR_THEME] resolves to [themeHeart] (the
 * current accent's heart, live when the theme changes), a manual
 * pick in [HEART_COLOURS] stays itself, anything else is ❤️.
 * Display only — the stored reaction is always ❤️.
 */
fun resolveHeartColour(stored: String, themeHeart: String): String = when {
    stored == HEART_COLOUR_THEME -> themeHeart.takeIf { it in HEART_COLOURS } ?: "❤️"
    stored in HEART_COLOURS -> stored
    else -> "❤️"
}

/** Skin-tone modifiers U+1F3FB..U+1F3FF, index 0 = no modifier (default). */
val SKIN_TONE_MODIFIERS: List<String> = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")

/** Characters the note keeps of the reacted-to message (see [reactionNote]). */
const val REACTION_NOTE_MAX_CHARS = 200

/**
 * The exact note inserted into the model payload for a reacted-to
 * assistant message. Format (quoted exactly — the report and the
 * contract quote this same string):
 *
 * `User reacted ❤️ (like / agreement / appreciation) to your message: '<text>'. Read it as a soft hint about how the user felt: a negative reaction means they disagreed or did not like it, a positive one means they liked or agreed. It is a weak signal — the user's own words always carry more weight than a reaction — and you may refer to it only very lightly, now and then.`
 *
 * where `<text>` is the assistant message truncated to
 * [REACTION_NOTE_MAX_CHARS] characters (with "…" appended when
 * truncated). An extra emoji picked via "+" carries no gloss:
 * `User reacted 😀 to your message: '<text>'. Read it as a soft hint about how the user felt: a negative reaction means they disagreed or did not like it, a positive one means they liked or agreed. It is a weak signal — the user's own words always carry more weight than a reaction — and you may refer to it only very lightly, now and then.`
 * The trailing sentence is the meaning-and-weight rule (the user's
 * rule, corrected 2026-12-11): the point is that the model
 * UNDERSTANDS what the reaction meant — a negative one means the
 * user disagreed or did not like what was said — but a reaction is
 * only a soft hint, never a strong statement: the user's own words
 * always carry more weight (if the user explicitly wrote that they
 * liked something, that outweighs a mere like reaction), and the
 * model may refer to a reaction only very lightly, now and then.
 * The note is payload-only: it is never stored on a message, never
 * shown in the UI, and never exported. It is sent ONLY with the
 * next user turn after the reaction; a reaction with no follow-up
 * message sends nothing.
 */
fun reactionNote(emoji: String, assistantText: String): String {
    val base = normalizeReaction(emoji) ?: emoji
    val gloss = MEANING_GLOSS[base]
    val text = assistantText.trim()
    val shown = if (text.length > REACTION_NOTE_MAX_CHARS) {
        text.take(REACTION_NOTE_MAX_CHARS) + "…"
    } else {
        text
    }
    // Fixed emoji carry their gloss; anything picked via "+" is
    // passed as the raw character with no gloss — the UI promises
    // nothing about whether the model understands it.
    val core = if (gloss != null) {
        "User reacted $base ($gloss) to your message: '$shown'"
    } else {
        "User reacted $base to your message: '$shown'"
    }
    // Meaning + weight: the model must understand what the reaction
    // meant, but a reaction is only a soft hint — the user's own
    // words always carry more weight, and the model may refer to a
    // reaction only very lightly, now and then.
    return "$core. Read it as a soft hint about how the user felt: a negative reaction " +
        "means they disagreed or did not like it, a positive one means they liked or " +
        "agreed. It is a weak signal — the user's own words always carry more weight " +
        "than a reaction — and you may refer to it only very lightly, now and then. " +
        "If the user asks about their reactions, answer directly and name the emoji they used."
}

/** One history turn as [assembleReactionTurns] sees it. */
data class ReactionTurn(
    val role: String,
    val content: String,
    val reaction: String? = null,
)

/**
 * Assembles the model payload turns from chat history.
 *
 * A reaction note must NEVER be its own user turn: that puts two
 * user turns in a row (note, then the user's real message), which
 * strict chat templates reject or merge unpredictably — on-device
 * (2026-12-12) the turn after a ❤️ reaction failed outright with a
 * generic error, so the model never answered "which emoji did I
 * react with?". Instead each note is prepended, bracketed as a
 * reaction note, to the NEXT user turn, so roles strictly
 * alternate. Notes are rebuilt from the stored reactions on every
 * send, so past reactions stay in context on later turns too
 * (asking about them minutes later still works), while never
 * entering visible text, storage, or export. Consecutive same-role
 * turns (multi-message follow-ups) are merged for the same
 * template-safety reason. A reaction with no following user turn
 * (history ends on the reacted assistant message) becomes one
 * trailing user turn carrying just the note.
 */
fun assembleReactionTurns(
    turns: List<ReactionTurn>,
    includeReactionNotes: Boolean = true,
): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    val pendingNotes = mutableListOf<String>()
    fun appendTurn(role: String, content: String) {
        val last = out.lastOrNull()
        if (last != null && last.first == role && (role == "user" || role == "assistant")) {
            out[out.lastIndex] = role to (last.second + "\n\n" + content)
        } else {
            out += role to content
        }
    }
    for (turn in turns) {
        when (turn.role) {
            "user" -> {
                val content = if (pendingNotes.isEmpty()) {
                    turn.content
                } else {
                    pendingNotes.joinToString("\n") { "[Reaction note: $it]" } +
                        "\n\n" + turn.content
                }
                pendingNotes.clear()
                appendTurn("user", content)
            }
            "assistant" -> {
                appendTurn("assistant", turn.content)
                // BitNet: no reaction notes at all. The note's
                // weak-signal paragraph (plus the quoted reply)
                // dominated the ternary model's prompt and it
                // looped paraphrasing it instead of answering,
                // even after the invite was compacted
                // (on device 2026-12-19).
                if (includeReactionNotes) {
                    turn.reaction?.let { pendingNotes += reactionNote(it, turn.content) }
                }
            }
            else -> appendTurn(turn.role, turn.content)
        }
    }
    if (pendingNotes.isNotEmpty()) {
        appendTurn("user", pendingNotes.joinToString("\n") { "[Reaction note: $it]" })
    }
    return out
}

/**
 * The system-prompt paragraph that invites the model to react to the
 * user's message (AI reactions, item 3). Appended to the payload's
 * system message ONLY when the user enabled AI reactions in
 * Settings → Customization → Reactions (default OFF — see below).
 * The paragraph is the whole mechanism: no keyword guessing, no
 * sentiment analysis, no app-side invention of a reaction.
 *
 * The invite is deliberately SPARING (the user's rule, 2026-12-11:
 * he does not want the model reacting to all messages): it says
 * react only rarely, most replies must have no reaction at all,
 * and reacting to every message is wrong. Only a message that
 * genuinely calls for one — funny, sad, impressive, warm, or
 * worth celebrating — earns a marker. The last sentence tells the
 * model how to read a user reaction: understand its meaning (a
 * negative one means the user disagreed or did not like it),
 * treat it as a weak signal — the user's words carry more
 * weight — and refer to it only very lightly, now and then
 * (corrected 2026-12-11: the earlier "never comment" ban was too
 * strict).
 *
 * Why OFF by default: a trailing exact-format marker is a hard
 * instruction-following task for a 1–2B local model. It was NOT
 * verified against a live small model in this round (no on-device
 * model was available to this agent, and the `builtin-microeval`
 * fallback is a deterministic-embedding stub, not a chat model — it
 * cannot test instruction following at all). Until a live probe on
 * the real on-device model (e.g. LFM3-1.7B) shows the marker
 * arriving well-formed in at least 8 of 10 probe replies, the
 * invite stays off and the model is never asked. The parser below
 * is fail-closed for words and malformed markers, while accepting
 * the harmless format and emoji variants small models actually emit.
 */
const val AI_REACTION_INVITE: String =
    "Reaction instruction: react only rarely. Most of your replies should have no reaction " +
        "at all — reacting to every message is wrong. Only when the user's latest message " +
        "genuinely calls for one — something funny, sad, impressive, warm, or worth " +
        "celebrating — you may end your reply with exactly one marker on its own at the " +
        "very end, like [react:❤️]. Choose only from 👍 ❤️ 😂 😮 😢 🙏 🔥. If none of them " +
        "fits, add nothing at all after your last sentence. Never put the marker anywhere " +
        "except the very end of your reply, and never explain it. If the user reacted to " +
        "one of your messages, read what it " +
        "means — a negative reaction means they disagreed or did not like it — but treat " +
        "it as a weak signal: the user's own words carry more weight than a reaction, and " +
        "refer to it only very lightly, now and then."

/**
 * Trailing marker spellings small models actually emit. The
 * canonical invite asks for `[react:<emoji>]`, but on-device
 * LFM3 produced `[react:😊 ]` — an emoji outside the quick seven
 * and a space before the closing bracket (user, 2026-12-14) — and
 * the exact-match parser left the machinery visible in the bubble.
 * Accept the harmless variants: case, `reaction`, spacing, `=` /
 * `-` / no separator, bracket pairs (or a closing bracket lost to
 * truncation), full-width brackets/colon, markdown or quote
 * wrappers (single `*`/`_` included), a blockquote `>`, final
 * sentence punctuation, and an unbracketed trailing
 * `react:<emoji>` on its own line. The marker still has to be
 * the last thing in the reply.
 *
 * The unbracketed form is deliberately line-anchored and its
 * token cannot contain brackets or wrappers: the earlier loose
 * form matched the `react:<emoji>` INSIDE a wrapped bracketed
 * marker (`*[react:😊]*`) and left a stray `*[` in the bubble,
 * and it ate real sentences ending "my reaction: 😮" or
 * "overreact:😊" as if they were machinery.
 */
private val AI_REACTION_TRAILING_MARKER = Regex(
    """(?is)(?:>\s*)?(?:\*\*|__|\*|_|~~|`|'|"|“|‘)?(?:[\[({<【]{1,2}\s*(?:react|reaction)\b\s*(?:[:=：\-–—]\s*)?([^\]\)}>】]+?)\s*[\]\)}>】]{0,2}|(?:^|\n)\s*(?:react|reaction)\b\s*(?:[:=：\-–—]\s*)([^\s\[\](){}<>【】*_~`'"“”‘’]+))(?:\*\*|__|\*|_|~~|`|'|"|”|’)?[.!?…。！？]*[\s\u200B\uFEFF]*$""",
)

/**
 * The "no reaction" decision, literalised. Told it may end with
 * no marker, the on-device model instead ended replies with a
 * bracketed `[no marker]` / `[no marker needed]` token (seen on
 * the user's phone 2026-12-18, at the end of a poem, and in
 * earlier replies) — machinery in the bubble, exactly what the
 * marker parser exists to prevent. The invite no longer uses
 * that phrasing, and this pattern strips the token if a model
 * emits it anyway: bracketed/wrapped variants of "no marker",
 * "no reaction marker", "no reaction" (each optionally
 * "needed/required/necessary"), plus an unbracketed
 * "no marker needed" on its own line. Trailing only, like the
 * reaction marker; a real sentence that merely contains the
 * words ("No marker is needed here.") does not match.
 */
private val AI_NO_MARKER_TRAILING = Regex(
    """(?is)(?:>\s*)?(?:\*\*|__|\*|_|~~|`|'|"|“|‘)?(?:[\[({<【]{1,2}\s*no[\s\-]+(?:(?:reaction[\s\-]+)?marker|reaction)(?:\s+(?:needed|required|necessary))?\s*[\]\)}>】]{1,2}|(?:^|\n)\s*no[\s\-]+(?:reaction[\s\-]+)?marker\s+(?:needed|required|necessary))(?:\*\*|__|\*|_|~~|`|'|"|”|’)?[.!?…。！？]*[\s\u200B\uFEFF]*$""",
)

/**
 * Parses trailing AI-reaction marker(s) out of a model reply.
 *
 * Returns (visible text, reaction). Rules:
 * - Only marker(s) at the very end count. A marker in the middle,
 *   or with text after it, is not a reaction — the text is
 *   returned as-is.
 * - Format variants above are accepted and always stripped, so
 *   the internal marker never stays visible in the bubble.
 * - The emoji may be one of the 7 fixed emoji (variants normalised
 *   to the base) or another single emoji the model chose, such as
 *   😊; that emoji is applied to the badge as-is. A word or an
 *   empty marker is not a reaction — the text is returned as-is.
 * - Consecutive trailing markers are all stripped; the last one
 *   is the reaction.
 * - A trailing literalised "no marker" token (see
 *   [AI_NO_MARKER_TRAILING]) is stripped the same way and yields
 *   no reaction, alone or next to a real marker.
 * - A reply that is ONLY marker(s) yields no reaction and the text
 *   is returned as-is (stripping it would leave an empty reply).
 * - The marker is never part of the stored message text, never
 *   exported, never copied, and never sent back to the model.
 */
fun parseAiReactionMarker(content: String): Pair<String, String?> {
    // Zero-width space / BOM after the marker is not text after
    // it — small models emit both; trim them with whitespace.
    fun String.trimMarkerEnd(): String =
        trimEnd { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' }
    var remaining = content.trimMarkerEnd()
    var reaction: String? = null
    var stripped = false
    while (true) {
        val noMarker = AI_NO_MARKER_TRAILING.find(remaining)
        if (noMarker != null) {
            remaining = remaining.substring(0, noMarker.range.first).trimMarkerEnd()
            if (remaining.isBlank()) return content to null
            stripped = true
            continue
        }
        val match = AI_REACTION_TRAILING_MARKER.find(remaining) ?: break
        val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
        val emoji = parseReactionEmoji(raw) ?: break
        if (reaction == null) reaction = emoji
        remaining = remaining.substring(0, match.range.first).trimMarkerEnd()
        if (remaining.isBlank()) return content to null
        stripped = true
    }
    return if (!stripped) content to null else remaining to reaction
}

/**
 * What the streaming bubble may show for [text] so far, plus the
 * reaction of a complete trailing marker already in it.
 *
 * Complete trailing marker machinery (a real `[react:<emoji>]`
 * or a literalised `[no marker]`) is stripped via
 * [parseAiReactionMarker] and its reaction returned at once, so
 * the badge can appear the moment the marker completes instead
 * of after the stream formally ends. A trailing PARTIAL token
 * is held back instead of flashing machinery the finished
 * reply will not contain — from the very first character: on
 * device (2026-12-25) the model typed a lone `[` at the end of
 * its reply, it showed, then vanished, and the heart badge
 * arrived a second later. The old hold started at length 2,
 * so `[` alone was shown. Now `[`, `[r`, `[react`, `[react:`,
 * `[react:<partial emoji>`, wrapper and bracket variants
 * (`**[react:…`, `(reaction=…`, `【react：…`), the unbracketed
 * own-line form, and every prefix of the `[no marker …]`
 * family are all held.
 *
 * Display-only: the underlying stream buffer is untouched, so
 * if the next tokens turn the partial into real text
 * ("[notebook]…", "[react docs](url)"), it appears then,
 * whole. Only the ambiguous trailing suffix is ever delayed,
 * never the text before it. A short partial (`[`, `[no`)
 * counts only at a boundary (start, whitespace, sentence
 * punctuation), so "array[no" is never held; a full
 * `react`/`reaction`/`no marker` word is held even glued to
 * the previous word, because the finished-reply parser strips
 * it there too. A complete marker sitting before a partial
 * one ("[react:👍] [react:") is stripped as well, so no
 * machinery shows while the second marker is still arriving.
 * If later text turns a held or completed marker into
 * mid-text, this returns no reaction again and the caller
 * revokes any badge it applied early — the finished-reply
 * parse stays the authority.
 */
fun streamingReactionMarker(text: String): Pair<String, String?> {
    var (shown, reaction) = parseAiReactionMarker(text)
    while (true) {
        val holdFrom = partialMarkerStart(shown) ?: break
        shown = shown.substring(0, holdFrom).trimEnd()
        val (reshown, earlier) = parseAiReactionMarker(shown)
        shown = reshown
        // The marker nearest the end wins, matching
        // parseAiReactionMarker: a complete marker before the
        // partial is provisional until the partial resolves.
        if (reaction == null) reaction = earlier
    }
    return shown to reaction
}

/** Display text only; see [streamingReactionMarker]. */
fun stripStreamingReactionMarker(text: String): String =
    streamingReactionMarker(text).first

/** Full "no reaction" phrases a partial may be heading for. */
private val NO_MARKER_PHRASES = listOf(
    "no marker", "no marker needed", "no marker required",
    "no marker necessary", "no reaction", "no reaction needed",
    "no reaction required", "no reaction necessary",
    "no reaction marker", "no reaction marker needed",
    "no reaction marker required", "no reaction marker necessary",
)

/**
 * Start index of a trailing partial marker in [shown], or null.
 * Only the last 64 chars can be a partial (a marker is short),
 * and the longest matching suffix wins.
 */
private fun partialMarkerStart(shown: String): Int? {
    val from = maxOf(0, shown.length - 64)
    for (start in from until shown.length) {
        val prev = if (start == 0) null else shown[start - 1]
        if (isPartialMarkerSuffix(shown.substring(start), prev)) return start
    }
    return null
}

/**
 * True when [suffix] (the whole tail of the reply so far) could
 * still grow into a marker [parseAiReactionMarker] would strip.
 * [prev] is the character before the suffix, null at the start.
 */
private fun isPartialMarkerSuffix(suffix: String, prev: Char?): Boolean {
    val boundary = prev == null || prev.isWhitespace() ||
        prev in ".!?…。！？:;,"
    val lineStart = prev == null || prev == '\n'
    var rest = suffix
    // Blockquote lead-in: ">" or "> " alone, or before a marker.
    if (rest.startsWith(">")) {
        if (!boundary) return false
        rest = rest.substring(1).trimStart()
        if (rest.isEmpty()) return true
    }
    // Markdown/quote wrapper: "**[react:…" and friends. A lone
    // wrapper at a boundary is held too — it may be the first
    // character of a wrapped marker.
    val wrapper = listOf("**", "__", "~~", "*", "_", "`", "'", "\"", "“", "‘")
        .firstOrNull { rest.startsWith(it) }
    if (wrapper != null) {
        rest = rest.substring(wrapper.length)
        // A lone wrapper only counts at a boundary; a wrapper
        // glued to the last word still counts once a full
        // marker word follows it (the tail check decides).
        if (rest.isEmpty()) return boundary
        // A wrapper only wraps a bracketed marker; wrapper plus
        // plain text is emphasis, shown as-is.
        if (rest[0] !in "[({<【") return false
    }
    if (rest.isEmpty()) return false
    if (rest[0] in "[({<【") {
        // One or two opening brackets, then optional spaces.
        var tail = rest.dropWhile { it in "[({<【" }
        if (rest.length - tail.length > 2) return false
        tail = tail.trimStart()
        return isPartialMarkerTail(tail, boundary, bracketed = true)
    }
    // Unbracketed marker: only on its own line, like the parser.
    if (wrapper != null || !lineStart) return false
    val tail = rest.trimStart()
    if (tail.isEmpty()) return false
    return isPartialMarkerTail(tail, boundary = true, bracketed = false)
}

/**
 * The part after the opening bracket(s) — or the whole
 * unbracketed line — as a possible marker beginning.
 */
private fun isPartialMarkerTail(
    tail: String,
    boundary: Boolean,
    bracketed: Boolean,
): Boolean {
    val lower = tail.lowercase()
    if (lower.isEmpty()) return boundary
    // "no marker …" family: spaces and hyphens are equivalent,
    // and a trailing separator still counts as heading there.
    val normalised = lower.replace(Regex("[\\s\\-]+"), " ")
    val phrases = if (bracketed) {
        NO_MARKER_PHRASES
    } else {
        // Unbracketed, the parser only strips the forms that
        // end in needed/required/necessary.
        NO_MARKER_PHRASES.filter {
            it.endsWith("needed") || it.endsWith("required") ||
                it.endsWith("necessary")
        }
    }
    if (phrases.any { it.startsWith(normalised) }) {
        // "[n" / "[no" only at a boundary ("array[no" is code);
        // "[no marker" is machinery wherever it sits.
        return boundary || normalised.length > 3
    }
    // Prefix of react/reaction, the full word included.
    if ("reaction".startsWith(lower)) {
        return boundary || lower == "react" || lower == "reaction"
    }
    // Full word plus separator/spaces plus a token still
    // arriving: "[react:", "[react:❤", "[reaction=👍",
    // "[react 🔥". The token may not contain whitespace or a
    // closing bracket — either one disambiguates it as text
    // ("[react docs](url)", "[react:foo]") and releases it.
    for (word in listOf("reaction", "react")) {
        if (!lower.startsWith(word)) continue
        val after = tail.substring(word.length)
        if (after.isEmpty()) return true
        val first = after[0]
        if (first !in ":=：-–—" && !first.isWhitespace()) return false
        val token = after.trimStart { it in ":=：-–—" || it.isWhitespace() }
        if (token.length > 16) return false
        return token.none { it.isWhitespace() || it in "])}>】" }
    }
    return false
}

/**
 * The badge emoji for a marker token or a stored reaction value,
 * or null when it is not an emoji. Quick/toneable/heart variants
 * normalise to their base; known picker emoji keep their
 * canonical form; any other single emoji grapheme is kept as
 * written, so an AI badge such as 😊 survives a reload instead
 * of being dropped by [normalizeReaction].
 */
fun parseReactionEmoji(raw: String): String? {
    val token = raw.trim()
        .trim('"', '\'', '`')
        .trimEnd('.', '!', '?', ',', ';', '。', '！', '？')
    if (token.isEmpty()) return null
    normalizeReaction(token)?.let { return it }
    EXTRA_REACTIONS.firstOrNull { it == token }?.let { return it }
    val withoutVs16 = token.filter { it != VS16 }
    EXTRA_REACTIONS.firstOrNull { it.filter { c -> c != VS16 } == withoutVs16 }
        ?.let { return it }
    // One grapheme only for an unknown emoji: a token like 😊👍
    // applies its first emoji and the whole marker is stripped.
    val iterator = java.text.BreakIterator.getCharacterInstance()
    iterator.setText(token)
    val end = iterator.next()
    if (end <= 0) return null
    val candidate = token.substring(0, end)
    val rest = token.substring(end)
    if (rest.any { it.isLetterOrDigit() }) return null
    return candidate.takeIf { isSingleEmoji(it) }
}

/** True when [s] is one emoji grapheme (pictograph + modifiers). */
private fun isSingleEmoji(s: String): Boolean {
    var hasPictograph = false
    var hasKeycap = false
    var i = 0
    while (i < s.length) {
        val cp = Character.codePointAt(s, i)
        i += Character.charCount(cp)
        when {
            cp == 0x20E3 -> hasKeycap = true
            cp == 0xFE0F || cp == 0x200D || cp in 0x1F3FB..0x1F3FF -> Unit
            cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF ||
                cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF ||
                cp in intArrayOf(
                    0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139,
                    0x2194, 0x2195, 0x2196, 0x2197, 0x2198, 0x2199,
                    0x21A9, 0x21AA, 0x2934, 0x2935, 0x3030, 0x303D,
                    0x3297, 0x3299,
                ) -> hasPictograph = true
            // Keycap bases (#, *, digits) only count with U+20E3.
            cp == '#'.code || cp == '*'.code || cp in '0'.code..'9'.code -> Unit
            else -> return false
        }
    }
    return hasPictograph || hasKeycap
}

/** Variation selector U+FE0F — ❤️ is "❤" + VS16; models may emit either. */
private const val VS16 = '\uFE0F'

/** Skin-tone modifiers U+1F3FB..U+1F3FF. */
private val TONE_MODIFIERS: Set<String> = setOf("🏻", "🏼", "🏽", "🏾", "🏿")

/**
 * Maps any reaction the UI can produce to its BASE emoji, or null
 * when it is not a reaction at all. Skin-tone variants of the hand
 * emoji map to the bare hand; every heart colour maps to ❤️; the
 * other fixed emoji map to themselves. VS16 is ignored, so "❤"
 * and "❤️" are the same reaction. The stored reaction and the
 * model's note always use the base returned here, never a variant.
 */
fun normalizeReaction(input: String): String? {
    var s = input.filter { it != VS16 }
    for (tone in TONE_MODIFIERS) {
        if (s.endsWith(tone)) {
            s = s.removeSuffix(tone)
            break
        }
    }
    if (s.isEmpty()) return null
    if (s in QUICK_REACTIONS) return s
    // Canonical ❤️ without VS16 is "❤" after the filter above.
    if (s == "❤") return "❤️"
    if (s in TONEABLE_HANDS) return s
    if (s in HEART_COLOURS) return "❤️"
    return null
}

/**
 * Renders a stored BASE emoji with the user's display variants:
 * the skin tone on hand emoji, the chosen colour on ❤️. Display
 * only — the stored value and the model note keep the base.
 * [skinToneIndex] is 0 (none) .. 5, [heartColour] one of
 * [HEART_COLOURS] (default ❤️).
 */
fun displayReaction(base: String, skinToneIndex: Int, heartColour: String): String {
    if (base == "❤️" && heartColour in HEART_COLOURS) return heartColour
    if (base in TONEABLE_HANDS && skinToneIndex in 1..5) {
        return base + SKIN_TONE_MODIFIERS[skinToneIndex]
    }
    return base
}

/** One emoji's usage record: how often tapped, and when last. */
data class ReactionUsage(val count: Long, val lastUsedMs: Long)

/**
 * Orders the quick row. Automatic (default): most-used first, then
 * most-recent, ties keep the fixed order. Manual: the user's saved
 * order, with any emoji missing from it appended in fixed order.
 */
fun orderQuickReactions(
    usage: Map<String, ReactionUsage>,
    manualOrder: List<String>,
    manual: Boolean,
): List<String> {
    if (manual) {
        val ordered = manualOrder.filter { it in QUICK_REACTIONS }.distinct()
        return ordered + QUICK_REACTIONS.filter { it !in ordered }
    }
    val fixedIndex = QUICK_REACTIONS.withIndex().associate { it.value to it.index }
    return QUICK_REACTIONS.sortedWith(
        compareByDescending<String> { usage[it]?.count ?: 0L }
            .thenByDescending { usage[it]?.lastUsedMs ?: 0L }
            .thenBy { fixedIndex[it] ?: 0 },
    )
}

/**
 * Usage persistence format (AppPrefs string, no JSON dependency):
 * `emoji,count,lastUsedMs;emoji,count,lastUsedMs`. Emoji contain
 * neither "," nor ";", so the format is unambiguous.
 */
fun encodeReactionUsage(usage: Map<String, ReactionUsage>): String =
    usage.entries.joinToString(";") { (emoji, u) -> "$emoji,${u.count},${u.lastUsedMs}" }

fun decodeReactionUsage(raw: String?): Map<String, ReactionUsage> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = mutableMapOf<String, ReactionUsage>()
    for (part in raw.split(";")) {
        val fields = part.split(",")
        if (fields.size != 3) continue
        val count = fields[1].toLongOrNull() ?: continue
        val last = fields[2].toLongOrNull() ?: continue
        if (fields[0] in QUICK_REACTIONS) out[fields[0]] = ReactionUsage(count, last)
    }
    return out
}

/** Manual quick-row order persistence format: the 7 emoji joined by ",". */
fun encodeManualOrder(order: List<String>): String =
    order.filter { it in QUICK_REACTIONS }.distinct().joinToString(",")

fun decodeManualOrder(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return QUICK_REACTIONS
    val order = raw.split(",").filter { it in QUICK_REACTIONS }.distinct()
    return order + QUICK_REACTIONS.filter { it !in order }
}

/**
 * The "+" picker's extra emoji: a broad set beyond the 7 fixed ones
 * (faces, hands, hearts, gestures, a few objects). Anything picked
 * here is still shown on the message and passed to the model as the
 * raw character in the same note format — but only the 7 fixed emoji
 * have a guaranteed meaning word; for extras the note carries the
 * raw character with no gloss, and the UI promises nothing about
 * whether the model understands it. This is a broad picker, not the
 * whole Unicode catalogue.
 */
val EXTRA_REACTIONS: List<String> = listOf(
    // Faces
    "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😊", "😇", "🙂", "🙃", "😉",
    "😌", "😍", "🥰", "😘", "😗", "😙", "😚", "😋", "😛", "😝", "😜", "🤪",
    "🤨", "🧐", "🤓", "😎", "🤩", "🥳", "😏", "😒", "😞", "😔", "😟", "😕",
    "🙁", "☹️", "😣", "😖", "😫", "😩", "🥺", "😭", "😤", "😡", "😠", "🤯",
    "😳", "🥵", "🥶", "😱", "😨", "😰", "😥", "😢", "😓", "🫣", "🤗", "🤔",
    "🫡", "🤭", "🫢", "🫠", "🤫", "🤥", "😶", "😐", "😑", "😬", "🙄", "😯",
    "😦", "😧", "😮", "😲", "🥱", "😴", "🤤", "😪", "😵", "🤐", "🥴", "🤢",
    "🤮", "🤧", "😷", "🤒", "🤕", "🤑", "🤠", "😈", "👿", "👹", "👺", "🤡",
    "💩", "👻", "💀", "☠️", "👽", "👾", "🤖", "🎃", "😺", "😸", "😹", "😻",
    "😼", "😽", "🙀", "😿", "😾",
    // Hands and gestures
    "👋", "🤚", "🖐️", "✋", "🖖", "🫱", "🫲", "🫳", "🫴", "👌", "🤌", "🤏",
    "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "👈", "👉", "👆", "🖕", "👇", "☝️",
    "👍", "👎", "✊", "👊", "👏", "🙌", "👐", "🤲", "🤝", "🙏", "✍️", "💅",
    "🤳", "💪", "🦾", "🦿", "🦵", "🦶", "👂", "🦻", "👃", "🧠", "🫀", "🫁",
    // Hearts and symbols
    "💘", "💝", "💖", "💗", "💓", "💞", "💕", "💟", "❣️", "💔", "❤️‍🔥", "❤️‍🩹",
    "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💯", "💢", "💥",
    "💫", "💦", "💨", "🕳️", "💣", "💬", "👁️‍🗨️", "🗨️", "🗯️", "💭", "💤",
    "👀", "🙈", "🙉", "🙊", "🐵", "🎉", "🎊", "🎈", "🎁", "🏆", "🥇",
    "⭐", "🌟", "✨", "🔥", "🌈", "☀️", "🌙", "⚡", "❄️", "🌊", "🌸", "🌹",
    "🍀", "🎵", "🎶", "🎤", "🎧", "📚", "💡", "🔑", "🔒", "✅", "❌", "⚠️",
    "⛔", "🚀", "🛸", "⏰", "⌛", "💎", "👑", "🎩", "🕶️", "👓", "🧢", "👕",
)
