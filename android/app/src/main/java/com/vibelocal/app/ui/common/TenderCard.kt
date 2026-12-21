package com.vibelocal.app.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.R
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor

/**
 * The tender-fireant-6 product card, behaviour included
 * (user, 2026-12-15, twice: exactly like the component,
 * animations and all — and no second window opening below
 * the row; the detail lives inside this same card).
 *
 * The component is a fixed-height card (190x254, padding 15,
 * radius 10, overflow hidden, `transition: all 0.3s` with the
 * CSS default ease) whose action button starts clipped below
 * the card's bottom edge, an ~11 dp peek showing. On hover
 * the image area shrinks 170 -> 120 and the button's top
 * margin goes 10 -> 0, so the button rises into the card
 * while the card itself lightens (#f5f5f5 -> white). A tag
 * pill sits top-left (12/12, padding 6x12, radius 15).
 *
 * Touch has no hover, so a tap is the hover: the first tap
 * reveals the action with the same 300 ms motion. A second
 * tap unfolds the detail *inside the card* — the card grows
 * downward as one surface, same background, same corners,
 * the neighbour card untouched — never a separate panel
 * below the row. A third tap folds it back. Only one card
 * in a grid is revealed at a time, like one hovered card.
 *
 * The reveal is driven by one [Animatable] read only in the
 * layout and draw phases (image height, button margin, card
 * colour), so the 300 ms motion never recomposes the card's
 * content frame by frame — that recomposition, plus the
 * row-height coupling, is what made the first version feel
 * rough on the phone.
 *
 * Colours are the app's: soft surface -> surface (one tone
 * up in dark), the tag and the action pill take the theme
 * bubble pastel, never the component's greenyellow/black.
 * The status dot stays top-right, green only when truly
 * connected/on-device.
 *
 * While unrevealed the clipped action cannot be tapped,
 * focused, or reached by TalkBack — the peek invites the
 * revealing tap, it never fires Download/Connect by
 * accident. The card announces its state and what the next
 * activation does (show actions, show details, hide
 * details).
 *
 * The fixed 254 dp face height is the component's at font
 * scale 1 with no [extraLine]. An extra line (the Models
 * speed line, up to two lines) and a larger system font
 * scale grow the face by exactly the extra text height
 * instead of squeezing or clipping the revealed action — at
 * the default scale with no extra line nothing moves. The
 * title/subtitle block is sized to the component's content
 * block (~33 dp: 0.72em title over a 1em price line) so the
 * resting peek and the revealed slack match the reference
 * instead of the button vanishing or floating.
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
    // the component's 40 dp button; the face grows for it
    // instead of clipping the controls.
    tallAction: Boolean = false,
    // Detail unfolded inside this card (second tap). The
    // caller keeps [revealed] true while expanded.
    expanded: Boolean = false,
    detail: (@Composable () -> Unit)? = null,
    logo: @Composable () -> Unit,
    // Sketch face (Models, 2026-12-21): rank line under the
    // logo, then company smaller than the model title.
    rankLine: String? = null,
    companyLine: String? = null,
    title: String,
    subtitle: String?,
    extraLine: String? = null,
    action: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val progress = remember {
        Animatable(if (revealed || expanded) 1f else 0f)
    }
    LaunchedEffect(revealed, expanded, reduced) {
        val target = if (revealed || expanded) 1f else 0f
        if (reduced) {
            progress.snapTo(target)
        } else {
            progress.animateTo(target, tween(300, easing = CssEase))
        }
    }
    // Text growth over the component's fixed face height: the
    // title (16 sp line) + subtitle (15 sp line) block scales
    // with the system font scale, and extraLine adds its own
    // measured height (spacer included). extraLine starts at
    // its two-line maximum so the common wrapped speed line
    // never jumps; onTextLayout below settles it to the real
    // height when it fits on one line.
    val density = LocalDensity.current
    val fontScale = density.fontScale
    var extraLineHeightDp by remember(extraLine, fontScale) {
        mutableFloatStateOf(2f + 30f * fontScale)
    }
    val sketchFace = rankLine != null
    val textGrowthDp = (fontScale - 1f).coerceAtLeast(0f) *
        (if (sketchFace) 76f else 33f) +
        if (extraLine.isNullOrEmpty()) 0f else extraLineHeightDp
    val faceHeight = (
        if (sketchFace) {
            if (tallAction) 318.dp else 280.dp
        } else if (tallAction) {
            292.dp
        } else {
            254.dp
        }
        ) +
        textGrowthDp.dp
    val animatedFaceHeight by animateDpAsState(
        targetValue = faceHeight,
        animationSpec = if (reduced) snap() else tween(300, easing = CssEase),
        label = "tenderCardFaceHeight",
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
    val stateDescription = stringResource(
        when {
            expanded -> R.string.tender_card_details_shown
            revealed -> R.string.tender_card_actions_shown
            else -> R.string.tender_card_actions_hidden
        },
    )
    val tapLabel = stringResource(
        when {
            expanded -> R.string.tender_card_hide_details
            revealed && detail != null ->
                R.string.tender_card_show_details
            else -> R.string.tender_card_show_actions
        },
    )
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            // Card colour lightens with the reveal, read in
            // the draw phase only.
            .drawBehind {
                drawRect(lerp(resting, hovered, progress.value))
            }
            .clickable(
                onClickLabel = tapLabel,
                role = Role.Button,
                onClick = onTap,
            )
            // Inside the clickable so its merged semantics node
            // carries title + subtitle + state as one TalkBack
            // stop, not a separate state-only node.
            .semantics {
                this.stateDescription = stateDescription
            },
    ) {
        // The component's fixed-height face, overflow hidden:
        // the action peeks at rest and rises on reveal.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    // Face height read in the layout phase so
                    // the tall-action growth animates without
                    // recomposing the face.
                    val heightPx = animatedFaceHeight.roundToPx()
                    val placeable = measurable.measure(
                        constraints.copy(
                            minHeight = heightPx,
                            maxHeight = heightPx,
                        ),
                    )
                    layout(placeable.width, heightPx) {
                        placeable.place(0, 0)
                    }
                },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(15.dp),
            ) {
                // .card-image: 170 -> 120 on hover, glyph
                // centred. Height from the layout phase.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .layout { measurable, constraints ->
                            val heightPx = (
                                if (sketchFace) {
                                    (150f - 46f * progress.value).dp
                                } else {
                                    (170f - 50f * progress.value).dp
                                }
                                ).roundToPx()
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minHeight = heightPx,
                                    maxHeight = heightPx,
                                ),
                            )
                            layout(placeable.width, heightPx) {
                                placeable.place(0, 0)
                            }
                        },
                ) {
                    logo()
                }
                Spacer(Modifier.height(if (sketchFace) 8.dp else 15.dp))
                if (rankLine != null) {
                    Text(
                        text = rankLine,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (!companyLine.isNullOrEmpty()) {
                    Text(
                        text = companyLine,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = kimiMutedTextColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = if (sketchFace) 17.sp else 13.sp,
                        lineHeight = if (sketchFace) 22.sp else 16.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!subtitle.isNullOrEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (sketchFace) 11.sp else 12.sp,
                            lineHeight = if (sketchFace) 14.sp else 15.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = kimiMutedTextColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!extraLine.isNullOrEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = extraLine,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = kimiMutedTextColor(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        onTextLayout = { layout ->
                            val measuredDp =
                                layout.size.height / density.density + 2f
                            if (kotlin.math.abs(
                                    measuredDp - extraLineHeightDp,
                                ) > 0.5f
                            ) {
                                extraLineHeightDp = measuredDp
                            }
                        },
                    )
                }
                // .card-btn margin-top: 10 -> 0 on hover; at
                // rest the button sits below the fixed face
                // height and is clipped by the face, like
                // overflow hidden in the component.
                Spacer(
                    Modifier.layout { measurable, constraints ->
                        val heightPx = (
                            (10f - 10f * progress.value).dp
                            ).roundToPx()
                        val placeable = measurable.measure(
                            Constraints(
                                maxWidth = constraints.maxWidth,
                                maxHeight = heightPx,
                            ),
                        )
                        layout(placeable.width, heightPx) {
                            placeable.place(0, 0)
                        }
                    },
                )
                Box {
                    Box(
                        modifier = if (revealed || expanded) {
                            Modifier
                        } else {
                            // Hidden means hidden: no semantics
                            // for TalkBack and no focus target
                            // for keyboard / switch access, so
                            // the clipped action can never be
                            // activated unseen.
                            Modifier
                                .clearAndSetSemantics { }
                                .focusProperties { canFocus = false }
                        },
                    ) {
                        action()
                    }
                    if (!revealed && !expanded) {
                        // The peek reveals, never fires. A raw
                        // tap detector, not a clickable: the
                        // card above already carries the one
                        // labelled activation, and a second
                        // unlabelled clickable node here only
                        // confused TalkBack traversal.
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .pointerInput(onTap) {
                                    detectTapGestures { onTap() }
                                },
                        )
                    }
                }
            }
            // .tag: top-left pill. Theme pastel in place of
            // the component's greenyellow.
            if (tag != null) {
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .padding(12.dp)
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                            RoundedCornerShape(15.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                }
            }
            // Status dot, top-right: functional green when
            // truly connected/on-device, muted grey otherwise.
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
        // The detail, inside this same card: the card grows
        // as one surface with the component's own 300 ms ease.
        // No panel below the row, no second window.
        if (detail != null) {
            AnimatedVisibility(
                visible = expanded,
                enter = if (reduced) {
                    fadeIn(snap())
                } else {
                    expandVertically(
                        tween(300, easing = CssEase),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(300, easing = CssEase))
                },
                exit = if (reduced) {
                    fadeOut(snap())
                } else {
                    shrinkVertically(
                        tween(300, easing = CssEase),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(300, easing = CssEase))
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 15.dp,
                            end = 15.dp,
                            bottom = 15.dp,
                        ),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(hairlineColor()),
                    )
                    Spacer(Modifier.height(12.dp))
                    detail()
                }
            }
        }
    }
}
