package com.vibelocal.app.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.ui.theme.kimiSoftShadow
import kotlin.math.PI
import kotlin.math.sin

/** App-driven PIPO states (deterministic, zero model tokens). */
enum class PipoState { IDLE, LISTENING, THINKING, SPEAKING, SLEEP, ERROR }

/**
 * PIPO, the yellow chick with a leaf (art supplied by the owner,
 * animated spec in workspace/projects/vibe-character/SPEC.md).
 * Drawn in Canvas with transform/opacity only: the animation value
 * is read in the draw phase, so a tick redraws just this small
 * canvas and never recomposes the chat. Reduced motion = still.
 *
 * [character] picks the colour variant each agent carries:
 * "pipo" (yellow), "pipo-mint", "pipo-rose", "pipo-sky".
 */
@Composable
fun PipoCharacter(
    state: PipoState,
    character: String = "pipo",
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    var tapped by remember { mutableStateOf(0) }
    val transition = rememberInfiniteTransition(label = "pipo")
    val cycleMs = when (state) {
        PipoState.THINKING -> 1600
        PipoState.SPEAKING -> 700
        PipoState.LISTENING -> 1200
        PipoState.SLEEP -> 3600
        PipoState.ERROR -> 900
        PipoState.IDLE -> 3400
    }
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(cycleMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pipoPhase",
    )
    val bodyTop: Color
    val bodyBottom: Color
    when (character) {
        "pipo-mint" -> { bodyTop = Color(0xFFD8F5DC); bodyBottom = Color(0xFF7FCB8F) }
        "pipo-rose" -> { bodyTop = Color(0xFFFFE3EC); bodyBottom = Color(0xFFF49AC1) }
        "pipo-sky" -> { bodyTop = Color(0xFFDFF2FF); bodyBottom = Color(0xFF8FC7EE) }
        else -> { bodyTop = Color(0xFFFFF0A8); bodyBottom = Color(0xFFF0B44A) }
    }
    val outline = Color(0xFF55331B)
    Canvas(
        modifier = modifier
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { tapped++ },
    ) {
        val t = if (reducedMotion) 0f else phase
        val wave = sin(t * 2f * PI.toFloat())
        val bounce = when (state) {
            PipoState.SPEAKING -> kotlin.math.abs(wave) * size.height * 0.045f
            PipoState.THINKING -> wave * size.height * 0.012f
            PipoState.SLEEP -> wave * size.height * 0.008f
            else -> wave * size.height * 0.015f
        }
        val tilt = when (state) {
            PipoState.THINKING -> -7f + wave * 3f
            PipoState.LISTENING -> 5f
            PipoState.ERROR -> wave * 6f
            PipoState.SLEEP -> 6f
            else -> wave * 1.5f
        }
        val squash = if (tapped % 2 == 1 && !reducedMotion) 0.94f else 1f
        val w = size.width
        val h = size.height
        translate(top = -bounce) {
            rotate(degrees = tilt, pivot = Offset(w / 2f, h * 0.92f)) {
                scale(scaleX = 2f - squash, scaleY = squash, pivot = Offset(w / 2f, h)) {
                    // Leaf on top.
                    val leaf = Path().apply {
                        moveTo(w * 0.52f, h * 0.16f)
                        cubicTo(w * 0.55f, h * 0.02f, w * 0.78f, h * 0.0f, w * 0.86f, h * 0.06f)
                        cubicTo(w * 0.80f, h * 0.20f, w * 0.62f, h * 0.24f, w * 0.52f, h * 0.16f)
                        close()
                    }
                    drawPath(
                        leaf,
                        brush = Brush.linearGradient(
                            listOf(Color(0xFFBCE36B), Color(0xFF76A83A)),
                        ),
                    )
                    drawPath(leaf, color = outline, style = Stroke(width = w * 0.022f))
                    // Body: one round chick.
                    drawOval(
                        brush = Brush.verticalGradient(listOf(bodyTop, bodyBottom)),
                        topLeft = Offset(w * 0.08f, h * 0.14f),
                        size = Size(w * 0.84f, h * 0.84f),
                    )
                    drawOval(
                        color = outline,
                        topLeft = Offset(w * 0.08f, h * 0.14f),
                        size = Size(w * 0.84f, h * 0.84f),
                        style = Stroke(width = w * 0.024f),
                    )
                    // Belly.
                    drawOval(
                        color = Color(0xFFFFFDF0).copy(alpha = 0.85f),
                        topLeft = Offset(w * 0.30f, h * 0.58f),
                        size = Size(w * 0.40f, h * 0.34f),
                    )
                    // Wings.
                    drawOval(
                        color = bodyBottom,
                        topLeft = Offset(w * 0.02f, h * 0.52f),
                        size = Size(w * 0.20f, h * 0.30f),
                    )
                    drawOval(
                        color = bodyBottom,
                        topLeft = Offset(w * 0.78f, h * 0.52f),
                        size = Size(w * 0.20f, h * 0.30f),
                    )
                    // Cheeks.
                    drawCircle(Color(0xFFF68C7D).copy(alpha = 0.8f), w * 0.075f, Offset(w * 0.24f, h * 0.55f))
                    drawCircle(Color(0xFFF68C7D).copy(alpha = 0.8f), w * 0.075f, Offset(w * 0.76f, h * 0.55f))
                    // Eyes: closed in sleep, blink slice in idle,
                    // looking up-side while thinking.
                    val blink = state == PipoState.IDLE && !reducedMotion && t in 0.92f..0.97f
                    val eyeDy = if (state == PipoState.THINKING) -h * 0.02f else 0f
                    val eyeDx = if (state == PipoState.THINKING) w * 0.02f else 0f
                    listOf(w * 0.36f, w * 0.64f).forEach { ex ->
                        if (state == PipoState.SLEEP || blink) {
                            drawLine(
                                color = outline,
                                start = Offset(ex - w * 0.055f, h * 0.44f + eyeDy),
                                end = Offset(ex + w * 0.055f, h * 0.44f + eyeDy),
                                strokeWidth = w * 0.028f,
                            )
                        } else {
                            drawOval(
                                color = outline,
                                topLeft = Offset(ex - w * 0.045f + eyeDx, h * 0.38f + eyeDy),
                                size = Size(w * 0.09f, h * 0.13f),
                            )
                            drawCircle(
                                Color.White,
                                w * 0.018f,
                                Offset(ex + w * 0.015f + eyeDx, h * 0.415f + eyeDy),
                            )
                        }
                    }
                    // Beak: opens while speaking.
                    val open = if (state == PipoState.SPEAKING && !reducedMotion) {
                        (kotlin.math.abs(wave) * 0.5f + 0.2f)
                    } else {
                        0.25f
                    }
                    val beak = Path().apply {
                        moveTo(w * 0.42f, h * 0.52f)
                        lineTo(w * 0.58f, h * 0.52f)
                        lineTo(w * 0.50f, h * (0.52f + 0.10f * open + 0.03f))
                        close()
                    }
                    drawPath(beak, color = Color(0xFFF2913B))
                    drawPath(beak, color = outline, style = Stroke(width = w * 0.02f))
                }
            }
        }
    }
}


/**
 * PIPO inside its circle: the disc the character lives in at
 * the top of the chat (like the Muse / dots avatar circle).
 * [diameter] is the circle size the user picks in Settings ->
 * Customization; the character scales inside it, inset so the
 * leaf and wings stay within the ring. The Customization
 * preview wears this exact circle at the exact diameter but
 * empty ([showCharacter] = false, user 2026-12-21); the chat
 * top bar keeps PIPO inside it.
 */
@Composable
fun PipoCircle(
    state: PipoState = PipoState.IDLE,
    character: String = "pipo",
    diameter: Dp,
    ring: Color,
    showCharacter: Boolean = true,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val shownDiameter by animateDpAsState(
        targetValue = diameter,
        animationSpec = if (reducedMotion) snap() else tween(280),
        label = "pipoCircleSize",
    )
    Box(
        modifier = modifier
            .size(shownDiameter)
            .then(kimiSoftShadow(CircleShape, elevation = 18.dp, strength = 1.2f))
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .border(2.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (showCharacter) {
            PipoCharacter(
                state = state,
                character = character,
                contentDescription = contentDescription,
                modifier = Modifier.size(shownDiameter * 0.8f),
            )
        }
    }
}
