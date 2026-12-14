package com.vibelocal.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Live voice waveform (visual-effects round, 2026-12-12; user:
 * when the voice button is tapped, a waveform appears that reacts
 * to the user's voice).
 *
 * Honest level only: [levels] is the recent history of REAL
 * microphone levels (SpeechRecognizer `onRmsChanged`, mapped and
 * smoothed by the caller), oldest first, each 0..1. Silence is
 * flat low bars; speech moves them. The caller samples the
 * latest level on a steady clock (user, 2026-12-14), so the
 * bars advance evenly with time while each bar's height is
 * the voice level at that moment and nothing else — no
 * decorative height, no looping animation. Reduced motion
 * keeps the level display (it is information, not decoration).
 *
 * Calm silver styling: thin rounded bars (3 dp, 3 dp gap) in the
 * theme primary (silver #67707A light / light silver dark),
 * newest bar at the right, older bars fading toward the left.
 */
@Composable
fun VoiceWaveform(
    levels: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 36,
) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        val barWidth = 3.dp.toPx()
        val gap = 3.dp.toPx()
        val step = barWidth + gap
        val minHeight = 4.dp.toPx()
        val maxHeight = size.height
        // Right-align the history: newest at the right edge,
        // missing history (just started) is flat silence.
        val shown = levels.takeLast(barCount)
        val firstIndex = barCount - shown.size
        for (i in 0 until barCount) {
            val level = if (i < firstIndex) {
                0f
            } else {
                shown[i - firstIndex].coerceIn(0f, 1f)
            }
            val height = minHeight + (maxHeight - minHeight) * level
            val x = size.width - (barCount - i) * step + gap / 2f
            if (x + barWidth < 0f) continue
            // Older bars fade; the newest few carry full colour.
            val ageFade = 0.35f + 0.65f * (i + 1) / barCount
            drawRoundRect(
                color = color.copy(alpha = ageFade),
                topLeft = Offset(x, (size.height - height) / 2f),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/**
 * Maps a SpeechRecognizer RMS value (dB, typically about -2..10
 * in practice; the platform does not guarantee a range) to 0..1.
 * Clamped, so an out-of-range report can never break the bars.
 */
fun rmsToLevel(rmsDb: Float): Float =
    ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
