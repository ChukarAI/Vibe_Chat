package com.vibelocal.app.ui.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.theme.PoppinsBody
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Balloon-style first-run backdrop (user reference video,
 * 2026-12-19, left phone): black starfield, a thin wireframe
 * globe, and one big glass bubble that rises from the bottom
 * edge, shrinks into an orb at the globe's centre, and — at
 * the end of onboarding — stretches into the chat capsule.
 * Prompt chips and Keyline icons float around the globe the
 * way the reference's stickers burst upward; no emoji, no
 * copied artwork, our own words and icons. Where the
 * reference carries its inflated chrome wordmark, ours is
 * the Vibe Chat balloon logo below — same stacked, puffy,
 * foil-balloon language, our name only.
 *
 * Everything is Canvas + transform/alpha, drawn once per
 * frame only while this screen is up; reduced motion renders
 * the settled scene with no loops.
 */

internal val BalloonBlack = Color(0xFF05070A)
internal val BalloonText = Color(0xFFF4F7FA)
internal val BalloonMuted = Color(0xFFB9C4D0)
internal val BalloonGlass = Color(0xFF141A22)
internal val BalloonHairline = Color(0x33FFFFFF)

/** Deterministic starfield: same sky every launch. */
@Composable
internal fun Starfield(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        var seed = 0x2F6E2B1
        fun next(): Float {
            seed = seed * 1103515245 + 12345
            return ((seed ushr 16) and 0x7FFF) / 32767f
        }
        repeat(240) {
            val x = next() * size.width
            val y = next() * size.height
            val r = 0.5f + next() * 1.1f
            val a = 0.18f + next() * 0.55f
            drawCircle(Color.White.copy(alpha = a), r, Offset(x, y))
        }
    }
}

/** Thin wireframe globe: outline + latitude/longitude ellipses. */
@Composable
internal fun WireGlobe(modifier: Modifier = Modifier, alpha: Float = 1f) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = minOf(size.width, size.height) / 2f
        val line = Color.White.copy(alpha = 0.26f * alpha)
        rotate(degrees = -14f, pivot = c) {
        drawCircle(line, r, c, style = Stroke(1f))
        // Latitudes.
        for (f in listOf(-0.82f, -0.58f, -0.3f, 0f, 0.3f, 0.58f, 0.82f)) {
            val w = r * 2f * kotlin.math.sqrt(1f - f * f)
            drawOval(
                line,
                topLeft = Offset(c.x - w / 2f, c.y + f * r - r * 0.16f),
                size = Size(w, r * 0.32f),
                style = Stroke(1f),
            )
        }
        // Longitudes.
        for (f in listOf(0.18f, 0.42f, 0.66f, 0.88f)) {
            drawOval(
                line,
                topLeft = Offset(c.x - r * f, c.y - r),
                size = Size(r * 2f * f, r * 2f),
                style = Stroke(1f),
            )
        }
        }
    }
}

/**
 * The glass bubble. [progress] 0 = the huge planet resting on
 * the bottom edge (reference opening), 1 = the small orb at
 * the globe centre. The caller animates it once on entry.
 */
@Composable
internal fun GlassBubble(progress: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val p = progress.coerceIn(0f, 1f)
        val startR = size.width * 0.58f
        val endR = size.width * 0.105f
        val r = startR + (endR - startR) * p
        val startC = Offset(size.width / 2f, size.height + startR * 0.18f)
        val endC = Offset(size.width / 2f, size.height * 0.455f)
        val c = Offset(
            startC.x + (endC.x - startC.x) * p,
            startC.y + (endC.y - startC.y) * p,
        )
        // Body: deep blue-grey glass, lighter toward the top.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF3D5875).copy(alpha = 0.85f),
                    Color(0xFF16222F).copy(alpha = 0.92f),
                    Color(0xFF0A1119).copy(alpha = 0.96f),
                ),
                center = Offset(c.x, c.y - r * 0.35f),
                radius = r * 1.15f,
            ),
            radius = r,
            center = c,
        )
        // Rim light.
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.75f),
                    Color(0xFF7FB2E5).copy(alpha = 0.28f),
                    Color.Transparent,
                ),
                startY = c.y - r,
                endY = c.y + r * 0.4f,
            ),
            radius = r,
            center = c,
            style = Stroke(width = 2.2f),
        )
        // Specular highlight, upper left.
        drawCircle(
            Color.White.copy(alpha = 0.20f),
            radius = r * 0.30f,
            center = Offset(c.x - r * 0.34f, c.y - r * 0.48f),
        )
        drawCircle(
            Color.White.copy(alpha = 0.55f),
            radius = r * 0.07f,
            center = Offset(c.x - r * 0.42f, c.y - r * 0.58f),
        )
        // Iridescent rim arcs, stronger once it is the orb.
        val arcAlpha = 0.25f + p * 0.55f
        drawArc(
            color = Color(0xFFFF9E57).copy(alpha = arcAlpha),
            startAngle = -38f, sweepAngle = 74f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.6f),
        )
        drawArc(
            color = Color(0xFF6EE7D8).copy(alpha = arcAlpha * 0.8f),
            startAngle = 128f, sweepAngle = 58f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.2f),
        )
        drawArc(
            color = Color(0xFFB18CFF).copy(alpha = arcAlpha * 0.7f),
            startAngle = 196f, sweepAngle = 44f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2f),
        )
    }
}

/** One floating prompt chip, glass pill with a Keyline icon. */
@Composable
internal fun FloatingChip(
    iconRes: Int,
    label: String,
    angleDeg: Float,
    radiusDp: Float,
    phase: Float,
    modifier: Modifier = Modifier,
    rotationDeg: Float = 0f,
) {
    val reduced = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "chipFloat")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "chipDrift",
    )
    val t = if (reduced) 0.5f else drift
    val density = LocalDensity.current
    val radiusPx = with(density) { radiusDp.dp.toPx() }
    val bobPx = with(density) { (sin((t + phase) * 2f * PI.toFloat()) * 7f).dp.toPx() }
    val rad = angleDeg * PI.toFloat() / 180f
    val x = cos(rad) * radiusPx
    val y = sin(rad) * radiusPx + bobPx
    Row(
        modifier = modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .graphicsLayer { rotationZ = rotationDeg }
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.2.dp, Color(0xFF10151C), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Color(0xFF10151C),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color(0xFF10151C), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** One floating icon disc on the globe orbit. */
@Composable
internal fun FloatingDisc(
    iconRes: Int,
    angleDeg: Float,
    radiusDp: Float,
    phase: Float,
    modifier: Modifier = Modifier,
    discColor: Color = BalloonGlass,
    iconTint: Color = BalloonText,
    discSizeDp: Float = 42f,
) {
    val reduced = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "discFloat")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(6400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "discDrift",
    )
    val t = if (reduced) 0.5f else drift
    val density = LocalDensity.current
    val radiusPx = with(density) { radiusDp.dp.toPx() }
    val bobPx = with(density) { (cos((t + phase) * 2f * PI.toFloat()) * 6f).dp.toPx() }
    val rad = angleDeg * PI.toFloat() / 180f
    val x = cos(rad) * radiusPx
    val y = sin(rad) * radiusPx + bobPx
    Box(
        modifier = modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(discSizeDp.dp)
            .clip(CircleShape)
            .background(discColor)
            .border(1.2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size((discSizeDp * 0.46f).dp),
        )
    }
}

/**
 * The Vibe Chat balloon logo: "VIBE / CHAT" stacked like the
 * reference wordmark, each letter an inflated chrome foil
 * balloon — Poppins Black with a fat dark outline, a
 * blue-grey mid rim, a vertical chrome gradient fill
 * (bright top, deep belly, bright bounce at the bottom),
 * and a soft white specular sheen shifted up-left. Letters
 * tilt and swell a touch differently so the stack feels
 * hand-tied, not typeset. The whole mark bobs gently;
 * reduced motion holds it still.
 */
@Composable
internal fun VibeChatBalloonLogo(modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "balloonBob")
    val bob by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "balloonDrift",
    )
    val t = if (reduced) 0.5f else bob
    val lift = sin(t * PI.toFloat()) // 0 -> 1 -> 0 over the cycle
    Column(
        modifier = modifier
            .semantics { contentDescription = "Vibe Chat" }
            .graphicsLayer {
                translationY = -lift * 10f
                rotationZ = (t - 0.5f) * 1.1f
                val swell = 1f + lift * 0.012f
                scaleX = swell
                scaleY = swell
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BalloonWord("VIBE", tilts = listOf(-3.2f, 1.6f, -1.2f, 2.6f))
        BalloonWord(
            "CHAT",
            tilts = listOf(2.4f, -1.8f, 1.4f, -2.8f),
            modifier = Modifier.offset(y = (-14).dp),
        )
    }
}

@Composable
private fun BalloonWord(
    word: String,
    tilts: List<Float>,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        word.forEachIndexed { i, letter ->
            BalloonLetter(letter.toString(), tilt = tilts.getOrElse(i) { 0f })
        }
    }
}

@Composable
private fun BalloonLetter(letter: String, tilt: Float) {
    val base = TextStyle(
        fontFamily = PoppinsBody,
        fontWeight = FontWeight.Black,
        fontSize = 58.sp,
        lineHeight = 58.sp,
        textAlign = TextAlign.Center,
    )
    Box(
        modifier = Modifier
            .graphicsLayer { rotationZ = tilt }
            .drawBehind {
                // Soft drop shadow under the balloon, so the
                // letters float over the starfield.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.55f),
                            Color.Transparent,
                        ),
                    ),
                    radius = size.minDimension * 0.72f,
                    center = Offset(size.width / 2f, size.height * 0.72f),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // Outer foil seam: fat near-black outline.
        Text(
            letter,
            style = base.copy(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF2A3646), Color(0xFF0B1119)),
                ),
                drawStyle = Stroke(width = 17f),
            ),
        )
        // Mid rim: blue-grey edge light inside the seam.
        Text(
            letter,
            style = base.copy(
                brush = Brush.verticalGradient(
                    listOf(
                        Color(0xFFB9D2EC),
                        Color(0xFF5E7FA3),
                        Color(0xFF31465E),
                    ),
                ),
                drawStyle = Stroke(width = 8f),
            ),
        )
        // Chrome belly: bright crown, deep middle, bounce light.
        Text(
            letter,
            style = base.copy(
                brush = Brush.verticalGradient(
                    listOf(
                        Color(0xFFFFFFFF),
                        Color(0xFFDCE9F5),
                        Color(0xFF8FB0D1),
                        Color(0xFF3E5A78),
                        Color(0xFF162636),
                        Color(0xFF7FA6C9),
                        Color(0xFFE8F2FB),
                    ),
                ),
            ),
        )
        // Specular sheen, nudged up-left like foil catching light.
        Text(
            letter,
            style = base.copy(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.85f),
                        Color.White.copy(alpha = 0.0f),
                    ),
                    startY = 0f,
                    endY = 80f,
                ),
            ),
            modifier = Modifier.offset(x = (-1.5).dp, y = (-2).dp),
        )
    }
}
