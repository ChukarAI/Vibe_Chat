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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.ui.common.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Astra-style first-run backdrop (user reference video,
 * 2026-12-19, left phone): black starfield, a thin wireframe
 * globe, and one big glass bubble that rises from the bottom
 * edge, shrinks into an orb at the globe's centre, and — at
 * the end of onboarding — stretches into the chat capsule.
 * Prompt chips and Keyline icons float around the globe the
 * way the reference's stickers burst upward; no emoji, no
 * copied artwork, our own words and icons.
 *
 * Everything is Canvas + transform/alpha, drawn once per
 * frame only while this screen is up; reduced motion renders
 * the settled scene with no loops.
 */

internal val AstraBlack = Color(0xFF05070A)
internal val AstraText = Color(0xFFF4F7FA)
internal val AstraMuted = Color(0xFFB9C4D0)
internal val AstraGlass = Color(0xFF141A22)
internal val AstraHairline = Color(0x33FFFFFF)

/** Deterministic starfield: same sky every launch. */
@Composable
internal fun Starfield(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        var seed = 0x2F6E2B1
        fun next(): Float {
            seed = seed * 1103515245 + 12345
            return ((seed ushr 16) and 0x7FFF) / 32767f
        }
        repeat(140) {
            val x = next() * size.width
            val y = next() * size.height
            val r = 0.6f + next() * 1.4f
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
        val line = Color.White.copy(alpha = 0.20f * alpha)
        drawCircle(line, r, c, style = Stroke(1f))
        // Latitudes.
        for (f in listOf(-0.66f, -0.33f, 0f, 0.33f, 0.66f)) {
            val w = r * 2f * kotlin.math.sqrt(1f - f * f)
            drawOval(
                line,
                topLeft = Offset(c.x - w / 2f, c.y + f * r - r * 0.16f),
                size = Size(w, r * 0.32f),
                style = Stroke(1f),
            )
        }
        // Longitudes.
        for (f in listOf(0.28f, 0.58f, 0.86f)) {
            drawOval(
                line,
                topLeft = Offset(c.x - r * f, c.y - r),
                size = Size(r * 2f * f, r * 2f),
                style = Stroke(1f),
            )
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
        val startR = size.width * 0.62f
        val endR = size.width * 0.085f
        val r = startR + (endR - startR) * p
        val startC = Offset(size.width / 2f, size.height + startR * 0.28f)
        val endC = Offset(size.width / 2f, size.height * 0.40f)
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
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.94f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Color(0xFF10151C),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color(0xFF10151C), fontSize = 12.5.sp)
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
            .size(42.dp)
            .clip(CircleShape)
            .background(AstraGlass.copy(alpha = 0.88f))
            .border(0.5.dp, AstraHairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = AstraText,
            modifier = Modifier.size(19.dp),
        )
    }
}
