package com.vibelocal.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.kimiDividerColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import com.vibelocal.app.ui.theme.statusWarningColor

/**
 * The photo-2 dropdown (Muse app): a small floating card anchored to
 * its trigger — 16 dp corners, soft shadow — never a full-width
 * bottom sheet. Every menu in the app uses this: the chat ⋯ menu,
 * the message long-press menu, the composer + menu, the drawer
 * per-chat menu, and the option pickers in Settings/Pals/Hub.
 * M3 caps a dropdown at 280 dp wide, so menu content must fit that:
 * the message-actions reaction row uses 32 dp cells in a menu
 * instead of its 44 dp sheet size.
 *
 * Frosted glass in BOTH themes (user, 2026-12-13: glassiness
 * good, readability very bad especially in light — apply in
 * both): [rememberVibeGlass] body (97% white frost in light,
 * 93% in dark, accent-tinted), inner sheen over the body under
 * the items, rim-light edge, soft diffuse shadow with the
 * platform elevation shadow off — M3's 8 dp shadow drew a
 * hard-edged rectangle around the translucent panel
 * (2026-12-12). No backdrop blur — a dropdown popup cannot blur
 * the window behind it on every API level, so the frost itself
 * carries readability, with nothing to crash or degrade.
 *
 * Dismissal is the M3 default: outside tap or back.
 */
@Composable
fun VibeDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    // Menus float highest: SHEET layer rim/tint step up.
    val glass = rememberVibeGlass(layer = GlassLayer.SHEET)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        // Body + sheen painted on the menu modifier itself, with
        // a transparent container: M3 pads the menu column
        // vertically inside its surface, and a sheen box around
        // the content stopped short of that padding, leaving a
        // plain white bar along the bottom edge (user,
        // 2026-12-13). Painting the whole modifier covers the
        // padding too, so the frost runs edge to edge.
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .then(kimiSoftShadow(shape, 28.dp))
            .background(glass.container, shape)
            .vibeGlassSheen(glass, shape)
            .border(width = 0.75.dp, brush = glass.rim, shape = shape),
        shape = shape,
        containerColor = Color.Transparent,
        shadowElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

/** Rounded surface card with an optional accent title. */
@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    iconRes: Int? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            // Explicit: plain Text inside a card must inherit
            // onSurface, never whatever contentColorFor() happens
            // to match the surface colour against (it once matched
            // errorContainer and turned dark card labels red).
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(VibeSpacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(VibeSpacing.cardContentGap),
        ) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (iconRes != null) {
                        // key(): a changed iconRes (battery bars)
                        // remounts the painter instead of going stale.
                        key(iconRes) {
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            content()
        }
    }
}

/**
 * Circular icon button (44 dp): a surface circle with a hairline
 * border, used for the chat top bar and the Settings back button —
 * the reference's circular back button. Shared so both stay the
 * same control.
 *
 * `accent = true` fills the circle with the theme accent (`primary`)
 * and tints the icon `onPrimary` instead. Icon-on-fill contrast:
 * light theme is white on the deep primary, worst 5.03:1 (PINK);
 * dark theme is near-black on the pastel primary, worst 11.79:1
 * (PINK) — both measured when the Muse pastel palette landed.
 *
 * `softAccent = true` is the Kimi-drawer disc: the pale accent
 * container (silver #D9DDE2 with the default SILVER accent)
 * with a dark icon and a hairline edge — the saturated accent discs
 * read much stronger than Kimi's white discs, so the drawer actions
 * soften to this while staying findable.
 */
@Composable
fun CircleIconButton(
    @androidx.annotation.DrawableRes iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    softAccent: Boolean = false,
    // Disc + glyph size; defaults are the app-wide 44/22 dp. The
    // drawer passes 46/20 to match its 46 dp search pill (Kimi's
    // bottom discs measure ~105 px = 47 dp).
    size: androidx.compose.ui.unit.Dp = 44.dp,
    iconSize: androidx.compose.ui.unit.Dp = 22.dp,
    // Frosted glass over a recorded backdrop band (chat top
    // bar, like the composer capsule): passing the layer turns
    // the plain surface disc into glass — frosted body, blurred
    // / refracted bubbles under it, sheen and rim light.
    glassBackdrop: GraphicsLayer? = null,
    glassBackdropOrigin: () -> Offset = { Offset.Zero },
    glassBackdropActive: Boolean = false,
) {
    // Top-bar discs are controls on the page: quieter rim.
    val glass = rememberVibeGlass(
        bodyAlphaLight = 0.58f,
        bodyAlphaDark = 0.54f,
        layer = GlassLayer.CONTROL,
    )
    val isGlass = glassBackdrop != null && !accent && !softAccent
    // Generous touch target: the disc stays `size` visually, but
    // the tappable box is at least 48 dp (user, 2026-12-12: the
    // hamburger only answered on its right edge — the edge-swipe
    // strip eating taps was the main cause, fixed in MainScreen;
    // this keeps the whole disc plus a margin tappable).
    Box(
        modifier = modifier
            .size(maxOf(size, 48.dp))
            .clip(CircleShape)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
    Surface(
        // Kimi-copy shadow: wide and very light (peaks ~6% black in
        // the reference), not Material's default elevation shadow.
        modifier = Modifier.size(size).then(kimiSoftShadow(CircleShape, 8.dp)),
        shape = CircleShape,
        color = when {
            accent -> MaterialTheme.colorScheme.primary
            softAccent -> MaterialTheme.colorScheme.primaryContainer
            isGlass -> glass.container
            else -> MaterialTheme.colorScheme.surface
        },
        // Barely-there edge (#F3F3F3 in light, as measured on the
        // Kimi discs) + the soft shadow — never the input `outline`
        // and never a heavy grey ring. An accent-filled circle
        // needs no border: the fill is the boundary.
        border = if (accent || isGlass) null else BorderStroke(0.5.dp, kimiDividerColor()),
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = if (isGlass) {
                Modifier
                    .fillMaxSize()
                    .vibeGlassBackdrop(
                        glassBackdrop,
                        glassBackdropOrigin,
                        glassBackdropActive,
                        CircleShape,
                        size / 2,
                    )
                    .vibeGlassSheen(glass, CircleShape)
                    .border(width = 0.75.dp, brush = glass.rim, shape = CircleShape)
            } else {
                Modifier
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = when {
                    accent -> MaterialTheme.colorScheme.onPrimary
                    softAccent -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(iconSize),
            )
        }
    }
    }
}

/**
 * Status banner. The container is the card surface (so the status-coloured
 * text keeps its measured ≥ 4.5:1 contrast — a tinted container would drop
 * it below the threshold) with a 1 dp border in the status colour.
 * Icons are stroke-icon painters with an explicit tint, never the built-in icon set.
 */
@Composable
fun Banner(
    text: String,
    containerColor: Color,
    contentColor: Color,
    icon: Painter?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, contentColor),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            }
            // Weight, not wrap: a short Persian/Arabic banner
            // right-aligns inside the card (TextDirection.Content
            // in the typography), English stays left, and the
            // icon keeps its left slot — text aligns, UI does
            // not mirror.
            Text(
                text = text,
                color = contentColor,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun ErrorBanner(text: String, modifier: Modifier = Modifier) {
    Banner(
        text,
        MaterialTheme.colorScheme.surface,
        MaterialTheme.colorScheme.error,
        painterResource(R.drawable.ic_keyline_triangle_alert),
        modifier,
    )
}

@Composable
fun WarningBanner(text: String, modifier: Modifier = Modifier) {
    Banner(
        text,
        MaterialTheme.colorScheme.surface,
        statusWarningColor(),
        painterResource(R.drawable.ic_keyline_shield_alert),
        modifier,
    )
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier) {
    Banner(
        text,
        MaterialTheme.colorScheme.surface,
        MaterialTheme.colorScheme.onSurface,
        painterResource(R.drawable.ic_keyline_info),
        modifier,
    )
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    /** Small faint line under the value (e.g. a SoC codename
     * under its marketing name). */
    valueDetail: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Structural label anchors left in every language;
            // without this a Persian label right-aligned into
            // the value and the pair read as one blob.
            textAlign = TextAlign.Left,
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                // Physical right, not End: End flips with the
                // paragraph, so a Persian value left-aligned
                // inside its right-side column. Numbers and
                // model names stay LTR and right-anchored.
                textAlign = TextAlign.Right,
            )
            valueDetail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Right,
                )
            }
        }
    }
}

/**
 * Display label for a model capability badge id ("vision",
 * "fast", ...). The id stays the filter/search key; unknown
 * ids (quant tags like "Q4_K_M") show as-is.
 */
@Composable
fun modelBadgeLabel(badge: String): String = when (badge) {
    "vision" -> stringResource(R.string.model_badge_vision)
    "fast" -> stringResource(R.string.model_badge_fast)
    "thinking" -> stringResource(R.string.model_badge_thinking)
    "agentic" -> stringResource(R.string.model_badge_agentic)
    "everyday" -> stringResource(R.string.model_badge_everyday)
    "multilingual" -> stringResource(R.string.model_badge_multilingual)
    "efficient" -> stringResource(R.string.model_badge_efficient)
    else -> badge
}

@Composable
fun ChipLabel(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    // NOTE: the default is onSurface, not onSurfaceVariant — muted text on
    // the surfaceVariant chip is 4.35:1 in light (below 4.5:1).
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/**
 * A small colour dot for an assistant's `colorHex` ("#RRGGBB"). An
 * unparseable value falls back to the theme primary instead of crashing,
 * so a hand-edited pals file can never break the UI.
 */
@Composable
fun PalColorDot(colorHex: String, modifier: Modifier = Modifier) {
    val fallback = MaterialTheme.colorScheme.primary
    val color = remember(colorHex, fallback) {
        runCatching { Color(android.graphics.Color.parseColor(colorHex)) }
            .getOrDefault(fallback)
    }
    Box(
        modifier = modifier
            .size(12.dp)
            .background(color, shape = CircleShape),
    )
}

/**
 * Scroll-aware top fade for a scrolling page (user, 2026-12-15:
 * text hard-cut at the top of the benchmark/leaderboard list —
 * fix it in every section). Content scrolling under the top edge
 * melts into the page background instead of being clipped
 * mid-line, the same treatment Settings and the chat list
 * already had. At rest the fade is fully transparent and the
 * first row is untouched; strength grows with the scroll over
 * the fade's own height — no pop on the first pixel. The
 * gradient melts to the same colour at zero alpha, never
 * transparent black (which would darken the tail).
 *
 * The offset comes from the scroll state itself, read in the
 * draw phase, never from accumulated nested-scroll deltas:
 * deltas desync on programmatic scrolls, restored positions
 * and content shrinking under a scrolled list (the fade then
 * stayed washed over the first row at the top, or never
 * appeared). The state is the absolute truth in all three,
 * and the offset is bounded by the fade height — past that
 * the alpha is saturated anyway.
 *
 * [background] must be the colour actually behind the list:
 * the page background by default, the sheet/dialog/card
 * container colour for a list nested inside one.
 *
 * The band is deliberately compact (32 dp, user 2026-12-27,
 * from the X app's top edge): content stays readable almost
 * to the top and only dissolves in the last strip, a little
 * lower than X so it never fights the status bar. Most of
 * the alpha sits in the first third; the tail is nearly
 * clear, so rows do not wash out early while scrolling.
 *
 * [horizontalBleed] extends the fade rect past both sides of
 * the list. Needed when list content paints outside the
 * list's own width — the model picker's selected-row glider
 * extends 12 dp into the card padding on each side, and a
 * fade only as wide as the list left those corners unfaded,
 * hard-cut square at the viewport edge (user, 2026-12-25).
 * Drawing past the layout bounds is fine here: no ancestor
 * between the list and the card clips horizontally, and the
 * card's own rounded clip still bounds the result.
 */
@Composable
fun Modifier.topScrollFade(
    lazyListState: LazyListState,
    background: Color = MaterialTheme.colorScheme.background,
    height: Dp = 32.dp,
    horizontalBleed: Dp = 0.dp,
): Modifier = topScrollFadePx(background, height, horizontalBleed) { heightPx ->
    if (lazyListState.firstVisibleItemIndex > 0) {
        heightPx
    } else {
        lazyListState.firstVisibleItemScrollOffset
            .toFloat()
            .coerceIn(0f, heightPx)
    }
}

@Composable
fun Modifier.topScrollFade(
    scrollState: ScrollState,
    background: Color = MaterialTheme.colorScheme.background,
    height: Dp = 32.dp,
    horizontalBleed: Dp = 0.dp,
): Modifier = topScrollFadePx(background, height, horizontalBleed) { heightPx ->
    scrollState.value.toFloat().coerceIn(0f, heightPx)
}

private fun Modifier.topScrollFadePx(
    background: Color,
    height: Dp,
    horizontalBleed: Dp,
    // Scroll offset in px, bounded by the fade height passed in.
    // Read inside drawWithContent so scrolling invalidates only
    // the draw, never recomposition.
    offsetPx: (heightPx: Float) -> Float,
): Modifier = drawWithContent {
    drawContent()
    val heightPx = height.toPx()
    if (heightPx <= 0f) return@drawWithContent
    val alpha = (offsetPx(heightPx) / heightPx).coerceIn(0f, 1f)
    if (alpha > 0.003f) {
        val bleedPx = horizontalBleed.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                0f to background.copy(alpha = alpha),
                0.38f to background.copy(alpha = alpha * 0.42f),
                0.72f to background.copy(alpha = alpha * 0.14f),
                1f to background.copy(alpha = 0f),
                startY = 0f,
                endY = heightPx,
            ),
            topLeft = Offset(-bleedPx, 0f),
            size = androidx.compose.ui.geometry.Size(
                size.width + bleedPx * 2f,
                heightPx,
            ),
        )
    }
}

/**
 * Scroll-aware bottom fade, the mirror of [topScrollFade]
 * (user, 2026-12-15: the Connectors cards were hard-cut at
 * the bottom of the list). While more content waits below,
 * the last visible row melts into the page background
 * instead of being clipped mid-card; as the end approaches
 * the fade thins with the remaining scroll and is gone once
 * the final item sits fully in view. Read in the draw phase
 * from the list state itself, like the top fade.
 */
@Composable
fun Modifier.bottomScrollFade(
    lazyListState: LazyListState,
    background: Color = MaterialTheme.colorScheme.background,
    height: Dp = 40.dp,
    horizontalBleed: Dp = 0.dp,
): Modifier = bottomScrollFadePx(background, height, horizontalBleed) { heightPx ->
    val info = lazyListState.layoutInfo
    val last = info.visibleItemsInfo.lastOrNull()
        ?: return@bottomScrollFadePx 0f
    // Remaining scroll in px: unbounded while items below
    // the last visible one are still unmeasured, then the
    // exact overshoot of the final item past the viewport.
    if (last.index < info.totalItemsCount - 1) {
        heightPx
    } else {
        (last.offset + last.size - info.viewportEndOffset)
            .toFloat()
            .coerceIn(0f, heightPx)
    }
}

@Composable
fun Modifier.bottomScrollFade(
    scrollState: ScrollState,
    background: Color = MaterialTheme.colorScheme.background,
    height: Dp = 40.dp,
    horizontalBleed: Dp = 0.dp,
): Modifier = bottomScrollFadePx(background, height, horizontalBleed) { heightPx ->
    // maxValue is Int.MAX_VALUE until the scrollable first
    // measures; no fade before that, so a short list never
    // flashes one. After measuring it is the exact remaining
    // scroll, 0 when everything fits.
    if (scrollState.maxValue == Int.MAX_VALUE) {
        0f
    } else {
        (scrollState.maxValue - scrollState.value)
            .toFloat()
            .coerceIn(0f, heightPx)
    }
}

private fun Modifier.bottomScrollFadePx(
    background: Color,
    height: Dp,
    horizontalBleed: Dp,
    // Remaining scroll in px, bounded by the fade height
    // passed in. Read inside drawWithContent so scrolling
    // invalidates only the draw, never recomposition.
    remainingPx: (heightPx: Float) -> Float,
): Modifier = drawWithContent {
    drawContent()
    val heightPx = height.toPx()
    if (heightPx <= 0f) return@drawWithContent
    val alpha = (remainingPx(heightPx) / heightPx).coerceIn(0f, 1f)
    if (alpha > 0.003f) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to background.copy(alpha = 0f),
                0.45f to background.copy(alpha = alpha * 0.72f),
                1f to background.copy(alpha = alpha),
                startY = size.height - heightPx,
                endY = size.height,
            ),
            topLeft = Offset(
                -horizontalBleed.toPx(),
                size.height - heightPx,
            ),
            size = androidx.compose.ui.geometry.Size(
                size.width + horizontalBleed.toPx() * 2f,
                heightPx,
            ),
        )
    }
}

/**
 * Top bar for a destination with a way back: back arrow + title.
 * The caller decides where back lands (the reopened drawer for a
 * section opened from it, the Settings panel, Chat); a detail
 * screen passes back-to-its-parent. The drawer itself stays
 * reachable by edge swipe from any destination.
 */
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_arrow_left),
                contentDescription = stringResource(R.string.common_back),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * An external link that is OBVIOUSLY tappable: a full-width outlined
 * button with the label on the left and an open-in-new icon on the
 * right. Plain TextButtons read as body text — the About links were
 * reported as not looking tappable at all, and the Hub "View on
 * Hugging Face" link had the same problem.
 */
@Composable
fun ExternalLinkRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Start,
        )
        Icon(
            painter = painterResource(R.drawable.ic_keyline_square_arrow_out_up_right),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
    }
}