package com.vibelocal.app.ui.common

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vibelocal.app.data.SurfaceEffect
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.LocalVibeSurfaceEffect
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Frosted-glass material for floating surfaces (dropdown menus,
 * composer). Technique after modern liquid-glass materials:
 * a heavily frosted, saturation-tinted body, a bright rim that
 * catches light at the top edge and falls to a hairline at the
 * bottom, and a soft diffuse shadow.
 *
 * Readability first (user, 2026-12-13: glassiness good, text
 * unreadable especially in light): a dropdown lives in its own
 * popup window, so there is no backdrop to blur behind it on
 * every API level — the frost itself must do the work. Light
 * glass is therefore 97% opaque white frost (text behind ghosts
 * at 3%, menu text at full contrast); dark glass, which already
 * read well, stays glassier at 93%. The accent pastel is mixed
 * in at a few percent for the saturated tint real frosted glass
 * picks up from its surroundings.
 *
 * The composer capsule is the one surface with a real backdrop:
 * bubbles scroll under it and (API 31+) are blurred behind it,
 * so it may run glassier — it passes lower body alphas. Menus
 * keep the near-opaque defaults above.
 */
/**
 * Liquid-glass layering (2026-12-29, from the Liquid Glass
 * design article the user pointed at): glass reads as one
 * material only when each surface knows its layer. Controls
 * sit ON a surface, so their rim is quieter; floating bars
 * carry the reference rim; sheets/menus float highest, so
 * their rim and tint step up. Body alphas never change by
 * layer — readability floors stay exactly as measured.
 */
enum class GlassLayer(internal val edgeScale: Float, internal val tintMix: Float) {
    CONTROL(0.9f, 0.04f),
    FLOATING(1f, 0.065f),
    SHEET(1.18f, 0.09f),
}

/**
 * Concentric corner radius: a surface nested [inset] inside
 * another keeps its corner centre on the outer corner's
 * centre when its radius is the outer radius minus the
 * inset. Same-radius nesting is what makes stacked glass
 * look pasted on instead of formed from one material.
 */
fun concentricRadius(outer: Dp, inset: Dp): Dp =
    (outer - inset).coerceAtLeast(0.dp)

/**
 * One motion family for every glass surface, so a sheet, the
 * composer morph and a travelling highlight move like the
 * same liquid instead of three unrelated tweens. Springs,
 * not durations: an interrupted motion keeps its velocity.
 * Reduced motion still snaps at every call site.
 */
object VibeLiquidMotion {
    /** Sheet/card travel: slight overshoot, settles once. */
    fun <T> surface(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.9f, stiffness = 420f)

    /** Highlight/disc travel inside a surface: the loved
     * overshoot glide, now shared instead of re-tuned. */
    fun <T> control(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.72f, stiffness = 300f)

    /** Morphs and fades that must not overshoot. */
    fun <T> settle(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 1f, stiffness = 380f)
}

class VibeGlass internal constructor(
    val container: Color,
    val sheen: Brush,
    val rim: Brush,
)

@Composable
fun rememberVibeGlass(
    bodyAlphaLight: Float = 0.97f,
    bodyAlphaDark: Float = 0.93f,
    // >1 strengthens rim + top sheen (expanded composer, whose
    // boundary against the chat read unclear — user, 2026-12-13).
    edgeStrength: Float = 1f,
    layer: GlassLayer = GlassLayer.FLOATING,
): VibeGlass {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalVibeDark.current
    // FROSTED (user's second effect): the menu material
    // everywhere — near-opaque body, no backdrop. The caller's
    // glassier alphas only apply under GLASS.
    val frosted = LocalVibeSurfaceEffect.current == SurfaceEffect.FROSTED
    // Below API 31 there is no backdrop blur at all, so the
    // glassy body alphas would show sharp text straight
    // through: same readability floor as Frosted there.
    val noBlur = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val alphaLight = if (frosted || noBlur) {
        maxOf(bodyAlphaLight, 0.97f)
    } else {
        bodyAlphaLight
    }
    val alphaDark = if (frosted || noBlur) {
        maxOf(bodyAlphaDark, 0.93f)
    } else {
        bodyAlphaDark
    }
    return remember(scheme, dark, alphaLight, alphaDark, edgeStrength, layer) {
        val edge = edgeStrength * layer.edgeScale
        val body = if (dark) {
            lerp(scheme.surface, scheme.primaryContainer, layer.tintMix)
                .copy(alpha = alphaDark)
        } else {
            lerp(Color.White, scheme.primaryContainer, layer.tintMix + 0.01f)
                .copy(alpha = alphaLight)
        }
        VibeGlass(
            container = body,
            sheen = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(
                        alpha = ((if (dark) 0.10f else 0.55f) * edge)
                            .coerceAtMost(0.85f),
                    ),
                    0.38f to Color.Transparent,
                    1f to scheme.onSurface.copy(alpha = if (dark) 0.10f else 0.04f),
                ),
            ),
            rim = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(
                        alpha = ((if (dark) 0.28f else 0.75f) * edge)
                            .coerceAtMost(0.95f),
                    ),
                    scheme.onSurface.copy(
                        alpha = ((if (dark) 0.16f else 0.12f) * edge)
                            .coerceAtMost(0.45f),
                    ),
                ),
            ),
        )
    }
}

// No bundled shadow+rim modifier: the shadow must sit outside
// the fill and the rim over it, so one chain position cannot
// serve both — bundled, the rim painted under the fill and
// vanished (lava-disc bug class, user 2026-12-18). Callers
// place kimiSoftShadow before the fill and the rim border
// after it explicitly.

/** Inner sheen layer: paint over the glass body, under content. */
fun Modifier.vibeGlassSheen(glass: VibeGlass, shape: Shape): Modifier =
    this.background(brush = glass.sheen, shape = shape)

/** Whether the content under the glass is actually moving
 * (scrolling / streaming), read in the draw phase. Static page:
 * the last recorded backdrop is reused as-is — no re-record
 * of the list or the band — so a still chat pays ~nothing
 * (user, 2026-12-14). Default true: surfaces outside chat
 * (Customization preview) always record. */
val LocalGlassContentMoving = compositionLocalOf<() -> Boolean> { { true } }

/** Page-shift tick (drawer slide progress), read in the
 * composition phase of every glass surface. The page moves by
 * an ancestor graphicsLayer transform, which does not by
 * itself re-run a descendant's draw: a wide surface (model
 * pill, composer capsule) slid mostly off the right edge kept
 * its recorded full-size render-effect layer, and the
 * hardware clip of that layer dropped the effect entirely —
 * plain transparent pill/capsule in the drawer peek, sharp
 * text showing through, while the small menu disc, fully on
 * screen, stayed glassy (user, 2026-12-15, twice: reading
 * the tick in the draw phase alone did not re-record the
 * slice on device). Reading it in composition recomposes
 * only this modifier's scope per slide frame — a handful of
 * small surfaces for the 320 ms slide — so the visible slice
 * is re-recorded every frame and, crucially, once more at
 * rest with the exact final geometry (see vibeGlassBackdrop). */
val LocalGlassPageShift = compositionLocalOf<() -> Float> { { 0f } }

/**
 * Real backdrop for a floating glass surface, drawn under its
 * content: the recorded band of chat behind the surface,
 * aligned by window coordinates.
 *
 * API 33+: slight platform blur (3 dp), then one AGSL pass
 * over the band — bevel refraction (content pulled up to
 * 26 dp toward the centre at the rim, easing out over 12 dp,
 * so text and icons bend hard as they pass the edge), strong
 * colour fringing along that pull, saturation lifted, a
 * material veil that keeps bent glyphs recognisable, and a
 * specular rim that catches light from the top-left.
 * Calibration follows the reference liquid-glass material
 * the user pointed at (2026-12-14): blur 2.5 dp, refraction
 * 26 dp over a 12 dp bevel — our earlier 11 dp blur / 8 dp
 * pull smeared everything into frost and Glass read as
 * Frosted.
 * Techniques after modern liquid-glass materials, written
 * natively here; no library, no Compose upgrade.
 *
 * API 31-32: platform blur of the same band. Below that, or
 * while nothing scrolls under the surface ([active] false),
 * nothing is drawn and the frosted body alone carries the
 * glass — never a crash, never a blank.
 *
 * [active] flips the moment the list can scroll a single
 * pixel, so the backdrop strength fades in/out over ~280 ms
 * instead of popping: a 1 px scroll used to switch the whole
 * tint/rim on in one frame (user, 2026-12-14). The fade reads
 * in the draw phase only — no recomposition, and nothing runs
 * once it settles. Reduced motion snaps.
 */
@Composable
fun Modifier.vibeGlassBackdrop(
    backdrop: GraphicsLayer?,
    // Provider, read in the draw phase only: a plain Offset
    // parameter forced callers to read their measured origin in
    // composition, so a surface inside a scrolling page (the
    // Settings appearance preview) recomposed per scroll frame
    // as its window position changed.
    backdropOriginWindow: () -> Offset,
    active: Boolean,
    shape: Shape,
    cornerRadius: Dp,
): Modifier {
    val dark = LocalVibeDark.current
    val tint = MaterialTheme.colorScheme.primaryContainer
    // FROSTED: no backdrop pass at all — the frosted body
    // alone carries the surface (and no shader runs).
    val glassEffect = LocalVibeSurfaceEffect.current == SurfaceEffect.GLASS
    val reducedMotion = rememberReducedMotion()
    val strength = remember { Animatable(0f) }
    LaunchedEffect(active, glassEffect, reducedMotion) {
        strength.animateTo(
            targetValue = if (active && glassEffect) 1f else 0f,
            animationSpec = if (reducedMotion) {
                snap()
            } else {
                VibeLiquidMotion.settle()
            },
        )
    }
    // Plain holder, not snapshot state: the coordinates are
    // read only in the draw phase below, and a state write
    // on every layout scheduled a redundant redraw of every
    // glass surface. Layout changes invalidate draw on
    // their own; the drawer slide invalidates via pageShift.
    val coords = remember {
        object { var value: LayoutCoordinates? = null }
    }
    // Offset of the backdrop origin relative to this surface,
    // as snapshot state read only in the draw phase. A pure
    // placement change does not invalidate draw: when the
    // keyboard closed, the composer capsule slid down over
    // empty page but its recorded glass layer was simply
    // translated with it, so the text that had been behind
    // the raised capsule ghosted inside it for ~0.5 s until
    // some unrelated invalidation re-ran the draw (user,
    // 2026-12-29). Writing this state when the relative
    // offset actually moves invalidates exactly the draw, so
    // the slice re-samples the backdrop at the new position
    // on the next frame and once more at rest. Surfaces that
    // move together with their backdrop (Settings preview
    // scrolling, drawer slide) keep a constant relative
    // offset and pay nothing.
    val relativeOffset = remember { mutableStateOf<Offset?>(null) }
    val view = LocalView.current
    val pageShift = LocalGlassPageShift.current
    // Composition-phase read (see LocalGlassPageShift): every
    // slide frame recomposes this scope and invalidates the
    // draw below, including the final rest frame.
    pageShift()
    val blurLayer = rememberGraphicsLayer()
    val contentMoving = LocalGlassContentMoving.current
    // Last recorded backdrop signature. While the page is static
    // the recorded layer is redrawn as-is (identical picture,
    // no re-record); it re-records only when content
    // moves, the surface geometry shifts, or the theme flips.
    val recorded = remember {
        object {
            var size: IntSize? = null
            var fullSize: IntSize? = null
            var origin: Offset? = null
            var offset: Offset? = null
            var dark: Boolean? = null
            var tint: Color? = null
        }
    }
    // Shader creation can fail on odd drivers; null falls back
    // to the platform blur.
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(GLASS_BACKDROP_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    return this
        .onGloballyPositioned {
            coords.value = it
            if (backdrop != null && it.isAttached) {
                val rel = backdropOriginWindow() -
                    it.boundsInWindow().topLeft
                val prev = relativeOffset.value
                if (prev == null ||
                    kotlin.math.abs(prev.x - rel.x) > 0.5f ||
                    kotlin.math.abs(prev.y - rel.y) > 0.5f
                ) {
                    relativeOffset.value = rel
                }
            }
        }
        .clip(shape)
        .drawWithContent {
            // Draw-phase read: a relative-offset change (the
            // capsule travelling with the keyboard) invalidates
            // this draw so the slice below re-samples instead
            // of translating its stale recording (see
            // relativeOffset above).
            relativeOffset.value
            // Re-draw while the page slides over the drawer
            // (see LocalGlassPageShift): the visible part of
            // this surface changes per frame even though its
            // layout does not.
            pageShift()
            // Live bounds: the stored coordinates reflect the
            // ancestor page transform at draw time, unlike a
            // Rect captured in onGloballyPositioned, which
            // does not re-fire for a graphicsLayer slide.
            val b = coords.value?.takeIf { it.isAttached }?.boundsInWindow()
            // Keep drawing the last recorded band while the
            // strength fades out, so the tint melts away
            // instead of cutting off with [active].
            if (strength.value > 0.003f && backdrop != null && b != null &&
                size.width > 0f && size.height > 0f
            ) {
                // Window offset -> this surface's local offset.
                // An ancestor transform (the page sliding/scaling
                // over the drawer, scaleY ~0.958 in the peek)
                // scales window distances but not the recorded
                // band: uncorrected, the capsule would sample
                // bubbles ~29 dp away from the ones under it.
                // The bounds/size ratio is that ancestor scale,
                // per axis, so the band stays aligned under any
                // transform — and the corrected offset is
                // constant through the drawer slide, so the
                // static-reuse path below still hits.
                val windowOffset = backdropOriginWindow() - b.topLeft
                val scaleX = if (size.width > 0f) {
                    (b.width / size.width).takeIf { it > 0.01f } ?: 1f
                } else {
                    1f
                }
                val scaleY = if (size.height > 0f) {
                    (b.height / size.height).takeIf { it > 0.01f } ?: 1f
                } else {
                    1f
                }
                val offset = Offset(
                    windowOffset.x / scaleX,
                    windowOffset.y / scaleY,
                )
                // Record only the part of the surface that is
                // actually inside the window. A render-effect
                // layer extending far past the right edge (the
                // pill and capsule in the drawer peek) loses
                // its effect under the hardware clip and reads
                // plain solid; the visible slice keeps it.
                val viewW = view.width.toFloat()
                val viewH = view.height.toFloat()
                val visLeft = if (viewW > 0f) {
                    ((0f - b.left) / scaleX).coerceIn(0f, size.width)
                } else {
                    0f
                }
                val visTop = if (viewH > 0f) {
                    ((0f - b.top) / scaleY).coerceIn(0f, size.height)
                } else {
                    0f
                }
                val visRight = if (viewW > 0f) {
                    ((viewW - b.left) / scaleX).coerceIn(0f, size.width)
                } else {
                    size.width
                }
                val visBottom = if (viewH > 0f) {
                    ((viewH - b.top) / scaleY).coerceIn(0f, size.height)
                } else {
                    size.height
                }
                if (visRight - visLeft < 1f || visBottom - visTop < 1f) {
                    drawContent()
                    return@drawWithContent
                }
                val layerOrigin = Offset(
                    floor(visLeft),
                    floor(visTop),
                )
                // Floored, never ceiled: the recorded layer
                // must end inside the window, not a fraction
                // of a pixel past its edge.
                val layerSize = IntSize(
                    floor(visRight - layerOrigin.x).roundToInt()
                        .coerceAtLeast(1),
                    floor(visBottom - layerOrigin.y).roundToInt()
                        .coerceAtLeast(1),
                )
                val fullSize = IntSize(
                    size.width.roundToInt(),
                    size.height.roundToInt(),
                )
                val prevOffset = recorded.offset
                val prevOrigin = recorded.origin
                val geometryShifted = prevOffset == null ||
                    prevOrigin == null ||
                    kotlin.math.abs(prevOffset.x - offset.x) > 0.5f ||
                    kotlin.math.abs(prevOffset.y - offset.y) > 0.5f ||
                    kotlin.math.abs(prevOrigin.x - layerOrigin.x) > 0.5f ||
                    kotlin.math.abs(prevOrigin.y - layerOrigin.y) > 0.5f
                if (!contentMoving() && recorded.size == layerSize &&
                    recorded.fullSize == fullSize &&
                    !geometryShifted && recorded.dark == dark &&
                    recorded.tint == tint
                ) {
                    // Static page: reuse the recorded glass.
                    blurLayer.alpha = strength.value
                    clipRect(
                        left = layerOrigin.x,
                        top = layerOrigin.y,
                        right = layerOrigin.x + layerSize.width,
                        bottom = layerOrigin.y + layerSize.height,
                    ) {
                        translate(
                            left = layerOrigin.x,
                            top = layerOrigin.y,
                        ) {
                            drawLayer(blurLayer)
                        }
                    }
                    drawContent()
                    return@drawWithContent
                }
                recorded.size = layerSize
                recorded.fullSize = fullSize
                recorded.origin = layerOrigin
                recorded.offset = offset
                recorded.dark = dark
                recorded.tint = tint
                blurLayer.renderEffect = when {
                    shader != null &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                        shader.setFloatUniform("size", size.width, size.height)
                        shader.setFloatUniform(
                            "origin",
                            layerOrigin.x,
                            layerOrigin.y,
                        )
                        shader.setFloatUniform(
                            "layerSize",
                            layerSize.width.toFloat(),
                            layerSize.height.toFloat(),
                        )
                        shader.setFloatUniform(
                            "radius",
                            cornerRadius.toPx(),
                        )
                        shader.setFloatUniform("density", density)
                        shader.setFloatUniform("dark", if (dark) 1f else 0f)
                        // Blur FIRST with the platform effect, then
                        // the shader refracts the blurred band.
                        // The blur is deliberately slight (3 dp,
                        // reference liquid-glass material: 2.5 dp):
                        // at the old 11 dp the text under the glass
                        // smeared into frost and the rim bend had
                        // nothing recognisable left to distort, so
                        // Glass read as Frosted (user, 2026-12-14).
                        // The old in-shader sparse
                        // 17-tap blur replicated every letter at
                        // each tap offset — text read oooooo
                        // (user, 2026-12-14).
                        val blurPx = 3.dp.toPx()
                        RenderEffect.createChainEffect(
                            RenderEffect.createRuntimeShaderEffect(shader, "content"),
                            RenderEffect.createBlurEffect(
                                blurPx,
                                blurPx,
                                android.graphics.Shader.TileMode.CLAMP,
                            ),
                        ).asComposeRenderEffect()
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                        val blurRadiusPx = 6.dp.toPx()
                        BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp)
                    }
                    else -> null
                }
                blurLayer.record(size = layerSize) {
                    translate(
                        left = offset.x - layerOrigin.x,
                        top = offset.y - layerOrigin.y,
                    ) {
                        drawLayer(backdrop)
                    }
                }
                blurLayer.alpha = strength.value
                clipRect(
                    left = layerOrigin.x,
                    top = layerOrigin.y,
                    right = layerOrigin.x + layerSize.width,
                    bottom = layerOrigin.y + layerSize.height,
                ) {
                    translate(
                        left = layerOrigin.x,
                        top = layerOrigin.y,
                    ) {
                        drawLayer(blurLayer)
                    }
                }
            }
            drawContent()
        }
}

private const val GLASS_BACKDROP_AGSL = """
uniform shader content;
uniform float2 size;
uniform float2 origin;
uniform float2 layerSize;
uniform float radius;
uniform float density;
uniform float dark;

half4 sampleAt(float2 p) {
    // p is in full-surface coordinates; the recorded layer
    // holds only the visible slice starting at origin.
    return content.eval(
        clamp(p - origin, float2(0.5), layerSize - 0.5));
}

half4 main(float2 layerCoord) {
    float2 coord = layerCoord + origin;
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - halfSize + r;
    float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float inset = max(-sd, 0.0);
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 dir = (q.x > 0.0 && q.y > 0.0)
        ? normalize(q) * s
        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));
    // Bevel refraction, reference liquid-glass calibration:
    // content pulled toward the centre by up to 26 dp at the
    // outline, cubic ease to nothing 12 dp in, so text and
    // icons bend hard as they pass under the rim. The old
    // 8 dp pull was a third of this and barely read.
    float slope = 1.0 - clamp(inset / (12.0 * density), 0.0, 1.0);
    // Clamp the pull to the surface: on a 44 dp disc the full
    // 26 dp crosses the centre and the rim shows content from
    // the opposite side instead of bending the edge.
    float pull = min(26.0 * density, min(halfSize.x, halfSize.y) * 0.9);
    float2 shift = -dir * pull * slope * slope * slope;
    float2 c = coord + shift;
    // Input arrives already platform-blurred; sample it once
    // per channel, colours split along the pull (fringe 0.20
    // of the shift each way = the reference material's strong
    // dispersion) — no sparse taps, so nothing repeats.
    half4 col = half4(
        sampleAt(c - shift * 0.20).r,
        sampleAt(c).g,
        sampleAt(c + shift * 0.20).b,
        sampleAt(c).a
    );
    float a = clamp(col.a, 0.0, 1.0);
    float3 rgb = a > 0.01 ? col.rgb / a : col.rgb;
    // Saturation lift: colours stay vivid through the glass.
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = mix(float3(luma), rgb, 1.10);
    luma = clamp(dot(rgb, float3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
    // Material veil (reference curve, brightness 0.35 — between
    // its Regular 0.5 and Clear 0.1, user asked a bit more
    // transparent): light glass washes dark content up toward
    // mid-grey but leaves bright content alone, so bent glyphs
    // stay recognisable instead of frosting over; dark glass
    // deepens colour, lifts black a little and holds bright
    // content down.
    float3 pale = mix(rgb, float3(luma), 0.203)
        + 0.35 * (1.32 - 1.34 * luma);
    float3 vivid = max(mix(float3(luma), rgb, 1.0 + 0.18 * 0.35), 0.0);
    float lift = 0.19 * pow(1.0 - luma, 16.0);
    float shade = pow(max(luma - 0.33, 0.0), 1.5);
    float3 deep = max(vivid * (1.0 + 0.08 * 0.35)
        + 0.35 * (lift - shade), 0.0);
    rgb = mix(pale, deep, dark);
    // Specular rim catching light from the top-left, with the
    // colour under it pushed vivid so the prism edge glows.
    float2 light = normalize(float2(-0.45, -0.89));
    float facing = dot(dir, light);
    float rim = 1.0 - smoothstep(0.75 * density, 1.25 * density, inset);
    float edge = rim * (0.11 + 0.89 * abs(facing));
    float rimLuma = dot(clamp(rgb, 0.0, 1.0),
        float3(0.2126, 0.7152, 0.0722));
    rgb = mix(rgb, mix(float3(rimLuma), rgb, 1.45), edge * 0.65);
    rgb += edge * mix(0.38, 0.26, dark);
    float alpha = max(a, edge * 0.55);
    return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
}
"""
