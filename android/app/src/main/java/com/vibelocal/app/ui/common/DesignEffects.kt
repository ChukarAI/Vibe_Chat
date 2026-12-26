package com.vibelocal.app.ui.common

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.R
import com.vibelocal.app.data.BackgroundPattern
import com.vibelocal.app.data.ChatBackgroundSettings
import com.vibelocal.app.data.ParticleShape
import com.vibelocal.app.ui.theme.LocalVibeAccent
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiDividerColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Approved Figma design-system effects (2026-12-12), recreated
 * natively in Compose in the app's own language: silver default
 * (#67707A / bubble #D9DDE2 / ring #B7BFC7 via the theme accent
 * slots, so Customization recolours every component), thin lines
 * (1.25 strokes, 0.5 dp hairlines), Poppins Light, soft shadows.
 * The uiverse patterns behind them are credited in
 * THIRD_PARTY_NOTICES.md — patterns recreated, no code copied:
 * switch unlucky-sheep-74 + weak-squid-36 animation, button
 * gentle-cheetah-21, checkbox scribble
 * thin-hound-49 (restyled 2026-12-13 into the switch family),
 * picker jolly-robin-0 (in ModelPalPickerSheet),
 * send young-walrus-64, wake quiet-bulldog-16, particles
 * red-duck-82.
 *
 * Every animation respects reduced motion
 * ([rememberReducedMotion]): slides/draw-ins snap, loops render
 * one static frame. Nothing here can crash or blank the screen:
 * sensor/shader-free paths only, and every effect is an overlay
 * or a self-contained control with a plain fallback look.
 */

// ---------------------------------------------------------------- switch

/**
 * Neumorphic inset switch (Figma frame 02): the track is a soft
 * inset well — light silver-grey when off, the theme bubble
 * pastel when on — and the white thumb carries a small centre
 * dot (accent when on, faint when off). Animation after
 * uiverse weak-squid-36 (user, 2026-12-13), recreated natively:
 * the thumb slides 500 ms on a spring-overshoot curve
 * (cubic-bezier .68,-.55,.265,1.55 — it passes its rest point
 * and settles back), pressing stretches the thumb gooey-style
 * to fill the whole track until release, turning on blooms a
 * soft accent glow inside the track and sends one pulse ring
 * out around it. 44 dp touch height, 52×32 dp track so settings
 * rows keep their rhythm; reduced motion snaps everything.
 */
private val SwitchOvershoot = CubicBezierEasing(0.68f, -0.55f, 0.265f, 1.55f)
@Composable
fun VibeSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reduced = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val dark = LocalVibeDark.current
    val accent = MaterialTheme.colorScheme.primary
    // Fill = bubble pastel (user, 2026-12-12): primary surfaces
    // share the chat bubble's colour family; the darkened
    // primaryLight is foreground only (dot, text, icons).
    val bubble = MaterialTheme.colorScheme.primaryContainer
    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> bubble
            dark -> Color(0xFF2A2A2A)
            else -> Color(0xFFE7EAED)
        },
        animationSpec = if (reduced) snap() else tween(400, easing = EaseOutQuint),
        label = "vibeSwitchTrack",
    )
    // Gooey press (weak-squid-36): while held, the thumb
    // stretches to fill the track's inner width; the slide
    // itself overshoots and settles on release/toggle.
    val stretching = pressed && enabled && onCheckedChange != null && !reduced
    val thumbWidth by animateDpAsState(
        targetValue = if (stretching) 48.dp else 28.dp,
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(300, easing = EaseOutQuint)
        },
        label = "vibeSwitchThumbWidth",
    )
    val thumbOffset by animateDpAsState(
        targetValue = when {
            stretching -> 2.dp
            checked -> 22.dp
            else -> 2.dp
        },
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(500, easing = SwitchOvershoot)
        },
        label = "vibeSwitchThumb",
    )
    // Accent glow blooming inside the track when on.
    val glowAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(500, easing = EaseOutQuint),
        label = "vibeSwitchGlow",
    )
    // One pulse ring out around the track on turning on.
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(checked, reduced) {
        if (checked && !reduced) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(600, easing = EaseOutQuint))
        } else {
            pulse.snapTo(1f)
        }
    }
    val dotColor by animateColorAsState(
        targetValue = if (checked) {
            // Dark accent is the pastel bubble; the dot goes the
            // accent's deep shade so it still reads on the white
            // thumb (theme sweep 2026-12-12 — was fixed silver).
            if (dark) LocalVibeAccent.current.primaryLight else accent
        } else if (dark) {
            Color(0xFF555555)
        } else {
            Color(0xFFE3E6E9)
        },
        animationSpec = if (reduced) snap() else tween(300, easing = EaseOutQuint),
        label = "vibeSwitchDot",
    )
    Box(
        modifier = modifier
            .size(width = 56.dp, height = 44.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Switch,
                        // No indication: the default ripple is a
                        // square box around the rounded track
                        // (user, 2026-12-12). The thumb slide is
                        // the press feedback.
                        indication = null,
                        interactionSource = interactionSource,
                        onValueChange = onCheckedChange,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Pulse ring: expands past the track and fades, once,
        // when the switch turns on (weak-squid-36 keyframes).
        if (pulse.value < 1f) {
            Box(
                modifier = Modifier
                    .size(width = 52.dp, height = 32.dp)
                    .drawWithContent {
                        val grow = pulse.value * 10.dp.toPx()
                        drawRoundRect(
                            color = accent.copy(
                                alpha = 0.35f * (1f - pulse.value),
                            ),
                            topLeft = Offset(-grow, -grow),
                            size = Size(
                                size.width + grow * 2f,
                                size.height + grow * 2f,
                            ),
                            cornerRadius = CornerRadius(
                                size.height / 2f + grow,
                                size.height / 2f + grow,
                            ),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    },
            )
        }
        // Inset well: the track fill plus an inner shadow along
        // the top edge and a light lip along the bottom, drawn
        // over the fill so the well reads carved, not flat.
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 32.dp)
                .clip(CircleShape)
                .background(trackColor)
                .drawWithContent {
                    // Accent glow behind the thumb, blooming
                    // across the track when on.
                    if (glowAlpha > 0.01f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.28f * glowAlpha),
                                    accent.copy(alpha = 0f),
                                ),
                                center = Offset(
                                    size.width * 0.72f,
                                    size.height / 2f,
                                ),
                                radius = size.width * (0.35f + 0.45f * glowAlpha),
                            ),
                        )
                    }
                    drawContent()
                    // Inner top shadow.
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = if (checked) 0.22f else 0.13f),
                                Color.Transparent,
                            ),
                            startY = 0f,
                            endY = size.height * 0.55f,
                        ),
                    )
                    // Inner bottom highlight lip.
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (dark) 0.10f else 0.55f),
                            ),
                            startY = size.height * 0.55f,
                            endY = size.height,
                        ),
                    )
                },
        ) {
            // White thumb with its centre dot and a soft shadow.
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset, y = 2.dp)
                    .size(width = thumbWidth, height = 28.dp)
                    .then(kimiSoftShadow(CircleShape, 6.dp, strength = 1.4f))
                    .background(Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // Dot fades while the thumb is stretched gooey.
                val stretchFraction =
                    ((thumbWidth - 28.dp) / 20.dp).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .alpha(1f - stretchFraction)
                        .background(dotColor, CircleShape),
                )
            }
        }
    }
}

// ------------------------------------------------------ checkbox / radio

/**
 * Checkbox in the switch family (user, 2026-12-13: the switch is
 * beautiful, the old hard-outlined checkbox did not match it).
 * Same anatomy as [VibeSwitch], folded into a rounded square:
 * a soft inset well — light silver-grey when off, the theme
 * bubble pastel when on, inner top shadow and bottom highlight
 * lip, accent glow blooming inside when on, one pulse ring on
 * checking — holding a white thumb-like centre on a soft shadow
 * that pops a little larger on the switch overshoot curve. The
 * hand-drawn scribble check (thin-hound-49) stays, now drawn in
 * the accent on the white centre, its flick overshooting the
 * centre's top-right onto the pastel. No hard outline, no
 * ripple/selection box: the well fill, centre pop and scribble
 * are the feedback, pressing sinks the well slightly. 40 dp
 * touch target, 28 dp well; reduced motion snaps everything.
 */
@Composable
fun VibeCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    VibeCheckWell(
        checked = checked,
        onCheckedChange = onCheckedChange,
        role = Role.Checkbox,
        wellShape = RoundedCornerShape(9.dp),
        centreShape = RoundedCornerShape(6.dp),
        wellCornerRadius = 9.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

/**
 * Radio sibling of [VibeCheckbox]: the same switch-family well,
 * circular instead of rounded-square, so selected/unselected
 * reads exactly like the checkbox and the switch beside it.
 * [onClick] null means the surrounding row owns the selectable
 * semantics.
 */
@Composable
fun VibeRadio(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    VibeCheckWell(
        checked = selected,
        onCheckedChange = onClick?.let { click -> { click() } },
        role = Role.RadioButton,
        wellShape = CircleShape,
        centreShape = CircleShape,
        wellCornerRadius = 14.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

/** Shared inset-well body behind [VibeCheckbox] and [VibeRadio]. */
@Composable
private fun VibeCheckWell(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    role: Role,
    wellShape: Shape,
    centreShape: Shape,
    wellCornerRadius: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reduced = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val dark = LocalVibeDark.current
    val accent = MaterialTheme.colorScheme.primary
    // Fill = bubble pastel, exactly like the switch track; the
    // check is foreground, so in dark (where primary IS the
    // pastel) it takes the accent's deep shade to read on the
    // white centre, like the switch dot.
    val bubble = MaterialTheme.colorScheme.primaryContainer
    val checkColor = if (dark) LocalVibeAccent.current.primaryLight else accent
    val wellColor by animateColorAsState(
        targetValue = when {
            checked -> bubble
            dark -> Color(0xFF2A2A2A)
            else -> Color(0xFFE7EAED)
        },
        animationSpec = if (reduced) snap() else tween(400, easing = EaseOutQuint),
        label = "vibeCheckWell",
    )
    // White centre pops on the switch overshoot curve.
    val centreSize by animateDpAsState(
        targetValue = if (checked) 20.dp else 18.dp,
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(500, easing = SwitchOvershoot)
        },
        label = "vibeCheckCentre",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(500, easing = EaseOutQuint),
        label = "vibeCheckGlow",
    )
    // Press sink, like the picker disc: no ripple, the well
    // itself goes in a touch while held.
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && onCheckedChange != null) 0.94f else 1f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "vibeCheckPress",
    )
    // One pulse ring out around the well on checking, like the
    // switch (grow capped so it stays inside the 40 dp target).
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(checked, reduced) {
        if (checked && !reduced) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(600, easing = EaseOutQuint))
        } else {
            pulse.snapTo(1f)
        }
    }
    val drawProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(260, easing = EaseOutQuint),
        label = "vibeCheckScribble",
    )
    Box(
        modifier = modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        enabled = enabled,
                        role = role,
                        // No indication: a bounded ripple is a
                        // square box around the rounded well.
                        indication = null,
                        interactionSource = interactionSource,
                        onValueChange = onCheckedChange,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (pulse.value < 1f) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .drawWithContent {
                        val grow = pulse.value * 6.dp.toPx()
                        val radius = wellCornerRadius.toPx() + grow
                        drawRoundRect(
                            color = accent.copy(
                                alpha = 0.35f * (1f - pulse.value),
                            ),
                            topLeft = Offset(-grow, -grow),
                            size = Size(
                                size.width + grow * 2f,
                                size.height + grow * 2f,
                            ),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    },
            )
        }
        // Inset well: fill plus inner top shadow and bottom
        // highlight lip over everything, so the well reads
        // carved, not flat — the switch track's exact recipe.
        Box(
            modifier = Modifier
                .size(28.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(wellShape)
                .background(wellColor)
                .drawWithContent {
                    if (glowAlpha > 0.01f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.28f * glowAlpha),
                                    accent.copy(alpha = 0f),
                                ),
                                center = Offset(
                                    size.width / 2f,
                                    size.height / 2f,
                                ),
                                radius = size.width * (0.35f + 0.45f * glowAlpha),
                            ),
                        )
                    }
                    drawContent()
                    // Inner top shadow.
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = if (checked) 0.22f else 0.13f),
                                Color.Transparent,
                            ),
                            startY = 0f,
                            endY = size.height * 0.55f,
                        ),
                    )
                    // Inner bottom highlight lip.
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (dark) 0.10f else 0.55f),
                            ),
                            startY = size.height * 0.55f,
                            endY = size.height,
                        ),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // White thumb-like centre with a soft shadow, like
            // the switch thumb.
            Box(
                modifier = Modifier
                    .size(centreSize)
                    .then(kimiSoftShadow(centreShape, 6.dp, strength = 1.4f))
                    .background(Color.White, centreShape),
            )
            // Scribble check on a canvas a touch larger than the
            // centre, so its flick can overshoot the white onto
            // the pastel like ink.
            if (drawProgress > 0.01f) {
                Canvas(modifier = Modifier.size(26.dp)) {
                    val path = Path().apply {
                        moveTo(6.dp.toPx(), 13.5.dp.toPx())
                        quadraticBezierTo(
                            9.dp.toPx(), 17.dp.toPx(),
                            11.5.dp.toPx(), 18.dp.toPx(),
                        )
                        quadraticBezierTo(
                            15.5.dp.toPx(), 11.5.dp.toPx(),
                            23.5.dp.toPx(), 5.dp.toPx(),
                        )
                    }
                    val measure = PathMeasure()
                    measure.setPath(path, false)
                    val segment = Path()
                    measure.getSegment(
                        0f,
                        measure.length * drawProgress.coerceIn(0f, 1f),
                        segment,
                        true,
                    )
                    drawPath(
                        path = segment,
                        color = checkColor,
                        style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- button

/**
 * Primary button (Figma frame 03): a pill in the theme accent
 * with a blurred gradient blob glowing inside it (bubble/white
 * radial washes, clipped by the pill). Pressed: the whole pill
 * scales to 0.97 and the blob tightens toward the centre.
 * Content keeps the Material label style so existing call sites
 * (Text, icon + Text) read unchanged.
 */
@Composable
fun VibePrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val reduced = rememberReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "vibeButtonScale",
    )
    val blobTighten by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(220, easing = EaseOutQuint),
        label = "vibeButtonBlob",
    )
    val accent = MaterialTheme.colorScheme.primary
    val deepAccent = LocalVibeAccent.current.primaryLight
    val bubble = MaterialTheme.colorScheme.primaryContainer
    val onAccent = MaterialTheme.colorScheme.onPrimaryContainer
    val dark = LocalVibeDark.current
    val disabledFill = if (dark) Color(0xFF333333) else Color(0xFFE0E0E0)
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = CircleShape,
        // Transparent: the fill is painted in the modifier chain
        // below, BEFORE the blob. As the Surface colour it painted
        // after the whole chain and covered the blob completely —
        // the same hidden-effect bug as the lava disc
        // (user, 2026-12-18).
        color = Color.Transparent,
        modifier = modifier
            .heightIn(min = 44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(kimiSoftShadow(CircleShape, 10.dp, strength = 0.8f))
            .background(if (enabled) bubble else disabledFill, CircleShape)
            .drawWithContent {
                if (enabled) {
                    // The blurred blob: two overlapping radial
                    // washes (bubble, then white) drifting to a
                    // tighter, brighter core while pressed. Drawn
                    // over the fill, under the label.
                    val cx = size.width * (0.52f - 0.04f * blobTighten)
                    val cy = size.height * 0.58f
                    val radius = size.width * (0.42f - 0.13f * blobTighten)
                    val blobBase = if (dark) deepAccent else accent
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                blobBase.copy(alpha = 0.22f),
                                blobBase.copy(alpha = 0f),
                            ),
                            center = Offset(cx, cy),
                            radius = radius.coerceAtLeast(1f),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.18f + 0.12f * blobTighten),
                                Color.White.copy(alpha = 0f),
                            ),
                            center = Offset(cx, cy),
                            radius = (radius * 0.55f).coerceAtLeast(1f),
                        ),
                    )
                }
                drawContent()
            },
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) {
                onAccent
            } else {
                kimiMutedTextColor()
            },
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Light,
                fontSize = 14.5.sp,
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

// ------------------------------------------------------------ lava orb

/**
 * Send-thinking lava orb (Figma frame 07): while a reply
 * generates, the composer's single action disc becomes a silver
 * lava orb — soft bubble/white blobs drifting and slowly
 * rotating inside the accent disc, liquid-metal ring animated
 * around it. The glyph is the caller's: the white stop square
 * while the user has not started a follow-up, the up arrow the
 * moment they do (user, 2026-12-12: stop and send discs must
 * never appear together — one disc, glyph swaps, metal stays
 * animated while the model thinks). Reduced motion: the same
 * orb, one static frame; the glyph swap stays clear.
 */
@Composable
fun LavaOrbDisc(
    // Null when a fixed outer target owns the tap (the composer
    // breathing disc), so the visual transform cannot move it.
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val visible = LocalVibeAnimationsVisible.current
    val listScrolling = LocalChatListScrolling.current
    val timeState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduced, resumed, visible) {
        if (reduced || !resumed || !visible) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        val base = timeState.floatValue
        while (true) {
            // ~30 fps by deadline, ~10 fps while the chat
            // list scrolls (awaitAnimationTick, user idea
            // 2026-12-18) — not frame-gate + sleep:
            // withFrameMillis then delay(33) quantised to the
            // next vsync after the sleep, and a busy main
            // thread could turn that into a few fps during
            // generation. Updating the draw-phase clock on a
            // plain deadline lets the next presented frame
            // pick it up; missed deadlines are skipped, never
            // burst-caught-up. Phase is wall-clock elapsed,
            // so the coarser scroll tick only updates less
            // often: blobs keep their speed and position, no
            // jump when scrolling starts or stops, and full
            // rate resumes as soon as it stops.
            awaitAnimationTick(listScrolling)
            timeState.floatValue =
                base + (System.currentTimeMillis() - startMs) / 1000f
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val deepAccent = LocalVibeAccent.current.primaryLight
    val bubble = MaterialTheme.colorScheme.primaryContainer
    val dark = LocalVibeDark.current
    val discModifier = modifier
        .size(40.dp)
        .liquidMetalRing(CircleShape, animated = true, fast = true)
    Surface(
        shape = CircleShape,
        color = bubble,
        modifier = discModifier.then(
            if (onClick != null) {
                Modifier.clickable(interactionSource = null, indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
            } else {
                Modifier
            },
        ),
    ) {
        // The blobs draw on the INNER box, over the Surface's
        // opaque bubble fill and under the glyph. They used to
        // draw in the disc modifier chain, outside the Surface:
        // drawContent() there paints the Surface background
        // AFTER the blobs, so the fill covered them completely
        // and no lava was ever visible (user, 2026-12-18).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .drawWithContent {
                    // Lava blobs: three soft radial washes
                    // orbiting the centre at different
                    // radii/speeds. The clock is read here, in
                    // the draw phase, so frames invalidate
                    // drawing only — never recomposition.
                    val t = if (reduced) 1.7f else timeState.floatValue
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    val blobs = listOf(
                        Triple(0.30f, 0.55f, 0.85f),
                        Triple(0.42f, -0.38f, 0.65f),
                        Triple(0.20f, 0.95f, 0.55f),
                    )
                    blobs.forEachIndexed { index, (orbit, speed, blobScale) ->
                        val angle = t * speed + index * (2f * PI.toFloat() / 3f)
                        val blobCentre = Offset(
                            centre.x + cos(angle) * size.width * orbit * 0.5f,
                            centre.y + sin(angle) * size.height * orbit * 0.5f,
                        )
                        val radius = (size.width * 0.42f * blobScale)
                            .coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                // Fade to same hue alpha 0 — fading
                                // to Color.Transparent (transparent
                                // black) darkens coloured blobs.
                                colorStops = arrayOf(
                                    0f to when {
                                        index == 1 ->
                                            Color.White.copy(alpha = 0.8f)
                                        dark ->
                                            deepAccent.copy(alpha = 0.55f)
                                        else -> accent.copy(alpha = 0.45f)
                                    },
                                    1f to when {
                                        index == 1 ->
                                            Color.White.copy(alpha = 0f)
                                        dark ->
                                            deepAccent.copy(alpha = 0f)
                                        else -> accent.copy(alpha = 0f)
                                    },
                                ),
                                center = blobCentre,
                                radius = radius,
                            ),
                            radius = radius,
                            center = blobCentre,
                        )
                    }
                    drawContent()
                },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

// -------------------------------------------------------------- particles

/** One rising particle's fixed character (seeded, deterministic). */
private data class ParticleSeed(
    val xFraction: Float,
    val speed: Float,
    val phase: Float,
    val radiusDp: Float,
    val alpha: Float,
    val sway: Float,
)

private val PARTICLE_SEEDS: List<ParticleSeed> = run {
    // A tiny LCG so the field is identical every launch and needs
    // no stored state — 64 particles is plenty at this subtlety.
    var state = 0x2F6E2B1
    fun next(): Float {
        state = state * 1103515245 + 12345
        return ((state ushr 16) and 0x7FFF) / 32767f
    }
    List(64) {
        ParticleSeed(
            xFraction = next(),
            // Deliberately slow (user, 2026-12-12: "سرعتش زیاد
            // نباشه"), +10% speed (user, 2026-12-13: count is
            // right, speed is what he meant) — a full rise takes
            // ~73-227 s.
            speed = 0.0044f + next() * 0.0088f,
            phase = next(),
            radiusDp = 0.8f + next() * 1.7f,
            alpha = 0.10f + next() * 0.30f,
            sway = 2f + next() * 6f,
        )
    }
}

/**
 * Wake-state particles: the same seeded rising field as the home
 * dots, but each particle is a small letter "z" in the dots'
 * silver style (user, 2026-12-12: asleep model gets particles
 * too, "جای دایره های ریز ، بکنش z ، ولی با استایل اون دایره ها").
 * Spread across the WHOLE page like the home dots — the earlier
 * small boxed field around the Zzz read as a grey square stuck
 * over the messages (user screenshot, 2026-12-12), so there is
 * no box and no background: just z's drifting up the full
 * screen behind the chat. Rise stays slow, like the dots.
 */
private val WAKE_Z_SEEDS: List<ParticleSeed> = run {
    var state = 0x51AB3
    fun next(): Float {
        state = state * 1103515245 + 12345
        return ((state ushr 16) and 0x7FFF) / 32767f
    }
    List(44) {
        ParticleSeed(
            xFraction = next(),
            // Clear drift (user, 2026-12-14: the z's no longer
            // read as rising) — full rise ~40-125 s across the
            // page, still slow, just unmistakably moving.
            speed = 0.008f + next() * 0.016f,
            phase = next(),
            // radiusDp slot carries the letter size in sp here.
            radiusDp = 9f + next() * 8f,
            alpha = 0.14f + next() * 0.26f,
            sway = 2f + next() * 6f,
        )
    }
}

/**
 * Empty-home rising silver particles (Figma frame 10): a quiet
 * starfield of theme-tinted dots rising slowly behind the
 * greeting, only before the chat starts. [active] fades the
 * field out (chat begun) and then the clock stops; [paused]
 * (drawer open) freezes it in place; backgrounding pauses via
 * the lifecycle; reduced motion draws one static field. Draw
 * phase only — the clock never recomposes the chat.
 */
@Composable
fun RisingParticles(
    active: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
    shape: ParticleShape = ParticleShape.CIRCLE,
    enterDelayMs: Int = 0,
) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    // Return entrance (user, 2026-12-14): after the wake z's
    // have fallen, the shapes wait a beat, then rise back in
    // from the bottom instead of popping into place. Only a
    // field that was actually away gets the entrance — the
    // empty home at app start is already there.
    var seenInactive by remember { mutableStateOf(false) }
    // Entrance only: the offset snaps below and rises on return.
    // Driving it to 1 while inactive also sank the field on the
    // way out (first send dropped the shapes instead of fading
    // them in place, the old behaviour).
    val enterOffset = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (!active) {
            seenInactive = true
        } else if (seenInactive && !reduced) {
            enterOffset.snapTo(1f)
            enterOffset.animateTo(
                0f,
                tween(1100, delayMillis = enterDelayMs, easing = EaseOutQuint),
            )
        } else {
            enterOffset.snapTo(0f)
        }
    }
    val fade by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(
                450,
                delayMillis = if (active && seenInactive) enterDelayMs else 0,
                easing = EaseOutQuint,
            )
        },
        label = "particlesFade",
    )
    val timeState = remember { mutableFloatStateOf(0f) }
    val visible = LocalVibeAnimationsVisible.current
    val running = active && shape != ParticleShape.NONE &&
        !paused && !reduced && resumed && visible
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        val base = timeState.floatValue
        while (true) {
            // ~20 fps by deadline. The old frame-gate + sleep
            // loop quantised badly: a frame landing just under
            // the 50 ms gate was discarded and then slept a
            // full 42 ms, halving the rate before load; on the
            // efficiency cores during generation the user saw
            // ~3 fps. A plain deadline updates the draw-phase
            // clock and the next presented frame picks it up;
            // missed deadlines skip, never burst. Same rise,
            // same shapes — only the clock stops dropping
            // most of its own ticks.
            kotlinx.coroutines.delay(50L)
            timeState.floatValue =
                base + (System.currentTimeMillis() - startMs) / 1000f
        }
    }
    if (fade <= 0.01f && !active) return
    val tint = MaterialTheme.colorScheme.primary
    val bubble = MaterialTheme.colorScheme.primaryContainer
    // One reused path for hearts/stars: a fresh Path per particle
    // per frame was ~880 allocations a second while always-on.
    val shapePath = remember { Path() }
    // Shape = Off (user, 2026-12-24: the background was always
    // alive with no way to disable it): no Canvas at all, and
    // the clock above never runs, so nothing renders and no
    // CPU wakes for the field. Call sites also skip composing
    // this entirely when off; this is the belt to that brace.
    if (shape == ParticleShape.NONE) return
    Canvas(
        modifier = modifier
            .fillMaxSize()
            // Own layer: a particle tick re-records only this
            // field, not the whole page layer (message list,
            // composer, top bar) it sits behind. Without it
            // every tick — and every scroll frame — re-recorded
            // the full chat on the efficiency cores during
            // generation, which is what read as ~3 fps
            // background motion and unchanged scroll jank.
            .graphicsLayer { },
    ) {
        val t = if (reduced) 0f else timeState.floatValue
        val sideFadePx = 12.dp.toPx()
        PARTICLE_SEEDS.forEachIndexed { index, seed ->
            // Rise: phase + speed*t wrapped over the height, so a
            // particle leaving the top re-enters at the bottom.
            val rise = (seed.phase + seed.speed * t) % 1f
            val y = size.height * (1f - rise) +
                enterOffset.value * size.height * 0.55f
            val x = size.width * seed.xFraction +
                sin((t * 0.25f + seed.phase * 6.28f)) * seed.sway.dp.toPx() * 0.4f
            // Fade near the top/bottom edges so wrapping is invisible.
            // The side edges need the same treatment: seeds sit
            // at fixed x fractions, so one seeded within a
            // shape's half-width (~4.6 dp for a star) of the
            // edge rose its whole life as a half-shape sliced
            // by the screen edge — or, in the Customization
            // preview, flat against the frame line (six of the
            // 64 seeds land within 5 dp of it at preview width).
            val edgeFade = (rise * 6f).coerceAtMost(1f) *
                ((1f - rise) * 6f).coerceAtMost(1f) *
                (x / sideFadePx).coerceIn(0f, 1f) *
                ((size.width - x) / sideFadePx).coerceIn(0f, 1f)
            val colour = (if (index % 3 == 0) bubble else tint)
                .copy(alpha = seed.alpha * edgeFade * fade)
            when (shape) {
                ParticleShape.NONE -> Unit
                ParticleShape.CIRCLE -> drawCircle(
                    color = colour,
                    radius = seed.radiusDp.dp.toPx(),
                    center = Offset(x, y),
                )
                // Hearts / logo stars read at a larger size than
                // dots; same seeds, same slow rise, draw phase
                // only — one small path per particle.
                ParticleShape.HEART -> drawPath(
                    path = heartPath(
                        shapePath, Offset(x, y), seed.radiusDp.dp.toPx() * 3.4f,
                    ),
                    color = colour,
                )
                ParticleShape.STAR -> drawPath(
                    path = sparkPath(
                        shapePath, Offset(x, y), seed.radiusDp.dp.toPx() * 3.8f,
                    ),
                    color = colour,
                )
                // Snowflakes (user, 2026-12-26): six thin arms
                // with branch ticks, slowly turning as they rise.
                // One stroked path per particle, same reused path.
                ParticleShape.SNOWFLAKE -> drawPath(
                    path = snowflakePath(
                        shapePath,
                        Offset(x, y),
                        seed.radiusDp.dp.toPx() * 4.4f,
                        rotation = seed.phase * 6.2832f + t * 0.12f,
                    ),
                    color = colour,
                    style = Stroke(
                        width = 0.9.dp.toPx(),
                        cap = StrokeCap.Round,
                    ),
                )
            }
        }
    }
}


/** Filled heart centred on [centre], [size] px wide, built into
 * the caller's reused [path] (rewound first). */
private fun heartPath(path: Path, centre: Offset, size: Float): Path {
    val w = size
    val h = size * 0.92f
    val left = centre.x - w / 2f
    val top = centre.y - h / 2f
    path.rewind()
    return path.apply {
        moveTo(centre.x, top + h * 0.32f)
        cubicTo(
            left + w * 0.06f, top - h * 0.04f,
            left - w * 0.04f, top + h * 0.42f,
            centre.x, top + h,
        )
        cubicTo(
            left + w * 1.04f, top + h * 0.42f,
            left + w * 0.94f, top - h * 0.04f,
            centre.x, top + h * 0.32f,
        )
        close()
    }
}

/** Four-point star (the spark in the middle of the VL logo),
 * built into the caller's reused [path] (rewound first). */
private fun sparkPath(path: Path, centre: Offset, size: Float): Path {
    val r = size / 2f
    val waist = r * 0.22f
    path.rewind()
    return path.apply {
        moveTo(centre.x, centre.y - r)
        quadraticBezierTo(centre.x + waist, centre.y - waist, centre.x + r, centre.y)
        quadraticBezierTo(centre.x + waist, centre.y + waist, centre.x, centre.y + r)
        quadraticBezierTo(centre.x - waist, centre.y + waist, centre.x - r, centre.y)
        quadraticBezierTo(centre.x - waist, centre.y - waist, centre.x, centre.y - r)
        close()
    }
}

/**
 * Six-arm snowflake centred on [centre], [size] px across,
 * built into the caller's reused [path] (rewound first). Each
 * arm carries two branch ticks angled back toward the centre,
 * so it reads as a flake even at particle size.
 */
private fun snowflakePath(
    path: Path,
    centre: Offset,
    size: Float,
    rotation: Float,
): Path {
    val r = size / 2f
    path.rewind()
    for (arm in 0 until 6) {
        val angle = rotation + arm * (PI.toFloat() / 3f)
        val dx = cos(angle)
        val dy = sin(angle)
        path.moveTo(centre.x, centre.y)
        path.lineTo(centre.x + dx * r, centre.y + dy * r)
        // Branch ticks at 55% and 78% of the arm.
        for ((at, len) in listOf(0.55f to 0.34f, 0.78f to 0.24f)) {
            val bx = centre.x + dx * r * at
            val by = centre.y + dy * r * at
            for (side in listOf(-1f, 1f)) {
                val branchAngle = angle + side * 0.65f
                path.moveTo(bx, by)
                path.lineTo(
                    bx + cos(branchAngle) * r * len,
                    by + sin(branchAngle) * r * len,
                )
            }
        }
    }
    return path
}

/**
 * Tiled chat-background pattern (user, 2026-12-14): ONE simple
 * vector motif repeated over the page — arcs, semicircles,
 * scallops or logo sparks, after the reference patterns he
 * sent, redrawn as plain geometry (no artwork copied). A
 * static Canvas with no clock: it draws once and costs
 * nothing while the model works. Colour follows the chat
 * theme unless the user picked one of the theme colours by
 * hand, always at low opacity so chat bubbles never fight it.
 * NONE (the default) draws nothing — plain background.
 */
@Composable
fun ChatBackgroundPattern(
    settings: ChatBackgroundSettings,
    modifier: Modifier = Modifier,
    tileDp: Float = 64f,
    // The Customization preview passes false: its frame
    // already fades the whole miniature out over its bottom
    // 60 dp, so a second pattern-only fade there would make
    // the pattern vanish ahead of the bubbles it sits behind.
    fadeBottomEdge: Boolean = true,
) {
    if (settings.pattern == BackgroundPattern.NONE) return
    val dark = LocalVibeDark.current
    val accent = settings.patternColor ?: LocalVibeAccent.current
    // The readable primary shade, not the bubble pastel: at low
    // alpha the pastel vanished in Silver-light (20% of #D9DDE2
    // on white) and Black-dark (14% of #2C2C2E on #191919), so
    // filled motifs effectively did not exist in those themes.
    val base = if (dark) accent.primaryDark else accent.primaryLight
    val colour = base.copy(alpha = 0.14f)
    val lineColour = base.copy(alpha = if (dark) 0.16f else 0.20f)
    val spark = remember { Path() }
    Canvas(
        modifier = modifier
            .fillMaxSize()
            // Fade in below the status bar / floating top bar
            // (user, 2026-12-14): motifs centred on the top edge
            // hung as awkward half-shapes behind the clock and
            // top discs. The bottom edge is the same shape of
            // problem: the Scaffold's system-bar padding ends
            // the pattern above the home indicator, so motifs
            // were sliced flat on that artificial edge in the
            // strip below the composer capsule — fade out over
            // the same span there. The mask is static (no
            // clock), so the offscreen layer is drawn once with
            // the pattern. Alpha only (DstIn), so dark/black
            // themes get no colour band from it.
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                if (size.height <= 0f) return@drawWithContent
                val fade = (tileDp * 1.75f).dp.toPx().coerceAtMost(
                    if (fadeBottomEdge) size.height / 2f else size.height,
                )
                val edge = fade / size.height
                val stops = if (fadeBottomEdge) {
                    arrayOf(
                        0f to Color.Transparent,
                        0.55f * edge to Color.Black.copy(alpha = 0.35f),
                        edge to Color.Black,
                        1f - edge to Color.Black,
                        1f - 0.55f * edge to Color.Black.copy(alpha = 0.35f),
                        1f to Color.Transparent,
                    )
                } else {
                    arrayOf(
                        0f to Color.Transparent,
                        0.55f * edge to Color.Black.copy(alpha = 0.35f),
                        edge to Color.Black,
                        1f to Color.Black,
                    )
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = stops,
                        startY = 0f,
                        endY = size.height,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        val tile = tileDp.dp.toPx()
        val cols = (size.width / tile).toInt() + 2
        val rows = (size.height / tile).toInt() + 2
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                // Staggered rows, like the reference patterns.
                // Centres sit half a tile down from the top edge
                // so the first row is whole motifs dissolving
                // through the fade, not halves sliced by it.
                val cx = col * tile + if (row % 2 == 0) 0f else tile / 2f
                val cy = (row + 0.5f) * tile
                when (settings.pattern) {
                    BackgroundPattern.NONE -> Unit
                    BackgroundPattern.ARCS -> {
                        // Quarter arcs, alternating corner by cell.
                        val flip = (row + col) % 2 == 0
                        drawArc(
                            color = lineColour,
                            startAngle = if (flip) 0f else 180f,
                            sweepAngle = 90f,
                            useCenter = false,
                            topLeft = Offset(cx - tile * 0.42f, cy - tile * 0.42f),
                            size = Size(tile * 0.84f, tile * 0.84f),
                            style = Stroke(width = tile * 0.11f, cap = StrokeCap.Round),
                        )
                    }
                    BackgroundPattern.SEMICIRCLES -> {
                        val flip = (row + col) % 2 == 0
                        drawArc(
                            color = colour,
                            startAngle = if (flip) 0f else 180f,
                            sweepAngle = 180f,
                            useCenter = true,
                            topLeft = Offset(cx - tile * 0.40f, cy - tile * 0.40f),
                            size = Size(tile * 0.80f, tile * 0.80f),
                        )
                    }
                    BackgroundPattern.SCALLOPS -> {
                        drawRoundRect(
                            color = colour,
                            topLeft = Offset(cx - tile * 0.36f, cy - tile * 0.36f),
                            size = Size(tile * 0.72f, tile * 0.72f),
                            cornerRadius = CornerRadius(tile * 0.22f, tile * 0.22f),
                        )
                    }
                    BackgroundPattern.SPARKS -> {
                        drawPath(
                            path = sparkPath(spark, Offset(cx, cy), tile * 0.52f),
                            color = colour,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-page wake "z" field: small theme-coloured z letters rising slowly
 * across the whole chat page behind the messages, exactly like
 * the empty-home dot field but with letters. No box, no
 * background, pointer-transparent (a Canvas takes no clicks, so
 * message taps and scrolling are never blocked). On shake /
 * tap-to-wake ([loading] starts) the field freezes, hangs a
 * beat, then every z tumbles down with a little scatter, one
 * soft bounce at the bottom and a fade — the model is waking.
 * If loading ends without a model (failure), the field rises
 * again from where it froze. Reduced motion: one static faint
 * field, dimmed while loading, no fall. [paused] (drawer /
 * picker open) freezes the clock in place.
 */
@Composable
fun WakeZParticles(
    loading: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }
    val visible = LocalVibeAnimationsVisible.current
    val running = !paused && !reduced && resumed && !loading && visible
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        val base = timeState.floatValue
        while (true) {
            // ~20 fps by deadline (see RisingParticles: the
            // frame-gate + sleep loop dropped most ticks
            // under generation load).
            kotlinx.coroutines.delay(50L)
            timeState.floatValue =
                base + (System.currentTimeMillis() - startMs) / 1000f
        }
    }
    val fall = remember { Animatable(0f) }
    LaunchedEffect(loading, reduced) {
        if (loading && !reduced) {
            fall.snapTo(0f)
            // Hang ~1 s after the shake shock before pouring
            // down (user, 2026-12-13), in step with the big Zzz.
            kotlinx.coroutines.delay(1000)
            fall.animateTo(1f, tween(1400, easing = androidx.compose.animation.core.LinearEasing))
        } else if (!loading) {
            fall.snapTo(0f)
        }
    }
    // Theme colour (user, 2026-12-13): every z in the readable
    // accent shade — no silver, no faint bubble-pastel letters.
    val zTint = MaterialTheme.colorScheme.primary
    val zPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            typeface = android.graphics.Typeface.create(
                "sans-serif-light",
                android.graphics.Typeface.NORMAL,
            )
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    Canvas(
        modifier = modifier
            .fillMaxSize()
            // Own layer, like RisingParticles: a z tick must
            // not re-record the whole chat page behind it.
            .graphicsLayer { },
    ) {
        val t = if (reduced) 0f else timeState.floatValue
        // Fall clock: 0 while rising/frozen, then seconds of
        // falling (the Animatable spans 1.4 s over the full page).
        val fallT = fall.value * 1.4f
        val floorY = size.height - 6.dp.toPx()
        val sideFadePx = 12.dp.toPx()
        val gravity = 1500.dp.toPx() // px/s^2 over a full page
        val holdDim = if (loading && reduced) 0.45f else 1f
        WAKE_Z_SEEDS.forEachIndexed { index, seed ->
            val rise = (seed.phase + seed.speed * t) % 1f
            val startY = size.height * (1f - rise)
            var x = size.width * seed.xFraction +
                sin((t * 0.25f + seed.phase * 6.28f)) *
                seed.sway.dp.toPx() * 0.4f
            var y = startY
            var rotation = 0f
            var fallFade = 1f
            if (fallT > 0f) {
                // Each z drops from where it froze, slight
                // per-seed delay so they don't fall in lockstep,
                // tumbling and scattering a little, one soft
                // bounce on the floor, fading out as it lands.
                val localT = (fallT - seed.phase * 0.15f)
                    .coerceAtLeast(0f)
                val drop = 0.5f * gravity * localT * localT
                val room = (floorY - startY).coerceAtLeast(0f)
                y = if (drop <= room) {
                    startY + drop
                } else {
                    val hitT = sqrt(2f * room / gravity)
                    val after = localT - hitT
                    val bounce = room * 0.10f *
                        kotlin.math.exp(-3.2f * after) *
                        kotlin.math.abs(sin(after * 11f))
                    floorY - bounce
                }
                val scatterDir = (seed.xFraction - 0.5f) * 2f
                x += scatterDir * drop.coerceAtMost(room) * 0.10f
                rotation = scatterDir * localT * 160f +
                    (if (index % 2 == 0) 1f else -1f) * localT * 60f
                fallFade = (1f - (fall.value - 0.45f) / 0.55f)
                    .coerceIn(0f, 1f)
            }
            // Side fade like the shape field: a z seeded at
            // the edge otherwise rises as a half letter
            // sliced by the screen edge.
            val edgeFade = (rise * 6f).coerceAtMost(1f) *
                ((1f - rise) * 6f).coerceAtMost(1f) *
                (x / sideFadePx).coerceIn(0f, 1f) *
                ((size.width - x) / sideFadePx).coerceIn(0f, 1f)
            zPaint.textSize = seed.radiusDp.sp.toPx()
            zPaint.color = zTint
                .copy(
                    alpha = (seed.alpha * 1.5f).coerceAtMost(0.6f) *
                        edgeFade * fallFade * holdDim,
                )
                .toArgb()
            val native = drawContext.canvas.nativeCanvas
            if (rotation != 0f) {
                native.save()
                native.rotate(rotation, x, y)
                native.drawText("z", x, y, zPaint)
                native.restore()
            } else {
                native.drawText("z", x, y, zPaint)
            }
        }
    }
}

// ------------------------------------------------------------------ wake

/**
 * Wake Zzz: three clean Z letters floating up and to the right,
 * shrinking as they rise, anchored top-right of the
 * composer capsule — no box, no background (the rising-z field is the
 * full-page [WakeZParticles] behind the chat now; the old boxed
 * field read as a grey square over the messages, user
 * screenshot 2026-12-12). Tapping the Zzz reloads the previous
 * model (the accessibility path — shake is never the only way;
 * no dismiss X, user 2026-12-12). When the wake fires
 * ([loading] starts: shake or tap) the Zzz gives a small
 * startled hop, hangs ~1 s, then pours down tumbling and
 * fading like the background z field while the model loads
 * (user, 2026-12-13); taps are inert meanwhile — the capsule
 * hint carries the "waking up" words. If loading ends without
 * a model (failure) the Zzz returns to its perch. Reduced
 * motion: no hop or fall, just a fade after the same beat.
 */
@Composable
fun WakeZzz(
    loading: Boolean,
    wakeContentDescription: String,
    onWake: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }
    val visible = LocalVibeAnimationsVisible.current
    LaunchedEffect(reduced, resumed, loading, visible) {
        if (reduced || !resumed || loading || !visible) return@LaunchedEffect
        val startMs = System.currentTimeMillis()
        val base = timeState.floatValue
        while (true) {
            // ~30 fps by deadline (see RisingParticles).
            kotlinx.coroutines.delay(33L)
            timeState.floatValue =
                base + (System.currentTimeMillis() - startMs) / 1000f
        }
    }
    // Wake shock, then the fall (user, 2026-12-13): a small
    // startled hop the moment the shake/tap lands, a ~1 s hang,
    // then each Z pours down tumbling and fading, in step with
    // the background z field, while the model loads. Reduced
    // motion keeps the beat but only fades — no hop, no fall.
    val shock = remember { Animatable(0f) }
    val fall = remember { Animatable(0f) }
    LaunchedEffect(loading, reduced) {
        if (loading) {
            shock.snapTo(0f)
            fall.snapTo(0f)
            if (reduced) {
                kotlinx.coroutines.delay(1000)
                fall.animateTo(
                    1f,
                    tween(600, easing = androidx.compose.animation.core.LinearEasing),
                )
            } else {
                shock.animateTo(
                    1f,
                    tween(350, easing = androidx.compose.animation.core.LinearEasing),
                )
                kotlinx.coroutines.delay(650)
                fall.animateTo(
                    1f,
                    tween(1150, easing = androidx.compose.animation.core.LinearEasing),
                )
            }
        } else {
            shock.snapTo(0f)
            fall.snapTo(0f)
        }
    }
    // Theme colour (user, 2026-12-13): the big Zzz in the
    // readable accent shade, like the z field — not black.
    val ink = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(width = 68.dp, height = 76.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    // No indication: a bounded ripple/state layer
                    // is what painted the grey square around the
                    // old field.
                    indication = null,
                    enabled = !loading,
                    onClick = onWake,
                )
                .semantics { contentDescription = wakeContentDescription },
        ) {
            // Largest Z lowest-left (it lands on the capsule's
            // top-right corner), smallest highest-right, each
            // bobbing on its own phase — floating up and away.
            val zs = listOf(
                Triple(28.sp, 2.dp, 42.dp),
                Triple(20.sp, 28.dp, 24.dp),
                Triple(14.sp, 46.dp, 8.dp),
            )
            zs.forEachIndexed { index, (fontSize, x, y) ->
                val bob = if (reduced || loading) {
                    0f
                } else {
                    sin(timeState.floatValue * 1.6f + index * 1.1f) * 4.5f
                }
                val hop = sin(shock.value * PI.toFloat()) *
                    (1f - shock.value)
                // Per-letter fall, staggered like the field: the
                // largest Z drops first, each tumbling its own
                // way, gravity-squared so it pours, fading out
                // over the last half of the drop. Reduced motion
                // fades in place instead.
                val localFall = ((fall.value - index * 0.08f) / 0.84f)
                    .coerceIn(0f, 1f)
                val dropDp = if (reduced) {
                    0f
                } else {
                    localFall * localFall * (150f + index * 18f)
                }
                val scatterDp = if (reduced) {
                    0f
                } else {
                    (index - 1) * 14f * localFall
                }
                val tumble = if (reduced) {
                    0f
                } else {
                    localFall * listOf(-70f, 95f, -120f)[index]
                }
                val fallFade = 1f - ((localFall - 0.45f) / 0.55f)
                    .coerceIn(0f, 1f)
                Text(
                    text = "Z",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = fontSize,
                        fontWeight = FontWeight.Light,
                    ),
                    color = ink.copy(
                        alpha = (0.95f - index * 0.15f) * fallFade,
                    ),
                    modifier = Modifier
                        .offset(
                            x = x + scatterDp.dp,
                            y = y + bob.dp - (hop * 4f).dp + dropDp.dp,
                        )
                        .graphicsLayer {
                            rotationZ = -hop * (5f + index * 3f) + tumble
                        },
                )
            }
        }
    }
}

/**
 * Shake-to-wake: accelerometer listener registered ONLY while
 * [enabled] (the wake state is showing and not already loading).
 * A shake is two strong peaks (≥2.6 g total, gravity included)
 * within one second, peaks at least 220 ms apart — normal
 * handling, walking and picking the phone up stay well under
 * that, and a single knock never fires it. After firing, a 2 s
 * cooldown plus [enabled] dropping (loading starts) debounces
 * repeats. No sensor / any failure: silently inert, the tap
 * paths still work — never a crash.
 */
@Composable
fun rememberShakeToWake(enabled: Boolean, onShake: () -> Unit) {
    val context = LocalContext.current
    val currentOnShake by rememberUpdatedState(onShake)
    DisposableEffect(enabled, context) {
        if (!enabled) return@DisposableEffect onDispose { }
        val sensorManager = runCatching {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull()
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensorManager == null || accelerometer == null) {
            return@DisposableEffect onDispose { }
        }
        var firstPeakMs = 0L
        var lastPeakMs = 0L
        var cooldownUntilMs = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = event.timestamp / 1_000_000L
                if (now < cooldownUntilMs) return
                val x = event.values.getOrNull(0) ?: return
                val y = event.values.getOrNull(1) ?: return
                val z = event.values.getOrNull(2) ?: return
                val gForce = sqrt(x * x + y * y + z * z) /
                    SensorManager.GRAVITY_EARTH
                if (gForce < 2.6f) return
                if (now - lastPeakMs < 220L) return
                lastPeakMs = now
                if (firstPeakMs == 0L || now - firstPeakMs > 1000L) {
                    firstPeakMs = now
                } else {
                    firstPeakMs = 0L
                    cooldownUntilMs = now + 2000L
                    currentOnShake()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        runCatching {
            sensorManager.registerListener(
                listener,
                accelerometer,
                SensorManager.SENSOR_DELAY_GAME,
            )
        }
        onDispose {
            runCatching { sensorManager.unregisterListener(listener) }
        }
    }
}

// ------------------------------------------------------- picker disc fx

/**
 * Neumorphic press effect for the picker Load/Unload disc
 * (Figma frame 06, jolly-robin-0): at rest the disc floats on a
 * soft shadow; pressed, it sinks — scale 0.94 with an inner
 * top shadow, like a physical button going in. Icon only, no
 * text label (user, 2026-12-12); the signs stay ours.
 */
@Composable
fun Modifier.neumorphicDiscPress(pressed: Boolean): Modifier {
    val reduced = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "pickerDiscPress",
    )
    val sink by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "pickerDiscSink",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (sink > 0.01f) {
                // Inner shadow: dark wash from the top edge,
                // light lip at the bottom — the disc reads sunk.
                drawCircle(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.20f * sink),
                            Color.Transparent,
                            Color.White.copy(alpha = 0.35f * sink),
                        ),
                        startY = 0f,
                        endY = size.height,
                    ),
                    radius = size.minDimension / 2f,
                    center = Offset(size.width / 2f, size.height / 2f),
                )
            }
        }
}
