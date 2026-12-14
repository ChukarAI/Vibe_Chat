package com.vibelocal.app.ui.common

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vibelocal.app.data.SurfaceEffect
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.LocalVibeSurfaceEffect
import kotlin.math.roundToInt
import com.vibelocal.app.ui.theme.kimiSoftShadow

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
): VibeGlass {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalVibeDark.current
    // FROSTED (user's second effect): the menu material
    // everywhere — near-opaque body, no backdrop. The caller's
    // glassier alphas only apply under GLASS.
    val frosted = LocalVibeSurfaceEffect.current == SurfaceEffect.FROSTED
    val alphaLight = if (frosted) maxOf(bodyAlphaLight, 0.97f) else bodyAlphaLight
    val alphaDark = if (frosted) maxOf(bodyAlphaDark, 0.93f) else bodyAlphaDark
    return remember(scheme, dark, alphaLight, alphaDark, edgeStrength) {
        val body = if (dark) {
            lerp(scheme.surface, scheme.primaryContainer, 0.06f)
                .copy(alpha = alphaDark)
        } else {
            lerp(Color.White, scheme.primaryContainer, 0.07f)
                .copy(alpha = alphaLight)
        }
        VibeGlass(
            container = body,
            sheen = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(
                        alpha = ((if (dark) 0.10f else 0.55f) * edgeStrength)
                            .coerceAtMost(0.85f),
                    ),
                    0.38f to Color.Transparent,
                    1f to scheme.onSurface.copy(alpha = if (dark) 0.10f else 0.04f),
                ),
            ),
            rim = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(
                        alpha = ((if (dark) 0.28f else 0.75f) * edgeStrength)
                            .coerceAtMost(0.95f),
                    ),
                    scheme.onSurface.copy(
                        alpha = ((if (dark) 0.16f else 0.12f) * edgeStrength)
                            .coerceAtMost(0.45f),
                    ),
                ),
            ),
        )
    }
}

/** Soft shadow + rim light for a glass surface of [shape]. */
@Composable
fun Modifier.vibeGlassEdge(glass: VibeGlass, shape: Shape): Modifier =
    this
        .then(kimiSoftShadow(shape, 28.dp))
        .border(width = 0.75.dp, brush = glass.rim, shape = shape)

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

/**
 * Real backdrop for a floating glass surface, drawn under its
 * content: the recorded band of chat behind the surface,
 * aligned by window coordinates.
 *
 * API 33+: platform blur, then one AGSL pass over the band —
 * bevel refraction (content pulled toward the centre near the
 * rim, easing out over ~10 dp, so bubbles bend as they pass
 * the edge), a whisper of colour fringing along that pull,
 * saturation lifted so colours stay vivid through the frost,
 * and a specular rim that catches light from the top-left.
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
                tween(280, easing = FastOutSlowInEasing)
            },
        )
    }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val blurLayer = rememberGraphicsLayer()
    val contentMoving = LocalGlassContentMoving.current
    // Last recorded backdrop signature. While the page is static
    // the recorded layer is redrawn as-is (identical picture,
    // no re-record); it re-records only when content
    // moves, the surface geometry shifts, or the theme flips.
    val recorded = remember {
        object {
            var size: IntSize? = null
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
        .onGloballyPositioned { bounds = it.boundsInWindow() }
        .clip(shape)
        .drawWithContent {
            val b = bounds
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
                val layerSize = IntSize(
                    size.width.roundToInt(),
                    size.height.roundToInt(),
                )
                val prevOffset = recorded.offset
                val geometryShifted = prevOffset == null ||
                    kotlin.math.abs(prevOffset.x - offset.x) > 0.5f ||
                    kotlin.math.abs(prevOffset.y - offset.y) > 0.5f
                if (!contentMoving() && recorded.size == layerSize &&
                    !geometryShifted && recorded.dark == dark &&
                    recorded.tint == tint
                ) {
                    // Static page: reuse the recorded glass.
                    blurLayer.alpha = strength.value
                    drawLayer(blurLayer)
                    drawContent()
                    return@drawWithContent
                }
                recorded.size = layerSize
                recorded.offset = offset
                recorded.dark = dark
                recorded.tint = tint
                blurLayer.renderEffect = when {
                    shader != null &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                        shader.setFloatUniform("size", size.width, size.height)
                        shader.setFloatUniform(
                            "radius",
                            cornerRadius.toPx(),
                        )
                        shader.setFloatUniform("density", density)
                        shader.setFloatUniform("dark", if (dark) 1f else 0f)
                        // Blur FIRST with the platform effect, then
                        // the shader refracts the blurred band
                        // (technique after vitro / liquid-glass
                        // materials). The old in-shader sparse
                        // 17-tap blur replicated every letter at
                        // each tap offset — text read oooooo
                        // (user, 2026-12-14).
                        val blurPx = 11.dp.toPx()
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
                        val blurRadiusPx = 28.dp.toPx()
                        BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp)
                    }
                    else -> null
                }
                blurLayer.record(size = layerSize) {
                    translate(left = offset.x, top = offset.y) {
                        drawLayer(backdrop)
                    }
                }
                blurLayer.alpha = strength.value
                drawLayer(blurLayer)
            }
            drawContent()
        }
}

private const val GLASS_BACKDROP_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float density;
uniform float dark;

half4 sampleAt(float2 p) {
    return content.eval(clamp(p, float2(0.5), size - 0.5));
}

half4 main(float2 coord) {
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
    // Bevel refraction: full pull at the outline, cubic ease to
    // nothing 12 dp in, so text bends curved as it passes
    // under the rim (user, 2026-12-13/14: keep the prism edge).
    float slope = 1.0 - clamp(inset / (12.0 * density), 0.0, 1.0);
    float2 shift = -dir * 8.0 * density * slope * slope * slope;
    float2 c = coord + shift;
    // Input arrives already platform-blurred; sample it once
    // per channel with colour fringing along the pull — no
    // sparse taps, so nothing repeats.
    half4 col = half4(
        sampleAt(c + shift * -0.14).r,
        sampleAt(c).g,
        sampleAt(c + shift * 0.14).b,
        sampleAt(c).a
    );
    float a = clamp(col.a, 0.0, 1.0);
    float3 rgb = a > 0.01 ? col.rgb / a : col.rgb;
    // Saturation lift: colours stay vivid through the frost.
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = mix(float3(luma), rgb, 1.15);
    // Light veil washes toward white; dark glass deepens a touch.
    rgb = mix(rgb, mix(rgb, float3(1.0), 0.24), 1.0 - dark);
    rgb = mix(rgb, rgb * 0.86, dark);
    // Specular rim catching light from the top-left.
    float2 light = normalize(float2(-0.45, -0.89));
    float facing = dot(dir, light);
    float rim = 1.0 - smoothstep(0.75 * density, 1.75 * density, inset);
    float edge = rim * (0.25 + 0.75 * abs(facing));
    rgb += edge * mix(0.28, 0.18, dark);
    float alpha = max(a, edge * 0.55);
    return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
}
"""
