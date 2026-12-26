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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.vector.PathParser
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

private fun pipoCycleMs(state: PipoState): Int = when (state) {
    PipoState.REST -> 24_000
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

/**
 * The animation clock shared by the body canvas and the accent
 * overlay canvas, so both read the same t in the draw phase
 * and a tick redraws only those small canvases. One-shot
 * states run from their first frame each time [animationKey]
 * changes; looping states ride the infinite transition.
 */
@Composable
private fun rememberPipoPhase(
    state: PipoState,
    animationKey: Long,
    reducedMotion: Boolean,
): State<Float> {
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
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(pipoCycleMs(state), easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pipoPhase",
    )
    return remember(state, reducedMotion) {
        derivedStateOf {
            when {
                reducedMotion -> 0.35f
                state.isOneShot -> oneShotProgress.value
                else -> phase.value
            }
        }
    }
}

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
 *
 * [drawAccents] = false leaves the head symbols (thinking
 * dots, heart, Zzz, notes, question, burst, wake stars) to
 * [PipoAccentOverlay], which PipoCircle places in front of
 * the circle so the ring clip cannot mask them.
 */
@Composable
fun PipoCharacter(
    state: PipoState,
    character: String = "pipo",
    animationKey: Long = 0L,
    onTap: (() -> Unit)? = null,
    contentDescription: String? = null,
    drawAccents: Boolean = true,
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
    val phaseState = rememberPipoPhase(state, animationKey, reducedMotion)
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
        val t = phaseState.value
        val wave = sin(t * 2f * PI.toFloat())
        val w = size.width
        val h = size.height

        // Ground shadow, synced to the hop so jumps read as jumps.
        val hop = when (state) {
            PipoState.HAPPY, PipoState.SURPRISED ->
                sin((t * PI).toFloat()).coerceAtLeast(0f) * h * 0.10f
            PipoState.LAUGH -> abs(sin(t * 4f * PI.toFloat())) * h * 0.045f
            PipoState.IDLE_DANCE -> abs(wave) * h * 0.016f
            PipoState.WAKE ->
                if (t < 0.22f) sin(t / 0.22f * PI.toFloat()) * h * 0.12f else 0f
            // Rest and speaking keep the body still: rest is
            // stillness itself, and while talking only the beak
            // moves at its natural cadence (user 2026-12-26).
            PipoState.REST, PipoState.SPEAKING, PipoState.LISTENING -> 0f
            PipoState.IDLE -> breathing(t) * h * 0.002f
            PipoState.SLEEP, PipoState.IDLE_SLEEPY -> wave * h * 0.004f
            PipoState.THINKING -> wave * h * 0.004f
            else -> wave * h * 0.006f
        }
        val shadowScale = (1f - hop / (h * 0.55f)).coerceIn(0.72f, 1f)
        drawOval(
            color = Color.Black.copy(alpha = 0.10f * shadowScale),
            topLeft = Offset(w * (0.5f - 0.30f * shadowScale), h * 0.945f),
            size = Size(w * 0.60f * shadowScale, h * 0.045f),
        )

        val tilt = when (state) {
            PipoState.THINKING -> -4f + sin(t * 4f * PI.toFloat()) * 0.8f
            PipoState.LISTENING -> 5f + wave * 0.5f
            PipoState.ERROR -> wave * 7f * (1f - t * 0.5f)
            PipoState.SLEEP -> 7f
            PipoState.IDLE_SLEEPY -> 3f + (nod(t) * 3.5f)
            PipoState.SAD -> 5f
            PipoState.LAUGH -> sin(t * 6f * PI.toFloat()) * 5f
            PipoState.IDLE_DANCE -> wave * 2.5f
            PipoState.IDLE_SING -> wave * 1f
            PipoState.IDLE_CURIOUS -> -4f
            // No head bob while talking: body still, beak only.
            PipoState.SPEAKING -> 0f
            PipoState.WAVE -> wave * 3f
            PipoState.WAKE ->
                if (t < 0.25f) -6f else sin((t - 0.25f) * 8f * PI.toFloat()) *
                    9f * (1f - t)
            PipoState.REST -> restTilt(t)
            PipoState.IDLE -> idleTilt(t)
            else -> wave * 0.7f
        }
        val leanX = when (state) {
            PipoState.IDLE_CURIOUS -> w * 0.020f
            PipoState.LISTENING -> w * 0.012f
            PipoState.IDLE_LOOK -> sin(t * 2f * PI.toFloat()) * w * 0.010f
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
            // Rest breathes at the edge of perception: three
            // slow breaths across the 24 s cycle, a quarter
            // percent of height, nothing else moving.
            PipoState.REST -> 1f + sin(t * 6f * PI.toFloat()) * 0.0025f
            PipoState.SLEEP -> 0.99f + wave * 0.004f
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
        if (drawAccents) {
            drawPipoAccents(state, t, outline, reducedMotion)
        }
    }
}

/** Slow breathing envelope for the 14 s idle life cycle. */
private fun breathing(t: Float): Float = sin(t * 8f * PI.toFloat())

/**
 * Idle life cycle, calmed: still except one small yawn tilt
 * near 9-11 s and a smaller stretch after it. The continuous
 * half-degree sway it used to carry is gone.
 */
private fun idleTilt(t: Float): Float = when {
    t in 0.62f..0.80f -> -2.5f * sin((t - 0.62f) / 0.18f * PI.toFloat())
    t in 0.84f..0.94f -> 1.5f * sin((t - 0.84f) / 0.10f * PI.toFloat())
    else -> 0f
}

/**
 * Rest: motionless for almost the whole 24 s cycle. Once, near
 * the middle, a single tiny tilt of just over a degree rises
 * and settles over about 1.7 s, paired with the small glance
 * in the eyes; blinks are the only other sign of life.
 */
private fun restTilt(t: Float): Float =
    if (t in 0.45f..0.52f) {
        1.2f * sin((t - 0.45f) / 0.07f * PI.toFloat())
    } else {
        0f
    }

private fun nod(t: Float): Float =
    if (t in 0.55f..0.85f) sin((t - 0.55f) / 0.30f * PI.toFloat()) else 0f

// Exact original PIPO geometry from
// workspace/projects/vibe-character/pipo-animated.svg.
// Do not redraw or alter these paths: animation is transform
// only, exactly as the source art contract requires.
private fun svgPath(data: String): Path =
    PathParser().parsePathString(data).toPath()

private val PIPO_FOOT_L = svgPath(
    "M -38,118 C -58,120 -82,126 -85,137 C -87,144 -74,146 -64,142 C -69,149 -67,156 -58,156 C -47,156 -32,144 -23,131 Z",
)
private val PIPO_FOOT_R = svgPath(
    "M 38,118 C 58,120 82,126 85,137 C 87,144 74,146 64,142 C 69,149 67,156 58,156 C 47,156 32,144 23,131 Z",
)
private val PIPO_WING_L = svgPath(
    "M -68,-14 C -102,6 -124,46 -120,70 C -117,82 -101,82 -88,68 C -79,59 -69,36 -62,16",
)
private val PIPO_WING_R = svgPath(
    "M 68,-14 C 102,6 124,46 120,70 C 117,82 101,82 88,68 C 79,59 69,36 62,16",
)
private val PIPO_WING_R_TOP = svgPath(
    "M 78,6 C 108,-4 128,-40 126,-84 C 124,-112 112,-134 99,-129 C 87,-124 83,-90 83,-52 C 83,-28 84,-6 78,6 Z",
)
private val PIPO_BODY = svgPath(
    "M 0,-174 C 58,-174 96,-134 98,-86 C 108,-74 109,-50 97,-33 C 90,-23 80,-18 68,-14 C 89,11 98,47 92,82 C 85,120 50,138 0,138 C -50,138 -85,120 -92,82 C -98,47 -89,11 -68,-14 C -80,-18 -90,-23 -97,-33 C -109,-50 -108,-74 -98,-86 C -96,-134 -58,-174 0,-174 Z",
)
private val PIPO_LEAF_L = svgPath(
    "M -2,-4 C -16,-26 -38,-32 -52,-27 C -49,-10 -32,3 -4,0 Z",
)
private val PIPO_LEAF_L_VEIN = svgPath("M -7,-4 Q -25,-16 -41,-21")
private val PIPO_LEAF_R = svgPath(
    "M 2,-6 C 14,-35 40,-43 56,-38 C 53,-15 32,2 4,1 Z",
)
private val PIPO_LEAF_R_VEIN = svgPath("M 7,-4 Q 27,-20 45,-29")
private val PIPO_STEM = svgPath(
    "M -4.5,14 L -4.5,-5 Q 0,-10 4.5,-5 L 4.5,14 Z",
)
private val PIPO_BEAK_BOT = svgPath("M -20,20 C -12,34 12,34 20,20 Z")
private val PIPO_BEAK_TOP = svgPath(
    "M -24,19 C -12,5 12,5 24,19 C 11,26 -11,26 -24,19 Z",
)
private val PIPO_EYES_HAPPY = svgPath("M -48,3 Q -36,-11 -24,3 M 24,3 Q 36,-11 48,3")
private val PIPO_EYES_SLEEP = svgPath("M -48,-3 Q -36,8 -24,-3 M 24,-3 Q 36,8 48,-3")
private val PIPO_EYES_DIZZY = svgPath(
    "M -46,-9 L -26,9 M -26,-9 L -46,9 M 26,-9 L 46,9 M 46,-9 L 26,9",
)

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
    // Original viewBox bounds for the character itself.
    val scale = minOf(w / 258f, h / 382f)
    val outlineStroke = Stroke(
        width = 4.5f,
        cap = StrokeCap.Round,
    )
    val thinStroke = Stroke(width = 2.6f, cap = StrokeCap.Round)
    val bodyBrush = Brush.verticalGradient(
        colors = listOf(bodyTop, Color(0xFFFDDB77), Color(0xFFF7C252), bodyBottom),
        startY = -174f,
        endY = 138f,
    )
    val wingBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFE68C), Color(0xFFF7C455), Color(0xFFEA9B3B)),
        startY = -14f,
        endY = 82f,
    )
    val bellyBrush = Brush.radialGradient(
        colors = listOf(Color(0xFFFFFDF0), Color(0xFFFFF2BE), Color(0xFFFCE38A)),
        center = Offset(0f, 33f),
        radius = 74f,
    )
    val leafBrush = Brush.linearGradient(
        colors = listOf(Color(0xFFBCE36B), Color(0xFF76A83A)),
        start = Offset(-52f, -43f),
        end = Offset(56f, 3f),
    )
    val footBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFBA44F), Color(0xFFDC7424)),
        startY = 118f,
        endY = 156f,
    )

    translate(left = w / 2f, top = h / 2f + 32f * scale) {
        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero) {
            drawPath(PIPO_FOOT_L, brush = footBrush)
            drawPath(PIPO_FOOT_L, color = outline, style = outlineStroke)
            drawPath(PIPO_FOOT_R, brush = footBrush)
            drawPath(PIPO_FOOT_R, color = outline, style = outlineStroke)

            val flap = when {
                reducedMotion -> 0f
                state == PipoState.HAPPY || state == PipoState.LAUGH ->
                    wave * 18f
                state == PipoState.IDLE_DANCE -> wave * 10f
                else -> 0f
            }
            rotate(degrees = flap, pivot = Offset(-68f, -14f)) {
                drawPath(PIPO_WING_L, brush = wingBrush)
                drawPath(PIPO_WING_L, color = outline, style = outlineStroke)
            }
            // The idle yawn used to raise the wing for over two
            // seconds; that big gesture is gone with the calm
            // pass. Wave and thinking keep their raised wing.
            val raisedWing = state == PipoState.WAVE ||
                state == PipoState.THINKING
            if (!raisedWing) {
                rotate(degrees = -flap, pivot = Offset(68f, -14f)) {
                    drawPath(PIPO_WING_R, brush = wingBrush)
                    drawPath(PIPO_WING_R, color = outline, style = outlineStroke)
                }
            }

            drawPath(PIPO_BODY, brush = bodyBrush)
            drawPath(PIPO_BODY, color = outline, style = outlineStroke)
            drawOval(
                brush = bellyBrush,
                topLeft = Offset(-66f, -4f),
                size = Size(132f, 120f),
            )
            rotate(degrees = -32f, pivot = Offset(-46f, -136f)) {
                drawOval(
                    color = Color(0xFFFFFDF0).copy(alpha = 0.85f),
                    topLeft = Offset(-62f, -145f),
                    size = Size(32f, 18f),
                )
            }

            // Leaf group: translate(0,-182) scale(0.88) in source.
            val leafSway = when {
                reducedMotion -> 0f
                state == PipoState.REST -> wave * 0.5f
                state == PipoState.IDLE ||
                    state == PipoState.SPEAKING ||
                    state == PipoState.SLEEP -> wave * 1f
                else -> wave * 2f
            }
            translate(left = 0f, top = -182f) {
                scale(scaleX = 0.88f, scaleY = 0.88f, pivot = Offset.Zero) {
                    rotate(degrees = leafSway, pivot = Offset(0f, 0f)) {
                        drawPath(PIPO_LEAF_L, brush = leafBrush)
                        drawPath(PIPO_LEAF_L, color = outline, style = outlineStroke)
                        drawPath(PIPO_LEAF_L_VEIN, color = outline, style = thinStroke)
                        drawPath(PIPO_LEAF_R, brush = leafBrush)
                        drawPath(PIPO_LEAF_R, color = outline, style = outlineStroke)
                        drawPath(PIPO_LEAF_R_VEIN, color = outline, style = thinStroke)
                        drawPath(PIPO_STEM, color = Color(0xFF8BBF47))
                        drawPath(PIPO_STEM, color = outline, style = outlineStroke)
                    }
                }
            }

            // Face group: translate(0,-76) scale(0.95) in source.
            translate(left = 0f, top = -76f) {
                scale(scaleX = 0.95f, scaleY = 0.95f, pivot = Offset.Zero) {
                    drawOval(
                        color = Color(0xFFF68C7D).copy(alpha = 0.82f),
                        topLeft = Offset(-72f, 13f),
                        size = Size(32f, 22f),
                    )
                    drawOval(
                        color = Color(0xFFF68C7D).copy(alpha = 0.82f),
                        topLeft = Offset(40f, 13f),
                        size = Size(32f, 22f),
                    )
                    drawPipoEyes(state, t, outline, reducedMotion)
                    val beakScale = when {
                        reducedMotion -> 1f
                        // Talking cadence, decoupled from the slow
                        // 1.15 s body cycle: the beak opens about
                        // 3.5 times a second (two sine periods per
                        // cycle, rectified), with the body wave
                        // swelling and easing the opening so it
                        // reads as speech, not a metronome. Tying
                        // the beak to abs(wave) alone gave under
                        // two openings a second, which read as
                        // talking very slowly (user 2026-12-26).
                        state == PipoState.SPEAKING ->
                            0.85f + abs(sin(t * 4f * PI.toFloat())) *
                                (0.32f + abs(wave) * 0.28f)
                        state == PipoState.LAUGH -> 1.45f
                        state == PipoState.SURPRISED -> 1.35f
                        state == PipoState.IDLE && t in 0.62f..0.80f -> 1.35f
                        else -> 1f
                    }
                    scale(
                        scaleX = 1f,
                        scaleY = beakScale,
                        pivot = Offset(0f, 19f),
                    ) {
                        drawPath(
                            PIPO_BEAK_BOT,
                            brush = Brush.verticalGradient(
                                listOf(Color(0xFFE67F2C), Color(0xFFBD5B1A)),
                                startY = 20f,
                                endY = 34f,
                            ),
                        )
                        drawPath(PIPO_BEAK_BOT, color = outline, style = outlineStroke)
                        drawPath(
                            PIPO_BEAK_TOP,
                            brush = Brush.verticalGradient(
                                listOf(Color(0xFFFFCD7D), Color(0xFFF2913B)),
                                startY = 5f,
                                endY = 26f,
                            ),
                        )
                        drawPath(PIPO_BEAK_TOP, color = outline, style = outlineStroke)
                    }
                }
            }

            if (raisedWing) {
                val swing = if (state == PipoState.WAVE && !reducedMotion) {
                    wave * 12f
                } else {
                    0f
                }
                rotate(degrees = swing, pivot = Offset(78f, 6f)) {
                    drawPath(PIPO_WING_R_TOP, brush = wingBrush)
                    drawPath(PIPO_WING_R_TOP, color = outline, style = outlineStroke)
                }
            }
        }
    }
}

private fun DrawScope.drawPipoEyes(
    state: PipoState,
    t: Float,
    outline: Color,
    reducedMotion: Boolean,
) {
    val blink = !reducedMotion && when (state) {
        // Rest blinks twice in its 24 s cycle and does
        // nothing else for long stretches.
        PipoState.REST -> t in 0.30f..0.315f || t in 0.72f..0.735f
        PipoState.IDLE -> t in 0.30f..0.335f
        PipoState.IDLE_LOOK, PipoState.IDLE_CURIOUS -> t in 0.88f..0.94f
        PipoState.LISTENING -> t in 0.90f..0.95f
        else -> false
    }
    val stroke = Stroke(width = 5f, cap = StrokeCap.Round)
    when {
        state == PipoState.WAKE && t in 0.25f..0.75f ->
            drawPath(PIPO_EYES_DIZZY, color = outline, style = stroke)
        state == PipoState.HAPPY || state == PipoState.LAUGH ||
            state == PipoState.IDLE_DANCE ->
            drawPath(PIPO_EYES_HAPPY, color = outline, style = stroke)
        blink || state == PipoState.SLEEP || state == PipoState.IDLE_SLEEPY ->
            drawPath(PIPO_EYES_SLEEP, color = outline, style = stroke)
        else -> {
            val dx = when (state) {
                PipoState.THINKING -> sin(t * 4f * PI.toFloat()) * 3f
                PipoState.IDLE_LOOK -> sin(t * 2f * PI.toFloat()) * 3f
                PipoState.IDLE_CURIOUS -> 3f
                // The one tiny glance that pairs with restTilt.
                PipoState.REST ->
                    if (t in 0.45f..0.55f) {
                        sin((t - 0.45f) / 0.10f * PI.toFloat()) * 2.5f
                    } else {
                        0f
                    }
                else -> 0f
            }
            val dy = if (state == PipoState.THINKING) -4f else 0f
            translate(left = dx, top = dy) {
                listOf(-36f, 36f).forEach { cx ->
                    drawOval(
                        color = outline,
                        topLeft = Offset(cx - 11f, -13.5f),
                        size = Size(22f, 27f),
                    )
                    drawCircle(Color.White, 4f, Offset(cx - 3.5f, -4.5f))
                }
            }
        }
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
            val bob = if (reducedMotion) 0f else sin(t * 2f * PI.toFloat()) * h * 0.01f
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
 * Head symbols only, on their own canvas with no clip: placed
 * by PipoCircle as a sibling in front of the clipped disc
 * (higher z-order, outside the CircleShape mask), sized and
 * positioned exactly like the character canvas under it, so
 * thinking dots, the heart, Zzz, notes, the question mark,
 * the surprised burst and wake stars render whole instead of
 * being cut by the ring (user 2026-12-26). The body stays
 * clipped upper-body inside the circle as before. No pointer
 * input here, so taps still reach the character underneath.
 */
@Composable
private fun PipoAccentOverlay(
    state: PipoState,
    animationKey: Long,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val phaseState = rememberPipoPhase(state, animationKey, reducedMotion)
    val outline = Color(0xFF55331B)
    Canvas(modifier = modifier) {
        drawPipoAccents(state, phaseState.value, outline, reducedMotion)
    }
}

/**
 * PIPO inside its circle: the disc the character lives in at
 * the top of the chat (like the Muse / dots avatar circle).
 * [diameter] is the circle size the user picks in Settings ->
 * Customization; the character is larger than the circle and
 * top-aligned, so the upper body fills the disc and the legs
 * are cropped by the ring (user 2026-12-23). Geometry itself
 * is the exact original, only scaled. The Customization
 * preview wears this exact circle at the exact diameter but
 * empty ([showCharacter] = false, user 2026-12-21); the chat
 * top bar keeps PIPO inside it.
 */
@Composable
fun PipoCircle(
    state: PipoState = PipoState.REST,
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
    // Outer box carries no clip: the disc inside it clips the
    // body to the circle, and the accent overlay sibling after
    // it draws in front of disc and ring, unmasked.
    Box(
        modifier = modifier.size(shownDiameter),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    kimiSoftShadow(
                        CircleShape,
                        elevation = 18.dp,
                        strength = 1.2f,
                    ),
                )
                .clip(CircleShape)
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
                    drawAccents = false,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = shownDiameter * 0.03f)
                        .size(shownDiameter * 1.3f),
                )
            }
        }
        if (showCharacter) {
            PipoAccentOverlay(
                state = state,
                animationKey = animationKey,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = shownDiameter * 0.03f)
                    .size(shownDiameter * 1.3f),
            )
        }
    }
}
