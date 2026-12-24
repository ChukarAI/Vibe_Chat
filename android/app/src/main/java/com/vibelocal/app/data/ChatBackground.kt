package com.vibelocal.app.data

/**
 * Chat background dressing (Settings -> Customization, user
 * 2026-12-14). Everything here is OFF / plain by default: the
 * default background stays the clean surface, and nothing
 * animated runs in a chat unless the user opts in — the CPU
 * belongs to the model.
 *
 * - [particlesAlwaysOn]: the rising shapes that normally live
 *   on the empty home stay up behind the whole chat.
 * - [particleShape]: what rises — nothing at all ([ParticleShape.NONE],
 *   the only way to silence the empty-home field too), the
 *   original dots, hearts, or the four-point star from the
 *   middle of the VL logo.
 *   When the model falls asleep the shapes become the rising
 *   "z" field; on wake the z's fall and, a beat later, the
 *   shapes rise back in from the bottom.
 * - [pattern]: a single vector motif tiled over the chat
 *   background (drawn once, no clock — a static Canvas), in
 *   [patternColor] (null = follow the chat theme) at low
 *   opacity so bubbles never fight it.
 */
enum class ParticleShape {
    NONE,
    CIRCLE,
    HEART,
    STAR,
}

/** Tiled single-motif vector patterns; NONE is the plain default. */
enum class BackgroundPattern {
    NONE,
    ARCS,
    SEMICIRCLES,
    SCALLOPS,
    SPARKS,
}

data class ChatBackgroundSettings(
    val particlesAlwaysOn: Boolean = false,
    val particleShape: ParticleShape = ParticleShape.CIRCLE,
    val pattern: BackgroundPattern = BackgroundPattern.NONE,
    /** Null follows the chat theme accent. */
    val patternColor: AccentColor? = null,
)
