package com.vibelocal.app.ui.chat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalDragOrCancellation
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.ui.common.CascadeUnit
import com.vibelocal.app.ui.common.EaseOutQuint
import com.vibelocal.app.ui.common.DecodeText
import com.vibelocal.app.ui.common.SkeletonLines
import com.vibelocal.app.ui.common.SwapText
import com.vibelocal.app.ui.common.LavaOrbDisc
import com.vibelocal.app.ui.common.LocalChatListScrolling
import com.vibelocal.app.ui.common.LocalGlassContentMoving
import com.vibelocal.app.ui.common.LocalVibeAnimationsVisible
import com.vibelocal.app.ui.common.ChatBackgroundPattern
import com.vibelocal.app.ui.common.RisingParticles
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.VoiceWaveform
import com.vibelocal.app.ui.common.WakeZParticles
import com.vibelocal.app.ui.common.WakeZzz
import com.vibelocal.app.ui.common.rememberShakeToWake
import com.vibelocal.app.ui.common.liquidMetalRing
import com.vibelocal.app.ui.common.EaseInOutSoft
import com.vibelocal.app.ui.common.rememberCascadeElapsedMs
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.rmsToLevel
import com.vibelocal.app.R
import com.vibelocal.app.core.ChatMessage
import com.vibelocal.app.core.isSustainedDecode
import com.vibelocal.app.core.oneShotDurationMs
import com.vibelocal.app.core.ChatRoles
import com.vibelocal.app.core.ContextTurn
import com.vibelocal.app.core.contextUsage
import com.vibelocal.app.core.EXTRA_REACTIONS
import com.vibelocal.app.core.QUICK_REACTIONS
import com.vibelocal.app.core.ReplyReference
import com.vibelocal.app.core.resolveReplyTargetIndex
import com.vibelocal.app.core.displayReaction
import com.vibelocal.app.core.parseModelDisplayName
import com.vibelocal.app.core.shortModelName
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.roundToInt
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.data.AvatarSize
import com.vibelocal.app.data.ChatFontSize
import com.vibelocal.app.data.ParticleShape
import com.vibelocal.app.data.SurfaceEffect
import com.vibelocal.app.data.ToolConfirmationGate
import com.vibelocal.app.data.format
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.vibelocal.app.core.Maker
import com.vibelocal.app.core.MarkdownTableData
import com.vibelocal.app.core.TableAlignment
import com.vibelocal.app.core.parseMarkdownTable
import com.vibelocal.app.core.makerForModel
import com.vibelocal.app.ui.common.CircleIconButton
import com.vibelocal.app.ui.common.FallbackMakerIcon
import com.vibelocal.app.ui.common.MakerIcon
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.GlassLayer
import com.vibelocal.app.ui.common.VibeLiquidMotion
import com.vibelocal.app.ui.common.concentricRadius
import com.vibelocal.app.ui.common.rememberVibeGlass
import com.vibelocal.app.ui.common.vibeGlassBackdrop
import com.vibelocal.app.ui.common.vibeGlassSheen
import com.vibelocal.app.ui.theme.PoppinsBody
import com.vibelocal.app.ui.theme.LocalVibeAccent
import com.vibelocal.app.ui.theme.LocalVibeBubbleGradient
import com.vibelocal.app.ui.theme.LocalVibeChatBackground
import com.vibelocal.app.ui.theme.bubbleGradientBrush
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.LocalVibeSurfaceEffect
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.geminiSendArrowColor
import com.vibelocal.app.ui.theme.geminiSendDiscColor
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiDividerColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftShadow


/** Warn at 40 °C — below the native governor's 42 °C throttle and
 * 45 °C pause, so the warning arrives while work still continues. */
private val RESERVED_TOKEN_REGEX = Regex("<reserved_\\d+>")
private val SPECIAL_TOKEN_REGEX = Regex("<\\|[^|]*\\|>")
private const val TEMP_WARN_CELSIUS = 40.0

/** Clear the warning below 39 °C (hysteresis: no flicker at 40 °C). */
private const val TEMP_WARN_CLEAR_CELSIUS = 39.0

/** Saves a reply target across rotation: role, quoted text, model,
 * and the quoted message's identity for tap-to-jump. */
private val replyReferenceSaver = Saver<ReplyReference?, List<String>>(
    save = { ref ->
        ref?.let {
            listOf(
                it.role,
                it.text,
                it.modelName ?: "",
                if (it.isExcerpt) "1" else "",
                it.targetCreatedAtMs?.toString() ?: "",
                it.targetIndex?.toString() ?: "",
            )
        }
    },
    restore = { list ->
        if (list.size >= 2 && list[0].isNotBlank() && list[1].isNotBlank()) {
            ReplyReference(
                role = list[0],
                text = list[1],
                modelName = list.getOrNull(2)?.takeIf { it.isNotBlank() },
                isExcerpt = list.getOrNull(3) == "1",
                targetCreatedAtMs = list.getOrNull(4)?.toLongOrNull(),
                targetIndex = list.getOrNull(5)?.toIntOrNull(),
            )
        } else {
            null
        }
    },
)

/**
 * Removes the leading `> quote` block the send path prepends to a
 * reply (see ChatScreen onSend), so the bubble shows the quote once —
 * as the nested card — instead of twice. Only the leading block is
 * removed; a `> ` line anywhere else is user text and stays. If
 * nothing remains after the strip, the original text is kept (never
 * hide a message because its shape surprised us).
 */
private fun stripLeadingQuoteBlock(content: String): String {
    val lines = content.lines()
    var i = 0
    while (i < lines.size && (lines[i].startsWith("> ") || lines[i] == ">")) i++
    while (i < lines.size && lines[i].isBlank()) i++
    if (i == 0) return content
    val rest = lines.subList(i, lines.size).joinToString("\n").trim()
    return rest.ifBlank { content }
}

/** Blends a colour toward white; the quote card lightens the accent. */
private fun lighten(color: Color, fraction: Float): Color =
    Color(
        red = color.red + (1f - color.red) * fraction,
        green = color.green + (1f - color.green) * fraction,
        blue = color.blue + (1f - color.blue) * fraction,
        alpha = color.alpha,
    )

/**
 * Chat: the message list, the centered greeting, and the single-pill
 * composer. The top bar holds the drawer button and the more (⋯)
 * button in bordered circles around the centered model-picker pill —
 * the more sheet holds the chat-level actions (read aloud, auto-read,
 * export, share, context limit). Generation and model settings live
 * in Settings, and rename / pin / archive / export / delete live in
 * the Chats long-press menu. Image attach (limit in Settings → Attachments) sends the images
 * as content parts to a vision-capable model (mmproj loaded); without
 * one the engine answers from text only.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    onOpenDrawer: () -> Unit,
    // Boolean: whether the guarded navigation was accepted.
    // The picker sheet closes only on true — closing first
    // and then having the navigation swallowed by the
    // debounce left the user back in chat with no sheet.
    onNavigateModels: () -> Boolean,
    onNavigateSettings: () -> Unit,
    onNavigateModelDefaults: () -> Boolean,
    onShareText: (String) -> Unit,
    modifier: Modifier = Modifier,
    // Drawer open (page slid over it): the empty-home particles
    // pause while the drawer covers the chat (battery).
    drawerOpen: Boolean = false,
    viewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lanState by viewModel.lanState.collectAsStateWithLifecycle()
    val speaking by viewModel.speaking.collectAsStateWithLifecycle()
    val thermal by viewModel.thermalState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var pickerSheet by remember { mutableStateOf(false) }
    // One text selection at a time across all bubbles, and
    // tap-elsewhere dismissal for it (see
    // MessageSelectionCoordinator).
    val selectionCoordinator = remember { MessageSelectionCoordinator() }
    // Pill centre (window) + chat-area origin (window): the picker
    // sheet's halo expands from the pill, so the sheet needs the
    // pill's centre in the overlay's coordinates (window minus
    // origin). Both are measured, never assumed — the pill is
    // centred by layout, not by a constant.
    var pillCenterWindow by remember { mutableStateOf(Offset.Zero) }
    var chatBoxTopLeft by remember { mutableStateOf(Offset.Zero) }
    var chatBoxSize by remember { mutableStateOf(IntSize.Zero) }
    // Composer capsule bounds (window): the wake Zzz anchors to
    // its top-right corner and follows it as the capsule grows
    // (onGloballyPositioned re-fires).
    var composerBounds by remember { mutableStateOf<Rect?>(null) }
    // The message list now runs to the bottom edge, behind the
    // floating composer (user, 2026-12-13): its bottom fade sits
    // at the phone's bottom edge, not above the capsule, and
    // bubbles passing under the capsule show through its frosted
    // glass. Measured list/composer geometry reserves exactly
    // the composer's height in the list's bottom padding, so at
    // rest the last message still sits above the capsule.
    // Live coordinates, not a captured origin: the drawer
    // slide is an ancestor graphicsLayer transform and does
    // not re-fire onGloballyPositioned, so a captured origin
    // goes stale mid-slide while the glass surfaces read
    // their own live bounds — the sampled band would shift
    // off the bubbles (pill/capsule plain in the peek).
    var messageAreaCoords by remember {
        mutableStateOf<LayoutCoordinates?>(null)
    }
    var messageAreaSize by remember { mutableStateOf(IntSize.Zero) }
    var composerOverlayHeightPx by remember { mutableIntStateOf(0) }
    var replyGateHeightPx by remember { mutableIntStateOf(0) }
    var webApprovalCardHeightPx by remember { mutableIntStateOf(0) }
    // One recorded copy of the message list, shared by every
    // glass surface (composer capsule + top discs/pill): the
    // list is drawn ONCE into this layer and the layer is what
    // shows on screen, while the glass surfaces sample the same
    // layer behind themselves. The old scheme drew the list
    // three times per scroll frame (itself + a top band + a
    // bottom band for the glass) — the main scroll cost.
    // Recorded while scrolling and around real content
    // changes (see glassContentChangedAtMs); animation-only
    // redraws (skeleton breath, decode scramble) draw plainly
    // and the glass surfaces reuse their last recorded slice.
    val chatBackdrop = rememberGraphicsLayer()
    // Last moment the list content actually changed (streaming
    // publish, message added/edited, theme/geometry change).
    // Glass re-records only around those moments and while the
    // user scrolls — NOT for the whole generation. The old
    // "sending = moving" gate re-recorded the full ~2.4 MP list
    // and every glass surface's blur/shader on every animation
    // frame (skeleton breath at panel rate, lava/metal at
    // 30 fps) for minutes, competing with inference at nice +1
    // and dragging chat tok/s far below the quiet benchmark.
    // The effects themselves keep animating in the list; only
    // the refraction slice refreshes at publish cadence, which
    // is when the bubbles under the glass actually change.
    var glassContentChangedAtMs by remember {
        mutableLongStateOf(SystemClock.elapsedRealtime())
    }
    // Last backdrop record (plain holder, draw-phase only): while
    // scrolling, the backdrop + glass slices refresh at ~20 fps
    // instead of every 120 Hz frame. The list itself still draws
    // every frame at full rate; only the refraction sample lags
    // a few frames, which is invisible under blur — recording
    // the full ~2.4 MP list and re-running every slice's
    // blur/shader 40-120x/s on the efficiency cores was not.
    val lastBackdropRecordMs = remember {
        object { var value = 0L }
    }
    // Size of the last backdrop record (plain holder, draw-phase
    // only): a list-size change (keyboard travel) re-records
    // even when no content-change stamp covers it.
    val lastBackdropRecordSize = remember {
        object { var value: IntSize? = null }
    }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    // Typed text survives rotation (remember would lose it).
    var editingText by rememberSaveable { mutableStateOf("") }
    // Composer text lives in the ViewModel (state.composerDraft):
    // it autosaves per chat and restores on open/process death.
    // Cascade reply reveal (generative-loaders round): when a
    // generation finishes and the last message is a fresh
    // assistant reply, that bubble reveals its blocks in a quick
    // stagger. History on open, errors and user messages never
    // reveal; once finished (or scrolled away) it never replays.
    var revealKey by remember { mutableStateOf<String?>(null) }
    var revealDoneKey by remember { mutableStateOf<String?>(null) }
    var wasSending by remember { mutableStateOf(false) }
    LaunchedEffect(state.sending, state.messages.size) {
        if (wasSending && !state.sending && !state.lastReplyStreamed) {
            // A reply that streamed live was already read as it
            // arrived; the cascade would only replay it.
            val last = state.messages.lastOrNull()
            if (last != null && last.role == ChatRoles.ASSISTANT && !last.isError) {
                revealKey = "${state.messages.lastIndex}:" +
                    "${last.createdAtMs}:${last.content.hashCode()}"
            }
        }
        wasSending = state.sending
    }

    // Re-read prefs changed on other screens (Settings, Models) each time
    // this screen is shown; the ViewModel otherwise holds init-time values.
    LaunchedEffect(Unit) { viewModel.refreshPrefs() }

    // Wake state: the floating Zzz top-right of the composer
    // capsule, the model pill breathing slowly, the rising-z
    // field and the hint "Shake it to Wake it". Shake (or a tap
    // on the Zzz / hint / arrow) reloads the model; once loaded,
    // everything returns to place.
    //
    // WHEN it shows (user, 2026-12-13): only when the user had a
    // model loaded and inactivity unloaded it — the idle timer
    // sets state.idleUnloadedWake in this process when it really
    // fires. A fresh install / fresh start and merely closing
    // and reopening the app show the default capsule, no Zzz:
    // background return alone never arms it.
    val lifecycleOwner = LocalLifecycleOwner.current
    var wasBackgrounded by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> wasBackgrounded = true
                Lifecycle.Event.ON_RESUME -> if (wasBackgrounded) {
                    wasBackgrounded = false
                    // Re-read status/prefs after a return (the idle
                    // unload may have happened while away), but
                    // returning by itself never shows the Zzz.
                    viewModel.refreshStatusNow()
                    viewModel.refreshPrefs()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val previousModel = state.models.firstOrNull { it.path == state.previousModelPath }
    val wakeActive = state.idleUnloadedWake && previousModel != null &&
        state.status?.loadedModel == null
    // The big Zzz hangs ~1 s after the wake shock, then pours
    // down while the model loads (user, 2026-12-13). If the load
    // finishes first, wakeActive drops and would cut the fall
    // mid-air — so the overlay lingers until the fall is done.
    // A failed load (wakeActive back, not loading) ends the
    // linger at once and the Zzz returns to its perch.
    var zzzFallLinger by remember { mutableStateOf(false) }
    LaunchedEffect(wakeActive, state.loadingModel) {
        when {
            wakeActive && state.loadingModel -> zzzFallLinger = true
            wakeActive && !state.loadingModel -> zzzFallLinger = false
            !wakeActive && zzzFallLinger -> {
                delay(2300)
                zzzFallLinger = false
            }
        }
    }
    // PIPO wake one-shot: shake (or any wake tap) startles the
    // character awake at the same moment the Zzz pour down.
    var pipoWakeKey by remember { mutableLongStateOf(0L) }
    var pipoWakeExpiredKey by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pipoWakeKey) {
        if (pipoWakeKey > 0L) {
            delay(
                com.vibelocal.app.core.PipoAnimation.WAKE
                    .oneShotDurationMs,
            )
            pipoWakeExpiredKey = pipoWakeKey
        }
    }
    val wakeWithPipo: () -> Unit = {
        if (wakeActive && !state.loadingModel) pipoWakeKey++
        viewModel.wakePreviousModel()
    }
    rememberShakeToWake(
        enabled = wakeActive && !state.loadingModel,
        onShake = wakeWithPipo,
    )
    // Model-marker one-shot expiry: play once, then the
    // app-driven state (idle/thinking/...) resumes.
    var pipoMarkerExpiredKey by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.pipoAnimationKey) {
        val animation = state.pipoAnimation
        if (animation != null && state.pipoAnimationKey > 0L) {
            delay(animation.oneShotDurationMs)
            pipoMarkerExpiredKey = state.pipoAnimationKey
        }
    }
    // Idle rotation ticks every 20 s and is mostly REST
    // stillness (see PIPO_IDLE_VARIANTS), so resting PIPO
    // sits quietly with an occasional tiny movement.
    var pipoIdleTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.agentMode) {
        while (state.agentMode) {
            delay(20_000)
            pipoIdleTick++
        }
    }

    // A .gguf dropped into the models folder while the app runs only
    // shows up when the list is re-read — the picker sheet used to open
    // on the stale init-time list.
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(pickerSheet) {
        if (pickerSheet) {
            // Opening the picker leaves chat mode like opening
            // the drawer does: composer focus and keyboard go
            // away (draft preserved), and dismissing the picker
            // does not bring them back.
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            viewModel.refreshModels()
            viewModel.refreshModelMakers()
        }
    }

    // Temperature warning (fire disc): shown at >= 40 °C, cleared
    // below 39 °C (hysteresis, so it does not flicker at the
    // threshold). Heat warns only — it never unloads or blocks
    // the model (user, 2026-12-14).
    var tempWarnVisible by remember { mutableStateOf(false) }
    LaunchedEffect(thermal.effectiveCelsius) {
        val temp = thermal.effectiveCelsius
        tempWarnVisible = when {
            temp == null -> false
            temp >= TEMP_WARN_CELSIUS -> true
            temp < TEMP_WARN_CLEAR_CELSIUS -> false
            else -> tempWarnVisible
        }
    }
    val showTempWarning = state.tempWarningEnabled && tempWarnVisible
    var tempDialog by remember { mutableStateOf(false) }
    var ramExpanded by remember { mutableStateOf(false) }

    // Reply: the message being replied to, shown as a chip inside the
    // composer and prepended to the next send as a `> quote` block (the
    // same quoted-block pattern text-file attachments use). The engine
    // payload has no reply-reference field, so the quote rides in the
    // message text the model sees; the reference is also stored on the
    // sent message so its bubble can render the header + quote card.
    var replyTarget by rememberSaveable(stateSaver = replyReferenceSaver) {
        mutableStateOf<ReplyReference?>(null)
    }
    val composerFocus = remember { FocusRequester() }
    LaunchedEffect(replyTarget) {
        if (replyTarget != null) composerFocus.requestFocus()
    }

    // Voice input (mic): the Android system speech recogniser —
    // real transcription, its result lands in the composer. The
    // local whisper.cpp engine is not wired yet (see the Voice
    // page), so the mic does not pretend a local model is
    // listening. The recogniser runs in-app (SpeechRecognizer +
    // RecognitionListener, not the system activity) so the capsule's voice
    // section can show a waveform driven by the REAL microphone level
    // (onRmsChanged): silence is flat, speech moves the bars —
    // never a fake looping animation. That path needs the
    // RECORD_AUDIO runtime permission (the system activity did
    // not); denial is an honest toast and nothing starts.
    var voiceListening by remember { mutableStateOf(false) }
    var voiceLevels by remember { mutableStateOf<List<Float>>(emptyList()) }
    var voicePartial by remember { mutableStateOf("") }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    // Omni voice route (user, 2026-12-23): when the loaded
    // model hears audio itself (GGUF-probed), the mic records
    // raw PCM and the model transcribes it — no external
    // recogniser. Fallback to the system recogniser only when
    // the model route fails and online recognition is allowed.
    var modelVoiceActive by remember { mutableStateOf(false) }
    val modelRecorder = remember {
        object {
            var record: AudioRecord? = null
            var thread: Thread? = null
            @Volatile var recording = false
            val pcm = java.io.ByteArrayOutputStream()
        }
    }
    // Latest real microphone level, written by onRmsChanged
    // whenever the recogniser happens to report. The waveform
    // samples it on a steady clock (below) instead of
    // appending a bar per callback — callbacks arrive
    // irregularly, so the bars used to advance in bursts and
    // freeze between reports (user, 2026-12-14). Bar height
    // is this level only; time moves the bars, never their
    // height.
    val voiceLevelHolder = remember {
        object {
            var level = 0f
            var lastRmsMs = 0L
        }
    }
    LaunchedEffect(voiceListening) {
        if (!voiceListening) return@LaunchedEffect
        while (true) {
            delay(90)
            // No fresh report: the level falls toward flat
            // silence instead of freezing at the last height.
            if (SystemClock.uptimeMillis() - voiceLevelHolder.lastRmsMs > 180) {
                voiceLevelHolder.level *= 0.7f
            }
            voiceLevels = (voiceLevels + voiceLevelHolder.level).takeLast(36)
        }
    }

    fun finishVoiceInput() {
        voiceListening = false
        voiceLevels = emptyList()
        voicePartial = ""
        recognizer?.destroy()
        recognizer = null
    }

    fun beginListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Toast.makeText(
                context,
                R.string.chat_voice_input_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }
            .getOrNull()
        if (rec == null) {
            Toast.makeText(
                context,
                R.string.chat_voice_input_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        recognizer = rec
        // Full-width flat row from the first frame; the steady
        // clock then shifts real levels in from the right.
        voiceLevels = List(36) { 0f }
        voicePartial = ""
        voiceLevelHolder.level = 0f
        voiceLevelHolder.lastRmsMs = 0L
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                // Real level, honestly mapped (rmsToLevel clamps
                // the platform's unguaranteed dB range) with
                // attack/release smoothing only. Stored, not
                // appended: the steady sampling clock above
                // decides when a bar advances.
                val level = rmsToLevel(rmsdB)
                voiceLevelHolder.level =
                    maxOf(level, voiceLevelHolder.level * 0.82f)
                voiceLevelHolder.lastRmsMs = SystemClock.uptimeMillis()
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                finishVoiceInput()
                when (error) {
                    // Heard nothing / timed out / user cancelled:
                    // close quietly, like the system activity did.
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_CLIENT -> Unit
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        Toast.makeText(
                            context,
                            R.string.chat_voice_permission,
                            Toast.LENGTH_SHORT,
                        ).show()
                    else -> Toast.makeText(
                        context,
                        R.string.chat_voice_input_unavailable,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            override fun onResults(results: Bundle?) {
                val heard = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                finishVoiceInput()
                if (heard.isNotEmpty()) {
                    // Into the same chat box, appended to any
                    // existing draft, cursor at the end (the
                    // composer syncs external text that way) —
                    // NOT auto-sent: the user reviews/edits and
                    // taps send themselves.
                    viewModel.onComposerDraftChange(
                        if (state.composerDraft.isBlank()) heard
                        else "${state.composerDraft} $heard",
                    )
                    runCatching { composerFocus.requestFocus() }
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                voicePartial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        voiceListening = true
        runCatching { rec.startListening(intent) }.onFailure {
            finishVoiceInput()
            Toast.makeText(
                context,
                R.string.chat_voice_input_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun beginModelRecording() {
        val sampleRate = 16000
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, sampleRate * 2),
            )
        }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            if (state.onlineSpeechRecognition) {
                beginListening()
            } else {
                Toast.makeText(
                    context,
                    R.string.chat_voice_input_unavailable,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            return
        }
        modelRecorder.record = record
        modelRecorder.pcm.reset()
        modelRecorder.recording = true
        modelVoiceActive = true
        voiceListening = true
        voiceLevels = List(36) { 0f }
        voicePartial = context.getString(R.string.chat_voice_model_listening)
        voiceLevelHolder.level = 0f
        voiceLevelHolder.lastRmsMs = 0L
        record.startRecording()
        modelRecorder.thread = Thread {
            val buffer = ShortArray(1024)
            while (modelRecorder.recording) {
                val read = record.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                var peak = 0
                synchronized(modelRecorder.pcm) {
                    for (i in 0 until read) {
                        val v = buffer[i].toInt()
                        if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
                        modelRecorder.pcm.write(v and 0xff)
                        modelRecorder.pcm.write((v shr 8) and 0xff)
                    }
                }
                // Real level from the recorded samples.
                voiceLevelHolder.level = (peak / 32768f).coerceIn(0f, 1f)
                voiceLevelHolder.lastRmsMs = SystemClock.uptimeMillis()
            }
        }.apply { start() }
    }

    fun stopModelRecording(sendToModel: Boolean) {
        modelRecorder.recording = false
        runCatching { modelRecorder.record?.stop() }
        modelRecorder.thread?.join(500)
        modelRecorder.record?.release()
        modelRecorder.record = null
        modelRecorder.thread = null
        modelVoiceActive = false
        val pcmBytes = synchronized(modelRecorder.pcm) { modelRecorder.pcm.toByteArray() }
        finishVoiceInput()
        if (!sendToModel || pcmBytes.isEmpty()) return
        // WAV wrapper around the PCM16 mono 16 kHz samples.
        val wav = java.io.ByteArrayOutputStream()
        fun writeIntLE(v: Int) {
            wav.write(v and 0xff); wav.write((v shr 8) and 0xff)
            wav.write((v shr 16) and 0xff); wav.write((v shr 24) and 0xff)
        }
        fun writeShortLE(v: Int) {
            wav.write(v and 0xff); wav.write((v shr 8) and 0xff)
        }
        wav.write("RIFF".toByteArray()); writeIntLE(36 + pcmBytes.size)
        wav.write("WAVE".toByteArray()); wav.write("fmt ".toByteArray())
        writeIntLE(16); writeShortLE(1); writeShortLE(1)
        writeIntLE(16000); writeIntLE(32000); writeShortLE(2); writeShortLE(16)
        wav.write("data".toByteArray()); writeIntLE(pcmBytes.size)
        wav.write(pcmBytes)
        val base64 = Base64.encodeToString(wav.toByteArray(), Base64.NO_WRAP)
        viewModel.transcribeWithModel(base64) { heard ->
            if (!heard.isNullOrBlank()) {
                viewModel.onComposerDraftChange(
                    if (state.composerDraft.isBlank()) heard
                    else "${state.composerDraft} $heard",
                )
                runCatching { composerFocus.requestFocus() }
            } else if (state.onlineSpeechRecognition) {
                // Honest fallback: the model could not transcribe,
                // so the system recogniser takes this one.
                Toast.makeText(
                    context,
                    R.string.chat_voice_input_unavailable,
                    Toast.LENGTH_SHORT,
                ).show()
                beginListening()
            } else {
                Toast.makeText(
                    context,
                    R.string.chat_voice_input_unavailable,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val voicePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (state.status?.hasAudio == true) {
                beginModelRecording()
            } else {
                beginListening()
            }
        } else {
            Toast.makeText(
                context,
                R.string.chat_voice_permission,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Reply-ready notification (user, 2026-12-21): asked once,
    // on the first send, so leaving the app mid-reply can still
    // notify. No toast either way — the system dialog already
    // said what it was for, and a refusal is never nagged.
    val replyNotificationPermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { }

    fun startVoiceInput() {
        if (voiceListening) return
        // Online recognition OFF (Settings -> Voice): local
        // models only, and NO silent fallback to the system /
        // Google recogniser — privacy first. Until the local
        // whisper engine lands, the mic says so honestly
        // (different words for no model selected vs a model
        // waiting for its engine) and nothing starts, not even
        // the permission ask. The waveform-in-capsule flow is
        // identical when recognition does run.
        // The loaded model hears audio itself: record for it
        // directly, even with online recognition off — nothing
        // leaves the phone.
        if (state.status?.hasAudio == true) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                beginModelRecording()
            } else {
                voicePermission.launch(android.Manifest.permission.RECORD_AUDIO)
            }
            return
        }
        if (!state.onlineSpeechRecognition) {
            Toast.makeText(
                context,
                if (state.activeSttModelPath == null) {
                    R.string.chat_voice_local_only_no_model
                } else {
                    R.string.chat_voice_local_only_engine_pending
                },
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            beginListening()
        } else {
            voicePermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    // Stop = finish speaking, keep the transcript (the recogniser
    // delivers final results, then the section closes). Cancel =
    // discard everything and close now.
    fun stopVoiceInput() {
        if (modelVoiceActive) {
            stopModelRecording(sendToModel = true)
        } else {
            runCatching { recognizer?.stopListening() }
        }
    }
    fun cancelVoiceInput() {
        if (modelVoiceActive) {
            stopModelRecording(sendToModel = false)
        } else {
            runCatching { recognizer?.cancel() }
            finishVoiceInput()
        }
    }

    DisposableEffect(Unit) {
        onDispose { recognizer?.destroy() }
    }

    // One picker per selectable image limit (Settings →
    // Attachments: 5/10/20/unlimited); a launcher's contract is
    // fixed at registration, so the limit picks the launcher.
    // Unlimited uses 100 per pick (the system picker's own
    // ceiling) — picking again adds more, the ViewModel cap
    // is what actually enforces the limit.
    val photoPicker5 = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachImages(uris, onError = { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            })
        }
    }
    val photoPicker10 = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachImages(uris, onError = { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            })
        }
    }
    val photoPicker20 = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachImages(uris, onError = { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            })
        }
    }
    val photoPickerUnlimited = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachImages(uris, onError = { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            })
        }
    }
    val photoPicker = when (state.attachmentImageLimit) {
        10 -> photoPicker10
        20 -> photoPicker20
        0 -> photoPickerUnlimited
        else -> photoPicker5
    }

    // Attachment panel (Camera / Photos / Videos / Files): the + button
    // opens the panel first, never a picker directly.
    var attachMenu by remember { mutableStateOf(false) }
    // More (⋯) menu: the chat-level actions sheet.
    var moreMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Export to a .md file: the system file saver. The Markdown is
    // produced first (suspend), held here, then written when the user
    // picks a location — the launcher callback only has the Uri.
    var pendingExportMarkdown by remember { mutableStateOf<String?>(null) }
    val exportFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val md = pendingExportMarkdown ?: return@rememberLauncherForActivityResult
        pendingExportMarkdown = null
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(md.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("no output stream")
        }.isSuccess
        Toast.makeText(
            context,
            if (ok) R.string.chat_export_saved else R.string.chat_export_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachVideos(uris)
    }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // Images attach as images, videos as videos; every other
        // file goes to the local text extractor
        // (txt/md/csv/html/pdf/Office/...), which refuses
        // unsupported or text-less files honestly via toast
        // instead of silently dropping them. Mime can be missing
        // or octet-stream from some providers, so the extension
        // gets a vote too.
        val images = ArrayList<Uri>()
        val videos = ArrayList<Uri>()
        val files = ArrayList<Uri>()
        val imageExts = setOf(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic",
            "heif", "avif",
        )
        val videoExts = setOf("mp4", "mkv", "webm", "mov", "3gp", "avi")
        for (uri in uris) {
            val type = runCatching {
                context.contentResolver.getType(uri)
            }.getOrNull().orEmpty()
            val ext = uri.lastPathSegment.orEmpty()
                .substringAfterLast('.', "").lowercase()
            when {
                type.startsWith("image/") ||
                    (type.isEmpty() && ext in imageExts) -> images += uri
                type.startsWith("video/") ||
                    (type.isEmpty() && ext in videoExts) -> videos += uri
                else -> files += uri
            }
        }
        if (images.isNotEmpty()) {
            viewModel.attachImages(images, onError = { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            })
        }
        if (videos.isNotEmpty()) viewModel.attachVideos(videos)
        if (files.isNotEmpty()) {
            viewModel.attachFiles(files) { resId ->
                Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
            }
        }
    }
    // Camera: a content URI for a fresh cache file, handed to the
    // camera app. The photo is attached like a gallery image on
    // success; the temp file is deleted after attaching.
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraCapture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = cameraUri
        if (success && uri != null) {
            viewModel.attachImages(listOf(uri)) {
                deleteCameraTemp(context, uri)
            }
        } else if (uri != null) {
            deleteCameraTemp(context, uri)
        }
        cameraUri = null
    }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCamera(context, onUri = { cameraUri = it }, cameraCapture)
        } else {
            Toast.makeText(
                context,
                R.string.chat_camera_permission,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Chat font size (Settings → Customization): the body size in sp;
    // everything in the chat scales by the same factor, so the
    // hierarchy keeps its proportions.
    val fontScale = state.chatFontSizeSp / ChatFontSize.MEDIUM.bodySp

    val listState = rememberLazyListState()
    // Stable reader over the same scroll signal the follow
    // collector and the glass backdrop already use, provided
    // below as LocalChatListScrolling: the lava/metal clocks
    // poll it on their own tick and drop to ~10 fps while the
    // list scrolls. Stable identity, so providing it never
    // recomposes the consumers; polling it subscribes to
    // nothing — no new collector, nothing per frame.
    val chatListScrolling = remember(listState) {
        { listState.isScrollInProgress }
    }
    // Live-bubble follow (user, 2026-12-14): while the model
    // thinks / answers, the growing bubble stays pinned to the
    // bottom so the newest lines are readable with no manual
    // scrolling — but only while the user is at (or near) the
    // bottom. Scrolling up to read earlier thinking or history
    // disengages the follow until they scroll back down. The
    // old check ("last visible index is the live item") could
    // not tell those apart once the bubble grew taller than
    // the screen: the item stays "visible" while its bottom
    // is far below the fold. Distance-to-bottom can.
    val followThresholdPx = with(LocalDensity.current) { 96.dp.roundToPx() }
    var followLiveBubble by remember { mutableStateOf(true) }
    val chatReducedMotion = rememberReducedMotion()
    // Scroll-to-bottom disc (user, 2026-12-14): appears only
    // when the user has scrolled far up from the newest
    // message — a small scroll to re-read the last bubble
    // does not summon it. Updated by the follow collector
    // below from the same distance-to-bottom reading.
    var showScrollToBottom by remember { mutableStateOf(false) }
    // Plain holder: the follow collector reads it, the session
    // effect writes it. Keeps the disc from flashing while a
    // freshly opened chat is still travelling to its bottom.
    val scrollButtonReady = remember {
        object { var value = false }
    }
    val wasScrolling = remember {
        object { var value = false }
    }
    val scrollToBottomThresholdPx =
        with(LocalDensity.current) { 560.dp.roundToPx() }
    // Reply jump halo (user, 2026-12-14): tapping a reply's
    // quote/header scrolls to the original and rings it with
    // a theme-colour halo for a couple of seconds. The key
    // re-triggers the pulse on a repeat tap of the same reply.
    var highlightedIndex by remember { mutableStateOf<Int?>(null) }
    var highlightKey by remember { mutableIntStateOf(0) }
    // The in-flight reply jump: cancelled when the chat changes
    // so it cannot scroll/halo a message in the next chat.
    val jumpJob = remember { object { var value: Job? = null } }
    LaunchedEffect(highlightKey) {
        if (highlightKey > 0) {
            delay(2600)
            highlightedIndex = null
        }
    }
    // Hoisted so the follow loop below can pin the list while
    // the skeleton lines slide aside and the thinking steps
    // expand the bubble (620 ms of growth with no new tokens).
    var thinkingExpanded by remember(state.sending) {
        mutableStateOf(false)
    }

    fun distanceToBottomPx(): Int? {
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return null
        if (last.index != info.totalItemsCount - 1) return null
        return (last.offset + last.size + info.afterContentPadding -
            info.viewportEndOffset).coerceAtLeast(0)
    }

    LaunchedEffect(listState) {
        // Only the three decisions below are consumed, so the
        // flow carries those booleans — not the raw distance /
        // last-visible index, which change on every scroll
        // frame and used to run this collector (and its state
        // writes) at panel rate on the efficiency cores while
        // the user scrolled a busy chat during generation.
        // distinctUntilChanged then drops the repeats: the
        // collector runs on scroll start/settle and on the
        // two threshold crossings, nothing else.
        snapshotFlow {
            val distance = distanceToBottomPx()
            val info = listState.layoutInfo
            val lastVisibleIndex =
                info.visibleItemsInfo.lastOrNull()?.index
            // Far from the bottom means the threshold really is
            // exceeded: the measured distance when the last item
            // is composed, or — when it is not — at least ~15
            // whole bubbles below the fold (each is 36 dp+ of
            // bubble and gap, so 15 of them clear 560 dp). A
            // small scroll-up that merely pushes the last bubble
            // out of composition must not summon the disc.
            val itemsBelow = if (lastVisibleIndex == null) {
                0
            } else {
                info.totalItemsCount - 1 - lastVisibleIndex
            }
            Triple(
                listState.isScrollInProgress,
                distance != null && distance <= followThresholdPx,
                info.visibleItemsInfo.isNotEmpty() &&
                    ((distance != null &&
                        distance > scrollToBottomThresholdPx) ||
                        itemsBelow >= 15),
            )
        }.distinctUntilChanged()
            .collect { (scrolling, atBottom, farFromBottom) ->
                // Scroll just settled: one final backdrop record so
                // the glass slices land on the exact resting bubbles,
                // not the ~20 fps sample from a frame or two earlier.
                if (wasScrolling.value && !scrolling) {
                    glassContentChangedAtMs = SystemClock.elapsedRealtime()
                }
                wasScrolling.value = scrolling
                viewModel.setChatScrolling(scrolling)
                if (scrollButtonReady.value) {
                    showScrollToBottom = farFromBottom
                }
                when {
                    // At the bottom: follow (re-)engages, however
                    // we got here — user scroll, opening a chat,
                    // or our own pin landing.
                    atBottom -> followLiveBubble = true
                    // The user scrolled away from the bottom:
                    // respect it until they come back. Layout
                    // growth alone (not scrolling) never
                    // disengages — that growth is what we follow.
                    scrolling -> followLiveBubble = false
                }
            }
    }
    // Explicit scroll to the newest message: the scroll-to-
    // bottom disc, and sending a message while scrolled up
    // (user, 2026-12-14 — the follow flag alone lost the pin
    // when the list was still flinging, because the follow
    // effect skips while a scroll is in progress and nothing
    // retried once it settled). This runs its own scroll,
    // which interrupts any fling, and re-engages the follow.
    // A long way up, it jumps near the bottom first and
    // glides the last stretch instead of animating through
    // the whole history.
    fun requestScrollToBottom() {
        followLiveBubble = true
        scope.launch {
            // Let a just-sent message (and the streaming
            // bubble) land in the list before measuring it.
            delay(60)
            val target = listState.layoutInfo.totalItemsCount - 1
            if (target < 0) return@launch
            if (chatReducedMotion) {
                listState.scrollToItem(target, Int.MAX_VALUE)
            } else {
                val firstVisible =
                    listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
                if (firstVisible != null && target - firstVisible > 15) {
                    val viewport = listState.layoutInfo.viewportEndOffset -
                        listState.layoutInfo.viewportStartOffset
                    listState.scrollToItem(target, -viewport / 2)
                }
                val distance = distanceToBottomPx()
                if (distance != null && distance > 0) {
                    listState.animateScrollBy(
                        distance.toFloat(),
                        tween(380, easing = FastOutSlowInEasing),
                    )
                } else if (distance == null) {
                    listState.animateScrollToItem(target)
                    listState.scrollToItem(target, Int.MAX_VALUE)
                }
            }
            followLiveBubble = true
        }
    }

    // Tap a reply's quote/header: scroll to the quoted
    // original and halo it in the theme colour (user,
    // 2026-12-14). The original sits below the floating top
    // bar, not under its glass. An original that was deleted
    // says so instead of jumping somewhere wrong.
    val replyJumpTopOffsetPx =
        with(LocalDensity.current) { 84.dp.roundToPx() }
    fun jumpToReply(replyIndex: Int, ref: ReplyReference) {
        val target = resolveReplyTargetIndex(
            state.messages,
            replyIndex,
            ref,
        )
        if (target == null) {
            Toast.makeText(
                context,
                R.string.chat_replied_gone,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        followLiveBubble = false
        jumpJob.value?.cancel()
        jumpJob.value = scope.launch {
            if (chatReducedMotion) {
                listState.scrollToItem(target, -replyJumpTopOffsetPx)
            } else {
                val firstVisible =
                    listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
                if (firstVisible != null && firstVisible - target > 15) {
                    // Land a few messages below the original
                    // and glide up the last stretch.
                    listState.scrollToItem(
                        minOf(target + 4, state.messages.lastIndex),
                    )
                }
                listState.animateScrollToItem(
                    target,
                    -replyJumpTopOffsetPx,
                )
            }
            // Halo only once the original is actually on
            // screen — a user scroll that interrupted the
            // jump does not leave a pulse running off-screen.
            val visible = listState.layoutInfo.visibleItemsInfo
                .any { it.index == target }
            if (visible) {
                highlightedIndex = target
                highlightKey++
            }
        }
    }

    // Opening a chat lands at its newest message (bottom), not the
    // top of its history.
    var lastSessionId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.currentSessionId) {
        // Editing/reply state belongs to one chat: carrying it
        // into another hid the composer there (no editor exists
        // for that index) or quoted a message from the old chat.
        // First composition (incl. saveable restore) is exempt.
        if (lastSessionId != null &&
            lastSessionId != state.currentSessionId
        ) {
            editingIndex = null
            editingText = ""
            replyTarget = null
            jumpJob.value?.cancel()
            highlightedIndex = null
            showScrollToBottom = false
        }
        lastSessionId = state.currentSessionId
        followLiveBubble = true
        scrollButtonReady.value = false
        try {
            if (state.messages.isNotEmpty()) {
                listState.scrollToItem(state.messages.lastIndex, Int.MAX_VALUE)
            }
        } finally {
            scrollButtonReady.value = true
        }
    }
    var lastMessageCount by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.messages.size) {
        val editing = editingIndex
        if (editing != null && editing !in state.messages.indices) {
            editingIndex = null
            editingText = ""
        }
        // The halo is index-keyed: a deletion above it would
        // slide the glow onto the next bubble, so it ends with
        // any shrink of the list.
        if (lastMessageCount >= 0 &&
            state.messages.size < lastMessageCount
        ) {
            highlightedIndex = null
        }
        lastMessageCount = state.messages.size
    }
    LaunchedEffect(state.messages.size, state.sending) {
        if (state.messages.isNotEmpty() && followLiveBubble &&
            !listState.isScrollInProgress
        ) {
            // Follow new messages (and the Thinking indicator)
            // only while pinned near the bottom; scrolling up
            // to read history must not yank the user down.
            // A finished reply keeps the bottom pinned (it
            // replaces the live bubble at the same height);
            // scrolling to its top would lose the last lines.
            val target = state.messages.lastIndex + if (state.sending) 1 else 0
            if (state.sending) {
                listState.animateScrollToItem(target)
            } else {
                listState.scrollToItem(target, Int.MAX_VALUE)
            }
        }
    }

    // Thinking length only drives the follow when the steps are
    // actually revealed; under the fixed-height skeleton it
    // requested a list layout pass 10x/s for no visible growth,
    // competing with inference on its masked cores.
    // Collected here, not read in composition: a publish must
    // never recompose the whole screen (see StreamingReplyState).
    LaunchedEffect(
        state.sending, thinkingExpanded, state.messages.size,
        state.currentSessionId,
    ) {
        if (!state.sending) return@LaunchedEffect
        var lastLengths = -1 to -1
        viewModel.streamingBySession
            .map { it[state.currentSessionId] ?: StreamingReplyState() }
            .distinctUntilChanged()
            .collect { reply ->
            val lengths = reply.text.length to
                if (thinkingExpanded) reply.thinking.length else 0
            if (lengths == lastLengths) return@collect
            lastLengths = lengths
            // Follow the live bubble as it grows — visible answer
            // AND revealed thinking (user, 2026-12-14: the thinking
            // text grew past the composer and needed manual
            // scrolling; only the answer length used to trigger
            // this). Same pin rule as new messages, and never
            // fight a scroll the user is making right now: the
            // next token re-checks once they settle, and if they
            // settled away from the bottom the follow is off.
            if (state.messages.isNotEmpty() &&
                followLiveBubble && !listState.isScrollInProgress
            ) {
                listState.scrollToItem(
                    state.messages.lastIndex + 1, Int.MAX_VALUE,
                )
            }
        }
    }

    // Revealing / hiding the thinking steps grows / shrinks
    // the bubble over the 620 ms slide with no token arriving
    // to trigger the follow above, so pin the bottom through
    // the animation itself. Pro mode toggling collapses the
    // steps the same way. Only on an actual change, only
    // while pinned, and a user scroll away breaks it.
    var lastThinkingShape by remember(state.sending) {
        mutableStateOf(thinkingExpanded to state.proMode)
    }
    LaunchedEffect(thinkingExpanded, state.proMode) {
        val shape = thinkingExpanded to state.proMode
        if (shape == lastThinkingShape) return@LaunchedEffect
        lastThinkingShape = shape
        if (!state.sending || state.messages.isEmpty()) return@LaunchedEffect
        repeat(44) {
            if (!followLiveBubble) return@LaunchedEffect
            if (!listState.isScrollInProgress) {
                listState.scrollToItem(
                    state.messages.lastIndex + 1,
                    Int.MAX_VALUE,
                )
            }
            delay(16)
        }
    }

    // Editing a message (user, 2026-12-14): the editor replaces
    // the bubble in place, but nothing scrolled it into view —
    // near the bottom it sat under the floating composer and
    // the keyboard, and Save/Cancel were unreachable without a
    // manual scroll. The composer hides while editing (below),
    // the editor takes focus (MessageBubble), and this pins
    // the editing item's bottom to the viewport bottom through
    // the keyboard-opening animation, so the whole editor —
    // field plus Save/Cancel — lands above the keyboard. A
    // manual scroll during the pin is never fought.
    val editTopReservePx = with(LocalDensity.current) {
        (if (state.agentMode) {
            state.pipoSize.sizeDp + 42.dp
        } else {
            66.dp
        }).roundToPx()
    }
    LaunchedEffect(editingIndex, editTopReservePx) {
        val index = editingIndex ?: return@LaunchedEffect
        repeat(44) {
            if (editingIndex != index) return@LaunchedEffect
            if (!listState.isScrollInProgress) {
                // Bottom-pinning alone pushed a tall editor's
                // top under the floating top controls (user,
                // 2026-12-29): the editor must clear the top
                // bar AND sit above the keyboard. Prefer the
                // top clearance; only when the editor is
                // shorter than the space between them does the
                // bottom pin win.
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo
                    .firstOrNull { it.index == index }
                if (item == null) {
                    listState.scrollToItem(index, -editTopReservePx)
                } else {
                    val viewportBottom = info.viewportEndOffset -
                        info.afterContentPadding
                    val topGap = item.offset - editTopReservePx
                    val bottomGap = viewportBottom -
                        (item.offset + item.size)
                    val delta = when {
                        topGap < 0 -> topGap
                        bottomGap < 0 && item.size <=
                            viewportBottom - editTopReservePx ->
                            -bottomGap
                        else -> 0
                    }
                    if (delta != 0) listState.scrollBy(delta.toFloat())
                }
            }
            delay(16)
        }
    }

    val glassAccent = LocalVibeAccent.current
    val glassDark = LocalVibeDark.current
    val glassSurface = LocalVibeSurfaceEffect.current
    LaunchedEffect(viewModel) {
        viewModel.streamingBySession.collect {
            glassContentChangedAtMs = SystemClock.elapsedRealtime()
        }
    }
    LaunchedEffect(
        state.messages.size,
        state.sending,
        thinkingExpanded,
        state.proMode,
        editingIndex,
        editingText,
        revealKey,
        highlightedIndex,
        glassAccent,
        glassDark,
        glassSurface,
        fontScale,
        messageAreaSize,
        composerOverlayHeightPx,
    ) {
        // Thinking-steps reveal / editor keyboard travel animate
        // the bubble height for ~620 ms with no token arriving:
        // stamp slightly into the future so the record window
        // covers the whole slide, not just its first frame.
        val slideMs = when {
            highlightedIndex != null -> 2_500L
            thinkingExpanded || editingIndex != null ||
                revealKey != null -> 500L
            else -> 0L
        }
        glassContentChangedAtMs =
            SystemClock.elapsedRealtime() + slideMs
    }

    // The chat column sits in a Box so the picker sheet can overlay
    // it: the sheet descends from the top over the top bar, with its
    // halo expanding from the model pill. Chat animation stays
    // live under the drawer and the picker (user, 2026-12-14:
    // optimisation matters, beauty matters more): the drawer
    // leaves a peek of the page visible and the picker leaves
    // the composer visible, and freezing what the user can see
    // (glass, Zzz, metal ring) reads as broken.
    // Background and reduced-motion still sleep every clock
    // inside the consumers.
    CompositionLocalProvider(
        LocalVibeAnimationsVisible provides true,
        // Lava orb + liquid-metal rings tick at ~10 fps while
        // the message list scrolls, full ~30 fps otherwise
        // (user idea, 2026-12-18). Same effects, same speed —
        // only fewer re-draws competing with the scroll.
        LocalChatListScrolling provides chatListScrolling,
        // Glass re-records only while content actually moves
        // (scroll, or the ~20 ms around a streaming publish /
        // content change); a static page — and the gaps between
        // publishes while generating — reuses the last recorded
        // backdrop. The window must cover the first frame after
        // the publish (two vsyncs at 120 Hz) yet stay shorter
        // than the 33 ms animation tick: at 50 ms the lava /
        // metal / skeleton tick between publishes re-recorded
        // the full ~2.4 MP list and every glass slice for a
        // backdrop that had not changed, on the same cores the
        // model decodes on (fresh-chat decode 8.2 tok/s with
        // the UI sharing a performance core, 2026-12-18). If a
        // frame ever lands past the window the slice simply
        // refreshes at the next publish or scroll — refraction
        // lagging one publish is invisible, the effect itself
        // is untouched. Read in the draw phase, so scroll
        // start/stop never recomposes chat.
        LocalGlassContentMoving provides {
            val now = SystemClock.elapsedRealtime()
            // Slices re-record only right after the shared
            // backdrop itself re-recorded (publish records are
            // coalesced below, scroll/slide records throttled):
            // a publish whose backdrop record was coalesced
            // away must not still re-run every slice's
            // blur/shader over the unchanged backdrop — that
            // was frame work on the efficiency cores for an
            // identical picture (lag during a response,
            // 2026-12-28). The glass itself never fades or
            // freezes; only the refraction sample refreshes at
            // the backdrop's cadence, invisible under blur.
            now - lastBackdropRecordMs.value < 20L
        },
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { chatBoxTopLeft = it.positionInWindow() }
            .onSizeChanged { chatBoxSize = it }
            // Tap-elsewhere clears a text selection, wherever
            // the tap lands — another message, the composer,
            // the top bar. Observed in the Initial pass and
            // never consumed, so the tapped control still
            // works; only a message menu on that same tap is
            // suppressed (the coordinator records it and the
            // row/badge click checks). A drag (scroll, swipe,
            // selection handle) moves past touch slop and
            // clears nothing.
            .pointerInput(selectionCoordinator) {
                awaitPointerEventScope {
                    var downPosition: Offset? = null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        when {
                            change.pressed && !change.previousPressed ->
                                downPosition = change.position
                            !change.pressed && change.previousPressed -> {
                                val down = downPosition
                                if (down != null &&
                                    (change.position - down).getDistance() <=
                                    viewConfiguration.touchSlop
                                ) {
                                    selectionCoordinator.clearIfTapOutside(
                                        chatBoxTopLeft + change.position,
                                    )
                                }
                                downPosition = null
                            }
                        }
                    }
                }
            },
    ) {
        // Chat background dressing (user, 2026-12-14), behind
        // everything, pointer-transparent Canvases:
        // - the tiled vector pattern (plain by default, static,
        //   no clock, low opacity under the bubbles);
        // - the rising shapes: a selected shape is always on
        //   behind the whole chat (user, 2026-12-26), as dots /
        //   hearts / logo stars / snowflakes; Off is inactive;
        // - asleep, the shapes become the rising "z" field;
        //   on wake the z's tumble down and, a beat later, the
        //   shapes rise back in from the bottom.
        // They keep animating in the
        // drawer peek / under the picker — visible beauty wins
        // over the saving (user, 2026-12-14).
        val chatBackground = LocalVibeChatBackground.current
        ChatBackgroundPattern(
            settings = chatBackground,
            modifier = Modifier.fillMaxSize(),
        )
        val zFieldVisible = (wakeActive || zzzFallLinger) &&
            (state.messages.isNotEmpty() ||
                chatBackground.particleShape != ParticleShape.NONE)
        // Shapes rise back as soon as the z field leaves: the
        // fall already ran during loading (1 s hang + 1.4 s
        // fall) and zzzFallLinger held the field for it, so an
        // extra return delay only left the background bare for
        // seconds after the model was awake.
        // Shape = Off removes the field entirely, empty home
        // included (user, 2026-12-24): not composed at all, so
        // no clock, no Canvas, no CPU wakeups behind the chat.
        if (chatBackground.particleShape !=
            ParticleShape.NONE
        ) {
            RisingParticles(
                // Selected shape = always on, whole chat.
                active = !zFieldVisible,
                paused = false,
                modifier = Modifier.fillMaxSize(),
                shape = chatBackground.particleShape,
            )
        }
        if (zFieldVisible) {
            WakeZParticles(
                loading = state.loadingModel || zzzFallLinger,
                paused = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // The top bar floats over the message list like the
        // composer capsule (user, 2026-12-13: move the top
        // buttons up a bit and make them like the bottom
        // capsule): 12 dp below the status-bar inset (the
        // Scaffold in MainScreen supplies the inset, so the
        // punch-hole camera keeps its clearance), frosted glass
        // with bubbles blurring/refracting under the discs and
        // pill as they scroll. The list reserves the bar's
        // height in its top content padding, so at rest the
        // first message sits below it. Horizontal margins are
        // per-element, copied from Kimi: top bar inset 16 dp,
        // composer and messages 12 dp.
        // FROSTED effect: no backdrop recording at all — the
        // frosted body carries the surfaces, CPU stays free.
        // Neither the picker sheet nor the drawer gates the
        // glass: the picker descends over the top bar but
        // leaves the composer visible, and the drawer leaves
        // a peek of the page visible — gating on either faded
        // the blur/prism out of what the user can still see
        // (user, 2026-12-14, twice: picker, then drawer peek;
        // beauty over optimisation). Keeping it live is
        // ~free while the page is still — the recorded
        // backdrop is reused as-is and only re-records while
        // content actually moves; the page's drawer
        // translate/scale is corrected for in Glass.kt, so
        // the band stays aligned in the peek.
        val glassEffect = LocalVibeSurfaceEffect.current == SurfaceEffect.GLASS
        // Glass is the material, not a scroll state (user,
        // 2026-12-14): gating the top discs/pill on
        // canScrollBackward and the capsule on canScrollForward
        // left the pill and capsule plain solid in the drawer
        // peek (at the chat bottom the capsule gate is false)
        // while the menu disc stayed glassy. Every floating
        // surface keeps its backdrop whenever Glass is on;
        // the static-reuse path in Glass.kt keeps a still
        // page ~free.
        val glassBackdropActive = glassEffect &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        // IME padding, frozen while the drawer is open: tapping
        // Search chats in the drawer raises the keyboard for the
        // DRAWER's field, and the composer capsule in the peek
        // must not suddenly rise (and widen) with it — that
        // keyboard is not the composer's (user, 2026-12-15).
        // The freeze caps the padding at whatever it was when
        // the drawer opened, so a composer keyboard dismissing
        // as the drawer opens still lowers the capsule smoothly,
        // and once it reaches zero the cap resets to zero.
        val imeFreeze = remember { ImeFreeze() }
        Column(
            modifier = Modifier.fillMaxSize()
                .chatImePadding(WindowInsets.ime, drawerOpen, imeFreeze),
        ) {
            // Home top bar, copied from the Kimi reference: hamburger
            // disc, then a COMPACT model pill left-aligned next to it
            // (12 dp gap — Kimi measures disc right x133 px to pill
            // left x161 px = 12.5 dp), empty space, then the right
            // disc. Side inset 16 dp: Kimi's disc starts at
            // x35 px = 15.7 dp. The pill
            // shows short name dark + size grey ("LFM3 1.7B", like
            // Kimi's "Kimi K3.1 Pro"), or "Select Model", and opens
            // the model picker sheet — which also holds the model
            // status and load/unload. The right disc keeps our ⋯
            // (Chat options); Kimi's is a speaker — swapping it is
            // the user's decision, flagged, not done silently. The
            // session title no longer sits here: the session is
            // named in the drawer history and renamed from the
            // Chats long-press menu.
            // Temporary chat: no banner box (user, 2026-12-12). The
            // mode is marked under the centre greeting on the empty
            // home instead (see HomeGreeting).

            // Assistant row ("Assistant: … / Clear") removed for now
            // (user, 2026-12-13). Assistant functionality stays in
            // Settings / My Assistant; strings chat_pal_active /
            // chat_pal_clear kept for an easy restore.

            // No model card, no model bar, no status line in this column:
            // the reference layout keeps the empty state clean and centred,
            // so model controls and status live in the model picker sheet
            // (opened from the pill above), and no-models guidance is
            // reached from there via Manage models.
            if (state.loadError != null) {
                Text(
                    text = state.loadError!!,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(
                        start = 12.dp, end = 12.dp, top = if (state.agentMode) state.pipoSize.sizeDp + 42.dp else 66.dp, bottom = 6.dp,
                    ),
                )
            }

            // Message area runs to the bottom edge; the composer
            // floats over it (below), so bubbles pass under the
            // glass capsule and the list's bottom fade lands at
            // the phone's bottom edge — no fade band above the
            // composer any more (user, 2026-12-13).
            val chatDensity = LocalDensity.current
            // Measured capsule height + its 22 dp bottom inset
            // (raised a bit off the bottom edge, user 2026-12-13).
            // While a message is being edited the composer hides
            // (below) so it cannot cover the editor or its
            // Save/Cancel row; its reserved height goes with it,
            // letting the editor sit right above the keyboard.
            val composerReservedHeight = if (editingIndex != null) {
                0.dp
            } else if (composerOverlayHeightPx > 0) {
                with(chatDensity) { composerOverlayHeightPx.toDp() } + 22.dp
            } else {
                102.dp
            }
            val replyGateReservedHeight = if (state.replyGate) {
                with(chatDensity) { replyGateHeightPx.toDp() } + 8.dp
            } else {
                0.dp
            }
            // The web review card floats above the composer;
            // reserve its measured height so it never covers
            // the streaming bubble or its inline Allow/Deny.
            val webApprovalReservedHeight =
                if (state.pendingConfirmation?.kind ==
                    ToolConfirmationGate.Kind.WEB
                ) {
                    if (webApprovalCardHeightPx > 0) {
                        with(chatDensity) {
                            webApprovalCardHeightPx.toDp()
                        } + 8.dp
                    } else {
                        72.dp
                    }
                } else {
                    0.dp
                }
            // Picker/drawer open keeps the capsule glass (see
            // glassBackdropActive above).
            val backdropActive = glassBackdropActive
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned {
                        messageAreaCoords = it
                    }
                    .onSizeChanged { messageAreaSize = it },
            ) {
            val quickRowOrder = state.quickRowOrder
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    // Own layer: scroll/streaming invalidation
                    // re-records only the list, not the page
                    // layer around it (background pattern and
                    // particles, top bar, composer). The page
                    // sits in the drawer's graphicsLayer, so
                    // without this every scroll frame and every
                    // animation tick anywhere re-recorded the
                    // full chat on the efficiency cores during
                    // generation — the scroll work the previous
                    // rounds cut was composition, this is the
                    // draw recording underneath it.
                    .graphicsLayer { }
                    .drawWithContent {
                        // The list itself draws every frame at
                        // full rate. The shared Glass backdrop is
                        // a second recording of the same content,
                        // refreshed only around a publish/content
                        // change and at ~20 fps while scrolling
                        // (see lastBackdropRecordMs) — glass
                        // surfaces sample it. At ~40 fps the
                        // second full-list recording every 25 ms
                        // was itself a scroll-frame cost on the
                        // efficiency cores; the refraction still
                        // follows, and the settle record below
                        // lands it exact. Frosted: no backdrop
                        // recording at all.
                        val now = SystemClock.elapsedRealtime()
                        // Publish-triggered records coalesce to
                        // ~5 fps while a reply streams: recording
                        // the full ~2.4 MP list plus every glass
                        // slice's blur/shader on every 100 ms
                        // publish was itself a frame cost on the
                        // efficiency cores beside inference (lag
                        // during a response, 2026-12-28). The
                        // bubble text still publishes at ~10 fps
                        // and the glass stays live; only the
                        // refraction sample refreshes every
                        // second publish, invisible under blur.
                        // Scroll and slide windows keep ~20 fps
                        // so moving content refracts smoothly,
                        // and a content change that lands after
                        // the coalesce window records at once.
                        // A list-size change (keyboard opening or
                        // closing grows/shrinks the message area)
                        // also re-records, throttled like scroll:
                        // the recorded band otherwise keeps the
                        // keyboard-up height and content positions,
                        // and the capsule sliding down with the
                        // closing keyboard sampled that stale band
                        // (ghost text, user 2026-12-29).
                        val backdropSizeMismatch =
                            lastBackdropRecordSize.value?.let {
                                it.width != size.width.roundToInt() ||
                                    it.height != size.height.roundToInt()
                            } ?: true
                        val recordBackdrop = glassBackdropActive &&
                            ((now - glassContentChangedAtMs in 0L..20L &&
                                (!state.sending ||
                                    now - lastBackdropRecordMs.value >= 180L)) ||
                                ((listState.isScrollInProgress ||
                                    glassContentChangedAtMs > now ||
                                    backdropSizeMismatch) &&
                                    now - lastBackdropRecordMs.value >= 50L))
                        if (recordBackdrop) {
                            lastBackdropRecordMs.value = now
                            lastBackdropRecordSize.value = IntSize(
                                size.width.roundToInt(),
                                size.height.roundToInt(),
                            )
                            chatBackdrop.record(
                                size = IntSize(
                                    size.width.roundToInt(),
                                    size.height.roundToInt(),
                                ),
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                        drawContent()
                    }
                    .padding(horizontal = 12.dp)
                    .chatListFadingEdges(
                        fadeTop = listState.canScrollBackward,
                        fadeBottom = listState.canScrollForward,
                        // Page-colour gradient overlay instead of
                        // a full-screen offscreen mask layer.
                        fadeColor = MaterialTheme.colorScheme.background,
                    ),
                // In-group gap is 3 dp; the 9 dp bottom padding on a
                // group-ending bubble (below) restores the 12 dp gap
                // between groups and before the composer
                // (breathing-space step, 2026-12-12; was 2/6/8).
                // Bottom-anchored (user, 2026-12-12): a short chat
                // starts at the bottom and stacks upward with each
                // message, like Telegram/WhatsApp; a long chat
                // scrolls normally. Arrangement.Bottom only aligns
                // content shorter than the viewport — indices,
                // grouping is untouched.
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom),
                // Reserve the floating composer's measured
                // height (plus the reply gate when it shows and
                // one section gap of air) below the last
                // message, so at rest it sits above the capsule
                // while scrolled content passes underneath it.
                contentPadding = PaddingValues(
                    // Reserve the floating top bar (12 dp inset +
                    // 48 dp touch height + air) above the first
                    // message; scrolled bubbles pass under its
                    // glass.
                    top = if (state.agentMode) {
                        state.pipoSize.sizeDp + 42.dp
                    } else {
                        66.dp
                    },
                    bottom = composerReservedHeight +
                        replyGateReservedHeight +
                        webApprovalReservedHeight +
                        VibeSpacing.sectionGap,
                ),
            ) {
                if (state.messages.isEmpty()) {
                    // Home empty state: the centered greeting fills the list
                    // height. No mascot, no Upgrade Plan pill, no
                    // suggested-prompt chips — the pal's prompts stay in the
                    // pal itself.
                    item(key = "home-greeting", contentType = "greeting") {
                        HomeGreeting(
                            fontScale = fontScale,
                            temporary = state.temporary,
                            modifier = Modifier.fillParentMaxHeight(),
                        )
                    }
                }
                itemsIndexed(
                    state.messages,
                    // Stable identity + reuse pool per side: a
                    // bubble scrolling back in reuses its slot
                    // instead of recomposing from scratch, and
                    // appending/streaming never shifts the
                    // identity of the messages above.
                    key = { index, message ->
                        "$index:${message.createdAtMs}:" +
                            "${message.content.hashCode()}"
                    },
                    contentType = { _, message ->
                        if (message.isError) {
                            "error"
                        } else {
                            message.role
                        }
                    },
                ) { index, message ->
                    val isEditing = editingIndex == index
                    // Grouped-bubble position: a run is maximal consecutive
                    // messages from the same side (user vs assistant/error);
                    // any other side's message breaks it. Drives the bubble
                    // corners in MessageBubble.
                    val isUserMsg = message.role == ChatRoles.USER
                    val prevSame = index > 0 &&
                        (state.messages[index - 1].role == ChatRoles.USER) == isUserMsg
                    val nextSame = index < state.messages.lastIndex &&
                        (state.messages[index + 1].role == ChatRoles.USER) == isUserMsg
                    val groupPosition = when {
                        !prevSame && !nextSame -> BubbleGroupPosition.SINGLE
                        !prevSame -> BubbleGroupPosition.FIRST
                        !nextSame -> BubbleGroupPosition.LAST
                        else -> BubbleGroupPosition.MIDDLE
                    }
                    MessageBubble(
                        message = message,
                        isEditing = isEditing,
                        editingText = if (isEditing) editingText else "",
                        avatarSize = state.avatarSize,
                        fontScale = fontScale,
                        groupPosition = groupPosition,
                        modifier = Modifier.padding(bottom = if (nextSame) 0.dp else 9.dp),
                        onEditingTextChange = { editingText = it },
                        onEditSave = {
                            // editMessage refuses while sending or
                            // blank: keep the editor (and the
                            // typed text) instead of discarding.
                            if (!state.sending &&
                                editingText.isNotBlank()
                            ) {
                                requestScrollToBottom()
                                viewModel.editMessage(index, editingText)
                                editingIndex = null
                            }
                        },
                        onEditCancel = { editingIndex = null },
                        onCopy = { clipboard.setText(AnnotatedString(message.content)) },
                        onRegenerate = {
                            requestScrollToBottom()
                            viewModel.regenerateFrom(index)
                        },
                        onEdit = {
                            // While generating, the composer (with
                            // Stop) hides for the editor and Save
                            // would be refused: don't open it.
                            if (!state.sending) {
                                editingIndex = index
                                editingText = message.content
                            }
                        },
                        onReply = {
                            replyTarget = ReplyReference(
                                role = message.role,
                                text = message.content,
                                modelName = message.modelName,
                                targetCreatedAtMs = message.createdAtMs,
                                targetIndex = index,
                            )
                        },
                        onQuote = { excerpt ->
                            replyTarget = ReplyReference(
                                role = message.role,
                                text = excerpt,
                                modelName = message.modelName,
                                isExcerpt = true,
                                targetCreatedAtMs = message.createdAtMs,
                                targetIndex = index,
                            )
                        },
                        highlightKey = if (highlightedIndex == index) {
                            highlightKey
                        } else {
                            0
                        },
                        onJumpToReply = {
                            message.replyTo?.let { ref ->
                                jumpToReply(index, ref)
                            }
                        },
                        onBranch = { viewModel.branchFrom(index) },
                        onDelete = { viewModel.deleteMessage(index) },
                        onShareText = onShareText,
                        revealKey = revealKey?.takeIf { key ->
                            index == state.messages.lastIndex &&
                                key != revealDoneKey &&
                                message.role == ChatRoles.ASSISTANT &&
                                !message.isError
                        },
                        onRevealFinished = { revealDoneKey = revealKey },
                        quickRowOrder = quickRowOrder,
                        doubleTapEnabled = state.doubleTapLikeEnabled,
                        doubleTapEmoji = state.doubleTapEmoji,
                        proMode = state.proMode,
                        skinTone = state.reactionSkinTone,
                        heartColour = state.reactionHeartColour,
                        onSetReaction = { emoji -> viewModel.setReaction(index, emoji) },
                        onDoubleTapLike = { viewModel.doubleTapLike(index) },
                        selectionCoordinator = selectionCoordinator,
                    )
                }
                if (state.sending) {
                    item(key = "streaming", contentType = "streaming") {
                        // Collected inside the item: a publish
                        // recomposes this bubble only, never the
                        // screen around it.
                        val reply by remember(state.currentSessionId) {
                            viewModel.streamingBySession.map {
                                it[state.currentSessionId]
                                    ?: StreamingReplyState()
                            }.distinctUntilChanged()
                        }.collectAsStateWithLifecycle(
                            initialValue = StreamingReplyState(),
                        )
                        Column {
                            StreamingBubble(
                                text = reply.text,
                                thinking = reply.thinking,
                                startedAtMs = reply.startedAtMs,
                                firstChunkAtMs = reply.firstChunkAtMs,
                                chunks = reply.chunks,
                                proMode = state.proMode,
                                thinkingExpanded = thinkingExpanded,
                                onThinkingExpandedChange = {
                                    thinkingExpanded = it
                                },
                                fontScale = fontScale,
                                onShareText = onShareText,
                            )
                            // Inline Allow/Deny under the bubble
                            // for a parked web action; the bottom
                            // review card offers the same choices.
                            state.pendingConfirmation
                                ?.takeIf {
                                    it.kind ==
                                        ToolConfirmationGate.Kind.WEB
                                }
                                ?.let {
                                    ToolApprovalActions(
                                        onDeny = {
                                            viewModel
                                                .resolveToolConfirmation(
                                                    false,
                                                )
                                        },
                                        onAllow = {
                                            viewModel
                                                .resolveToolConfirmation(
                                                    true,
                                                )
                                        },
                                        onAlwaysAllow = {
                                            viewModel
                                                .resolveToolConfirmationAlways()
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = 12.dp,
                                                end = 12.dp,
                                                top = 2.dp,
                                                bottom = 6.dp,
                                            ),
                                    )
                                }
                        }
                    }
                }
            }

            // Scroll-to-bottom disc (user, 2026-12-14, like
            // the reference): a theme-colour disc with a down
            // arrow, centred above the composer, only while
            // scrolled far up. Tapping it glides back to the
            // newest message and re-engages the follow.
            androidx.compose.animation.AnimatedVisibility(
                visible = showScrollToBottom &&
                    editingIndex == null &&
                    state.messages.isNotEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = composerReservedHeight +
                            replyGateReservedHeight + 12.dp,
                    ),
                enter = if (chatReducedMotion) {
                    fadeIn(tween(0))
                } else {
                    fadeIn(tween(220)) +
                        slideInVertically(tween(280, easing = EaseOutQuint)) {
                            it / 2
                        } +
                        scaleIn(tween(280, easing = EaseOutQuint), 0.8f)
                },
                exit = if (chatReducedMotion) {
                    fadeOut(tween(0))
                } else {
                    fadeOut(tween(180)) +
                        slideOutVertically(tween(220, easing = EaseOutQuint)) {
                            it / 2
                        } +
                        scaleOut(tween(220, easing = EaseOutQuint), 0.8f)
                },
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = null,
                            role = Role.Button,
                            onClickLabel = stringResource(
                                R.string.chat_scroll_to_bottom,
                            ),
                        ) { requestScrollToBottom() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .shadow(6.dp, CircleShape)
                            .clip(CircleShape)
                            .background(
                                MaterialTheme.colorScheme.primaryContainer,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(
                                R.drawable.ic_keyline_arrow_up,
                            ),
                            // The disc's onClickLabel already
                            // names it; no duplicate announcement.
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer { rotationZ = 180f },
                        )
                    }
                }
            }

            // Reply gate (spec §2.2): the last message was held because no
            // model was loaded. With a model selected the send auto-loads
            // it, so the card shows the loading state; only with nothing
            // selected does it ask the user to pick a model.
            if (state.replyGate) {
              Box(
                  modifier = Modifier
                      .align(Alignment.BottomCenter)
                      .fillMaxWidth()
                      .padding(
                          start = 12.dp,
                          end = 12.dp,
                          bottom = composerReservedHeight + 8.dp,
                      )
                      .onSizeChanged { replyGateHeightPx = it.height },
              ) {
                SectionCard(
                    title = stringResource(
                        if (state.loadingModel) R.string.chat_loading_model else R.string.chat_gate_title,
                    ),
                ) {
                    if (state.loadingModel) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 1.5.dp)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    loadStageLabel(
                                        state.loadingStage,
                                        state.loadingStartedAtMs,
                                        rememberLoadNowMs(true, state.loadingStartedAtMs),
                                    ),
                                )
                                Text(
                                    stringResource(R.string.chat_gate_loading_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        Text(stringResource(R.string.chat_gate_body))
                        Spacer(Modifier.height(8.dp))
                        VibePrimaryButton(onClick = { viewModel.refreshProMode(); pickerSheet = true }) {
                            Text(stringResource(R.string.chat_gate_pick))
                        }
                    }
                }
              }
            }

            if (editingIndex == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 22.dp)
                    .onSizeChanged { composerOverlayHeightPx = it.height },
            ) {
            Composer(
                input = state.composerDraft,
                onInputChange = viewModel::onComposerDraftChange,
                sending = state.sending,
                images = state.attachedImages,
                videos = state.attachedVideos,
                textFiles = state.attachedTextFiles,
                onRemoveImage = viewModel::removeAttachment,
                onRemoveVideo = viewModel::removeVideo,
                onRemoveTextFile = viewModel::removeTextFile,
                fontScale = fontScale,
                focusRequester = composerFocus,
                replyTarget = replyTarget,
                onReplyDismiss = { replyTarget = null },
                onSend = {
                    // Videos are shown, never sent: sending stays blocked
                    // while one is attached, with the reason on screen.
                    if (state.attachedVideos.isNotEmpty() &&
                        state.status?.hasVideo != true
                    ) {
                        Toast.makeText(
                            context,
                            R.string.chat_video_not_sent,
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@Composer
                    }
                    val text = replyTarget?.let { target ->
                        // Label the quote so the model reads it as a
                        // reference, not as the user's own words —
                        // and, for a selected excerpt, knows the
                        // user is pointing at that part specifically.
                        val who = when {
                            target.role == ChatRoles.USER -> "my earlier message"
                            target.modelName != null ->
                                "your earlier message (${shortModelName(target.modelName)})"
                            else -> "your earlier message"
                        }
                        val label = if (target.isExcerpt) {
                            "[Quoting part of $who:]"
                        } else {
                            "[In reply to $who:]"
                        }
                        "> $label\n> " +
                            target.text.trim().replace("\n", "\n> ") +
                            "\n\n" + state.composerDraft
                    } ?: state.composerDraft
                    // An explicit send scrolls to the bottom
                    // again, even after scrolling up to read
                    // history (user, 2026-12-14).
                    requestScrollToBottom()
                    // send() clears the draft (state + stored).
                    viewModel.send(text, replyTo = replyTarget)
                    replyTarget = null
                    if (viewModel
                            .consumeReplyNotificationPermissionAsk()
                    ) {
                        replyNotificationPermission.launch(
                            android.Manifest.permission
                                .POST_NOTIFICATIONS,
                        )
                    }
                },
                onStop = viewModel::stop,
                onAttach = { attachMenu = true },
                attachMenu = attachMenu,
                onAttachMenuDismiss = { attachMenu = false },
                onCamera = {
                    attachMenu = false
                    cameraPermission.launch(android.Manifest.permission.CAMERA)
                },
                onPhotos = {
                    attachMenu = false
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onVideos = {
                    attachMenu = false
                    videoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                },
                onFiles = {
                    attachMenu = false
                    // Any file may be picked; the extractor
                    // decides what it can read and says so.
                    filePicker.launch(arrayOf("*/*"))
                },
                onVoiceInput = { startVoiceInput() },
                voiceListening = voiceListening,
                voiceLevels = voiceLevels,
                voicePartial = voicePartial,
                onVoiceCancel = { cancelVoiceInput() },
                onVoiceStop = { stopVoiceInput() },
                // Wake: the capsule hint becomes the shake hint
                // (or the honest loading words while reloading),
                // and tapping the hint reloads too — shake is
                // never the only path.
                hintOverride = when {
                    wakeActive && state.loadingModel ->
                        stringResource(R.string.chat_waking_up)
                    wakeActive -> stringResource(R.string.chat_wake_hint)
                    else -> null
                },
                onHintTap = if (wakeActive && !state.loadingModel) {
                    wakeWithPipo
                } else {
                    null
                },
                // Normal capsule while asleep; arrow tap wakes.
                wakeAsleep = wakeActive,
                wakeLoading = state.loadingModel,
                onWake = wakeWithPipo,
                onCapsuleBounds = { bounds -> composerBounds = bounds },
                backdrop = chatBackdrop,
                backdropOriginWindow = {
                    messageAreaCoords?.positionInWindow()
                        ?: Offset.Zero
                },
                backdropActive = backdropActive,
                drawerOpen = drawerOpen,
            )
            }
            }

            // Web approval review card above the composer:
            // collapsed until tapped, then the details and
            // Allow/Deny expand upward from the same card.
            state.pendingConfirmation
                ?.takeIf {
                    it.kind == ToolConfirmationGate.Kind.WEB
                }
                ?.let { pending ->
                    WebApprovalReviewCard(
                        pending = pending,
                        onDeny = {
                            viewModel.resolveToolConfirmation(false)
                        },
                        onAllow = {
                            viewModel.resolveToolConfirmation(true)
                        },
                        onAlwaysAllow = {
                            viewModel.resolveToolConfirmationAlways()
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = 12.dp,
                                bottom = composerReservedHeight + 8.dp,
                            )
                            .onSizeChanged {
                                webApprovalCardHeightPx = it.height
                            },
                    )
                }
            }
        }

        LaunchedEffect(Unit) { viewModel.refreshProMode() }
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = 12.dp, start = 16.dp, end = 16.dp),
            // Top-aligned: the agent circle starts on the same
            // line as the 46 dp top buttons (user, 2026-12-23).
            verticalAlignment = Alignment.Top,
        ) {
            CircleIconButton(
                iconRes = R.drawable.ic_keyline_menu,
                contentDescription = stringResource(R.string.chat_open_menu),
                onClick = onOpenDrawer,
                // 46 dp: same height as the drawer top row,
                // so the two rows align exactly.
                size = 46.dp,
                glassBackdrop = chatBackdrop,
                glassBackdropOrigin = {
                    messageAreaCoords?.positionInWindow()
                        ?: Offset.Zero
                },
                glassBackdropActive = glassBackdropActive,
            )
            Spacer(Modifier.width(12.dp))
            val pillModel = state.models.firstOrNull {
                it.path == state.status?.loadedModel
            } ?: state.models.firstOrNull { it.path == state.selectedPath }
            val pillParsed = pillModel?.name?.let(::parseModelDisplayName)
                ?: state.status?.loadedModel
                    ?.substringAfterLast('/')
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(::parseModelDisplayName)
            // Top bar is either the model pill or the agent
            // presentation, never both (user, 2026-12-23).
            if (!state.agentMode) {
            ModelPill(
                // Maker mark before the name, like the
                // reference: GGUF organization when known,
                // else the family prefix; unknown = no icon.
                maker = makerForModel(
                    pillModel?.path?.let { state.makers[it] },
                    pillModel?.name ?: pillParsed?.short,
                ),
                // Robot fallback only when a model is actually
                // picked — "Select Model" carries no mark.
                fallbackMark = pillModel != null,
                shortName = pillParsed?.short
                    ?: stringResource(R.string.chat_select_model),
                // While a model loads, a simple hollow circle
                // replaces the size text (user, 2026-12-29).
                size = if (state.loadingModel) null else pillParsed?.size,
                loading = state.loadingModel,
                onClick = { viewModel.refreshProMode(); pickerSheet = true },
                // Sleeping breathing lives on the model pill
                // now (user, 2026-12-12), not the last message.
                sleepingBreathing = wakeActive && !state.loadingModel,
                glassBackdrop = chatBackdrop,
                glassBackdropOrigin = {
                    messageAreaCoords?.positionInWindow()
                        ?: Offset.Zero
                },
                glassBackdropActive = glassBackdropActive,
                modifier = Modifier
                    // Status discs sit right, beside the ⋯
                    // menu; the pill only gives up the width
                    // the empty space cannot absorb (34 dp
                    // of slack in the row).
                    .widthIn(max = (220 - maxOf(0, (if (state.showMemoryUsage) 54 else 0) + (if (showTempWarning) 54 else 0) - 34)).dp)
                    .onGloballyPositioned { pillCenterWindow = it.boundsInWindow().center },
            )
            }
            Spacer(Modifier.weight(1f))
            // Agent mode: the active agent's PIPO lives at the
            // top of the chat (like Muse / dots), showing the
            // real state. The model pill stays the selector.
            // Off = today's bar, nothing here.
            if (state.agentMode) {
                val streamingNow by remember(state.currentSessionId) {
                    viewModel.streamingBySession.map {
                        it[state.currentSessionId] ?: StreamingReplyState()
                    }.distinctUntilChanged()
                }.collectAsStateWithLifecycle(
                    initialValue = StreamingReplyState(),
                )
                val pipoWakePlaying =
                    pipoWakeKey > 0L && pipoWakeExpiredKey != pipoWakeKey
                val pipoMarker = state.pipoAnimation?.takeIf {
                    state.pipoAnimationKey > 0L &&
                        pipoMarkerExpiredKey != state.pipoAnimationKey
                }
                val agentStatus = stringResource(
                    when {
                        wakeActive && !state.loadingModel ->
                            R.string.agent_status_sleep
                        state.loadError != null ->
                            R.string.agent_status_error
                        voiceListening ->
                            R.string.agent_status_listening
                        state.sending && streamingNow.text.isNotEmpty() ->
                            R.string.agent_status_speaking
                        state.sending && streamingNow.sdt ->
                            R.string.chat_reading
                        state.sending || state.loadingModel ->
                            R.string.agent_status_thinking
                        else -> R.string.agent_status_ready
                    },
                )
                // Muse-style presentation: character with a
                // small name/status pill under it. Tapping the
                // pill opens the model picker, so model choice
                // stays one tap away without a second pill.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.vibelocal.app.ui.common.PipoCircle(
                        state = when {
                            // Shake/tap wake: startle + dizzy while the
                            // Zzz fall, ahead of the loading thinking.
                            pipoWakePlaying ->
                                com.vibelocal.app.ui.common.PipoState.WAKE
                            // Model asleep after inactivity: PIPO
                            // sleeps with it, Zzz and all.
                            wakeActive && !state.loadingModel ->
                                com.vibelocal.app.ui.common.PipoState.SLEEP
                            state.loadError != null ->
                                com.vibelocal.app.ui.common.PipoState.ERROR
                            voiceListening ->
                                com.vibelocal.app.ui.common.PipoState.LISTENING
                            state.sending && streamingNow.text.isNotEmpty() ->
                                com.vibelocal.app.ui.common.PipoState.SPEAKING
                            state.sending || state.loadingModel ->
                                com.vibelocal.app.ui.common.PipoState.THINKING
                            // Model marker expression (laugh, sad,
                            // surprised, wave, happy) once the reply
                            // has landed.
                            pipoMarker != null -> pipoMarker
                            else -> com.vibelocal.app.core.PIPO_IDLE_VARIANTS[
                                (pipoIdleTick %
                                    com.vibelocal.app.core.PIPO_IDLE_VARIANTS.size)
                                    .toInt()
                            ]
                        },
                        character = state.activePal?.character ?: "pipo",
                        diameter = state.pipoSize.sizeDp,
                        ring = state.accentColor.ring,
                        animationKey = when {
                            pipoWakePlaying -> pipoWakeKey
                            pipoMarker != null -> state.pipoAnimationKey
                            else -> 0L
                        },
                        onTap = if (wakeActive && !state.loadingModel) {
                            wakeWithPipo
                        } else {
                            null
                        },
                        contentDescription = state.activePal?.name,
                    )

                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                MaterialTheme.colorScheme.surface
                                    .copy(alpha = 0.92f),
                            )
                            .clickable {
                                viewModel.refreshProMode()
                                pickerSheet = true
                            }
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = listOfNotNull(
                                state.activePal?.name,
                                agentStatus,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
            }
            // Status discs beside the right ⋯ menu button
            // (user, 2026-12-13): RAM only when its Settings
            // toggle is on, temperature only while the
            // warning is active. Same 46 dp disc as the top
            // buttons, in the empty space left of ⋯.
            if (state.showMemoryUsage) {
                // No dialog (user, 2026-12-13): the disc itself
                // carries the free GB ("3.7"); tapping it lets a
                // small "RAM free: 3361 MB" label out below it.
                RamFreeDisc(
                    availMb = state.availMb,
                    expanded = ramExpanded,
                    onToggle = { ramExpanded = !ramExpanded },
                    glassBackdrop = chatBackdrop,
                    glassBackdropOrigin = {
                        messageAreaCoords?.positionInWindow()
                            ?: Offset.Zero
                    },
                    glassBackdropActive = glassBackdropActive,
                )
                Spacer(Modifier.width(8.dp))
            }
            if (showTempWarning) {
                TempWarningButton(
                    onClick = { tempDialog = true },
                    glassBackdrop = chatBackdrop,
                    glassBackdropOrigin = {
                        messageAreaCoords?.positionInWindow()
                            ?: Offset.Zero
                    },
                    glassBackdropActive = glassBackdropActive,
                )
                Spacer(Modifier.width(8.dp))
            }
            // More (⋯): the chat-level actions live in its dropdown —
            // a small floating card anchored to this button (photo 2),
            // not a bottom sheet.
            Box {
                CircleIconButton(
                    iconRes = R.drawable.ic_keyline_more_horizontal,
                    contentDescription = stringResource(R.string.chat_more),
                    onClick = { viewModel.refreshProMode(); moreMenu = true },
                    size = 46.dp,
                    glassBackdrop = chatBackdrop,
                    glassBackdropOrigin = {
                        messageAreaCoords?.positionInWindow()
                            ?: Offset.Zero
                    },
                    glassBackdropActive = glassBackdropActive,
                )
                if (moreMenu) {
                    val usage = contextUsage(
                        turns = state.messages.filter { !it.isError }.map {
                            ContextTurn(
                                it.role, it.content,
                                it.promptTokens, it.completionTokens,
                            )
                        },
                        summary = state.compressedSummary,
                        compressedCount = state.messages
                            .take(state.compressedCount)
                            .count { !it.isError },
                    )
                    MoreMenu(
                        proMode = state.proMode,
                        speaking = speaking,
                        autoRead = state.voiceAutoRead,
                        modelName = state.loadedDisplayName,
                        contextLimit = viewModel.contextLimit(),
                        contextUsed = usage.usedTokens,
                        contextEstimated = usage.estimated,
                        autoCompress = state.autoCompress,
                        compressed = state.compressedSummary != null,
                        compressing = state.compressing,
                        onToggleAutoCompress = {
                            viewModel.setAutoCompress(!state.autoCompress)
                        },
                        onDismiss = { moreMenu = false },
                        onReadAloud = {
                            if (!viewModel.toggleReadAloud()) {
                                Toast.makeText(
                                    context,
                                    R.string.chat_voice_nothing_to_read,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onToggleAutoRead = { viewModel.setVoiceAutoRead(!state.voiceAutoRead) },
                        onExport = {
                            moreMenu = false
                            scope.launch {
                                val md = viewModel.exportCurrentMarkdown()
                                pendingExportMarkdown = md
                                exportFileLauncher.launch(exportFileName(state.sessionTitle))
                            }
                        },
                        onShare = {
                            moreMenu = false
                            scope.launch { onShareText(viewModel.exportCurrentMarkdown()) }
                        },
                    )
                }
            }
        }


        // Wake overlay: the big Zzz sits clean on the top-right
        // corner of the composer capsule (user,
        // 2026-12-12 — on the capsule now, not the last message;
        // no box, no caption pill; "Shake it to Wake it" lives
        // in the composer hint) and follows the capsule via its
        // measured bounds as it grows/morphs. The full-page
        // rising-z field is behind the chat (above); this
        // overlay is only the Zzz. Tap Zzz / capsule / shake
        // wakes; once loaded everything returns to place.
        if (wakeActive || zzzFallLinger) {
            val density = LocalDensity.current
            val bounds = composerBounds
            if (bounds != null && chatBoxSize.width > 0) {
                val capsuleTop = bounds.top - chatBoxTopLeft.y
                val capsuleRight = bounds.right - chatBoxTopLeft.x
                // Zzz is 68 dp wide; the largest Z sits at its
                // lower-left, so offsetting by (-16, -64) dp from
                // the capsule's top-right corner puts that Z
                // right on the corner, smaller Z's drifting up
                // and away over the chat.
                val zzzOffset = with(density) {
                    IntOffset(
                        x = (capsuleRight - 16.dp.toPx())
                            .coerceIn(8.dp.toPx(), chatBoxSize.width - 76.dp.toPx())
                            .roundToInt(),
                        y = (capsuleTop - 64.dp.toPx())
                            .coerceAtLeast(8.dp.toPx())
                            .roundToInt(),
                    )
                }
                CompositionLocalProvider(
                    // The capsule Zzz sits in the drawer peek:
                    // it keeps bobbing there (user, 2026-12-14).
                    LocalVibeAnimationsVisible provides true,
                ) {
                WakeZzz(
                    // Linger counts as loading so the fall is not
                    // reset when the model lands mid-fall.
                    loading = state.loadingModel || zzzFallLinger,
                    wakeContentDescription = stringResource(
                        R.string.chat_wake_reload,
                        previousModel?.name?.let(::shortModelName) ?: "",
                    ),
                    onWake = wakeWithPipo,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset { zzzOffset },
                )
                }
            }
        }

        if (pickerSheet) {
            CompositionLocalProvider(
                LocalVibeAnimationsVisible provides true,
            ) {
            ModelPalPickerSheet(
                state = state,
                lanEnabled = lanState.enabled,
                lanPort = lanState.port,
                pillCenter = pillCenterWindow - chatBoxTopLeft,
                // Selecting only marks the row (the sheet stays
                // open): Load/Unload lives in the row itself now,
                // a deliberate two-step tap.
                onSelectModel = { path -> viewModel.selectModel(path) },
                onReorderModels = viewModel::reorderModels,
                onLoadModel = viewModel::loadSelected,
                onUnloadModel = viewModel::unload,
                onCancelLoad = viewModel::cancelLoad,
                onSelectThinkingLevel = viewModel::setThinkingLevel,
                onSelectAppBudget = viewModel::setAppBudgetLevel,
                onSelectTucyLoops = viewModel::setTucyLoops,
                onManageModels = {
                    if (onNavigateModels()) pickerSheet = false
                },
                onNavigateModelDefaults = {
                    if (onNavigateModelDefaults()) pickerSheet = false
                },
                onAllowAccess = { openAllFilesSettings(context) },
                onDismiss = { pickerSheet = false },
            )
            }
        }
    }
    }

    // Tool approval: phone-control and Grid/API actions
    // park in this dialog for an explicit Allow (or on the
    // notification while backgrounded). Web actions use
    // the bottom review card plus inline Allow/Deny under
    // the bubble instead. Dismissing the dialog is a Deny,
    // never a yes.
    state.pendingConfirmation
        ?.takeIf { it.kind != ToolConfirmationGate.Kind.WEB }
        ?.let { pending ->
        AlertDialog(
            onDismissRequest = {
                viewModel.resolveToolConfirmation(false)
            },
            title = {
                Text(
                    stringResource(
                        when (pending.kind) {
                            ToolConfirmationGate.Kind.PHONE ->
                                R.string.chat_phone_control_title
                            ToolConfirmationGate.Kind.WEB ->
                                R.string.chat_web_confirm_title
                            ToolConfirmationGate.Kind.GRID_API ->
                                R.string.chat_grid_api_confirm_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    stringResource(
                        R.string.chat_phone_control_body,
                        pending.description,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resolveToolConfirmation(true)
                    },
                ) {
                    Text(
                        stringResource(
                            R.string.chat_phone_control_allow,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.resolveToolConfirmation(false)
                    },
                ) {
                    Text(
                        stringResource(
                            R.string.chat_phone_control_deny,
                        ),
                    )
                }
            },
        )
    }
    if (tempDialog) {
        // What the red thermometer means: the chip temperature in
        // the user's unit, what is hot (SoC, not battery), and the
        // two governor lines above this warning — with the explicit
        // note that nothing is blocked. "Turn off" disables the
        // warning in Settings → General.
        val tempText = thermal.effectiveCelsius?.let { state.temperatureUnit.format(it) }
            ?: stringResource(R.string.chat_temp_warning_unknown)
        AlertDialog(
            onDismissRequest = { tempDialog = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_thermometer),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp),
                )
            },
            title = { Text(stringResource(R.string.chat_temp_warning_title)) },
            text = { Text(stringResource(R.string.chat_temp_warning_body, tempText)) },
            confirmButton = {
                TextButton(onClick = { tempDialog = false }) {
                    Text(stringResource(R.string.common_got_it))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.setTempWarningEnabled(false)
                    tempDialog = false
                }) {
                    Text(stringResource(R.string.chat_temp_warning_turn_off))
                }
            },
        )
    }
}

/**
 * Telegram-style fade edges for the message list: as messages scroll
 * under the top bar they fade out with a gradient instead of being
 * hard-clipped, and the bottom fade sits at the phone's bottom
 * edge — the list runs behind the floating composer, so there is
 * no fade band above the capsule (user, 2026-12-13); bubbles pass
 * under its frosted glass and only dissolve at the very bottom.
 * The fade is scroll-aware: the top edge fades only once the list
 * has scrolled down, the bottom edge only while more content sits
 * below — so at rest the first and last messages are fully
 * visible, and the "Thinking…" indicator (the last item) never
 * fades while it is on screen. The mask is drawn into an
 * offscreen layer so it only affects the list, never the screen
 * background behind it. The reply-gate card, attachments and
 * composer sit outside the list and are never faded. No per-frame
 * work at rest: Compose only redraws on state change.
 */
@Composable
private fun Modifier.chatListFadingEdges(
    fadeTop: Boolean,
    fadeBottom: Boolean,
    fadeHeight: Dp = 24.dp,
    // Top band a touch taller than the bottom one: the
    // compact curve needs the extra strip to dissolve
    // smoothly near the status bar (2026-12-27).
    topFadeHeight: Dp = 28.dp,
    // When the surface behind is a known solid colour (the
    // chat page), the fade is a gradient overlay of that
    // colour — no full-screen saveLayer offscreen pass every
    // frame. Null keeps the DstIn mask (composer text field,
    // whose backdrop is glass, not a solid).
    fadeColor: Color? = null,
): Modifier {
    // Strength fades over ~280 ms: the scroll flags flip on a
    // 1 px scroll, and the mask used to pop in at full
    // strength in one frame (user, 2026-12-14).
    val reducedMotion = rememberReducedMotion()
    val topStrength = remember { Animatable(0f) }
    val bottomStrength = remember { Animatable(0f) }
    LaunchedEffect(fadeTop, reducedMotion) {
        topStrength.animateTo(
            if (fadeTop) 1f else 0f,
            if (reducedMotion) snap() else tween(280, easing = FastOutSlowInEasing),
        )
    }
    LaunchedEffect(fadeBottom, reducedMotion) {
        bottomStrength.animateTo(
            if (fadeBottom) 1f else 0f,
            if (reducedMotion) snap() else tween(280, easing = FastOutSlowInEasing),
        )
    }
    // Cached brushes: this draw runs every scroll frame, and
    // rebuilding two gradient brushes per frame was pure
    // allocation churn. The strength rides in drawRect's
    // alpha instead of the gradient stops — same picture.
    return drawWithCache {
        val fadePx = fadeHeight.toPx()
        val topFadePx = topFadeHeight.toPx()
        val topBrush = fadeColor?.let { color ->
            // Gradient of the page colour itself (transparent
            // stop keeps the same hue — no grey fringe).
            // Same compact curve as the shared top fade
            // (2026-12-27): alpha concentrated at the very
            // top, tail nearly clear, so bubbles stay
            // readable almost to the status bar.
            Brush.verticalGradient(
                0f to color,
                0.38f to color.copy(alpha = 0.42f),
                0.72f to color.copy(alpha = 0.14f),
                1f to color.copy(alpha = 0f),
                startY = 0f,
                endY = topFadePx,
            )
        }
        val bottomBrush = fadeColor?.let { color ->
            Brush.verticalGradient(
                0f to color.copy(alpha = 0f),
                1f to color,
                startY = size.height - fadePx,
                endY = size.height,
            )
        }
        onDrawWithContent {
        val top = topStrength.value
        val bottom = bottomStrength.value
        if (top <= 0.003f && bottom <= 0.003f) {
            drawContent()
            return@onDrawWithContent
        }
        if (topBrush != null && bottomBrush != null) {
            drawContent()
            if (top > 0.003f) {
                drawRect(
                    brush = topBrush,
                    alpha = top,
                    size = androidx.compose.ui.geometry.Size(
                        size.width, topFadePx,
                    ),
                )
            }
            if (bottom > 0.003f) {
                drawRect(
                    brush = bottomBrush,
                    alpha = bottom,
                    topLeft = Offset(0f, size.height - fadePx),
                    size = androidx.compose.ui.geometry.Size(
                        size.width, fadePx,
                    ),
                )
            }
            return@onDrawWithContent
        }
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), Paint())
            drawContent()
            if (top > 0.003f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 1f - top),
                        1f to Color.Black,
                        startY = 0f,
                        endY = topFadePx,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (bottom > 0.003f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black,
                        1f to Color.Black.copy(alpha = 1f - bottom),
                        startY = size.height - fadePx,
                        endY = size.height,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            canvas.restore()
        }
        }
    }
}

/**
 * Horizontal twin of [chatListFadingEdges] for the composer's
 * attachment strip: with many photos/files the item at the edge
 * was hard-cut by the capsule wall (user, 2026-12-13) — it should
 * dissolve instead. Scroll-aware like the vertical mask: the
 * start edge fades only once the strip has scrolled, the end edge
 * only while more attachments sit beyond it, so at rest the first
 * and last thumbnails are fully visible.
 */
@Composable
private fun Modifier.horizontalFadingEdges(
    fadeStart: Boolean,
    fadeEnd: Boolean,
    fadeWidth: Dp = 28.dp,
): Modifier {
    // Same eased strength as the vertical mask — no pop on
    // the first pixel of scroll.
    val reducedMotion = rememberReducedMotion()
    val startStrength = remember { Animatable(0f) }
    val endStrength = remember { Animatable(0f) }
    LaunchedEffect(fadeStart, reducedMotion) {
        startStrength.animateTo(
            if (fadeStart) 1f else 0f,
            if (reducedMotion) snap() else tween(280, easing = FastOutSlowInEasing),
        )
    }
    LaunchedEffect(fadeEnd, reducedMotion) {
        endStrength.animateTo(
            if (fadeEnd) 1f else 0f,
            if (reducedMotion) snap() else tween(280, easing = FastOutSlowInEasing),
        )
    }
    return drawWithContent {
        val start = startStrength.value
        val end = endStrength.value
        if (start <= 0.003f && end <= 0.003f) {
            drawContent()
            return@drawWithContent
        }
        val fadePx = fadeWidth.toPx()
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), Paint())
            drawContent()
            if (start > 0.003f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 1f - start),
                        1f to Color.Black,
                        startX = 0f,
                        endX = fadePx,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (end > 0.003f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black,
                        1f to Color.Black.copy(alpha = 1f - end),
                        startX = size.width - fadePx,
                        endX = size.width,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            canvas.restore()
        }
    }
}

/** Opens system Settings at this app's all-files-access page. Twin of the same helper in HubScreen.kt — keep both in step. */
private fun openAllFilesSettings(context: Context) {
    val specific = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )
    val opened = runCatching { context.startActivity(specific) }.isSuccess
    if (!opened) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}

/**
 * Home empty state (redesign): the centered greeting only. The type
 * is 15 sp Poppins Light (17 sp Regular before the 2026-12-12
 * size+weight round; Poppins reads bigger than Kimi's face
 * sp-for-sp, so the visual match sits below the measured em). No mascot, no Upgrade Plan
 * pill, no suggested-prompt chips — the pal's prompts stay in the
 * pal itself.
 *
 * The greeting sits dead-centre of the empty area (1:1 spacers):
 * Kimi's greeting block centre is at 48% of screen height, which is
 * 50% of the middle area between the top bar and the composer — the
 * 1.15/0.85 spacers of the first polish round were a misread (the
 * blue orb above Kimi's greeting made the group look lower).
 * Spacing only — no new element. The empty home is greeting +
 * composer only: the shortcut-chips row that sat above the capsule
 * was removed 2026-12-12 at the user's request (Models / Skills /
 * Connectors live in the drawer; New workspace in the drawer's
 * Workspace section).
 */
@Composable
private fun HomeGreeting(fontScale: Float, temporary: Boolean = false, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            text = stringResource(R.string.chat_home_greeting),
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = PoppinsBody,
                fontWeight = FontWeight.Light,
                fontSize = 15.sp * fontScale,
                lineHeight = 24.sp,
            ),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (temporary) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.chat_temporary_desc),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = PoppinsBody,
                    fontWeight = FontWeight.Light,
                    fontSize = 12.sp * fontScale,
                    lineHeight = 18.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            )
        }
        Spacer(Modifier.weight(1f))
    }
}

/**
 * Model picker pill, copied from the Kimi reference: a compact
 * white pill next to the hamburger (not a wide centred bar), 44 dp
 * tall, 12 dp side padding (Kimi: pill x161..434 px, text
 * x191..405 px = 13.4/13.0 dp of padding at 2.236 px/dp, text
 * 14.5 sp Light after the size round), barely-there #F3F3F3 edge and the wide soft
 * shadow. The short name is near-black and the size grey
 * ("LFM3" + "1.7B", like Kimi's "Kimi" + "K3.1 Pro"); the grey is
 * #767676, the closest step to Kimi's that passes 4.5:1. With no
 * model it reads "Select Model" in near-black alone. The label
 * truncates with an ellipsis; the full name is in the sheet.
 */
@Composable
private fun ModelPill(
    maker: Maker?,
    fallbackMark: Boolean = false,
    shortName: String,
    size: String?,
    loading: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // Wake/asleep: the pill breathes slowly in its sleep
    // (user, 2026-12-12 — here, not on the last message).
    sleepingBreathing: Boolean = false,
    glassBackdrop: GraphicsLayer? = null,
    glassBackdropOrigin: () -> Offset = { Offset.Zero },
    glassBackdropActive: Boolean = false,
) {
    val muted = kimiMutedTextColor()
    val glass = rememberVibeGlass(bodyAlphaLight = 0.58f, bodyAlphaDark = 0.54f)
    // Sleeping breathing: slow scale loop while the wake state
    // shows (1.0 <-> 1.045, ~3.5 s in-out — user, 2026-12-13:
    // make it clearly noticeable; 1.025 was too subtle to read
    // as breathing on the small pill). Stops smoothly back to
    // 1.0 on wake; reduced motion stays static.
    // Graphics-layer only — no layout.
    val reducedMotion = rememberReducedMotion()
    val animationsVisible = LocalVibeAnimationsVisible.current
    val breathScale = remember { Animatable(1f) }
    LaunchedEffect(sleepingBreathing, reducedMotion, animationsVisible) {
        if (sleepingBreathing && !reducedMotion && animationsVisible) {
            while (true) {
                breathScale.animateTo(
                    1.045f,
                    tween(durationMillis = 1750, easing = EaseInOutSoft),
                )
                breathScale.animateTo(
                    1f,
                    tween(durationMillis = 1750, easing = EaseInOutSoft),
                )
            }
        } else if (breathScale.value != 1f) {
            breathScale.animateTo(1f, tween(durationMillis = 300))
        }
    }
    Surface(
        onClick = onClick,
        // No liquid-metal ring (user, 2026-12-14): the pill
        // matches the other top discs — same glass body, soft
        // shadow and 0.75 dp rim, nothing extra around it.
        modifier = modifier
            .graphicsLayer {
                val scale = breathScale.value
                scaleX = scale
                scaleY = scale
                // A slight rise on the in-breath (~1.4 dp at the
                // peak) so the motion reads as breathing, not
                // just growing.
                translationY = -(scale - 1f) * 30.dp.toPx()
            }
            .height(46.dp)
            .then(kimiSoftShadow(CircleShape, 8.dp)),
        shape = CircleShape,
        // Frosted glass like the composer capsule (user,
        // 2026-12-13): bubbles blur/refract under the pill.
        color = glass.container,
        border = null,
        shadowElevation = 0.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                // Full pill height: the backdrop/rim must reach
                // the pill's own edge, not sit 2 dp inside it
                // (the disc's Box is fillMaxSize; the pill read
                // plain beside it in the drawer peek, user
                // 2026-12-14).
                .fillMaxHeight()
                .vibeGlassBackdrop(
                    glassBackdrop,
                    glassBackdropOrigin,
                    glassBackdropActive,
                    CircleShape,
                    23.dp,
                )
                .vibeGlassSheen(glass, CircleShape)
                .border(width = 0.75.dp, brush = glass.rim, shape = CircleShape)
                .padding(horizontal = 12.dp),
        ) {
            if (maker != null) {
                MakerIcon(maker = maker, size = 18.dp)
                Spacer(Modifier.width(7.dp))
            } else if (fallbackMark) {
                FallbackMakerIcon(size = 18.dp)
                Spacer(Modifier.width(7.dp))
            }
            Text(
            text = buildAnnotatedString {
                append(shortName)
                if (size != null) {
                    append(" ")
                    withStyle(SpanStyle(color = muted)) { append(size) }
                }
            },
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Light,
                lineHeight = 20.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            )
            if (loading) {
                Spacer(Modifier.width(8.dp))
                val loadingDescription =
                    stringResource(R.string.chat_loading_model)
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(16.dp)
                        .semantics {
                            contentDescription = loadingDescription
                        },
                    color = muted,
                    strokeWidth = 1.5.dp,
                )
            }
        }
    }
}

/** Position of a message inside a run of consecutive same-side
 * messages (user vs assistant/error). Drives the bubble corners:
 * SINGLE is one message on its own (simple form, all corners
 * equally rounded); FIRST tops a group, MIDDLE sits inside one,
 * LAST ends one. */
private enum class BubbleGroupPosition { SINGLE, FIRST, MIDDLE, LAST }

/**
 * One message as a Telegram-style bubble: the user's own messages on
 * the right (primary container), Vibe Chat's on the left (surface
 * container). No "You"/"Assistant" labels — the side and the colour
 * say whose turn it is. Errors keep their own colour (error
 * container) plus the small "Error" label, so they stay visibly
 * distinct without dumping raw text.
 *
 * Bubble form ([groupPosition], [BubbleGroupPosition]): no tail. The
 * large radius is 20 dp on the user bubble (measured from the Muse
 * reference: ~54 px on the 1084 px-wide reference shot, ~2.78 px/dp).
 * The sender-side corner is sharper (8 dp) only when the message is
 * part of a group of consecutive same-side messages or was sent with
 * a file ([ChatMessage.hasAttachments]); a single plain message keeps
 * the simple form with all four corners 20 dp. The assistant bubble
 * keeps its long-standing form (16 dp, 4 dp sender-side corner) and
 * gains the sharp meeting corner only inside a group.
 */
/**
 * Honest model-load label: the real engine stage plus elapsed
 * seconds once it passes one second. No percentage — the servers
 * expose none, and inventing one would be fake progress.
 */
@Composable
internal fun loadStageLabel(stage: String?, startedAtMs: Long, nowMs: Long): String {
    val base = when (stage) {
        "loading" -> stringResource(R.string.chat_load_stage_loading)
        "ready" -> stringResource(R.string.chat_load_stage_ready)
        else -> stringResource(R.string.chat_load_stage_starting)
    }
    val secs = if (startedAtMs > 0L) ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L) else 0L
    return if (secs >= 1L) {
        base + " \u00B7 " + stringResource(R.string.chat_streaming_elapsed, secs)
    } else {
        base
    }
}

/** Half-second clock while a model loads, for the stage label's
 * elapsed seconds. Idle (no ticking) when nothing is loading. */
@Composable
internal fun rememberLoadNowMs(loading: Boolean, startedAtMs: Long): Long {
    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    val animationsVisible = LocalVibeAnimationsVisible.current
    LaunchedEffect(loading, startedAtMs, animationsVisible) {
        if (!animationsVisible) return@LaunchedEffect
        nowMs = System.currentTimeMillis()
        while (loading) {
            // Whole seconds are displayed; tick once a second.
            delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    return nowMs
}

/**
 * The live reply bubble while a generation runs. Before the first
 * visible token it is the Thinking indicator (Decode label over
 * Skeleton lines, reduced motion respected inside those), with
 * elapsed/speed top-right of the header. Reasoning text stays
 * hidden behind the skeleton lines; tapping them slides the
 * lines aside one after another to reveal the thinking steps
 * underneath (user, 2026-12-13, animation 2026-12-14).
 *
 * Once visible text arrives the bubble renders it with the same
 * Markdown as finished messages. State publishes at ~10 fps (see
 * ChatViewModel), so the hand-rolled parser re-runs at most ten
 * times a second — cheap enough, and code fences / lists form
 * live instead of popping in at the end.
 */
@Composable
private fun StreamingBubble(
    text: String,
    thinking: String,
    startedAtMs: Long,
    firstChunkAtMs: Long,
    chunks: Int,
    proMode: Boolean,
    // Hoisted to the chat screen: expanding the steps grows
    // the bubble, and the list follow loop up there pins the
    // bottom through that growth.
    thinkingExpanded: Boolean,
    onThinkingExpandedChange: (Boolean) -> Unit,
    fontScale: Float,
    onShareText: (String) -> Unit,
) {
    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    val animationsVisible = LocalVibeAnimationsVisible.current
    LaunchedEffect(startedAtMs, animationsVisible) {
        if (!animationsVisible) return@LaunchedEffect
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    val elapsedMs = if (startedAtMs > 0L) (nowMs - startedAtMs).coerceAtLeast(0L) else 0L
    val elapsedSecs = elapsedMs / 1000L
    // Decode rate only: the clock starts at the first delta,
    // so prefill (Reading...) never dilutes it — the same
    // definition the finished message's metadata uses.
    val decodeMs = if (firstChunkAtMs > 0L) {
        (nowMs - firstChunkAtMs).coerceAtLeast(0L)
    } else {
        0L
    }
    val speed = if (chunks > 1 && decodeMs >= 1000L) {
        (chunks - 1) * 1000.0 / decodeMs
    } else {
        null
    }
    // Speed/elapsed sits top-right of the Thinking header
    // (user, 2026-12-13): "113s 16t/s" with the units set
    // smaller than the numbers.
    // 0 = skeleton lines in place, 1 = lines slid aside and the
    // thinking steps revealed. Tapping the lines runs it forward
    // (line 1, then 2, then 3 leave), tapping the steps runs it
    // back (user, 2026-12-14). Read in graphics layers and
    // threshold derived states only — no per-frame recomposition.
    val thinkingReveal = remember(startedAtMs) { Animatable(0f) }
    val reducedMotion = rememberReducedMotion()
    LaunchedEffect(thinkingExpanded, reducedMotion) {
        val target = if (thinkingExpanded) 1f else 0f
        if (reducedMotion) {
            thinkingReveal.snapTo(target)
        } else {
            thinkingReveal.animateTo(
                target,
                tween(620, easing = EaseOutQuint),
            )
        }
    }
    val showThinkingSteps by remember(startedAtMs) {
        derivedStateOf { thinkingReveal.value > 0f }
    }
    val showSkeletonLines by remember(startedAtMs) {
        derivedStateOf { thinkingReveal.value < 1f }
    }
    val unitStyle = SpanStyle(
        fontSize = MaterialTheme.typography.bodySmall.fontSize * 0.75f,
    )
    // Prefill: the model is still reading the prompt and no
    // token has come back yet, so the header says Reading...
    // and the skeleton lines are not tappable — there is
    // nothing under them (user, 2026-12-14). The first delta
    // (thinking or visible) flips it to Thinking... and arms
    // the tap. Non-streaming engines deliver one delta at
    // the end, so they read Reading... until the answer.
    // Reading is prefill only: no token of any kind yet.
    // The first delta, thinking included, flips to Thinking
    // (user, 2026-12-27: SDT think tokens streamed for 34s
    // under a Reading label, and the steps could not be read).
    val prefill = text.isEmpty() && thinking.isEmpty() && chunks == 0
    // Speed/elapsed is Pro-mode information; beginners just
    // see the label and the skeleton lines.
    val speedLine = if (proMode && elapsedSecs >= 1L) {
        buildAnnotatedString {
            append(elapsedSecs.toString())
            withStyle(unitStyle) { append("s") }
            if (speed != null && !prefill) {
                append("  " + kotlin.math.round(speed).toInt().toString())
                withStyle(unitStyle) { append("t/s") }
            }
        }
    } else {
        null
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = 4.dp,
                        bottomEnd = 16.dp,
                    ),
                )
                // Same soft vertical gradient as the finished
                // assistant bubble (and the greeting), in every
                // state: Reading skeleton, streaming and final
                // must not pop from flat to gradient (user,
                // 2026-12-23).
                .then(
                    if (LocalVibeBubbleGradient.current) {
                        Modifier.background(
                            bubbleGradientBrush(
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                LocalVibeDark.current,
                            ),
                        )
                    } else {
                        Modifier.background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    },
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Column {
                if (text.isEmpty()) {
                    // Thinking header: Decode label left, speed
                    // top-right. No reasoning text by default —
                    // just the three skeleton lines (user,
                    // 2026-12-13). Tapping the lines swaps them
                    // for the thinking steps in their place;
                    // tapping the steps brings the lines back.
                    Row(
                        modifier = Modifier
                            .width(248.dp)
                            .clickable(
                                interactionSource = remember {
                                    MutableInteractionSource()
                                },
                                indication = null,
                                enabled = thinking.isNotEmpty(),
                            ) {
                                onThinkingExpandedChange(
                                    !thinkingExpanded,
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DecodeText(
                            label = stringResource(
                                when {
                                    prefill ->
                                        R.string.chat_reading
                                    else -> R.string.chat_thinking
                                },
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.weight(1f))
                        if (speedLine != null) {
                            Text(
                                text = speedLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    // Cleaned only when the steps are actually
                    // revealed: regex-scrubbing the whole growing
                    // thinking text on every publish while the
                    // skeleton lines cover it was pure waste
                    // competing with inference.
                    val cleanThinking = remember(thinking, showThinkingSteps) {
                        if (!showThinkingSteps) {
                            ""
                        } else {
                            // Slice first: regex-scrubbing the
                            // whole growing thinking text per
                            // publish is O(n^2); only the last
                            // 1200 chars are ever shown.
                            thinking.takeLast(1600)
                                .replace(RESERVED_TOKEN_REGEX, "")
                                .replace(SPECIAL_TOKEN_REGEX, "")
                                .trim()
                        }
                    }
                    // The steps sit under the skeleton lines;
                    // tapping the lines slides them aside one
                    // after another (1, 2, 3) and the steps fade
                    // in behind them, the bubble growing with
                    // animateContentSize. Tapping the steps runs
                    // it backwards. Lines fade out through the
                    // container's right edge as they leave —
                    // no hard clip (user, 2026-12-14).
                    Box(
                        modifier = Modifier
                            .width(248.dp)
                            .heightIn(min = 46.dp)
                            .clipToBounds()
                            .animateContentSize(
                                animationSpec = if (reducedMotion) {
                                    snap()
                                } else {
                                    tween(620, easing = EaseOutQuint)
                                },
                            ),
                    ) {
                        if (showThinkingSteps) {
                            val slideInPx = with(LocalDensity.current) {
                                12.dp.toPx()
                            }
                            Text(
                                text = cleanThinking.takeLast(1200),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = MaterialTheme.typography.bodySmall.fontSize * fontScale,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        val eased = EaseOutQuint.transform(
                                            thinkingReveal.value,
                                        )
                                        alpha = eased
                                        translationX = -(1f - eased) * slideInPx
                                    }
                                    .clickable(
                                        interactionSource = remember {
                                            MutableInteractionSource()
                                        },
                                        indication = null,
                                        enabled = thinkingExpanded,
                                    ) { onThinkingExpandedChange(false) },
                            )
                        }
                        if (showSkeletonLines) {
                            // Coloured accents keep the bubble pastel
                            // exactly as before (user, 2026-12-14: it
                            // was pretty there). BLACK is the only
                            // exception: its dark fill #2C2C2E sits on
                            // the #2E2E2E bubble at 1.01:1 and the
                            // lines vanished, so it takes the readable
                            // primary instead — the same charcoal in
                            // light, #E5E5E5 in dark (3.44-6.77:1 on
                            // the bubble across the breath).
                            SkeletonLines(
                                color = if (LocalVibeAccent.current == AccentColor.BLACK) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember {
                                            MutableInteractionSource()
                                        },
                                        indication = null,
                                        // Tappable once thinking
                                        // tokens are streaming. During
                                        // prefill there is nothing
                                        // under the lines, so the tap
                                        // stays off (user,
                                        // 2026-12-14); the first delta
                                        // arms it and the steps fade
                                        // in as they stream.
                                        enabled = !thinkingExpanded &&
                                            thinking.isNotEmpty(),
                                    ) { onThinkingExpandedChange(true) },
                                slideOut = { thinkingReveal.value },
                            )
                        }
                    }
                } else {
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                    ) {
                        StreamingMessageContent(
                            text = text,
                            fontScale = fontScale,
                            onShareText = onShareText,
                            tableFadeColor =
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }
            }
        }
    }
}

/** Measured bubble width for the badge/selection overlay.
 * The state is read in this scope only (see bubbleWidthState
 * in MessageBubble): a width landing after first layout
 * recomposes the overlay, never the bubble above it. */
@Composable
private fun BubbleOverlayWidth(
    widthPx: State<Int>,
    content: @Composable (Dp) -> Unit,
) {
    val density = LocalDensity.current
    val widthDp = if (widthPx.value > 0) {
        with(density) { widthPx.value.toDp() }
    } else {
        320.dp
    }
    content(widthDp)
}

/** Swipe-to-reply arrow slot. [progress] is read here, in
 * this small scope, so a drag frame recomposes the arrow
 * alone — never the bubble beside it. */
@Composable
private fun RowScope.SwipeReplyArrow(progress: () -> Float) {
    val swipeProgress = progress()
    if (swipeProgress > 0f) {
        Box(
            modifier = Modifier
                .width(40.dp * swipeProgress)
                .align(Alignment.CenterVertically)
                .alpha(swipeProgress)
                .graphicsLayer {
                    val scale = 0.8f + 0.2f * swipeProgress
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_reply),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    isEditing: Boolean,
    editingText: String,
    avatarSize: AvatarSize = AvatarSize.MEDIUM,
    fontScale: Float = 1f,
    groupPosition: BubbleGroupPosition = BubbleGroupPosition.SINGLE,
    revealKey: String? = null,
    onRevealFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    onEditingTextChange: (String) -> Unit,
    onEditSave: () -> Unit,
    onEditCancel: () -> Unit,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    onReply: () -> Unit,
    onBranch: () -> Unit,
    onDelete: () -> Unit,
    onQuote: (String) -> Unit = {},
    onShareText: (String) -> Unit,
    quickRowOrder: List<String> = QUICK_REACTIONS,
    doubleTapEnabled: Boolean = true,
    doubleTapEmoji: String = "❤️",
    proMode: Boolean = false,
    skinTone: Int = 0,
    heartColour: String = "❤️",
    onSetReaction: (String?) -> Unit = {},
    onDoubleTapLike: () -> Unit = {},
    selectionCoordinator: MessageSelectionCoordinator,
    // Reply-jump halo trigger: 0 = none, a new positive key
    // pulses the theme-colour halo around this bubble once.
    highlightKey: Int = 0,
    // Tap on this message's reply header / quote card:
    // scroll to the quoted original.
    onJumpToReply: () -> Unit = {},
) {
    var actionsMenu by remember { mutableStateOf(false) }
    val rowInteraction = remember { MutableInteractionSource() }
    var emojiPicker by remember { mutableStateOf(false) }
    // Text selection (user, 2026-12-13): one-shot — the text is
    // always inside a SelectionContainer, so a single long-press
    // on a word brings the selection handles up immediately, with
    // no menu first and no Done button after. Copy / Quote glide
    // in under the bubble (right side) while a selection exists;
    // tapping elsewhere, system back, Copy and Quote all clear
    // the selection (resetting the container drops the handles).
    // The actions menu stays on tap-beside-the-bubble and on the
    // reaction badge.
    val selectionToolbar = remember { SelectionActionToolbar() }
    var selectionResetKey by remember { mutableIntStateOf(0) }
    val bubbleClipboard = LocalClipboardManager.current
    val clearSelection: () -> Unit = {
        selectionToolbar.hide()
        selectionResetKey++
    }
    // Only the bubble holding a selection needs the back
    // handler; registering one per bubble made every bubble
    // entering during a scroll pay for a callback that can
    // only ever fire on the selected one.
    if (selectionToolbar.hasSelection) {
        BackHandler { clearSelection() }
    }
    // Register with the chat-wide coordinator while this
    // bubble holds the selection, so a tap anywhere outside
    // it clears it and a new selection elsewhere replaces it.
    val selectionOwner = remember { Any() }
    // Plain holder, NOT snapshot state: onGloballyPositioned
    // fires on every scroll frame, and a state write there
    // recomposed every visible bubble every frame. The bounds
    // are only read when a tap lands (via the coordinator's
    // provider), never during composition.
    val selectionBounds = remember {
        object { var value: Rect? = null }
    }
    DisposableEffect(selectionOwner) {
        onDispose { selectionCoordinator.unregister(selectionOwner) }
    }
    val reducedMotion = rememberReducedMotion()
    // Double-tap pop: the badge briefly scales up when a double-tap
    // lands (subtle — 1.3 → 1.0 on a medium-low spring; nothing
    // animates at rest).
    var popKey by remember { mutableStateOf(0) }
    val badgePop = remember { Animatable(1f) }
    // Effects launch only when they have work: an entering
    // bubble used to start three coroutines (pop, halo,
    // selection) that immediately no-oped, on the same
    // efficiency cores the scroll frames need.
    if (popKey > 0) {
        LaunchedEffect(popKey) {
            badgePop.snapTo(1.3f)
            badgePop.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }
    // Reply-jump halo: fades in around the bubble the user
    // jumped to, holds, then melts away. Reduced motion
    // shows it steady and drops it without the pulse.
    val haloAlpha = remember { Animatable(0f) }
    if (highlightKey > 0) {
        LaunchedEffect(highlightKey) {
            if (reducedMotion) {
                haloAlpha.snapTo(1f)
                delay(1800)
                haloAlpha.snapTo(0f)
            } else {
                haloAlpha.snapTo(0f)
                haloAlpha.animateTo(1f, tween(240, easing = EaseOutQuint))
                delay(1100)
                haloAlpha.animateTo(0f, tween(800, easing = EaseOutQuint))
            }
        }
    } else if (haloAlpha.targetValue != 0f || haloAlpha.isRunning) {
        // A second jump moved the halo elsewhere (or it
        // ended): never leave this bubble glowing at the
        // alpha the cancelled pulse stopped at.
        LaunchedEffect(highlightKey) {
            haloAlpha.snapTo(0f)
        }
    }
    val isUser = message.role == ChatRoles.USER
    // Editing stays full-width: the bubble would cramp the editor.
    if (isEditing) {
        // Take focus (and the keyboard) immediately: the chat
        // pins this item above the keyboard while it opens, so
        // the editor and Save/Cancel are reachable with no
        // manual scroll (user, 2026-12-14).
        val editFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { editFocus.requestFocus() }
        }
        // The editor is a sheet-layer glass surface, not a
        // bare field pasted over the chat: frosted body, rim
        // light, soft shadow, and the field inside it takes
        // the concentric radius (20 outer - 12 inset = 8).
        val editorShape = RoundedCornerShape(20.dp)
        val editorGlass = rememberVibeGlass(layer = GlassLayer.SHEET)
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(kimiSoftShadow(editorShape, 16.dp, strength = 1.1f))
                .clip(editorShape)
                .background(editorGlass.container, editorShape)
                .vibeGlassSheen(editorGlass, editorShape)
                .border(0.75.dp, editorGlass.rim, editorShape)
                .padding(12.dp),
        ) {
            OutlinedTextField(
                value = editingText,
                onValueChange = onEditingTextChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(editFocus),
                shape = RoundedCornerShape(
                    concentricRadius(20.dp, 12.dp),
                ),
                maxLines = 6,
            )
            Row {
                TextButton(onClick = onEditSave) { Text(stringResource(R.string.common_save)) }
                TextButton(onClick = onEditCancel) { Text(stringResource(R.string.common_cancel)) }
            }
        }
        return
    }

    val bubbleColor = when {
        message.isError -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        message.isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    // Selection colours (user, 2026-12-14): Material's default
    // handle/highlight derive from `primary`, which IS the bubble
    // colour (black theme in light, every pastel in dark), so on
    // the user's own bubble the handles and highlight vanished
    // into it — he could not see what he was copying. Derive
    // from the bubble's own content colour instead: highlight =
    // content at 28% (1.8–2.5:1 against every bubble, selected
    // text still ≥ 5.5:1 on it), handle = content colour
    // (11–16:1 on the bubble). The handle straddles the bubble
    // edge, so when bubble and page sit on opposite sides
    // (black bubble on the light page, pastel bubble on the
    // dark page) neither black nor white reads on both — a mid
    // grey does (≥ 2.5:1 on every bubble, ≥ 4.1:1 on the page).
    val darkTheme = LocalVibeDark.current
    val selectionColors = TextSelectionColors(
        handleColor = if ((bubbleColor.luminance() < 0.2f) != darkTheme) {
            Color(0xFF767676)
        } else {
            contentColor
        },
        backgroundColor = contentColor.copy(alpha = 0.28f),
    )
    // The reply's display text: a reply's stored content starts with
    // the `> quote` block the send path prepends. The bubble shows the
    // quote once, as the nested card, so the block is stripped here
    // for display only — the stored text, the model payload and
    // export/copy keep the quote.
    val displayText = if (message.replyTo != null) {
        stripLeadingQuoteBlock(message.content)
    } else {
        message.content
    }
    // Swipe-to-reply geometry (dp values are converted below; the
    // detector's rules live on the bubble Box's pointerInput).
    val density = LocalDensity.current
    val swipeTriggerPx = with(density) { 56.dp.toPx() }
    val swipeNudgePx = with(density) { 16.dp.toPx() }
    val swipeEdgeGuardPx = with(density) { 40.dp.toPx() }
    // Holder for the same reason as selectionBounds: read only
    // inside the swipe gesture, written every scroll frame.
    val bubbleWindowX = remember {
        object { var value = Float.NaN }
    }
    // Measured bubble width: the reaction badge anchors to the
    // bubble's own end, not the 320 dp column's. Held as a
    // State object and read only inside BubbleOverlayWidth,
    // so the first layout of an entering bubble recomposes
    // the small badge/pill overlay alone — reading it here
    // rebuilt the whole bubble, markdown included, a second
    // time in the middle of the scroll that brought it in.
    val bubbleWidthState = remember { mutableIntStateOf(0) }
    // Bounds inflated a little: the selection handles sit on
    // the bubble's edge and a tap on one must not read as
    // tap-elsewhere.
    val selectionBoundsInflatePx = with(density) { 56.dp.toPx() }
    if (selectionToolbar.hasSelection) {
        DisposableEffect(selectionOwner) {
            selectionCoordinator.register(
                selectionOwner,
                clearSelection,
            ) {
                selectionBounds.value?.inflate(selectionBoundsInflatePx)
            }
            onDispose { selectionCoordinator.unregister(selectionOwner) }
        }
    }
    val swipeOffset = remember { Animatable(0f) }
    // Animatable.snapTo/animateTo are suspending member calls, which the
    // pointer-input restricted scope forbids — the gesture detector runs
    // them on the bubble's coroutine scope instead (same frame, same
    // values; only the call site moves).
    val gestureScope = rememberCoroutineScope()
    val currentOnReply by rememberUpdatedState(onReply)
    // Bubble form — the grouped-bubble rule (see the doc comment):
    // - the meeting corner (top, facing the previous same-side bubble)
    //   is sharp on MIDDLE and LAST bubbles;
    // - the user bubble's sender-side corner (bottomEnd) is sharp when
    //   a next same-side bubble meets below, or the message was sent
    //   with a file; a single plain message is 20 dp on all corners;
    // - the assistant bubble keeps its 16 dp / 4 dp form, gaining only
    //   the sharp meeting corner (topStart) inside a group.
    val userRound = 20.dp
    val userSharp = 8.dp
    val assistantRound = 16.dp
    val assistantSharp = 4.dp
    val bubbleShape = if (isUser) {
        RoundedCornerShape(
            topStart = userRound,
            topEnd = if (groupPosition == BubbleGroupPosition.MIDDLE ||
                groupPosition == BubbleGroupPosition.LAST
            ) userSharp else userRound,
            bottomStart = userRound,
            bottomEnd = if (groupPosition == BubbleGroupPosition.SINGLE &&
                !message.hasAttachments
            ) userRound else userSharp,
        )
    } else {
        RoundedCornerShape(
            topStart = if (groupPosition == BubbleGroupPosition.MIDDLE ||
                groupPosition == BubbleGroupPosition.LAST
            ) assistantSharp else assistantRound,
            topEnd = assistantRound,
            bottomStart = assistantSharp,
            bottomEnd = assistantRound,
        )
    }
    // The outer Box anchors the long-press menu to the bubble.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { selectionBounds.value = it.boundsInWindow() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Reply header above the bubble (only user messages are
            // replies): curved arrow + "You replied to <model>".
            message.replyTo?.let { ref ->
                ReplyHeader(ref, onClick = onJumpToReply)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // Tap on the empty area beside the bubble opens
                    // the same message menu as a long-press (user,
                    // 2026-12-13, marked area in screenshot). The
                    // bubble itself is a clickable child and
                    // consumes its own taps, so this only fires on
                    // the empty part of the row; scrolling still
                    // cancels the tap. No ripple/box.
                    .clickable(
                        interactionSource = rowInteraction,
                        indication = null,
                        onClickLabel = stringResource(R.string.chat_msg_title),
                    ) {
                        // Tap elsewhere while selecting dismisses
                        // the selection instead of opening the
                        // menu — on this message (own selection,
                        // here) and on any other (the root tap
                        // observer cleared it and left a
                        // suppression for this click).
                        if (selectionToolbar.hasSelection) {
                            clearSelection()
                        } else if (!selectionCoordinator
                                .consumeMenuSuppression()
                        ) {
                            actionsMenu = true
                        }
                    },
                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
            ) {
                // No assistant avatar: the app has no avatar any
                // more (Appearance decision — "we don't need an
                // avatar"). The avatarSize setting, its plumbing
                // and [AssistantAvatar] stay in place, inert, so
                // this is reversible in one line: restore the
                // condition below. User messages never had one.
                // if (!isUser && avatarSize != AvatarSize.HIDDEN) {
                //     AssistantAvatar(size = avatarSize.sizeDp)
                //     Spacer(Modifier.width(8.dp))
                // }
                // Swipe-to-reply arrow, revealed left of the bubble while
                // it slides right (reference photo 1). The slot grows with
                // the drag; at rest it is 0 dp wide, so the resting layout
                // is unchanged. A user bubble also nudges up to 16 dp — the
                // room it has to the screen edge — an assistant bubble is
                // pushed by the growing slot instead.
                // Read inside the arrow's own scope: reading the
                // offset here recomposed the whole bubble row —
                // markdown included — on every drag frame.
                SwipeReplyArrow {
                    (swipeOffset.value / swipeTriggerPx).coerceIn(0f, 1f)
                }
                // Align the column's children to the bubble's side:
                // badge/selection rows can widen this column to
                // 320 dp — without alignment the wrap-content
                // bubble then sticks to the column's start and a
                // user message jumps to the other side.
                Column(
                    modifier = Modifier.widthIn(max = 320.dp),
                    horizontalAlignment = if (isUser) {
                        Alignment.End
                    } else {
                        Alignment.Start
                    },
                ) {
                    if (message.isError) {
                        Text(
                            text = stringResource(R.string.chat_role_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                        )
                    }
                    // Errors get a red hairline as well as their own
                    // error-container colour, so the bubble reads as
                    // an error at a glance in either theme.
                    val haloColor = MaterialTheme.colorScheme.primary
                    val haloRadius = if (isUser) userRound else assistantRound
                    Box(
                        modifier = Modifier
                            // Reply-jump halo (user, 2026-12-14):
                            // layered theme-colour glow outside
                            // the bubble, drawn behind it so the
                            // bubble itself never changes colour.
                            // Read in the draw phase only — the
                            // pulse never recomposes the bubble.
                            .drawBehind {
                                val alpha = haloAlpha.value
                                if (alpha > 0f) {
                                    for (layer in 5 downTo 1) {
                                        val expand = layer * 3.dp.toPx()
                                        drawRoundRect(
                                            color = haloColor.copy(
                                                alpha = alpha *
                                                    (0.11f - layer * 0.016f),
                                            ),
                                            topLeft = Offset(-expand, -expand),
                                            size = Size(
                                                size.width + expand * 2,
                                                size.height + expand * 2,
                                            ),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                                haloRadius.toPx() + expand,
                                            ),
                                        )
                                    }
                                    drawRoundRect(
                                        color = haloColor.copy(
                                            alpha = alpha * 0.45f,
                                        ),
                                        topLeft = Offset(
                                            -1.5.dp.toPx(),
                                            -1.5.dp.toPx(),
                                        ),
                                        size = Size(
                                            size.width + 3.dp.toPx(),
                                            size.height + 3.dp.toPx(),
                                        ),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                            haloRadius.toPx() + 1.5.dp.toPx(),
                                        ),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                                            width = 1.5.dp.toPx(),
                                        ),
                                    )
                                }
                            }
                            .clip(bubbleShape)
                            // Theme gradient by default, flat
                            // pastel when the user picks it in
                            // Customization (2026-12-21). Error
                            // bubbles stay flat: the error colour
                            // must read as an error, not dressing.
                            .then(
                                if (LocalVibeBubbleGradient.current &&
                                    !message.isError
                                ) {
                                    Modifier.background(
                                        bubbleGradientBrush(
                                            bubbleColor,
                                            LocalVibeDark.current,
                                        ),
                                    )
                                } else {
                                    Modifier.background(bubbleColor)
                                },
                            )
                            .then(
                                if (message.isError) {
                                    Modifier.border(
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                        bubbleShape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            // Double-tap to like (assistant messages
                            // only, when enabled). A single tap on
                            // the bubble itself does nothing now:
                            // message info lives inside the actions
                            // menu (user, 2026-12-13), opened by
                            // long-press or by tapping the empty
                            // area beside the bubble.
                            // No long-click here: the selectable
                            // text owns the long-press, so handles
                            // appear in one shot. Double-tap like
                            // stays.
                            .combinedClickable(
                                onClick = {},
                                onLongClick = null,
                                onDoubleClick = if (!isUser && doubleTapEnabled) {
                                    {
                                        popKey++
                                        onDoubleTapLike()
                                    }
                                } else {
                                    null
                                },
                            )
                            .pointerInput(swipeTriggerPx, swipeEdgeGuardPx, selectionToolbar.hasSelection) {
                                // Swipe-to-reply. Rules (verified against
                                // the Material 3 1.3.0 drawer and
                                // foundation 1.7.0 gesture sources):
                                //
                                // - The drawer opens with foundation
                                //   `draggable` on the drawer root: it waits
                                //   for horizontal touch slop, then consumes.
                                //   Arbitration is consumption-based and the
                                //   Main pass dispatches leaf-first, so the
                                //   bubble (leaf) wins any horizontal drag
                                //   it consumes, and the drawer never sees
                                //   it. A drag the bubble declines (edge
                                //   start, vertical, leftward) is left
                                //   unconsumed, so the drawer can claim it.
                                // - Edge guard: a drag starting within 40 dp
                                //   of the left screen edge is never tracked
                                //   here at all — that strip belongs to the
                                //   drawer. The leftmost part of an
                                //   assistant bubble (its left 24 dp) is
                                //   excluded by the same guard; user bubbles
                                //   sit far from the edge.
                                // - Direction lock: the drag must be
                                //   rightward and more horizontal than
                                //   vertical when slop is crossed, or it is
                                //   a scroll, not a swipe.
                                // - Trigger: release at >= 56 dp of drag, or
                                //   a rightward fling >= 1000 px/s. Below
                                //   that the bubble springs back; the reply
                                //   arrow fades in with the drag (photo 1).
                                // While selecting, drags belong to
                                // the selection handles, not swipe.
                                if (selectionToolbar.hasSelection) return@pointerInput
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    val startX = bubbleWindowX.value + down.position.x
                                    if (!startX.isNaN() && startX < swipeEdgeGuardPx) {
                                        return@awaitEachGesture
                                    }
                                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                                        val dx = change.position.x - down.position.x
                                        val dy = change.position.y - down.position.y
                                        if (dx > 0f && abs(dx) > abs(dy)) change.consume()
                                    } ?: return@awaitEachGesture
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    var offset = swipeOffset.value
                                    var endedByUp = false
                                    while (!endedByUp) {
                                        val change = awaitHorizontalDragOrCancellation(down.id)
                                            ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            endedByUp = true
                                            break
                                        }
                                        tracker.addPosition(change.uptimeMillis, change.position)
                                        offset = (offset + change.positionChange().x)
                                            .coerceIn(0f, swipeTriggerPx)
                                        gestureScope.launch { swipeOffset.snapTo(offset) }
                                        change.consume()
                                    }
                                    val velocity = tracker.calculateVelocity().x
                                    if (endedByUp &&
                                        (offset >= swipeTriggerPx || velocity > 1000f)
                                    ) {
                                        currentOnReply()
                                    }
                                    gestureScope.launch {
                                        swipeOffset.animateTo(
                                            0f,
                                            spring(stiffness = Spring.StiffnessMediumLow),
                                        )
                                    }
                                }
                            }
                            .onGloballyPositioned {
                                bubbleWindowX.value = it.positionInWindow().x
                            }
                            .onSizeChanged { bubbleWidthState.intValue = it.width }
                            .offset {
                                val nudge = if (isUser) {
                                    minOf(swipeOffset.value, swipeNudgePx)
                                } else {
                                    0f
                                }
                                IntOffset(nudge.roundToInt(), 0)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        CompositionLocalProvider(LocalContentColor provides contentColor) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                // The quoted original, as a small nested
                                // card above the reply text.
                                message.replyTo?.let { ref ->
                                    ReplyQuoteCard(
                                        ref = ref,
                                        bubbleColor = bubbleColor,
                                        contentColor = contentColor,
                                        fontScale = fontScale,
                                        onClick = onJumpToReply,
                                    )
                                }
                                CompositionLocalProvider(
                                    LocalTextToolbar provides selectionToolbar,
                                    LocalTextSelectionColors provides selectionColors,
                                ) {
                                    key(selectionResetKey) {
                                        SelectionContainer {
                                            MessageContent(
                                                text = displayText,
                                                fontScale = fontScale,
                                                onShareText = onShareText,
                                                revealKey = revealKey,
                                                onRevealFinished = onRevealFinished,
                                                tableFadeColor = bubbleColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // Long-press actions, as a dropdown anchored
                        // to this bubble (this Box is the anchor):
                        // Reply, Copy, Edit (user) / Regenerate
                        // (assistant), Branch, Delete. Assistant
                        // messages also get the quick-reaction row
                        // as the TOP section of the menu; user
                        // messages do not — the AI reacts to those
                        // instead.
                        if (actionsMenu) {
                            MessageActionsMenu(
                                detailsLine = if (proMode) messageDetailsLine(message) else null,
                                isUser = isUser,
                                isError = message.isError,
                                showReactions = !isUser && !message.isError,
                                quickRowOrder = quickRowOrder,
                                currentReaction = message.reaction,
                                skinTone = skinTone,
                                heartColour = heartColour,
                                onSetReaction = { emoji ->
                                    actionsMenu = false
                                    onSetReaction(emoji)
                                },
                                onOpenEmojiPicker = { emojiPicker = true },
                                onDismiss = { actionsMenu = false },
                                onReply = { actionsMenu = false; onReply() },
                                onCopy = { actionsMenu = false; onCopy() },
                                onEdit = { actionsMenu = false; onEdit() },
                                onRegenerate = { actionsMenu = false; onRegenerate() },
                                onBranch = { actionsMenu = false; onBranch() },
                                onDelete = { actionsMenu = false; onDelete() },
                            )
                        }
                    }
                    val badgeEmoji = if (isUser) message.aiReaction else message.reaction
                    // Badge and selection pill share one overlay
                    // Box anchored to the measured bubble width
                    // (at least the pill's own width, so a narrow
                    // bubble still has room for Copy / Quote
                    // under itself). The badge is aligned to the
                    // top of the box — the bubble's bottom
                    // corner — whether or not the pill is
                    // showing; in the old column order the pill
                    // pushed the badge a pill-height below the
                    // corner. The box reserves the badge's
                    // 33 dp when the pill is hidden, exactly as
                    // the badge row did before.
                    BubbleOverlayWidth(bubbleWidthState) { bubbleWidthDp ->
                    // Room for the pill (192 dp) beside the
                    // badge's 48 dp column.
                    val pillBesideBadge = bubbleWidthDp >= 240.dp
                    Box(
                        modifier = Modifier.width(
                            maxOf(bubbleWidthDp, 192.dp)
                                .coerceAtMost(320.dp),
                        ),
                    ) {
                        // Selection actions: only Copy / Quote,
                        // under the bubble itself, gliding in with
                        // the model picker's overshoot easing
                        // (500 ms cubic-bezier) on a theme-gradient
                        // pill like the picker glider. No Done —
                        // tapping elsewhere dismisses. Wide bubble:
                        // right side, stopping short of the badge's
                        // column. Narrow bubble: aligned to the
                        // bubble's own side (assistant start, user
                        // end) below the badge's reserve, never
                        // flung to the far end of the 320 dp
                        // column.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = selectionToolbar.hasSelection,
                            enter = if (reducedMotion) {
                                fadeIn(tween(0))
                            } else {
                                expandVertically(
                                    animationSpec = tween(
                                        500,
                                        easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f),
                                    ),
                                ) + slideInVertically(
                                    animationSpec = tween(
                                        500,
                                        easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f),
                                    ),
                                    initialOffsetY = { -it / 2 },
                                ) + fadeIn(tween(300))
                            },
                            exit = if (reducedMotion) {
                                fadeOut(tween(0))
                            } else {
                                shrinkVertically(tween(250)) + fadeOut(tween(200))
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        top = if (badgeEmoji != null &&
                                            !pillBesideBadge
                                        ) {
                                            37.dp
                                        } else {
                                            4.dp
                                        },
                                        end = if (badgeEmoji != null &&
                                            pillBesideBadge
                                        ) {
                                            48.dp
                                        } else {
                                            0.dp
                                        },
                                    ),
                                horizontalArrangement = if (!isUser &&
                                    !pillBesideBadge
                                ) {
                                    Arrangement.Start
                                } else {
                                    Arrangement.End
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            // Opaque, like the models
                                            // segmented pill: the old
                                            // translucent start let the
                                            // page bleed through, and
                                            // the default TextButton
                                            // colour (primary) IS the
                                            // pill colour in dark
                                            // (pastel on pastel) and in
                                            // BLACK light (charcoal on
                                            // charcoal) — Copy/Quote
                                            // were invisible there.
                                            // Text takes the on-bubble
                                            // pairing instead.
                                            brush = Brush.linearGradient(
                                                colors = listOf(
                                                    androidx.compose.ui.graphics.lerp(
                                                        MaterialTheme.colorScheme
                                                            .primaryContainer,
                                                        Color.White,
                                                        0.16f,
                                                    ),
                                                    MaterialTheme.colorScheme
                                                        .primaryContainer,
                                                ),
                                            ),
                                        )
                                        .padding(horizontal = 4.dp),
                                ) {
                                    TextButton(
                                        onClick = {
                                            selectionToolbar.copySelection()
                                            clearSelection()
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme
                                                .colorScheme.onPrimaryContainer,
                                        ),
                                    ) { Text(stringResource(R.string.chat_msg_copy)) }
                                    TextButton(
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme
                                                .colorScheme.onPrimaryContainer,
                                        ),
                                        onClick = {
                                            if (selectionToolbar.copySelection()) {
                                                val excerpt = bubbleClipboard
                                                    .getText()?.text?.trim().orEmpty()
                                                if (excerpt.isNotEmpty()) {
                                                    onQuote(excerpt)
                                                }
                                            }
                                            clearSelection()
                                        },
                                    ) { Text(stringResource(R.string.chat_msg_quote)) }
                                }
                            }
                        }
                        // Reaction badge: one emoji per message — the
                        // user's reaction on an assistant bubble, the AI's
                        // reaction on a user bubble. Reference form
                        // (user, 2026-12-13): a light circular badge
                        // overlapping the bubble's bottom corner, ringed
                        // in the page background so it separates from
                        // the bubble, emoji centred inside. The circle
                        // is 32 dp; its centre sits 11 dp below the
                        // bubble's bottom edge (5 dp of overlap, like
                        // the reference) and its right edge 6 dp inside
                        // the bubble's end. The row reserves 33 dp
                        // below the bubble — more than the circle's
                        // lowest point even mid-pop (1.3x) — so the
                        // badge is never clipped by the next row. The
                        // invisible clickable stays 44 dp (WCAG 2.5.8).
                        // Tap re-opens the actions menu, whose row
                        // shows the current reaction highlighted;
                        // tapping that same emoji again removes it.
                        if (badgeEmoji != null) {
                            Row(
                                modifier = Modifier
                                    .align(
                                        if (isUser) {
                                            Alignment.TopEnd
                                        } else {
                                            Alignment.TopStart
                                        },
                                    )
                                    .width(bubbleWidthDp)
                                    .height(33.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Box(
                                    modifier = Modifier
                                        // Centre the 44 dp touch box 11 dp
                                        // below the bubble's bottom edge.
                                        .offset(y = (-11).dp)
                                        .size(44.dp)
                                        .graphicsLayer {
                                            scaleX = badgePop.value
                                            scaleY = badgePop.value
                                        }
                                        .clickable(interactionSource = null, indication = null,
                                            onClickLabel = stringResource(R.string.chat_reaction_change),
                                        ) {
                                            if (!selectionCoordinator
                                                    .consumeMenuSuppression()
                                            ) {
                                                actionsMenu = true
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .shadow(2.dp, CircleShape)
                                            .background(
                                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                                CircleShape,
                                            )
                                            .border(
                                                2.dp,
                                                MaterialTheme.colorScheme.background,
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = displayReaction(badgeEmoji, skinTone, heartColour),
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                lineHeight = 22.sp,
                                            ),
                                            fontSize = 17.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
            }
        }
        }
        // Full emoji picker ("+" in the quick row): the 7 fixed
        // first, then the broad extra set. Tapping any emoji
        // attaches it and closes both sheets. Only the 7 fixed have
        // a meaning the model is told about — the sheet says so.
        if (emojiPicker) {
            EmojiPickerSheet(
                skinTone = skinTone,
                heartColour = heartColour,
                onPick = { emoji ->
                    emojiPicker = false
                    actionsMenu = false
                    onSetReaction(emoji)
                },
                onDismiss = { emojiPicker = false },
            )
        }
    }
}

/**
 * The reply header above a reply bubble (reference photo 3): the
 * curved reply arrow and "You replied to <model>" — the model name
 * is the short name (e.g. LFM3), never "Muse". A reply to the user's
 * own message reads "You replied to yourself"; with no model name
 * on record it reads "You replied to the assistant". The header is a
 * full-width row aligned to the bubble's (right) edge, so it never
 * widens the bubble; the text truncates at 280 dp.
 */
@Composable
private fun ReplyHeader(ref: ReplyReference, onClick: () -> Unit) {
    val label = when {
        ref.role == ChatRoles.USER -> stringResource(R.string.chat_replied_to_self)
        ref.modelName != null -> stringResource(
            R.string.chat_replied_to_model,
            shortModelName(ref.modelName),
        )
        else -> stringResource(R.string.chat_replied_to_assistant)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tapping the header jumps to the quoted original
        // (user, 2026-12-14). Only the label itself is the
        // target, not the empty width beside it; no ripple.
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = remember {
                        MutableInteractionSource()
                    },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = stringResource(
                        R.string.chat_jump_to_replied,
                    ),
                ) { onClick() }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_reply),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 280.dp),
            )
        }
    }
    Spacer(Modifier.height(4.dp))
}

/**
 * The quoted original as a small nested card inside the reply bubble,
 * above the reply text. The card wears the original sender's colour:
 * the assistant's surface for assistant quotes; for own messages the
 * same accent lightened 20% toward white, so it reads as an inset
 * instead of disappearing into the bubble. The lightened accent keeps
 * onPrimaryContainer text readable on all eight accents (worst
 * 6.60:1, purple; measured), and the card text scales with the
 * font-size setting like the message text.
 */
@Composable
private fun ReplyQuoteCard(
    ref: ReplyReference,
    bubbleColor: Color,
    contentColor: Color,
    fontScale: Float,
    onClick: () -> Unit,
) {
    val isSelf = ref.role == ChatRoles.USER
    val cardColor = if (isSelf) {
        lighten(bubbleColor, 0.2f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val cardTextColor = if (isSelf) {
        contentColor
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(cardColor)
            // Tapping the quoted card jumps to the original
            // message (user, 2026-12-14); no ripple/box.
            .clickable(
                interactionSource = remember {
                    MutableInteractionSource()
                },
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(
                    R.string.chat_jump_to_replied,
                ),
            ) { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            // Same inline markdown as bubbles (bold/italic/code)
            // so excerpts never show raw ** markers; the stored
            // text, payload and copy stay plain markdown source.
            text = inlineAnnotated(ref.text.trim().replace("\n", " ")),
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = MaterialTheme.typography.bodySmall.fontSize * fontScale,
            ),
            color = cardTextColor,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The details line inside the message actions menu: date/time, model name,
 * token speed, token usage, reply duration, thinking tokens and the
 * sampling settings — only what is actually known. User messages
 * show date/time only (never the model name — the user is not
 * the model, user 2026-12-12); assistant messages keep it. There
 * is no per-user-message token
 * count in the data, so none is shown rather than invented. Token
 * usage is the turn's total (prompt + generated + thinking when
 * known); it is shown only when both prompt and completion counts
 * are known. Old messages with no metadata get the honest "no
 * details" line. The whole line — date/time/model included —
 * is Pro mode only (user, 2026-12-13); beginners see a clean
 * menu. First-token latency is never shown — non-streaming
 * chat has no first token, and 0 would be a lie. Context usage does
 * NOT go here: it lives in the more menu's context section. */
@Composable
private fun messageDetailsLine(message: ChatMessage): String {
    val dateFormat = remember {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
    }
    val parts = mutableListOf<String>()
    message.createdAtMs?.let { parts += dateFormat.format(Date(it)) }
    if (message.role == ChatRoles.ASSISTANT) {
        message.modelName?.let { parts += shortModelName(it) }
    }
    if (message.role == ChatRoles.ASSISTANT) {
        message.tokensPerSec?.takeIf { it > 0.0 }?.let {
            parts += stringResource(R.string.chat_details_speed, it)
        }
        // Recorded basis behind the rate: decode tokens over
        // decode seconds (elapsed below includes prefill), with
        // burst/sustained window label so unlike runs are not
        // compared as equals.
        val decodeTokens = message.decodeTokens
        val decodeSecs = message.decodeSecs
        if (decodeTokens != null && decodeTokens > 0 &&
            decodeSecs != null && decodeSecs > 0.0
        ) {
            parts += stringResource(
                R.string.chat_details_decode_basis,
                decodeTokens,
                decodeSecs,
                stringResource(
                    if (isSustainedDecode(decodeSecs)) {
                        R.string.chat_details_sustained
                    } else {
                        R.string.chat_details_burst
                    },
                ),
            )
        }
        val prompt = message.promptTokens
        val completion = message.completionTokens
        if (prompt != null && completion != null) {
            val total = prompt + completion + (message.thinkingTokens ?: 0L)
            parts += stringResource(R.string.chat_details_tokens, total)
        }
        message.elapsedSecs?.takeIf { it > 0.0 }?.let {
            parts += stringResource(R.string.chat_details_duration, it)
        }
        message.thinkingTokens?.takeIf { it > 0 }?.let {
            parts += stringResource(R.string.chat_details_thinking, it)
        }
        message.thinkingLevel?.takeIf { it.isNotBlank() }?.let { stored ->
            // Stored labels are canonical English native
            // levels ("Off", "XHigh"); show them in the
            // current app language. Legacy "budget:<tokens>"
            // labels from before native-only levels still
            // show as the app budget they were.
            val budgetTokens =
                com.vibelocal.app.core.ThinkingLevels.budgetLabelTokens(stored)
            if (budgetTokens != null) {
                parts += stringResource(
                    R.string.chat_details_thinking_budget,
                    "%,d".format(Locale.US, budgetTokens),
                )
            } else {
                val levelRes = thinkingLevelLabelRes(stored)
                val shown = if (levelRes != null) stringResource(levelRes) else stored
                parts += stringResource(R.string.chat_details_thinking_level, shown)
            }
        }
        // Prefill amount/time/speed — only the pieces the
        // server actually reported.
        val prefillPieces = listOfNotNull(
            message.prefillTokens?.takeIf { it > 0 }?.let { "$it tok" },
            message.prefillSecs?.takeIf { it > 0.0 }?.let {
                String.format(Locale.US, "%.1fs", it)
            },
            message.prefillTokensPerSec?.takeIf { it > 0.0 }?.let {
                String.format(Locale.US, "%.0f tok/s", it)
            },
        )
        if (prefillPieces.isNotEmpty()) {
            parts += stringResource(
                R.string.chat_details_prefill,
                prefillPieces.joinToString(" · "),
            )
        }
        // Threads the reply actually ran at — the first thing to
        // check when chat speed disagrees with the benchmark.
        message.nThreads?.takeIf { it > 0 }?.let { threads ->
            val batch = message.nThreadsBatch?.takeIf { it > 0 }
            val placementParts = listOfNotNull(
                when {
                    message.perfCores.isNullOrEmpty() ->
                        if (message.perfCores == null) {
                            stringResource(R.string.chat_details_placement_unknown)
                        } else {
                            stringResource(R.string.chat_details_no_core_mask)
                        }
                    else -> stringResource(
                        R.string.chat_details_cores,
                        message.perfCores.joinToString(","),
                    )
                },
                message.inferenceNice?.let {
                    stringResource(R.string.chat_details_nice, it)
                },
                when {
                    message.uiCores == null -> null
                    message.uiCores.isEmpty() ->
                        stringResource(R.string.chat_details_ui_cores_none)
                    else -> stringResource(
                        R.string.chat_details_ui_cores,
                        message.uiCores.joinToString(","),
                    )
                },
            )
            val placement = placementParts.joinToString("") { " · $it" }
            parts += if (batch != null && batch != threads) {
                stringResource(
                    R.string.chat_details_threads_batch, threads, batch, placement,
                )
            } else {
                stringResource(R.string.chat_details_threads, threads, placement)
            }
        }
        val draftRate = com.vibelocal.app.core.draftAcceptanceRate(
            message.draftTokens, message.draftAccepted,
        )
        if (draftRate != null && message.draftTokens != null &&
            message.draftAccepted != null
        ) {
            parts += stringResource(
                R.string.chat_details_draft,
                message.draftAccepted,
                message.draftTokens,
                (draftRate * 100).toInt(),
            )
        }
        val sampling = listOfNotNull(
            message.temperature?.let { formatSamplingNumber(it) },
            message.topP?.let { formatSamplingNumber(it) },
            message.topK?.toString(),
            message.repeatPenalty?.let { formatSamplingNumber(it) },
        )
        if (sampling.isNotEmpty()) {
            parts += stringResource(R.string.chat_details_sampling, sampling.joinToString("/"))
        }
    }
    return if (parts.isEmpty()) {
        stringResource(R.string.chat_details_no_data)
    } else {
        parts.joinToString(" · ")
    }
}

/** A sampling number with no trailing zeros: 0.7 stays "0.7", 1.12
 * stays "1.12" (one decimal would lose it). */
private fun formatSamplingNumber(value: Double): String =
    String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

/**
 * The free-RAM disc beside the ⋯ menu (user, 2026-12-13): no
 * Memory dialog — the disc itself shows the free gigabytes with
 * one decimal ("3.7"), live from the same poll that fed the
 * dialog, and tapping it lets a small label out below the disc
 * with the exact megabytes ("RAM free: 3361 MB"); tapping again
 * folds it back in. The label hangs below the top row without
 * pushing it (unbounded wrap, right edge on the disc's right
 * edge, growing leftward so it never leaves the screen).
 */
@Composable
private fun RamFreeDisc(
    availMb: Long?,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    glassBackdrop: GraphicsLayer? = null,
    glassBackdropOrigin: () -> Offset = { Offset.Zero },
    glassBackdropActive: Boolean = false,
) {
    val glass = rememberVibeGlass(bodyAlphaLight = 0.58f, bodyAlphaDark = 0.54f)
    val reducedMotion = rememberReducedMotion()
    val gbText = availMb?.let { String.format(Locale.US, "%.1f", it / 1024f) } ?: "–"
    val labelText = availMb?.let { stringResource(R.string.chat_ram_free, it) }
        ?: stringResource(R.string.chat_ram_free_unknown)
    Box(modifier = modifier.size(48.dp)) {
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .size(46.dp)
                .then(kimiSoftShadow(CircleShape, 8.dp))
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onToggle,
                )
                .semantics { contentDescription = labelText },
            shape = CircleShape,
            color = glass.container,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .vibeGlassBackdrop(
                        glassBackdrop,
                        glassBackdropOrigin,
                        glassBackdropActive,
                        CircleShape,
                        23.dp,
                    )
                    .vibeGlassSheen(glass, CircleShape)
                    .border(width = 0.75.dp, brush = glass.rim, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = gbText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = 52.dp)
                .wrapContentSize(align = Alignment.TopEnd, unbounded = true),
            enter = if (reducedMotion) {
                fadeIn(snap())
            } else {
                fadeIn(tween(180)) +
                    expandVertically(tween(220, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 2 }
            },
            exit = if (reducedMotion) {
                fadeOut(snap())
            } else {
                fadeOut(tween(140)) +
                    shrinkVertically(tween(180, easing = FastOutSlowInEasing)) +
                    slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { -it / 2 }
            },
        ) {
            Surface(
                modifier = Modifier
                    .then(kimiSoftShadow(RoundedCornerShape(999.dp), 8.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onToggle,
                    ),
                shape = RoundedCornerShape(999.dp),
                color = glass.container,
                shadowElevation = 0.dp,
            ) {
                Box(
                    modifier = Modifier
                        .vibeGlassSheen(glass, RoundedCornerShape(999.dp))
                        .border(
                            width = 0.75.dp,
                            brush = glass.rim,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = labelText,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * The temperature warning button: a red-hot Keyline thermometer
 * in the same 46 dp disc as the top buttons, beside the menu
 * button, catching fire — small flame tongues (the uiverse.io
 * selfish-starfish-81 form, drawn much smaller and lighter at
 * the user's request 2026-12-13) lick around the thermometer's
 * bulb and may poke slightly past the disc edge; the canvas is
 * only a little larger than the disc and nothing clips it.
 * Reduced motion: the flames stand still; the red thermometer
 * is the static cue, so the warning still reads with motion off.
 */
@Composable
private fun TempWarningButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassBackdrop: GraphicsLayer? = null,
    glassBackdropOrigin: () -> Offset = { Offset.Zero },
    glassBackdropActive: Boolean = false,
) {
    val glass = rememberVibeGlass(bodyAlphaLight = 0.58f, bodyAlphaDark = 0.54f)
    val reducedMotion = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val animationsVisible = LocalVibeAnimationsVisible.current
    // Infinite transition only while the flame can be seen;
    // backgrounded/reduced = still flames, warning still
    // reads from the red thermometer.
    val t = if (reducedMotion || !resumed || !animationsVisible) {
        0.18f
    } else {
        val transition = rememberInfiniteTransition(label = "temp-fire")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "temp-fire-phase",
        )
        phase
    }
    val desc = stringResource(R.string.chat_temp_warning_desc)
    Box(
        modifier = modifier
            .size(46.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = glass.container,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .vibeGlassBackdrop(
                        glassBackdrop,
                        glassBackdropOrigin,
                        glassBackdropActive,
                        CircleShape,
                        23.dp,
                    )
                    .vibeGlassSheen(glass, CircleShape),
            )
        }
        // Slightly larger than the disc: flame tips may poke out.
        Canvas(modifier = Modifier.size(58.dp)) {
            val cx = size.width / 2f
            val baseY = size.height * 0.82f
            val sway = sin(t * 6.28318f)
            // Faint warm glow behind the bulb.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF9A3C).copy(alpha = 0.22f),
                        Color(0xFFFF9A3C).copy(alpha = 0f),
                    ),
                    center = Offset(cx, baseY - size.height * 0.10f),
                    radius = size.width * 0.30f,
                ),
                radius = size.width * 0.30f,
                center = Offset(cx, baseY - size.height * 0.10f),
            )
            // Small side tongues first, centre tongue behind bulb.
            drawPath(
                flamePath(
                    cx - size.width * 0.20f, baseY,
                    size.width * 0.20f, size.height * 0.30f,
                    sway = -sway * size.width * 0.02f,
                ),
                color = Color(0xFFFF8A2A).copy(alpha = 0.60f),
            )
            drawPath(
                flamePath(
                    cx + size.width * 0.20f, baseY,
                    size.width * 0.20f, size.height * 0.30f,
                    sway = sway * size.width * 0.02f,
                ),
                color = Color(0xFFFF8A2A).copy(alpha = 0.60f),
            )
            val breathe = 1f + 0.06f * sin(t * 6.28318f * 2f)
            drawPath(
                flamePath(
                    cx, baseY,
                    size.width * 0.26f, size.height * 0.38f * breathe,
                    sway = sway * size.width * 0.025f,
                ),
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFB25E), Color(0xFFF97316)),
                    startY = baseY - size.height * 0.38f,
                    endY = baseY,
                ),
            )
        }
        // The red-hot thermometer itself, on top of the flames.
        Icon(
            painter = painterResource(R.drawable.ic_keyline_thermometer),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A teardrop flame: pointed tip leaning by [sway], round base
 * sitting on [baseY]. */
private fun flamePath(
    cx: Float,
    baseY: Float,
    width: Float,
    height: Float,
    sway: Float,
): Path = Path().apply {
    val tipX = cx + sway
    val tipY = baseY - height
    moveTo(tipX, tipY)
    cubicTo(
        cx + width * 0.52f, baseY - height * 0.55f,
        cx + width * 0.50f, baseY - height * 0.12f,
        cx, baseY,
    )
    cubicTo(
        cx - width * 0.50f, baseY - height * 0.12f,
        cx - width * 0.52f, baseY - height * 0.55f,
        tipX, tipY,
    )
    close()
}

/**
 * The reply chip, the composer's top section (reference photo 2): an
 * inner card a step darker than the composer surface, with the sender
 * label ("Replying to Muse" / "Replying to you") above the one-line
 * truncated quote and the X at the right. The quote is prepended to
 * the next send as a `> quote` block; the chip only marks what will
 * be quoted. No icon: the photo shows label + quote only.
 */
@Composable
private fun ReplyChip(
    target: ReplyReference,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (target.role == ChatRoles.USER) {
                            R.string.chat_replying_to_you
                        } else {
                            R.string.chat_replying_to_muse
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = inlineAnnotated(target.text.trim().replace("\n", " ")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.size(28.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_x),
                        contentDescription = stringResource(R.string.chat_reply_cancel),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Quick-reaction row (Telegram-style pill): the 7 fixed emoji in
 * [quickRowOrder] plus a "+" that opens the full picker. Tapping an
 * emoji attaches it; tapping the one already on the message removes
 * it (the toggle lives in ChatViewModel.setReaction). The current
 * reaction shows with a primaryContainer disc behind it. Each cell
 * is a 44 dp touch target by default (WCAG 2.5.8 heuristic);
 * 8 x 44 dp = 352 dp fits the 358 dp the sheet has at 390 px wide.
 * In the anchored menu `itemSize` is 32 dp instead: 8 x 32 = 256 dp
 * + padding fits the dropdown's 280 dp cap. Emoji and "+" scale
 * with the cell (x0.55: 24 dp/sp at 44 dp, 17.6 at 32 dp).
 */
@Composable
private fun QuickReactionRow(
    quickRowOrder: List<String>,
    currentReaction: String?,
    skinTone: Int,
    heartColour: String,
    onSetReaction: (String?) -> Unit,
    onOpenEmojiPicker: () -> Unit,
    modifier: Modifier = Modifier,
    itemSize: Dp = 44.dp,
) {
    val emojiSize = itemSize * 0.55f
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (emoji in quickRowOrder) {
                val selected = currentReaction == emoji
                Box(
                    modifier = Modifier
                        .size(itemSize)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable(interactionSource = null, indication = null,
                            onClickLabel = stringResource(
                                if (selected) {
                                    R.string.chat_reaction_remove
                                } else {
                                    R.string.chat_reaction_add
                                },
                            ),
                        ) { onSetReaction(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = displayReaction(emoji, skinTone, heartColour),
                        style = MaterialTheme.typography.bodyLarge,
                        fontSize = emojiSize.value.sp,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(itemSize)
                    .clip(CircleShape)
                    .clickable(interactionSource = null, indication = null,
                        onClickLabel = stringResource(R.string.chat_reaction_more),
                    ) { onOpenEmojiPicker() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_plus),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(emojiSize),
                )
            }
        }
    }
}

/**
 * Allow / Deny row for a parked web action, shared by the
 * inline row under the streaming bubble and the bottom
 * review card so both always offer the same choices.
 * The chevron beside Allow opens the one extra option,
 * Always allow, which saves the grant for later web
 * searches/fetches (Connectors can turn it back off).
 */
@Composable
private fun ToolApprovalActions(
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onAlwaysAllow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var optionsOpen by remember { mutableStateOf(false) }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDeny) {
            Text(stringResource(R.string.chat_phone_control_deny))
        }
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = onAllow) {
            Text(stringResource(R.string.chat_phone_control_allow))
        }
        Box {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = stringResource(
                            R.string.chat_tool_allow_options,
                        ),
                    ) { optionsOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        R.drawable.ic_keyline_chevron_down,
                    ),
                    contentDescription = stringResource(
                        R.string.chat_tool_allow_options,
                    ),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            VibeDropdownMenu(
                expanded = optionsOpen,
                onDismissRequest = { optionsOpen = false },
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                R.string.chat_tool_always_allow,
                            ),
                        )
                    },
                    onClick = {
                        optionsOpen = false
                        onAlwaysAllow()
                    },
                )
            }
        }
    }
}

/**
 * Bottom review card for a parked web action, like the
 * reference task card above the composer: collapsed it
 * only says a task needs review; tapping it expands the
 * details upward from the same card, with Allow / Deny
 * (and Always allow behind the chevron beside Allow).
 * The same choices also sit inline under the streaming
 * bubble; either place resolves the one parked request.
 */
@Composable
private fun WebApprovalReviewCard(
    pending: ToolConfirmationGate.Pending,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onAlwaysAllow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(pending.description) {
        mutableStateOf(false)
    }
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, shape)
            .clip(shape)
            .clickable(
                interactionSource = remember {
                    MutableInteractionSource()
                },
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(
                    R.string.chat_tool_review,
                ),
            ) { expanded = !expanded },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .animateContentSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.chat_tool_review_title,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.chat_tool_review),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painter = painterResource(
                        R.drawable.ic_keyline_chevron_down,
                    ),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            rotationZ = if (expanded) 0f else 180f
                        },
                )
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        R.string.chat_web_confirm_title,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.chat_phone_control_body,
                        pending.description,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(6.dp))
                ToolApprovalActions(
                    onDeny = onDeny,
                    onAllow = onAllow,
                    onAlwaysAllow = onAlwaysAllow,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Full emoji picker: the 7 fixed first, then the broad extra set
 * (see EXTRA_REACTIONS). 44 dp cells, adaptive grid. The note under
 * the title is honest on purpose: only the 7 fixed have a meaning
 * the model is told about; anything else is sent to the model as
 * the raw character, and the UI promises nothing about whether the
 * model understands it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiPickerSheet(
    skinTone: Int,
    heartColour: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_reaction_picker_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                text = stringResource(R.string.chat_reaction_picker_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 44.dp),
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val all = (QUICK_REACTIONS + EXTRA_REACTIONS).distinct()
                items(all) { emoji ->
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(interactionSource = null, indication = null,
                                onClickLabel = stringResource(R.string.chat_reaction_add),
                            ) { onPick(emoji) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = displayReaction(emoji, skinTone, heartColour),
                            style = MaterialTheme.typography.bodyLarge,
                            fontSize = 24.sp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Long-press message actions, as a small floating dropdown card
 * anchored to the pressed bubble (photo 2: rounded, soft shadow,
 * icon + label rows) — NOT a bottom sheet. The quick-reaction row
 * sits at the TOP (Telegram-style pill row, 7 fixed + "+"), then
 * the small muted "Message actions" header, then Reply, Copy,
 * Edit (user), Regenerate (both sides), Branch, Delete in red.
 * Copy and Delete were the old menu; Reply and Branch are new;
 * Edit and Regenerate moved here from the old menu unchanged.
 * Assistant messages get the reaction row; user messages do not —
 * the AI reacts to those instead.
 *
 * The row uses 32 dp cells (8 x 32 = 256 dp + padding fits the
 * dropdown's 280 dp cap). The full emoji picker ("+") stays a
 * sheet: it is a grid to browse, not a menu.
 */
/**
 * Chat-wide text-selection coordinator. Each bubble owns its
 * SelectionContainer, so without this a selection could only
 * be dismissed from its own message: tapping another message,
 * the composer or the top bar left the handles up. The bubble
 * holding the selection registers its clear action and its
 * window bounds; the chat root observes taps (never consuming
 * them) and clears when one lands outside those bounds.
 * Clearing that way suppresses a message menu from the same
 * tap — the tap's job was dismissal — while every other
 * control the tap hit still works. Registering a new
 * selection clears the previous one, so handles never stack
 * on two messages.
 */
@Stable
private class MessageSelectionCoordinator {
    private var owner: Any? = null
    private var clearActive: (() -> Unit)? = null
    // Provider, not a snapshot: read at tap time so the bounds
    // are fresh even after scrolling with a selection up, and
    // no state write happens per scroll frame.
    private var activeBounds: (() -> Rect?)? = null
    private var suppressMenuUntilMs = 0L

    fun register(owner: Any, clear: () -> Unit, bounds: () -> Rect?) {
        if (this.owner != null && this.owner !== owner) {
            clearActive?.invoke()
        }
        this.owner = owner
        clearActive = clear
        activeBounds = bounds
    }

    fun unregister(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            clearActive = null
            activeBounds = null
        }
    }

    fun clearIfTapOutside(windowPosition: Offset) {
        val clear = clearActive ?: return
        val bounds = activeBounds?.invoke() ?: return
        if (bounds.contains(windowPosition)) return
        owner = null
        clearActive = null
        activeBounds = null
        suppressMenuUntilMs = SystemClock.elapsedRealtime() + 300L
        clear.invoke()
    }

    /** True once, for the menu click of the dismissing tap. */
    fun consumeMenuSuppression(): Boolean {
        if (SystemClock.elapsedRealtime() > suppressMenuUntilMs) {
            return false
        }
        suppressMenuUntilMs = 0L
        return true
    }
}

/** Captures SelectionContainer's copy callback so the selection
 * action row can Copy the selected part, or Quote it (copy, then
 * read the excerpt back from the clipboard — the toolbar API does
 * not hand over the selected text directly). */
@Stable
private class SelectionActionToolbar : TextToolbar {
    var hasSelection by mutableStateOf(false)
        private set
    private var onCopyRequested: (() -> Unit)? = null

    override val status: TextToolbarStatus
        get() = if (hasSelection) {
            TextToolbarStatus.Shown
        } else {
            TextToolbarStatus.Hidden
        }

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        this.onCopyRequested = onCopyRequested
        hasSelection = onCopyRequested != null
    }

    override fun hide() {
        hasSelection = false
        onCopyRequested = null
    }

    fun copySelection(): Boolean {
        val copy = onCopyRequested ?: return false
        copy()
        return true
    }
}

@Composable
private fun MessageActionsMenu(
    detailsLine: String?,
    isUser: Boolean,
    isError: Boolean,
    showReactions: Boolean = false,
    quickRowOrder: List<String> = QUICK_REACTIONS,
    currentReaction: String? = null,
    skinTone: Int = 0,
    heartColour: String = "❤️",
    onSetReaction: (String?) -> Unit = {},
    onOpenEmojiPicker: () -> Unit = {},
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onBranch: () -> Unit,
    onDelete: () -> Unit,
) {
    VibeDropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
    ) {
        // Quick reactions sit above the title: the first thing
        // a long-press shows on an assistant message is the row
        // (reference screenshot), the actions follow below it.
        if (showReactions) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                QuickReactionRow(
                    quickRowOrder = quickRowOrder,
                    currentReaction = currentReaction,
                    skinTone = skinTone,
                    heartColour = heartColour,
                    onSetReaction = onSetReaction,
                    onOpenEmojiPicker = onOpenEmojiPicker,
                    itemSize = 32.dp,
                )
            }
        }
        // Small muted header, like the per-chat menu's date header.
        Text(
            text = stringResource(R.string.chat_msg_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_msg_reply)) },
            onClick = onReply,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_message_square),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_msg_copy)) },
            onClick = onCopy,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_copy),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        if (isUser) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_msg_edit)) },
                onClick = onEdit,
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_pen_line),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
            )
        }
        if (!isError) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_msg_regenerate)) },
                onClick = onRegenerate,
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_refresh_cw),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_msg_branch)) },
            onClick = onBranch,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_git_branch),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_msg_delete)) },
            onClick = onDelete,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_bin),
                    contentDescription = null,
                )
            },
            colors = MenuDefaults.itemColors(
                textColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error,
            ),
        )
        // Message info inside the panel (user, 2026-12-13):
        // date/model/tokens/speed/sampling sit here, muted,
        // under a hairline — Pro mode only, whole line
        // including date/time/model (user, 2026-12-13).
        if (detailsLine != null) {
        val detailsClipboard = LocalClipboardManager.current
        val detailsContext = LocalContext.current
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(0.5.dp)
                .background(hairlineColor()),
        )
        // Tap the details to copy them (user, 2026-12-14) —
        // the whole line, exactly as shown, with a toast so
        // the tap is never silent. No indication box/ripple,
        // like everywhere else in the app.
        Text(
            text = detailsLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .widthIn(max = 260.dp)
                // A one-line details string was a ~36 dp tall
                // target; 48 dp is the tappable floor the rest
                // of the menu rows already meet.
                .heightIn(min = 48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.chat_details_copy),
                ) {
                    detailsClipboard.setText(AnnotatedString(detailsLine))
                    Toast.makeText(
                        detailsContext,
                        R.string.common_copied,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        }
    }
}

/** The assistant avatar: the VL mark in a circle, theme-matched —
 * accent bubble ground, mark in the on-bubble colour — so it
 * follows the user's accent instead of a fixed brand field. */
@Composable
private fun AssistantAvatar(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            colorFilter = ColorFilter.tint(
                MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            modifier = Modifier.size(size * 1.25f),
        )
    }
}

/**
 * Streaming reply content, split at the last finished paragraph:
 * the prefix renders through the ordinary (cached) path with a
 * string that only changes when a new paragraph completes, so
 * Compose skips it entirely on most publishes — no recompose, no
 * re-measure of finished blocks. Only the live tail re-renders.
 * A blank line flushes every block type the parser knows, so the
 * split renders identically to parsing the whole text; the 4 dp
 * column gap matches the block gap inside [MessageContent].
 */
@Composable
private fun StreamingMessageContent(
    text: String,
    fontScale: Float,
    onShareText: (String) -> Unit,
    tableFadeColor: Color,
) {
    val cut = remember(text) { MarkdownCache.streamingCut(text) }
    // Keyed by cut alone: while the tail grows, the prefix string
    // object is reused, not re-copied per publish.
    val prefix = remember(cut) {
        if (cut > 0) text.substring(0, cut) else ""
    }
    val tail = remember(text, cut) { text.substring(cut) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (prefix.isNotEmpty()) {
            MessageContent(
                text = prefix,
                fontScale = fontScale,
                onShareText = onShareText,
                tableFadeColor = tableFadeColor,
            )
        }
        if (tail.isNotEmpty()) {
            MessageContent(
                text = tail,
                fontScale = fontScale,
                onShareText = onShareText,
                streaming = true,
                tableFadeColor = tableFadeColor,
            )
        }
    }
}

/** One markdown block, wrapped in the Cascade reveal only
 * while a reveal is actually running ([elapsedMs] non-null).
 * At rest the content renders directly — no extra Box per
 * block for every bubble scrolling into view. */
@Composable
private fun CascadeMaybe(
    index: Int,
    elapsedMs: Float?,
    content: @Composable () -> Unit,
) {
    if (elapsedMs == null) {
        content()
    } else {
        CascadeUnit(index = index, elapsedMs = elapsedMs, content = content)
    }
}

/** Renders plain text with ``` fenced code blocks kept as monospace blocks. */
/**
 * Renders a Markdown subset, hand-rolled (no library): fenced code
 * blocks, headers (#/##/###), bullet and numbered lists, tables
 * (sideways-scrolling grid, long ones behind See more opening a
 * full-screen view), and inline
 * bold (**x**), italic (*x* / _x_) and inline code (`x`). Links are
 * deliberately NOT rendered as clickable in v1 — a URL stays plain
 * text (copyable via long-press) until click handling is added.
 */
@Composable
private fun MessageContent(
    text: String,
    fontScale: Float,
    onShareText: (String) -> Unit,
    streaming: Boolean = false,
    revealKey: String? = null,
    onRevealFinished: () -> Unit = {},
    // The bubble colour behind a table, for its right-edge
    // scroll fade. Transparent = no fade.
    tableFadeColor: Color = Color.Transparent,
) {
    // Cascade reveal only for a just-landed reply. History,
    // user and error bubbles (the overwhelming majority, and
    // every bubble entering during a scroll) skip the clock,
    // its effects and the per-block wrapper entirely — they
    // used to pay for all three to render instantly anyway.
    if (revealKey == null) {
        MessageContentBlocks(
            text = text,
            fontScale = fontScale,
            onShareText = onShareText,
            streaming = streaming,
            cascadeElapsed = null,
            tableFadeColor = tableFadeColor,
        )
    } else {
        // Blocks fade/rise in a quick stagger (see
        // GenerativeLoaders). The full reply is laid out from
        // the first frame — honest reveal of a finished reply,
        // not fake streaming. Reduced motion = instant inside
        // the clock.
        val cascadeElapsed = rememberCascadeElapsedMs(
            enabled = true,
            key = revealKey,
            onFinished = onRevealFinished,
        )
        MessageContentBlocks(
            text = text,
            fontScale = fontScale,
            onShareText = onShareText,
            streaming = streaming,
            cascadeElapsed = cascadeElapsed,
            tableFadeColor = tableFadeColor,
        )
    }
}

/**
 * First strong character decides paragraph direction, matching
 * TextDirection.Content in the typography: Persian/Arabic text
 * is RTL even inside the always-LTR layout, English, numbers
 * and model names stay LTR.
 */
private fun isRtlText(text: String): Boolean {
    for (ch in text) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
            -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return false
}

@Composable
private fun MessageContentBlocks(
    text: String,
    fontScale: Float,
    onShareText: (String) -> Unit,
    streaming: Boolean,
    // Null = no reveal: blocks render directly, no wrapper.
    cascadeElapsed: Float?,
    tableFadeColor: Color,
) {
    val parsed = remember(text, streaming) {
        if (streaming) {
            MarkdownCache.parseStreaming(text)
        } else {
            MarkdownCache.parse(text)
        }
    }
    val segments = parsed.first
    val parsedBlocks = parsed.second
    var cascadeUnit = 0
    // The font-size setting scales the base size; headers and code
    // scale by the same factor, so the hierarchy keeps its proportions.
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontScale,
    )
    // Intrinsic width: the column is as wide as its widest
    // block, so fillMaxWidth paragraphs right-align Persian
    // inside the bubble without stretching every bubble to
    // the 320 dp cap.
    Column(
        modifier = Modifier.width(IntrinsicSize.Max),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((segmentIndex, segment) in segments.withIndex()) {
            val (isCode, content) = segment
            if (isCode) {
                CascadeMaybe(index = cascadeUnit++, elapsedMs = cascadeElapsed) {
                    CodeBlock(content = content, fontScale = fontScale, onShareText = onShareText)
                }
            } else {
                for (block in parsedBlocks[segmentIndex]) {
                    when (block) {
                        is MarkdownBlock.Header -> {
                            val style = when (block.level) {
                                1 -> MaterialTheme.typography.titleLarge
                                2 -> MaterialTheme.typography.titleMedium
                                else -> MaterialTheme.typography.titleSmall
                            }
                            CascadeMaybe(index = cascadeUnit++, elapsedMs = cascadeElapsed) {
                                Text(
                                    text = remember(block.text) { MarkdownCache.annotated(block.text) },
                                    style = style.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = style.fontSize * fontScale,
                                    ),
                                    // Full bubble width: a short
                                    // Persian header right-aligns,
                                    // English stays left.
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        is MarkdownBlock.List -> {
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                for (item in block.items) {
                                    CascadeMaybe(index = cascadeUnit++, elapsedMs = cascadeElapsed) {
                                        // RTL item: marker sits at
                                        // the right, where the text
                                        // starts; LTR item keeps
                                        // marker left. The bubble
                                        // itself never mirrors.
                                        if (isRtlText(item.text)) {
                                            Row {
                                                Text(
                                                    text = remember(item.text) { MarkdownCache.annotated(item.text) },
                                                    style = bodyStyle,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    text = item.marker,
                                                    style = bodyStyle.copy(
                                                        textDirection = TextDirection.Ltr,
                                                    ),
                                                    textAlign = TextAlign.Right,
                                                    modifier = Modifier.width(24.dp),
                                                )
                                            }
                                        } else {
                                            Row {
                                                Text(
                                                    text = item.marker,
                                                    style = bodyStyle,
                                                    modifier = Modifier.width(24.dp),
                                                )
                                                Text(
                                                    text = remember(item.text) { MarkdownCache.annotated(item.text) },
                                                    style = bodyStyle,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        is MarkdownBlock.Table -> {
                            CascadeMaybe(index = cascadeUnit++, elapsedMs = cascadeElapsed) {
                                MarkdownTableView(
                                    table = block.table,
                                    fontScale = fontScale,
                                    bodyStyle = bodyStyle,
                                    fadeColor = tableFadeColor,
                                )
                            }
                        }
                        is MarkdownBlock.Paragraph -> {
                            CascadeMaybe(index = cascadeUnit++, elapsedMs = cascadeElapsed) {
                                Text(
                                    text = remember(block.text) { MarkdownCache.annotated(block.text) },
                                    style = bodyStyle,
                                    // Full bubble width so a short
                                    // Persian paragraph right-aligns
                                    // instead of hugging the left
                                    // edge of the assistant bubble.
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A markdown table as a sideways-scrolling grid inside the
 * bubble at its normal width (user, 2026-12-14, ChatGPT
 * reference): header row, hairline row dividers, cells never
 * wrap, the right edge fades while more columns sit off-screen.
 * A long table collapses to its first rows behind a See more
 * pill; the pill opens the full-screen table view (X to close,
 * both scroll directions, header pinned).
 */
private const val TABLE_COLLAPSED_ROWS = 8
private const val TABLE_LONG_ROWS = 10

@Composable
private fun MarkdownTableView(
    table: MarkdownTableData,
    fontScale: Float,
    bodyStyle: TextStyle,
    fadeColor: Color,
) {
    val contentColor = LocalContentColor.current
    val columnWidths = remember(table, fontScale) {
        tableColumnWidths(table, fontScale)
    }
    val totalWidth = columnWidths.fold(0.dp) { acc, w -> acc + w }
    val long = table.rows.size > TABLE_LONG_ROWS
    var fullScreen by remember { mutableStateOf(false) }
    if (fullScreen) {
        FullScreenTable(
            table = table,
            fontScale = fontScale,
            bodyStyle = bodyStyle,
            columnWidths = columnWidths,
            totalWidth = totalWidth,
            onClose = { fullScreen = false },
        )
    }
    BoxWithConstraints {
        val viewportWidth = minOf(totalWidth, maxWidth)
        Column(
            modifier = Modifier
                .width(viewportWidth)
                .clip(RoundedCornerShape(12.dp))
                .background(contentColor.copy(alpha = 0.04f)),
        ) {
            val scrollState = rememberScrollState()
            // IntrinsicSize.Min bounds the Box height to the
            // table's, so the fade's fillMaxHeight spans every
            // row (inside a LazyColumn item it otherwise
            // collapses to its 44 dp minimum).
            Box(modifier = Modifier.height(IntrinsicSize.Min)) {
                Column(
                    modifier = Modifier
                        .width(viewportWidth)
                        .horizontalScroll(scrollState),
                ) {
                    Column(modifier = Modifier.width(totalWidth)) {
                        TableRow(
                            cells = table.headers,
                            alignments = table.alignments,
                            columnWidths = columnWidths,
                            style = bodyStyle.copy(fontWeight = FontWeight.Medium),
                            header = true,
                        )
                        val visibleRows = if (long) {
                            table.rows.take(TABLE_COLLAPSED_ROWS)
                        } else {
                            table.rows
                        }
                        for (row in visibleRows) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(contentColor.copy(alpha = 0.14f)),
                            )
                            TableRow(
                                cells = row,
                                alignments = table.alignments,
                                columnWidths = columnWidths,
                                style = bodyStyle,
                                header = false,
                            )
                        }
                    }
                }
                // Off-screen columns hint: fade the right edge
                // into the bubble while the table can scroll on.
                if (scrollState.canScrollForward &&
                    fadeColor != Color.Transparent
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(28.dp)
                            .heightIn(min = 44.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        fadeColor.copy(alpha = 0f),
                                        fadeColor,
                                    ),
                                ),
                            ),
                    )
                }
            }
            if (long) {
                Box(modifier = Modifier.padding(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                BorderStroke(
                                    0.5.dp,
                                    contentColor.copy(alpha = 0.16f),
                                ),
                                RoundedCornerShape(50),
                            )
                            .clickable(
                                interactionSource = remember {
                                    MutableInteractionSource()
                                },
                                indication = null,
                            ) { fullScreen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_table_see_more),
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/** One grid row: fixed column widths, cells never wrap. */
@Composable
private fun TableRow(
    cells: List<String>,
    alignments: List<TableAlignment>,
    columnWidths: List<Dp>,
    style: TextStyle,
    header: Boolean,
) {
    val contentColor = LocalContentColor.current
    Row(
        modifier = if (header) {
            Modifier.background(contentColor.copy(alpha = 0.06f))
        } else {
            Modifier
        },
    ) {
        for ((col, cell) in cells.withIndex()) {
            Text(
                text = remember(cell) { MarkdownCache.annotated(cell) },
                style = style,
                textAlign = when (alignments.getOrElse(col) {
                    TableAlignment.LEFT
                }) {
                    // Physical, not Start/End: Start/End flip
                    // with the cell paragraph, so a Persian
                    // left-aligned column rendered right and a
                    // right-aligned column rendered left.
                    TableAlignment.LEFT -> TextAlign.Left
                    TableAlignment.CENTER -> TextAlign.Center
                    TableAlignment.RIGHT -> TextAlign.Right
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .width(columnWidths[col])
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * The full-screen table (user screenshot, 2026-12-14): X disc
 * and "Table" title, header row pinned, the grid scrolls both
 * ways. Page colours, not bubble colours.
 */
@Composable
private fun FullScreenTable(
    table: MarkdownTableData,
    fontScale: Float,
    bodyStyle: TextStyle,
    columnWidths: List<Dp>,
    totalWidth: Dp,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier.padding(
                        start = 12.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 8.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(
                                BorderStroke(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.2f),
                                ),
                                CircleShape,
                            )
                            .clickable(
                                interactionSource = remember {
                                    MutableInteractionSource()
                                },
                                indication = null,
                                onClickLabel = stringResource(
                                    R.string.common_close,
                                ),
                            ) { onClose() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_x),
                            contentDescription = stringResource(
                                R.string.common_close,
                            ),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.chat_table_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = MaterialTheme.typography.titleLarge
                                .fontSize * fontScale,
                        ),
                    )
                }
                val horizontal = rememberScrollState()
                val vertical = rememberScrollState()
                val dividerColor = MaterialTheme.colorScheme.onBackground
                    .copy(alpha = 0.14f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(horizontal),
                ) {
                    Column(
                        modifier = Modifier
                            .width(totalWidth)
                            .fillMaxHeight(),
                    ) {
                        TableRow(
                            cells = table.headers,
                            alignments = table.alignments,
                            columnWidths = columnWidths,
                            style = bodyStyle.copy(
                                fontWeight = FontWeight.Medium,
                            ),
                            header = true,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(dividerColor),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(vertical),
                        ) {
                            for ((rowIndex, row) in table.rows.withIndex()) {
                                if (rowIndex > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.5.dp)
                                            .background(dividerColor),
                                    )
                                }
                                TableRow(
                                    cells = row,
                                    alignments = table.alignments,
                                    columnWidths = columnWidths,
                                    style = bodyStyle,
                                    header = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Column widths from the widest cell, estimated per character
 * class at the 14.5 sp body size (Poppins Light) and scaled by
 * the font-size setting — measuring every cell of a 25x15
 * table on each streamed token would cost more than the grid
 * is worth, and the estimate only ever grows as rows land.
 * Inline markers (** `) do not count toward the width.
 */
private fun tableColumnWidths(
    table: MarkdownTableData,
    fontScale: Float,
): List<Dp> {
    fun plain(cell: String): String =
        BR_TAG.replace(cell.replace("**", "").replace("`", ""), " ").trim()
    fun estimate(text: String, header: Boolean): Float {
        var width = 0f
        for (ch in text) {
            width += when {
                ch.isDigit() -> 8.4f
                ch.isUpperCase() -> 9.6f
                ch == ' ' -> 3.8f
                ch in ".,:;'" -> 3.8f
                ch in "-_/()|+" -> 5.0f
                ch == '%' -> 12.0f
                else -> 7.4f
            }
        }
        return width * if (header) 1.05f else 1f
    }
    return table.headers.indices.map { col ->
        var widest = estimate(plain(table.headers[col]), header = true)
        for (row in table.rows) {
            widest = maxOf(widest, estimate(plain(row[col]), header = false))
        }
        (widest * fontScale + 24f).dp.coerceIn(60.dp, 260.dp)
    }
}

/**
 * A fenced code block with Copy / Share actions (spec §2.2: code
 * output ships with copy/download/print; on a phone Share is the
 * download/print equivalent — there is no printer to send it to).
 */
@Composable
private fun CodeBlock(content: String, fontScale: Float, onShareText: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = MaterialTheme.shapes.small,
            )
            .padding(8.dp),
    ) {
        Row {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(content))
                copied = true
            }) {
                // Text swap Copy -> Copied (220/160 ms ease-out-quint),
                // widest label reserved so Share does not shift.
                SwapText(
                    label = stringResource(
                        if (copied) R.string.chat_code_copied else R.string.chat_code_copy,
                    ),
                    reserveLabels = listOf(
                        stringResource(R.string.chat_code_copy),
                        stringResource(R.string.chat_code_copied),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = { onShareText(content) }) {
                Text(stringResource(R.string.chat_code_share))
            }
        }
        Text(
            text = content,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontScale,
                // Code is LTR even when a Persian comment
                // opens the block.
                textDirection = TextDirection.Ltr,
            ),
            textAlign = TextAlign.Left,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Bounded parse cache: scrolling a bubble back into view
 * reuses its fence/block split and inline annotations instead
 * of re-parsing on the main thread mid-scroll. Keyed by the
 * text itself; the caps bound retained strings. */
private object MarkdownCache {
    // Sized for a busy chat scrolled end to end during
    // generation: at 96 parsed messages a long history
    // evicted entries the user was about to scroll back
    // into, re-parsing them mid-scroll on the efficiency
    // cores. Retained strings are a few hundred KB total.
    private const val MAX_PARSED = 192
    private const val MAX_ANNOTATED = 512
    private val parsed = object :
        LinkedHashMap<String, Pair<List<Pair<Boolean, String>>, List<List<MarkdownBlock>>>>(
            16, 0.75f, true,
        ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<
                String,
                Pair<List<Pair<Boolean, String>>, List<List<MarkdownBlock>>>,
                >?,
        ): Boolean = size > MAX_PARSED
    }
    private val annotated = object :
        LinkedHashMap<String, AnnotatedString>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, AnnotatedString>?,
        ): Boolean = size > MAX_ANNOTATED
    }

    @Synchronized
    fun parse(
        text: String,
    ): Pair<List<Pair<Boolean, String>>, List<List<MarkdownBlock>>> =
        parsed.getOrPut(text) {
            val segments = splitCodeFences(text)
            segments to segments.map { (isCode, content) ->
                if (isCode) emptyList() else splitMarkdownBlocks(content)
            }
        }

    @Synchronized
    fun annotated(text: String): AnnotatedString =
        annotated.getOrPut(text) { inlineAnnotated(text) }

    private fun parseDirect(
        text: String,
    ): Pair<List<Pair<Boolean, String>>, List<List<MarkdownBlock>>> {
        val segments = splitCodeFences(text)
        return segments to segments.map { (isCode, content) ->
            if (isCode) emptyList() else splitMarkdownBlocks(content)
        }
    }

    /**
     * Streaming parse: the reply grows by a few characters per
     * publish (~10/s), so re-parsing the whole text each time —
     * and retaining up to [MAX_PARSED] full-length prefixes in
     * the cache — is O(n^2) work and GC churn competing with
     * inference. Everything before the last blank line outside
     * a code fence is finished prose: parse that prefix once
     * (cached, it only changes when a new paragraph completes)
     * and re-parse only the live tail. Rendering is identical:
     * a blank line flushes every block type the parser knows.
     */
    /**
     * Index just past the last blank line outside a code fence:
     * everything before it is finished prose that will never
     * change again, everything after is the live tail. 0 when
     * nothing is finished yet.
     */
    fun streamingCut(text: String): Int {
        var inFence = false
        var cut = 0
        var idx = 0
        while (idx < text.length) {
            val nl = text.indexOf('\n', idx)
            val lineEnd = if (nl < 0) text.length else nl
            val line = text.substring(idx, lineEnd).trim()
            when {
                line.startsWith("```") -> inFence = !inFence
                !inFence && line.isEmpty() && lineEnd + 1 < text.length ->
                    cut = lineEnd + 1
            }
            if (nl < 0) break
            idx = nl + 1
        }
        return cut
    }

    @Synchronized
    fun parseStreaming(
        text: String,
    ): Pair<List<Pair<Boolean, String>>, List<List<MarkdownBlock>>> {
        if (text.length < 512) return parseDirect(text)
        val cut = streamingCut(text)
        if (cut <= 0) return parseDirect(text)
        val prefix = parse(text.substring(0, cut))
        val tail = parseDirect(text.substring(cut))
        val segments = prefix.first.toMutableList()
        val blocks = prefix.second.toMutableList()
        for ((i, segment) in tail.first.withIndex()) {
            val last = segments.lastOrNull()
            if (last != null && !last.first && !segment.first) {
                // Adjacent prose: one segment, blocks concatenated.
                segments[segments.lastIndex] =
                    false to (last.second + segment.second)
                blocks[blocks.lastIndex] =
                    blocks.last() + tail.second[i]
            } else {
                segments += segment
                blocks += tail.second[i]
            }
        }
        return segments to blocks
    }
}

/** One block of prose inside a non-code segment. */
private sealed interface MarkdownBlock {
    data class Header(val level: Int, val text: String) : MarkdownBlock
    data class List(val items: kotlin.collections.List<ListItem>) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Table(val table: MarkdownTableData) : MarkdownBlock
}

private data class ListItem(val marker: String, val text: String)

/** Splits prose into headers, lists and paragraphs. */
private fun splitMarkdownBlocks(text: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    var listItems: MutableList<ListItem>? = null

    fun flushParagraph() {
        val t = paragraph.toString().trim()
        if (t.isNotEmpty()) blocks += MarkdownBlock.Paragraph(t)
        paragraph.clear()
    }

    fun flushList() {
        listItems?.takeIf { it.isNotEmpty() }?.let { blocks += MarkdownBlock.List(it) }
        listItems = null
    }

    val lines = text.split('\n')
    var index = 0
    while (index < lines.size) {
        val rawLine = lines[index]
        index++
        val line = rawLine.trimStart()
        val table = parseMarkdownTable(lines, index - 1)
        val headerLevel = when {
            line.startsWith("# ") -> 1
            line.startsWith("## ") -> 2
            line.startsWith("### ") -> 3
            else -> 0
        }
        when {
            table != null -> {
                flushParagraph()
                flushList()
                blocks += MarkdownBlock.Table(table.first)
                index = table.second
            }
            headerLevel > 0 -> {
                flushParagraph()
                flushList()
                val headerText = line.drop(headerLevel + 1).trim()
                if (headerText.isNotEmpty()) {
                    blocks += MarkdownBlock.Header(headerLevel, headerText)
                }
            }
            line.startsWith("- ") || line.startsWith("* ") -> {
                flushParagraph()
                if (listItems == null) listItems = mutableListOf()
                listItems!!.add(ListItem("•", line.drop(2).trim()))
            }
            NUMBERED_ITEM.find(line) != null -> {
                flushParagraph()
                if (listItems == null) listItems = mutableListOf()
                val match = NUMBERED_ITEM.find(line)!!
                listItems!!.add(ListItem("${match.groupValues[1]}.", match.groupValues[2].trim()))
            }
            line.isBlank() -> {
                flushParagraph()
                flushList()
            }
            else -> {
                flushList()
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(rawLine)
            }
        }
    }
    flushParagraph()
    flushList()
    return blocks
}

private val NUMBERED_ITEM = Regex("""^(\d+)[.)] (.+)$""")

/** HTML line-break tag as emitted by some model templates. */
private val BR_TAG = Regex("""(?i)<br\s*/?>""")

/**
 * Inline formatting for one paragraph: **bold**, *italic* / _italic_,
 * `inline code`. A marker only counts when it can open (next char is
 * not whitespace) or close (previous char is not whitespace) and a
 * matching partner exists — so "2 * 3 = 6" and "a*b" stay literal.
 */
private fun inlineAnnotated(text: String): AnnotatedString {
    val builder = AnnotatedString.Builder()
    var bold = false
    var italic = false
    var i = 0

    fun appendRun(run: String) {
        if (run.isEmpty()) return
        if (bold || italic) {
            builder.pushStyle(
                SpanStyle(
                    fontWeight = if (bold) FontWeight.Medium else null,
                    fontStyle = if (italic) FontStyle.Italic else null,
                ),
            )
            builder.append(run)
            builder.pop()
        } else {
            builder.append(run)
        }
    }

    while (i < text.length) {
        when {
            // HTML line breaks are Markdown too: some templates
            // (MiniCPM5) emit literal <br/> between lines, which
            // rendered as visible tag text. Outside backticks
            // (the code branch below consumes its span whole) a
            // <br>, <br/> or <br /> is a line break.
            text[i] == '<' && BR_TAG.matchAt(text, i) != null -> {
                val tag = BR_TAG.matchAt(text, i)!!.value
                appendRun("\n")
                i += tag.length
            }
            text.startsWith("**", i) -> {
                if (bold && canClose(text, i)) {
                    bold = false; i += 2
                } else if (!bold && canOpen(text, i, 2) && hasPartner(text, i + 2, "**")) {
                    bold = true; i += 2
                } else {
                    appendRun("**"); i += 2
                }
            }
            text[i] == '*' || text[i] == '_' -> {
                val marker = text[i].toString()
                // An underscore inside a word is literal, never
                // emphasis — model names like Q4_K_M and
                // non_reasoning must not italicise their middle
                // (visible in the table screenshot, 2026-12-14).
                val intraword = text[i] == '_' &&
                    i > 0 && text[i - 1].isLetterOrDigit() &&
                    i + 1 < text.length && text[i + 1].isLetterOrDigit()
                if (intraword) {
                    appendRun(marker); i++
                } else if (italic && canClose(text, i)) {
                    italic = false; i++
                } else if (!italic && canOpen(text, i, 1) && hasPartner(text, i + 1, marker)) {
                    italic = true; i++
                } else {
                    appendRun(marker); i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end < 0) {
                    appendRun("`"); i++
                } else {
                    builder.pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                    builder.append(text.substring(i + 1, end))
                    builder.pop()
                    i = end + 1
                }
            }
            else -> {
                var j = i
                while (j < text.length && text[j] != '*' && text[j] != '_' && text[j] != '`') j++
                appendRun(text.substring(i, j))
                i = j
            }
        }
    }
    return builder.toAnnotatedString()
}

/** The char after a marker of [len] is not whitespace / end of text. */
private fun canOpen(text: String, at: Int, len: Int): Boolean {
    val next = at + len
    return next < text.length && !text[next].isWhitespace()
}

/** The char before a marker is not whitespace / start of text. */
private fun canClose(text: String, at: Int): Boolean {
    return at > 0 && !text[at - 1].isWhitespace()
}

/** A closing partner for [marker] exists at or after [from]. */
private fun hasPartner(text: String, from: Int, marker: String): Boolean {
    var j = from
    while (j < text.length) {
        val idx = text.indexOf(marker, j)
        if (idx < 0) return false
        if (canClose(text, idx)) return true
        j = idx + 1
    }
    return false
}

private fun splitCodeFences(text: String): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>()
    var rest = text
    while (true) {
        val start = rest.indexOf("```")
        if (start < 0) {
            if (rest.isNotEmpty()) out += false to rest
            break
        }
        if (start > 0) out += false to rest.substring(0, start)
        val afterOpen = rest.substring(start + 3)
        val nl = afterOpen.indexOf('\n')
        val body = if (nl >= 0) afterOpen.substring(nl + 1) else afterOpen
        val end = body.indexOf("```")
        if (end < 0) {
            out += true to body
            break
        }
        out += true to body.substring(0, end)
        rest = body.substring(end + 3)
    }
    return out
}

/**
 * The composer copies the Gemini bottom capsule (user's screenshots
 * 1000058167 / 1000058170, 1084 px wide at ~2.64 px/dp, measured
 * with PIL): a white stadium pill 208 px = 79 dp tall (80 dp here,
 * radius 40 dp) with a soft wide shadow, a plain + on the left
 * with NO disc behind it (glyph 50 px = 19 dp, centre 39 dp from
 * the pill edge), the hint starting 72 dp from the edge — exactly
 * "ask", the user's word and his lowercase (2026-12-12)
 * in #767676 (measured #757777), a plain mic with NO disc (glyph
 * 40x50 px = 15x19 dp, centre 87 dp from the right edge), and a
 * 104 px = 40 dp light-grey (#E0E0E0) circular send button with a
 * #8E8E8E up-arrow, 20 dp from the right edge. Mic and send are
 * BOTH visible at once, Gemini style: the send disc is grey and
 * disabled while there is nothing to send, and takes the theme
 * accent fill (PEACH by default) once text is typed.
 *
 * Grow-on-focus: measured, the capsule's HEIGHT does not change
 * (210 px in both shots) — its LENGTH grows. Keyboard open the
 * capsule spans x53–1030 px of 1084 (978 px = 90.2%, insets
 * 53 px = 4.9%) and keeps that grown proportion. Unfocused it
 * is now SMALLER than Gemini's closed 80.4% (x106–977 px) at
 * the user's request (2026-12-12: smaller while not yet
 * selected): side insets 15% each, capsule 70% of the width —
 * 273 dp at 390 dp, 288 dp at his 411 dp; grown 352/371 dp.
 * The insets are PROPORTIONS of the screen width, not fixed dp
 * widths. Every glyph keeps its distance from its own edge.
 * The inset animates (280 ms FastOutSlowIn) from the IME
 * insets, so it tracks the keyboard instead of hard-cutting —
 * and snaps under reduced motion (animator duration scale 0).
 * The expanded form (draft wrapped past one line, reply chip,
 * attachments, voice listening) keeps the same capsule look at
 * the grown (keyboard-open) inset, so the capsule never
 * exceeds Gemini's grown width: plain +/mic, mic and send both
 * present. A short draft stays in the single-row pill — typing
 * must not jump the text up (user, 2026-12-13) — but the pill
 * NEVER shrinks back to 70% while text is inside and the
 * keyboard closes (his screenshot: a short draft crammed into
 * three narrow lines in the shrunk capsule); only an empty,
 * unfocused composer shrinks. Voice
 * is a section inside this capsule (VoiceInputSection), never
 * a separate bar above it.
 *
 * Enter inserts a newline; the message is sent only via the send
 * button. Voice input (mic): the Android system speech recogniser,
 * its result lands in the composer — real transcription, never a
 * dead button or a fake working state. The mic glyph is always the
 * Keyline vector ic_keyline_mic_wide, never an emoji.
 */
@Composable
private fun Composer(
    input: String,
    onInputChange: (String) -> Unit,
    sending: Boolean,
    images: List<AttachedImage>,
    videos: List<AttachedVideo>,
    textFiles: List<AttachedTextFile>,
    onRemoveImage: (Int) -> Unit,
    onRemoveVideo: (Int) -> Unit,
    onRemoveTextFile: (Int) -> Unit,
    fontScale: Float,
    focusRequester: FocusRequester? = null,
    replyTarget: ReplyReference? = null,
    onReplyDismiss: () -> Unit = {},
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    attachMenu: Boolean = false,
    onAttachMenuDismiss: () -> Unit = {},
    onCamera: () -> Unit = {},
    onPhotos: () -> Unit = {},
    onVideos: () -> Unit = {},
    onFiles: () -> Unit = {},
    onVoiceInput: () -> Unit,
    voiceListening: Boolean = false,
    voiceLevels: List<Float> = emptyList(),
    voicePartial: String = "",
    onVoiceCancel: () -> Unit = {},
    onVoiceStop: () -> Unit = {},
    // Wake state: replaces the "ask" hint while the previous
    // model sleeps; tapping the hint reloads it (accessibility
    // path beside the Zzz). Null = the normal hint.
    hintOverride: String? = null,
    onHintTap: (() -> Unit)? = null,
    // Wake/asleep (idle-unloaded only): the capsule stays the
    // normal capsule — the pillow shape was removed at the
    // user's request (2026-12-13). The arrow stays and tapping
    // it wakes the model; typing/attaching/recording returns
    // normal send behaviour. [wakeLoading] keeps the arrow
    // inert while "waking up" until the model loads.
    wakeAsleep: Boolean = false,
    wakeLoading: Boolean = false,
    onWake: () -> Unit = {},
    // Capsule bounds (window) so the wake Zzz can anchor to
    // its top-right corner.
    onCapsuleBounds: ((Rect) -> Unit)? = null,
    // Recorded bottom band of the message list + its window
    // origin, for the capsule's real backdrop blur while
    // bubbles pass underneath (API 31+; inactive otherwise,
    // when the frosted body alone carries the glass).
    backdrop: GraphicsLayer? = null,
    backdropOriginWindow: () -> Offset = { Offset.Zero },
    backdropActive: Boolean = false,
    // Drawer open: the keyboard on screen belongs to the
    // drawer's search field, not this capsule, so it must not
    // widen the capsule or pull focus back to it.
    drawerOpen: Boolean = false,
) {
    val hasAttachments = images.isNotEmpty() || videos.isNotEmpty() || textFiles.isNotEmpty()
    // The tall form is only for content that does not fit the
    // single-row pill (user, 2026-12-13): typing "HI" must not
    // jump the text up into the expanded capsule — it expands
    // when the draft wraps past one line (or contains a
    // newline), and attachments / a reply / voice listening
    // force it too (their chip/preview/waveform is the
    // composer's top section, above the input row; voice is a
    // section INSIDE this capsule, never a separate bar above
    // it). A short draft keeps the single-row pill at the grown
    // 90.2% width even unfocused (see sideInset below), so it
    // never shrinks to the 70% pill and crams the draft into a
    // narrow column; only an empty composer shrinks.
    // [textNeedsTall] is latched by the fields' onTextLayout:
    // the single-row field sets it when the text wraps, the
    // tall field clears it once the text is one line that fits
    // the single-row field's measured width again — the tall
    // field is wider, so without that width check boundary
    // text would flip forms every frame.
    var textNeedsTall by remember { mutableStateOf(false) }
    var singleRowFieldWidthPx by remember { mutableIntStateOf(0) }
    // Departure hold (user, 2026-12-13): removing the last file
    // shrank the capsule at once while the copy still hung in
    // the air above it. The tall form holds for the first part
    // of the flight, then shrinks with it — one motion.
    var departingHold by remember { mutableStateOf(false) }
    val expanded = hasAttachments || replyTarget != null || voiceListening ||
        departingHold ||
        (input.isNotEmpty() && (textNeedsTall || input.contains('\n')))
    // Something sendable: text, a text file (its content is the
    // message), or a video — the video shows the send button so the
    // tap can explain why it cannot be sent.
    val canSend = input.isNotBlank() || textFiles.isNotEmpty() || videos.isNotEmpty()
    // The user has started a follow-up the moment they type,
    // attach anything, or start recording voice (user,
    // 2026-12-12). While the model thinks this flips the single
    // action disc from stop square back to up arrow; the tap
    // itself still needs canSend (an image alone or a voice
    // recording in progress is not sendable yet).
    val followUpStarted = canSend || images.isNotEmpty() || voiceListening
    // Arrow-wake only while asleep with nothing started; the
    // first keystroke/attachment/recording returns send.
    val wakeIdle = wakeAsleep && !sending && !followUpStarted
    val inputStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp * fontScale,
        color = MaterialTheme.colorScheme.onSurface,
    )
    // TextFieldValue mirror so externally inserted text (voice
    // transcript appended to the draft) lands with the cursor at
    // the end, ready to edit. Typing flows through onValueChange
    // and keeps its own cursor; only a text change that did not
    // come from typing resets the selection to the end.
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(input, TextRange(input.length)))
    }
    LaunchedEffect(input) {
        if (fieldValue.text != input) {
            fieldValue = TextFieldValue(input, TextRange(input.length))
        }
        // Cleared draft: forget the tall latch so the next
        // keystroke starts in the single-row pill again.
        if (input.isEmpty()) textNeedsTall = false
    }
    // Text just sent, kept briefly so an IME composing-region
    // recommit (the underlined word in the screenshot) cannot
    // resurrect the sent draft after it was cleared (user,
    // 2026-12-14: the sent message stayed in the box — twice;
    // the first guard also required the ViewModel draft to be
    // empty already, but the IME recommits before that state
    // round-trips, so the guard saw a non-empty draft, let the
    // recommit through and disarmed itself).
    var justSentText by remember { mutableStateOf<String?>(null) }
    val currentInput by rememberUpdatedState(input)
    LaunchedEffect(justSentText) {
        val sent = justSentText ?: return@LaunchedEffect
        delay(350)
        if (currentInput == sent) {
            // The send was blocked (video attached,
            // image gate) and the draft was kept on
            // purpose: put it back in the box instead of
            // leaving an empty capsule over a kept draft.
            fieldValue = TextFieldValue(sent, TextRange(sent.length))
            justSentText = null
            return@LaunchedEffect
        }
        delay(1650)
        if (justSentText == sent) justSentText = null
    }
    val onFieldValueChange: (TextFieldValue) -> Unit = { value ->
        val sent = justSentText
        val recommitted = sent != null && value.text.isNotBlank() && (
            // The whole sent text back again (maybe with the
            // trailing space some IMEs add on commit), or only
            // the composing fragment that was underlined.
            value.text.trim() == sent.trim() ||
                (value.composition != null &&
                    value.text.trim().length >= 3 &&
                    sent.trim().endsWith(value.text.trim()))
            )
        if (recommitted) {
            // IME recommitted the composing text we just sent;
            // keep the box empty and the guard armed — a second
            // recommit can follow the form flip to the pill.
            fieldValue = TextFieldValue("")
            onInputChange("")
        } else {
            justSentText = null
            fieldValue = value
            onInputChange(value.text)
        }
    }
    val sendAndClear: () -> Unit = {
        justSentText = fieldValue.text.ifEmpty { null }
        // Clear the field itself at once, not only via the
        // ViewModel draft round-trip, so the capsule empties
        // in the same frame as the tap.
        fieldValue = TextFieldValue("")
        onSend()
    }
    // Scroll for the expanded text area: the field itself grows
    // with the draft and this viewport caps it at eight lines, so
    // the fade edges below know exactly when more text sits above
    // or below (user, 2026-12-13: letters hard-cut while scrolling
    // inside the capsule — they should fade).
    val composerTextScroll = rememberScrollState()
    // Grow-on-focus, driven by the IME insets. Grown keeps the
    // measured Gemini proportion (keyboard open side insets
    // 53/1084 = 4.9% of the width, capsule 90.2%); the expanded
    // form (wrapped draft / attachments / reply / voice) uses the
    // same grown inset, focused or not, keyboard open or
    // closed. Empty and unfocused is SMALLER than Gemini's
    // closed 80.4% at the user's request (2026-12-12: make the
    // capsule smaller while it is not yet selected): side insets
    // 15% each, capsule 70% of the width — 273 dp at 390 dp
    // (was 314 dp), 288 dp at his 411 dp. The fixed interior
    // (+ 48 + mic 44 + send 40 + gaps/padding ~170 dp) still
    // leaves ~100 dp for "ask" at 390 dp, so nothing crowds.
    // Proportions, not fixed dp widths, on every screen.
    // Height is the measured constant 80 dp in the single-row form.
    val density = LocalDensity.current
    val keyboardOpen = !drawerOpen && WindowInsets.ime.getBottom(density) > 0
    // Reduced motion (animator duration scale 0): the grow/shrink
    // and the expanded-form height change snap instead of
    // animating, like every other animation in the app.
    val reducedMotion = rememberReducedMotion()
    // The tall and single-row forms are different branches, so
    // the text field is recreated when the form flips (first
    // keystroke, clearing the draft, attaching, ...). While the
    // keyboard is open the user is mid-typing: hand focus to
    // the new field so typing and the IME continue uninterrupted
    // through the morph. Keyboard closed: never steal focus —
    // an unfocused draft simply stays expanded.
    var previousExpanded by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (expanded != previousExpanded) {
            previousExpanded = expanded
            if (keyboardOpen) {
                runCatching { focusRequester?.requestFocus() }
            }
        }
    }
    // Attachment fly-in (user, 2026-12-12): a newly added file
    // jumps from the bottom of the phone into its composer slot.
    // New attachments are detected by identity key; the real
    // thumbnail stays invisible in its slot while a flying copy
    // (rendered as an overlay sibling of the capsule, so the
    // capsule's clip cannot cut the flight) arcs in and lands
    // exactly on it. Reduced motion: fade in place only.
    val seenAttachmentKeys = remember { mutableSetOf<String>() }
    var flyingAttachments by remember {
        mutableStateOf<List<FlyingAttachment>>(emptyList())
    }
    var fadingAttachmentKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Attachment fly-out (user, 2026-12-13): removing a file
    // plays the fly-in in reverse — the copy leaves its slot
    // immediately (no half-second wait, unlike the arrival)
    // and exits below the bottom of the phone. The file is
    // removed from the list at once; only the copy animates,
    // anchored in window coordinates so the capsule shrinking
    // under it cannot make it jump. Reduced motion: instant.
    var departingAttachments by remember {
        mutableStateOf<List<DepartingAttachment>>(emptyList())
    }
    var departingSeq by remember { mutableLongStateOf(0L) }
    // Plain map, not snapshot state: thumbs write their window
    // position on every strip-scroll frame, and the only reader
    // is the removal handler at tap time — snapshot writes there
    // bought nothing but invalidation bookkeeping per frame.
    val thumbWindowPositions = remember { mutableMapOf<String, Offset>() }
    var composerBoxWindow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var composerBoxHeightPx by remember { mutableStateOf(0) }
    var attachmentRowWindow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    LaunchedEffect(images, videos, textFiles) {
        val entries = attachmentEntries(images, videos, textFiles)
        val currentKeys = entries.map { it.key }.toSet()
        val fresh = entries.filter { it.key !in seenAttachmentKeys }
        if (fresh.isNotEmpty()) {
            if (reducedMotion) {
                fadingAttachmentKeys = fadingAttachmentKeys + fresh.map { it.key }
            } else {
                flyingAttachments = flyingAttachments + fresh.mapIndexed { stagger, entry ->
                    entry.copy(stagger = stagger)
                }
            }
        }
        // Forget removed attachments so re-adding the same file
        // flies again; drop flights whose file was removed.
        seenAttachmentKeys.retainAll(currentKeys)
        seenAttachmentKeys.addAll(currentKeys)
        flyingAttachments = flyingAttachments.filter { it.key in currentKeys }
        thumbWindowPositions.keys.retainAll(currentKeys)
        if (currentKeys.isEmpty()) {
            // No row on screen: forget its position so the next
            // flight waits for a fresh measurement instead of
            // aiming at where the row used to be.
            attachmentRowWindow = androidx.compose.ui.geometry.Offset.Zero
        }
    }
    // Removal with the reverse flight: capture the thumbnail's
    // measured window position (falling back to the row slot
    // math the fly-in uses), spawn the departing copy, then
    // remove for real right away.
    // Keyed on the removal sequence, not the departing list
    // size: a copy landing shrinks the list, and keying on
    // size re-armed the 400 ms hold from the landing in a
    // multi-remove. The hold runs from the last removal —
    // departingSeq only moves when a removal starts.
    LaunchedEffect(departingSeq) {
        if (departingSeq > 0L) {
            departingHold = true
            delay(400L)
            departingHold = false
        }
    }
    val startDeparture: (FlyingAttachment) -> Unit = { entry ->
        departingHold = true
        val rowOffsetNow = attachmentRowWindow - composerBoxWindow
        val slotWindow = thumbWindowPositions[entry.key] ?: Offset(
            x = composerBoxWindow.x + rowOffsetNow.x +
                with(density) { (entry.slotIndex * 80).dp.toPx() },
            y = attachmentRowWindow.y,
        )
        departingSeq += 1
        departingAttachments = departingAttachments + DepartingAttachment(
            id = departingSeq,
            entry = entry,
            slotWindow = slotWindow,
            // Exit past the composer box (at the phone's bottom)
            // plus the thumbnail's height, fully off screen.
            exitDistancePx = (
                composerBoxWindow.y + composerBoxHeightPx +
                    with(density) { 96.dp.toPx() } - slotWindow.y
                ).coerceAtLeast(with(density) { 180.dp.toPx() }),
        )
    }
    val removeAttachmentAnimated: (AttachmentKind, Int) -> Unit = { kind, index ->
        if (!reducedMotion) {
            attachmentEntries(images, videos, textFiles)
                .firstOrNull { it.kind == kind && it.labelIndex == index }
                ?.let(startDeparture)
        }
        when (kind) {
            AttachmentKind.IMAGE -> onRemoveImage(index)
            AttachmentKind.VIDEO -> onRemoveVideo(index)
            AttachmentKind.TEXT_FILE -> onRemoveTextFile(index)
        }
    }
    // Single-row capsule height: the measured constant 80 dp.
    val singleRowHeight = 80.dp
    // Corner radius rides the same liquid spring as the width
    // inset and animateContentSize, so pill <-> tall form is
    // one smooth motion, not a corner snap (reduced motion
    // snaps, like everything else).
    val composerRadius by animateDpAsState(
        targetValue = if (expanded) 28.dp else 40.dp,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            VibeLiquidMotion.settle()
        },
        label = "composerRadius",
    )
    // Normal capsule outline always (pillow removed 2026-12-13).
    val composerShape = RoundedCornerShape(composerRadius)
    // Frosted glass, same material family as the dropdown
    // menus but glassier: bubbles scroll under this capsule
    // and are blurred behind it (API 31+), so the body can run
    // more translucent while the frost + sheen keep the text
    // readable in both themes (user, 2026-12-13).
    // Expanded form gets a stronger edge (user, 2026-12-13):
    // more opaque frost, brighter rim/sheen, deeper shadow and
    // a 1 dp hairline, so its boundary against the chat stays
    // clear with many lines/spaces inside, light and dark.
    val glass = rememberVibeGlass(
        bodyAlphaLight = if (expanded) 0.78f else 0.58f,
        bodyAlphaDark = if (expanded) 0.74f else 0.54f,
        edgeStrength = if (expanded) 1.6f else 1f,
    )
    // Voice glow (user, 2026-12-21, from the liquid-glass voice
    // recorder reference — the glow only, not its component):
    // while listening, the capsule glows in the exact theme
    // bubble colour and the glow breathes with the real
    // microphone level (the same sampled RMS level that drives
    // the waveform bars; silence settles it back down). The
    // spring matches the reference's response 0.45 / damping
    // 0.55. Light by construction: the animated value is read
    // only inside the two draw lambdas below, so a glow frame
    // redraws the capsule edge and never recomposes the
    // composer; three flat rounded-rect layers, no blur pass,
    // no shader. Reduced motion snaps to the level.
    val voiceGlowColor = MaterialTheme.colorScheme.primaryContainer
    val voiceGlowLevel = animateFloatAsState(
        targetValue = if (voiceListening) {
            voiceLevels.lastOrNull() ?: 0f
        } else {
            0f
        },
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.55f, stiffness = 195f)
        },
        label = "voiceGlow",
    )
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth()
            .onGloballyPositioned { composerBoxWindow = it.positionInWindow() }
            .onSizeChanged { composerBoxHeightPx = it.height },
    ) {
    val sideInset by animateDpAsState(
        // Asleep empty capsule is the small 70% default too
        // (user, 2026-12-13: "موقع خواب کپسول بزرگ میمونه") —
        // the wake hint must NOT hold it grown; it shortens
        // gracefully inside the small pill (ellipsis, smaller
        // type below), mic and send stay. Typing/attaching
        // flips [expanded] and it grows as normal; waking
        // returns the plain "ask" pill.
        targetValue = when {
            // A short draft keeps the grown width in the
            // single-row pill too (never the 70% shrink while
            // text is inside).
            expanded || keyboardOpen || input.isNotEmpty() -> maxWidth * 0.049f
            else -> maxWidth * 0.15f
        },
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            VibeLiquidMotion.settle()
        },
        label = "composerSideInset",
    )
    Surface(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = sideInset)
            .onGloballyPositioned {
                onCapsuleBounds?.invoke(it.boundsInWindow())
            }
            // Outer half of the voice glow: three theme-colour
            // layers behind the capsule, spreading and
            // brightening with the voice level. Placed outside
            // animateContentSize so its clip cannot cut the
            // halo while the capsule morphs.
            .drawBehind {
                val level = voiceGlowLevel.value
                if (level > 0.01f) {
                    val radiusPx = composerRadius.toPx()
                    for (layer in 3 downTo 1) {
                        val expand = (2f + 5f * level).dp.toPx() * layer
                        drawRoundRect(
                            color = voiceGlowColor.copy(
                                alpha = (0.10f + 0.22f * level) / layer,
                            ),
                            topLeft = Offset(-expand, -expand),
                            size = Size(
                                size.width + expand * 2f,
                                size.height + expand * 2f,
                            ),
                            cornerRadius = CornerRadius(radiusPx + expand),
                        )
                    }
                }
            }
            .animateContentSize(
                // Same liquid spring as the width inset, so
                // growing into the tall form (voice included) and
                // widening read as one motion; snaps reduced-motion.
                animationSpec = if (reducedMotion) {
                    snap()
                } else {
                    VibeLiquidMotion.settle()
                },
            )
            // Soft shadow under the capsule so it floats
            // (user, 2026-12-13: reduced — keep this lighter
            // shadow under the normal capsule).
            .then(
                kimiSoftShadow(
                    composerShape,
                    if (expanded) 18.dp else 14.dp,
                    strength = if (expanded) 1.45f else 1.1f,
                ),
            ),
        shape = composerShape,
        color = glass.container,
        shadowElevation = 0.dp,
    ) {
        // Bubbles under the glass, then the inner sheen over
        // the frosted body, under the content, plus the
        // rim-light edge (see Glass.kt): API 33+ one AGSL pass
        // (blur + bevel refraction + fringing + saturation +
        // specular rim), API 31-32 platform blur, below that
        // the frosted body alone carries the glass.
        Box(
            modifier = Modifier.fillMaxWidth()
                .vibeGlassBackdrop(
                    backdrop,
                    backdropOriginWindow,
                    backdropActive,
                    composerShape,
                    composerRadius,
                )
                .vibeGlassSheen(glass, composerShape)
                .border(
                    width = if (expanded) 1.dp else 0.75.dp,
                    brush = glass.rim,
                    shape = composerShape,
                )
                // Inner half of the voice glow: a theme-colour
                // rim just inside the capsule edge, drawn over
                // the content's edge only, thickening and
                // brightening with the voice level.
                .drawWithContent {
                    drawContent()
                    val level = voiceGlowLevel.value
                    if (level > 0.01f) {
                        val radiusPx = composerRadius.toPx()
                        val softWidth = (2f + 4f * level).dp.toPx()
                        drawRoundRect(
                            color = voiceGlowColor.copy(
                                alpha = 0.06f + 0.18f * level,
                            ),
                            topLeft = Offset(softWidth / 2f, softWidth / 2f),
                            size = Size(
                                size.width - softWidth,
                                size.height - softWidth,
                            ),
                            cornerRadius = CornerRadius(
                                (radiusPx - softWidth / 2f).coerceAtLeast(0f),
                            ),
                            style = Stroke(width = softWidth),
                        )
                        val rimWidth = (1f + 2.5f * level).dp.toPx()
                        drawRoundRect(
                            color = voiceGlowColor.copy(
                                alpha = 0.18f + 0.55f * level,
                            ),
                            topLeft = Offset(rimWidth / 2f, rimWidth / 2f),
                            size = Size(
                                size.width - rimWidth,
                                size.height - rimWidth,
                            ),
                            cornerRadius = CornerRadius(
                                (radiusPx - rimWidth / 2f).coerceAtLeast(0f),
                            ),
                            style = Stroke(width = rimWidth),
                        )
                    }
                },
        ) {
        if (expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                if (voiceListening) {
                    VoiceInputSection(
                        levels = voiceLevels,
                        partial = voicePartial,
                        onCancel = onVoiceCancel,
                        onStop = onVoiceStop,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                replyTarget?.let { target ->
                    ReplyChip(
                        target = target,
                        onDismiss = onReplyDismiss,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (hasAttachments) {
                    AttachmentPreviewRow(
                        images = images,
                        videos = videos,
                        textFiles = textFiles,
                        onRemoveImage = { index ->
                            removeAttachmentAnimated(AttachmentKind.IMAGE, index)
                        },
                        onRemoveVideo = { index ->
                            removeAttachmentAnimated(AttachmentKind.VIDEO, index)
                        },
                        onRemoveTextFile = { index ->
                            removeAttachmentAnimated(AttachmentKind.TEXT_FILE, index)
                        },
                        hiddenKeys = flyingAttachments.map { it.key }.toSet(),
                        onThumbPositioned = { key, position ->
                            thumbWindowPositions[key] = position
                        },
                        fadeKeys = fadingAttachmentKeys,
                        modifier = Modifier.onGloballyPositioned {
                            attachmentRowWindow = it.positionInWindow()
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // Eight-line viewport over the growing field, with
                // the same scroll-aware fade mask as the message
                // list: the top edge fades only once text has
                // scrolled up, the bottom only while more sits
                // below, so at rest the first and last lines are
                // fully visible and letters dissolve instead of
                // hard-cutting mid-scroll (user, 2026-12-13).
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .heightIn(
                            max = with(density) {
                                (inputStyle.lineHeight.value * fontScale * 8).sp.toDp()
                            },
                        )
                        // Mask outside verticalScroll: sized to the
                        // viewport, not the scrolled text.
                        .chatListFadingEdges(
                            fadeTop = composerTextScroll.canScrollBackward,
                            fadeBottom = composerTextScroll.canScrollForward,
                            fadeHeight = 18.dp,
                        )
                        .verticalScroll(composerTextScroll),
                ) {
                BasicTextField(
                    value = fieldValue,
                    onValueChange = onFieldValueChange,
                    modifier = Modifier.fillMaxWidth()
                        .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    // One line minimum: the capsule grows line by
                    // line with the draft (animateContentSize
                    // smooths each step) instead of jumping to a
                    // three-line box the moment it expands.
                    minLines = 1,
                    maxLines = Int.MAX_VALUE,
                    onTextLayout = { layout ->
                        if (layout.lineCount > 1) textNeedsTall = true
                        // Back to the pill once the draft is a
                        // single line narrow enough for the
                        // single-row field (measured there; 0 =
                        // never measured, e.g. a restored long
                        // draft — stay tall until cleared).
                        if (layout.lineCount <= 1 && !input.contains('\n') &&
                            singleRowFieldWidthPx > 0 &&
                            layout.getLineRight(0) - layout.getLineLeft(0) <=
                            singleRowFieldWidthPx
                        ) {
                            textNeedsTall = false
                        }
                    },
                    textStyle = inputStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Box {
                            if (input.isEmpty()) {
                                Text(
                                    text = hintOverride
                                        ?: stringResource(R.string.chat_input_hint),
                                    // Wake hint at 13.5 sp: the full
                                    // sentence must fit the grown
                                    // capsule without truncating.
                                    style = if (hintOverride != null) {
                                        inputStyle.copy(fontSize = 13.5.sp)
                                    } else {
                                        inputStyle
                                    },
                                    color = kimiMutedTextColor(),
                                    maxLines = 1,
                                    // Full field width: the Persian
                                    // hint right-aligns where typed
                                    // Persian lands, no jump on the
                                    // first character.
                                    modifier = Modifier.fillMaxWidth().then(
                                        if (onHintTap != null) {
                                            Modifier.clickable(interactionSource = null, indication = null, onClick = onHintTap)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 7.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Plain +, no disc (Gemini). The Box anchors the
                    // attachment dropdown above the composer.
                    Box {
                        ComposerPlainIcon(
                            iconRes = R.drawable.ic_keyline_plus,
                            contentDescription = stringResource(R.string.chat_attach),
                            onClick = onAttach,
                            iconSize = 32.dp,
                        )
                        if (attachMenu) {
                            AttachmentMenu(
                                onDismiss = onAttachMenuDismiss,
                                onCamera = onCamera,
                                onPhotos = onPhotos,
                                onVideos = onVideos,
                                onFiles = onFiles,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    ComposerTrailing(
                        sending = sending,
                        canSend = canSend,
                        followUpStarted = followUpStarted,
                        onSend = sendAndClear,
                        onStop = onStop,
                        onVoiceInput = onVoiceInput,
                        hideMic = voiceListening,
                        wakeIdle = wakeIdle,
                        wakeLoading = wakeLoading,
                        onWake = onWake,
                    )
                }
            }
        } else {
            // Single-row Gemini capsule: 80 dp tall. + touch box
            // 48 dp starting 15 dp in (glyph centre 39 dp, as
            // measured), hint at 72 dp (15 + 48 + 9), then the
            // plain mic and the 40 dp send disc 20 dp from the
            // right edge, mic centre ~85 dp from that edge.
            Row(
                modifier = Modifier.fillMaxWidth().height(singleRowHeight)
                    .padding(start = 15.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    ComposerPlainIcon(
                        iconRes = R.drawable.ic_keyline_plus,
                        contentDescription = stringResource(R.string.chat_attach),
                        onClick = onAttach,
                        iconSize = 32.dp,
                    )
                    if (attachMenu) {
                        AttachmentMenu(
                            onDismiss = onAttachMenuDismiss,
                            onCamera = onCamera,
                            onPhotos = onPhotos,
                            onVideos = onVideos,
                            onFiles = onFiles,
                        )
                    }
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = onFieldValueChange,
                    modifier = Modifier.weight(1f).padding(start = 9.dp, end = 4.dp)
                        .onSizeChanged { singleRowFieldWidthPx = it.width }
                        .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    maxLines = 5,
                    onTextLayout = { layout ->
                        // Expand only once the draft no longer
                        // fits this row (user, 2026-12-13).
                        if (layout.lineCount > 1) textNeedsTall = true
                    },
                    textStyle = inputStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Box {
                            if (input.isEmpty()) {
                                Text(
                                    text = hintOverride
                                        ?: stringResource(R.string.chat_input_hint),
                                    // Wake hint in the small
                                    // asleep pill: smaller type,
                                    // ellipsis if it still
                                    // overflows — never grows
                                    // the capsule for the words.
                                    style = if (hintOverride != null) {
                                        inputStyle.copy(fontSize = 12.sp)
                                    } else {
                                        inputStyle
                                    },
                                    color = kimiMutedTextColor(),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().then(
                                        if (onHintTap != null) {
                                            Modifier.clickable(interactionSource = null, indication = null, onClick = onHintTap)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                ComposerTrailing(
                    sending = sending,
                    canSend = canSend,
                    followUpStarted = followUpStarted,
                    onSend = sendAndClear,
                    onStop = onStop,
                    onVoiceInput = onVoiceInput,
                    hideMic = voiceListening,
                    wakeIdle = wakeIdle,
                    wakeLoading = wakeLoading,
                    onWake = onWake,
                )
            }
        }
        }
    }
    // Flying attachment copies, above the capsule and unclipped:
    // each arcs from the bottom of the phone into its slot, then
    // the real thumbnail (hidden until now) takes over in place.
    // Typing and sending are never blocked by a flight.
    // Read the measured positions ONLY while a flight exists:
    // they change per frame while the capsule grows / keyboard
    // moves, and reading them unconditionally recomposed the
    // whole composer per frame even with nothing flying. With
    // no flight the values are unused, so behaviour is identical.
    val flightActive = flyingAttachments.isNotEmpty() ||
        departingAttachments.isNotEmpty()
    val rowOffset = if (flightActive) {
        attachmentRowWindow - composerBoxWindow
    } else {
        Offset.Zero
    }
    // Only fly once the slot row has actually been measured.
    // Before that the offset is garbage (row at window origin
    // minus a composer near the bottom of the phone), and the
    // old code burned the first frames of the flight aiming
    // off-screen. The real thumbnail stays hidden meanwhile.
    val slotMeasured = flightActive &&
        attachmentRowWindow != androidx.compose.ui.geometry.Offset.Zero &&
        composerBoxWindow != androidx.compose.ui.geometry.Offset.Zero &&
        composerBoxHeightPx > 0
    if (slotMeasured) flyingAttachments.forEach { flying ->
        key(flying.key) {
            FlyingAttachmentThumb(
                flying = flying,
                slotOffset = IntOffset(
                    x = (rowOffset.x + with(density) { (flying.slotIndex * 80).dp.toPx() }).roundToInt(),
                    y = rowOffset.y.roundToInt(),
                ),
                // Start just below the bottom edge of the phone:
                // from the slot down past the composer box (which
                // sits at the bottom, 12 dp of page padding under
                // it) plus the thumbnail's own height, so the
                // whole flight is on screen. The old fixed 480 dp
                // start put most of the flight below the phone,
                // and with a front-loaded ease-out the visible
                // part was over before the capsule had even
                // finished expanding — the user never saw it.
                startDistancePx = (
                    composerBoxHeightPx - rowOffset.y +
                        with(density) { 96.dp.toPx() }
                    ).coerceAtLeast(with(density) { 180.dp.toPx() }),
                startCenterX = with(density) { maxWidth.toPx() } / 2f,
                onRemove = {
                    when (flying.kind) {
                        AttachmentKind.IMAGE -> images.indexOfFirst {
                            attachmentKey(it) == flying.key
                        }.takeIf { it >= 0 }?.let { index ->
                            removeAttachmentAnimated(AttachmentKind.IMAGE, index)
                        }
                        AttachmentKind.VIDEO -> videos.indexOfFirst {
                            attachmentKey(it) == flying.key
                        }.takeIf { it >= 0 }?.let { index ->
                            removeAttachmentAnimated(AttachmentKind.VIDEO, index)
                        }
                        AttachmentKind.TEXT_FILE -> textFiles.indexOfFirst {
                            attachmentKey(it) == flying.key
                        }.takeIf { it >= 0 }?.let { index ->
                            removeAttachmentAnimated(AttachmentKind.TEXT_FILE, index)
                        }
                    }
                },
                onLanded = {
                    flyingAttachments = flyingAttachments.filter { it.key != flying.key }
                },
            )
        }
    }
    // Departing copies: the fly-in reversed, starting at once
    // from the slot the file just left and exiting below the
    // phone. Window-anchored (slot minus the composer box's
    // current origin), so the capsule shrinking after the
    // removal does not shift the flight.
    departingAttachments.forEach { departing ->
        key("departing-" + departing.id) {
            val slot = departing.slotWindow - composerBoxWindow
            FlyingAttachmentThumb(
                flying = departing.entry,
                slotOffset = IntOffset(
                    x = slot.x.roundToInt(),
                    y = slot.y.roundToInt(),
                ),
                startDistancePx = departing.exitDistancePx,
                startCenterX = with(density) { maxWidth.toPx() } / 2f,
                reversed = true,
                onRemove = {},
                onLanded = {
                    departingAttachments = departingAttachments.filter {
                        it.id != departing.id
                    }
                },
            )
        }
    }
    }
}

/**
 * Voice-input section INSIDE the composer capsule (user,
 * 2026-12-12: the voice part must be part of the same chat
 * capsule, not a separate capsule — like a long message or an
 * added file). It sits at the top of the capsule's tall form,
 * where an attachment preview sits, with the draft text below
 * it and + / mic / send on the bottom row: one rounded surface.
 * A live waveform reacting to the real microphone level
 * (SpeechRecognizer onRmsChanged, mapped by rmsToLevel; silence
 * flat, speech moving, never a fake loop), the partial
 * transcript as it arrives, Cancel (discard) on the left and a
 * stop disc (finish, keep the transcript) on the right wearing
 * the liquid-metal ring. No surface, border or shadow of its
 * own — the capsule provides all three; a hairline under the
 * section separates it from the draft.
 */
@Composable
private fun VoiceInputSection(
    levels: List<Float>,
    partial: String,
    onCancel: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ComposerPlainIcon(
                iconRes = R.drawable.ic_keyline_x,
                contentDescription = stringResource(R.string.common_cancel),
                onClick = onCancel,
                iconSize = 20.dp,
                width = 40.dp,
            )
            VoiceWaveform(
                levels = levels,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).height(36.dp),
            )
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = onStop,
                modifier = Modifier.size(40.dp)
                    .liquidMetalRing(CircleShape),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_check),
                        contentDescription = stringResource(R.string.chat_voice_stop),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Text(
            text = partial.ifEmpty {
                stringResource(R.string.chat_voice_listening)
            },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Light,
            ),
            color = kimiMutedTextColor(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(0.5.dp)
                .background(hairlineColor()),
        )
    }
}


@Composable
private fun ComposerTrailing(
    sending: Boolean,
    canSend: Boolean,
    followUpStarted: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceInput: () -> Unit,
    // The mic only steps aside while voice recording is
    // already running (its waveform section is in the capsule).
    // It must NEVER hide for the wake hint or typed text —
    // that read as a bug (user, 2026-12-12: mic vanished).
    hideMic: Boolean = false,
    // Asleep (idle-unloaded): the arrow STAYS, but tapping it
    // wakes the model instead of sending. While waking up it
    // is inert. Typing flips wakeIdle
    // off upstream and normal send returns.
    wakeIdle: Boolean = false,
    wakeLoading: Boolean = false,
    onWake: () -> Unit = {},
) {
    val stopDescription = stringResource(R.string.chat_stop)
    val sendDescription = stringResource(R.string.chat_send)
    val wakeDescription = stringResource(R.string.chat_wake_model)

    val actionDescription = when {
        !sending && wakeIdle -> wakeDescription
        sending && !followUpStarted -> stopDescription
        else -> sendDescription
    }
    val actionEnabled = when {
        !sending && wakeIdle -> !wakeLoading
        sending && !followUpStarted -> true
        else -> canSend
    }
    val actionOnClick = when {
        !sending && wakeIdle -> onWake
        sending && !followUpStarted -> onStop
        else -> onSend
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!hideMic) {
            ComposerPlainIcon(
                iconRes = R.drawable.ic_keyline_mic_wide,
                contentDescription = stringResource(R.string.chat_voice_input),
                onClick = onVoiceInput,
                iconSize = 24.dp,
                width = 44.dp,
            )
            Spacer(Modifier.width(3.dp))
        }
        // The fixed 40 dp outer box owns the tap target and
        // semantics for the visual disc inside.
        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = actionEnabled,
                    role = Role.Button,
                    onClick = actionOnClick,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = actionDescription
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    !sending -> ComposerSendDisc(
                        iconRes = R.drawable.ic_keyline_arrow_up,
                        accent = canSend || wakeIdle,
                    )
                    followUpStarted -> LavaOrbDisc {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_arrow_up),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    else -> LavaOrbDisc {
                        // The stop square: a filled rounded square,
                        // unmistakable over the moving blobs.
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(
                                    MaterialTheme.colorScheme.onPrimaryContainer,
                                    RoundedCornerShape(3.dp),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/** A plain glyph with no disc behind it (Gemini + and mic):
 * a 48 dp tall touch box, glyph centred, near-black tint. */
@Composable
private fun ComposerPlainIcon(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    iconSize: androidx.compose.ui.unit.Dp,
    width: androidx.compose.ui.unit.Dp = 48.dp,
) {
    Box(
        modifier = Modifier.size(width = width, height = 48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** The Gemini send disc: 40 dp circle. Disabled is the measured
 * #E0E0E0 with a #8E8E8E arrow; active is the theme accent fill
 * (PEACH by default) with its on-colour arrow. Visual only —
 * ComposerTrailing owns the fixed tap target and semantics. */
@Composable
private fun ComposerSendDisc(
    @DrawableRes iconRes: Int,
    accent: Boolean,
) {
    Surface(
        // Liquid-metal ring flows slowly/subtly at idle and
        // faster on the lava disc while the model answers
        // (user, 2026-12-13). Muted (static) on the disabled
        // grey disc so the ring does not pop against it.
        modifier = Modifier.size(40.dp)
            .liquidMetalRing(
                CircleShape,
                active = true,
                muted = !accent,
            ),
        shape = CircleShape,
        color = if (accent) {
            // Bubble pastel, same family as the user bubble.
            MaterialTheme.colorScheme.primaryContainer
        } else {
            geminiSendDiscColor()
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (accent) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    geminiSendArrowColor()
                },
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Attachments inside the composer: a row of 64 dp thumbnails with an
 * X to remove each one and the file name underneath. Images show the
 * photo; videos and text files show their icon. Scrolls horizontally
 * past five attachments.
 */
@Composable
private fun AttachmentPreviewRow(
    images: List<AttachedImage>,
    videos: List<AttachedVideo>,
    textFiles: List<AttachedTextFile>,
    onRemoveImage: (Int) -> Unit,
    onRemoveVideo: (Int) -> Unit,
    onRemoveTextFile: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hiddenKeys: Set<String> = emptySet(),
    fadeKeys: Set<String> = emptySet(),
    onThumbPositioned: (String, Offset) -> Unit = { _, _ -> },
) {
    val stripScroll = rememberScrollState()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            // Edge items dissolve into the capsule wall instead of
            // being hard-cut when the strip overflows (user,
            // 2026-12-13); no fade at either end at rest. The mask
            // sits OUTSIDE horizontalScroll so it is sized to the
            // viewport, not the scrolled content.
            .horizontalFadingEdges(
                fadeStart = stripScroll.canScrollBackward,
                fadeEnd = stripScroll.canScrollForward,
            )
            .horizontalScroll(stripScroll),
    ) {
        images.forEachIndexed { index, image ->
            key(attachmentKey(image)) {
            AttachmentThumb(
                label = stringResource(R.string.chat_attachment, index + 1),
                onRemove = { onRemoveImage(index) },
                hidden = attachmentKey(image) in hiddenKeys,
                fadeIn = attachmentKey(image) in fadeKeys,
                modifier = Modifier.onGloballyPositioned {
                    onThumbPositioned(attachmentKey(image), it.positionInWindow())
                },
            ) {
                val bitmap = rememberThumbnailBitmap(image.dataUrl)
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // While the thumbnail decodes, the image icon
                    // marks the slot — never a blank box.
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_image),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            }
        }
    videos.forEachIndexed { index, video ->
            key(attachmentKey(video)) {
            AttachmentThumb(
                label = video.name,
                onRemove = { onRemoveVideo(index) },
                hidden = attachmentKey(video) in hiddenKeys,
                fadeIn = attachmentKey(video) in fadeKeys,
                modifier = Modifier.onGloballyPositioned {
                    onThumbPositioned(attachmentKey(video), it.positionInWindow())
                },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_video),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
            }
        }
    textFiles.forEachIndexed { index, file ->
            key(attachmentKey(file)) {
            AttachmentThumb(
                label = file.name,
                onRemove = { onRemoveTextFile(index) },
                hidden = attachmentKey(file) in hiddenKeys,
                fadeIn = attachmentKey(file) in fadeKeys,
                modifier = Modifier.onGloballyPositioned {
                    onThumbPositioned(attachmentKey(file), it.positionInWindow())
                },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_file_text),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
            }
        }
    }
}

private enum class AttachmentKind { IMAGE, VIDEO, TEXT_FILE }

/** One attachment on its way into the composer (fly-in). */
private data class FlyingAttachment(
    val key: String,
    val kind: AttachmentKind,
    val slotIndex: Int,
    val stagger: Int = 0,
    val labelIndex: Int = 0,
    val label: String = "",
    val imageDataUrl: String? = null,
)

/** One attachment on its way out (fly-out, the fly-in reversed). */
private data class DepartingAttachment(
    val id: Long,
    val entry: FlyingAttachment,
    val slotWindow: Offset,
    val exitDistancePx: Float,
)

private fun attachmentKey(image: AttachedImage): String =
    "img:" + image.name + ":" + image.dataUrl.hashCode()

private fun attachmentKey(video: AttachedVideo): String =
    "vid:" + video.uri

private fun attachmentKey(file: AttachedTextFile): String =
    "txt:" + file.name + ":" + file.content.hashCode()

/** All current attachments in row order, as fly-in entries. */
private fun attachmentEntries(
    images: List<AttachedImage>,
    videos: List<AttachedVideo>,
    textFiles: List<AttachedTextFile>,
): List<FlyingAttachment> {
    val entries = mutableListOf<FlyingAttachment>()
    images.forEachIndexed { index, image ->
        entries += FlyingAttachment(
            key = attachmentKey(image),
            kind = AttachmentKind.IMAGE,
            slotIndex = entries.size,
            labelIndex = index,
            imageDataUrl = image.dataUrl,
        )
    }
    videos.forEachIndexed { index, video ->
        entries += FlyingAttachment(
            key = attachmentKey(video),
            kind = AttachmentKind.VIDEO,
            slotIndex = entries.size,
            labelIndex = index,
            label = video.name,
        )
    }
    textFiles.forEachIndexed { index, file ->
        entries += FlyingAttachment(
            key = attachmentKey(file),
            kind = AttachmentKind.TEXT_FILE,
            slotIndex = entries.size,
            labelIndex = index,
            label = file.name,
        )
    }
    return entries
}

/**
 * The flying copy of a just-added attachment: jumps from the
 * bottom of the phone in a soft arc (bowed sideways, slight
 * tilt, growing as it comes) and settles into its slot over
 * 780 ms, starting 200 ms after the attachment arrives
 * (user 2026-12-13: the speed was good, just start half a
 * second later so the flight is actually seen), staggered
 * 90 ms per file when several arrive together. The easing
 * is a gentle decelerate, NOT the
 * front-loaded ease-out-quint: with quint most of the travel
 * happened in the first fifth of the duration, so combined
 * with the old 480 dp off-screen start the flight was
 * effectively invisible (user, 2026-12-12: the effect was
 * never seen). On landing it hands over to the real
 * thumbnail already laid out underneath — no layout jump.
 */
@Composable
private fun FlyingAttachmentThumb(
    flying: FlyingAttachment,
    slotOffset: IntOffset,
    startDistancePx: Float,
    startCenterX: Float,
    onRemove: () -> Unit,
    onLanded: () -> Unit,
    reversed: Boolean = false,
) {
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(flying.key, reversed) {
        // Arrival waits half a second so the flight is seen;
        // departure starts immediately (user, 2026-12-13: no
        // delay on removal). Same 780 ms either way.
        if (!reversed) delay(200L + flying.stagger * 90L)
        progress.animateTo(1f, tween(780, easing = LinearEasing))
        onLanded()
    }
    val label = if (flying.kind == AttachmentKind.IMAGE) {
        stringResource(R.string.chat_attachment, flying.labelIndex + 1)
    } else {
        flying.label
    }
    Box(
        modifier = Modifier
            .offset { slotOffset }
            .zIndex(2f)
            .graphicsLayer {
                // Arrival easing applied to the linear clock;
                // departure is its exact time-reverse, so the
                // file retraces the arc it arrived on, out
                // through the bottom of the phone.
                val flightEasing = CubicBezierEasing(0.2f, 0.65f, 0.3f, 1f)
                val p = if (reversed) {
                    // NOT flightEasing(1 - t): the arrival ease
                    // decelerates into the slot, so its mirror
                    // barely moves at first — the copy hung in
                    // the air while the capsule shrank under it
                    // (user, 2026-12-13). Departure leaves at
                    // once and gathers speed out the bottom.
                    val t = progress.value
                    1f - t * (0.8f + 0.2f * t)
                } else {
                    flightEasing.transform(progress.value)
                }
                val arc = sin(p * Math.PI.toFloat())
                val startX = startCenterX - slotOffset.x -
                    with(density) { 36.dp.toPx() }
                translationX = startX * (1f - p) - arc * with(density) { 24.dp.toPx() }
                translationY = startDistancePx * (1f - p) -
                    arc * with(density) { 18.dp.toPx() }
                val scale = 0.7f + 0.3f * p + arc * 0.05f
                scaleX = scale
                scaleY = scale
                rotationZ = (1f - p) * -9f
                // Fully opaque from the first frame: it enters
                // from below the bottom edge, so no fade is
                // needed to hide the start.
                alpha = 1f
                shadowElevation = (1f - p) * with(density) { 18.dp.toPx() }
            },
    ) {
        AttachmentThumb(label = label, onRemove = onRemove) {
            when (flying.kind) {
                AttachmentKind.IMAGE -> {
                    val bitmap = flying.imageDataUrl?.let { rememberThumbnailBitmap(it) }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_image),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                AttachmentKind.VIDEO -> Icon(
                    painter = painterResource(R.drawable.ic_keyline_video),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
                AttachmentKind.TEXT_FILE -> Icon(
                    painter = painterResource(R.drawable.ic_keyline_file_text),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** One attachment in the composer: thumbnail + X + file name. */
@Composable
private fun AttachmentThumb(
    label: String,
    onRemove: () -> Unit,
    hidden: Boolean = false,
    fadeIn: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // Hidden while its flying copy is in the air (the slot is
    // already laid out, so landing causes no layout jump);
    // fadeIn is the reduced-motion arrival.
    val fade = remember { Animatable(if (fadeIn) 0f else 1f) }
    LaunchedEffect(fadeIn) {
        if (fadeIn) fade.animateTo(1f, tween(220, easing = EaseOutQuint))
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.width(72.dp).graphicsLayer {
            alpha = if (hidden) 0f else fade.value
        },
    ) {
        Box(modifier = Modifier.size(64.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
                content = content,
            )
            // Remove target is 28 dp (WCAG 2.5.8 needs 24 dp minimum;
            // the old 20 dp circle failed it) with a 16 dp glyph — the
            // keyline sheet forbids scaling a 24-grid icon below 16 dp.
            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .size(28.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_x),
                        contentDescription = stringResource(R.string.chat_remove_attachment),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** Decodes a thumbnail from an attached image's data URL, off the
 * main thread. Null while decoding or when the data is bad. */
@Composable
private fun rememberThumbnailBitmap(dataUrl: String): ImageBitmap? {
    var bitmap by remember(dataUrl) {
        mutableStateOf(ThumbnailCache.get(dataUrl))
    }
    LaunchedEffect(dataUrl) {
        if (bitmap != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val base64 = dataUrl.substringAfter(",", "")
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
            }.getOrNull()
        }
        if (decoded != null) ThumbnailCache.put(dataUrl, decoded)
        bitmap = decoded
    }
    return bitmap
}

/** Small decoded-thumbnail cache so the attachment strip does
 * not re-decode the same image every time it scrolls back. */
private object ThumbnailCache {
    private const val MAX = 24
    private val cache = object :
        LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ImageBitmap>?,
        ): Boolean = size > MAX
    }

    @Synchronized
    fun get(key: String): ImageBitmap? = cache[key]

    @Synchronized
    fun put(key: String, bitmap: ImageBitmap) {
        cache[key] = bitmap
    }
}

/**
 * The + menu: Camera / Photos / Videos / Files, as a small floating
 * dropdown card anchored to the + button (photo 2: rounded, soft
 * shadow, icon + label rows) — NOT a bottom sheet. The composer sits
 * at the bottom of the screen, so the menu opens ABOVE the button
 * (the dropdown positions itself where there is room). No title:
 * the reference has none. The + button opens this menu first, never
 * a picker directly; tapping a row runs that picker and closes it.
 */
@Composable
private fun AttachmentMenu(
    onDismiss: () -> Unit,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onVideos: () -> Unit,
    onFiles: () -> Unit,
) {
    VibeDropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_attach_camera)) },
            onClick = onCamera,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_camera),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_attach_photos)) },
            onClick = onPhotos,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_image),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_attach_videos)) },
            onClick = onVideos,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_video),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_attach_files)) },
            onClick = onFiles,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
    }
}

/**
 * The more (⋯) menu: the chat-level actions, as a small floating
 * dropdown card anchored to the ⋯ button (photo 2: rounded, soft
 * shadow, icon + label rows) — NOT a bottom sheet. Rows: Text to
 * voice (reads the last reply aloud; Stop while speaking),
 * Auto-read replies (a Switch — the same pref the Voice page
 * owns), Export chat (saves a .md file), Share (the Markdown via
 * the share sheet). Below them, the context limit section: a
 * horizontal fill bar with the numbers underneath. Nothing here is
 * a dead row — every action does something real.
 *
 * Read aloud and Auto-read do NOT dismiss the menu (the user may
 * toggle and read in one open); Export and Share dismiss (their
 * call-site lambdas close it before launching).
 */
@Composable
private fun MoreMenu(
    proMode: Boolean,
    speaking: Boolean,
    autoRead: Boolean,
    modelName: String?,
    contextLimit: Int,
    contextUsed: Long,
    contextEstimated: Boolean,
    autoCompress: Boolean,
    compressed: Boolean,
    compressing: Boolean,
    onToggleAutoCompress: () -> Unit,
    onDismiss: () -> Unit,
    onReadAloud: () -> Unit,
    onToggleAutoRead: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
) {
    VibeDropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        // Compact panel (user, 2026-12-13: the menu had grown
        // too large) — fixed narrow width, tighter rows below.
        width = 264.dp,
    ) {
        // Small muted header, like the per-chat menu's date header.
        Text(
            text = stringResource(R.string.chat_more_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        DropdownMenuItem(
            modifier = Modifier.height(44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            text = {
                Text(
                    stringResource(
                        if (speaking) R.string.chat_more_stop_reading
                        else R.string.chat_more_read_aloud,
                    ),
                )
            },
            onClick = onReadAloud,
            leadingIcon = {
                Icon(
                    painter = painterResource(
                        if (speaking) R.drawable.ic_keyline_circle_stop
                        else R.drawable.ic_keyline_play,
                    ),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        // Auto-read: a Switch row in the same row shape as the
        // menu items (24 dp icon, 12 dp gap, label, Switch at the
        // end). Both the row and the Switch toggle — they never
        // double-fire, because a tap on the Switch is consumed
        // by the Switch itself and never reaches the row (the
        // same pattern the bottom-sheet version already used).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = null, indication = null, onClick = onToggleAutoRead)
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .height(44.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_volume),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.chat_more_auto_read),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            VibeSwitch(checked = autoRead, onCheckedChange = { onToggleAutoRead() })
        }
        DropdownMenuItem(
            modifier = Modifier.height(44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            text = { Text(stringResource(R.string.chat_more_export)) },
            onClick = onExport,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        DropdownMenuItem(
            modifier = Modifier.height(44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            text = { Text(stringResource(R.string.chat_more_share)) },
            onClick = onShare,
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_share),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
        )
        // Context numbers + Auto compress are Pro-mode
        // information (user, 2026-12-13); without it this menu
        // is just read/export/share. Auto compress itself
        // keeps working at its stored setting either way.
        if (proMode) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ContextLimitSection(
                    modelName = modelName,
                    contextLimit = contextLimit,
                    contextUsed = contextUsed,
                    contextEstimated = contextEstimated,
                    compressed = compressed,
                    compressing = compressing,
                )
            }
            // Auto compress: same switch-row shape as Auto-read.
            // Summarises older turns past 80% of the window before a
            // send; the visible chat is never changed.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = null, indication = null, onClick = onToggleAutoCompress)
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .heightIn(min = 44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_gauge),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.chat_more_auto_compress),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.chat_more_auto_compress_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(16.dp))
                VibeSwitch(
                    checked = autoCompress,
                    onCheckedChange = { onToggleAutoCompress() },
                )
            }
        }
    }
}

/**
 * Context usage for the current chat: a horizontal bar that fills
 * with the theme accent and the numbers underneath — "used /
 * limit tokens · %". The limit is the engine's reported window,
 * else the context-length setting (never "unknown" while the
 * setting exists — user, 2026-12-13); usage is the last reply's
 * real prompt tokens when reported, else an estimate from the
 * chat text, labelled as such. A compressed chat says so, and a
 * running summarisation pass says that instead.
 */
@Composable
private fun ContextLimitSection(
    modelName: String?,
    contextLimit: Int,
    contextUsed: Long,
    contextEstimated: Boolean,
    compressed: Boolean,
    compressing: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_gauge),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(R.string.chat_more_context_title),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            if (modelName != null) {
                Text(
                    text = modelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp),
                )
            }
        }
        val fraction = if (contextLimit > 0) {
            (contextUsed.toFloat() / contextLimit.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    // Exact theme bubble, like the Hardware
                    // usage bars (2026-12-12 sweep) — except
                    // BLACK in dark, where the charcoal fill
                    // #2C2C2E sits on the #3A3A3A track at
                    // 1.23:1 and the filled part vanished (same
                    // class as the skeleton lines). There it
                    // takes the readable primary, #E5E5E5 at
                    // 9.03:1 on the track. Coloured themes and
                    // BLACK light are untouched.
                    .background(
                        if (LocalVibeAccent.current == AccentColor.BLACK &&
                            LocalVibeDark.current
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    ),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                R.string.chat_more_context_numbers,
                String.format(Locale.US, "%,d", contextUsed),
                String.format(Locale.US, "%,d", contextLimit),
                (fraction * 100).toInt(),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 36.dp),
        )
        val note = when {
            compressing -> R.string.chat_more_context_compressing
            compressed -> R.string.chat_more_context_compressed
            contextEstimated -> R.string.chat_more_context_estimated
            else -> null
        }
        if (note != null) {
            Text(
                text = stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 36.dp, top = 2.dp),
            )
        }
    }
}

/** A safe .md filename from the chat title: illegal characters
 * replaced, whitespace collapsed, capped at 48 chars. */
private fun exportFileName(title: String): String {
    val clean = title.trim()
        .replace(Regex("""[\\/:*?"<>|]"""), "_")
        .replace(Regex("\\s+"), " ")
        .take(48)
        .trim()
        .takeIf { it.isNotBlank() } ?: "chat"
    return "$clean.md"
}

/** Creates a fresh cache file for the camera and hands the camera app
 * a content URI for it. Null + toast when it cannot be created. */
private fun launchCamera(
    context: Context,
    onUri: (Uri) -> Unit,
    launcher: androidx.activity.result.ActivityResultLauncher<Uri>,
) {
    val file = runCatching {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        File.createTempFile("camera_", ".jpg", dir)
    }.getOrNull()
    val uri = file?.let {
        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
        }.getOrNull()
    }
    if (uri == null) {
        Toast.makeText(context, R.string.chat_camera_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    onUri(uri)
    launcher.launch(uri)
}

/** Deletes only this app's camera temp file for [uri], if it is one. */
private fun deleteCameraTemp(context: Context, uri: Uri) {
    val name = uri.lastPathSegment ?: return
    if (!name.startsWith("camera_") || !name.endsWith(".jpg")) return
    runCatching { File(File(context.cacheDir, "camera"), name).delete() }
}

/** Cap for [chatImePadding] while the drawer is open. Plain
 *  holder, written only from the layout phase. */
private class ImeFreeze {
    var capPx: Int? = null
}

/**
 * `imePadding` that stops reacting to the keyboard while the
 * drawer is open. The drawer search field raises the IME over
 * the chat peek; without the freeze the composer capsule rose
 * and widened for a keyboard that was never its own (user,
 * 2026-12-15). The cap is the IME height at the moment the
 * drawer opened: a composer keyboard on its way down still
 * lowers the capsule smoothly, a search keyboard on its way up
 * changes nothing, and once the IME reaches zero the cap
 * resets so a later search cannot lift the capsule either.
 * Read in the layout phase only — keyboard animation frames
 * relayout this column, they do not recompose the chat.
 */
private fun Modifier.chatImePadding(
    imeInsets: WindowInsets,
    drawerOpen: Boolean,
    freeze: ImeFreeze,
): Modifier =
    layout { measurable, constraints ->
        val imePx = imeInsets.getBottom(this)
        val effectivePx = if (!drawerOpen) {
            freeze.capPx = null
            imePx
        } else {
            // Ratchet down only: if Search is tapped while the
            // composer keyboard is still dismissing, the cap
            // follows it to its lowest point, so the search
            // keyboard rising again cannot lift the capsule
            // partway (audit race, 2026-12-15).
            val capPx = minOf(freeze.capPx ?: imePx, imePx)
            freeze.capPx = capPx
            capPx
        }
        val placeable = measurable.measure(
            constraints.copy(
                minHeight = 0,
                maxHeight = (constraints.maxHeight - effectivePx).coerceAtLeast(0),
            ),
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.placeRelative(0, 0)
        }
    }
