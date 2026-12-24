package com.vibelocal.app.ui.common

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The app's one slider (user, 2026-12-12: tapping the track — e.g.
 * the font slider's L stop — did nothing, only dragging the thumb
 * worked; every slider gets a beautiful animation).
 *
 * Behaviour, identical on every slider in the app:
 * - Tap anywhere on the track: the thumb springs to the tapped
 *   value (nearest stop when stepped), the fill follows, and the
 *   value callbacks tick through the intermediate values so labels
 *   and tooltips ride along. [onValueChangeFinished] fires once
 *   the thumb settles — persist there, as before.
 * - Drag: follows the finger immediately (snapped when stepped),
 *   exactly like the platform slider it replaces.
 * - Press feedback: the thumb grows slightly while touched.
 * - External value changes (reset, another control) animate too.
 * - Reduced motion: everything snaps, no spring.
 *
 * Accessibility: exposed as an adjustable progress bar; TalkBack's
 * set-progress action animates to the requested value the same way
 * a tap does.
 */
@Composable
fun VibeSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    fun snap(raw: Float): Float {
        val clamped = raw.coerceIn(valueRange.start, valueRange.endInclusive)
        if (steps <= 0) return clamped
        val increment = (valueRange.endInclusive - valueRange.start) / (steps + 1)
        if (increment <= 0f) return clamped
        val snapped = valueRange.start +
            ((clamped - valueRange.start) / increment).roundToInt() * increment
        return snapped.coerceIn(valueRange.start, valueRange.endInclusive)
    }

    var display by remember { mutableFloatStateOf(snap(value)) }
    var pressed by remember { mutableStateOf(false) }
    var interacting by remember { mutableStateOf(false) }
    var animationJob by remember { mutableStateOf<Job?>(null) }

    fun animateTo(target: Float, notify: Boolean, finish: Boolean) {
        animationJob?.cancel()
        val destination = snap(target)
        if (reduced || display == destination) {
            display = destination
            if (notify) currentOnValueChange(destination)
            if (finish) currentOnFinished?.invoke()
            return
        }
        animationJob = scope.launch {
            animate(
                initialValue = display,
                targetValue = destination,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
            ) { animated, _ ->
                display = animated
                if (notify) currentOnValueChange(snap(animated))
            }
            display = destination
            if (notify) currentOnValueChange(destination)
            if (finish) currentOnFinished?.invoke()
        }
    }

    // External changes (reset buttons, linked controls) glide too —
    // but never fight the finger or a tap animation in flight.
    LaunchedEffect(value) {
        if (!interacting && animationJob?.isActive != true && snap(value) != display) {
            animateTo(value, notify = false, finish = false)
        }
    }

    // Fill and thumb are EXACTLY the theme bubble pastel — not the
    // darkened primary, not lighter (user, 2026-12-12). The deep
    // primary survives only as readable glyphs on top: stop dots
    // (where they read against the fill) and the thumb's thin
    // defining outline.
    val activeColor = MaterialTheme.colorScheme.primaryContainer
    val glyphColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    // Stop dots ON the fill need a colour that reads against the
    // fill itself. The deep glyph works on the light pastels
    // (~2.7–3.5:1), but it IS the fill in two cases — BLACK in
    // light (glyph = charcoal fill, user 2026-12-13: the dots
    // vanished) and every pastel in dark (primaryDark = bubble).
    // There the dot takes onPrimaryContainer instead: white on
    // the charcoal fill, near-black on the dark pastels — the
    // same readable pairing as text on the bubble.
    val glyphLum = glyphColor.luminance()
    val activeLum = activeColor.luminance()
    val glyphOnFillContrast =
        (maxOf(glyphLum, activeLum) + 0.05f) /
            (minOf(glyphLum, activeLum) + 0.05f)
    val filledDotColor = if (glyphOnFillContrast >= 2f) {
        glyphColor
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val fraction = if (valueRange.endInclusive > valueRange.start) {
        ((display - valueRange.start) /
            (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = snap(value),
                    range = valueRange,
                    steps = steps,
                )
                if (enabled) {
                    setProgress { target ->
                        animateTo(target, notify = true, finish = true)
                        true
                    }
                }
            }
            .pointerInput(valueRange, steps, enabled) {
                if (!enabled) return@pointerInput
                val insetPx = 10.dp.toPx()
                fun valueAt(x: Float): Float {
                    val travel = (size.width - 2 * insetPx).coerceAtLeast(1f)
                    val f = ((x - insetPx) / travel).coerceIn(0f, 1f)
                    return valueRange.start +
                        f * (valueRange.endInclusive - valueRange.start)
                }
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        animationJob?.cancel()
                        pressed = true
                        interacting = true
                        var dragging = false
                        var cancelled = false
                        var upX = down.position.x
                        // Mistouch guard (user, 2026-12-24): a scroll
                        // that starts on a slider must scroll the page,
                        // not change the value. Dragging therefore
                        // needs a deliberate, clearly horizontal move
                        // (well past touch slop and dominant over the
                        // vertical component); a vertical-dominant move
                        // cancels this gesture without consuming it, so
                        // the parent list takes over. Taps only count
                        // near the track centre, not on the tall touch
                        // target's edges where a scrolling finger lands.
                        val dragThreshold = maxOf(
                            viewConfiguration.touchSlop * 2f,
                            20.dp.toPx(),
                        )
                        val centreY = size.height / 2f
                        val tapBand = 14.dp.toPx()
                        val dragBand = 20.dp.toPx()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes
                                .firstOrNull { it.id == down.id } ?: break
                            upX = change.position.x
                            if (!change.pressed) {
                                cancelled = event.type != PointerEventType.Release ||
                                    (!dragging &&
                                        (abs(change.position.x - down.position.x) >
                                            viewConfiguration.touchSlop ||
                                            abs(down.position.y - centreY) > tapBand))
                                if (!cancelled) change.consume()
                                break
                            }
                            val dx = abs(change.position.x - down.position.x)
                            val dy = abs(change.position.y - down.position.y)
                            if (!dragging && dy > viewConfiguration.touchSlop && dy > dx) {
                                // Vertical scroll intent: hand the
                                // gesture back unconsumed.
                                cancelled = true
                                break
                            }
                            if (dragging ||
                                (dx > dragThreshold && dx > dy * 1.5f &&
                                    abs(down.position.y - centreY) <= dragBand)
                            ) {
                                dragging = true
                                change.consume()
                                val next = snap(valueAt(change.position.x))
                                display = next
                                currentOnValueChange(next)
                            }
                        }
                        pressed = false
                        interacting = false
                        if (!cancelled) {
                            if (dragging) {
                                currentOnFinished?.invoke()
                            } else {
                                // Tap anywhere on the track: spring
                                // the thumb there (nearest stop).
                                animateTo(
                                    valueAt(upX),
                                    notify = true,
                                    finish = true,
                                )
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val inset = 10.dp.toPx()
            val trackHeight = 12.dp.toPx()
            val centreY = size.height / 2f
            val thumbX = inset + fraction * (size.width - 2 * inset)
            val gap = 7.dp.toPx()
            val alpha = if (enabled) 1f else 0.38f

            // Inactive track (right of the thumb).
            val inactiveStart = (thumbX + gap).coerceAtMost(size.width - inset)
            if (inactiveStart < size.width - inset) {
                drawRoundRect(
                    color = inactiveColor.copy(alpha = alpha),
                    topLeft = Offset(inactiveStart, centreY - trackHeight / 2f),
                    size = Size(
                        size.width - inset - inactiveStart,
                        trackHeight,
                    ),
                    cornerRadius = CornerRadius(trackHeight / 2f),
                )
            }
            // Active fill (left of the thumb).
            val activeEnd = (thumbX - gap).coerceAtLeast(inset)
            if (activeEnd > inset) {
                drawRoundRect(
                    color = activeColor.copy(alpha = alpha),
                    topLeft = Offset(inset, centreY - trackHeight / 2f),
                    size = Size(activeEnd - inset, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f),
                )
            }
            // Stop dots, like the reference: readable on the fill
            // (see filledDotColor), accent-tinted on the empty
            // track.
            if (steps in 1..40) {
                for (i in 0..steps + 1) {
                    val stopFraction = i.toFloat() / (steps + 1)
                    val x = inset + stopFraction * (size.width - 2 * inset)
                    if (abs(x - thumbX) < gap) continue
                    drawCircle(
                        color = if (x < thumbX) {
                            filledDotColor.copy(alpha = 0.85f * alpha)
                        } else {
                            glyphColor.copy(alpha = 0.6f * alpha)
                        },
                        radius = 2.dp.toPx(),
                        center = Offset(x, centreY),
                    )
                }
            }
            // Thumb: a vertical pill that grows a little under the
            // finger.
            val thumbWidth = if (pressed) 6.dp.toPx() else 4.dp.toPx()
            val thumbHeight = if (pressed) 36.dp.toPx() else 32.dp.toPx()
            drawRoundRect(
                color = activeColor.copy(alpha = alpha),
                topLeft = Offset(
                    thumbX - thumbWidth / 2f,
                    centreY - thumbHeight / 2f,
                ),
                size = Size(thumbWidth, thumbHeight),
                cornerRadius = CornerRadius(thumbWidth / 2f),
            )
            drawRoundRect(
                color = glyphColor.copy(alpha = 0.55f * alpha),
                topLeft = Offset(
                    thumbX - thumbWidth / 2f,
                    centreY - thumbHeight / 2f,
                ),
                size = Size(thumbWidth, thumbHeight),
                cornerRadius = CornerRadius(thumbWidth / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 1.dp.toPx(),
                ),
            )
        }
    }
}
