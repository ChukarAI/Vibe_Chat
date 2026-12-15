package com.vibelocal.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Cold-start splash, X-style: the plain VL mark rests a beat on the
 * flat app background — no disc, no circular border, no halo — dips
 * a touch, then zooms up and the camera passes through the
 * four-point star cut out of its centre into the app underneath.
 *
 * The first frame is the system splash itself: on Android 12+ the
 * theme points `windowSplashScreenAnimatedIcon` at the same plain
 * mark drawable (ic_splash_mark / _white) on the same background
 * colour, and this overlay draws that drawable at the same 288 dp
 * canvas size the system uses for a splash icon without an icon
 * background — so the hand-off cannot jump and no circle ever
 * shows. The launcher icon keeps its disc; only the splash is
 * plain. Black mark on the light background, white on the dark
 * one, exactly like the reference.
 *
 * Performance is the whole design here, because two earlier
 * versions still felt extremely heavy on device. The previous
 * version redrew a full-screen canvas every frame: an
 * anti-aliased clip-path mask the size of the screen, a
 * full-screen alpha rect, and a full-screen scaled bitmap, all
 * over the app drawing underneath — three full-screen passes
 * plus a clip mask per frame on a 120 Hz panel. This version
 * rasterises the ENTIRE splash scene once — flat background
 * with the star hole clipped out of it, mark on top — into a
 * single two-thirds-resolution bitmap, then animates nothing
 * but the graphics layer's scale and alpha. The layer is a
 * cached GPU texture; each frame is one transform of that
 * texture, with no recomposition (progress is read inside the
 * layer block), no canvas redraw, no clip, and no path work.
 * Scaling the background with the mark is invisible (it is one
 * flat colour), and the star hole scales in lockstep with the
 * mark's own cut-out because they are the same pixels, so the
 * app is genuinely revealed through the star exactly as before.
 * The whole overlay fades only in the last stretch, once the
 * mark's arms are leaving the screen, like the reference's
 * black corners melting away at the end.
 *
 * Cold-start work is also kept out of the zoom's way: the app
 * underneath is not even composed until the rest frame has
 * drawn (composition then happens while the mark is still
 * static, so its cost cannot stutter the move), the clock
 * starts only after that, and the app is not drawn until the
 * star hole is about to open. Clock updates are capped at
 * 60/s even on 120 Hz panels. Total ~560 ms of motion.
 * Skipped entirely under reduced motion and on activity
 * restore ([play] is false when there is saved state); warm
 * resumes never replay it because the overlay state is
 * already finished.
 */
@Composable
fun SplashZoom(play: Boolean, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var finished by remember { mutableStateOf(!play || reduced) }
    // Compose the app only after the rest frame has drawn: its
    // cold-start composition cost then lands while the mark is
    // static instead of competing with the zoom. The overlay
    // clock waits for this too (see startClock).
    var composeContent by remember { mutableStateOf(finished) }
    // The app is not DRAWN until the star hole is about to
    // open: drawing the whole chat — glass backdrop included —
    // under a covered screen competed with the zoom for the GPU.
    var reveal by remember { mutableStateOf(finished) }
    LaunchedEffect(finished) {
        if (!finished && !composeContent) {
            withFrameNanos { }
            composeContent = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (composeContent) {
            // While the overlay covers the app, the content under
            // it is invisible: keep it out of the accessibility
            // tree and out of focus order too, not just pointer-
            // blocked — TalkBack could otherwise explore and
            // activate UI the user cannot see yet. Both restore
            // the moment the splash finishes.
            Box(
                modifier = if (finished) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxSize()
                        .clearAndSetSemantics { }
                        .focusProperties { canFocus = false }
                        .drawWithContent { if (reveal) drawContent() }
                },
            ) {
                content()
            }
        }
        if (!finished) {
            SplashOverlay(
                startClock = composeContent,
                onReveal = { reveal = true },
                onFinished = { finished = true },
            )
        }
    }
}

@Composable
private fun SplashOverlay(
    startClock: Boolean,
    onReveal: () -> Unit,
    onFinished: () -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    // Plain mark, black on light / white on dark — the same two
    // drawables the Android 12+ system splash uses (values-v31
    // themes), picked by the resolved background so a forced
    // light/dark mode still matches its own splash.
    val mark = painterResource(
        if (background.luminance() < 0.5f) {
            R.drawable.ic_splash_mark_white
        } else {
            R.drawable.ic_splash_mark
        },
    )
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(startClock) {
        if (!startClock) return@LaunchedEffect
        // Let the exact-rest frame draw with the app composed
        // underneath before the clock starts, so the hand-off
        // from the system splash cannot jump mid-dip.
        withFrameNanos { }
        withFrameNanos { }
        // 60 updates a second is plenty for a 560 ms zoom; on a
        // 120 Hz panel an uncapped clock doubled the composite
        // work for no visible gain.
        var startNanos = 0L
        var lastUpdateNanos = 0L
        var revealed = false
        while (progress.floatValue < 1f) {
            withFrameNanos { now ->
                if (startNanos == 0L) {
                    startNanos = now
                    lastUpdateNanos = now
                }
                val elapsedMs = (now - startNanos) / 1_000_000f
                if (now - lastUpdateNanos >= FrameIntervalNanos || elapsedMs >= TimelineMs) {
                    lastUpdateNanos = now
                    progress.floatValue = (elapsedMs / TimelineMs).coerceIn(0f, 1f)
                    if (!revealed && progress.floatValue >= RevealAtProgress) {
                        revealed = true
                        onReveal()
                    }
                }
            }
        }
        onFinished()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val widthPx = with(density) { maxWidth.toPx() }
    val heightPx = with(density) { maxHeight.toPx() }
    // The mark drawable's own canvas: 288 dp, the size the
    // system splash draws it at without an icon background.
    // The VL inside is ~105 dp wide; everything around it is
    // transparent, so there is no disc to see.
    val markSize = with(density) { 288.dp.toPx() }
    val centre = Offset(widthPx / 2f, heightPx / 2f)
    val starCentre = Offset(
        centre.x + (StarCentreX - 0.5f) * markSize,
        centre.y + (StarCentreY - 0.5f) * markSize,
    )
    // Rasterise the whole scene once at two-thirds resolution:
    // background with the star hole clipped out, mark on top.
    // Two-thirds keeps the rest frame crisp against the system
    // splash while cutting the one-time raster and the texture
    // upload to under half of full-screen.
    val layoutDirection = LocalLayoutDirection.current
    val scene = remember(mark, background, widthPx, heightPx, markSize) {
        val bitmapWidth = (widthPx * SceneScale).roundToInt().coerceAtLeast(1)
        val bitmapHeight = (heightPx * SceneScale).roundToInt().coerceAtLeast(1)
        ImageBitmap(bitmapWidth, bitmapHeight).also { bitmap ->
            CanvasDrawScope().draw(
                density,
                layoutDirection,
                ComposeCanvas(bitmap),
                Size(bitmapWidth.toFloat(), bitmapHeight.toFloat()),
            ) {
                withTransform({
                    scale(
                        bitmapWidth / widthPx,
                        bitmapHeight / heightPx,
                        Offset.Zero,
                    )
                }) {
                    withTransform({
                        clipPath(starPath(centre, markSize), ClipOp.Difference)
                    }) {
                        drawRect(background, size = Size(widthPx, heightPx))
                    }
                    translate(centre.x - markSize / 2f, centre.y - markSize / 2f) {
                        with(mark) { draw(Size(markSize, markSize)) }
                    }
                }
            }
        }
    }
    // Zoom far enough that the star's points leave the screen
    // on this viewport, and no farther: overshooting to a fixed
    // huge scale only compresses the visible rush into the last
    // frames. Star height/width at 1x are ~43/22 dp.
    val targetScale = remember(widthPx, heightPx, density) {
        val byHeight = heightPx / with(density) { 43.dp.toPx() }
        val byWidth = widthPx / with(density) { 22.dp.toPx() }
        (max(byHeight, byWidth) * 1.18f).coerceIn(18f, 28f)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            // Swallow touches while the app is covered, so a tap
            // cannot land on UI the user cannot see yet. Outside
            // the graphics layer, so the touch area stays the
            // full screen however far the scene has zoomed.
            .pointerInput(Unit) { detectTapGestures { } }
            // The entire animation: scale and fade of one cached
            // texture, pivoting on the star centre. Progress is
            // read here, in the layer block, so each tick only
            // invalidates the layer — no recomposition, no
            // redraw of the canvas below.
            .graphicsLayer {
                val scale = scaleFor(progress.floatValue, targetScale)
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(
                    starCentre.x / widthPx,
                    starCentre.y / heightPx,
                )
                // Solid until the arms are leaving the screen,
                // then the whole scene — corners included —
                // melts away over the last stretch.
                alpha = 1f - smoothStep(
                    ln(targetScale * 0.38f),
                    ln(targetScale),
                    ln(scale),
                )
            },
    ) {
        drawImage(
            image = scene,
            dstSize = IntSize(
                size.width.roundToInt().coerceAtLeast(1),
                size.height.roundToInt().coerceAtLeast(1),
            ),
            filterQuality = FilterQuality.Medium,
        )
    }
    }
}

private const val TimelineMs = 560
private const val FrameIntervalNanos = 16_666_667L
private const val SceneScale = 0.66f

// Start drawing the app underneath just as the zoom leaves
// the dip and the star hole begins to open (26% is scale 1x;
// by 30% the hole is barely larger than the mark's cut-out,
// so nothing pops).
private const val RevealAtProgress = 0.30f

/**
 * Rest (0–10%) → dip to 0.965x (10–24%) → zoom to [targetScale]
 * (24–100%), as one continuous mapping of the linear clock. The dip
 * uses smoothstep (zero velocity at both ends) and the zoom a power
 * ease in log space (zero velocity where it leaves the dip), so the
 * phases meet without a seam and the rush accelerates evenly.
 */
private fun scaleFor(progress: Float, targetScale: Float): Float {
    val dip = ln(0.965f)
    val logScale = when {
        progress < 0.10f -> 0f
        progress < 0.24f -> dip * smoothStep(0.10f, 0.24f, progress)
        else -> {
            val u = (progress - 0.24f) / 0.76f
            dip + (ln(targetScale) - dip) * u.pow(1.35f)
        }
    }
    return exp(logScale)
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Star geometry from ic_splash_mark.xml: in the 1000-unit viewport
// the even-odd star cut-out is centred ~(499.85, 500.74), then the
// group scales 0.5 about (500, 500) and translates (-3.45, 5.14).
// These fractions are that transform applied, so the clip hole
// lines up exactly with the cut-out in the drawn mark.
private const val StarCentreX = 0.4965f
private const val StarCentreY = 0.5055f

private fun starPath(centre: Offset, markSize: Float): Path {
    // Star outline in viewport units, from the vector's sub-path:
    // bottom, right, top, left points with concave curves between.
    val points = listOf(
        499.85f to 651.36f,
        576.84f to 500.74f,
        499.85f to 350.74f,
        422.86f to 500.74f,
    )
    fun map(x: Float, y: Float): Offset {
        val fx = (500f + (x - 500f) * 0.5f - 3.45f) / 1000f
        val fy = (500f + (y - 500f) * 0.5f + 5.14f) / 1000f
        return Offset(
            centre.x + (fx - 0.5f) * markSize,
            centre.y + (fy - 0.5f) * markSize,
        )
    }
    val mapped = points.map { (x, y) -> map(x, y) }
    val starCentre = map(499.85f, 500.74f)
    return Path().apply {
        moveTo(mapped[0].x, mapped[0].y)
        // Concave quadratic sides pulled toward the centre give the
        // four-point sparkle waist; 0.32 matches the vector's curve.
        for (i in mapped.indices) {
            val next = mapped[(i + 1) % mapped.size]
            val control = Offset(
                starCentre.x + (mapped[i].x + next.x - 2f * starCentre.x) * 0.16f,
                starCentre.y + (mapped[i].y + next.y - 2f * starCentre.y) * 0.16f,
            )
            quadraticBezierTo(control.x, control.y, next.x, next.y)
        }
        close()
        // A hair smaller than the mark's own cut-out, so the hole
        // never eats into the mark's edge; a sliver of background
        // remains between the opening hole and the mark, exactly
        // as the background shows through the star at rest.
        transform(
            Matrix().apply {
                translate(starCentre.x, starCentre.y)
                scale(0.98f, 0.98f)
                translate(-starCentre.x, -starCentre.y)
            },
        )
    }
}
