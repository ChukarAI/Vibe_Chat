package com.vibelocal.app.ui.onboarding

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.ui.common.awaitAnimationTick
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.theme.PoppinsBody
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Prism-glass welcome backdrop (user reference images,
 * 2026-12-21): a dark starry glass planet wrapped by a
 * tilted iridescent ring, rainbow rim light, sparkle dust
 * inside the glass, and faint diagonal prism streaks in
 * the pastel palette of his fourth reference
 * (#E9D9FF / #C9F1FF / #D5FFF6 / #FFE8D6). Seasoning only:
 * the ring, rim and streaks carry the prism; text, chips
 * and the white CTA stay plain for readability. All of it
 * is static canvas work — no blur, no shader, brushes and
 * dust positions built once — so it costs one draw, and
 * the ring reads the bubble value in the draw phase only.
 *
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
 * Light by construction (user, 2026-12-20: «سبک باشه»),
 * with no effect removed: animated values are read only in
 * the draw/layer phase, never in composition, so a tick
 * redraws one small layer instead of recomposing the whole
 * screen (the balloon logo alone is 32 text layers). All
 * floating pieces share ONE ~30 fps deadline clock — the
 * same cadence as the app's particles/lava — instead of an
 * infinite transition each ticking at display rate; the
 * bob amplitude and speed are unchanged. Static geometry
 * (stars, globe lines, letter styles/brushes) is computed
 * once and reused. Reduced motion renders the settled
 * scene with no clock at all.
 */

/** Theme-aware onboarding palette: prism on near-black in
 * dark, prism pastels on porcelain in light. Text colours
 * keep AA contrast on both backgrounds. */
internal data class BalloonPalette(
    val dark: Boolean,
    val background: Color,
    val text: Color,
    val muted: Color,
    val glass: Color,
    val hairline: Color,
    val ctaBackground: Color,
    val ctaText: Color,
)
internal val BalloonDarkPalette = BalloonPalette(
    true, Color(0xFF05070A), Color(0xFFF4F7FA), Color(0xFFB9C4D0),
    Color(0xFF141A22), Color(0x33FFFFFF), Color.White, Color(0xFF0B0F14),
)
internal val BalloonLightPalette = BalloonPalette(
    false, Color(0xFFF5F1FA), Color(0xFF141A22), Color(0xFF4E5A68),
    Color.White, Color(0x24141A22), Color(0xFF141A22), Color.White,
)
internal val LocalBalloonPalette = compositionLocalOf { BalloonDarkPalette }
internal val BalloonBlack: Color @Composable get() = LocalBalloonPalette.current.background
internal val BalloonText: Color @Composable get() = LocalBalloonPalette.current.text
internal val BalloonMuted: Color @Composable get() = LocalBalloonPalette.current.muted
internal val BalloonGlass: Color @Composable get() = LocalBalloonPalette.current.glass
internal val BalloonHairline: Color @Composable get() = LocalBalloonPalette.current.hairline

private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * The one shared onboarding clock: elapsed seconds, updated
 * on the app's ~30 fps animation deadline. Readers must
 * read it inside a graphicsLayer/draw block so a tick only
 * invalidates that layer. Never starts under reduced
 * motion, and stops when the welcome step leaves.
 */
@Composable
internal fun rememberBalloonClock(reduced: Boolean): State<Float> {
    val clock = remember { mutableFloatStateOf(0f) }
    val resumed = rememberLifecycleResumed()
    LaunchedEffect(reduced, resumed) {
        if (reduced || !resumed) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        val base = clock.floatValue
        while (true) {
            awaitAnimationTick { false }
            clock.floatValue = base + (System.currentTimeMillis() - startMs) / 1000f
        }
    }
    return clock
}

/** Deterministic starfield: same sky every launch. */
@Composable
internal fun Starfield(modifier: Modifier = Modifier) {
    val starColor = if (LocalBalloonPalette.current.dark) Color.White else Color(0xFF7A6AA8)
    // x, y, radius, alpha per star, normalised; built once.
    val stars = remember {
        FloatArray(240 * 4).also { arr ->
            var seed = 0x2F6E2B1
            fun next(): Float {
                seed = seed * 1103515245 + 12345
                return ((seed ushr 16) and 0x7FFF) / 32767f
            }
            for (i in 0 until 240) {
                arr[i * 4] = next()
                arr[i * 4 + 1] = next()
                arr[i * 4 + 2] = 0.5f + next() * 1.1f
                arr[i * 4 + 3] = 0.18f + next() * 0.55f
            }
        }
    }
    Canvas(modifier) {
        for (i in 0 until 240) {
            drawCircle(
                color = starColor,
                radius = stars[i * 4 + 2],
                center = Offset(stars[i * 4] * size.width, stars[i * 4 + 1] * size.height),
                alpha = stars[i * 4 + 3],
            )
        }
    }
}

// Prism palette: pastels from the reference swatches, plus
// the vivid rim colours of the ringed-planet references.
internal val PrismViolet = Color(0xFFE9D9FF)
internal val PrismCyan = Color(0xFFC9F1FF)
internal val PrismMint = Color(0xFFD5FFF6)
internal val PrismPeach = Color(0xFFFFE8D6)
private val PrismRimColors = listOf(
    Color(0xFFFF9E57), Color(0xFFFFE8D6), Color(0xFFD5FFF6),
    Color(0xFF6EE7D8), Color(0xFFC9F1FF), Color(0xFF7FB2E5),
    Color(0xFFB18CFF), Color(0xFFE9D9FF), Color(0xFFFF8FB3),
    Color(0xFFFF9E57),
)
private val PrismRingSoft = PrismRimColors.map { it.copy(alpha = 0.16f) }
private val PrismRingMain = PrismRimColors.map { it.copy(alpha = 0.55f) }
private val PrismSparkles = listOf(PrismViolet, PrismCyan, PrismMint, PrismPeach, Color.White)

/** Subtle prism edge for the white welcome CTA. */
internal val PrismCtaBrush = Brush.linearGradient(
    listOf(PrismViolet, PrismCyan, PrismMint, PrismPeach),
)

/**
 * Faint diagonal prism light streaks across the black,
 * like light through the reference glass. Static: drawn
 * once, never animated, alpha kept low so the headline
 * and chips stay readable over it.
 */
@Composable
internal fun PrismStreaks(modifier: Modifier = Modifier) {
    val bands = remember {
        listOf(
            Triple(0.16f, 0.20f, PrismViolet),
            Triple(0.44f, 0.13f, PrismCyan),
            Triple(0.70f, 0.17f, PrismPeach),
        )
    }
    Canvas(modifier) {
        rotate(degrees = -30f, pivot = Offset(size.width / 2f, size.height / 2f)) {
            for ((yFrac, hFrac, tint) in bands) {
                val bandH = size.height * hFrac
                val top = size.height * yFrac - bandH / 2f
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            tint.copy(alpha = 0.10f),
                            tint.copy(alpha = 0.16f),
                            Color.Transparent,
                        ),
                        startY = top,
                        endY = top + bandH,
                    ),
                    topLeft = Offset(-size.width * 0.4f, top),
                    size = Size(size.width * 1.8f, bandH),
                )
                // Bright glass edge along the band centre.
                drawLine(
                    color = Color.White.copy(alpha = 0.13f),
                    start = Offset(-size.width * 0.4f, top + bandH * 0.52f),
                    end = Offset(size.width * 1.4f, top + bandH * 0.52f),
                    strokeWidth = 1.4f,
                )
            }
        }
    }
}

/**
 * The tilted iridescent ring around the globe, from the
 * ringed glass-planet references: a soft wide band, a
 * rainbow sweep-gradient core, a hairline of white, and
 * sparkle dust riding the ellipse. Fades in with the
 * bubble's rise ([progress] read in draw only), so the
 * opening dome stays clean and the ring arrives with
 * the orb.
 */
@Composable
internal fun PrismRing(progress: () -> Float, modifier: Modifier = Modifier) {
    // Sparkle angles/radii along the ring, built once.
    val dust = remember {
        FloatArray(36 * 3).also { arr ->
            var seed = 0x51AB3
            fun next(): Float {
                seed = seed * 1103515245 + 12345
                return ((seed ushr 16) and 0x7FFF) / 32767f
            }
            for (i in 0 until 36) {
                arr[i * 3] = next() * TWO_PI
                arr[i * 3 + 1] = 0.94f + next() * 0.12f
                arr[i * 3 + 2] = 0.8f + next() * 1.6f
            }
        }
    }
    Canvas(modifier) {
        val p = progress().coerceIn(0f, 1f)
        if (p <= 0.01f) return@Canvas
        val c = Offset(size.width / 2f, size.height / 2f)
        val a = size.width * 0.47f
        val b = size.height * 0.40f
        val rectTopLeft = Offset(c.x - a, c.y - b)
        val rectSize = Size(a * 2f, b * 2f)
        rotate(degrees = -24f, pivot = c) {
            // Soft outer glow band.
            drawOval(
                brush = Brush.sweepGradient(PrismRingSoft, center = c),
                topLeft = rectTopLeft, size = rectSize,
                alpha = p,
                style = Stroke(width = size.minDimension * 0.085f),
            )
            // Rainbow glass core.
            drawOval(
                brush = Brush.sweepGradient(PrismRingMain, center = c),
                topLeft = rectTopLeft, size = rectSize,
                alpha = p,
                style = Stroke(width = size.minDimension * 0.026f),
            )
            // White hairline on the glass edge.
            drawOval(
                color = Color.White.copy(alpha = 0.38f),
                topLeft = rectTopLeft, size = rectSize,
                alpha = p,
                style = Stroke(width = 1.3f),
            )
            // Hot highlight where light catches the ring.
            drawArc(
                color = Color.White,
                alpha = 0.75f * p,
                startAngle = 168f, sweepAngle = 52f, useCenter = false,
                topLeft = rectTopLeft, size = rectSize,
                style = Stroke(width = size.minDimension * 0.02f),
            )
            drawArc(
                color = Color(0xFF7FB2E5),
                alpha = 0.8f * p,
                startAngle = 318f, sweepAngle = 40f, useCenter = false,
                topLeft = rectTopLeft, size = rectSize,
                style = Stroke(width = size.minDimension * 0.02f),
            )
            // Sparkle dust riding the ellipse.
            for (i in 0 until 36) {
                val ang = dust[i * 3]
                val rr = dust[i * 3 + 1]
                drawCircle(
                    color = PrismSparkles[i % PrismSparkles.size],
                    radius = dust[i * 3 + 2],
                    center = Offset(
                        c.x + cos(ang) * a * rr,
                        c.y + sin(ang) * b * rr,
                    ),
                    alpha = 0.55f * p,
                )
            }
        }
    }
}

private val GlobeLatitudes = floatArrayOf(-0.82f, -0.58f, -0.3f, 0f, 0.3f, 0.58f, 0.82f)
private val GlobeLongitudes = floatArrayOf(0.18f, 0.42f, 0.66f, 0.88f)

/** Thin wireframe globe: outline + latitude/longitude ellipses. */
@Composable
internal fun WireGlobe(modifier: Modifier = Modifier, alpha: Float = 1f) {
    val dark = LocalBalloonPalette.current.dark
    val line = remember(alpha, dark) { (if (dark) Color.White else Color(0xFF5E7FA3)).copy(alpha = (if (dark) 0.26f else 0.34f) * alpha) }
    val stroke = remember { Stroke(1f) }
    // Latitude offset -> half-width factor, sqrt done once.
    val latitudes = remember {
        GlobeLatitudes.map { f -> f to sqrt(1f - f * f) }
    }
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = minOf(size.width, size.height) / 2f
        rotate(degrees = -14f, pivot = c) {
            drawCircle(line, r, c, style = stroke)
            for ((f, halfWidth) in latitudes) {
                val w = r * 2f * halfWidth
                drawOval(
                    line,
                    topLeft = Offset(c.x - w / 2f, c.y + f * r - r * 0.16f),
                    size = Size(w, r * 0.32f),
                    style = stroke,
                )
            }
            for (f in GlobeLongitudes) {
                drawOval(
                    line,
                    topLeft = Offset(c.x - r * f, c.y - r),
                    size = Size(r * 2f * f, r * 2f),
                    style = stroke,
                )
            }
        }
    }
}

private val BubbleBodyColors = listOf(
    Color(0xFF3D5875).copy(alpha = 0.85f),
    Color(0xFF16222F).copy(alpha = 0.92f),
    Color(0xFF0A1119).copy(alpha = 0.96f),
)
private val BubbleBodyColorsLight = listOf(
    Color(0xFFFFFFFF).copy(alpha = 0.92f),
    Color(0xFFE9D9FF).copy(alpha = 0.88f),
    Color(0xFFC9F1FF).copy(alpha = 0.92f),
)
private val BubbleRimColors = listOf(
    Color.White.copy(alpha = 0.85f),
    Color(0xFFFFE8D6).copy(alpha = 0.55f),
    Color(0xFF6EE7D8).copy(alpha = 0.45f),
    Color(0xFFC9F1FF).copy(alpha = 0.55f),
    Color(0xFFB18CFF).copy(alpha = 0.45f),
    Color(0xFFFF8FB3).copy(alpha = 0.40f),
    Color.White.copy(alpha = 0.85f),
)
private val BubbleSpecularSoft = Color.White.copy(alpha = 0.20f)
private val BubbleSpecularHard = Color.White.copy(alpha = 0.55f)
private val BubbleArcOrange = Color(0xFFFF9E57)
private val BubbleArcTeal = Color(0xFF6EE7D8)
private val BubbleArcViolet = Color(0xFFB18CFF)

/**
 * The glass bubble. [progress] 0 = the huge planet resting on
 * the bottom edge (reference opening), 1 = the small orb at
 * the globe centre. Read inside the draw block only, so the
 * one entry animation redraws this canvas and recomposes
 * nothing.
 */
@Composable
internal fun GlassBubble(progress: () -> Float, modifier: Modifier = Modifier) {
    // Sparkle dust inside the glass, unit-disc positions
    // built once; drawn relative to the bubble each frame
    // of its one entry animation, nothing recomposes.
    val dust = remember {
        FloatArray(30 * 3).also { arr ->
            var seed = 0x7C41D
            fun next(): Float {
                seed = seed * 1103515245 + 12345
                return ((seed ushr 16) and 0x7FFF) / 32767f
            }
            for (i in 0 until 30) {
                val ang = next() * TWO_PI
                val rr = sqrt(next()) * 0.88f
                arr[i * 3] = cos(ang) * rr
                arr[i * 3 + 1] = sin(ang) * rr
                arr[i * 3 + 2] = 0.7f + next() * 1.5f
            }
        }
    }
    val dark = LocalBalloonPalette.current.dark
    Canvas(modifier) {
        val p = progress().coerceIn(0f, 1f)
        val startR = size.width * 0.58f
        val endR = size.width * 0.105f
        val r = startR + (endR - startR) * p
        val startC = Offset(size.width / 2f, size.height + startR * 0.18f)
        val endC = Offset(size.width / 2f, size.height * 0.43f)
        val c = Offset(
            startC.x + (endC.x - startC.x) * p,
            startC.y + (endC.y - startC.y) * p,
        )
        // Body: deep blue-grey glass, lighter toward the top.
        drawCircle(
            brush = Brush.radialGradient(
                colors = if (dark) BubbleBodyColors else BubbleBodyColorsLight,
                center = Offset(c.x, c.y - r * 0.35f),
                radius = r * 1.15f,
            ),
            radius = r,
            center = c,
        )
        // Sparkle dust suspended in the glass.
        for (i in 0 until 30) {
            drawCircle(
                color = PrismSparkles[i % PrismSparkles.size],
                radius = dust[i * 3 + 2] * (0.4f + p * 0.6f),
                center = Offset(c.x + dust[i * 3] * r, c.y + dust[i * 3 + 1] * r),
                alpha = 0.35f + p * 0.3f,
            )
        }
        // Prism rim light: rainbow sweep around the edge.
        drawCircle(
            brush = Brush.sweepGradient(
                colors = BubbleRimColors,
                center = c,
            ),
            radius = r,
            center = c,
            style = Stroke(width = 2.2f),
        )
        // Specular highlight, upper left.
        drawCircle(
            BubbleSpecularSoft,
            radius = r * 0.30f,
            center = Offset(c.x - r * 0.34f, c.y - r * 0.48f),
        )
        drawCircle(
            BubbleSpecularHard,
            radius = r * 0.07f,
            center = Offset(c.x - r * 0.42f, c.y - r * 0.58f),
        )
        // Iridescent rim arcs, stronger once it is the orb.
        val arcAlpha = 0.25f + p * 0.55f
        drawArc(
            color = BubbleArcOrange,
            alpha = arcAlpha,
            startAngle = -38f, sweepAngle = 74f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.6f),
        )
        drawArc(
            color = BubbleArcTeal,
            alpha = arcAlpha * 0.8f,
            startAngle = 128f, sweepAngle = 58f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.2f),
        )
        drawArc(
            color = BubbleArcViolet,
            alpha = arcAlpha * 0.7f,
            startAngle = 196f, sweepAngle = 44f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2f),
        )
    }
}

private val ChipInk = Color(0xFF10151C)
private val ChipShape = RoundedCornerShape(14.dp)

/** One floating prompt chip, glass pill with a Keyline icon. */
@Composable
internal fun FloatingChip(
    iconRes: Int,
    label: String,
    angleDeg: Float,
    radiusDp: Float,
    phase: Float,
    clock: State<Float>,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    rotationDeg: Float = 0f,
) {
    val density = LocalDensity.current
    // Orbit position + bob amplitude in px, computed once;
    // the per-tick bob itself is layer translation only.
    val base = remember(density, angleDeg, radiusDp) {
        val radiusPx = with(density) { radiusDp.dp.toPx() }
        val rad = angleDeg * PI.toFloat() / 180f
        floatArrayOf(
            cos(rad) * radiusPx,
            sin(rad) * radiusPx,
            with(density) { 7.dp.toPx() },
        )
    }
    Row(
        modifier = modifier
            // Decorative prompt stickers: TalkBack reads the
            // headline and CTA, not four floating examples.
            .clearAndSetSemantics { }
            .graphicsLayer {
                val bob = if (reduced) {
                    sin((0.5f + phase) * TWO_PI)
                } else {
                    sin(TWO_PI * (clock.value / 5.2f + phase))
                }
                translationX = base[0]
                translationY = base[1] + bob * base[2]
                rotationZ = rotationDeg
            }
            .clip(ChipShape)
            .background(Color.White)
            .border(1.2.dp, ChipInk, ChipShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = ChipInk,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = ChipInk, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** One floating icon disc on the globe orbit. */
@Composable
internal fun FloatingDisc(
    iconRes: Int,
    angleDeg: Float,
    radiusDp: Float,
    phase: Float,
    clock: State<Float>,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    discColor: Color = Color.Unspecified,
    iconTint: Color = Color.Unspecified,
    discSizeDp: Float = 42f,
) {
    val density = LocalDensity.current
    val base = remember(density, angleDeg, radiusDp) {
        val radiusPx = with(density) { radiusDp.dp.toPx() }
        val rad = angleDeg * PI.toFloat() / 180f
        floatArrayOf(
            cos(rad) * radiusPx,
            sin(rad) * radiusPx,
            with(density) { 6.dp.toPx() },
        )
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                val bob = if (reduced) {
                    cos((0.5f + phase) * TWO_PI)
                } else {
                    cos(TWO_PI * (clock.value / 6.4f + phase))
                }
                translationX = base[0]
                translationY = base[1] + bob * base[2]
            }
            .size(discSizeDp.dp)
            .clip(CircleShape)
            .background(if (discColor == Color.Unspecified) BalloonGlass else discColor)
            .border(1.2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (iconTint == Color.Unspecified) BalloonText else iconTint,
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
 * hand-tied, not typeset. The whole mark bobs gently on
 * the shared clock, transform-only; reduced motion holds
 * it still.
 */
@Composable
internal fun VibeChatBalloonLogo(
    clock: State<Float>,
    reduced: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .semantics { contentDescription = "Vibe Chat" }
            .graphicsLayer {
                if (reduced) {
                    translationY = -10f
                    val swell = 1.012f
                    scaleX = swell
                    scaleY = swell
                } else {
                    val elapsed = clock.value
                    val lift = 0.5f - 0.5f * cos(TWO_PI * elapsed / 4.6f)
                    translationY = -lift * 10f
                    rotationZ = sin(TWO_PI * elapsed / 9.2f) * 0.55f
                    val swell = 1f + lift * 0.012f
                    scaleX = swell
                    scaleY = swell
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BalloonWord("VIBE", tilts = BalloonTiltsTop)
        BalloonWord(
            "CHAT",
            tilts = BalloonTiltsBottom,
            modifier = Modifier.offset(y = (-14).dp),
        )
    }
}

private val BalloonTiltsTop = listOf(-3.2f, 1.6f, -1.2f, 2.6f)
private val BalloonTiltsBottom = listOf(2.4f, -1.8f, 1.4f, -2.8f)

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

// Letter styles/brushes are identical for every letter and
// never change: build them once, not per recomposition.
private val BalloonLetterBase = TextStyle(
    fontFamily = PoppinsBody,
    fontWeight = FontWeight.Black,
    fontSize = 58.sp,
    lineHeight = 58.sp,
    textAlign = TextAlign.Center,
)
private val BalloonSeamStyle = BalloonLetterBase.copy(
    brush = Brush.verticalGradient(
        listOf(Color(0xFF2A3646), Color(0xFF0B1119)),
    ),
    drawStyle = Stroke(width = 17f),
)
private val BalloonRimStyle = BalloonLetterBase.copy(
    brush = Brush.verticalGradient(
        listOf(
            Color(0xFFB9D2EC),
            Color(0xFF5E7FA3),
            Color(0xFF31465E),
        ),
    ),
    drawStyle = Stroke(width = 8f),
)
private val BalloonChromeStyle = BalloonLetterBase.copy(
    brush = Brush.verticalGradient(
        listOf(
            Color(0xFFFFFFFF),
            Color(0xFFE9D9FF),
            Color(0xFFC9F1FF),
            Color(0xFF8FB0D1),
            Color(0xFF3E5A78),
            Color(0xFF162636),
            Color(0xFF7FA6C9),
            Color(0xFFD5FFF6),
            Color(0xFFFFE8D6),
        ),
    ),
)
private val BalloonSheenStyle = BalloonLetterBase.copy(
    brush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.85f),
            Color.White.copy(alpha = 0.0f),
        ),
        startY = 0f,
        endY = 80f,
    ),
)
private val BalloonShadowBrush = Brush.radialGradient(
    colors = listOf(
        Color.Black.copy(alpha = 0.55f),
        Color.Transparent,
    ),
)

@Composable
private fun BalloonLetter(letter: String, tilt: Float) {
    Box(
        modifier = Modifier
            .graphicsLayer { rotationZ = tilt }
            .drawBehind {
                // Soft drop shadow under the balloon, so the
                // letters float over the starfield.
                drawCircle(
                    brush = BalloonShadowBrush,
                    radius = size.minDimension * 0.72f,
                    center = Offset(size.width / 2f, size.height * 0.72f),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // Outer foil seam: fat near-black outline.
        Text(letter, style = BalloonSeamStyle)
        // Mid rim: blue-grey edge light inside the seam.
        Text(letter, style = BalloonRimStyle)
        // Chrome belly: bright crown, deep middle, bounce light.
        Text(letter, style = BalloonChromeStyle)
        // Specular sheen, nudged up-left like foil catching light.
        Text(
            letter,
            style = BalloonSheenStyle,
            modifier = Modifier.offset(x = (-1.5).dp, y = (-2).dp),
        )
    }
}
