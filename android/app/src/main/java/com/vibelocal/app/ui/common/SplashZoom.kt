package com.vibelocal.app.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Cold-start splash, X-style: the plain VL mark rests a beat on
 * the flat app background — no disc, no circular border, no
 * halo — dips a touch, then zooms up past the camera through
 * the four-point star cut out of its centre, into the app.
 *
 * Deliberately the simplest thing that reads that way, because
 * two heavier versions still felt awful on device. The last
 * one rasterised a two-thirds-resolution full-screen bitmap
 * scene on the main thread during the first frame, then
 * alpha-blended that full-screen texture over the whole chat
 * — glass backdrop, particles and all — drawing underneath
 * from 30% of the zoom, with the clock capped at 60 updates/s
 * on a 120 Hz panel. This version is two cached layers and
 * nothing else:
 *
 *  - a solid background box, opaque while the mark dips and
 *    starts zooming, then fading out so the app is revealed
 *    around the mark and through its star cut-out;
 *  - the mark itself (the same vector drawable the Android
 *    12+ system splash uses, at the same 288 dp canvas size,
 *    so the hand-off cannot jump), scaled by its graphics
 *    layer around the star centre and faded only in the last
 *    stretch, once its arms are leaving the screen.
 *
 * No bitmap, no canvas, no clip path, no per-frame drawing:
 * progress is read only inside the two layer blocks, so each
 * tick invalidates two layer transforms and recomposes
 * nothing. The clock runs at panel rate.
 *
 * Cold-start work stays out of the zoom's way: the app
 * underneath is composed while the mark is still static (its
 * composition cost cannot stutter the move), the clock starts
 * only after that, and the app is not drawn at all until the
 * background starts fading — drawing the chat under an opaque
 * cover only competed with the zoom for the GPU.
 *
 * Total ~340 ms of motion. The app underneath is not drawn
 * until two-thirds through, the background is one flat draw-
 * phase fill (no full-screen offscreen layer), and the zoom
 * caps near 15x with the mark fading from 70% — the previous
 * version still felt heavy on device with a 480 ms timeline,
 * reveal at 42%, a full-screen alpha layer and ~22x scale.
 * Skipped entirely under reduced motion and on activity restore ([play] is false when there
 * is saved state); warm resumes never replay it because the
 * overlay state is already finished.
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
    // The app is not DRAWN until the background starts fading:
    // drawing the whole chat — glass backdrop included — under
    // an opaque cover competed with the zoom for the GPU.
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
        var startNanos = 0L
        var revealed = false
        while (progress.floatValue < 1f) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                val elapsedMs = (now - startNanos) / 1_000_000f
                progress.floatValue = (elapsedMs / TimelineMs).coerceIn(0f, 1f)
                if (!revealed && progress.floatValue >= RevealAtProgress) {
                    revealed = true
                    onReveal()
                }
            }
        }
        onFinished()
    }
    // Zoom far enough that the star's points leave the screen
    // and no farther: overshooting only compresses the visible
    // rush into the last frames. Star height at 1x is ~43 dp.
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val targetScale = remember(screenHeightDp) {
        (screenHeightDp / 43f * 0.8f).coerceIn(10f, 15f)
    }
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            // Swallow touches while the app is covered, so a tap
            // cannot land on UI the user cannot see yet.
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        // Flat background: opaque through the dip and the start
        // of the zoom, then melts away so the app shows around
        // the mark and through the star cut-out.
        Box(
            Modifier
                .fillMaxSize()
                // One flat fill in the draw phase, no offscreen
                // full-screen layer to alpha-blend every frame.
                .drawBehind {
                    drawRect(
                        background.copy(
                            alpha = 1f - smoothStep(0.66f, 0.92f, progress.floatValue),
                        ),
                    )
                },
        )
        // The mark at the system splash's own 288 dp canvas
        // size (the VL inside is ~105 dp wide, transparent
        // around it, so there is no disc to see), zooming
        // around the star centre.
        Image(
            painter = mark,
            contentDescription = null,
            modifier = Modifier
                .size(288.dp)
                .graphicsLayer {
                    // Cache the vector mark once at rest size and
                    // scale that texture: without an offscreen
                    // layer the path re-rasterises at up to ~15x
                    // every frame, which is the heavy part.
                    compositingStrategy = CompositingStrategy.Offscreen
                    val scale = scaleFor(progress.floatValue, targetScale)
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(StarCentreX, StarCentreY)
                    // Solid until the arms are leaving the
                    // screen, then melts away over the last
                    // stretch.
                    alpha = 1f - smoothStep(0.7f, 0.95f, progress.floatValue)
                },
        )
    }
}

private const val TimelineMs = 340

// Start drawing the app underneath exactly as the background
// begins to fade, so nothing pops and no frame is spent
// drawing the chat under an opaque cover.
private const val RevealAtProgress = 0.66f

/**
 * Dip to 0.98x (0–12%) → zoom to [targetScale] (12–100%), as
 * one continuous mapping of the linear clock. The dip uses
 * smoothstep (zero velocity at both ends) and the zoom a
 * power ease in log space (zero velocity where it leaves the
 * dip), so the phases meet without a seam and the rush
 * accelerates evenly.
 */
private fun scaleFor(progress: Float, targetScale: Float): Float {
    val dip = ln(0.98f)
    val logScale = if (progress < 0.12f) {
        dip * smoothStep(0f, 0.12f, progress)
    } else {
        val u = (progress - 0.12f) / 0.88f
        dip + (ln(targetScale) - dip) * u.pow(1.3f)
    }
    return exp(logScale)
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Star centre as a fraction of the mark's 288 dp canvas, from
// ic_splash_mark.xml: in the 1000-unit viewport the even-odd
// star cut-out is centred ~(499.85, 500.74), then the group
// scales 0.5 about (500, 500) and translates (-3.45, 5.14).
// These fractions are that transform applied, so the zoom
// pivots exactly on the star.
private const val StarCentreX = 0.4965f
private const val StarCentreY = 0.5055f
