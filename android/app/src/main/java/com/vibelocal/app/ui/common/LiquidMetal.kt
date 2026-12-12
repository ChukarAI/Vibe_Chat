package com.vibelocal.app.ui.common

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.ui.theme.LocalVibeAccent
import com.vibelocal.app.ui.theme.LocalVibeDark

/**
 * Liquid-metal ring (visual-effects round, 2026-12-12).
 *
 * Inspiration: metal-fx (metal.jakubantalik.com, MIT) — an animated
 * liquid-metal ring around buttons/chips — recreated
 * natively in Compose; no web code copied. The shader below is our
 * own AGSL, written for this app: a slow angular flow through the
 * current accent theme's palette (primaryLight deep, ring mid,
 * bubble light, white highlight — SILVER by default, so the ring
 * is silver until the user picks a colour, then it follows the
 * theme; user 2026-12-12), with a brighter variant for dark. It
 * is deliberately subtle — a thin 1.5–2 dp ring at the element's
 * edge, never a fill — so labels and icons stay fully legible and
 * the light design is not fought.
 *
 * Degradation (the glass-crash lesson: every effect path degrades
 * gracefully, never crashes, never blanks):
 * - API 33+: animated AGSL [RuntimeShader] ring. Shader creation
 *   and uniform updates are wrapped in runCatching; any failure
 *   falls back to the static gradient ring.
 * - Below API 33, or if the shader is rejected: the same sweep
 *   gradient with phase-shifted stops — still flowing.
 * - Under reduced motion ([rememberReducedMotion]): a static
 *   sweep-gradient ring in the same palette — same read, no
 *   motion.
 * - [active] = false: no ring at all (the plain current look),
 *   e.g. the disabled send disc or the closed drawer.
 * - Animation pauses when the element leaves composition, when
 *   the lifecycle drops below RESUMED, and when [active] is
 *   false. The clock state is read in the draw phase
 *   only, so frames invalidate drawing, never recomposition.
 *
 * Applied tastefully to primary actions only: the active send
 * disc, the drawer New chat capsule, the Models Download pill,
 * the picker Load disc, and the chat-top model pill.
 */

/** True while the lifecycle is at least RESUMED (animation gate). */
@Composable
internal fun rememberLifecycleResumed(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/**
 * Our own AGSL liquid-metal ring shader. Angular flow: two slow
 * sine waves around the element centre mix the accent's deep tone
 * into its mid tone, and a highlight band drifts around the ring.
 * The highlight band completes a revolution in about seven
 * seconds — clearly moving while the model thinks (the first
 * version's tens-of-seconds sheen read as static, user
 * 2026-12-12), still a flow, not a spinner.
 */
private const val LIQUID_METAL_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float3 deepColor;
uniform float3 midColor;
uniform float3 lightColor;

half4 main(float2 fragCoord) {
    float2 p = (fragCoord - resolution * 0.5) / max(resolution.x, resolution.y);
    float angle = atan(p.y, p.x);

    // Accent palette, supplied per theme (see metalPalette).
    float3 deep = deepColor;
    float3 mid = midColor;
    float3 light = lightColor;

    float flow = 0.5 + 0.5 * sin(angle * 2.0 - time * 1.15
        + 1.3 * sin(angle * 3.0 + time * 0.55));
    float band = pow(
        0.5 + 0.5 * sin(angle - time * 0.90
            + 0.8 * sin(angle * 2.0 - time * 0.45)),
        4.0
    );
    float sheen = 0.5 - p.y;

    float3 col = mix(deep, mid, smoothstep(0.15, 0.85, flow));
    col = mix(col, light, band * 0.95);
    col = mix(col, float3(1.0), band * sheen * 0.55);
    return half4(col, 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidMetalShader(): RuntimeShader =
    RuntimeShader(LIQUID_METAL_AGSL)

/** Metal palette derived from the accent tokens: deep primary,
 * mid ring, light bubble. Dark lifts every stop toward white so
 * the ring reads on #121212; BLACK in dark is monochrome silver
 * (its tokens are black and would vanish). [muted] desaturates
 * the same palette toward its own greys and pulls the stops
 * together — the quiet Unload version of the theme ring, no
 * colour pop next to the bright Load disc. */
private data class MetalPalette(val deep: Color, val mid: Color, val light: Color)

private fun desaturate(c: Color, amount: Float): Color {
    val grey = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    return lerp(c, Color(grey, grey, grey), amount)
}

private fun metalPalette(accent: AccentColor, dark: Boolean, muted: Boolean): MetalPalette {
    val base = when {
        dark && accent == AccentColor.BLACK -> MetalPalette(
            Color(0xFF8A939C), Color(0xFFB7BFC7), Color(0xFFE8EBEE),
        )
        dark -> MetalPalette(
            deep = lerp(accent.primaryLight, accent.ring, 0.45f),
            mid = accent.ring,
            light = lerp(accent.bubble, Color.White, 0.45f),
        )
        else -> MetalPalette(accent.primaryLight, accent.ring, accent.bubble)
    }
    if (!muted) return base
    val mid = desaturate(base.mid, 0.65f)
    return MetalPalette(
        deep = lerp(desaturate(base.deep, 0.65f), mid, 0.35f),
        mid = mid,
        light = lerp(desaturate(base.light, 0.65f), Color.White, 0.35f),
    )
}

/** Static sweep gradient — the below-API-33 / reduced-motion /
 * still ring, in the same accent palette as the shader. */
private fun staticMetalBrush(palette: MetalPalette, center: Offset): Brush =
    Brush.sweepGradient(
        colors = listOf(
            palette.deep, palette.light, Color.White,
            palette.mid, palette.deep,
        ),
        center = center,
    )

/**
 * The same sweep with its stops phase-shifted by [timeSeconds] —
 * the animated ring when no shader is available (below API 33 or
 * a driver that rejected it), so "animated" never silently means
 * frozen. One revolution in about seven seconds, matching the
 * shader's band.
 */
private fun animatedMetalBrush(
    palette: MetalPalette,
    center: Offset,
    timeSeconds: Float,
): Brush {
    val base = listOf(
        0f to palette.deep,
        0.25f to palette.light,
        0.4f to Color.White,
        0.65f to palette.mid,
        1f to palette.deep,
    )
    fun colorAt(t: Float): Color {
        val wrapped = ((t % 1f) + 1f) % 1f
        for (i in 0 until base.lastIndex) {
            val (p0, c0) = base[i]
            val (p1, c1) = base[i + 1]
            if (wrapped in p0..p1) {
                val f = if (p1 > p0) (wrapped - p0) / (p1 - p0) else 0f
                return lerp(c0, c1, f)
            }
        }
        return palette.deep
    }
    val phase = ((timeSeconds * 0.14f) % 1f + 1f) % 1f
    val stops = mutableListOf(0f to colorAt(-phase))
    base.dropLast(1)
        .map { (pos, color) -> ((pos + phase) % 1f) to color }
        .sortedBy { it.first }
        .forEach { stops += it }
    stops += 1f to colorAt(1f - phase)
    return Brush.sweepGradient(colorStops = stops.toTypedArray(), center = center)
}

/**
 * Draws the liquid-metal ring just inside this element's edge,
 * following [shape]. Place after size/height in the modifier
 * chain; the ring is drawn over the element's own background but
 * only at the perimeter, so content stays legible.
 */
@Composable
fun Modifier.liquidMetalRing(
    shape: Shape,
    active: Boolean = true,
    ringWidth: Dp = 1.75.dp,
    muted: Boolean = false,
    // False = the ring is present but still (composer disc while
    // idle, user 2026-12-12: metal static until the model thinks,
    // animated while it thinks). The static sweep is used
    // and no frame clock runs.
    animated: Boolean = true,
): Modifier {
    val dark = LocalVibeDark.current
    val accent = LocalVibeAccent.current
    val palette = metalPalette(accent, dark, muted)
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }

    // Shader creation can fail on odd drivers; never let it take
    // the screen down — null means the animated sweep ring.
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createLiquidMetalShader() }.getOrNull()
        } else {
            null
        }
    }
    val shaderBrush = remember(shader) { shader?.let { ShaderBrush(it) } }
    val animate = active && animated && !muted && !reduced

    // Frame clock: runs only while the ring is active and the app
    // is resumed; leaving composition cancels it. Reading/writing
    // the state object (not a delegate) keeps frames in the draw
    // phase. No attached-visibility gate: that extra condition
    // could stick false and freeze a ring that should flow.
    LaunchedEffect(animate, resumed) {
        if (!animate || !resumed) return@LaunchedEffect
        var startMs = -1L
        val baseSeconds = timeState.floatValue
        while (true) {
            withFrameMillis { frameMs ->
                if (startMs < 0L) startMs = frameMs
                timeState.floatValue =
                    baseSeconds + (frameMs - startMs) / 1000f
            }
        }
    }

    return this.drawWithContent {
        drawContent()
        if (!active) return@drawWithContent
        val ringPx = ringWidth.toPx()
        val inset = ringPx / 2f
        val outlineSize = Size(
            width = (size.width - ringPx).coerceAtLeast(1f),
            height = (size.height - ringPx).coerceAtLeast(1f),
        )
        val outline = shape.createOutline(outlineSize, layoutDirection, this)
        val center = Offset(size.width / 2f, size.height / 2f)
        val brush: Brush = if (animated && !muted && shader != null && shaderBrush != null && !reduced) {
            val ok = runCatching {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("time", timeState.floatValue)
                shader.setFloatUniform(
                    "deepColor",
                    palette.deep.red, palette.deep.green, palette.deep.blue,
                )
                shader.setFloatUniform(
                    "midColor",
                    palette.mid.red, palette.mid.green, palette.mid.blue,
                )
                shader.setFloatUniform(
                    "lightColor",
                    palette.light.red, palette.light.green, palette.light.blue,
                )
            }.isSuccess
            if (ok) {
                shaderBrush
            } else {
                animatedMetalBrush(palette, center, timeState.floatValue)
            }
        } else if (animated && !muted && !reduced) {
            // No shader (old API / rejected): the phase-shifted
            // sweep still flows — animated never means frozen.
            animatedMetalBrush(palette, center, timeState.floatValue)
        } else {
            staticMetalBrush(palette, center)
        }
        withTransform({ translate(inset, inset) }) {
            // No DrawScope.drawOutline in this Compose version;
            // stroke the outline by kind instead.
            val stroke = Stroke(width = ringPx)
            when (outline) {
                is Outline.Rectangle -> drawRect(
                    brush = brush,
                    topLeft = outline.rect.topLeft,
                    size = outline.rect.size,
                    style = stroke,
                )
                is Outline.Rounded -> drawRoundRect(
                    brush = brush,
                    topLeft = Offset(
                        outline.roundRect.left,
                        outline.roundRect.top,
                    ),
                    size = Size(
                        outline.roundRect.width,
                        outline.roundRect.height,
                    ),
                    cornerRadius = outline.roundRect.topLeftCornerRadius,
                    style = stroke,
                )
                is Outline.Generic -> drawPath(
                    path = outline.path,
                    brush = brush,
                    style = stroke,
                )
            }
        }
    }
}
