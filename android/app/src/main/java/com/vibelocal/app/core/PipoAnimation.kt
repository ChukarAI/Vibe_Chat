package com.vibelocal.app.core

/**
 * PIPO animation states shared by the app-driven layer and the
 * model-driven layer. Pure Kotlin so the marker mapping is
 * unit-testable without Android.
 *
 * The model does not get a second control channel: it reuses the
 * existing trailing `[react:<emoji>]` marker (see Reactions.kt).
 * In agent mode that marker also plays the matching character
 * animation; the message badge remains governed by the separate
 * AI-reactions setting.
 */
enum class PipoAnimation {
    /** Stillness: the resting default. Mostly motionless, with
     *  an occasional blink and one tiny glance (user 2026-12-26:
     *  PIPO moved too much, give it a rest state). */
    REST,
    IDLE,
    IDLE_LOOK,
    IDLE_DANCE,
    IDLE_SING,
    IDLE_SLEEPY,
    IDLE_CURIOUS,
    LISTENING,
    THINKING,
    SPEAKING,
    HAPPY,
    LAUGH,
    SAD,
    SURPRISED,
    ERROR,
    SLEEP,
    WAVE,
    WAKE,
}

/** One-shot animations return to the app-driven state afterwards. */
val PipoAnimation.isOneShot: Boolean
    get() = this in setOf(
        PipoAnimation.HAPPY,
        PipoAnimation.LAUGH,
        PipoAnimation.SAD,
        PipoAnimation.SURPRISED,
        PipoAnimation.WAVE,
        PipoAnimation.WAKE,
    )

/** How long a one-shot stays on screen before the base state resumes. */
val PipoAnimation.oneShotDurationMs: Long
    get() = when (this) {
        PipoAnimation.WAKE -> 1_700L
        PipoAnimation.LAUGH -> 1_600L
        PipoAnimation.SAD -> 1_800L
        PipoAnimation.SURPRISED -> 1_200L
        PipoAnimation.WAVE -> 1_500L
        PipoAnimation.HAPPY -> 1_200L
        else -> 0L
    }

/**
 * Character expression for a model reaction marker. The seven
 * invited emoji map to their own expression; any other single
 * emoji the model chose keeps its badge and gets a generic happy
 * hop, exactly as the shared character spec says.
 */
fun pipoAnimationForReaction(emoji: String?): PipoAnimation? = when (emoji) {
    null -> null
    "😂", "🤣" -> PipoAnimation.LAUGH
    "😢", "😭", "🥺" -> PipoAnimation.SAD
    "😮", "😲", "😱" -> PipoAnimation.SURPRISED
    "🙏", "👋" -> PipoAnimation.WAVE
    else -> PipoAnimation.HAPPY
}

/**
 * Whether the reaction-marker invite rides the payload. Agent mode
 * turns it on for the character even when message badges are off;
 * BitNet and SDT never carry reaction machinery (BitNet looped
 * on device; SDT gets a minimal prompt only).
 */
fun shouldInvitePipoMarker(
    agentMode: Boolean,
    aiReactionsEnabled: Boolean,
    engine: String?,
    expressiveness: String = EXPRESSIVENESS_BALANCED,
): Boolean =
    expressiveness != EXPRESSIVENESS_OFF &&
        (agentMode || aiReactionsEnabled) &&
        engine != "bitnet-server" && engine != "sdt-server"

/**
 * Per-agent expressiveness: how often the model may end a reply
 * with the reaction marker that drives both the emoji badge and
 * the character animation. App-driven states (idle variants,
 * thinking, listening to voice, speaking, sleep, wake) always
 * play, whatever this is set to.
 */
const val EXPRESSIVENESS_OFF: String = "off"
const val EXPRESSIVENESS_RARE: String = "rare"
const val EXPRESSIVENESS_BALANCED: String = "balanced"
const val EXPRESSIVENESS_EXPRESSIVE: String = "expressive"

val EXPRESSIVENESS_LEVELS: List<String> = listOf(
    EXPRESSIVENESS_OFF,
    EXPRESSIVENESS_RARE,
    EXPRESSIVENESS_BALANCED,
    EXPRESSIVENESS_EXPRESSIVE,
)

/** Marker invite at the agent's chosen frequency. */
fun aiReactionInvite(expressiveness: String): String {
    val frequency = when (expressiveness) {
        EXPRESSIVENESS_RARE ->
            "react only rarely. Most of your replies should have no reaction " +
                "at all — reacting to every message is wrong. Only when the user's latest message " +
                "genuinely calls for one — something funny, sad, impressive, warm, or worth " +
                "celebrating — you may end your reply with exactly one marker on its own at the " +
                "very end, like [react:❤️]."
        EXPRESSIVENESS_EXPRESSIVE ->
            "react expressively. Most of your replies should end with exactly one marker " +
                "on its own at the very end, like [react:❤️], choosing the emoji that best " +
                "matches the feeling of the user's latest message or your reply — funny, sad, " +
                "impressive, warm, surprising, or worth celebrating. Skip it only when no " +
                "feeling fits at all."
        else ->
            "react when it fits. When the user's latest message or your reply carries a " +
                "clear feeling — something funny, sad, impressive, warm, surprising, or worth " +
                "celebrating — end your reply with exactly one marker on its own at the very " +
                "end, like [react:❤️]. Plain factual exchanges need no marker."
    }
    return "Reaction instruction: $frequency Choose only from 👍 ❤️ 😂 😮 😢 🙏 🔥. " +
        "If none of them fits, add nothing at all after your last sentence. Never put the " +
        "marker anywhere except the very end of your reply, and never explain it. If the " +
        "user reacted to one of your messages, read what it means — a negative reaction " +
        "means they disagreed or did not like it — but treat it as a weak signal: the " +
        "user's own words carry more weight than a reaction, and refer to it only very " +
        "lightly, now and then."
}

/**
 * Idle rotation, one entry per 20 s tick in the chat. Rest is
 * the default and fills most of the rotation (9 of 12 ticks,
 * three minutes of every four); the other ticks are one small
 * look, one gentle idle life cycle and one sleepy nod, then
 * back to stillness. Dance and sing left the rotation: each
 * used to run a full 20 s tick, which is exactly the constant
 * movement the user asked to end (2026-12-26). The states stay
 * drawn for any future explicit use.
 */
val PIPO_IDLE_VARIANTS: List<PipoAnimation> = listOf(
    PipoAnimation.REST,
    PipoAnimation.REST,
    PipoAnimation.REST,
    PipoAnimation.IDLE_LOOK,
    PipoAnimation.REST,
    PipoAnimation.REST,
    PipoAnimation.REST,
    PipoAnimation.IDLE,
    PipoAnimation.REST,
    PipoAnimation.REST,
    PipoAnimation.IDLE_SLEEPY,
    PipoAnimation.REST,
)
