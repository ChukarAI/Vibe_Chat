package com.vibelocal.app.ui.common

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor

/**
 * The tender-fireant-6 product card, behaviour included
 * (user, 2026-12-15: exactly like the component, animations
 * and all — the earlier cards only copied its still form).
 *
 * The component is a fixed-height card (190x254, padding 15,
 * radius 10, overflow hidden, `transition: all 0.3s`) whose
 * action button starts clipped below the card's bottom edge.
 * On hover the image area shrinks 170 -> 120 and the button's
 * top margin goes 10 -> 0, so the button rises into the card
 * while the card itself lightens (#f5f5f5 -> white). A tag
 * pill sits top-left.
 *
 * Touch has no hover, so a tap is the hover: the first tap on
 * a card reveals its action with the same 300 ms motion, the
 * next tap is the caller's (detail). Only one card in a grid
 * is revealed at a time, like one hovered card. Colours are
 * the app's: soft surface -> surface (one tone up in dark),
 * the tag and the action pill take the theme bubble pastel,
 * never the component's greenyellow/black. The status dot
 * stays top-right, green only when truly connected/on-device.
 *
 * While unrevealed the clipped action cannot be tapped or
 * reached by TalkBack — the peek invites the revealing tap,
 * it never fires Download/Connect by accident.
 */
private val CssEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

@Composable
fun TenderCard(
    revealed: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
    connected: Boolean? = null,
    dotDescription: String? = null,
    // The downloading state needs a taller action block than
    // the component's 40 dp button; the card grows for it
    // instead of clipping the controls.
    tallAction: Boolean = false,
    logo: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    extraLine: String? = null,
    action: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val spec = if (reduced) snap<Float>() else tween(300, easing = CssEase)
    val progress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = spec,
        label = "tenderCardReveal",
    )
    val cardHeight by animateDpAsState(
        targetValue = if (tallAction) 292.dp else 254.dp,
        animationSpec = if (reduced) snap() else tween(300, easing = CssEase),
        label = "tenderCardHeight",
    )
    val resting = kimiSoftSurfaceColor()
    // Dark steps one tone up from the #2A2A2A resting card,
    // short of surfaceVariant #3A3A3A so the neutral logo
    // disc (that colour in dark) never vanishes into it.
    val hovered = if (LocalVibeDark.current) {
        Color(0xFF333333)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = lerp(resting, hovered, progress),
        shadowElevation = 0.dp,
        modifier = modifier
            .height(cardHeight)
            .clickable(onClick = onTap),
    ) {
        Box {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(15.dp),
            ) {
                // .card-image: 170 -> 120 on hover, glyph centred.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((170f - 50f * progress).dp),
                ) {
                    logo()
                }
                Spacer(Modifier.height(15.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (!subtitle.isNullOrEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = kimiMutedTextColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!extraLine.isNullOrEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = extraLine,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = kimiMutedTextColor(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                // .card-btn margin-top: 10 -> 0 on hover; at rest
                // the button sits below the fixed card height and
                // is clipped by the card shape, like overflow
                // hidden in the component.
                Spacer(Modifier.height((10f - 10f * progress).dp))
                Box {
                    Box(
                        modifier = if (revealed) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics { }
                        },
                    ) {
                        action()
                    }
                    if (!revealed) {
                        // The peek reveals, never fires.
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable(onClick = onTap),
                        )
                    }
                }
            }
            // .tag: top-left pill. Theme pastel in place of the
            // component's greenyellow.
            if (tag != null) {
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .padding(12.dp)
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                            CircleShape,
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                }
            }
            // Status dot, top-right: functional green when truly
            // connected/on-device, muted grey otherwise.
            // AbsoluteAlignment stays right even in RTL.
            if (connected != null) {
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopRight)
                        .padding(12.dp)
                        .size(10.dp)
                        .background(
                            if (connected) {
                                Color(0xFF2EAB66)
                            } else {
                                kimiMutedTextColor().copy(
                                    alpha = if (LocalVibeDark.current) {
                                        0.65f
                                    } else {
                                        0.85f
                                    },
                                )
                            },
                            CircleShape,
                        )
                        .semantics {
                            if (dotDescription != null) {
                                contentDescription = dotDescription
                            }
                        },
                )
            }
        }
    }
}
