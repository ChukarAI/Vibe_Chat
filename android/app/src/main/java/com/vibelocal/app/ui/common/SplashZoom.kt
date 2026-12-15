package com.vibelocal.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import kotlin.math.exp
import kotlin.math.ln

/**
 * Cold-start splash, X-style: the launcher disc rests a beat, dips a
 * touch, then the VL mark zooms up and the camera passes through the
 * four-point star cut out of its centre into the app underneath.
 *
 * The star is a real hole, not a fade trick: the whole overlay
 * (background, silver disc, mark) is drawn clipped OUT by the star
 * path, and the clip scales with the same transform as the mark, so
 * the app is genuinely revealed through the growing star. A short
 * alpha fade at the very end clears the last corners.
 *
 * Light by design: one Canvas, one Animatable, no clocks or layers
 * beyond the overlay itself, and the app composes/loads underneath
 * the whole time — nothing waits for the animation. Total ~720 ms.
 * Skipped entirely under reduced motion and on activity restore
 * ([play] is false when there is saved state); warm resumes never
 * replay it because the overlay state is already finished.
 */
@Composable
fun SplashZoom(play: Boolean, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var finished by remember { mutableStateOf(!play || reduced) }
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
                    .focusGroup()
            },
        ) {
            content()
        }
        if (!finished) {
            SplashOverlay(onFinished = { finished = true })
        }
    }
}

@Composable
private fun SplashOverlay(onFinished: () -> Unit) {
    val background = MaterialTheme.colorScheme.background
    val mark = painterResource(R.drawable.ic_launcher_foreground)
    // Log-scale so the zoom accelerates perceptually evenly: the
    // mark dips to 0.94x, then rushes to 30x through the star.
    val logScale = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        logScale.animateTo(ln(0.94f), tween(160, easing = EaseOutQuint))
        logScale.animateTo(ln(30f), tween(560, easing = ZoomEasing))
        onFinished()
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            // Swallow touches for the ~0.7 s the app is covered, so
            // a tap cannot land on UI the user cannot see yet.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        val scale = exp(logScale.value)
        // Fade only the tail, once the star already fills most of
        // the screen, to clear the corners the star points miss.
        val alpha = (1f - ((scale - 14f) / 16f)).coerceIn(0f, 1f)
        val centre = Offset(size.width / 2f, size.height / 2f)
        val discRadius = 80.dp.toPx()
        // The foreground canvas is 108dp with a 72dp visible disc,
        // so the mark image is 1.5x the disc diameter — the same
        // composition the system splash shows, for a seamless hand
        // -off from the launcher icon.
        val markSize = discRadius * 3f
        val starCentre = Offset(
            centre.x + (StarCentreX - 0.5f) * markSize,
            centre.y + (StarCentreY - 0.5f) * markSize,
        )
        val star = starPath(centre, markSize)
        withTransform({
            scale(scale, scale, starCentre)
            clipPath(star, ClipOp.Difference)
        }) {
            drawRect(background, alpha = alpha)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFEFF1F3), Color(0xFFC9CDD3)),
                    start = Offset(centre.x - discRadius, centre.y - discRadius),
                    end = Offset(centre.x + discRadius, centre.y + discRadius),
                ),
                radius = discRadius,
                center = centre,
                alpha = alpha,
            )
            translate(centre.x - markSize / 2f, centre.y - markSize / 2f) {
                with(mark) { draw(Size(markSize, markSize), alpha = alpha) }
            }
        }
    }
}

/** Accelerating rush, like the X splash zoom. */
private val ZoomEasing = CubicBezierEasing(0.55f, 0f, 0.85f, 0.45f)

// Star geometry from ic_launcher_foreground.xml: in the 1000-unit
// viewport the even-odd star cut-out is centred ~(499.85, 500.74),
// then the group scales 0.71 about (500, 500) and translates
// (-4.9, 7.3). These fractions are that transform applied, so the
// clip hole lines up exactly with the cut-out in the drawn mark.
private const val StarCentreX = 0.495f
private const val StarCentreY = 0.508f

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
        val fx = (500f + (x - 500f) * 0.71f - 4.9f) / 1000f
        val fy = (500f + (y - 500f) * 0.71f + 7.3f) / 1000f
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
        // A hair smaller than the mark's own cut-out, so at rest the
        // hole never eats into the black edge; the silver disc shows
        // through the remaining sliver exactly as on the launcher.
        transform(
            Matrix().apply {
                translate(starCentre.x, starCentre.y)
                scale(0.98f, 0.98f)
                translate(-starCentre.x, -starCentre.y)
            },
        )
    }
}
