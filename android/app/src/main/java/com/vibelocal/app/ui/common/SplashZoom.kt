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
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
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
 * The star shows the flat background through it at rest; the hole
 * into the app only opens as the zoom passes 1x, growing to the
 * full star by ~2.4x, so the app is genuinely revealed through
 * the star rather than leaking through it before the move starts.
 * As the rush continues the flat background melts away first, so
 * the app also appears around the mark's arms, and the mark
 * itself fades only in the last stretch, once its arms are
 * leaving the screen — no ghost lingers over the app.
 *
 * One linear clock drives a single timeline (rest → dip → zoom)
 * with the easing in the mapping, so there is no velocity seam
 * between phases. Scale is interpolated in log space with a mild
 * power ease: the rush accelerates perceptually evenly instead
 * of arriving all at once in the last frames.
 *
 * Light by design: the complex VL vector is rasterised once
 * into a bitmap and then only texture-scaled (re-tessellating
 * its cubics at up to ~28x every frame was the heavy part on
 * device), the background rect stays screen-sized instead of
 * being scaled with the mark, the clock updates at most
 * 60 times a second even on 120 Hz panels, and the app
 * underneath is composed but not drawn until the reveal is
 * about to start. Total ~640 ms after
 * the first drawn frame. Skipped entirely under reduced motion
 * and on activity restore ([play] is false when there is saved
 * state); warm resumes never replay it because the overlay state
 * is already finished.
 */
@Composable
fun SplashZoom(play: Boolean, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var finished by remember { mutableStateOf(!play || reduced) }
    // The app composes underneath from the start (so it is ready
    // to reveal), but it is not DRAWN while the splash is still
    // opaque: drawing the whole chat — glass backdrop recording
    // included — under a covered screen every frame competed
    // with the zoom for the GPU. Drawing starts during the dip,
    // before the star hole opens, so the reveal never waits.
    var reveal by remember { mutableStateOf(finished) }
    Box(Modifier.fillMaxSize()) {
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
        if (!finished) {
            SplashOverlay(onReveal = { reveal = true }, onFinished = { finished = true })
        }
    }
}

@Composable
private fun SplashOverlay(onReveal: () -> Unit, onFinished: () -> Unit) {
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
    LaunchedEffect(Unit) {
        // Let the exact-rest frame actually draw before the clock
        // starts: cold-start composition underneath can eat the
        // first frames, and a clock started in composition would
        // hand off mid-dip — a visible jump from the system splash.
        withFrameNanos { }
        withFrameNanos { }
        // 60 updates a second is plenty for a 640 ms zoom; on a
        // 120 Hz panel an uncapped clock doubled the full-screen
        // redraw work for no visible gain.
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
        val star = remember(widthPx, heightPx, markSize) {
            starPath(centre, markSize)
        }
        // Rasterise the mark once, a little above its rest size
        // so the early zoom stays crisp; after that each frame
        // is one cropped texture draw instead of re-tessellating
        // the vector's cubics at enormous scale.
        val layoutDirection = LocalLayoutDirection.current
        val markBitmap = remember(mark, markSize) {
            val bitmapSize = (markSize * 1.5f).roundToInt().coerceIn(768, 1280)
            ImageBitmap(bitmapSize, bitmapSize).also { bitmap ->
                CanvasDrawScope().draw(
                    density,
                    layoutDirection,
                    ComposeCanvas(bitmap),
                    Size(bitmapSize.toFloat(), bitmapSize.toFloat()),
                ) {
                    with(mark) { draw(Size(bitmapSize.toFloat(), bitmapSize.toFloat())) }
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
                // cannot land on UI the user cannot see yet.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            val scale = scaleFor(progress.floatValue, targetScale)
            val logScale = ln(scale)
            // The flat background melts first, in log space, so the
            // app appears around the rushing mark's arms; the mark
            // stays solid until its arms are leaving the screen and
            // fades only in the last stretch.
            val backgroundAlpha = 1f - smoothStep(
                ln(targetScale * 0.22f),
                ln(targetScale * 0.55f),
                logScale,
            )
            val markAlpha = 1f - smoothStep(
                ln(targetScale * 0.78f),
                ln(targetScale),
                logScale,
            )
            // The hole into the app opens with the zoom: closed at
            // rest (the flat background shows through the star),
            // full star by 2.4x.
            val hole = smoothStep(0f, ln(2.4f), logScale)
            if (backgroundAlpha > 0.001f) {
                if (hole > 0.001f) {
                    // Clip the star hole (scaled with the zoom and
                    // shrunk by the opening factor) out of a plain
                    // screen-sized rect: the rect itself is never
                    // scaled, so no enormous fill is rasterised.
                    withTransform({
                        scale(scale * hole, scale * hole, starCentre)
                        clipPath(star, ClipOp.Difference)
                        scale(1f / (scale * hole), 1f / (scale * hole), starCentre)
                    }) {
                        drawRect(background, alpha = backgroundAlpha)
                    }
                } else {
                    drawRect(background, alpha = backgroundAlpha)
                }
            }
            if (markAlpha > 0.001f) {
                // Cropped texture draw: only the part of the
                // scaled mark that is actually on screen.
                val dstSizePx = markSize * scale
                val restTopLeft = Offset(centre.x - markSize / 2f, centre.y - markSize / 2f)
                val dstTopLeft = Offset(
                    starCentre.x + (restTopLeft.x - starCentre.x) * scale,
                    starCentre.y + (restTopLeft.y - starCentre.y) * scale,
                )
                val visibleLeft = max(dstTopLeft.x, 0f)
                val visibleTop = max(dstTopLeft.y, 0f)
                val visibleRight = minOf(dstTopLeft.x + dstSizePx, size.width)
                val visibleBottom = minOf(dstTopLeft.y + dstSizePx, size.height)
                if (visibleRight > visibleLeft && visibleBottom > visibleTop) {
                    val srcPerDst = markBitmap.width / dstSizePx
                    val srcLeft = ((visibleLeft - dstTopLeft.x) * srcPerDst).roundToInt()
                        .coerceIn(0, markBitmap.width - 1)
                    val srcTop = ((visibleTop - dstTopLeft.y) * srcPerDst).roundToInt()
                        .coerceIn(0, markBitmap.height - 1)
                    drawImage(
                        image = markBitmap,
                        srcOffset = IntOffset(srcLeft, srcTop),
                        srcSize = IntSize(
                            ((visibleRight - visibleLeft) * srcPerDst).roundToInt()
                                .coerceIn(1, markBitmap.width - srcLeft),
                            ((visibleBottom - visibleTop) * srcPerDst).roundToInt()
                                .coerceIn(1, markBitmap.height - srcTop),
                        ),
                        dstOffset = IntOffset(visibleLeft.roundToInt(), visibleTop.roundToInt()),
                        dstSize = IntSize(
                            (visibleRight - visibleLeft).roundToInt(),
                            (visibleBottom - visibleTop).roundToInt(),
                        ),
                        alpha = markAlpha,
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
        }
    }
}

private const val TimelineMs = 640
private const val FrameIntervalNanos = 16_666_667L

// Start drawing the app underneath during the dip, before the
// star hole opens (zoom leaves the dip at 26%).
private const val RevealAtProgress = 0.18f

/**
 * Rest (0–8%) → dip to 0.965x (8–26%) → zoom to [targetScale]
 * (26–100%), as one continuous mapping of the linear clock. The dip
 * uses smoothstep (zero velocity at both ends) and the zoom a power
 * ease in log space (zero velocity where it leaves the dip), so the
 * phases meet without a seam and the rush accelerates evenly.
 */
private fun scaleFor(progress: Float, targetScale: Float): Float {
    val dip = ln(0.965f)
    val logScale = when {
        progress < 0.08f -> 0f
        progress < 0.26f -> dip * smoothStep(0.08f, 0.26f, progress)
        else -> {
            val u = (progress - 0.26f) / 0.74f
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
