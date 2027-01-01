package com.vibelocal.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.vibelocal.app.ui.common.EaseOutExpo
import com.vibelocal.app.ui.common.NavigationGuard
import com.vibelocal.app.ui.common.liquidMetalRing
import com.vibelocal.app.ui.common.neumorphicDiscPress
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.GlassLayer
import com.vibelocal.app.ui.common.VibeLiquidMotion
import com.vibelocal.app.ui.common.concentricRadius
import com.vibelocal.app.ui.common.rememberVibeGlass
import com.vibelocal.app.ui.common.vibeGlassSheen
import com.vibelocal.app.R
import com.vibelocal.app.core.makerForModel
import com.vibelocal.app.core.moveModelPath
import com.vibelocal.app.core.parseModelDisplayName
import com.vibelocal.app.ui.common.FallbackMakerDisc
import com.vibelocal.app.ui.common.MakerDisc
import com.vibelocal.app.core.splitQuantHeadTail
import com.vibelocal.app.data.DataDirManager
import com.vibelocal.app.ui.theme.kimiDividerColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor
import com.vibelocal.app.ui.theme.statusWarningColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.bottomScrollFade
import com.vibelocal.app.ui.common.topScrollFade

// Sheet travel is VibeLiquidMotion.surface()/settle(): one
// spring family with the composer morph and the glider.

/** Halo: expands from the model pill and fades out over 600 ms. */
private const val HALO_MS = 600

/** Halo peak opacity: a soft glow, never a solid disc. */
private const val HALO_ALPHA = 0.28f

/** Halo diameter at the pill (about the pill's own height). */
private val HALO_START_DP = 48.dp

/** Halo diameter at full expansion. */
private val HALO_END_DP = 320.dp

/**
 * Swipe-up dismiss: releasing past this much upward drag (or a
 * fast upward fling) sends the card away; less settles back.
 */
private val SWIPE_DISMISS_DP = 96.dp

/** Upward fling speed (px/s) that dismisses from a shorter drag. */
private const val SWIPE_FLING_PX_PER_SEC = 1000f

/**
 * Hold a model row this long to lift it for reorder (user,
 * 2026-12-29: one and a half to two seconds, then the model
 * comes out of its place and can be dragged by hand). A normal
 * tap and a scroll swipe both finish or move well before this.
 */
private const val MODEL_LIFT_HOLD_MS = 1_600L

/**
 * Model picker as a card that descends from the top, Kimi style — a
 * floating rounded card, not a bottom sheet. Model rows carry name +
 * a one-line description built only from real metadata (maker, size,
 * quant — never invented copy), then a "More models" row to Hub, a
 * divider, then Thinking effort (the model's native levels only;
 * in Pro an advanced app-budget wheel sits under it) and, in Pro,
 * Context length.
 * There is NO Speed setting in the app, so there is no Speed row.
 *
 * The expand effect: as the card slides down, a soft glow in the
 * theme accent expands from the model pill ([pillCenter], measured
 * in this overlay's pixels) and fades out — the same element
 * morphing, as in the reference, but with no blue circle and no
 * persistent avatar anywhere: the glow is accent-tinted, transient,
 * and pointer-transparent, so it never blocks a tap. Timing:
 * sheet 0-350 ms ease-out (slide + fade in), halo 0-600 ms ease-out
 * (48 dp -> 320 dp, 0.28 -> 0 alpha). There is NO visible scrim:
 * Kimi shows the page behind at full brightness, so the dismiss
 * layer is transparent (tap outside still dismisses, as does
 * back). There is also no Close button, as in Kimi — a flagged,
 * vetoable change. Exit reverses the sheet only (200 ms); the
 * halo does not return. Swiping up on the card also dismisses
 * (user, 2026-12-12): the card follows the finger once the inner
 * list has no more to scroll, and releasing past the threshold
 * — or flinging up — sends it back up to the chat page.
 */
@Composable
fun ModelPalPickerSheet(
    state: ChatUiState,
    lanEnabled: Boolean,
    lanPort: Int,
    pillCenter: Offset,
    onSelectModel: (String) -> Unit,
    onReorderModels: (List<String>) -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onCancelLoad: () -> Unit,
    onSelectThinkingLevel: (Int) -> Unit,
    onSelectAppBudget: (Int) -> Unit,
    onSelectTucyLoops: (Int) -> Unit,
    onManageModels: () -> Unit,
    onNavigateModelDefaults: () -> Unit,
    onAllowAccess: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val progress = remember { Animatable(0f) }
    val halo = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    // Swipe-up drag offset (px, <= 0): how far the card has been
    // pulled up past its resting place. Added to the enter/exit
    // translation, so a dismiss from mid-drag continues from
    // exactly where the finger left the card.
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun dismiss() {
        if (closing) return
        closing = true
        scope.launch {
            if (reducedMotion) {
                progress.snapTo(0f)
            } else {
                progress.animateTo(0f, VibeLiquidMotion.settle())
            }
            onDismiss()
        }
    }
    fun settleBack() {
        if (dragOffsetY == 0f) return
        settleJob?.cancel()
        settleJob = scope.launch {
            if (reducedMotion) {
                dragOffsetY = 0f
            } else {
                animate(
                    initialValue = dragOffsetY,
                    targetValue = 0f,
                    animationSpec = VibeLiquidMotion.settle(),
                ) { value, _ -> dragOffsetY = value }
            }
        }
    }
    // Swipe-up dismiss through nested scroll, so it composes with
    // the card's own list instead of fighting it: a swipe up first
    // scrolls the list (long model lists stay reachable); only a
    // fresh swipe that starts with the list already at its bottom
    // (or a list too short to scroll) pulls the card itself up,
    // following the finger. A swipe that scrolled the list never
    // turns into a dismiss when it reaches the bottom: the rest
    // of that same gesture, and its fling, are swallowed at the
    // end of the list instead of closing the panel (user,
    // 2026-12-27: scrolling to the last model closed the picker).
    // Swiping back down returns the card before the list scrolls
    // again. Taps are untouched: rows, the Load/Unload disc, the
    // Thinking toggle and the context row all keep their clicks,
    // since nested scroll only sees drags.
    var listScrolledThisGesture by remember { mutableStateOf(false) }
    val swipeDismiss = object : NestedScrollConnection {
        override fun onPreScroll(
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (closing || source != NestedScrollSource.Drag ||
                dragOffsetY >= 0f || available.y <= 0f
            ) {
                return Offset.Zero
            }
            // Finger moving down while the card is pulled up:
            // give the card back its place first.
            settleJob?.cancel()
            val consumed = minOf(available.y, -dragOffsetY)
            dragOffsetY += consumed
            return Offset(0f, consumed)
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            // Fling momentum is never the card's: a list fling
            // that lands on the bottom must not drag the card
            // up with its leftover movement.
            if (closing || source != NestedScrollSource.Drag) {
                return Offset.Zero
            }
            if (consumed.y != 0f) {
                // The list itself scrolled in this gesture, so
                // this gesture belongs to the list alone.
                listScrolledThisGesture = true
                return Offset.Zero
            }
            if (available.y >= 0f) return Offset.Zero
            if (listScrolledThisGesture) {
                // The list reached its bottom mid-gesture:
                // swallow the rest of the swipe here instead
                // of pulling the card up and dismissing.
                return Offset(0f, available.y)
            }
            // Leftover upward movement from a fresh swipe at
            // the bottom (or a list too short to scroll): the
            // card follows the finger up.
            settleJob?.cancel()
            dragOffsetY += available.y
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (listScrolledThisGesture) {
                // The fling belongs to the list; its speed must
                // not dismiss the card it just scrolled.
                listScrolledThisGesture = false
                return Velocity.Zero
            }
            if (closing || dragOffsetY >= 0f) return Velocity.Zero
            val dismissPx = with(density) { SWIPE_DISMISS_DP.toPx() }
            if (dragOffsetY <= -dismissPx ||
                available.y <= -SWIPE_FLING_PX_PER_SEC
            ) {
                dismiss()
            } else {
                settleBack()
            }
            // The card took the gesture; the list must not
            // fling on top of the settle/dismiss.
            return Velocity(0f, available.y)
        }

        override suspend fun onPostFling(
            consumed: Velocity,
            available: Velocity,
        ): Velocity {
            listScrolledThisGesture = false
            return Velocity.Zero
        }
    }
    LaunchedEffect(Unit) {
        launch { progress.animateTo(1f, VibeLiquidMotion.surface()) }
        launch { halo.animateTo(1f, tween(HALO_MS, easing = LinearOutSlowInEasing)) }
    }
    BackHandler { if (NavigationGuard.tryNavigate()) dismiss() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Dismiss layer: fully transparent, copied from Kimi (the
        // page behind the card stays at full brightness — no grey
        // dimming). Tap outside dismisses; back does too.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { dismiss() },
        )
        // The card: slides down from above its own height, fading in.
        // The height is measured on layout; alpha starts at 0, so the
        // first frame (height still unknown) never flashes at rest.
        var sheetHeightPx by remember { mutableStateOf(0) }
        // Explicit height budget (user, 2026-12-15, twice): the
        // pinned footer — dividers, "More models", the Thinking
        // effort wheel and Context length — was still straddling
        // the card's bottom edge on device, with "Medium" cut in
        // half, even after the list got its own scroll column.
        // Weight alone did not hold the footer inside the card,
        // so the list now gets a hard height cap: card height
        // minus a reserve that covers the card padding and every
        // pinned row (with slack for larger font scales). The
        // card also leaves a bottom margin below its top offset,
        // so its bottom edge never reaches the composer.
        val sheetMaxHeight = minOf(
            maxHeight * 0.88f,
            (maxHeight - 40.dp).coerceAtLeast(0.dp),
        )
        val tucyPinned = listOf(
            state.selectedPath,
            state.status?.loadedModel,
        ).any { it?.endsWith(".sdt", ignoreCase = true) == true }
        val pinnedReserve = (if (state.proMode) 344.dp else 232.dp) +
            if (tucyPinned) 62.dp else 0.dp
        val listMaxHeight =
            (sheetMaxHeight - pinnedReserve).coerceAtLeast(96.dp)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                // 16 dp side margins, measured from the Kimi
                // reference (card x 36..883 px on a 920 px shot =
                // 16.1/16.5 dp). The top is 24 dp, matching the
                // chat top bar's lowered position (2026-12-12
                // camera-hole clearance round): Kimi's card top
                // edge aligns with its top-bar circles, as ours
                // does. The halo origin needs no change — it is
                // measured from the pill's live bounds.
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp)
                .heightIn(max = sheetMaxHeight)
                .graphicsLayer {
                    translationY =
                        -(1f - progress.value) * sheetHeightPx + dragOffsetY
                    alpha = progress.value
                }
                .onGloballyPositioned { sheetHeightPx = it.size.height }
                .then(kimiSoftShadow(RoundedCornerShape(20.dp), 16.dp, strength = 1.1f))
                // Content can never paint past the card's rounded
                // bottom edge again; the shadow sits outside this
                // clip in the chain, so it still spreads.
                .clip(RoundedCornerShape(20.dp)),
            // 20 dp corners, measured from the Kimi reference
            // (fitted circle R ~45 px = 20.3 dp), not 24 dp. The
            // shadow is Kimi's: wide and very light (edge profile
            // peaks ~#F0F0F0 on white, spreading ~8 dp), not
            // Material's default 8 dp elevation shadow.
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 0.dp,
        ) {
            val pickerScrollState = rememberScrollState()
            var pickerViewportHeightPx by remember { mutableStateOf(0) }
            // Long-press reorder state (see MODEL_LIFT_HOLD_MS).
            // Layout order stays put while dragging; rows only
            // offset visually, and the new order is persisted
            // once, on drop.
            var draggingPath by remember { mutableStateOf<String?>(null) }
            var settlingPath by remember { mutableStateOf<String?>(null) }
            var dragStartIndex by remember { mutableStateOf(0) }
            var dragOffsetPx by remember { mutableFloatStateOf(0f) }
            var dropSnap by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .nestedScroll(swipeDismiss)
                    // Observe-only gesture boundary: when the
                    // finger lifts, the next swipe is a fresh
                    // gesture again, so a deliberate swipe up
                    // from the bottom can dismiss even after a
                    // slow release that produced no fling. This
                    // never consumes anything; rows and the list
                    // keep every touch.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(
                                    PointerEventPass.Initial,
                                )
                                if (event.changes.all { !it.pressed }) {
                                    listScrolledThisGesture = false
                                }
                            }
                        }
                    }
                    // 24 dp side padding, measured: Kimi's row text
                    // starts at x91 px, card edge x36 px = 24.6 dp.
                    // Top 24 / bottom 28 dp (breathing-space step
                    // 2026-12-12, was 20/24): Kimi leaves a large
                    // quiet space under its last row.
                    .padding(horizontal = 24.dp)
                    .padding(top = 24.dp, bottom = 28.dp),
            ) {
                // No header row (user's note): the card starts
                // directly with the model rows, like Kimi. Exactly
                // ONE action icon is ever on screen, in one row's
                // right slot (user's verdict 2026-12-12: a check
                // mark and a Load button together is wrong — the
                // check is gone entirely). On open the loaded
                // model shows its Unload icon, so the loaded state
                // is visible; tapping another row moves the single
                // action there as a Load icon; tapping the icon
                // acts (one model at a time).
                // The old header's backend/engine status line went
                // with it (flagged to the user, not silent): that
                // info lives in Settings / System Monitor and the
                // message details. LAN state is kept below the
                // rows so no information is deleted.
                // Only the model list scrolls. "More models",
                // Thinking effort and Context length are pinned
                // below it: in one shared scroll column the
                // 78% sheet cap cut the wheel row in half at
                // the sheet's bottom edge (user, 2026-12-15).
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = listMaxHeight)
                        // horizontalBleed = the card's 24 dp side
                        // padding, so the fade spans the full card
                        // width. The selected row's glider paints
                        // 12 dp into that padding on each side
                        // (and the action disc's shadow spreads
                        // past the list too); a fade only as wide
                        // as the list left those corners unfaded
                        // and square-cut at the edge (user,
                        // 2026-12-25).
                        .topScrollFade(
                            pickerScrollState,
                            background = MaterialTheme.colorScheme.surface,
                            horizontalBleed = 24.dp,
                        )
                        // Same fade at the bottom (user,
                        // 2026-12-18): the last visible row
                        // was hard-cut above "More models"
                        // while more models waited below.
                        .bottomScrollFade(
                            pickerScrollState,
                            background = MaterialTheme.colorScheme.surface,
                            horizontalBleed = 24.dp,
                        )
                        .onGloballyPositioned {
                            pickerViewportHeightPx = it.size.height
                        }
                        .verticalScroll(
                            pickerScrollState,
                            enabled = draggingPath == null,
                        ),
                ) {
                // Top picker is chat only: STT/TTS/image/video
                // category models (and lone mmproj projectors)
                // live in Hub, not here (user, 2027-01-01).
                val pickerModels = state.models.filter {
                    it.isChatModel
                }
                val loadedPath = state.status?.loadedModel
                // The one row whose action icon is showing. Starts
                // on the loaded model; follows the loaded model
                // whenever a load/unload completes (so a finished
                // load lands on Unload, an unload clears the slot).
                // Tapping a row moves it; a failed load leaves it
                // on that row as a Load retry.
                var restingActionPath by remember {
                    mutableStateOf(loadedPath)
                }
                LaunchedEffect(loadedPath) {
                    restingActionPath = loadedPath
                }
                // A load in flight owns the action disc, whoever
                // started it: auto-load on entry and a manual
                // load from the Models page used to leave the
                // disc absent (actionPath was the not-yet-loaded
                // model), so the load could not be cancelled
                // here (2027-01-01). Derive it synchronously in
                // composition, not in a LaunchedEffect: the
                // effect ran after the first layout, whose
                // onGloballyPositioned lambdas still captured
                // the old actionPath, and unchanged row bounds
                // never re-reported — so highlight and cancel
                // disc only appeared at the next layout change,
                // seconds into the load (2027-01-01). The
                // effect below only remembers the loading row
                // so a failed load keeps its Load retry disc.
                val loadingActionPath = state.loadingPath
                    ?: state.selectedPath.takeIf {
                        state.loadingModel
                    }
                val actionPath = loadingActionPath
                    ?: restingActionPath
                LaunchedEffect(loadingActionPath) {
                    if (loadingActionPath != null) {
                        restingActionPath = loadingActionPath
                    }
                }
                val loadNowMs = rememberLoadNowMs(state.loadingModel, state.loadingStartedAtMs)
                if (pickerModels.isEmpty()) {
                    Text(stringResource(R.string.picker_no_models))
                    // Which folder was actually read — without this, a model
                    // dropped into the shared folder while all-files access
                    // is still off looks like a silent miss: the list was
                    // read from the app-private folder instead.
                    state.modelsFolder?.let { folder ->
                        Text(
                            text = folder.displayPath,
                            style = MaterialTheme.typography.bodySmall,
                            color = kimiMutedTextColor(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val statusRes = when (folder.state) {
                            DataDirManager.ModelsFolderState.IN_USE -> R.string.models_folder_in_use
                            DataDirManager.ModelsFolderState.PERMISSION_NEEDED -> R.string.models_folder_permission_needed
                            DataDirManager.ModelsFolderState.UNAVAILABLE -> R.string.models_folder_unavailable
                        }
                        val statusColor = when (folder.state) {
                            DataDirManager.ModelsFolderState.IN_USE -> MaterialTheme.colorScheme.primary
                            DataDirManager.ModelsFolderState.PERMISSION_NEEDED -> statusWarningColor()
                            DataDirManager.ModelsFolderState.UNAVAILABLE -> MaterialTheme.colorScheme.error
                        }
                        Text(
                            text = stringResource(statusRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor,
                        )
                        when (folder.state) {
                            DataDirManager.ModelsFolderState.PERMISSION_NEEDED -> {
                                Text(
                                    text = stringResource(R.string.models_folder_permission_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = kimiMutedTextColor(),
                                )
                                VibePrimaryButton(onClick = onAllowAccess) {
                                    Text(stringResource(R.string.models_folder_allow))
                                }
                            }
                            DataDirManager.ModelsFolderState.UNAVAILABLE -> {
                                Text(
                                    text = stringResource(R.string.models_folder_unavailable_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            DataDirManager.ModelsFolderState.IN_USE -> Unit
                        }
                    }
                } else {
                    // Glass glider behind the selected row: when
                    // the user taps between models the highlight
                    // springs to the new row (overshoot easing,
                    // 500 ms) instead of teleporting — the load
                    // action rides it. Row bounds are measured,
                    // so variable detail heights stay exact.
                    // Row bounds in a PLAIN map, not snapshot
                    // state: each row's onGloballyPositioned used
                    // to write a snapshot map read in this scope,
                    // so first layout recomposed the whole column
                    // once per row. Only the selected row's bounds
                    // are snapshot state ([gliderBounds]), updated
                    // when that row measures or the selection
                    // moves — the glider looks identical.
                    val rowBounds = remember {
                        mutableMapOf<String, Pair<Float, Float>>()
                    }
                    var gliderBounds by remember {
                        mutableStateOf<Pair<Float, Float>?>(null)
                    }
                    LaunchedEffect(actionPath) {
                        gliderBounds = actionPath?.let { rowBounds[it] }
                    }
                    // On open, bring the loaded model into view
                    // (user, 2026-12-24): centred in the list
                    // viewport when the scroll range allows it.
                    // For the first or last model the centred
                    // target falls outside the scroll range and
                    // scrollTo clamps it, leaving that row fully
                    // visible at the top or bottom instead of
                    // half-cut. Runs once per opening, for the
                    // model loaded at open; later taps and load
                    // completions never yank the list.
                    val openLoadedPath = remember { loadedPath }
                    var centeredOnOpen by remember { mutableStateOf(false) }
                    LaunchedEffect(
                        gliderBounds,
                        pickerViewportHeightPx,
                    ) {
                        val bounds = gliderBounds
                        if (!centeredOnOpen &&
                            openLoadedPath != null &&
                            actionPath == openLoadedPath &&
                            bounds != null &&
                            pickerViewportHeightPx > 0
                        ) {
                            val target = bounds.first -
                                (pickerViewportHeightPx - bounds.second) / 2f
                            pickerScrollState.scrollTo(
                                target.roundToInt().coerceAtLeast(0),
                            )
                            centeredOnOpen = true
                        }
                    }
                    val gliderTarget = gliderBounds
                    val gliderYState = animateFloatAsState(
                        targetValue = gliderTarget?.first ?: 0f,
                        animationSpec = if (reducedMotion) {
                            snap()
                        } else {
                            VibeLiquidMotion.control()
                        },
                        label = "pickerGliderY",
                    )
                    val gliderHState = animateFloatAsState(
                        targetValue = gliderTarget?.second ?: 0f,
                        animationSpec = if (reducedMotion) {
                            snap()
                        } else {
                            VibeLiquidMotion.control()
                        },
                        label = "pickerGliderH",
                    )
                    // The Load/Unload disc rides the glider: one
                    // overlay disc whose Y follows the same
                    // animated bounds, so tapping between rows
                    // carries the button up/down with the
                    // highlight (user, 2026-12-14: the glider
                    // animation is loved, the Load button had
                    // none and teleported). A small pop (scale
                    // 0.65 -> 1, same 500 ms overshoot) plays on
                    // each move / state change; the scale is read
                    // in graphicsLayer, so no recomposition per
                    // frame. Reduced motion: no pop, disc snaps
                    // with the glider.
                    val actionModel = pickerModels
                        .firstOrNull { it.path == actionPath }
                    val actionLoaded = actionModel != null &&
                        actionModel.path == loadedPath
                    val actionLoading = actionModel != null &&
                        state.loadingModel &&
                        actionModel.path == (state.loadingPath
                            ?: state.selectedPath)
                    val actionUnloading = actionLoaded &&
                        state.unloadingModel
                    val discKind = when {
                        actionModel == null -> "none"
                        actionLoading || actionUnloading -> "busy"
                        actionLoaded -> "unload"
                        else -> "load"
                    }
                    val discPop = remember { Animatable(1f) }
                    LaunchedEffect(actionPath, discKind) {
                        if (actionPath == null || reducedMotion) {
                            discPop.snapTo(1f)
                        } else {
                            discPop.snapTo(0.65f)
                            discPop.animateTo(
                                1f,
                                VibeLiquidMotion.control(),
                            )
                        }
                    }
                    // Reorder geometry from measured row heights
                    // (rows are near-uniform, but a two-line detail
                    // must not break the target maths). The target
                    // slot is the one whose top is nearest the
                    // lifted row's top.
                    val modelPaths = pickerModels.map { it.path }
                    val fallbackRowPx = with(density) { 64.dp.toPx() }
                    val rowHeightsPx = pickerModels.map {
                        rowBounds[it.path]?.second ?: fallbackRowPx
                    }
                    val dragStartTopPx =
                        rowHeightsPx.take(dragStartIndex).sum()
                    val draggedHeightPx =
                        rowHeightsPx.getOrElse(dragStartIndex) {
                            fallbackRowPx
                        }
                    val dragTargetIndex = if (draggingPath == null) {
                        dragStartIndex
                    } else {
                        // Nearest slot top to the lifted row's
                        // top: the gap moves once the row is
                        // halfway into the next slot.
                        val draggedTop = dragStartTopPx + dragOffsetPx
                        var top = 0f
                        var nearest = dragStartIndex
                        var nearestDistance = Float.MAX_VALUE
                        for ((slot, height) in
                            rowHeightsPx.withIndex()) {
                            val distance =
                                kotlin.math.abs(top - draggedTop)
                            if (distance < nearestDistance) {
                                nearestDistance = distance
                                nearest = slot
                            }
                            top += height
                        }
                        nearest.coerceIn(pickerModels.indices)
                    }
                    // Edge auto-scroll while a lifted row is held
                    // near the list viewport's top or bottom, so a
                    // long list can be reordered end to end. The
                    // drag offset grows by what actually scrolled,
                    // keeping the row under the finger.
                    LaunchedEffect(draggingPath) {
                        if (draggingPath == null) return@LaunchedEffect
                        val edgePx = with(density) { 56.dp.toPx() }
                        while (draggingPath != null) {
                            delay(16)
                            if (pickerViewportHeightPx <= 0) continue
                            val centreInViewport = dragStartTopPx +
                                dragOffsetPx + draggedHeightPx / 2f -
                                pickerScrollState.value
                            val step = when {
                                centreInViewport < edgePx -> -14f
                                centreInViewport >
                                    pickerViewportHeightPx - edgePx -> 14f
                                else -> 0f
                            }
                            if (step != 0f) {
                                val scrolled =
                                    pickerScrollState.scrollBy(step)
                                if (scrolled != 0f) {
                                    dragOffsetPx += scrolled
                                }
                            }
                        }
                    }
                    Box {
                        // Isolated composable: the animated height
                        // is read inside it, so the 500 ms glide
                        // recomposes only the glider, not every row
                        // in this Box's scope.
                        PickerGlider(
                            // Hidden while a row is lifted: the
                            // highlight belongs to the resting
                            // layout, and the lifted row carries
                            // its own surface.
                            visible = gliderTarget != null &&
                                draggingPath == null,
                            yValue = { gliderYState.value },
                            heightValue = { gliderHState.value },
                        )
                        Column {
                    pickerModels.forEachIndexed { index, model ->
                      key(model.path) {
                        val isDragged = draggingPath == model.path
                        val shiftPx = when {
                            draggingPath == null || isDragged -> 0f
                            dragStartIndex < dragTargetIndex &&
                                index in
                                (dragStartIndex + 1)..dragTargetIndex ->
                                -draggedHeightPx
                            dragTargetIndex < dragStartIndex &&
                                index in
                                dragTargetIndex until dragStartIndex ->
                                draggedHeightPx
                            else -> 0f
                        }
                        val visualOffsetPx = when {
                            isDragged -> dragOffsetPx
                            model.path == settlingPath -> 0f
                            else -> shiftPx
                        }
                        val isLoaded = model.path == loadedPath
                        // The viewmodel exposes one loading flag;
                        // the model being loaded is the selected
                        // one (loadSelected loads selectedPath), so
                        // the spinner lands on that row honestly.
                        val isLoading = state.loadingModel &&
                            model.path == (state.loadingPath
                                ?: state.selectedPath)
                        val loadingStageText = if (isLoading) {
                            loadStageLabel(
                                state.loadingStage,
                                state.loadingStartedAtMs,
                                loadNowMs,
                            )
                        } else {
                            null
                        }
                        ModelPickerRow(
                            modelName = model.name,
                            maker = state.makers[model.path],
                            loaded = isLoaded,
                            loadingStageText = loadingStageText,
                            selected = actionPath == model.path,
                            lifted = isDragged,
                            visualOffsetPx = visualOffsetPx,
                            animateOffset = !isDragged && !dropSnap,
                            onLift = {
                                if (!state.loadingModel &&
                                    !state.unloadingModel &&
                                    pickerModels.size > 1
                                ) {
                                    draggingPath = model.path
                                    settlingPath = null
                                    dropSnap = false
                                    dragStartIndex = index
                                    dragOffsetPx = 0f
                                    true
                                } else {
                                    false
                                }
                            },
                            onDragBy = { delta ->
                                val minOffset = -dragStartTopPx
                                val maxOffset = rowHeightsPx.sum() -
                                    draggedHeightPx - dragStartTopPx
                                dragOffsetPx = (dragOffsetPx + delta)
                                    .coerceIn(minOffset, maxOffset)
                            },
                            onDrop = {
                                if (dragTargetIndex != dragStartIndex) {
                                    dropSnap = true
                                    onReorderModels(
                                        moveModelPath(
                                            modelPaths,
                                            model.path,
                                            dragTargetIndex,
                                        ),
                                    )
                                } else {
                                    settlingPath = model.path
                                }
                                draggingPath = null
                            },
                            onDragCancel = {
                                settlingPath = model.path
                                draggingPath = null
                            },
                            // TalkBack / switch path: drag is
                            // not reachable there, so the same
                            // reorder is offered as actions.
                            onMoveUp = if (index > 0) {
                                {
                                    onReorderModels(
                                        moveModelPath(
                                            modelPaths,
                                            model.path,
                                            index - 1,
                                        ),
                                    )
                                }
                            } else {
                                null
                            },
                            onMoveDown =
                                if (index < pickerModels.lastIndex) {
                                    {
                                        onReorderModels(
                                            moveModelPath(
                                                modelPaths,
                                                model.path,
                                                index + 1,
                                            ),
                                        )
                                    }
                                } else {
                                    null
                                },
                            onClick = {
                                // Two-step, deliberate: tapping the
                                // row only moves the single action
                                // icon here (and marks the
                                // selection); nothing loads until
                                // the icon itself is tapped. While a
                                // load is running row taps are
                                // ignored, so the spinner stays the
                                // one visible action.
                                if (!state.loadingModel && !state.unloadingModel) {
                                    restingActionPath = model.path
                                    onSelectModel(model.path)
                                }
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                val y = coords.positionInParent().y
                                val h = coords.size.height.toFloat()
                                val prev = rowBounds[model.path]
                                if (prev == null || prev.first != y || prev.second != h) {
                                    rowBounds[model.path] = y to h
                                }
                                // Report the action row's bounds
                                // even when they did not change:
                                // gliderBounds may still be null
                                // or stale from before this row
                                // became the action row, and
                                // unchanged bounds would otherwise
                                // leave the disc absent until some
                                // unrelated layout change.
                                if (model.path == actionPath &&
                                    gliderBounds != (y to h)
                                ) {
                                    gliderBounds = y to h
                                }
                            },
                        )
                      }
                    }
                        }
                        // The one action disc, overlaid on the
                        // rows' right slot and carried by the
                        // glider's animated Y (centre of the
                        // highlighted row), so it glides between
                        // rows instead of teleporting. Offset and
                        // pop scale are read in layout/graphics
                        // phases only.
                        if (actionModel != null && gliderTarget != null &&
                            draggingPath == null
                        ) {
                            // Room around the disc inside its own
                            // layer: the pop animates alpha, which
                            // forces an offscreen layer sized to
                            // this Box — at exactly the disc's
                            // 44 dp the disc's soft shadow (28 dp
                            // elevation) was clipped square at
                            // the layer bounds while it grew
                            // (user, 2026-12-15: grows nicely but
                            // the frame cuts it). Padding the Box
                            // and shifting it back by the same
                            // amount keeps the disc exactly on
                            // the slot, with the shadow and the
                            // pop overshoot inside the layer.
                            val discRoom = 16.dp
                            // TopEnd is the left edge in RTL, so
                            // the room compensation flips sign
                            // there — a fixed +x pushed the disc
                            // 16 dp in from the row's action slot
                            // instead of onto it.
                            val discRoomSign =
                                if (LocalLayoutDirection.current ==
                                    LayoutDirection.Rtl
                                ) {
                                    -1
                                } else {
                                    1
                                }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset {
                                        IntOffset(
                                            x = discRoomSign *
                                                discRoom.roundToPx(),
                                            y = (
                                                gliderYState.value +
                                                    gliderHState.value / 2f -
                                                    22.dp.toPx() -
                                                    discRoom.toPx()
                                                ).roundToInt(),
                                        )
                                    }
                                    .graphicsLayer {
                                        scaleX = discPop.value
                                        scaleY = discPop.value
                                        alpha = (0.4f + 0.6f * discPop.value)
                                            .coerceIn(0f, 1f)
                                    }
                                    .padding(discRoom),
                            ) {
                                when {
                                    actionLoading || actionUnloading ->
                                        PickerBusyDisc(
                                            canCancel = actionLoading &&
                                                !state.cancellingLoad,
                                            cancelling = state.cancellingLoad &&
                                                actionLoading,
                                            onCancelLoad = onCancelLoad,
                                        )
                                    actionLoaded -> PickerSlotIcon(
                                        iconRes = R.drawable
                                            .ic_keyline_circle_ban,
                                        contentDescription = stringResource(
                                            R.string.chat_unload,
                                        ),
                                        accent = false,
                                        enabled = true,
                                        onClick = onUnloadModel,
                                    )
                                    else -> PickerSlotIcon(
                                        iconRes = R.drawable
                                            .ic_keyline_arrow_up,
                                        contentDescription = stringResource(
                                            R.string.chat_load,
                                        ),
                                        accent = true,
                                        enabled = !state.loadingModel &&
                                            !state.unloadingModel,
                                        onClick = {
                                            onSelectModel(actionModel.path)
                                            onLoadModel()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                // Load failures (memory guard, thermal pause,
                // engine error) surface here, in the sheet the
                // user is looking at — not only behind it.
                state.loadError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (lanEnabled) {
                    Text(
                        text = stringResource(R.string.chat_lan_on, lanPort),
                        style = MaterialTheme.typography.bodySmall,
                        color = kimiMutedTextColor(),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                }
                // Group break 1 of 2: Kimi puts a divider above "More
                // models" as well as below it (div1 y=677, div2 y~843
                // in the reference), in barely-visible #F3F3F3. The
                // divider carries 12 dp each side and rows 12–14 dp,
                // so text-to-divider lands at Kimi's 27–32 dp.
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = kimiDividerColor(),
                    modifier = Modifier.padding(vertical = 12.dp),
                )

                // "More models": Hub/Downloads, where models are added.
                // Navigation, not expansion, so the chevron morph is
                // on press: it extends 4 dp toward the destination
                // while pressed (190 ms ease-out-expo) and settles
                // back on release.
                val moreModelsInteraction = remember { MutableInteractionSource() }
                val moreModelsPressed by moreModelsInteraction.collectIsPressedAsState()
                val chevronShift by animateFloatAsState(
                    targetValue = if (moreModelsPressed) 4f else 0f,
                    animationSpec = if (reducedMotion) {
                        snap()
                    } else {
                        tween(190, easing = EaseOutExpo)
                    },
                    label = "moreModelsChevron",
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = moreModelsInteraction,
                            indication = null,
                            onClick = onManageModels,
                        )
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.picker_more_models),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.Normal,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_chevron_right),
                        contentDescription = null,
                        tint = kimiMutedTextColor(),
                        modifier = Modifier
                            .size(26.dp)
                            .offset(x = chevronShift.dp),
                    )
                }

                // Group break 2 of 2, same #F3F3F3 and 12 dp each
                // side as group break 1.
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = kimiDividerColor(),
                    modifier = Modifier.padding(vertical = 6.dp),
                )

                // Thinking effort: the model's NATIVE levels
                // only (LFM3/Qwen3 off/on, named effort levels
                // the template declares). A model declaring
                // none gets no row — the app token cap is not
                // a level. In Pro, an advanced app-budget
                // wheel under it edits that cap explicitly,
                // labelled as a budget, never as a level.
                if (state.modelThinkingLevels.isNotEmpty()) {
                    val levels = state.modelThinkingLevels
                    val nativeIndex = levels
                        .indexOf(state.generation.reasoningEffort)
                        .takeIf { it >= 0 }
                        // No stored pick: show exactly what
                        // forSend sends — simple mode the
                        // native off/none (else lowest, switch
                        // follows the raise flag), Pro the
                        // medium/second default.
                        ?: if (levels == listOf("off", "on")) {
                            if (state.generation.thinkHarder ||
                                state.generation.thinkingLevel > 0
                            ) 1 else 0
                        } else if (!state.proMode) {
                            when {
                                state.generation.thinkHarder ->
                                    levels.indexOf("medium")
                                        .takeIf { it >= 0 }
                                        ?: levels.size / 2
                                "off" in levels -> levels.indexOf("off")
                                "none" in levels -> levels.indexOf("none")
                                else -> 0
                            }
                        } else {
                            levels.indexOf("medium").takeIf { it >= 0 }
                                ?: levels.lastIndex.coerceAtMost(1)
                        }
                    val nativeLabels = levels.map { level ->
                        thinkingLevelLabelRes(level)
                            ?.let { stringResource(it) }
                            ?: com.vibelocal.app.core.ThinkingLevels
                                .label(level)
                    }
                    ThinkingLevelWheel(
                        title = stringResource(
                            R.string.picker_thinking_effort,
                        ),
                        subtitle = null,
                        labels = nativeLabels,
                        selectedIndex = nativeIndex,
                        description = stringResource(
                            R.string.picker_thinking_effort_value,
                            nativeLabels[nativeIndex],
                        ),
                        onSelect = onSelectThinkingLevel,
                    )
                }
                if (state.proMode) {
                    val budgetIndex =
                        state.generation.thinkingLevel.coerceIn(0, 2)
                    val budgetLabels = listOf(
                        stringResource(R.string.picker_thinking_standard),
                        stringResource(R.string.picker_thinking_harder),
                        stringResource(R.string.picker_thinking_deep),
                    )
                    ThinkingLevelWheel(
                        title = stringResource(R.string.picker_app_budget),
                        subtitle = stringResource(
                            R.string.picker_thinking_level_sub,
                            listOf("2,048", "4,096", "8,192")[budgetIndex],
                        ),
                        labels = budgetLabels,
                        selectedIndex = budgetIndex,
                        description = stringResource(
                            R.string.picker_app_budget_value,
                            budgetLabels[budgetIndex],
                        ),
                        onSelect = onSelectAppBudget,
                    )
                }

                // Tucy Thinking effort: loop1/loop2/loop4 for a Tucy .sdt
                // model (default loop2). Shown when the
                // selected or loaded model is Tucy; changing
                // it reloads a resident Tucy runner.
                val tucyFocusPath: String? =
                    state.selectedPath?.takeIf {
                        it.endsWith(".sdt", ignoreCase = true)
                    } ?: state.status?.loadedModel?.takeIf {
                        it.endsWith(".sdt", ignoreCase = true)
                    }
                if (tucyFocusPath != null) {
                    val loopLabels = listOf("loop1", "loop2", "loop4")
                    val loopIndex = listOf(1, 2, 4)
                        .indexOf(state.tucyLoops)
                        .takeIf { it >= 0 } ?: 1
                    ThinkingLevelWheel(
                        title = stringResource(
                            R.string.picker_thinking_effort,
                        ),
                        subtitle = null,
                        labels = loopLabels,
                        selectedIndex = loopIndex,
                        description = stringResource(
                            R.string.picker_thinking_effort_value,
                            loopLabels[loopIndex],
                        ),
                        onSelect = onSelectTucyLoops,
                    )
                }

                // Context length (Pro mode only — a technical
                // number beginners never need): the default
                // context for a fresh model
                // load (AppPrefs.defaultCtx, 512..131072, default 4096).
                // Opens the existing setting in Settings → Providers →
                // Model defaults; the sheet itself edits nothing.
                if (state.proMode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(interactionSource = null, indication = null, onClick = onNavigateModelDefaults)
                            .padding(vertical = 7.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.model_settings_ctx),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Normal,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(
                                R.string.picker_context_tokens,
                                "%,d".format(java.util.Locale.US, state.ctx),
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Light,
                            ),
                            color = kimiMutedTextColor(),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_chevron_right),
                            contentDescription = null,
                            tint = kimiMutedTextColor(),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // No Close button: Kimi has none. Tap outside,
                // back, or swipe up dismisses.
            }
        }
        // The halo: a soft accent-tinted glow expanding from the pill
        // and fading out, drawn OVER the card so it washes across the
        // descending sheet. Pointer-transparent (a plain Box takes no
        // clicks), and gone entirely after 600 ms, so it never blocks
        // a tap or muddies the rows. The colour is the theme accent
        // (silver with the default SILVER accent) — never a blue disc.
        PickerHalo(haloValue = { halo.value }, pillCenter = pillCenter)
    }
}

/**
 * The expanding halo, isolated in its own composable: reading
 * [haloValue] here confines the 600 ms of per-frame recomposition
 * to this one box. Read in the sheet's root scope (as before) it
 * invalidated the whole card — every model row recomposed per
 * halo frame, re-parsing its name, while the sheet was sliding.
 */
@Composable
private fun PickerHalo(haloValue: () -> Float, pillCenter: Offset) {
    val density = LocalDensity.current
    val halo = haloValue()
    val haloDiameter = HALO_START_DP + (HALO_END_DP - HALO_START_DP) * halo
    val haloDiameterPx = with(density) { haloDiameter.toPx() }
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(haloDiameter)
            .offset {
                IntOffset(
                    (pillCenter.x - haloDiameterPx / 2).roundToInt(),
                    (pillCenter.y - haloDiameterPx / 2).roundToInt(),
                )
            }
            .graphicsLayer { alpha = HALO_ALPHA * (1f - halo) }
            .background(
                Brush.radialGradient(
                    colors = listOf(accent, accent.copy(alpha = 0f)),
                    center = Offset(haloDiameterPx / 2, haloDiameterPx / 2),
                    radius = haloDiameterPx / 2,
                ),
            ),
    )
}

/**
 * The glass glider behind the selected model row, isolated so
 * its animated Y/height reads recompose only this box during
 * the 500 ms glide — read in the rows' Box scope (as before),
 * every glide frame recomposed every model row.
 */
@Composable
private fun PickerGlider(
    visible: Boolean,
    yValue: () -> Float,
    heightValue: () -> Float,
) {
    val gliderH = heightValue()
    if (visible && gliderH > 0f) {
        val density = LocalDensity.current
        // Concentric with the card: 20 dp outer radius, the
        // glider edge sits 12 dp inside it (24 dp column
        // padding minus its 12 dp bleed), so 8 dp keeps both
        // corner centres on one point.
        val gliderShape = RoundedCornerShape(
            concentricRadius(20.dp, 12.dp),
        )
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(x = 0, y = yValue().roundToInt())
                }
                .layout { measurable, constraints ->
                    val extra = 24.dp.roundToPx()
                    val placeable = measurable.measure(
                        constraints.copy(
                            maxWidth = constraints.maxWidth + extra,
                        ),
                    )
                    layout(constraints.maxWidth, placeable.height) {
                        placeable.place(-extra / 2, 0)
                    }
                }
                .fillMaxWidth()
                .height(with(density) { gliderH.toDp() })
                .background(
                    brush = Brush.linearGradient(
                        // Dark mode tempers the wash: a pastel at
                        // 0.55 over the #232323 card blends to a
                        // mid-tone where neither the muted detail
                        // (#9A9A9A, 1.12:1 on ICE) nor white text
                        // (3.02:1) reads — the ICE detail line was
                        // near-invisible (user, 2026-12-15).
                        // 0.36 -> 0.20 keeps the tint unmistakable
                        // while white name/detail text measures
                        // >= 4.85:1 at the strongest end for every
                        // accent. Light keeps 0.55 -> 0.28: the
                        // wash stays pale and dark text measures
                        // >= 5.02:1 even on the black accent.
                        colors = if (
                            MaterialTheme.colorScheme.background
                                .luminance() < 0.5f
                        ) {
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.36f),
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.20f),
                            )
                        } else {
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.55f),
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.28f),
                            )
                        },
                    ),
                    shape = gliderShape,
                )
                .vibeGlassSheen(
                    rememberVibeGlass(
                        bodyAlphaLight = 0.9f,
                        bodyAlphaDark = 0.86f,
                        layer = GlassLayer.CONTROL,
                    ),
                    gliderShape,
                ),
        )
    }
}

/**
 * One model in the picker, copied from Kimi's rows: the name flush
 * left at the card's 24 dp padding (Kimi text x91 px, card x36 px),
 * Regular 14.5 sp on every row (Medium 16 sp until the 2026-12-12
 * size+weight round), and underneath the description in
 * 12 sp / 17 sp Light grey,
 * two lines max. Our description is real metadata only — maker ·
 * size · quant (`LiquidAI · 1.7B · Q4_K_M`), the quant's tail
 * (`_K_M`) smaller than its head (`Q4`); unknown maker is omitted,
 * never invented. Row pitch is 60 dp for a one-line description
 * (71 dp before the size round): 11 dp vertical padding +
 * 21 sp name line + 17 sp desc line = 60 dp.
 *
 * The right slot (where Kimi puts its model avatar, x780..801 px —
 * never an avatar here) carries the ONE action icon in the whole
 * picker (user's verdict 2026-12-12): no check mark anywhere, and
 * never a check and a Load button together. Only the row the user
 * last tapped — or, on open, the loaded model — shows an icon;
 * every other row's slot is empty (a fixed 44 dp box, so rows never
 * shift when the icon moves). The icon is not text: Load is the
 * Keyline up-arrow, Unload the prohibited/ban mark (circle with a
 * diagonal slash, hand-drawn in Keyline style — never an X, which
 * reads as delete). Two deliberate taps, so a model never loads by
 * accident; while it loads the slot shows a spinner instead.
 *
 * Differentiation (user, 2026-12-12: excellent but very similar to
 * Atomic, change it a little): the maker mark sits on our soft
 * silver disc and the loaded row carries a small accent dot
 * beside its name. Nothing else moves — margins, weights, the
 * single action icon and the detail line are as approved.
 */
@Composable
private fun ModelPickerRow(
    modelName: String,
    maker: String?,
    loaded: Boolean,
    loadingStageText: String? = null,
    selected: Boolean = false,
    lifted: Boolean = false,
    visualOffsetPx: Float = 0f,
    animateOffset: Boolean = true,
    onLift: () -> Boolean = { false },
    onDragBy: (Float) -> Unit = {},
    onDrop: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pure per name; rows recompose on every sheet state change
    // (selection tap, load tick), so don't re-parse each time.
    val parsed = remember(modelName) { parseModelDisplayName(modelName) }
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    // The gesture detector is keyed by model name only, so its
    // callbacks read the latest lambdas through updated holders.
    val currentClick by rememberUpdatedState(onClick)
    val currentLift by rememberUpdatedState(onLift)
    val currentDragBy by rememberUpdatedState(onDragBy)
    val currentDrop by rememberUpdatedState(onDrop)
    val currentDragCancel by rememberUpdatedState(onDragCancel)
    val animatedOffsetPx by animateFloatAsState(
        targetValue = visualOffsetPx,
        animationSpec = if (lifted || !animateOffset || reducedMotion) {
            snap()
        } else {
            VibeLiquidMotion.control()
        },
        label = "modelRowOffset",
    )
    val liftScale by animateFloatAsState(
        targetValue = if (lifted) 1.03f else 1f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            VibeLiquidMotion.control()
        },
        label = "modelRowLift",
    )
    val rowShape = RoundedCornerShape(12.dp)
    val moveUpLabel = stringResource(R.string.settings_reactions_move_up)
    val moveDownLabel =
        stringResource(R.string.settings_reactions_move_down)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (lifted) 1f else 0f)
            .offset { IntOffset(0, animatedOffsetPx.roundToInt()) }
            .graphicsLayer {
                scaleX = liftScale
                scaleY = liftScale
            }
            .then(
                if (lifted) {
                    kimiSoftShadow(rowShape, 18.dp, strength = 1.2f)
                } else {
                    Modifier
                },
            )
            .background(
                if (lifted) {
                    MaterialTheme.colorScheme.surface
                } else {
                    Color.Transparent
                },
                rowShape,
            )
            .then(
                if (lifted) {
                    Modifier.border(
                        width = 0.75.dp,
                        color = kimiDividerColor(),
                        shape = rowShape,
                    )
                } else {
                    Modifier
                },
            )
            .semantics {
                onClick {
                    currentClick()
                    true
                }
                val actions = buildList {
                    onMoveUp?.let { move ->
                        add(CustomAccessibilityAction(moveUpLabel) {
                            move()
                            true
                        })
                    }
                    onMoveDown?.let { move ->
                        add(CustomAccessibilityAction(moveDownLabel) {
                            move()
                            true
                        })
                    }
                }
                if (actions.isNotEmpty()) customActions = actions
            }
            // One gesture for tap, scroll and lift: a quick
            // release is the old tap; moving early belongs to
            // the list scroll (nothing is consumed, so the
            // parent scroll takes it); holding still for
            // MODEL_LIFT_HOLD_MS lifts the row, and from then
            // the finger drags it until release drops it.
            .pointerInput(modelName) {
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                    )
                    val start = down.position
                    // Pointer uptimes, not wall time: the hold
                    // is measured on the gesture's own clock.
                    val deadline = down.uptimeMillis + MODEL_LIFT_HOLD_MS
                    var lastUptime = down.uptimeMillis
                    var liftedNow = false
                    var scrolling = false
                    while (true) {
                        val remaining = deadline - lastUptime
                        val event = if (!liftedNow && !scrolling) {
                            if (remaining <= 0) {
                                null
                            } else {
                                withTimeoutOrNull(remaining) {
                                    awaitPointerEvent()
                                }
                            }
                        } else {
                            awaitPointerEvent()
                        }
                        if (event == null) {
                            // Held still long enough: lift.
                            if (!currentLift()) {
                                // Lift refused (a load is
                                // running, one model only):
                                // behave like a plain press
                                // until release, no tap.
                                scrolling = true
                                continue
                            }
                            liftedNow = true
                            haptics.performHapticFeedback(
                                HapticFeedbackType.LongPress,
                            )
                            continue
                        }
                        val change = event.changes
                            .firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break
                        lastUptime = change.uptimeMillis
                        if (!change.pressed) {
                            when {
                                liftedNow -> {
                                    change.consume()
                                    currentDrop()
                                }
                                !scrolling &&
                                    (change.position - start)
                                        .getDistance() <=
                                    viewConfiguration.touchSlop ->
                                    currentClick()
                            }
                            break
                        }
                        if (liftedNow) {
                            val delta =
                                change.position.y -
                                    change.previousPosition.y
                            if (delta != 0f) currentDragBy(delta)
                            change.consume()
                        } else if (!scrolling &&
                            (change.position - start).getDistance() >
                            viewConfiguration.touchSlop
                        ) {
                            // A swipe: the list scroll owns it.
                            scrolling = true
                        }
                    }
                    if (liftedNow) {
                        // Gesture ended without a clean release
                        // (cancel): settle back, never persist a
                        // half-finished drag. A clean drop above
                        // already cleared the lifted state in the
                        // parent, and this cancel then only marks
                        // the row settling at its new place.
                        currentDragCancel()
                    }
                }
            }
            .padding(vertical = 13.dp),
    ) {
        // Maker mark on our soft silver disc (38 dp, mark 22 dp):
        // the small differentiation from the Atomic-like bare
        // mark the user asked for 2026-12-12. The disc is shorter
        // than the name+detail column, so the row pitch (64 dp
        // after the breathing-space step; 60 before) and the
        // 12 dp gap he approved do not move.
        // Unknown maker gets the generic robot disc (user,
        // 2026-12-12) so every row carries a mark and the text
        // column stays aligned.
        val resolvedMaker = remember(maker, modelName) {
            makerForModel(maker, modelName)
        }
        if (resolvedMaker != null) {
            MakerDisc(maker = resolvedMaker, discSize = 38.dp, iconSize = 22.dp)
        } else {
            FallbackMakerDisc(discSize = 38.dp, iconSize = 22.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = parsed.short,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (loaded) {
                    // Loaded mark: a 7 dp dot in the theme accent
                    // (silver #67707A light, 5.03:1 on the white
                    // card; #D9DDE2 dark on #171717) beside the
                    // name. It stays when the single action icon
                    // moves to another row, so the loaded model
                    // never becomes invisible — and it is a dot,
                    // not a second action icon or a check mark.
                    val loadedLabel = stringResource(R.string.chat_loaded_model)
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(
                                MaterialTheme.colorScheme.primary,
                                CircleShape,
                            )
                            .semantics { contentDescription = loadedLabel },
                    )
                }
            }
            // Resolved maker name ("Liquid AI", "Microsoft"), else
            // the raw organization when it is a real string — never
            // the literal "null" optString makes of a JSON null.
            val makerLabel = resolvedMaker?.displayName
                ?: maker?.takeIf { it.isNotBlank() && it != "null" }
            // While this row's model loads, the detail line carries
            // the real stage + elapsed (Starting engine / Loading
            // weights, seconds) instead of the maker/size line.
            val detail = loadingStageText?.let { AnnotatedString(it) }
                ?: modelDetailLine(makerLabel, parsed.size, parsed.quant)
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Light,
                    ),
                    // On the selected row the glider washes the
                    // accent behind this line, and the muted tone
                    // fails on that wash in EVERY theme: light
                    // pastels put #767676 at 3.21-4.05:1, the
                    // black accent at 1.15:1 (user, 2026-12-13),
                    // and dark pastels put #9A9A9A at 1.12-1.40:1
                    // (ICE, user, 2026-12-15). So the selected
                    // detail always takes the full on-surface
                    // colour — >= 4.85:1 on the tempered dark
                    // wash, >= 5.02:1 on the light wash, black
                    // accent included; hierarchy still comes
                    // from size and weight. Unselected rows keep
                    // the muted tone on the plain card.
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        kimiMutedTextColor()
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        // Fixed empty 44 dp slot on every row: the one action
        // disc is overlaid on the selected row's slot and glides
        // between rows with the highlight, so rows never change
        // height or shift when the action moves.
        Spacer(Modifier.size(44.dp))
    }
}

/**
 * The action disc while a load/unload runs: same glass family
 * as Load/Unload. While loading it is the Cancel button (user,
 * 2026-12-13: an accidental tap on a heavy model must be
 * undoable before it finishes): progress ring around a stop
 * square, tap aborts the load for real. Unloading and the
 * cancel settling keep the plain spinner.
 */
@Composable
private fun PickerBusyDisc(
    canCancel: Boolean,
    cancelling: Boolean,
    onCancelLoad: () -> Unit,
) {
    val glass = rememberVibeGlass(
        bodyAlphaLight = 0.9f,
        bodyAlphaDark = 0.86f,
    )
    val discLabel = stringResource(
        when {
            cancelling -> R.string.picker_cancelling
            canCancel -> R.string.picker_cancel_load
            else -> R.string.picker_unloading
        },
    )
    Surface(
        onClick = onCancelLoad,
        enabled = canCancel,
        shape = CircleShape,
        color = glass.container,
        // Shadow only in the Surface chain: sheen/rim painted
        // there sit UNDER the Surface fill (glass.container,
        // 86-97% opaque) and were muted to near-invisible —
        // the lava-disc bug class (user, 2026-12-18). They
        // live on the inner box, over the fill, like the
        // top-bar discs. The metal ring draws after content,
        // so it stays in the chain.
        modifier = Modifier.size(44.dp)
            .then(kimiSoftShadow(CircleShape, 28.dp))
            .liquidMetalRing(CircleShape, active = true, fast = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .vibeGlassSheen(glass, CircleShape)
                .border(width = 0.75.dp, brush = glass.rim, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(30.dp)
                    .semantics { contentDescription = discLabel },
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
            )
            if (canCancel) {
                Icon(
                    painter = painterResource(
                        R.drawable.ic_keyline_square,
                    ),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

/**
 * The single Load/Unload action in a model row's right slot: a
 * glass disc, icon only — NO written Load/Unload label (user,
 * 2026-12-12; the words live in the content description only) —
 * 44 dp touch target. Whichever model the user selects, its row
 * shows the Load up-arrow; once loaded, the same slot becomes
 * the Unload ban mark. Load and Unload are ONE disc family
 * (user, 2026-12-12), restyled 2026-12-13 to the glass family
 * of the top-bar discs and composer capsule: frosted body, rim
 * light, sheen, liquid-metal ring, neumorphic sink. Load adds
 * a theme-gradient wash and the readable accent glyph; Unload
 * is the same disc plain with a muted glyph and muted ring.
 */
@Composable
private fun PickerSlotIcon(
    iconRes: Int,
    contentDescription: String,
    accent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Glass disc, same family as the top-bar discs and the
    // composer capsule (user, 2026-12-13: the old solid accent
    // disc did not read as one family with the rest). Load
    // carries a theme-gradient wash inside the glass and the
    // readable accent glyph; Unload is the same disc plain,
    // glyph muted. Liquid-metal ring and neumorphic sink stay.
    val glass = rememberVibeGlass(bodyAlphaLight = 0.9f, bodyAlphaDark = 0.86f)
    val accentFill = MaterialTheme.colorScheme.primaryContainer
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = CircleShape,
        color = glass.container,
        // Shadow only in the Surface chain (see PickerBusyDisc):
        // the accent wash, sheen and rim live on the inner box,
        // over the Surface fill they used to hide under.
        modifier = Modifier.size(44.dp)
            .then(kimiSoftShadow(CircleShape, 28.dp))
            .liquidMetalRing(
                CircleShape,
                active = true,
                muted = !(accent && enabled),
            )
            .neumorphicDiscPress(pressed = pressed && enabled),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .then(
                    if (accent && enabled) {
                        Modifier.background(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    accentFill.copy(alpha = 0.75f),
                                    accentFill.copy(alpha = 0.35f),
                                ),
                            ),
                            shape = CircleShape,
                        )
                    } else {
                        Modifier
                    },
                )
                .vibeGlassSheen(glass, CircleShape)
                .border(width = 0.75.dp, brush = glass.rim, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = when {
                    accent && enabled -> MaterialTheme.colorScheme.primary
                    enabled -> kimiMutedTextColor()
                    else -> kimiMutedTextColor().copy(alpha = 0.5f)
                },
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

/** Detail line for a picker row, or null when nothing is known. */
private fun modelDetailLine(
    maker: String?,
    size: String?,
    quant: String?,
): AnnotatedString? {
    val maker = maker?.takeIf { it.isNotBlank() && it != "null" }
    if (maker == null && size == null && quant == null) return null
    return buildAnnotatedString {
        var first = true
        fun separator() {
            if (!first) append(" · ")
            first = false
        }
        maker?.let {
            separator()
            append(it)
        }
        size?.let {
            separator()
            append(it)
        }
        quant?.let {
            separator()
            val (head, tail) = splitQuantHeadTail(it)
            append(head)
            // The tail is smaller, not fainter: dropping its colour
            // would push it below 4.5:1 on the light theme.
            tail?.let { t ->
                withStyle(SpanStyle(fontSize = 11.sp)) { append(t) }
            }
        }
    }
}

/**
 * Localised label for a model's own thinking level. The level
 * ids (and the English labels older messages stored) are
 * canonical; only the display text follows the app language.
 * Unknown levels return null and keep the model's own label.
 */
internal fun thinkingLevelLabelRes(level: String): Int? =
    when (level.lowercase()) {
        // App budget names, for the Pro budget wheel and
        // older stored labels; native level ids below.
        "standard" -> R.string.picker_thinking_standard
        "harder" -> R.string.picker_thinking_harder
        "deep" -> R.string.picker_thinking_deep
        "off" -> R.string.thinking_level_off
        "none" -> R.string.thinking_level_none
        "minimal" -> R.string.thinking_level_minimal
        "low" -> R.string.thinking_level_low
        "medium" -> R.string.thinking_level_medium
        "high" -> R.string.thinking_level_high
        "xhigh" -> R.string.thinking_level_xhigh
        "max" -> R.string.thinking_level_max
        "on" -> R.string.thinking_level_on
        else -> null
    }

/**
 * Thinking selector wheel: the stops sit at the right of the
 * title label, same row, whose pivot is far to the left
 * (mirrored), so switching rotates them through the centre
 * slot — the chosen stop lands sharp and full-size beside the
 * accent dot, its neighbours tilt away, shrink and fade.
 * Tapping anywhere in the row advances exactly one stop;
 * swiping up/down on the wheel itself steps one stop that way
 * (user, 2026-12-21). The motion is deliberately slow and
 * heavy, not fast and smooth: the wheel resists the finger,
 * needs a long drag for one detent, and settles over ~1.1 s.
 * Wrapping continues in the swipe's direction instead of
 * spinning back through every stop. One animated float drives
 * every label, so the cost is a single tween per step and
 * nothing at rest. Used twice: the model's native thinking
 * levels, and (Pro only) the advanced app token budget —
 * two separate wheels so a budget is never read as a level.
 */
@Composable
private fun ThinkingLevelWheel(
    title: String,
    subtitle: String?,
    labels: List<String>,
    selectedIndex: Int,
    description: String,
    onSelect: (Int) -> Unit,
) {
    // Virtual wheel position: wrapping from the last level to
    // the first (or back) continues through the slot in the
    // step's own direction instead of tweening through every
    // level. Each label is drawn at its nearest virtual copy
    // below. A step moves the target first, so when the
    // selected index lands the effect below sees it already
    // matched and adds nothing; only an outside change (model
    // switch) still rolls forward to meet it.
    var targetPosition by remember(labels) {
        mutableFloatStateOf(selectedIndex.toFloat())
    }
    LaunchedEffect(selectedIndex, labels) {
        val currentIndex =
            ((targetPosition.roundToInt() % labels.size) + labels.size) % labels.size
        val forwardSteps =
            (selectedIndex - currentIndex + labels.size) % labels.size
        if (forwardSteps != 0) targetPosition += forwardSteps
    }
    val selectStep: (Int) -> Unit = { direction ->
        if (labels.size > 1) {
            val currentIndex =
                ((targetPosition.roundToInt() % labels.size) + labels.size) % labels.size
            targetPosition += direction
            onSelect(
                (currentIndex + direction + labels.size) % labels.size,
            )
        }
    }
    val reducedMotion = rememberReducedMotion()
    // The animated position is keyed by the label set, like
    // targetPosition: switching to a model with different
    // levels (or the level inspection landing while the sheet
    // is open) is a different wheel and starts at its selected
    // level. animateFloatAsState remembered the old virtual
    // position across that change and tweened BACKWARD through
    // every level to reach the reset target — the one motion
    // this wheel must never make.
    val wheelAnim = remember(labels) {
        Animatable(selectedIndex.toFloat())
    }
    LaunchedEffect(targetPosition, reducedMotion, wheelAnim) {
        if (reducedMotion) {
            wheelAnim.snapTo(targetPosition)
        } else {
            // Slow and heavy (user, 2026-12-21): a long
            // ease-in-out with a slow start, like turning a
            // weighted wheel — not the old fast expo glide.
            wheelAnim.animateTo(
                targetPosition,
                tween(
                    durationMillis = 1100,
                    easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f),
                ),
            )
        }
    }
    // Swipe on the wheel (user, 2026-12-21): up steps to the
    // next level, down to the previous. Heavy by design —
    // the labels follow at a third of the finger's travel,
    // capped under one detent, and a step needs a long
    // 72 dp drag; one swipe is always exactly one level,
    // however far or fast it goes. Releasing short settles
    // back with the same slow weight.
    val density = LocalDensity.current
    val dragThresholdPx = with(density) { 72.dp.toPx() }
    val dragStepPx = with(density) { 25.dp.toPx() }
    var dragTotalPx by remember(labels) { mutableFloatStateOf(0f) }
    var dragging by remember(labels) { mutableStateOf(false) }
    val dragOffsetPx by animateFloatAsState(
        targetValue = if (dragging) dragTotalPx else 0f,
        animationSpec = if (dragging || reducedMotion) {
            snap()
        } else {
            tween(
                durationMillis = 650,
                easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f),
            )
        },
        label = "thinkingWheelDrag",
    )
    val animated = wheelAnim.value +
        (-dragOffsetPx / dragStepPx * 0.32f).coerceIn(-0.8f, 0.8f)
    val effortDescription = description
    // One row: label (with its budget line under it) on the
    // left, the wheel beside it on the right — not below it.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            // The whole section is one tap target (user,
            // 2026-12-14): every tap advances to the next
            // level. The labels themselves take no taps —
            // they all share the centre layout slot and are
            // only moved by graphicsLayer, so per-label hit
            // areas stacked unpredictably and taps sometimes
            // landed on a disabled neighbour instead.
            // One semantics node for the whole row, naming the
            // current level: the wheel labels are decorative
            // positions, and per-label descriptions made
            // TalkBack walk every level with none marked chosen.
            // Merging wraps the clickable so role, action and
            // description land on the same node.
            .semantics(mergeDescendants = true) {
                contentDescription = effortDescription
            }
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClickLabel = effortDescription,
            ) {
                selectStep(1)
            }
            .padding(vertical = 5.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = kimiMutedTextColor(),
                )
            }
        }
        Box(
            modifier = Modifier
                .width(112.dp)
                .height(62.dp)
                // Swipe up/down on the wheel itself (on
                // "Medium"): up is the next level, down the
                // previous, one heavy detent per swipe.
                // Consuming the drag keeps the picker's own
                // swipe-up dismiss from stealing it.
                .pointerInput(labels) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            dragTotalPx = 0f
                        },
                        onDragEnd = {
                            val total = dragTotalPx
                            dragging = false
                            dragTotalPx = 0f
                            if (kotlin.math.abs(total) >= dragThresholdPx) {
                                selectStep(if (total < 0f) 1 else -1)
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            dragTotalPx = 0f
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        dragTotalPx += dragAmount
                    }
                }
                // Clip to the wheel's own bounds only (user,
                // 2026-12-14): distant levels translate up to
                // ~228 dp from the slot at alpha 0.14, so
                // without this their ghosts spilled across
                // the whole picker — over "More models" and
                // the model rows. The picker itself stays
                // unclipped; only this box masks the wheel.
                .clipToBounds()
                // Fade, don't cut (user, 2026-12-14): labels
                // leaving the top/bottom dissolve through a
                // vertical mask instead of ending in a hard
                // horizontal slice at the box edge. Offscreen
                // so DstIn erases rather than paints over; the
                // box is small and only exists in the picker.
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.18f to Color.Black,
                            0.82f to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            // Accent dot marking the centre slot, mirrored to
            // the right edge with the labels ending before it.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
            // Render every virtual slot near the centre, not
            // one nearest copy per label. The wheel is a loop:
            // with Off/On the centred label's pair sits both
            // above and below it, and after Deep the next slot
            // below is Off again. Drawing only each label's
            // nearest copy made that copy teleport from above
            // the slot to below it mid-turn (the visible snap,
            // user 2026-12-24). Virtual slots enter and leave
            // at |distance| = 1.5 with alpha tapered to zero,
            // so copies appear and vanish invisibly at the
            // faded edges instead of jumping.
            val firstVirtual = ceil(animated - 1.5f).toInt()
            val lastVirtual = floor(animated + 1.5f).toInt()
            for (virtual in firstVirtual..lastVirtual) {
                val index =
                    ((virtual % labels.size) + labels.size) % labels.size
                val label = labels[index]
                val distance = virtual - animated
                val absDistance = kotlin.math.abs(distance)
                val closeness = (1f - absDistance).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 22.dp)
                        .graphicsLayer {
                            // Pivot far left (mirror of the old
                            // far-right pivot): labels swing on a
                            // large-radius arc through the slot,
                            // tilting the opposite way.
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(-1.6f, 0.5f)
                            rotationZ = -distance * 13f
                            translationY = distance * 25.dp.toPx()
                            alpha = (if (absDistance <= 1f) {
                                0.14f + 0.86f * closeness
                            } else {
                                // Taper the neighbour ghost to
                                // nothing by the 1.5-slot edge
                                // where its copy is dropped.
                                0.14f * (1f - (absDistance - 1f) * 2f)
                                    .coerceIn(0f, 1f)
                            }) * if (
                                labels.size == 2 && distance < -0.9f
                            ) {
                                // Two-level wheel: both neighbours
                                // are the same other label. At rest
                                // show it once (below); fade the
                                // upper copy in only while turning,
                                // so Off does not appear twice
                                // around On (2026-12-28).
                                (kotlin.math.abs(
                                    animated - animated.roundToInt(),
                                ) * 2f).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                            val s = 0.78f + 0.22f * closeness
                            scaleX = s
                            scaleY = s
                        }
                        .blur((2f * (1f - closeness)).dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    )
                }
            }
        }
    }
}
