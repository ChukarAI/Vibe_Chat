package com.vibelocal.app.ui.common

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.ui.theme.LocalVibeAccent
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Cold-start splash, X-style: the launcher disc rests a beat, dips a
 * touch, then the VL mark zooms up and the camera passes through the
 * four-point star cut out of its centre into the app underneath.
 *
 * The first frame is the system splash itself, pixel for pixel: the
 * accent's own launcher background artwork clipped to the 160 dp
 * circle Android 12 masks the 240 dp icon canvas to, with the same
 * foreground mark on top — no invented gradient, no size change, so
 * the hand-off cannot jump. The star shows the disc through it at
 * rest exactly as on the launcher; the hole into the app only opens
 * as the zoom passes 1x, growing to the full star by ~2.4x, so the
 * app is genuinely revealed through the star rather than leaking
 * through it before the move starts.
 *
 * One linear clock drives a single timeline (rest → dip → zoom) with
 * the easing in the mapping, so there is no velocity seam between
 * phases. Scale is interpolated in log space with a mild power ease:
 * the rush accelerates perceptually evenly instead of arriving all
 * at once in the last frames. The corner fade is tied to the same
 * log scale and finishes before the zoom does, so no ghost of the
 * overlay lingers over the app.
 *
 * Light by design: one Canvas, one Animatable, the star path built
 * once, and the app composes/loads underneath the whole time —
 * nothing waits for the animation. Total ~700 ms after the first
 * drawn frame. Skipped entirely under reduced motion and on
 * activity restore ([play] is false when there is saved state);
 * warm resumes never replay it because the overlay state is
 * already finished.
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
    // Match the icon the system actually splashed — the enabled
    // launcher alias — not the stored accent: an accent pick only
    // switches the alias when the app finishes, so after a
    // force-stop the two can differ for one launch.
    val prefsAccent = LocalVibeAccent.current
    val context = LocalContext.current
    val accent = remember(context, prefsAccent) {
        enabledLauncherAccent(context, prefsAccent)
    }
    val discArtwork = painterResource(accent.launcherBackgroundRes())
    val mark = painterResource(
        if (accent == AccentColor.BLACK) {
            R.drawable.ic_launcher_foreground_white
        } else {
            R.drawable.ic_launcher_foreground
        },
    )
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Let the exact-rest frame actually draw before the clock
        // starts: cold-start composition underneath can eat the
        // first frames, and a clock started in composition would
        // hand off mid-dip — a visible jump from the system splash.
        withFrameNanos { }
        withFrameNanos { }
        progress.animateTo(1f, tween(TimelineMs, easing = LinearEasing))
        onFinished()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        // Android 12 splash geometry: a 240 dp icon canvas masked
        // to a 160 dp circle. The foreground vector is that canvas;
        // the background artwork fills it and is clipped to the
        // circle, exactly as the system composes the launcher icon.
        val markSize = with(density) { 240.dp.toPx() }
        val discRadius = with(density) { 80.dp.toPx() }
        val centre = Offset(widthPx / 2f, heightPx / 2f)
        val starCentre = Offset(
            centre.x + (StarCentreX - 0.5f) * markSize,
            centre.y + (StarCentreY - 0.5f) * markSize,
        )
        val star = remember(widthPx, heightPx, markSize) {
            starPath(centre, markSize)
        }
        val discClip = remember(widthPx, heightPx, discRadius) {
            Path().apply {
                addOval(
                    Rect(
                        centre.x - discRadius,
                        centre.y - discRadius,
                        centre.x + discRadius,
                        centre.y + discRadius,
                    ),
                )
            }
        }
        // Zoom far enough that the star's points leave the screen
        // on this viewport, and no farther: overshooting to a fixed
        // huge scale only compresses the visible rush into the last
        // frames. Star height/width at 1x are ~51/26 dp.
        val targetScale = remember(widthPx, heightPx, density) {
            val byHeight = heightPx / with(density) { 51.dp.toPx() }
            val byWidth = widthPx / with(density) { 26.dp.toPx() }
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
            val scale = scaleFor(progress.value, targetScale)
            val logScale = ln(scale)
            // Corner fade in log space, done before the zoom ends:
            // the star points are off-screen by then and only the
            // concave corners remain to clear.
            val alpha = 1f - smoothStep(
                ln(targetScale * 0.60f),
                ln(targetScale * 0.90f),
                logScale,
            )
            // The hole into the app opens with the zoom: closed at
            // rest (the disc shows through the star, as on the
            // launcher), full star by 2.4x.
            val hole = smoothStep(0f, ln(2.4f), logScale)
            // The disc artwork is only there for the hand-off: once
            // the zoom carries its edge off-screen it would fill
            // the whole frame silver, so it melts into the window
            // background between 1.6x and 3.2x, leaving the mark
            // rushing over the app's own colour.
            val discAlpha = alpha *
                (1f - smoothStep(ln(1.6f), ln(3.2f), logScale))
            withTransform({
                scale(scale, scale, starCentre)
                if (hole > 0.001f) {
                    // Clip by the star shrunk toward its centre by
                    // the opening factor, then undo that shrink for
                    // drawing — the clip itself stays in device
                    // space, so the artwork keeps full size while
                    // the hole grows inside it.
                    scale(hole, hole, starCentre)
                    clipPath(star, ClipOp.Difference)
                    scale(1f / hole, 1f / hole, starCentre)
                }
            }) {
                drawRect(background, alpha = alpha)
                withTransform({ clipPath(discClip) }) {
                    translate(centre.x - markSize / 2f, centre.y - markSize / 2f) {
                        with(discArtwork) {
                            draw(Size(markSize, markSize), alpha = discAlpha)
                        }
                    }
                }
                translate(centre.x - markSize / 2f, centre.y - markSize / 2f) {
                    with(mark) { draw(Size(markSize, markSize), alpha = alpha) }
                }
            }
        }
    }
}

private const val TimelineMs = 700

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

/** The launcher background artwork for this accent — the same
 * resource the enabled alias's adaptive icon uses, so the overlay's
 * first frame matches the system splash disc. */
private fun AccentColor.launcherBackgroundRes(): Int = when (this) {
    AccentColor.SILVER -> R.drawable.ic_launcher_background_silver
    AccentColor.BEIGE -> R.drawable.ic_launcher_background_beige
    AccentColor.PEACH -> R.drawable.ic_launcher_background_peach
    AccentColor.RED -> R.drawable.ic_launcher_background_red
    AccentColor.PINK -> R.drawable.ic_launcher_background_pink
    AccentColor.LAVENDER -> R.drawable.ic_launcher_background_lavender
    AccentColor.ICE -> R.drawable.ic_launcher_background_ice
    AccentColor.OLIVE -> R.drawable.ic_launcher_background_olive
    AccentColor.YELLOW -> R.drawable.ic_launcher_background_yellow
    AccentColor.BLACK -> R.drawable.ic_launcher_background_black
}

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
        // A hair smaller than the mark's own cut-out, so the hole
        // never eats into the black edge; a sliver of disc remains
        // between the opening hole and the mark, exactly as the
        // silver shows through the star on the launcher.
        transform(
            Matrix().apply {
                translate(starCentre.x, starCentre.y)
                scale(0.98f, 0.98f)
                translate(-starCentre.x, -starCentre.y)
            },
        )
    }
}

/** Accent of the currently enabled launcher alias (the icon the
 * system splash showed), falling back to [fallback] if none reads
 * as enabled. Silver is the manifest-default enabled alias, so its
 * unset state counts as enabled; the rest default to disabled. */
private fun enabledLauncherAccent(context: Context, fallback: AccentColor): AccentColor {
    val pm = context.packageManager
    fun stateOf(candidate: AccentColor): Int {
        val alias = if (candidate == AccentColor.OLIVE) {
            "com.vibelocal.app.MainActivitySky"
        } else {
            "com.vibelocal.app.MainActivity" +
                candidate.name.lowercase().replaceFirstChar { it.uppercase() }
        }
        return runCatching {
            pm.getComponentEnabledSetting(ComponentName(context.packageName, alias))
        }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    }
    // Explicitly enabled wins first; only then silver's manifest
    // default, so a half-applied switch cannot read as silver.
    for (candidate in AccentColor.entries) {
        if (stateOf(candidate) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            return candidate
        }
    }
    if (stateOf(AccentColor.SILVER) ==
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    ) {
        return AccentColor.SILVER
    }
    return fallback
}
