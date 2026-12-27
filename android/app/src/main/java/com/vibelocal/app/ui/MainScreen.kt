package com.vibelocal.app.ui

import android.content.Intent
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameMillis
import androidx.compose.animation.core.tween
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.ChukarProfileStats
import com.vibelocal.app.core.ProfileStats
import com.vibelocal.app.core.ThermalGovernor
import com.vibelocal.app.data.ChatSessionMeta
import com.vibelocal.app.data.TemperatureUnit
import com.vibelocal.app.data.convert
import com.vibelocal.app.data.format
import com.vibelocal.app.ui.api.ApiServerScreen
import com.vibelocal.app.ui.api.ApiServerViewModel
import com.vibelocal.app.ui.chat.ChatScreen
import com.vibelocal.app.ui.chat.ChatViewModel
import com.vibelocal.app.ui.chats.ChatHistoryThreadRow
import com.vibelocal.app.ui.chats.sortedChatSessions
import com.vibelocal.app.ui.common.ErrorBanner
import com.vibelocal.app.ui.common.HoldToConfirmButton
import com.vibelocal.app.ui.common.LocalGlassPageShift
import com.vibelocal.app.ui.common.LocalVibeAnimationsVisible
import com.vibelocal.app.ui.common.NavigationGuard
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.WarningBanner
import com.vibelocal.app.ui.common.bottomScrollFade
import com.vibelocal.app.ui.common.topScrollFade
import com.vibelocal.app.ui.connectors.ConnectorsScreen
import com.vibelocal.app.ui.connectors.ConnectorsViewModel
import com.vibelocal.app.ui.downloads.DownloadsScreen
import com.vibelocal.app.ui.downloads.DownloadsViewModel
import com.vibelocal.app.ui.grid.GridScreen
import com.vibelocal.app.ui.grid.GridViewModel
import com.vibelocal.app.ui.info.AppInfoScreen
import com.vibelocal.app.ui.hub.HubScreen
import com.vibelocal.app.ui.hub.ModelsViewModel
import com.vibelocal.app.ui.launch.LaunchScreen
import com.vibelocal.app.ui.launch.LaunchViewModel
import com.vibelocal.app.ui.leaderboard.LeaderboardScreen
import com.vibelocal.app.ui.leaderboard.LeaderboardViewModel
import com.vibelocal.app.ui.logs.LogsScreen
import com.vibelocal.app.ui.logs.LogsViewModel
import com.vibelocal.app.ui.monitor.MonitorUiState
import com.vibelocal.app.ui.monitor.SystemMonitorScreen
import com.vibelocal.app.ui.monitor.SystemMonitorViewModel
import com.vibelocal.app.ui.onboarding.ONBOARDING_EVERY_ENTRY
import com.vibelocal.app.ui.onboarding.ONBOARDING_FLOW_VERSION
import com.vibelocal.app.ui.onboarding.OnboardingScreen
import com.vibelocal.app.ui.onboarding.shouldShowOnboarding
import com.vibelocal.app.ui.pals.PalsScreen
import com.vibelocal.app.ui.pals.PalsViewModel
import com.vibelocal.app.ui.projects.ProjectEditorDialog
import com.vibelocal.app.ui.projects.ProjectRow
import com.vibelocal.app.ui.projects.ProjectsScreen
import com.vibelocal.app.ui.projects.ProjectsViewModel
import com.vibelocal.app.ui.scan.ScanMatchScreen
import com.vibelocal.app.ui.theme.LocalVibeAccent
import com.vibelocal.app.ui.scan.ScanViewModel
import com.vibelocal.app.ui.settings.ProfileAvatar
import com.vibelocal.app.ui.settings.SettingsPage
import com.vibelocal.app.ui.settings.SettingsScreen
import com.vibelocal.app.ui.settings.SettingsViewModel
import com.vibelocal.app.ui.skills.SkillsScreen
import com.vibelocal.app.ui.skills.SkillsViewModel
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiDrawerMutedTextColor
import com.vibelocal.app.ui.theme.kimiDrawerBottomSurfaceColor
import com.vibelocal.app.ui.theme.kimiDrawerSurfaceColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import com.vibelocal.app.ui.theme.ringArcColor
import com.vibelocal.app.ui.theme.ringTrackColor
import com.vibelocal.app.ui.theme.sidebarBackground
import com.vibelocal.app.ui.theme.sidebarForeground
import com.vibelocal.app.ui.vibebench.VibeBenchScreen
import com.vibelocal.app.ui.vibebench.VibeBenchViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Drawer-first navigation (parity spec §1). There is deliberately NO bottom
 * bar — the reference has none, and the old 5-tab bar (whose "Leaderboard"
 * label wrapped at 390 px) is deleted. The drawer is the primary nav.
 *
 * The drawer itself holds four menu items (redesign): Models, Skills,
 * Connectors, Benchmark — plus New Chat and the live status strip at the top, the
 * Projects and Chat history sections below them, a plain Search
 * row above Models, and the local profile card pinned at the
 * bottom (tap it and it slides down to reveal the search field
 * underneath; its gear opens Settings). Every other destination moved
 * into Settings as a grouped-card row, so all 35 PARITY routes stay
 * reachable; the full Projects screen is still reachable from
 * Settings, and the thread history lives in the drawer itself.
 *
 * Icons are stroke drawables ONLY, each with an EXPLICIT tint (selected /
 * unselected from the sidebar tokens). The drawables' own
 * `?android:attr/colorControlNormal` resolves from the framework theme,
 * not the Compose theme, so an untinted site would be wrong.
 */
enum class VibeDestination(val labelRes: Int, val iconRes: Int) {
    CHAT(R.string.tab_chat, R.drawable.ic_keyline_message_square),
    PROJECTS(R.string.tab_projects, R.drawable.ic_keyline_folder),
    // Hub: the curated mobile catalog first (§2.3), HF search secondary.
    HUB(R.string.tab_hub, R.drawable.ic_keyline_compass),
    DOWNLOADS(R.string.tab_downloads, R.drawable.ic_keyline_download),
    LAUNCH(R.string.tab_launch, R.drawable.ic_keyline_rocket),
    PALS(R.string.tab_pals, R.drawable.ic_keyline_bot),
    SCAN(R.string.tab_scan, R.drawable.ic_keyline_scan),
    LEADERBOARD(R.string.tab_leaderboard, R.drawable.ic_keyline_trophy),
    VIBEBENCH(R.string.tab_vibebench, R.drawable.ic_keyline_zap),
    GRID(R.string.tab_grid, R.drawable.ic_keyline_grid_2x2),
    CONNECTORS(R.string.tab_connectors, R.drawable.ic_keyline_plug),
    SKILLS(R.string.tab_skills, R.drawable.ic_keyline_sparkles),
    LOCAL_API(R.string.tab_local_api, R.drawable.ic_keyline_server),
    LOGS(R.string.tab_logs, R.drawable.ic_keyline_file_text),
    SYSTEM_MONITOR(R.string.tab_system_monitor, R.drawable.ic_keyline_gauge),
    SETTINGS(R.string.tab_settings, R.drawable.ic_keyline_settings),
    INFO(R.string.tab_info, R.drawable.ic_keyline_info),
}

/**
 * A ViewModel created on first access, not at composition:
 * cold start builds only chat/projects/monitor; the rest are
 * created when their destination is first opened. Same store
 * and factory as [viewModel], so instances survive rotation
 * and are shared exactly as before.
 */
@Composable
private fun <T : ViewModel> rememberLazyViewModel(
    owner: androidx.lifecycle.ViewModelStoreOwner,
    factory: ViewModelProvider.Factory,
    clazz: Class<T>,
): Lazy<T> = remember(owner, factory, clazz) {
    lazy { ViewModelProvider(owner, factory)[clazz] }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val container = (context.applicationContext as VibeLocalApp).container
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Leaving the composer means leaving chat mode (user,
    // 2026-12-12: tapping the menu means he no longer wants to
    // chat, yet the keyboard stayed up over the drawer). Opening
    // or closing the drawer and every destination change clear
    // focus and hide the keyboard; the draft text itself is
    // untouched, and nothing re-focuses the composer afterwards,
    // so closing the drawer never brings the keyboard back —
    // tapping the composer again does.
    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    // Only chat / projects / monitor are created at startup
    // (drawer + first screen). Every other ViewModel is lazy:
    // created on first navigation to its destination, so cold
    // start does not build 13 screens' state (and their file /
    // model-list reads) nobody asked for yet.
    val vmOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val scanVm: ScanViewModel by rememberLazyViewModel(vmOwner, ScanViewModel.Factory, ScanViewModel::class.java)
    val leaderboardVm: LeaderboardViewModel by rememberLazyViewModel(vmOwner, LeaderboardViewModel.Factory, LeaderboardViewModel::class.java)
    val vibeBenchVm: VibeBenchViewModel by rememberLazyViewModel(vmOwner, VibeBenchViewModel.Factory, VibeBenchViewModel::class.java)
    val chatVm: ChatViewModel = viewModel(factory = ChatViewModel.Factory)
    // Floating Phone Use bubble instruction: send it to the
    // local model, loading the selected model first if needed.
    LaunchedEffect(Unit) {
        com.vibelocal.app.data.ComputerUseSession
            .pendingInstruction.collect { instruction ->
                if (!instruction.isNullOrBlank()) {
                    com.vibelocal.app.data.ComputerUseSession
                        .consumeInstruction()
                    chatVm.ensureModelForPhoneUse()
                    chatVm.send(instruction)
                }
            }
    }
    val gridVm: GridViewModel by rememberLazyViewModel(vmOwner, GridViewModel.Factory, GridViewModel::class.java)
    val modelsVm: ModelsViewModel by rememberLazyViewModel(vmOwner, ModelsViewModel.Factory, ModelsViewModel::class.java)
    val palsVm: PalsViewModel by rememberLazyViewModel(vmOwner, PalsViewModel.Factory, PalsViewModel::class.java)
    val settingsVm: SettingsViewModel by rememberLazyViewModel(vmOwner, SettingsViewModel.Factory, SettingsViewModel::class.java)
    val projectsVm: ProjectsViewModel = viewModel(factory = ProjectsViewModel.Factory)
    val downloadsVm: DownloadsViewModel by rememberLazyViewModel(vmOwner, DownloadsViewModel.Factory, DownloadsViewModel::class.java)
    val launchVm: LaunchViewModel by rememberLazyViewModel(vmOwner, LaunchViewModel.Factory, LaunchViewModel::class.java)
    val apiVm: ApiServerViewModel by rememberLazyViewModel(vmOwner, ApiServerViewModel.Factory, ApiServerViewModel::class.java)
    val logsVm: LogsViewModel by rememberLazyViewModel(vmOwner, LogsViewModel.Factory, LogsViewModel::class.java)
    // System Monitor polls itself every 5 s; its ViewModel is created
    // here (not by the screen) so the drawer live strip reads the SAME
    // state — one sampler, not two. The screen below gets
    // this same instance.
    val monitorVm: SystemMonitorViewModel = viewModel(factory = SystemMonitorViewModel.Factory)
    // Deliberately NOT collected here: the drawer reads monitor/chat
    // state inside its own subtree (like projectsVm), so the 2-5 s
    // polls recompose only the drawer — collecting at this root
    // recomposed the whole page (Settings included) on every poll,
    // which stuttered badly while a reply was generating.
    val connectorsVm: ConnectorsViewModel by rememberLazyViewModel(vmOwner, ConnectorsViewModel.Factory, ConnectorsViewModel::class.java)
    val skillsVm: SkillsViewModel by rememberLazyViewModel(vmOwner, SkillsViewModel.Factory, SkillsViewModel::class.java)

    var destination by rememberSaveable { mutableStateOf(VibeDestination.CHAT) }
    // Where Back from the current destination returns to: the
    // destination it was opened from. Screens opened from the
    // Settings landing (Connectors, Benchmark, Models, ...) must
    // return to the Settings panel, not skip it straight to Chat
    // (user, 2026-12-14 — it felt like a double back). Null on
    // Chat itself.
    var backTarget by rememberSaveable { mutableStateOf<VibeDestination?>(null) }
    // Whether that back step also reopens the drawer: a section
    // opened FROM the left menu (Skills, Models, Connectors, Benchmark,
    // Settings, a project) backs to the menu itself, not straight
    // to the main chat — going to Chat from there is the user's
    // own manual step (close the drawer / pick a chat), user
    // 2026-12-15. The landing page under the reopened drawer is
    // Chat, so closing it manually lands on Chat.
    var backOpensDrawer by rememberSaveable { mutableStateOf(false) }
    // The backOpensDrawer value to restore when back lands on a
    // non-Chat target (the Settings panel): Settings opened from
    // the drawer, then a section opened from Settings, must back
    // section -> Settings panel -> drawer, keeping the drawer's
    // claim through the middle step.
    var backTargetOpensDrawer by rememberSaveable { mutableStateOf(false) }
    // A child screen one level deep (Settings sub-page, project
    // detail) owns system back itself; while it reports open, the
    // destination-level handler below stays disabled so back can
    // never skip the middle level (sub-page -> Chat, user
    // 2026-12-13) regardless of handler registration order.
    var childBackOpen by remember { mutableStateOf(false) }
    // Chat search query, shared by the drawer's bottom search field
    // and the Chat history section it filters.
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }
    // The project to open (detail view) when navigating to PROJECTS
    // from the drawer section; null when arriving from Settings.
    // Spent when leaving PROJECTS (see the LaunchedEffect below).
    var projectsOpenId by rememberSaveable { mutableStateOf<String?>(null) }
    // Bumped on every drawer project tap so tapping the same project
    // twice in a row still re-selects it in ProjectsScreen.
    var projectsOpenToken by rememberSaveable { mutableStateOf(0) }
    // Settings sub-page to open directly (PROVIDERS from the model
    // picker's Context length row); null = the landing page. Spent
    // by SettingsScreen on arrival, so a later plain visit lands
    // on the landing page again.
    var settingsStartPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    // Page-over-drawer mechanics (user, 2026-12-12: "don't make the
    // menu full-width; corners like the photo — as if the chat page
    // was higher and the menu under it"): the drawer lives UNDER the
    // page; opening slides the page right by [drawerProgress] of the
    // drawer width, rounding its corners and lifting its shadow as
    // it goes (Kimi). No scrim — the page stays bright.
    val drawerProgress = remember { Animatable(0f) }
    var drawerOpenTarget by rememberSaveable { mutableStateOf(false) }
    fun setDrawerOpen(open: Boolean) {
        // Both ways: opening drops the composer's keyboard,
        // closing drops the drawer search field's.
        dismissKeyboard()
        drawerOpenTarget = open
        scope.launch {
            drawerProgress.animateTo(
                if (open) 1f else 0f,
                animationSpec = tween(durationMillis = 320),
            )
        }
    }
    // First run of the current flow version, then never again.
    // Versioned, not the old onboardingDone flag: that flag was
    // already true on existing installs, which hid the new
    // survey flow from everyone who upgraded.
    var showOnboarding by rememberSaveable {
        mutableStateOf(shouldShowOnboarding(container.prefs.onboardingFlowVersion))
    }

    // Idle auto-unload only counts while the app is in the background:
    // the model stays loaded while the app is open, and unloads after
    // the configured idle time once it is left alone. ON_START also
    // fires on first composition (harmless: nothing is loaded yet).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> container.idleTimer.onAppForegrounded()
                Lifecycle.Event.ON_STOP -> {
                    container.idleTimer.onAppBackgrounded()
                    // TEMPORARY: re-arm the onboarding so the next
                    // entry shows it again (bug hunting); see
                    // ONBOARDING_EVERY_ENTRY.
                    if (ONBOARDING_EVERY_ENTRY) showOnboarding = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val drawerMoving by remember { derivedStateOf { drawerProgress.value > 0.01f } }
    // Back closes the drawer first instead of leaving the app.
    BackHandler(enabled = drawerOpenTarget || drawerMoving) {
        if (NavigationGuard.tryNavigate()) setDrawerOpen(false)
    }

    // Every destination change goes through the shared navigation
    // debounce (see NavigationGuard): the back discs of stacked
    // screens share one spot, so a double-tap must not chain two
    // steps (Settings sub-page -> landing -> Chat).
    fun goTo(dest: VibeDestination, fromDrawer: Boolean = false): Boolean {
        if (!NavigationGuard.tryNavigate()) return false
        // Leaving Settings for one of its sections: remember how
        // Settings itself backs, so returning to the panel
        // restores it (drawer-open if Settings came from the
        // drawer, plain Chat if it came from Chat).
        if (destination == VibeDestination.SETTINGS &&
            dest != VibeDestination.CHAT &&
            dest != VibeDestination.SETTINGS
        ) {
            backTargetOpensDrawer = backOpensDrawer
        }
        backTarget = when {
            dest == VibeDestination.CHAT -> null
            // Settings itself always backs to Chat; anything opened
            // FROM Settings backs to the Settings panel.
            dest == VibeDestination.SETTINGS -> VibeDestination.CHAT
            destination == VibeDestination.SETTINGS -> VibeDestination.SETTINGS
            else -> VibeDestination.CHAT
        }
        // Only a drawer opening earns the drawer on the way back;
        // Chat/Settings openings back to their closed page.
        backOpensDrawer = fromDrawer && dest != VibeDestination.CHAT
        destination = dest
        return true
    }

    fun navigateTo(dest: VibeDestination, fromDrawer: Boolean = false) {
        // Tapping the current destination in the drawer just
        // closes it; that is not a navigation step.
        if (dest == destination) {
            setDrawerOpen(false)
            return
        }
        if (goTo(dest, fromDrawer)) setDrawerOpen(false)
    }

    // One back step to wherever the current destination was
    // opened from — shared by every screen's back disc and the
    // system back handler below, so the two can never disagree.
    // A drawer-opened section lands on Chat with the drawer
    // reopened over it (the menu the user came from); closing
    // the drawer from there is their manual step to Chat.
    fun navigateBack() {
        val target = backTarget ?: VibeDestination.CHAT
        val reopenDrawer = backOpensDrawer
        val restoreOpensDrawer = backTargetOpensDrawer
        if (!NavigationGuard.tryNavigate()) return
        destination = target
        // The only non-Chat landing is the Settings panel, which
        // itself backs to Chat — with the drawer claim it had
        // before its section was opened.
        backTarget = if (target == VibeDestination.CHAT) {
            null
        } else {
            VibeDestination.CHAT
        }
        backOpensDrawer = target != VibeDestination.CHAT && restoreOpensDrawer
        backTargetOpensDrawer = false
        setDrawerOpen(reopenDrawer)
    }

    // Back hierarchy, explicit: drawer first, then a child screen
    // one level deep (Settings sub-page -> Settings landing,
    // project detail -> list; those screens handle it and report
    // via childBackOpen), then one step to wherever this
    // destination was opened from (Settings panel for screens
    // opened from Settings, the reopened drawer for sections
    // opened from the drawer, Chat otherwise). The model picker
    // lives on Chat, where this handler is disabled, so its own
    // handler closes it first.
    BackHandler(
        enabled = destination != VibeDestination.CHAT &&
            !drawerOpenTarget && !drawerMoving &&
            !childBackOpen,
    ) {
        navigateBack()
    }

    // Each screen re-reads shared prefs/files when it is shown: values
    // edited on another screen (Settings, Models) must not stay stale.
    // (Chat refreshes itself in ChatScreen; it is not listed here.)
    LaunchedEffect(destination) {
        childBackOpen = false
        // Navigating anywhere (including the direct destination
        // assignments that bypass navigateTo, e.g. chat -> Models)
        // leaves the previous screen's text field behind.
        dismissKeyboard()
        // A drawer project tap pre-selects its detail; once we leave
        // Projects the pre-selection is spent, so arriving from
        // Settings later shows the plain list.
        if (destination != VibeDestination.PROJECTS) projectsOpenId = null
        when (destination) {
            VibeDestination.HUB -> {
                modelsVm.refreshModels()
                modelsVm.refreshFreeRam()
            }
            VibeDestination.PALS -> palsVm.refresh()
            VibeDestination.VIBEBENCH -> {
                vibeBenchVm.refreshModels()
                vibeBenchVm.refreshHistory()
            }
            VibeDestination.SETTINGS -> settingsVm.refresh()
            VibeDestination.PROJECTS -> projectsVm.refresh()
            VibeDestination.DOWNLOADS -> downloadsVm.refresh()
            VibeDestination.LAUNCH -> launchVm.refresh()
            VibeDestination.CONNECTORS -> connectorsVm.refresh()
            VibeDestination.SKILLS -> skillsVm.refresh()
            VibeDestination.LOCAL_API -> apiVm.refresh()
            // Logs / System Monitor poll only while visible;
            // their screens register themselves.
            else -> Unit
        }
    }

    // Fresh project data the moment the drawer opens: the Projects
    // section lists live projects, and edits made on the Projects
    // screen must not stay stale behind it.
    LaunchedEffect(drawerOpenTarget) {
        // Drawer stats: instant sample on open, every 5 s while
        // open, every 30 s while closed (foreground only).
        monitorVm.setVisible("drawer", drawerOpenTarget)
        if (drawerOpenTarget) projectsVm.refresh()
    }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    val openDrawer: () -> Unit = { setDrawerOpen(true) }

    fun finishOnboarding(dest: VibeDestination) {
        container.prefs.onboardingDone = true
        container.prefs.onboardingFlowVersion = ONBOARDING_FLOW_VERSION
        showOnboarding = false
        navigateTo(dest)
    }

    if (showOnboarding) {
        OnboardingScreen(onDone = { finishOnboarding(VibeDestination.CHAT) })
        return
    }

    // Page-over-drawer (Kimi mechanics, measured from
    // 1000058171_4_hply.png, 920 px = 411 dp, 2.238 px/dp): the
    // drawer is UNDER the page. Open, the page's left edge sits at
    // x~783 px (85% — 332 dp of 390, a 58 dp peek, NOT full-width),
    // its top/bottom edges inset ~42 px = 19 dp (scaleY ~0.958),
    // left corners rounded r~65 px = 29 dp (circle fit on both
    // corners), and a soft shadow falls left onto the sheet:
    // #F5F5F5 darkening to #E9E9E9 at the edge over ~35 px = 16 dp
    // (peak ~5% black). No scrim; the page stays bright (#F9F9F9).
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(sidebarBackground()),
    ) {
        val density = LocalDensity.current
        // 332 dp on a 390 dp phone; narrower screens keep the same
        // 85% proportion so the peek never vanishes.
        val drawerWidth = minOf(332.dp, maxWidth * 0.85f)
        val drawerWidthPx = with(density) { drawerWidth.toPx() }
        // Boolean only in composition; the float is read inside
        // graphicsLayer so drag/animation frames do not recompose
        // the whole page+drawer tree.
        val drawerVisible = drawerMoving

        // Horizontal drag that follows the finger, then settles by
        // position/velocity. Used on the left edge strip (closed:
        // swipe in to open — inside chat's 40 dp swipe-to-reply
        // reserve, so the two never fight), on the peek (open:
        // swipe/tap to close) and on the drawer itself (open:
        // swipe left to close; vertical drawer scrolling is
        // untouched — this detector only claims horizontal drags).
        val drawerDrag = Modifier.pointerInput(drawerWidthPx) {
            detectHorizontalDragGestures(
                // Dragging the drawer/peek closed also drops the
                // search keyboard as the drag starts, not only
                // when it settles.
                onDragStart = { dismissKeyboard() },
                onDragEnd = {
                    setDrawerOpen(drawerProgress.value > 0.5f)
                },
                onDragCancel = {
                    setDrawerOpen(drawerProgress.value > 0.5f)
                },
            ) { change, dragAmount ->
                change.consume()
                val next = (drawerProgress.value + dragAmount / drawerWidthPx)
                    .coerceIn(0f, 1f)
                scope.launch { drawerProgress.snapTo(next) }
            }
        }

        // Left-edge swipe-to-open that lets clean taps through
        // (user, 2026-12-12: tapping the hamburger did nothing
        // unless he hit its right edge). First fix (877a18c) made
        // the 36 dp edge strip an Initial-pass observer that
        // consumed nothing — and it STILL ate the tap, because
        // the strip was a sibling OVERLAY on top of the page:
        // Compose hit-testing gives the pointer to the topmost
        // hit sibling, so the page (and the disc on it) was
        // never in the hit path at all, consumed or not. Only
        // the disc's right edge, outside the strip, answered.
        // The detector therefore lives on the page Box itself —
        // an ANCESTOR of the hamburger/back discs — where
        // Initial-pass observation really does see the same
        // pointer the disc sees. It claims only a down that
        // started inside the 36 dp edge zone (inside chat's
        // 40 dp swipe-to-reply reserve) and then moved right
        // past touch slop, more horizontally than vertically;
        // a clean tap anywhere on the disc, and vertical
        // scrolls, reach the page untouched.
        val edgeSwipeOpen = Modifier.pointerInput(drawerWidthPx) {
            val touchSlop = viewConfiguration.touchSlop
            val edgeWidthPx = 36.dp.toPx()
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                        .changes.firstOrNull { it.changedToDown() }
                        ?: continue
                    var claimed = false
                    var lastX = down.position.x
                    val startX = down.position.x
                    val startY = down.position.y
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes
                            .firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (claimed) {
                                change.consume()
                                setDrawerOpen(drawerProgress.value > 0.5f)
                            }
                            break
                        }
                        val dx = change.position.x - lastX
                        lastX = change.position.x
                        if (!claimed) {
                            val totalDx = change.position.x - startX
                            val totalDy = change.position.y - startY
                            if (shouldClaimEdgeSwipe(
                                    startX, totalDx, totalDy,
                                    touchSlop, edgeWidthPx,
                                )
                            ) {
                                claimed = true
                                // A real edge swipe is opening the
                                // drawer: drop the keyboard now, as
                                // the page starts sliding, instead of
                                // leaving it up over the drawer.
                                dismissKeyboard()
                                change.consume()
                                val next = (drawerProgress.value +
                                    totalDx / drawerWidthPx).coerceIn(0f, 1f)
                                scope.launch { drawerProgress.snapTo(next) }
                            }
                        } else {
                            change.consume()
                            val next = (drawerProgress.value +
                                dx / drawerWidthPx).coerceIn(0f, 1f)
                            scope.launch { drawerProgress.snapTo(next) }
                        }
                    }
                }
            }
        }

        // The drawer, under the page. It carries its own system-bar
        // insets (the old ModalDrawerSheet did this implicitly).
        Box(
            modifier = Modifier
                .width(drawerWidth)
                .fillMaxHeight()
                .then(if (drawerVisible) drawerDrag else Modifier)
                .statusBarsPadding()
                .navigationBarsPadding()
                // The drawer's own search field owns the keyboard
                // while the drawer is open: its pill rides above
                // the IME instead of hiding behind it (and the
                // chat page behind the drawer no longer reacts to
                // that keyboard — see ChatScreen's frozen IME
                // padding, user 2026-12-15).
                .imePadding(),
        ) {
            // The drawer sheet is a plain background Box, not a
            // Surface, so nothing provided a content colour and
            // every uncoloured Text in here (chat titles, New
            // workspace, project names) fell back to black —
            // invisible on the dark sheet (user, 2026-12-13).
            // Provide the sidebar foreground for the whole drawer.
            CompositionLocalProvider(
                LocalContentColor provides sidebarForeground(),
            ) {
        DrawerContent(
            // The New chat capsule's rising dots animate only
            // while the drawer is actually visible.
            visible = drawerVisible,
            monitorVm = monitorVm,
            destination = destination,
            chatVm = chatVm,
            projectsVm = projectsVm,
            chatSearchQuery = chatSearchQuery,
            onChatSearchQueryChange = { chatSearchQuery = it },
            onNavigate = { dest -> navigateTo(dest, fromDrawer = true) },
            onNewChat = {
                if (NavigationGuard.tryNavigate()) {
                    chatVm.newChat()
                    backTarget = null
                    backOpensDrawer = false
                    destination = VibeDestination.CHAT
                    setDrawerOpen(false)
                }
            },
            onNewTemporaryChat = {
                if (NavigationGuard.tryNavigate()) {
                    chatVm.newTemporaryChat()
                    backTarget = null
                    backOpensDrawer = false
                    destination = VibeDestination.CHAT
                    setDrawerOpen(false)
                }
            },
            onOpenSession = { id ->
                if (NavigationGuard.tryNavigate()) {
                    chatVm.openSession(id)
                    backTarget = null
                    backOpensDrawer = false
                    destination = VibeDestination.CHAT
                    setDrawerOpen(false)
                }
            },
            onRenameSession = { id, title -> chatVm.renameSession(id, title) },
            onArchiveSession = { id -> chatVm.archiveSession(id) },
            onDeleteSession = { id -> chatVm.deleteSession(id) },
            onPinSession = { id, pinned -> chatVm.pinSession(id, pinned) },
            onExportSession = { id ->
                scope.launch {
                    chatVm.exportSessionMarkdown(id)?.let { shareText(it) }
                }
            },
            onToggleSelectionMode = chatVm::toggleSelectionMode,
            onToggleSelectSession = chatVm::toggleSelectSession,
            onSelectAllSessions = chatVm::selectAllSessions,
            onDeleteSelected = chatVm::deleteSelected,
            onExportSelected = {
                scope.launch {
                    chatVm.exportSelectedMarkdown()?.let { shareText(it) }
                }
            },
            onOpenProject = { id ->
                if (NavigationGuard.tryNavigate()) {
                    projectsOpenId = id
                    projectsOpenToken++
                    backTarget = VibeDestination.CHAT
                    backOpensDrawer = true
                    destination = VibeDestination.PROJECTS
                    setDrawerOpen(false)
                }
            },
            onNavigateSettings = {
                settingsStartPage = null
                navigateTo(VibeDestination.SETTINGS, fromDrawer = true)
            },
            onNavigateProfile = {
                // Card tap lands directly on My Profile (user,
                // 2026-12-24); the gear keeps plain Settings.
                settingsStartPage = SettingsPage.PROFILE
                navigateTo(VibeDestination.SETTINGS, fromDrawer = true)
            },
        )
            }
        }

        // Page background, destination-aware: Settings pages sit
        // on the muted grey surface, everything else on the app
        // background. The Scaffold below pads content by the
        // status-bar inset, so this colour is what shows in the
        // status-bar strip — it must match the page, not stay
        // white above a grey page (user, 2026-12-12).
        val pageBackground = if (destination == VibeDestination.SETTINGS) {
            if (com.vibelocal.app.ui.theme.LocalVibeDark.current) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        } else {
            MaterialTheme.colorScheme.background
        }

        // The page, above the drawer: translated right, corners
        // rounded and shadow lifted in proportion to progress.
        // Its decorative animation stays live in the peek the
        // drawer leaves visible (user, 2026-12-14: beauty over
        // optimisation — frozen glass/Zzz in the peek read as
        // broken). Clocks are throttled and still sleep in the
        // background / under reduced motion.
        CompositionLocalProvider(
            LocalVibeAnimationsVisible provides true,
            // Glass surfaces read this in their draw phase so
            // the pill/capsule re-record their visible slice
            // while the page slides (see Glass.kt).
            LocalGlassPageShift provides { drawerProgress.value },
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Edge-swipe observer on the page itself (ancestor
                // of every top-bar disc) — see edgeSwipeOpen. Off
                // while the drawer is open: the peek/drawer drag
                // detectors own closing.
                .then(if (!drawerOpenTarget) edgeSwipeOpen else Modifier)
                .graphicsLayer {
                    val progress = drawerProgress.value
                    translationX = drawerWidthPx * progress
                    // Scale from the TOP edge, not the centre
                    // (user, 2026-12-12): centre-origin scaleY
                    // pushed the chat top buttons ~18 dp below
                    // the drawer's New chat row when open. Top
                    // origin keeps both top rows exactly aligned
                    // (same status inset + 12 dp); the page
                    // still shrinks away at the bottom.
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleY = 1f - 0.042f * progress
                    shape = RoundedCornerShape(29.dp * progress)
                    clip = progress > 0.001f
                    shadowElevation = with(density) { (24.dp * progress).toPx() }
                    ambientShadowColor = Color.Black.copy(alpha = 0.05f)
                    spotShadowColor = Color.Black.copy(alpha = 0.08f)
                }
                .background(pageBackground),
        ) {
        Scaffold(
            containerColor = pageBackground,
            // Every destination below relies on this padding
            // carrying the status-bar inset (edge-to-edge is on in
            // MainActivity), so screens add only their own
            // breathing room on top of it — e.g. the chat top bar's
            // 24 dp camera-hole clearance. Removing this would put
            // every top bar under the punch-hole camera.
            // IgnoringVisibility: the inset must not move when the
            // status/navigation bar appearance flips with a
            // light/dark mode change — with plain systemBars the
            // page ticked up/down on every theme change (user,
            // 2026-12-12).
            contentWindowInsets = WindowInsets.systemBarsIgnoringVisibility,
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                // Global safety banners (native fallback, thermal, memory).
                // Isolated in their own composable so the 2 s memory /
                // 5 s thermal polls restart only this banner column —
                // never the drawer or the screens below.
                SafetyBanners(container)

                Box(modifier = Modifier.weight(1f)) {
                    when (destination) {
                        VibeDestination.SCAN -> ScanMatchScreen(scanVm, onBack = { navigateBack() })
                        VibeDestination.LEADERBOARD -> LeaderboardScreen(leaderboardVm, onBack = { navigateBack() })
                        VibeDestination.VIBEBENCH -> VibeBenchScreen(vibeBenchVm, onBack = { navigateBack() }, onShareText = ::shareText)
                        VibeDestination.CHAT -> ChatScreen(
                            onOpenDrawer = openDrawer,
                            onNavigateModels = { goTo(VibeDestination.HUB) },
                            onNavigateSettings = { goTo(VibeDestination.SETTINGS) },
                            onNavigateModelDefaults = {
                                if (!NavigationGuard.tryNavigate()) {
                                    false
                                } else {
                                    settingsStartPage = SettingsPage.PROVIDERS
                                    backTarget = VibeDestination.CHAT
                                    backOpensDrawer = false
                                    destination = VibeDestination.SETTINGS
                                    true
                                }
                            },
                            onShareText = ::shareText,
                            drawerOpen = drawerOpenTarget,
                            viewModel = chatVm,
                        )
                        VibeDestination.GRID -> GridScreen(gridVm, onBack = { navigateBack() })
                        VibeDestination.HUB -> HubScreen(
                            onNavigateChat = {
                                modelsVm.refreshModels()
                                chatVm.refreshModels()
                                goTo(VibeDestination.CHAT)
                            },
                            onBack = { navigateBack() },
                            viewModel = modelsVm,
                        )
                        VibeDestination.PROJECTS -> ProjectsScreen(
                            onOpenThread = { id ->
                                if (NavigationGuard.tryNavigate()) {
                                    chatVm.openSession(id)
                                    backTarget = null
                                    backOpensDrawer = false
                                    destination = VibeDestination.CHAT
                                }
                            },
                            onBack = { navigateBack() },
                            onDetailOpenChanged = { childBackOpen = it },
                            viewModel = projectsVm,
                            openProjectId = projectsOpenId,
                            openProjectToken = projectsOpenToken,
                        )
                        VibeDestination.DOWNLOADS -> DownloadsScreen(
                            onNavigateChat = { goTo(VibeDestination.CHAT) },
                            onBack = { navigateBack() },
                            viewModel = downloadsVm,
                        )
                        VibeDestination.LAUNCH -> LaunchScreen(onBack = { navigateBack() }, viewModel = launchVm)
                        VibeDestination.PALS -> PalsScreen(
                            onStartChat = { pal ->
                                if (NavigationGuard.tryNavigate()) {
                                    chatVm.newChat()
                                    chatVm.setPal(pal)
                                    backTarget = null
                                    backOpensDrawer = false
                                    destination = VibeDestination.CHAT
                                }
                            },
                            onBack = { navigateBack() },
                            viewModel = palsVm,
                        )
                        VibeDestination.CONNECTORS -> ConnectorsScreen(onBack = { navigateBack() }, viewModel = connectorsVm)
                        VibeDestination.SKILLS -> SkillsScreen(onBack = { navigateBack() }, viewModel = skillsVm)
                        VibeDestination.LOCAL_API -> ApiServerScreen(onBack = { navigateBack() }, viewModel = apiVm)
                        VibeDestination.LOGS -> LogsScreen(
                            onShareText = ::shareText,
                            onBack = { navigateBack() },
                            viewModel = logsVm,
                        )
                        VibeDestination.SYSTEM_MONITOR -> SystemMonitorScreen(
                            onBack = { navigateBack() },
                            viewModel = monitorVm,
                        )
                        VibeDestination.SETTINGS -> SettingsScreen(
                            onNavigateAssistants = { goTo(VibeDestination.PALS) },
                            onStartAssistantChat = { pal ->
                                if (NavigationGuard.tryNavigate()) {
                                    chatVm.newChat()
                                    chatVm.setPal(pal)
                                    backTarget = null
                                    backOpensDrawer = false
                                    destination = VibeDestination.CHAT
                                }
                            },
                            onNavigateConnectors = { goTo(VibeDestination.CONNECTORS) },
                            onNavigateSkills = { goTo(VibeDestination.SKILLS) },
                            onNavigateApi = { goTo(VibeDestination.LOCAL_API) },
                            onNavigateMonitor = { goTo(VibeDestination.SYSTEM_MONITOR) },
                            onNavigateHub = { goTo(VibeDestination.HUB) },
                            onNavigateDownloads = { goTo(VibeDestination.DOWNLOADS) },
                            onNavigateScan = { goTo(VibeDestination.SCAN) },
                            onNavigateLaunch = { goTo(VibeDestination.LAUNCH) },
                            onNavigateGrid = { goTo(VibeDestination.GRID) },
                            onNavigateLogs = { goTo(VibeDestination.LOGS) },
                            onNavigateProjects = { goTo(VibeDestination.PROJECTS) },
                            onNavigateInfo = { goTo(VibeDestination.INFO) },
                            onBack = { navigateBack() },
                            onSubPageOpenChanged = { childBackOpen = it },
                            initialPage = settingsStartPage,
                            onInitialPageConsumed = { settingsStartPage = null },
                            performanceVm = vibeBenchVm,
                            viewModel = settingsVm,
                        )
                        VibeDestination.INFO -> AppInfoScreen(
                            onBack = { navigateBack() },
                        )
                    }
                }
            }
        }
        }
        }

        // Tap or swipe the peeking page to close. Only while the
        // drawer is (partly) open, and only over the peek strip —
        // the drawer itself stays fully interactive.
        if (drawerVisible) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth()
                    // Progress read in the layout phase only;
                    // the box extends past the right edge, so
                    // its on-screen hit area is exactly the peek.
                    .offset {
                        IntOffset(
                            (drawerWidthPx * drawerProgress.value).toInt(), 0,
                        )
                    }
                    .then(drawerDrag)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { setDrawerOpen(false) },
            )
        }

    }
}

/**
 * Global safety banners (native fallback, thermal, memory). This is a
 * separate composable on purpose: it is the only place that reads the
 * memory guard (2 s poll) and thermal governor (5 s poll) states, so
 * those polls restart just this banner column — never the drawer or
 * the screens. Before this, the reads lived in MainScreen's content
 * lambda and every poll re-ran the whole content scope.
 */
@Composable
private fun SafetyBanners(container: AppContainer) {
    val memory by container.memoryGuard.state.collectAsStateWithLifecycle()
    val thermal by container.thermalGovernor.state.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!container.repository.nativeAvailable) {
            ErrorBanner(
                stringResource(R.string.banner_native_missing_title) + "\n" +
                    stringResource(
                        R.string.banner_native_missing_detail,
                        container.repository.nativeLoadError ?: "?",
                    ),
            )
        }
        if (thermal.hot) {
            WarningBanner(
                stringResource(R.string.banner_thermal_throttle, thermalDescription(thermal, container.prefs.temperatureUnit)),
            )
        }
        if (memory.lowMemory) {
            WarningBanner(stringResource(R.string.banner_low_memory))
        }
    }
}

/**
 * Drawer (Kimi copy, lightened 2026-12-12 — user, third time:
 * "everything is still thick", plus "margin is very important;
 * everything is overlapping, or too close, or too far"): top is
 * ONE row — the Temporary chat disc on the LEFT, the same height
 * as the New chat capsule beside it (his correction; no account,
 * no logo, no name) — the live status stats directly below, then
 * four menu items — Models, Skills, Connectors, Benchmark — the Workspace
 * section (collapsible, chevron after the label) and the Chat
 * history section. Bottom (pinned, not scrolling): the local
 * profile card (photo, name, gear for Settings) covering the
 * search pill; tapping the card slides it down and reveals the
 * pill underneath. There is no website account or live user
 * stats yet, so the card reads the on-device profile only and
 * says so; nothing is invented.
 *
 * Measured from his Kimi drawer reference
 * (1000058171_4_hply.png, 920 px = 411 dp, 2.236 px/dp): sheet
 * #F5F5F5 at 85% width (edge x~783 px), no scrim; row pitch
 * 106 px = 47 dp; icon glyph x57–94 px (left 25.5 dp, glyph
 * ~16 dp — a 19 dp icon box, whose glyph fills 20/24); label
 * x118 px = 53 dp (24 padding + 19 icon + 10 gap); label cap
 * height 33 px with a 4 px stem — a ~20 sp em at a stem/em ratio
 * between Poppins Light and Regular, and Poppins is far wider
 * than Kimi's face (matching cap height would make labels ~40%
 * too wide), so labels were Poppins Light 16 sp; the 2026-12-12
 * size round ("too big, and thick", third time) took them to
 * Light 14.5 sp on a 44 dp pitch, headers to Light 13.5 sp. core grey ~#505050 read
 * through 2 px stems; ours #6E6E6E (4.68:1 on the sheet — the
 * old #767676 measured only 4.17:1 there). Search pill/discs
 * ~103–105 px = 46–47 dp tall, 16 dp from the edge, 8 dp apart.
 *
 * ONE spacing system (his margin note): 44 dp row pitch
 * everywhere (47 before the size round); a section break adds
 * 14 dp (58 dp centre-to-centre; breathing-space step
 * 2026-12-12, was 10/54); 24 dp side padding; 10 dp
 * icon-to-label; 46 dp top row / search pill / discs; stats
 * block 24 dp below the top row and 32 dp above the first menu
 * row (was 20/28, before that 12; user asked for more air
 * between the stats and Models, then app-wide breathing space,
 * 2026-12-12), ring/icon/label each
 * in its own space (see StatusCell). Content is ours only — no
 * Upgrade Plan, no invented Kimi rows, no bell.
 * Everything else that used to live here now lives in Settings
 * (destinations); the full Projects screen is still reachable from
 * there.
 *
 * The live strip reads the shared System Monitor state (5 s poll,
 * one sampler for the whole app), so opening the drawer
 * adds no second sampler. The project and chat reads live here too,
 * so their changes recompose only the drawer subtree.
 *
 * Search lives in two places that are one thing: the plain
 * Search row above Models and the pill under the profile card.
 * Either expands the Chat history section and focuses the pill
 * (the query itself lives in MainScreen and is shared).
 */
@Composable
private fun DrawerContent(
    visible: Boolean,
    monitorVm: SystemMonitorViewModel,
    destination: VibeDestination,
    chatVm: ChatViewModel,
    projectsVm: ProjectsViewModel,
    chatSearchQuery: String,
    onChatSearchQueryChange: (String) -> Unit,
    onNavigate: (VibeDestination) -> Unit,
    onNewChat: () -> Unit,
    onNewTemporaryChat: () -> Unit,
    onOpenSession: (String) -> Unit,
    onRenameSession: (String, String) -> Unit,
    onArchiveSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onPinSession: (String, Boolean) -> Unit,
    onExportSession: (String) -> Unit,
    onToggleSelectionMode: () -> Unit,
    onToggleSelectSession: (String) -> Unit,
    onSelectAllSessions: () -> Unit,
    onDeleteSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onOpenProject: (String) -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateProfile: () -> Unit,
) {
    // The Hub destination is labelled "Models" here (the Hub screen
    // itself keeps its name); the rest use their tab labels.
    val drawerItems = listOf(
        VibeDestination.HUB to R.string.drawer_models,
        VibeDestination.SKILLS to R.string.tab_skills,
        VibeDestination.CONNECTORS to R.string.tab_connectors,
        // Benchmark also lives in Settings; the user asked for it
        // here too, under Connectors (2026-12-15).
        VibeDestination.VIBEBENCH to R.string.settings_section_benchmark,
    )
    // Section collapse state, COLLAPSED by default, survives rotation.
    // Both sections open only on tap — no chevron is drawn on either
    // row (removed 2026-12-11 at the user's request); the rows stay
    // tappable to expand/collapse.
    var projectsExpanded by rememberSaveable { mutableStateOf(false) }
    var chatHistoryExpanded by rememberSaveable { mutableStateOf(false) }
    // One reversible animation per section. The old entrance-window
    // flags were set from an effect AFTER the rows had already
    // composed plainly, so the cascade sometimes never ran and the
    // rows simply appeared; closing removed them with no animation
    // at all. Now the section stays composed while its progress
    // runs back to zero, so closing is the opening cascade in
    // exact reverse (see DrawerSectionAnimation).
    val reducedMotion = rememberReducedMotion()
    val projectsAnimation = rememberDrawerSectionAnimation(projectsExpanded, reducedMotion)
    val chatAnimation = rememberDrawerSectionAnimation(chatHistoryExpanded, reducedMotion)
    var showCreateProject by remember { mutableStateOf(false) }
    var renameTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    // Delete-chat confirm (micro-interactions round): the long-press
    // menu's Delete opens this dialog instead of deleting at once;
    // confirming is hold-to-confirm, with the semantics-click path
    // for TalkBack/switch users (see HoldToConfirmButton).
    var deleteTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteSelectedPending by rememberSaveable { mutableStateOf(false) }
    var renameText by rememberSaveable { mutableStateOf("") }
    // Only the slices the drawer actually renders, distinct-filtered:
    // collecting the whole chat state recomposed the (closed,
    // under-the-page) drawer on every streaming token, and the
    // whole monitor state on every 5 s poll. The status strip
    // collects the monitor itself, inside its own lazy item.
    val sessions by remember(chatVm) {
        chatVm.state.map { it.sessions }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = chatVm.state.value.sessions)
    // The chat whose reply is generating right now, wherever
    // the user has navigated since sending, for the history
    // dot's slow blink (user, 2026-12-21). Distinct-filtered
    // like the slices above, so streaming tokens do not
    // recompose the drawer — only start/stop does. Queued
    // chats blink the same way.
    val generatingSessionIds by remember(chatVm) {
        chatVm.state.map { it.generatingSessionIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = chatVm.state.value.generatingSessionIds,
    )
    val currentSessionId by remember(chatVm) {
        chatVm.state.map { it.currentSessionId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = chatVm.state.value.currentSessionId,
    )
    // Unread replies (user, 2026-12-23): a chat gets the right-
    // side solid dot only when a reply actually landed while
    // the user was not viewing that chat (drawer open, another
    // chat, or app in background). Opening the chat clears it.
    // Generating/queued chats show the same dot slow-fading
    // instead. The landed counter is the trigger — never the
    // generating id going null, which also happens on Stop and
    // used to leave a solid dot on a chat with no reply in it
    // (user, 2026-12-25).
    var unreadSessionIds by rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    val vmUnreadSessionIds by remember(chatVm) {
        chatVm.state.map { it.unreadSessionIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = chatVm.state.value.unreadSessionIds,
    )
    val resumed = rememberLifecycleResumed()
    val landed by remember(chatVm) {
        chatVm.state.map { it.landedCount to it.lastLandedSessionId }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = chatVm.state.value.landedCount to
            chatVm.state.value.lastLandedSessionId,
    )
    val initialLandedCount = remember { landed.first }
    LaunchedEffect(landed) {
        val (count, id) = landed
        if (count > initialLandedCount && id != null) {
            val viewing = resumed && !visible && currentSessionId == id
            if (!viewing) {
                unreadSessionIds = (unreadSessionIds + id).distinct()
            }
        }
    }
    val selectionMode by remember(chatVm) {
        chatVm.state.map { it.selectionMode }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = chatVm.state.value.selectionMode)
    val selectedSessionIds by remember(chatVm) {
        chatVm.state.map { it.selectedSessionIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = chatVm.state.value.selectedSessionIds,
    )
    val projects by remember(projectsVm) {
        projectsVm.state.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = projectsVm.state.value.projects)
    val drawerListState = rememberLazyListState()

    val filtered = remember(sessions, chatSearchQuery) {
        if (chatSearchQuery.isBlank()) {
            sessions
        } else {
            sessions.filter { it.title.contains(chatSearchQuery, ignoreCase = true) }
        }
    }
    // Pinned first, then by last message, newest on top — the flat
    // list the Chat history section renders (see sortedChatSessions).
    val sorted = remember(filtered) { sortedChatSessions(filtered) }
    val pinnedSessions = remember(sorted) { sorted.filter { it.pinned } }
    val unpinnedSessions = remember(sorted) { sorted.filter { !it.pinned } }

    // Index of the Chat history header in the drawer LazyColumn, so
    // the bottom search field can scroll the list into view when it
    // takes focus. Counted from the top: top row (1) + status
    // strip (1) + menu rows (6: Search, Models, Skills,
    // Connectors, Benchmark, Workspace) + the Workspace section — New workspace
    // row (1) + project rows, or the empty line (1) — when expanded.
    val chatHeaderIndex = remember(projectsAnimation.rendered, projects.size) {
        var index = 1 + 1 + 6
        if (projectsAnimation.rendered) {
            index += 1 + if (projects.isEmpty()) 1 else projects.size
        }
        index
    }

    // Expanding a section whose header sits near the bottom of
    // the drawer would play the whole cascade below the fold;
    // the rows then look like they suddenly appear when the
    // user scrolls. If the header is not fully visible, scroll
    // it up first so the cascade is seen. Workspace header is
    // item 7 (top row, status strip, Search + four menu rows); Chat
    // history uses chatHeaderIndex above.
    LaunchedEffect(projectsExpanded) {
        if (!projectsExpanded) return@LaunchedEffect
        val info = drawerListState.layoutInfo
        val header = info.visibleItemsInfo.firstOrNull { it.index == 7 }
        if (header == null ||
            header.offset + header.size > info.viewportEndOffset
        ) {
            drawerListState.animateScrollToItem(7)
        }
    }
    LaunchedEffect(chatHistoryExpanded) {
        if (!chatHistoryExpanded) return@LaunchedEffect
        val info = drawerListState.layoutInfo
        val header = info.visibleItemsInfo
            .firstOrNull { it.index == chatHeaderIndex }
        if (header == null ||
            header.offset + header.size > info.viewportEndOffset
        ) {
            drawerListState.animateScrollToItem(chatHeaderIndex)
        }
    }

    // Focusing the bottom search field expands the Chat history
    // section and scrolls its header into view, so the filtered
    // results are visible above the keyboard while typing. The
    // scroll waits for the expansion to land — the effect runs
    // after the recomposition that adds the list.
    var searchScrollPending by remember { mutableStateOf(false) }
    LaunchedEffect(searchScrollPending, chatHistoryExpanded) {
        if (!searchScrollPending || !chatHistoryExpanded) return@LaunchedEffect
        drawerListState.scrollToItem(chatHeaderIndex)
        searchScrollPending = false
    }

    // Bottom profile card + the search pill underneath it (user,
    // 2026-12-21): the card is the local profile only; no
    // website login or live stats exist yet, so no numbers are
    // shown or invented. Reloaded each time the drawer opens so
    // edits in Settings -> My Profile show here. Only the
    // Search row slides it down to reveal the search pill.
    val context = LocalContext.current
    val container = remember {
        (context.applicationContext as VibeLocalApp).container
    }
    var profile by remember {
        mutableStateOf(container.profile.cached())
    }
    // Chukar Profile stats (Mentor contract): cached value at
    // once, one GET per drawer open, never polled. Signed out
    // the client sends nothing and this stays null, so the
    // card keeps its local line with no invented numbers.
    var profileStats by remember {
        mutableStateOf<ProfileStats?>(ChukarProfileStats.cached(context))
    }
    var searchRevealed by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(visible) {
        if (visible) {
            profile = container.profile.load()
            profileStats = withContext(Dispatchers.IO) {
                ChukarProfileStats.refresh(context)
            }
        } else {
            searchRevealed = false
            focusManager.clearFocus()
            onChatSearchQueryChange("")
        }
    }
    // Only the Search row toggles search (user, 2026-12-23).
    // Revealing does not focus the capsule: the keyboard comes
    // only when the user taps the capsule itself. Tapping
    // Search again slides the profile card back and restores
    // the unfiltered list.
    val toggleSearch = {
        if (searchRevealed) {
            searchRevealed = false
            focusManager.clearFocus()
            onChatSearchQueryChange("")
        } else {
            searchRevealed = true
            chatHistoryExpanded = true
            searchScrollPending = true
        }
    }

    // Stable lambdas: fresh inline ones made every thread row
    // unskippable, so any drawer recomposition redid every row.
    val onRequestRename = remember {
        { target: ChatSessionMeta ->
            renameTargetId = target.id
            renameText = target.title
        }
    }
    val onRequestDelete = remember {
        { id: String -> deleteTargetId = id }
    }

    // One thread row, shared by the pinned and unpinned lists.
    val threadRow: @Composable (ChatSessionMeta) -> Unit = { session ->
        ChatHistoryThreadRow(
            session = session,
            generating = session.id in generatingSessionIds,
            unread = session.id in unreadSessionIds ||
                session.id in vmUnreadSessionIds,
            selectionMode = selectionMode,
            selected = session.id in selectedSessionIds,
            onOpenSession = { id ->
                unreadSessionIds = unreadSessionIds - id
                onOpenSession(id)
            },
            onToggleSelectSession = onToggleSelectSession,
            onPinSession = onPinSession,
            onRequestRename = onRequestRename,
            onArchiveSession = onArchiveSession,
            onExportSession = onExportSession,
            onToggleSelectionMode = onToggleSelectionMode,
            onDeleteSession = onRequestDelete,
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .topScrollFade(drawerListState, background = sidebarBackground())
                // Same fade at the bottom (user, 2026-12-18):
                // rows were hard-cut above the Search pill
                // while more waited below.
                .bottomScrollFade(drawerListState, background = sidebarBackground())
                // 24 dp side padding, measured from the Kimi drawer
                // reference: icon glyphs start x~57 px, labels
                // x~118 px on a 920 px (411 dp) shot = 25.5/53 dp —
                // reproduced by 24 + 19 dp icon (glyph inset ~1.6)
                // + 10 dp gap.
                .padding(horizontal = 24.dp),
            state = drawerListState,
        ) {
            // Top of the drawer (user, 2026-12-12): ONE row — a
            // Temporary chat DISC on the left, the same height as
            // the New chat CAPSULE beside it filling the rest of
            // the width ("New chat is a capsule, and a circle the
            // same size next to it on the left with this symbol").
            // Not two stacked full-width pills (the slabs he called
            // thick). No logo, no name, no profile; stats directly
            // below. Capsule colour (flagged choice, unchanged):
            // theme-following primary — silver-grey #67707A with
            // white text under the default SILVER theme (5.03:1),
            // light silver with dark text in dark.
            item(key = "top_row") {
                // 12 dp below the sheet's status-bar inset, the
                // same clearance as the chat top bar (user,
                // 2026-12-13: top buttons up a bit; was 24 dp).
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DrawerTopDisc(
                        iconRes = R.drawable.ic_keyline_message_circle,
                        contentDescription = stringResource(R.string.drawer_temporary_chat),
                        onClick = onNewTemporaryChat,
                    )
                    Spacer(Modifier.width(10.dp))
                    DrawerTopCapsule(
                        iconRes = R.drawable.ic_keyline_message_square_plus,
                        label = stringResource(R.string.drawer_new_chat),
                        active = visible,
                        onClick = onNewChat,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item(key = "status_strip") {
                // The stats directly below the top row, no divider
                // (Kimi's drawer has no rules between rows): 24 dp
                // of air above the rings and 32 dp below the labels
                // before the first menu row (breathing-space step
                // 2026-12-12; was 20/28, originally 12 below).
                val monitorState by monitorVm.state
                    .collectAsStateWithLifecycle()
                LiveStatusStrip(
                    state = monitorState,
                    modifier = Modifier.padding(top = 24.dp, bottom = 32.dp),
                )
            }
            // Search as a plain text row above Models, like the
            // menu rows below it (user, 2026-12-21): it reveals
            // the search pill under the bottom profile card and
            // focuses it.
            item(key = "search_row") {
                DrawerPlainRow(
                    iconRes = R.drawable.ic_keyline_search,
                    label = stringResource(R.string.drawer_search),
                    selected = searchRevealed,
                    onClick = toggleSearch,
                )
            }
            // Kimi-style plain rows: icon + label, no card, no
            // selected pill. The current destination reads via the
            // accent tint + Regular weight instead of a background.
            items(drawerItems, key = { it.first.name }, contentType = { "drawer_menu" }) { (dest, labelRes) ->
                val selected = destination == dest
                DrawerPlainRow(
                    iconRes = dest.iconRes,
                    label = stringResource(labelRes),
                    selected = selected,
                    onClick = { onNavigate(dest) },
                )
            }
            // Workspace section header: plain text, no chevron
            // (user, 2026-12-14), and the New workspace row below
            // it when open. Tapping expands or collapses.
            // Collapsed by default.
            item(key = "projects_row") {
                // Section header: 13.5 sp, one weight step bolder
                // than the Light rows below it (user, 2026-12-14)
                // so it does not read as another chat title.
                // Spacing system: 44 dp row
                // pitch + a 14 dp section break = 58 dp centre to
                // centre (breathing-space step, was 10/54).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = VibeSpacing.sectionBreak)
                        .height(44.dp)
                        .clickable(interactionSource = null, indication = null) { projectsExpanded = !projectsExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.drawer_workspace),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = sectionHeaderColor(projectsExpanded),
                        // Section headers stay left in every
                        // language: RTL text, unmirrored UI
                        // (user, 2026-12-26).
                        textAlign = TextAlign.Left,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (projectsAnimation.rendered) {
                item(key = "new_project") {
                    SectionEntrance(0, projectsAnimation) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clickable(interactionSource = null, indication = null) { showCreateProject = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_folder_plus),
                            contentDescription = null,
                            tint = sidebarForeground(),
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.drawer_new_workspace),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Light,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    }
                }
                if (projects.isEmpty()) {
                    item(key = "projects_empty") {
                        SectionEntrance(1, projectsAnimation) {
                        Text(
                            text = stringResource(R.string.projects_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = kimiDrawerMutedTextColor(),
                            modifier = Modifier.fillMaxWidth()
                                .padding(top = 8.dp, bottom = 8.dp),
                        )
                        }
                    }
                } else {
                    itemsIndexed(projects, key = { _, it -> it.id }, contentType = { _, _ -> "drawer_project" }) { index, project ->
                        SectionEntrance(index + 1, projectsAnimation) {
                            ProjectRow(
                                project = project,
                                onOpen = { onOpenProject(project.id) },
                            )
                        }
                    }
                }
            }
            // Chat history, Kimi style: a plain grey section header
            // in normal case (not caps), tapping collapses the list.
            // Then a plain list — pinned first, then by last message,
            // newest on top, no date buckets. One search entry
            // point: the bottom field. Long-press a row for pin,
            // rename, duplicate, export, select and delete. The
            // Select / Export all / Import row is gone: multi-select
            // now starts from long-press, and export-all and import
            // have no entry point until he asks for one.
            item(key = "chat_history_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = VibeSpacing.sectionBreak)
                        .height(44.dp)
                        .clickable(interactionSource = null, indication = null) { chatHistoryExpanded = !chatHistoryExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.drawer_chat_history),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = sectionHeaderColor(chatHistoryExpanded),
                        textAlign = TextAlign.Left,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (chatAnimation.rendered) {
                if (selectionMode) {
                    item(key = "chat_selection_actions") {
                        SectionEntrance(0, chatAnimation) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = onSelectAllSessions) {
                                Text(stringResource(R.string.drawer_select_all))
                            }
                            TextButton(
                                onClick = { deleteSelectedPending = true },
                                enabled = selectedSessionIds.isNotEmpty(),
                            ) { Text(stringResource(R.string.drawer_delete_selected)) }
                            TextButton(
                                onClick = onExportSelected,
                                enabled = selectedSessionIds.isNotEmpty(),
                            ) { Text(stringResource(R.string.drawer_export_selected)) }
                        }
                        }
                    }
                }
                if (sessions.isEmpty()) {
                    item(key = "chats_empty") {
                        SectionEntrance(0, chatAnimation) {
                        Text(
                            text = stringResource(R.string.chats_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = kimiDrawerMutedTextColor(),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp),
                        )
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "chats_no_match") {
                        SectionEntrance(0, chatAnimation) {
                        Text(
                            text = stringResource(R.string.chats_no_match, chatSearchQuery),
                            style = MaterialTheme.typography.bodyMedium,
                            color = kimiDrawerMutedTextColor(),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp),
                        )
                        }
                    }
                } else {
                    // Plain list, no date buckets. Pinned chats keep
                    // their own header — pin mark + label at reading
                    // strength, not the old faint tiny caps (user,
                    // 2026-12-28: pinned rows read like the rest);
                    // each pinned row also carries the pin mark, and
                    // the rest follow with no header at all.
                    if (pinnedSessions.isNotEmpty()) {
                        item(key = "chat_group_pinned") {
                            SectionEntrance(0, chatAnimation) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_keyline_pin),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.drawer_group_pinned),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Normal,
                                    ),
                                    color = sidebarForeground(),
                                    textAlign = TextAlign.Left,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            }
                        }
                        itemsIndexed(pinnedSessions, key = { _, it -> it.id }, contentType = { _, _ -> "drawer_chat" }) { index, session ->
                            SectionEntrance(index, chatAnimation) { threadRow(session) }
                        }
                    }
                    itemsIndexed(unpinnedSessions, key = { _, it -> it.id }, contentType = { _, _ -> "drawer_chat" }) { index, session ->
                        SectionEntrance(index + pinnedSessions.size, chatAnimation) { threadRow(session) }
                    }
                    item(key = "chat_history_bottom") { SectionEntrance(8, chatAnimation) { Spacer(Modifier.height(16.dp)) } }
                }
            }
        }
        // Bottom, pinned (user, 2026-12-21): the local profile
        // card in place of the old search pill, like his
        // reference (rounded-square photo, name, muted line
        // under it, gear at the right edge). The search pill
        // lives underneath the card: the Search row slides it
        // down and the pill is revealed above it; tapping
        // Search again slides it back up. The gear is
        // Settings, replacing the old bottom disc. No website
        // account or live stats exist yet, so the muted line
        // says the profile is local instead of inventing a role
        // or numbers.
        val cardSlide by animateDpAsState(
            targetValue = if (searchRevealed) 56.dp else 0.dp,
            animationSpec = tween(
                durationMillis = if (reducedMotion) 0 else 280,
                easing = FastOutSlowInEasing,
            ),
            label = "drawerProfileCardSlide",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 12.dp)
                .height(68.dp + cardSlide),
        ) {
            // The search pill, under the card. Typing filters
            // the Chat history list; taking focus expands the
            // section and scrolls its header into view, so the
            // filtered results are visible while typing.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    // Covered by the card: out of the semantics
                    // tree too, not just out of sight.
                    .then(
                        if (searchRevealed) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics { }
                        },
                    )
                    .then(kimiSoftShadow(RoundedCornerShape(24.dp), 10.dp, strength = 0.7f)),
                shape = RoundedCornerShape(24.dp),
                color = kimiDrawerBottomSurfaceColor(),
                border = BorderStroke(0.5.dp, hairlineColor()),
                shadowElevation = 0.dp,
            ) {
                BasicTextField(
                    value = chatSearchQuery,
                    onValueChange = onChatSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocus)
                        .onFocusChanged { focus ->
                            if (focus.isFocused) {
                                chatHistoryExpanded = true
                                searchScrollPending = true
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_search),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            Box(Modifier.weight(1f)) {
                                if (chatSearchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.drawer_search_chats),
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 13.5.sp,
                                        ),
                                        color = kimiMutedTextColor(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        // Full width: Persian hint
                                        // right-aligns where typed
                                        // Persian lands.
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                innerTextField()
                            }
                            if (chatSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onChatSearchQueryChange("") },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_keyline_x),
                                        contentDescription = stringResource(R.string.common_clear),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            }
            // The profile card, covering the pill until the
            // Search row reveals it.
            val profileName = profile?.displayName.orEmpty()
            Surface(
                // Tapping the profile card opens My Profile
                // directly (user, 2026-12-24) and must not
                // reveal search (2026-12-23); only the Search
                // row above Models toggles that. The gear
                // opens plain Settings.
                onClick = onNavigateProfile,
                shape = RoundedCornerShape(20.dp),
                color = kimiDrawerBottomSurfaceColor(),
                border = BorderStroke(0.5.dp, hairlineColor()),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .offset { IntOffset(0, cardSlide.roundToPx()) }
                    .then(kimiSoftShadow(RoundedCornerShape(20.dp), 10.dp, strength = 0.7f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(
                        photoPath = container.profile.photoPath(),
                        displayName = profileName,
                        size = 44.dp,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = profileName.ifBlank {
                                stringResource(R.string.settings_my_profile)
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = profileStats?.let { stats ->
                                val visibility = stringResource(
                                    if (stats.isPublic) {
                                        R.string.drawer_profile_public
                                    } else {
                                        R.string.drawer_profile_private
                                    },
                                )
                                if (stats.publishedCount != null) {
                                    stringResource(
                                        R.string.drawer_profile_stats,
                                        stats.hardwareCount,
                                        stats.publishedCount,
                                        visibility,
                                    )
                                } else {
                                    stringResource(
                                        R.string.drawer_profile_stats_no_published,
                                        stats.hardwareCount,
                                        visibility,
                                    )
                                }
                            } ?: stringResource(
                                if (profileName.isBlank()) {
                                    R.string.settings_my_profile_sub
                                } else {
                                    R.string.drawer_profile_local
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = kimiDrawerMutedTextColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onNavigateSettings,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_settings),
                            contentDescription = stringResource(R.string.tab_settings),
                            tint = kimiDrawerMutedTextColor(),
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }
        }
    }

    if (showCreateProject) {
        ProjectEditorDialog(
            initialName = "",
            initialDescription = "",
            titleRes = R.string.projects_create_title,
            onSave = { name, description ->
                projectsVm.createProject(name, description)
                showCreateProject = false
            },
            onDismiss = { showCreateProject = false },
        )
    }

    val renameSession = renameTargetId?.let { id ->
        sessions.firstOrNull { it.id == id }
    }
    renameSession?.let { session ->
        AlertDialog(
            onDismissRequest = { renameTargetId = null },
            title = { Text(stringResource(R.string.chat_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameSession(session.id, renameText)
                    renameTargetId = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (deleteTargetId != null) {
        AlertDialog(
            onDismissRequest = { deleteTargetId = null },
            title = { Text(stringResource(R.string.chat_delete_title)) },
            text = { Text(stringResource(R.string.chat_delete_body)) },
            confirmButton = {
                HoldToConfirmButton(
                    label = stringResource(R.string.hold_to_delete),
                    onConfirm = {
                        deleteTargetId?.let(onDeleteSession)
                        deleteTargetId = null
                    },
                    modifier = Modifier.width(168.dp),
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
    if (deleteSelectedPending) {
        AlertDialog(
            onDismissRequest = { deleteSelectedPending = false },
            title = { Text(stringResource(R.string.chat_delete_selected_title)) },
            text = { Text(stringResource(R.string.chat_delete_selected_body)) },
            confirmButton = {
                HoldToConfirmButton(
                    label = stringResource(R.string.hold_to_delete),
                    onConfirm = {
                        onDeleteSelected()
                        deleteSelectedPending = false
                    },
                    modifier = Modifier.width(168.dp),
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteSelectedPending = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/**
 * Live status strip: CPU, RAM, battery, temperature — plus NPU when
 * the phone has one. Each cell is a circular ring (the user's
 * reference image): a neutral track with the theme-coloured fill
 * arc starting at the top and sweeping clockwise, a big bold bare
 * number in the middle, the icon below the ring and a tiny
 * label under it. No "%" or unit signs on the numbers — the user
 * reads them as percents, and temperature as Celsius by default.
 *
 * Values come from the shared System Monitor state and refresh every
 * 5 s while the app runs, so the strip is live the moment the drawer
 * opens. RAM refreshes on the same poll: it reads fresh
 * ActivityManager numbers every sample, nothing is cached — a model
 * load barely moves it because GGUF weights are mmap'd file pages,
 * which the kernel counts as reclaimable (available) memory, not
 * used memory; anonymous allocations (KV cache during generation)
 * are what move the number.
 *
 * Cells with nothing to show are omitted, never shown as n/a, so
 * the remaining cells share the width:
 * - CPU: Vibe Chat's OWN cpu (app process + llama-server child),
 *   labelled "App CPU". System-wide CPU has no honest API: /proc/stat
 *   is SELinux-denied to apps since Android 8. The cell is hidden
 *   while the reading is unavailable.
 * - NPU: shown only when the probe found one. It has no percentage:
 *   the brain icon sits in the middle of the ring and the ring stays
 *   an empty track. The probe is one file-existence check re-run on
 *   every app start — cheap enough that caching the answer would only
 *   add a way to be wrong forever. The System Monitor screen keeps
 *   its NPU row with "Not detected".
 *
 * Ring scales: CPU / RAM / battery are 0–100 %; temperature maps
 * 15 °C to the user's ring ceiling (default 45 °C, Settings →
 * Customization; display scale only) to 0–1 (the source
 * is the battery temperature sensor, EXTRA_TEMPERATURE — the SoC
 * die temperature has no public API). The arc is the reference's dark
 * monochrome (#2D2D2D light / #D2D2D2 dark), NOT the theme accent —
 * the user rejected the purple accent arc; the track stays neutral
 * grey. Temperature shows in the unit from Settings →
 * Interface (Celsius by default); the ring fraction always uses
 * the Celsius value.
 *
 * Spacing: equal cells, each weight(1f) with centred content, so
 * the gaps between cells are identical. The ring diameter adapts to
 * the cell count (see [LiveStatusStrip]): ~40 dp with four cells,
 * ~32 dp with five (NPU present) — same proportions, scaled down.
 * Layout (2026-12-12, user: icon and counter overlapping): ring +
 * number, then the icon fully BELOW the ring, then the label —
 * each in its own space with clear gaps, no straddle.
 */
@Composable
private fun LiveStatusStrip(state: MonitorUiState, modifier: Modifier = Modifier) {
    // How many cells are showing: CPU only when a reading exists, NPU
    // only when one is detected — normally 4, 5 with an NPU.
    // CPU cell always present (user, 2026-12-13): before the
    // first delta lands it shows its icon in the ring, never a
    // missing cell or a fake 0.
    val cellCount = 4 + (if (state.npuLabel != null) 1 else 0)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // The ring diameter adapts to the cell count, so five cells fit
        // in the same strip width by getting proportionally smaller.
        // The drawer content is 284 dp wide (332 dp sheet minus the
        // LazyColumn's 24 dp horizontal padding). Lightened again
        // 2026-12-12 (user: everything still thick; the icon and
        // the counter had gone into each other): D is now ~57% of
        // the cell width — four cells D ~40 dp with ~31 dp of even
        // space between circles (was ~48 dp / ~23 dp), five cells
        // (NPU) D ~32 dp with ~24 dp gaps. The icon no longer
        // straddles the ring (see StatusCell), so nothing crowds
        // the number at this size.
        val ringDiameter = maxWidth / cellCount / 1.75f
        Row(modifier = Modifier.fillMaxWidth()) {
            StatusCell(
                iconRes = R.drawable.ic_keyline_cpu,
                label = stringResource(R.string.strip_cpu_app),
                value = state.cpuPercent?.let { "%.0f".format(java.util.Locale.US, it) },
                fraction = (state.cpuPercent ?: 0.0) / 100.0,
                ringDiameter = ringDiameter,
                modifier = Modifier.weight(1f),
            )
            StatusCell(
                iconRes = R.drawable.ic_keyline_circuit_board,
                label = stringResource(R.string.strip_ram),
                value = "%.0f".format(java.util.Locale.US, state.ramPercent),
                fraction = state.ramPercent / 100.0,
                ringDiameter = ringDiameter,
                modifier = Modifier.weight(1f),
            )
            StatusCell(
                iconRes = batteryIconRes(state.batteryPercent, state.batteryCharging),
                label = stringResource(R.string.strip_battery),
                value = state.batteryPercent?.toString(),
                fraction = (state.batteryPercent ?: 0) / 100.0,
                ringDiameter = ringDiameter,
                modifier = Modifier.weight(1f),
            )
            StatusCell(
                iconRes = R.drawable.ic_keyline_thermometer,
                label = stringResource(R.string.strip_temp),
                value = state.batteryTempCelsius?.let {
                    "%.0f".format(java.util.Locale.US, state.temperatureUnit.convert(it))
                },
                fraction = ((state.batteryTempCelsius ?: 15.0) - 15.0) /
                    (state.tempRingCeilingCelsius - 15.0).coerceAtLeast(1.0),
                ringDiameter = ringDiameter,
                modifier = Modifier.weight(1f),
            )
            if (state.npuLabel != null) {
                StatusCell(
                    iconRes = R.drawable.ic_keyline_brain,
                    label = stringResource(R.string.strip_npu),
                    value = null,
                    fraction = 0.0,
                    ringDiameter = ringDiameter,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * The drawer-top Temporary chat disc (user, 2026-12-12): a white
 * hairline circle on the LEFT of the top row, the same 46 dp
 * height as the New chat capsule beside it, carrying only the
 * message-circle symbol. Icon 21 dp — Kimi's disc glyphs measure
 * ~40 px = 18 dp, a ~21 dp icon box.
 */
@Composable
private fun DrawerTopDisc(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    color: Color? = null,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = color ?: kimiDrawerSurfaceColor(),
        border = BorderStroke(0.5.dp, hairlineColor()),
        shadowElevation = 0.dp,
        modifier = modifier
            .size(size)
            .then(kimiSoftShadow(CircleShape, 8.dp, strength = 0.7f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

/**
 * The drawer-top New chat capsule (user, 2026-12-12): fills the
 * rest of the top row beside the Temporary chat disc, 46 dp tall.
 * Soft theme gradient (user, 2026-12-13): a pale sheen at the top
 * deepening into the accent's ring shade with a glow rising from
 * the bottom centre, over the bubble-pastel base so the on-bubble
 * text keeps its contrast. Inside, a few small circles rise like
 * the empty-home chat background — deliberately light: ten dots,
 * a ~15 fps clock read only in the draw phase, paused while the
 * drawer is closed or the app is backgrounded, static under
 * reduced motion. Label Light 14.5 sp, icon 19 dp, centred.
 */
@Composable
private fun DrawerTopCapsule(
    iconRes: Int,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bubble = MaterialTheme.colorScheme.primaryContainer
    val onBubble = MaterialTheme.colorScheme.onPrimaryContainer
    val ring = LocalVibeAccent.current.ring
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }
    val running = active && !reduced && resumed
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var startMs = -1L
        var lastMs = -1L
        val base = timeState.floatValue
        while (true) {
            withFrameMillis { frameMs ->
                if (startMs < 0L) startMs = frameMs
                // ~15 fps is plenty for dots this slow and small;
                // full-refresh redraws would be pure CPU waste.
                if (lastMs >= 0L && frameMs - lastMs < 66L) return@withFrameMillis
                lastMs = frameMs
                timeState.floatValue = base + (frameMs - startMs) / 1000f
            }
        }
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(23.dp),
        color = bubble,
        shadowElevation = 0.dp,
        modifier = modifier.height(46.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(23.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Pale top sheen into the ring shade at the foot.
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.38f),
                        0.55f to Color.White.copy(alpha = 0f),
                        1f to ring.copy(alpha = 0.45f),
                    ),
                )
                // Glow rising from the bottom centre.
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ring.copy(alpha = 0.55f),
                            ring.copy(alpha = 0f),
                        ),
                        center = Offset(size.width / 2f, size.height),
                        radius = size.width * 0.65f,
                    ),
                )
                // Ten rising circles, seeded like the home field:
                // x fraction, rise period (s), phase, radius dp.
                val t = if (reduced) 0f else timeState.floatValue
                NEW_CHAT_DOTS.forEach { dot ->
                    val rise = (dot.phase + t / dot.periodSeconds) % 1f
                    val y = size.height * (1f - rise)
                    val x = size.width * dot.xFraction +
                        kotlin.math.sin(t * 0.5f + dot.phase * 6.28f) * 2.dp.toPx()
                    val edgeFade = (rise * 5f).coerceAtMost(1f) *
                        ((1f - rise) * 5f).coerceAtMost(1f)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.5f * edgeFade),
                        radius = dot.radiusDp.dp.toPx(),
                        center = Offset(x, y),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = onBubble,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = onBubble,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private data class NewChatDot(
    val xFraction: Float,
    val periodSeconds: Float,
    val phase: Float,
    val radiusDp: Float,
)

private val NEW_CHAT_DOTS = listOf(
    NewChatDot(0.08f, 7.5f, 0.15f, 1.4f),
    NewChatDot(0.18f, 9.0f, 0.65f, 1.0f),
    NewChatDot(0.30f, 8.0f, 0.40f, 1.8f),
    NewChatDot(0.42f, 10.0f, 0.85f, 1.1f),
    NewChatDot(0.52f, 7.0f, 0.25f, 1.5f),
    NewChatDot(0.62f, 9.5f, 0.55f, 1.0f),
    NewChatDot(0.72f, 8.5f, 0.05f, 1.7f),
    NewChatDot(0.82f, 7.8f, 0.75f, 1.2f),
    NewChatDot(0.90f, 10.5f, 0.35f, 1.4f),
    NewChatDot(0.96f, 8.8f, 0.95f, 1.0f),
)

/**
 * One Kimi-style drawer row: a plain icon + label, no card, no
 * selected pill. Measured from the Kimi drawer reference: 44 dp pitch (47 before the size round),
 * pitch (row centres 106 px apart), icon glyph ~16 dp (a 19 dp
 * icon box), label at 53 dp from the sheet edge (24 dp padding
 * + 19 dp icon + 10 dp gap). Label Poppins Light 14.5 sp — Kimi's
 * stem/em ratio sits between Poppins Light and Regular, and
 * Medium's stem measured ~4.5 px against Kimi's 4 px at a larger
 * em, which is why the rows read thick. The current destination
 * reads via the accent tint + Regular weight instead of a
 * background.
 */
@Composable
private fun DrawerPlainRow(
    iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            // Drawer icons carry the theme colour too (user,
            // 2026-12-12); selection still reads via label
            // colour + weight below.
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (selected) FontWeight.Normal else FontWeight.Light,
            ),
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                sidebarForeground()
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One strip cell, measured from the ring reference image
 * (`1000058082_3_gp81.jpg`) the user approved — and from his own
 * construction notes: he built it in Illustrator as a 300 px outer
 * ring with its bottom cut by a 200 px ring. The JPG is a 3.2x export
 * (ring Ø 960.7 px, fitted circle residual 0.2 px), so every value
 * below is the measured JPG value ÷ 3.2 ÷ 300, as % of the diameter:
 *
 * - Ring: outer D; arc stroke 60 px = 6.25% of D; arc #2D2D2D, track
 *   #C1C1C1 (median of the grey segment; the token keeps #CCCCCC,
 *   inside JPEG noise). The bottom is CUT: a 70° gap centred on the
 *   bottom (54°..124°) where the icon sits — the track is a 290° arc,
 *   not a full circle, and the fill never draws into the gap. All four
 *   ends are round caps (measured: radial width tapers 60 → 54 → 40 →
 *   6 px at the track's 54° end, and the same taper at the arc's
 *   350° end and the 124° start) — the track had butt caps before,
 *   which made the gap round on one side and flat on the other.
 * - Fill: the dark arc starts at the gap's left edge (124°) and
 *   sweeps clockwise by the value (65% = 234°, measured 226° — he
 *   drew it by eye). At 100% it fills the whole 290° of visible ring.
 *   (A from-the-top full-circle variant shipped 2026-12-12; the
 *   user rejected it the same night — "the circles became
 *   complete, return the previous state" — so the bottom-gap
 *   gauge is back.)
 * - Number: cap height 354 px = 36.9% of D, width 378 px = 39.3%;
 *   each digit is 182×352 px, a condensed heavy face (aspect 0.52,
 *   stem 7.5% of D). Poppins ExtraBold at the same cap height is
 *   58% of D wide, so the text is condensed with scaleX 0.675 to
 *   match the reference width; weight Bold, whose stem (8.5% of D)
 *   is closer to the reference 7.5% than ExtraBold (9.7%). The number
 *   is centred in the ring (its cap-height centre sits ~1.6% above
 *   the ring centre in the reference; plain centring reproduces that
 *   because digits have no descenders). One size for 1–3 digits:
 *   condensed "100" is 55% of D wide and still fits inside the ring.
 * - Icon: the chip is 341×342 px = 35.5% of D, its centre on the
 *   ring's bottom edge (1.75% above it), its top pins reaching 19.5%
 *   of D up inside the ring; the number-to-icon gap is 13.7% of D,
 *   which falls out of the centring + straddle automatically. The
 *   keyline glyphs fill 20/24 of their viewport, so the Icon size is
 *   35.5 / (20/24) = 42.6% of D. The NPU cell has no number: its icon
 *   stays centred in the ring.
 * - Margins: the reference canvas leaves 8.7% of D at the sides,
 *   9.9% above, 7.4% below — the cell side padding is 8.7% of D
 *   (inter-ring gap 17.4%), the strip padding 9.9% / 7.4%, and the
 *   icon-to-label gap 6% of D. The label is labelSmall, unchanged.
 *
 * Colours, settled: the arc is the reference's dark monochrome
 * (#2D2D2D light, exact inversion #D2D2D2 dark), the track light
 * grey (#CCCCCC / #333333), number and icon onSurface (dark on
 * light, light on dark). The theme-accent arc is gone — the user
 * said the purple was not good.
 *
 * Sizes adapt: every value above is a proportion of [ringDiameter],
 * which [LiveStatusStrip] derives from the cell count (~40 dp
 * with four cells, ~32 dp with five).
 *
 * Lightening + separation round (2026-12-12, user: everything
 * still thick; "the icon and the counter have gone into each
 * other"; margins very important): the straddling icon is GONE —
 * it collided with the number at the smaller ring size. The cell
 * is now three stacked, clearly separated elements: ring with the
 * number centred inside it and clear space around the digits,
 * 6 dp gap, the icon fully below the ring (16 dp, muted), 2 dp
 * gap, the label. Ring stroke 3.5% of D (~1.4 dp at four cells,
 * was 4% of a larger ring ~1.9 dp), number Light at 36% of D
 * (~14.4 sp Light, was Regular ~16 sp), arc/track colours lightened in
 * Color.kt. The bottom gap, round caps and bare numbers of his
 * ring language stay. The NPU cell has no number: its icon stays
 * centred in the ring (nothing to collide with) and the icon row
 * below is reserved empty, so all labels share one baseline.
 */
@Composable
private fun StatusCell(
    iconRes: Int,
    label: String,
    value: String?,
    fraction: Double,
    ringDiameter: Dp,
    modifier: Modifier = Modifier,
) {
    // All sizes are proportions of the ring diameter (see the KDoc).
    val stroke = ringDiameter * 0.03f
    val iconSize = 16.dp
    val numberSize = (ringDiameter.value * 0.36f).sp
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Ring + number only — the icon lives below the ring now,
        // so the digits have clear space on every side.
        Box(
            modifier = Modifier.size(ringDiameter),
            contentAlignment = Alignment.Center,
        ) {
            // Hoisted out of the Canvas scope: colorScheme is a
            // composable read and is not available inside drawArc.
            val trackColor = ringTrackColor()
            val fillColor = ringArcColor()
            Canvas(modifier = Modifier.size(ringDiameter)) {
                val strokePx = stroke.toPx()
                // Track: the light-grey ring, cut at the bottom —
                // 290° from the gap's left edge (124°) to its right
                // edge (54°), round caps, like the reference.
                drawArc(
                    color = trackColor,
                    startAngle = 124f,
                    sweepAngle = 290f,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
                // Fill: the arc from the gap's left edge (124°)
                // clockwise by the value, round ends; capped at
                // 290° so it never draws into the bottom gap.
                if (fraction > 0.0) {
                    drawArc(
                        color = fillColor,
                        startAngle = 124f,
                        sweepAngle = (fraction * 360.0).toFloat().coerceIn(0f, 290f),
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }
            if (value != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = numberSize,
                        fontWeight = FontWeight.Light,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    // Slightly condensed, like the reference digits;
                    // visual only — layout stays centred.
                    modifier = Modifier.graphicsLayer(scaleX = 0.85f),
                )
            } else {
                // NPU: no number, so the icon centres in the ring.
                // key() like the numbered cells below: a changed
                // iconRes must remount the painter, never go stale.
                key(iconRes) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = kimiDrawerMutedTextColor(),
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        // Icon row: the numbered cells' icon, fully below the ring;
        // reserved empty for NPU so labels stay on one baseline.
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center,
        ) {
            if (value != null) {
                // key(): a changed iconRes (battery bars crossing
                // a third, charging bolt) must remount the painter
                // — at 25% the cell kept the stale two-bar icon
                // beside the fresh number (user, 2026-12-15).
                key(iconRes) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = kimiDrawerMutedTextColor(),
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = kimiDrawerMutedTextColor(),
            maxLines = 1,
        )
    }
}

@Composable
private fun thermalDescription(state: ThermalGovernor.ThermalState, unit: TemperatureUnit): String {
    val celsius = state.effectiveCelsius
    if (celsius != null) return unit.format(celsius)
    // Never the raw native state ("no_sensor" reached the
    // banner, 2026-12-14): the OS status label says it plainly.
    return stringResource(thermalStatusRes(state.powerStatus))
}

private fun thermalStatusRes(status: Int): Int = when (status) {
    PowerManager.THERMAL_STATUS_NONE -> R.string.thermal_status_none
    PowerManager.THERMAL_STATUS_LIGHT -> R.string.thermal_status_light
    PowerManager.THERMAL_STATUS_MODERATE -> R.string.thermal_status_moderate
    PowerManager.THERMAL_STATUS_SEVERE -> R.string.thermal_status_severe
    PowerManager.THERMAL_STATUS_CRITICAL -> R.string.thermal_status_critical
    PowerManager.THERMAL_STATUS_EMERGENCY -> R.string.thermal_status_emergency
    PowerManager.THERMAL_STATUS_SHUTDOWN -> R.string.thermal_status_shutdown
    else -> R.string.thermal_status_none
}

/**
 * Pure claim rule for the left-edge drawer swipe, extracted so it
 * can be checked without a device: the down must start inside the
 * edge zone, and the finger must have moved right past touch slop,
 * more horizontally than vertically. A clean tap on the hamburger
 * (dx ~ 0) never claims, wherever on the disc it lands; a vertical
 * scroll starting at the edge never claims either.
 */
internal fun shouldClaimEdgeSwipe(
    startXPx: Float,
    totalDxPx: Float,
    totalDyPx: Float,
    touchSlopPx: Float,
    edgeWidthPx: Float,
): Boolean =
    startXPx <= edgeWidthPx &&
        totalDxPx > touchSlopPx &&
        totalDxPx > kotlin.math.abs(totalDyPx)

/**
 * Drawer section header colour: brighter (full sidebar foreground)
 * while the section is open, muted at lower opacity while closed,
 * cross-fading simply between the two (user, 2026-12-14).
 */
@Composable
private fun sectionHeaderColor(expanded: Boolean): Color {
    val reduced = rememberReducedMotion()
    val target = if (expanded) {
        sidebarForeground()
    } else {
        kimiDrawerMutedTextColor().copy(alpha = 0.55f)
    }
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(if (reduced) 0 else 250),
        label = "sectionHeaderColor",
    )
    return color
}

/**
 * Reversible open/close animation for one drawer section
 * (Workspace / Chat history).
 *
 * [progress] runs 0 (closed) to 1 (open) over the whole cascade;
 * each row derives its own staggered slice from it, so running
 * progress backwards on close replays the opening cascade in
 * exact reverse — bottom rows leave first, top row last — instead
 * of the section vanishing in one frame. [rendered] keeps the
 * rows composed for the whole closing run and only drops them
 * once progress reaches zero; reopening mid-close simply turns
 * the same animation around from wherever it is, with no jump.
 */
private class DrawerSectionAnimation(initialExpanded: Boolean) {
    val progress = Animatable(if (initialExpanded) 1f else 0f)
    var rendered by mutableStateOf(initialExpanded)
}

@Composable
private fun rememberDrawerSectionAnimation(
    expanded: Boolean,
    reducedMotion: Boolean,
): DrawerSectionAnimation {
    val animation = remember { DrawerSectionAnimation(expanded) }
    LaunchedEffect(expanded, reducedMotion) {
        val target = if (expanded) 1f else 0f
        if (expanded) {
            animation.rendered = true
            // Let the rows actually compose and draw their
            // closed (height 0, alpha 0) first frame before the
            // clock starts. Starting animateTo in the same
            // effect that flipped `rendered` let progress run
            // ahead while the LazyColumn was still composing
            // the new items, so the first drawn frame was
            // already mid-cascade — the rows looked like they
            // simply appeared (user, 2026-12-15, twice).
            withFrameMillis { }
            withFrameMillis { }
        }
        if (reducedMotion) {
            animation.progress.snapTo(target)
        } else if (animation.progress.value != target) {
            // Same speed either way: duration scales with the
            // distance left, so a mid-flight reversal neither
            // crawls nor snaps.
            val durationMs = (SECTION_CASCADE_MS * abs(target - animation.progress.value))
                .roundToInt().coerceAtLeast(1)
            animation.progress.animateTo(target, tween(durationMs))
        }
        if (!expanded) animation.rendered = false
    }
    return animation
}

// Cascade timing: each row animates for 280 ms, staggered 35 ms
// per row up to the ninth row — 560 ms end to end.
private const val SECTION_ROW_MS = 280f
private const val SECTION_STAGGER_MS = 35f
private const val SECTION_CASCADE_MS = SECTION_ROW_MS + 8 * SECTION_STAGGER_MS

/** This row's eased slice of the section cascade, 0..1. */
private fun sectionRowProgress(sectionProgress: Float, index: Int): Float {
    val start = minOf(index, 8) * SECTION_STAGGER_MS / SECTION_CASCADE_MS
    val local = ((sectionProgress - start) / (SECTION_ROW_MS / SECTION_CASCADE_MS))
        .coerceIn(0f, 1f)
    return FastOutSlowInEasing.transform(local)
}

/**
 * One drawer-section row in the cascade: it fades in while
 * settling down 14 dp into its slot on open, and retraces the
 * same path on close. Its measured height scales with its slice
 * of the cascade too, so the rows below (and the next section
 * header) are pushed down / pulled up smoothly instead of
 * jumping when the section's items appear or disappear.
 *
 * Progress is read in composition (see below for why), so
 * every frame of the cascade is guaranteed to land.
 */
@Composable
private fun SectionEntrance(
    index: Int,
    animation: DrawerSectionAnimation,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // Progress is read in COMPOSITION, deliberately. The
    // previous version read it only inside the layout lambda
    // and the graphicsLayer block to avoid recomposing; on
    // device that left the cascade unreliable — rows could
    // sit at a stale height/alpha and then jump (user,
    // 2026-12-15: "sometimes it bugs and the menus suddenly
    // appear"). Recomposing the handful of visible drawer
    // rows for the ~600 ms of the cascade is cheap and
    // guarantees every frame's height, offset and alpha are
    // the animation's current values, in both directions.
    val rowProgress = sectionRowProgress(animation.progress.value, index)
    Box(
        Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val height = (placeable.height * rowProgress).roundToInt()
                layout(placeable.width, height) {
                    val risePx = with(density) { 14.dp.toPx() }
                    placeable.placeRelative(
                        0,
                        (-(1f - rowProgress) * risePx).roundToInt(),
                    )
                }
            }
            .graphicsLayer {
                alpha = rowProgress
            },
    ) { content() }
}
