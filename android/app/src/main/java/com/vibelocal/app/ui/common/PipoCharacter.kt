package com.vibelocal.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.core.PipoAnimation
import com.vibelocal.app.core.isOneShot
import com.vibelocal.app.core.oneShotDurationMs
import com.vibelocal.app.ui.theme.kimiSoftShadow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** UI name for the shared character states (core/PipoAnimation.kt). */
typealias PipoState = PipoAnimation

/**
 * PIPO, the yellow chick with a leaf (art supplied by the owner,
 * animated spec in workspace/projects/vibe-character/SPEC.md).
 * All 17 built states are drawn here in Canvas, transform/opacity
 * only: animation values are read in the draw phase, so a tick
 * redraws just this small canvas and never recomposes the chat.
 * One-shot states (happy/laugh/sad/surprised/wave/wake) run from
 * their first frame each time [animationKey] changes; the caller
 * returns to the app-driven state after the one-shot duration.
 * Reduced motion = a still pose per state.
 *
 * [character] picks the colour variant each agent carries:
 * "pipo" (yellow), "pipo-mint", "pipo-rose", "pipo-sky".
 */
@Composable
fun PipoCharacter(
    state: PipoState,
    character: String = "pipo",
    animationKey: Long = 0L,
    onTap: (() -> Unit)? = null,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    var tapKey by remember { mutableLongStateOf(0L) }
    val tapProgress = remember { Animatable(1f) }
    LaunchedEffect(tapKey) {
        if (tapKey > 0L && !reducedMotion) {
            tapProgress.snapTo(0f)
            tapProgress.animateTo(1f, tween(550, easing = LinearEasing))
        }
    }
    val oneShotProgress = remember { Animatable(0f) }
    LaunchedEffect(state, animationKey, reducedMotion) {
        if (state.isOneShot && !reducedMotion) {
            oneShotProgress.snapTo(0f)
            oneShotProgress.animateTo(
                1f,
                tween(state.oneShotDurationMs.toInt(), easing = LinearEasing),
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "pipo")
    val cycleMs = when (state) {
        PipoState.IDLE -> 14_000
        PipoState.IDLE_LOOK -> 3_400
        PipoState.IDLE_DANCE -> 1_600
        PipoState.IDLE_SING -> 2_300
        PipoState.IDLE_SLEEPY -> 4_200
        PipoState.IDLE_CURIOUS -> 3_000
        PipoState.THINKING -> 3_800
        PipoState.SPEAKING -> 1_150
        PipoState.LISTENING -> 2_400
        PipoState.SLEEP -> 3_600
        PipoState.ERROR -> 900
        else -> 1_200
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
            ) {
                tapKey++
                onTap?.invoke()
            },
    ) {
        val t = when {
            reducedMotion -> 0.35f
            state.isOneShot -> oneShotProgress.value
            else -> phase
        }
        val wave = sin(t * 2f * PI.toFloat())
        val w = size.width
        val h = size.height

        // Ground shadow, synced to the hop so jumps read as jumps.
        val hop = when (state) {
            PipoState.HAPPY, PipoState.SURPRISED ->
                sin((t * PI).toFloat()).coerceAtLeast(0f) * h * 0.10f
            PipoState.LAUGH -> abs(sin(t * 4f * PI.toFloat())) * h * 0.045f
            PipoState.IDLE_DANCE -> abs(wave) * h * 0.055f
            PipoState.WAKE ->
                if (t < 0.22f) sin(t / 0.22f * PI.toFloat()) * h * 0.12f else 0f
            PipoState.SPEAKING -> abs(wave) * h * 0.030f
            PipoState.IDLE -> breathing(t) * h * 0.012f
            PipoState.SLEEP, PipoState.IDLE_SLEEPY -> wave * h * 0.008f
            PipoState.THINKING -> wave * h * 0.010f
            else -> wave * h * 0.014f
        }
        val shadowScale = (1f - hop / (h * 0.55f)).coerceIn(0.72f, 1f)
        drawOval(
            color = Color.Black.copy(alpha = 0.10f * shadowScale),
            topLeft = Offset(w * (0.5f - 0.30f * shadowScale), h * 0.945f),
            size = Size(w * 0.60f * shadowScale, h * 0.045f),
        )

        val tilt = when (state) {
            PipoState.THINKING -> -8f + sin(t * 4f * PI.toFloat()) * 3.5f
            PipoState.LISTENING -> 6f + wave * 1.5f
            PipoState.ERROR -> wave * 7f * (1f - t * 0.5f)
            PipoState.SLEEP -> 7f
            PipoState.IDLE_SLEEPY -> 4f + (nod(t) * 7f)
            PipoState.SAD -> 5f
            PipoState.LAUGH -> sin(t * 6f * PI.toFloat()) * 5f
            PipoState.IDLE_DANCE -> wave * 8f
            PipoState.IDLE_SING -> wave * 4f
            PipoState.IDLE_CURIOUS -> -6f
            PipoState.WAVE -> wave * 3f
            PipoState.WAKE ->
                if (t < 0.25f) -6f else sin((t - 0.25f) * 8f * PI.toFloat()) *
                    9f * (1f - t)
            PipoState.IDLE -> idleTilt(t)
            else -> wave * 1.5f
        }
        val leanX = when (state) {
            PipoState.IDLE_CURIOUS -> w * 0.035f
            PipoState.LISTENING -> w * 0.020f
            PipoState.IDLE_LOOK -> sin(t * 2f * PI.toFloat()) * w * 0.018f
            else -> 0f
        }
        val tapSquash = if (reducedMotion) {
            1f
        } else {
            val p = tapProgress.value
            1f - sin(p * PI.toFloat()) * 0.10f
        }
        val stateSquash = when (state) {
            PipoState.SURPRISED -> 1f + sin((t * PI).toFloat()) * 0.05f
            PipoState.SAD -> 0.96f
            PipoState.SLEEP -> 0.985f + wave * 0.008f
            else -> 1f
        }
        val squashY = tapSquash * stateSquash

        translate(left = leanX, top = -hop) {
            rotate(degrees = tilt, pivot = Offset(w / 2f, h * 0.92f)) {
                scale(
                    scaleX = 2f - squashY,
                    scaleY = squashY,
                    pivot = Offset(w / 2f, h),
                ) {
                    drawPipoBody(
                        state = state,
                        t = t,
                        wave = wave,
                        bodyTop = bodyTop,
                        bodyBottom = bodyBottom,
                        outline = outline,
                        reducedMotion = reducedMotion,
                    )
                }
            }
        }
        drawPipoAccents(state, t, outline, reducedMotion)
    }
}

/** Slow breathing envelope for the 14 s idle life cycle. */
private fun breathing(t: Float): Float = sin(t * 8f * PI.toFloat())

/** Idle: glance, blink, a yawn near 9-11 s, then a stretch. */
private fun idleTilt(t: Float): Float = when {
    t in 0.62f..0.80f -> -7f * sin((t - 0.62f) / 0.18f * PI.toFloat())
    t in 0.84f..0.94f -> 4f * sin((t - 0.84f) / 0.10f * PI.toFloat())
    else -> sin(t * 4f * PI.toFloat()) * 1.2f
}

private fun nod(t: Float): Float =
    if (t in 0.55f..0.85f) sin((t - 0.55f) / 0.30f * PI.toFloat()) else 0f

private fun DrawScope.drawPipoBody(
    state: PipoState,
    t: Float,
    wave: Float,
    bodyTop: Color,
    bodyBottom: Color,
    outline: Color,
    reducedMotion: Boolean,
) {
    val w = size.width
    val h = size.height
    // Leaf on top, swaying a little behind the head motion.
    val leafSway = if (reducedMotion) 0f else wave * w * 0.012f
    val leaf = Path().apply {
        moveTo(w * 0.52f, h * 0.16f)
        cubicTo(
            w * 0.55f + leafSway, h * 0.02f,
            w * 0.78f + leafSway, h * 0.0f,
            w * 0.86f + leafSway, h * 0.06f,
        )
        cubicTo(w * 0.80f, h * 0.20f, w * 0.62f, h * 0.24f, w * 0.52f, h * 0.16f)
        close()
    }
    drawPath(
        leaf,
        brush = Brush.linearGradient(listOf(Color(0xFFBCE36B), Color(0xFF76A83A))),
    )
    drawPath(leaf, color = outline, style = Stroke(width = w * 0.022f))

    // Feet: tap while dancing, kick while laughing.
    val footLift = when (state) {
        PipoState.IDLE_DANCE -> abs(wave) * h * 0.03f
        PipoState.LAUGH -> abs(sin(t * 4f * PI.toFloat())) * h * 0.025f
        else -> 0f
    }
    listOf(0.36f to footLift, 0.64f to (h * 0.03f - footLift).coerceAtLeast(0f))
        .forEach { (fx, lift) ->
            drawLine(
                color = Color(0xFFF2913B),
                start = Offset(w * fx, h * 0.94f - lift),
                end = Offset(w * (fx - 0.045f), h * 0.985f - lift),
                strokeWidth = w * 0.030f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xFFF2913B),
                start = Offset(w * fx, h * 0.94f - lift),
                end = Offset(w * (fx + 0.045f), h * 0.985f - lift),
                strokeWidth = w * 0.030f,
                cap = StrokeCap.Round,
            )
        }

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
    // Belly, breathing with the body.
    val belly = 1f + if (reducedMotion) 0f else breathing(t) * 0.012f
    drawOval(
        color = Color(0xFFFFFDF0).copy(alpha = 0.85f),
        topLeft = Offset(w * (0.5f - 0.20f * belly), h * 0.58f),
        size = Size(w * 0.40f * belly, h * 0.34f),
    )

    // Side wings. The raised wing is a closed shape beside the
    // head, drawn after the body so it never falls behind it
    // (owner feedback on the animated SVG, 2026-12-21).
    val wingFlap = when (state) {
        PipoState.HAPPY, PipoState.LAUGH ->
            sin(t * 6f * PI.toFloat()) * h * 0.035f
        PipoState.IDLE_DANCE -> wave * h * 0.04f
        else -> 0f
    }
    drawOval(
        color = bodyBottom,
        topLeft = Offset(w * 0.02f, h * 0.52f - wingFlap),
        size = Size(w * 0.20f, h * 0.30f),
    )
    drawOval(
        color = outline,
        topLeft = Offset(w * 0.02f, h * 0.52f - wingFlap),
        size = Size(w * 0.20f, h * 0.30f),
        style = Stroke(width = w * 0.018f),
    )
    val raisedWing = state == PipoState.WAVE || state == PipoState.THINKING ||
        (state == PipoState.IDLE && t in 0.62f..0.80f)
    if (raisedWing) {
        val waveSwing = if (state == PipoState.WAVE && !reducedMotion) {
            sin(t * 6f * PI.toFloat()) * w * 0.035f
        } else {
            0f
        }
        val wing = Path().apply {
            moveTo(w * 0.82f, h * 0.58f)
            cubicTo(
                w * 0.98f + waveSwing, h * 0.42f,
                w * 1.0f + waveSwing, h * 0.20f,
                w * 0.90f + waveSwing, h * 0.14f,
            )
            cubicTo(
                w * 0.80f + waveSwing, h * 0.10f,
                w * 0.76f, h * 0.30f,
                w * 0.74f, h * 0.46f,
            )
            cubicTo(w * 0.74f, h * 0.56f, w * 0.78f, h * 0.60f, w * 0.82f, h * 0.58f)
            close()
        }
        drawPath(wing, color = bodyBottom)
        drawPath(wing, color = outline, style = Stroke(width = w * 0.020f))
    } else {
        drawOval(
            color = bodyBottom,
            topLeft = Offset(w * 0.78f, h * 0.52f + wingFlap),
            size = Size(w * 0.20f, h * 0.30f),
        )
        drawOval(
            color = outline,
            topLeft = Offset(w * 0.78f, h * 0.52f + wingFlap),
            size = Size(w * 0.20f, h * 0.30f),
            style = Stroke(width = w * 0.018f),
        )
    }

    // Cheeks, pulsing while happy/laughing/singing.
    val cheekPulse = when (state) {
        PipoState.HAPPY, PipoState.LAUGH, PipoState.IDLE_SING ->
            1f + abs(wave) * 0.25f
        else -> 1f
    }
    drawCircle(
        Color(0xFFF68C7D).copy(alpha = 0.8f),
        w * 0.075f * cheekPulse,
        Offset(w * 0.24f, h * 0.55f),
    )
    drawCircle(
        Color(0xFFF68C7D).copy(alpha = 0.8f),
        w * 0.075f * cheekPulse,
        Offset(w * 0.76f, h * 0.55f),
    )

    drawPipoEyes(state, t, outline, reducedMotion)

    // Sad tear: grows at the eye, slides down the cheek.
    if (state == PipoState.SAD && !reducedMotion) {
        val tearT = ((t - 0.25f) / 0.55f).coerceIn(0f, 1f)
        if (tearT > 0f) {
            val tear = Path().apply {
                val cx = w * 0.68f
                val cy = h * (0.50f + tearT * 0.22f)
                val r = w * 0.035f * (0.6f + tearT * 0.4f)
                moveTo(cx, cy - r * 1.7f)
                cubicTo(cx + r, cy - r * 0.4f, cx + r, cy + r * 0.7f, cx, cy + r)
                cubicTo(cx - r, cy + r * 0.7f, cx - r, cy - r * 0.4f, cx, cy - r * 1.7f)
                close()
            }
            drawPath(tear, color = Color(0xFF7FC4E8).copy(alpha = 0.9f))
        }
    }

    // Beak: speaking rhythm with pauses, laugh/sing/yawn openings.
    val open = when {
        reducedMotion -> 0.25f
        state == PipoState.SPEAKING -> {
            val beat = (t * 3f) % 1f
            if (beat < 0.55f) 0.25f + sin(beat / 0.55f * PI.toFloat()) * 0.75f
            else 0.25f
        }
        state == PipoState.LAUGH -> 0.55f + abs(sin(t * 6f * PI.toFloat())) * 0.55f
        state == PipoState.IDLE_SING -> 0.35f + abs(wave) * 0.55f
        state == PipoState.SURPRISED -> 0.85f
        state == PipoState.SAD -> 0.12f
        state == PipoState.IDLE && t in 0.62f..0.80f ->
            sin((t - 0.62f) / 0.18f * PI.toFloat()) * 0.95f + 0.15f
        state == PipoState.IDLE_SLEEPY -> 0.2f + nod(t) * 0.5f
        else -> 0.25f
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

private fun DrawScope.drawPipoEyes(
    state: PipoState,
    t: Float,
    outline: Color,
    reducedMotion: Boolean,
) {
    val w = size.width
    val h = size.height
    val blink = !reducedMotion && when (state) {
        PipoState.IDLE -> t in 0.30f..0.335f || t in 0.62f..0.72f
        PipoState.IDLE_LOOK, PipoState.IDLE_CURIOUS -> t in 0.88f..0.94f
        PipoState.LISTENING -> t in 0.90f..0.95f
        else -> false
    }
    val closed = blink || state == PipoState.SLEEP ||
        state == PipoState.HAPPY || state == PipoState.LAUGH ||
        (state == PipoState.IDLE_SLEEPY && nod(t) > 0.45f)
    val dizzy = state == PipoState.WAKE && t in 0.25f..0.75f
    val eyeDx = when (state) {
        PipoState.THINKING -> sin(t * 4f * PI.toFloat()) * w * 0.022f
        PipoState.IDLE_LOOK -> sin(t * 2f * PI.toFloat()) * w * 0.030f
        PipoState.IDLE_CURIOUS -> w * 0.018f
        PipoState.LISTENING -> -w * 0.012f
        else -> 0f
    }
    val eyeDy = when (state) {
        PipoState.THINKING -> -h * 0.022f
        PipoState.SAD -> h * 0.014f
        PipoState.IDLE_SLEEPY -> nod(t) * h * 0.012f
        else -> 0f
    }
    listOf(w * 0.36f, w * 0.64f).forEach { ex ->
        when {
            dizzy -> {
                val r = w * 0.045f
                drawLine(
                    outline,
                    Offset(ex - r, h * 0.44f - r),
                    Offset(ex + r, h * 0.44f + r),
                    strokeWidth = w * 0.026f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    outline,
                    Offset(ex - r, h * 0.44f + r),
                    Offset(ex + r, h * 0.44f - r),
                    strokeWidth = w * 0.026f,
                    cap = StrokeCap.Round,
                )
            }
            closed -> {
                // Happy/laugh eyes arc up; sleep/blink stay flat.
                val arc = if (state == PipoState.HAPPY ||
                    state == PipoState.LAUGH
                ) {
                    h * 0.035f
                } else {
                    0f
                }
                val eye = Path().apply {
                    moveTo(ex - w * 0.055f, h * 0.44f + eyeDy)
                    quadraticTo(
                        ex, h * 0.44f + eyeDy - arc,
                        ex + w * 0.055f, h * 0.44f + eyeDy,
                    )
                }
                drawPath(
                    eye,
                    color = outline,
                    style = Stroke(width = w * 0.028f, cap = StrokeCap.Round),
                )
            }
            else -> {
                val eyeH = if (state == PipoState.SURPRISED ||
                    (state == PipoState.WAKE && t < 0.25f)
                ) {
                    h * 0.17f
                } else {
                    h * 0.13f
                }
                drawOval(
                    color = outline,
                    topLeft = Offset(ex - w * 0.045f + eyeDx, h * 0.44f - eyeH / 2f + eyeDy),
                    size = Size(w * 0.09f, eyeH),
                )
                drawCircle(
                    Color.White,
                    w * 0.018f,
                    Offset(ex + w * 0.015f + eyeDx, h * 0.415f + eyeDy),
                )
            }
        }
    }
    // Sad brows.
    if (state == PipoState.SAD) {
        drawLine(
            outline,
            Offset(w * 0.29f, h * 0.32f),
            Offset(w * 0.42f, h * 0.355f),
            strokeWidth = w * 0.022f,
            cap = StrokeCap.Round,
        )
        drawLine(
            outline,
            Offset(w * 0.71f, h * 0.32f),
            Offset(w * 0.58f, h * 0.355f),
            strokeWidth = w * 0.022f,
            cap = StrokeCap.Round,
        )
    }
}

/** Accents drawn by code: Zzz, notes, question, heart, stars, dots. */
private fun DrawScope.drawPipoAccents(
    state: PipoState,
    t: Float,
    outline: Color,
    reducedMotion: Boolean,
) {
    val w = size.width
    val h = size.height
    when (state) {
        PipoState.SLEEP, PipoState.IDLE_SLEEPY -> {
            // Small Zzz drifting up from the head; the big capsule
            // Zzz and the rising-z field stay where they were.
            for (i in 0..2) {
                val p = if (reducedMotion) {
                    i / 3f
                } else {
                    (t + i / 3f) % 1f
                }
                val s = w * (0.055f + i * 0.022f)
                val x = w * 0.78f + p * w * 0.10f
                val y = h * 0.30f - p * h * 0.24f
                drawZ(x, y, s, outline.copy(alpha = (1f - p) * 0.85f))
            }
        }
        PipoState.WAKE -> {
            // Zzz scatter on the startle, stars while dizzy.
            if (t < 0.45f) {
                val p = t / 0.45f
                listOf(-1f, 0f, 1f).forEachIndexed { i, dir ->
                    drawZ(
                        w * 0.5f + dir * p * w * 0.34f,
                        h * 0.16f - p * h * 0.10f + i * h * 0.015f,
                        w * 0.06f,
                        outline.copy(alpha = (1f - p) * 0.9f),
                    )
                }
            }
            if (t in 0.25f..0.85f) {
                for (i in 0..2) {
                    val a = t * 4f * PI.toFloat() + i * 2.1f
                    drawStar(
                        Offset(
                            w * 0.5f + cos(a) * w * 0.34f,
                            h * 0.20f + sin(a) * h * 0.07f,
                        ),
                        w * 0.035f,
                        Color(0xFFF0B44A),
                    )
                }
            }
        }
        PipoState.THINKING -> {
            // Thought dots climbing to the upper right; the last
            // beat of the cycle is the "aha" hop in the body.
            for (i in 0..2) {
                val p = if (reducedMotion) 0.6f else (t * 1.4f + i * 0.22f) % 1f
                drawCircle(
                    color = outline.copy(alpha = 0.25f + p * 0.55f),
                    radius = w * (0.020f + i * 0.012f),
                    center = Offset(
                        w * (0.80f + i * 0.07f),
                        h * (0.30f - i * 0.09f) - p * h * 0.02f,
                    ),
                )
            }
        }
        PipoState.IDLE_SING, PipoState.IDLE_DANCE -> {
            for (i in 0..1) {
                val p = if (reducedMotion) 0.4f else (t + i * 0.5f) % 1f
                val x = w * (0.82f + i * 0.08f)
                val y = h * 0.34f - p * h * 0.26f
                val alpha = (1f - p) * 0.9f
                drawCircle(
                    Color(0xFF76A83A).copy(alpha = alpha),
                    w * 0.032f,
                    Offset(x, y),
                )
                drawLine(
                    Color(0xFF76A83A).copy(alpha = alpha),
                    Offset(x + w * 0.030f, y),
                    Offset(x + w * 0.030f, y - h * 0.11f),
                    strokeWidth = w * 0.016f,
                    cap = StrokeCap.Round,
                )
            }
        }
        PipoState.IDLE_CURIOUS -> {
            // Question mark: arc plus dot, bobbing.
            val bob = if (reducedMotion) 0f else sin(t * 2f * PI.toFloat()) * h * 0.02f
            val cx = w * 0.86f
            val cy = h * 0.16f + bob
            val arc = Path().apply {
                moveTo(cx - w * 0.045f, cy)
                cubicTo(
                    cx - w * 0.045f, cy - h * 0.07f,
                    cx + w * 0.055f, cy - h * 0.07f,
                    cx + w * 0.045f, cy - h * 0.01f,
                )
                cubicTo(
                    cx + w * 0.035f, cy + h * 0.03f,
                    cx, cy + h * 0.035f,
                    cx, cy + h * 0.07f,
                )
            }
            drawPath(
                arc,
                color = outline.copy(alpha = 0.8f),
                style = Stroke(width = w * 0.024f, cap = StrokeCap.Round),
            )
            drawCircle(outline.copy(alpha = 0.8f), w * 0.016f, Offset(cx, cy + h * 0.115f))
        }
        PipoState.HAPPY -> {
            val p = if (reducedMotion) 0.4f else t
            val heart = Path().apply {
                val cx = w * 0.84f
                val cy = h * (0.30f - p * 0.14f)
                val s = w * 0.055f
                moveTo(cx, cy + s * 1.1f)
                cubicTo(cx - s * 1.6f, cy - s * 0.2f, cx - s * 0.7f, cy - s * 1.3f, cx, cy - s * 0.35f)
                cubicTo(cx + s * 0.7f, cy - s * 1.3f, cx + s * 1.6f, cy - s * 0.2f, cx, cy + s * 1.1f)
                close()
            }
            drawPath(
                heart,
                color = Color(0xFFF2688A).copy(alpha = (1f - p * 0.6f).coerceIn(0f, 1f)),
            )
        }
        PipoState.SURPRISED -> {
            for (i in 0..3) {
                val a = i * PI.toFloat() / 2f + 0.6f
                val r1 = w * 0.40f
                val r2 = w * (0.46f + t * 0.05f)
                drawLine(
                    Color(0xFFF0B44A).copy(alpha = (1f - t).coerceIn(0f, 1f)),
                    Offset(w * 0.5f + cos(a) * r1, h * 0.42f + sin(a) * r1),
                    Offset(w * 0.5f + cos(a) * r2, h * 0.42f + sin(a) * r2),
                    strokeWidth = w * 0.022f,
                    cap = StrokeCap.Round,
                )
            }
        }
        else -> Unit
    }
}

private fun DrawScope.drawZ(x: Float, y: Float, s: Float, color: Color) {
    val path = Path().apply {
        moveTo(x - s / 2f, y - s / 2f)
        lineTo(x + s / 2f, y - s / 2f)
        lineTo(x - s / 2f, y + s / 2f)
        lineTo(x + s / 2f, y + s / 2f)
    }
    drawPath(
        path,
        color = color,
        style = Stroke(width = s * 0.22f, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawStar(center: Offset, r: Float, color: Color) {
    drawLine(
        color,
        Offset(center.x - r, center.y),
        Offset(center.x + r, center.y),
        strokeWidth = r * 0.45f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color,
        Offset(center.x, center.y - r),
        Offset(center.x, center.y + r),
        strokeWidth = r * 0.45f,
        cap = StrokeCap.Round,
    )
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
    animationKey: Long = 0L,
    onTap: (() -> Unit)? = null,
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
                animationKey = animationKey,
                onTap = onTap,
                contentDescription = contentDescription,
                modifier = Modifier.size(shownDiameter * 0.8f),
            )
        }
    }
}
