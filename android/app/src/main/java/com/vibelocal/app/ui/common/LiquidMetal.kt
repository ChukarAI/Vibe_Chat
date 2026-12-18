package com.vibelocal.app.ui.common

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vibelocal.app.ui.theme.LocalVibeDark
import kotlinx.coroutines.delay

/**
 * Liquid-metal ring (visual-effects round, 2026-12-12).
 *
 * Inspiration: metal-fx (metal.jakubantalik.com, MIT) — an animated
 * liquid-metal ring around buttons/chips — recreated
 * natively in Compose; no web code copied. The shader below is our
 * own AGSL, written for this app: a slow angular flow through a
 * light silver-metal palette (soft grey, pale silver mid, near-
 * white light, white highlight), with a brighter variant for
 * dark. Two energies (user, 2026-12-13): idle rings flow
 * slowly; while the model answers (or loads) the flow speeds
 * up, easing between the two. Clarified 2026-12-18 after the
 * user said the animation was not very visible: a narrower
 * travelling highlight, a darker counter-band opposite it,
 * stronger idle contrast and a slightly faster idle flow
 * (~13 s per revolution idle, ~3.7 s answering) — same single
 * ring pass at the same ~30 fps clock, no extra cost. The ring
 * is always silver metal, whatever the accent theme (user,
 * 2026-12-12: back to the previous silver, not theme colour). It
 * is a thin 2 dp ring at the element's edge, never a fill, so
 * labels and icons stay fully legible.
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
 *   While the chat list scrolls the clock ticks at ~10 fps
 *   instead of ~30 fps (see [LocalChatListScrolling]) — same
 *   flow speed and contrast, fewer re-draws; it never freezes.
 *
 * Applied tastefully to primary actions only: the active send
 * disc, the drawer New chat capsule, the Models Download pill,
 * the picker Load disc, and the chat-top model pill.
 */

/**
 * Whether decorative animation may run here. The drawer peek
 * and the picker both leave part of the chat visible, and
 * freezing that visible part read as broken (user,
 * 2026-12-14: optimisation matters, beauty matters more), so
 * providers now keep this true; consumers still sleep in the
 * background and under reduced motion, and their clocks are
 * throttled. Kept as a gate for any surface that one day
 * covers the page completely.
 */
val LocalVibeAnimationsVisible = compositionLocalOf { true }

/**
 * Whether the chat message list is actively scrolling, as a
 * reader the decorative clocks poll on their own tick (the
 * [LocalGlassContentMoving] pattern — no new collector, and
 * reading it never recomposes chat). Chat provides a stable
 * reader over its LazyListState; everywhere else the default
 * keeps full rate. While it reads true, the lava orb and the
 * liquid-metal ring tick at ~10 fps instead of ~30 fps (user
 * idea, 2026-12-18): the effects keep moving at the same
 * speed and strength — nothing freezes or lightens — they
 * just re-draw less often while the list owns the frame
 * budget.
 */
val LocalChatListScrolling = compositionLocalOf<() -> Boolean> { { false } }

/**
 * One decorative-animation tick: 33 ms (~30 fps) normally,
 * 99 ms (~10 fps) while [listScrolling] reads true. The
 * wait is sliced at 33 ms so a scroll that stops mid-tick
 * returns to full rate within one slice instead of waiting
 * out the whole 99 ms, and a scroll that starts mid-tick
 * stretches that tick. Slices only re-read the flag — no
 * state write, no draw invalidation until the tick lands.
 * Callers derive phase from wall-clock / integrated dt, so
 * the coarser tick changes update rate only, never phase:
 * no jump or reset when scrolling starts or stops.
 */
internal suspend fun awaitAnimationTick(listScrolling: () -> Boolean) {
    var waitedMs = 0L
    while (true) {
        val targetMs = if (listScrolling()) 99L else 33L
        if (waitedMs >= targetMs) return
        val sliceMs = minOf(33L, targetMs - waitedMs)
        delay(sliceMs)
        waitedMs += sliceMs
    }
}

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
 * sine waves around the element centre mix the silver deep tone
 * into its mid tone, and a highlight band drifts around the ring.
 * The highlight band completes a revolution in about seven
 * seconds at time-rate 1; the clock scales that rate by energy
 * (idle ~0.55x = ~13 s/rev, answering ~1.9x = ~3.7 s/rev).
 */
private const val LIQUID_METAL_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float3 deepColor;
uniform float3 midColor;
uniform float3 lightColor;
uniform float energy;

half4 main(float2 fragCoord) {
    float2 p = (fragCoord - resolution * 0.5) / max(resolution.x, resolution.y);
    float angle = atan(p.y, p.x);

    // Silver palette (see metalPalette).
    float3 deep = deepColor;
    float3 mid = midColor;
    float3 light = lightColor;

    float flow = 0.5 + 0.5 * sin(angle * 2.0 - time * 1.15
        + 1.3 * sin(angle * 3.0 + time * 0.55));
    // Narrow travelling highlight: a broad band read as a
    // static pale ring on device (user, 2026-12-18), so the
    // bright arc is tighter and a darker counter-band travels
    // opposite it — the pair makes the motion unmistakable at
    // a glance without another draw pass.
    float band = pow(
        0.5 + 0.5 * sin(angle - time * 0.90
            + 0.8 * sin(angle * 2.0 - time * 0.45)),
        7.0
    );
    float shadow = pow(
        0.5 + 0.5 * sin(angle - time * 0.90 + 3.14159
            + 0.8 * sin(angle * 2.0 - time * 0.45)),
        6.0
    );
    float sheen = 0.5 - p.y;

    // Idle (energy 0) is calmer than answering (energy 1) but
    // no longer washed out: both keep a readable bright arc
    // and dark counter-arc.
    float bandGain = mix(0.80, 1.0, energy);
    float flowGain = mix(0.80, 1.0, energy);
    float3 col = mix(mid, mix(deep, mid, smoothstep(0.15, 0.85, flow)), flowGain);
    col = mix(col, deep * 0.68, shadow * mix(0.55, 0.75, energy));
    col = mix(col, light, band * bandGain);
    col = mix(col, float3(1.0), band * sheen * mix(0.35, 0.60, energy));
    return half4(col, 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidMetalShader(): RuntimeShader =
    RuntimeShader(LIQUID_METAL_AGSL)

/** Silver-metal palette, independent of the accent theme (user,
 * 2026-12-12). Dark lifts every stop toward white so the ring
 * reads on #121212. [muted] pulls the stops together — the quiet
 * Unload version of the same silver ring. */
private data class MetalPalette(val deep: Color, val mid: Color, val light: Color)

private fun metalPalette(dark: Boolean, muted: Boolean): MetalPalette {
    val base = if (dark) {
        MetalPalette(
            Color(0xFF7E8892), Color(0xFFB8C2CB), Color(0xFFF7F9FA),
        )
    } else {
        // Light silver, but deep is a clear step below mid:
        // the earlier near-equal stops made the moving arc
        // disappear into the ring (user, 2026-12-18).
        MetalPalette(
            Color(0xFF77828D), Color(0xFFB9C3CC), Color(0xFFF7F9FA),
        )
    }
    if (!muted) return base
    return MetalPalette(
        deep = lerp(base.deep, base.mid, 0.20f),
        mid = base.mid,
        light = base.light,
    )
}

/** Static sweep gradient — the below-API-33 / reduced-motion /
 * still ring, in the same silver palette as the shader. */
private fun staticMetalBrush(palette: MetalPalette, center: Offset): Brush =
    Brush.sweepGradient(
        colors = listOf(
            palette.deep, palette.light, Color.White,
            palette.mid, palette.deep, palette.mid, palette.deep,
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
    energy: Float,
): Brush {
    // Idle is calmer than answering, but only slightly: the
    // old half-dampened stops hid the motion (2026-12-18).
    // Two deep arcs alternate with the bright arc, matching
    // the shader's highlight/counter-band pair.
    fun dampen(c: Color): Color = lerp(c, palette.mid, (1f - energy) * 0.25f)
    val base = listOf(
        0f to dampen(palette.deep),
        0.18f to dampen(palette.light),
        0.30f to dampen(Color.White),
        0.48f to palette.mid,
        0.72f to dampen(palette.deep),
        0.88f to palette.mid,
        1f to dampen(palette.deep),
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
        return dampen(palette.deep)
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
    ringWidth: Dp = 2.dp,
    muted: Boolean = false,
    // False = the ring is present but still (muted Unload /
    // disabled discs). Otherwise the ring always flows: slowly
    // and subtly at idle, faster and stronger while [fast]
    // (model answering/loading) — user, 2026-12-13.
    animated: Boolean = true,
    fast: Boolean = false,
): Modifier {
    val dark = LocalVibeDark.current
    val palette = metalPalette(dark, muted)
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val visible = LocalVibeAnimationsVisible.current
    val listScrolling = LocalChatListScrolling.current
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
    val animate = active && animated && !muted && !reduced && visible

    // Energy 0 = idle (slow, subtle), 1 = answering (fast,
    // strong). Eased so speed and contrast ramp together instead
    // of jumping when generation starts/stops.
    val energy = remember { Animatable(if (fast) 1f else 0f) }
    LaunchedEffect(fast, reduced, visible) {
        val target = if (fast) 1f else 0f
        if (reduced || !visible) energy.snapTo(target)
        else energy.animateTo(target, tween(durationMillis = 700))
    }

    // Frame clock: runs only while the ring is active and the app
    // is resumed; leaving composition cancels it. Phase is
    // integrated (dt x rate) so changing speed never jumps the
    // band. Idle rate 0.55x (~13 s/rev), answering 1.9x
    // (~3.7 s/rev) against the shader's ~7 s base revolution.
    // Reading/writing state objects (not delegates) keeps frames
    // in the draw phase. No attached-visibility gate: that extra
    // condition could stick false and freeze a ring that should
    // flow.
    LaunchedEffect(animate, resumed) {
        if (!animate || !resumed) return@LaunchedEffect
        var lastMs = System.currentTimeMillis()
        while (true) {
            // ~30 fps by deadline, ~10 fps while the chat
            // list scrolls (awaitAnimationTick). Frame-gate +
            // sleep quantised to the vsync after the sleep
            // and, on a busy main thread during generation,
            // dropped to a few fps (the background field
            // measured ~3). A plain deadline updates the
            // draw-phase clock; the next presented frame
            // picks it up and missed deadlines skip instead
            // of bursting. Phase still integrates dt x rate,
            // so the longer scroll tick advances the band by
            // the same amount per second — coarser updates,
            // never a jump, and full rate resumes the moment
            // scrolling stops.
            awaitAnimationTick(listScrolling)
            val nowMs = System.currentTimeMillis()
            val dt = (nowMs - lastMs) / 1000f
            lastMs = nowMs
            val rate = 0.55f + (1.9f - 0.55f) * energy.value
            timeState.floatValue += dt * rate
        }
    }

    // Own layer: a ring tick re-records only this element,
    // not the surface/page layer around it (the composer
    // capsule, with its text field, used to re-record at
    // ring rate during generation).
    return this.graphicsLayer { }.drawWithContent {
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
                shader.setFloatUniform("energy", energy.value)
            }.isSuccess
            if (ok) {
                shaderBrush
            } else {
                animatedMetalBrush(palette, center, timeState.floatValue, energy.value)
            }
        } else if (animated && !muted && !reduced) {
            // No shader (old API / rejected): the phase-shifted
            // sweep still flows — animated never means frozen.
            animatedMetalBrush(palette, center, timeState.floatValue, energy.value)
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
