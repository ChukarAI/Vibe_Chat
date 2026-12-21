package com.vibelocal.app.ui.settings

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import java.util.Locale
import kotlinx.coroutines.launch
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.data.DataDirManager
import com.vibelocal.app.data.Pal
import com.vibelocal.app.data.PipoSize
import com.vibelocal.app.data.UserProfile
import com.vibelocal.app.ui.pals.AssistantListContent
import com.vibelocal.app.ui.vibebench.PerformanceSettingsPage
import com.vibelocal.app.ui.vibebench.VibeBenchViewModel
import com.vibelocal.app.util.DeviceProfile
import com.vibelocal.app.ui.common.CircleIconButton
import com.vibelocal.app.ui.common.NavigationGuard
import com.vibelocal.app.ui.common.PipoCharacter
import com.vibelocal.app.ui.common.PipoState
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.hairlineColor

/**
 * Settings (parity spec §2.5): a landing page plus one sub-page per
 * section, in the reference's grouping — Preferences (general,
 * attachments, customization, hardware), Workspace (assistant,
 * connectors, skills), Engine & network (providers, voice, media,
 * privacy, extensions, local API server, MCP servers, HTTPS proxy,
 * remote LAN). Assistant / Connectors / Skills are the same surfaces
 * as their drawer destinations, so those rows navigate out instead of
 * opening a duplicate page.
 *
 * The old flat screen's cards moved to their correct sections: model
 * defaults + advanced load params + HF token → Providers; idle +
 * storage + version → General; remote host → Remote LAN; the LAN
 * worker card → Local API server (+ Remote LAN); generation preset →
 * General; show-RAM → Customization.
 */
enum class SettingsPage {
    PROFILE, ASSISTANT, GENERAL, PROVIDERS, ATTACHMENTS, VOICE, MEDIA,
    INTERFACE, PRIVACY, HARDWARE, EXTENSIONS, HTTPS_PROXY, REMOTE_LAN,
    ARCHIVED, PERFORMANCE, LANGUAGE, API,
}

@Composable
fun SettingsScreen(
    onNavigateAssistants: () -> Unit = {},
    onStartAssistantChat: (Pal) -> Unit = {},
    onNavigateConnectors: () -> Unit = {},
    onNavigateSkills: () -> Unit = {},
    onNavigateApi: () -> Unit = {},
    onNavigateMonitor: () -> Unit = {},
    onNavigateHub: () -> Unit = {},
    onNavigateDownloads: () -> Unit = {},
    onNavigateScan: () -> Unit = {},
    onNavigateLaunch: () -> Unit = {},
    onNavigateGrid: () -> Unit = {},
    onNavigateLogs: () -> Unit = {},
    onNavigateProjects: () -> Unit = {},
    onNavigateInfo: () -> Unit = {},
    onBack: () -> Unit = {},
    // Deep link: open directly on a sub-page (e.g. PROVIDERS from the
    // model picker's Context length row). Null = the landing page.
    // Consumed once via [onInitialPageConsumed] so a later plain
    // visit to Settings lands on the landing page again.
    // Reports whether a sub-page (or provider detail) is open so
    // MainScreen's destination back handler stays out of the way:
    // system back goes sub-page -> landing -> Chat, never skipping.
    onSubPageOpenChanged: (Boolean) -> Unit = {},
    initialPage: SettingsPage? = null,
    onInitialPageConsumed: () -> Unit = {},
    // Shared with the Benchmark destination: Auto-tune and
    // Speculative run from Settings → Performance now.
    performanceVm: VibeBenchViewModel? = null,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Prefetch My Profile + My Device the moment Settings opens,
    // in parallel on their dedicated IO slices, so both pages
    // render instantly even while the model is thinking (user,
    // 2026-12-13 — they stayed blank/skeleton during generation).
    val settingsContext = LocalContext.current
    LaunchedEffect(Unit) {
        val container = (settingsContext.applicationContext as VibeLocalApp)
            .container
        launch { container.profile.load() }
        launch { prefetchHardwareInfo(settingsContext) }
    }
    var page by rememberSaveable { mutableStateOf(initialPage) }
    // Where back returns to, per open: Voice opened from
    // Customization returns there, Voice opened from search
    // returns to the landing (2026-12-20 — it always went to
    // Customization). "" = landing.
    var pageStack by rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    LaunchedEffect(initialPage) {
        if (initialPage != null) {
            // A deep link wins over the saveable-restored page:
            // returning to Settings restores the last sub-page,
            // and the picker must still land on Providers.
            page = initialPage
            pageStack = emptyList()
            onInitialPageConsumed()
        }
    }
    // Provider detail is one level deeper than the Providers page
    // (route 27, `/settings/providers/$providerName`); back from it
    // returns to Providers, not to the landing page.
    var providerDetail by rememberSaveable { mutableStateOf(false) }

    // Sub-page open/back share the app-wide navigation debounce:
    // the sub-page and landing back discs occupy the same spot,
    // so a double-tap used to chain sub-page -> landing -> Chat
    // (user, 2026-12-13). One step per window, whichever screen
    // the second tap lands on.
    fun openPage(target: SettingsPage) {
        if (NavigationGuard.tryNavigate()) {
            pageStack = pageStack + (page?.name ?: "")
            page = target
        }
    }
    fun settingsBack() {
        if (!NavigationGuard.tryNavigate()) return
        when {
            providerDetail -> providerDetail = false
            pageStack.isNotEmpty() -> {
                page = pageStack.last()
                    .takeIf { it.isNotEmpty() }
                    ?.let { SettingsPage.valueOf(it) }
                pageStack = pageStack.dropLast(1)
            }
            else -> page = null
        }
    }

    BackHandler(enabled = providerDetail || page != null) {
        settingsBack()
    }
    LaunchedEffect(page, providerDetail) {
        onSubPageOpenChanged(page != null || providerDetail)
    }
    DisposableEffect(Unit) {
        onDispose { onSubPageOpenChanged(false) }
    }

    // Folder picker for the "Models folder" row: the picked folder IS
    // the models folder (same picker as the Models screen's card).
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.useModelsFolder(uri)
    }
    // Current location under the row title, with its state when it is
    // not simply in use.
    val folderSubtitle = state.modelsFolder?.let { info ->
        when (info.state) {
            DataDirManager.ModelsFolderState.IN_USE -> info.displayPath
            DataDirManager.ModelsFolderState.PERMISSION_NEEDED ->
                "${info.displayPath} · ${stringResource(R.string.models_folder_permission_needed)}"
            DataDirManager.ModelsFolderState.UNAVAILABLE ->
                "${info.displayPath} · ${stringResource(R.string.models_folder_unavailable)}"
        }
    }

    // Settings search matches the shown (possibly Persian)
    // title AND the English one, so typing "profile" still
    // finds «پروفایل من» and vice versa.
    val englishResources = remember(settingsContext) {
        settingsContext.createConfigurationContext(
            Configuration(settingsContext.resources.configuration)
                .apply { setLocale(Locale.US) },
        ).resources
    }
    fun titleMatches(titleRes: Int, query: String): Boolean =
        englishResources.getString(titleRes).contains(query, ignoreCase = true)

    val current = page
    if (current == null) {
        // Landing (redesign): back arrow + centered "Settings" title,
        // then grouped cards with section headers — the reference's
        // pattern, with our content only. No subscription section, no
        // Log Out, no "About Kimi", no "Check for updates": none of
        // those exist in this app. The ten destinations that used to
        // live in the drawer are rows here, in the fitting sections;
        // every PARITY route stays reachable.
        val sections = listOf(
            LandingSection(
                titleRes = R.string.settings_group_prefs,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_sliders_horizontal, R.string.settings_page_general, onClick = { openPage(SettingsPage.GENERAL) }),
                    LandingRow(R.drawable.ic_keyline_paperclip, R.string.settings_page_attachments, onClick = { openPage(SettingsPage.ATTACHMENTS) }),
                    LandingRow(R.drawable.ic_keyline_palette, R.string.settings_page_interface, onClick = { openPage(SettingsPage.INTERFACE) }),
                ),
            ),
            // Vibe Grid sits high (user, 2026-12-20): Master
            // (this Vibe Chat) / Worker nodes (Vibe Local) is a
            // headline feature, not a buried local service.
            LandingSection(
                titleRes = R.string.tab_grid,
                rows = listOf(
                    LandingRow(
                        R.drawable.ic_keyline_grid_2x2,
                        R.string.grid_settings_row,
                        onNavigateGrid,
                    ),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_language,
                rows = listOf(
                    LandingRow(
                        R.drawable.ic_keyline_globe,
                        R.string.settings_page_language,
                        onClick = { openPage(SettingsPage.LANGUAGE) },
                    ),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_models,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_compass, R.string.drawer_models, onNavigateHub),
                    LandingRow(R.drawable.ic_keyline_download, R.string.tab_downloads, onNavigateDownloads),
                    LandingRow(R.drawable.ic_keyline_scan, R.string.tab_scan, onNavigateScan),
                    LandingRow(R.drawable.ic_keyline_rocket, R.string.tab_launch, onNavigateLaunch),
                    LandingRow(
                        R.drawable.ic_keyline_folder,
                        R.string.models_folder_title,
                        { pickFolder.launch(null) },
                        subtitle = folderSubtitle,
                    ),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_performance,
                rows = listOf(
                    LandingRow(
                        R.drawable.ic_keyline_cpu,
                        R.string.settings_performance_tools,
                        onClick = { openPage(SettingsPage.PERFORMANCE) },
                    ),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_group_workspace,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_plug, R.string.settings_page_connectors, onNavigateConnectors),
                    LandingRow(R.drawable.ic_keyline_sparkles, R.string.settings_page_skills, onNavigateSkills),
                    LandingRow(R.drawable.ic_keyline_folder, R.string.tab_projects, onNavigateProjects),
                    LandingRow(R.drawable.ic_keyline_history, R.string.settings_archived_title, onClick = { openPage(SettingsPage.ARCHIVED) }),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_group_engine,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_plug_zap, R.string.settings_page_providers, onClick = { openPage(SettingsPage.PROVIDERS) }),
                    LandingRow(R.drawable.ic_keyline_key, R.string.settings_page_api, onClick = { openPage(SettingsPage.API) }),
                    LandingRow(R.drawable.ic_keyline_image, R.string.settings_page_media, onClick = { openPage(SettingsPage.MEDIA) }),
                    LandingRow(R.drawable.ic_keyline_shield, R.string.settings_page_privacy, onClick = { openPage(SettingsPage.PRIVACY) }),
                    LandingRow(R.drawable.ic_keyline_puzzle, R.string.settings_page_extensions, onClick = { openPage(SettingsPage.EXTENSIONS) }),
                    LandingRow(R.drawable.ic_keyline_globe, R.string.settings_page_proxy, onClick = { openPage(SettingsPage.HTTPS_PROXY) }),
                    LandingRow(R.drawable.ic_keyline_wifi, R.string.settings_page_remote_lan, onClick = { openPage(SettingsPage.REMOTE_LAN) }),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_services,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_server, R.string.tab_local_api, onNavigateApi),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_diagnostics,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_file_text, R.string.tab_logs, onNavigateLogs),
                    LandingRow(R.drawable.ic_keyline_gauge, R.string.tab_system_monitor, onNavigateMonitor),
                ),
            ),
            LandingSection(
                titleRes = R.string.settings_section_about,
                rows = listOf(
                    LandingRow(R.drawable.ic_keyline_info, R.string.tab_info, onNavigateInfo),
                ),
            ),
        )
        // Floating search pill (below): filters the rows by title;
        // a matching group name keeps the whole group visible.
        var query by rememberSaveable { mutableStateOf("") }
        val filteredSections = if (query.isBlank()) {
            sections
        } else {
            sections.mapNotNull { section ->
                val rows = section.rows.filter { row ->
                    stringResource(row.titleRes).contains(query, ignoreCase = true) ||
                        titleMatches(row.titleRes, query) ||
                        (row.subtitle?.contains(query, ignoreCase = true) == true)
                }
                val groupMatches = stringResource(section.titleRes)
                    .contains(query, ignoreCase = true) ||
                    titleMatches(section.titleRes, query)
                when {
                    rows.isNotEmpty() -> section.copy(rows = rows)
                    groupMatches -> section
                    else -> null
                }
            }
        }
        // Top three (user, 2026-12-12): My Profile / My Assistant /
        // My Device, above every other section. Reloaded whenever
        // the landing shows so edits on the sub-pages reflect here.
        val context = LocalContext.current
        val container = remember(context) {
            (context.applicationContext as VibeLocalApp).container
        }
        var topProfile by remember { mutableStateOf<UserProfile?>(null) }
        var topAssistant by remember { mutableStateOf<Pal?>(null) }
        var agentMode by remember { mutableStateOf(container.prefs.agentModeEnabled) }
        var pipoSize by remember { mutableStateOf(container.prefs.pipoSize) }
        LaunchedEffect(Unit) {
            topProfile = container.profile.load()
            val pals = container.pals.list()
            topAssistant = pals.firstOrNull {
                it.id == container.prefs.activeAssistantId
            } ?: pals.firstOrNull()
        }
        // Search must also find the top three and Voice: they are
        // not in [sections], so without this typing "profile" or
        // "voice" hid existing pages and said "no results".
        val topThreeMatches = query.isBlank() || listOf(
            R.string.settings_my_profile,
            R.string.settings_page_assistant,
            R.string.settings_page_hardware,
            R.string.settings_agent_mode,
            R.string.settings_pipo_size,
        ).any {
            stringResource(it).contains(query, ignoreCase = true) ||
                titleMatches(it, query)
        }
        val voiceMatches = query.isNotBlank() &&
            stringResource(R.string.settings_page_voice)
                .contains(query, ignoreCase = true) ||
                titleMatches(R.string.settings_page_voice, query)
        val landingFade = rememberSettingsScrollFade()
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(settingsPageBackground())
                .nestedScroll(landingFade.connection),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    // 12 dp below the status-bar inset the Scaffold
                    // supplies — the same offset as the chat top
                    // bar, so Settings no longer sits lower than
                    // Chat (user, 2026-12-13; was 24 dp). The inset
                    // itself keeps the back disc clear of the
                    // status bar / punch-hole camera strip.
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 84.dp),
            ) {
                item {
                    SettingsTopBar(onBack = onBack)
                }
                if (topThreeMatches) {
                    item {
                        SettingsTopThree(
                            profile = topProfile,
                            assistant = topAssistant,
                            agentMode = agentMode,
                            onProfile = { openPage(SettingsPage.PROFILE) },
                            onAssistant = { openPage(SettingsPage.ASSISTANT) },
                            onDevice = { openPage(SettingsPage.HARDWARE) },
                        )
                    }
                }
                if (topThreeMatches) {
                    item {
                        Box(modifier = Modifier.padding(top = 12.dp)) {
                            SettingsGroupCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.settings_agent_mode),
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_agent_mode_sub),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    VibeSwitch(
                                        checked = agentMode,
                                        onCheckedChange = {
                                            agentMode = it
                                            container.prefs.agentModeEnabled = it
                                        },
                                    )
                                }
                                if (agentMode) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = hairlineColor(),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_pipo_size),
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f),
                                        )
                                        // Live preview at the exact size
                                        // the chat top bar will wear, in a
                                        // fixed slot so the row does not
                                        // jump while choosing.
                                        Box(
                                            modifier = Modifier.size(72.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            PipoCharacter(
                                                state = PipoState.IDLE,
                                                character = topAssistant?.character ?: "pipo",
                                                modifier = Modifier.size(pipoSize.sizeDp),
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PipoSize.entries.forEach { option ->
                                            val selected = option == pipoSize
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (selected) {
                                                            MaterialTheme.colorScheme.primaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                                        },
                                                    )
                                                    .selectable(
                                                        selected = selected,
                                                        role = Role.RadioButton,
                                                        indication = null,
                                                        interactionSource = remember {
                                                            MutableInteractionSource()
                                                        },
                                                    ) {
                                                        pipoSize = option
                                                        container.prefs.pipoSize = option
                                                    }
                                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = stringResource(option.labelRes),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (filteredSections.isEmpty() && !topThreeMatches && !voiceMatches) {
                    item {
                        Text(
                            text = stringResource(R.string.settings_search_no_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
                if (voiceMatches) {
                    item {
                        SettingsGroupCard {
                            SettingsRow(
                                R.drawable.ic_keyline_mic,
                                stringResource(R.string.settings_page_voice),
                                null,
                                onClick = { openPage(SettingsPage.VOICE) },
                            )
                        }
                    }
                }
                filteredSections.forEach { section ->
                    item { SettingsGroupLabel(stringResource(section.titleRes)) }
                    item {
                        SettingsGroupCard {
                            section.rows.forEachIndexed { index, row ->
                                SettingsRow(
                                    row.iconRes,
                                    stringResource(row.titleRes),
                                    row.subtitle,
                                    onClick = row.onClick,
                                )
                                if (index < section.rows.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(start = 36.dp),
                                        // Decorative divider — hairline,
                                        // never the input `outline`.
                                        color = hairlineColor(),
                                    )
                                }
                            }
                        }
                    }
                    // A folder pick that could not be used, under the
                    // Models & downloads group it belongs to.
                    if (section.titleRes == R.string.settings_section_models &&
                        state.folderError != null
                    ) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text(
                                    text = state.folderError!!,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearFolderError) {
                                    Text(stringResource(R.string.common_dismiss))
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
            // Scroll fade (user, 2026-12-13): content scrolling
            // under the top edge fades out like the chat list
            // instead of being hard-clipped. Taller here because
            // the landing header scrolls with the list.
            SettingsTopFade(
                offsetPx = { landingFade.offsetPx },
                height = 72.dp,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            // Floating "Search settings" pill, ChatGPT-style: a pill
            // with a soft shadow at the bottom of the list. Tapping
            // it focuses the field; clearing the query restores the
            // full list. It rises above the keyboard when it opens.
            SettingsSearchPill(
                query = query,
                onQueryChange = { query = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .imePadding(),
            )
        }
    } else {
        SettingsSubPage(
            page = current,
            state = state,
            viewModel = viewModel,
            onBack = { settingsBack() },
            onNavigateMonitor = onNavigateMonitor,
            onStartAssistantChat = onStartAssistantChat,
            onNavigatePage = { openPage(it) },
            providerDetail = providerDetail,
            performanceVm = performanceVm,
            onOpenProviderDetail = {
                if (NavigationGuard.tryNavigate()) providerDetail = true
            },
            modifier = modifier,
        )
    }
}

/** One landing row: icon + label + chevron, navigating on tap. */
private data class LandingRow(
    val iconRes: Int,
    val titleRes: Int,
    val onClick: () -> Unit,
    val subtitle: String? = null,
)

/** One landing section: a header above a grouped card of rows. */
private data class LandingSection(val titleRes: Int, val rows: List<LandingRow>)

/**
 * Landing top bar (redesign): CIRCULAR back button + CENTERED
 * "Settings" title, like the reference. The 48 dp spacer balances
 * the circular back button so the title is truly centered. Back
 * returns to the previous destination (Chat when there is none).
 */
@Composable
private fun SettingsTopBar(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(
            iconRes = R.drawable.ic_keyline_arrow_left,
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
        )
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.size(48.dp))
    }
}

/**
 * Floating "Search settings" pill at the bottom of the Settings
 * landing (ChatGPT-style): a rounded pill with a soft shadow holding
 * the search field. The X clears the query and restores the full
 * list. The field never takes focus on its own — the keyboard opens
 * only when the user taps it.
 */
@Composable
private fun SettingsSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.settings_search_hint)) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_x),
                            contentDescription = stringResource(R.string.common_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                null
            },
            singleLine = true,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
    }
}

/**
 * Scroll-aware top fade for Settings, matching the chat list's
 * fading edges: content scrolling under the header melts into the
 * page background instead of being hard-clipped. The pages scroll
 * internally (LazyColumn / verticalScroll), so the scrolled state
 * is tracked from nested-scroll consumption at the container —
 * no page needs to report its own scroll position. At rest the
 * fade is fully transparent and the first card is untouched.
 *
 * Accumulated deltas can desync when content shrinks under a
 * scrolled page (the list clamps without dispatching), so the
 * boundary signals resync it: unconsumed downward movement
 * means the page is at its top (offset 0, whatever the
 * accumulator believed), unconsumed upward movement means it
 * is scrolled to the bottom (fade saturated). The offset is
 * bounded so a long session cannot accumulate float debt.
 * Everywhere a single list owns the fade, topScrollFade reads
 * the scroll state directly instead — exact, no resync needed.
 */
private class SettingsScrollFade {
    // Scroll distance in px, as state so the fade strength
    // can track the finger: a 1 px scroll gives a ~1 px
    // worth of fade instead of the full band popping in
    // (user, 2026-12-14 — the gradient appeared in one frame
    // over the first card).
    var offsetPx by mutableFloatStateOf(0f)
        private set

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            offsetPx = when {
                // Downward movement the page could not consume:
                // it is at the top, even if a content shrink
                // left the accumulator believing otherwise.
                available.y > 0.5f -> 0f
                // Upward movement it could not consume: at the
                // bottom, so the fade is certainly saturated
                // (the band is 36 dp, well under this bound).
                available.y < -0.5f ->
                    maxOf(offsetPx, 400f)
                // Finger up (content moving up) consumes
                // negative y.
                else -> (offsetPx - consumed.y)
                    .coerceIn(0f, 100_000f)
            }
            return Offset.Zero
        }
    }
}

@Composable
private fun rememberSettingsScrollFade(
    vararg keys: Any?,
): SettingsScrollFade = remember(*keys) { SettingsScrollFade() }

/**
 * The fade itself: page background at the top melting to the same
 * colour at zero alpha (never transparent black, which would
 * darken the gradient's tail). Pointer-transparent — it is a
 * plain background Box with no click handling, so touches fall
 * through to the content below.
 */
@Composable
private fun SettingsTopFade(
    // Provider read in the draw phase: a plain Float read the
    // scroll offset in composition, recomposing this fade (and
    // allocating a gradient) on every nested-scroll frame for
    // the whole scroll, long after the alpha had saturated.
    offsetPx: () -> Float,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    // Strength is proportional to how far the page has
    // scrolled, reaching full over the fade's own height —
    // no boolean pop on the first pixel.
    val heightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        height.toPx()
    }
    val background = settingsPageBackground()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val alpha = (offsetPx() / heightPx).coerceIn(0f, 1f)
                if (alpha <= 0.003f) return@drawBehind
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to background.copy(alpha = alpha),
                        0.55f to background.copy(alpha = alpha * 0.72f),
                        1f to background.copy(alpha = 0f),
                    ),
                )
            },
    )
}

/**
 * Settings page background (reference style): a muted grey page
 * behind the white cards in light mode, the app background in dark
 * (cards stay the dark card colour). Shared by the landing and the
 * sub-pages so Settings reads as one surface.
 */
@Composable
private fun settingsPageBackground(): androidx.compose.ui.graphics.Color =
    if (LocalVibeDark.current) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

/** Sub-page scaffold: back button + title, then the page content. */
@Composable
private fun SettingsSubPage(
    page: SettingsPage,
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onNavigateMonitor: () -> Unit,
    onStartAssistantChat: (Pal) -> Unit = {},
    onNavigatePage: (SettingsPage) -> Unit = {},
    providerDetail: Boolean = false,
    onOpenProviderDetail: () -> Unit = {},
    performanceVm: VibeBenchViewModel? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(settingsPageBackground())
            // 12 dp below the status-bar inset the Scaffold
            // supplies — the same offset as the chat top bar and
            // the Settings landing, shared by every sub-page
            // header (Customization included; user, 2026-12-13,
            // was 24 dp and sat too far from the top). The inset
            // itself keeps the back disc clear of the status
            // bar / punch-hole camera strip.
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(
                iconRes = R.drawable.ic_keyline_arrow_left,
                contentDescription = stringResource(R.string.common_back),
                onClick = onBack,
            )
            Text(
                text = stringResource(
                    if (providerDetail) R.string.settings_provider_title
                    else pageTitleRes(page),
                ),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.size(48.dp))
        }
        Spacer(Modifier.height(VibeSpacing.headerGap))
        // Scroll fade (user, 2026-12-13): page content scrolling
        // under the header fades out like the chat list instead of
        // being hard-clipped mid-card. Scroll-aware via nested
        // scroll, so at rest the first card is fully visible.
        val contentFade = rememberSettingsScrollFade(page, providerDetail)
        Box(
            modifier = Modifier
                .weight(1f)
                .nestedScroll(contentFade.connection),
        ) {
            when (page) {
                SettingsPage.PROFILE -> ProfilePage()
                SettingsPage.ASSISTANT -> AssistantListContent(
                    onStartChat = onStartAssistantChat,
                    // The Settings fade above covers this list;
                    // its own fade would double up and melt to
                    // the wrong (app background) colour.
                    showTopFade = false,
                )
                SettingsPage.GENERAL -> GeneralPage(state, viewModel)
                SettingsPage.PROVIDERS ->
                    if (providerDetail) ProviderDetailPage(state)
                    else ProvidersPage(state, viewModel, onOpenDetail = onOpenProviderDetail)
                SettingsPage.ATTACHMENTS -> AttachmentsPage(state, viewModel)
                SettingsPage.VOICE -> VoicePage(state, viewModel)
                SettingsPage.MEDIA -> MediaPage()
                SettingsPage.INTERFACE -> InterfacePage(state, viewModel, onOpenVoice = { onNavigatePage(SettingsPage.VOICE) })
                SettingsPage.PRIVACY -> PrivacyPage()
                SettingsPage.HARDWARE -> HardwarePage(onNavigateMonitor)
                SettingsPage.EXTENSIONS -> ExtensionsPage(state)
                SettingsPage.HTTPS_PROXY -> HttpsProxyPage(state, viewModel)
                SettingsPage.REMOTE_LAN -> RemoteLanPage(state, viewModel)
                SettingsPage.ARCHIVED -> ArchivedChatsPage()
                SettingsPage.LANGUAGE -> LanguagePage()
                SettingsPage.API -> ApiProvidersPage(state, viewModel)
                SettingsPage.PERFORMANCE -> performanceVm?.let {
                    PerformanceSettingsPage(it)
                }
            }
            SettingsTopFade(
                offsetPx = { contentFade.offsetPx },
                height = 36.dp,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

private fun pageTitleRes(page: SettingsPage): Int = when (page) {
    SettingsPage.PROFILE -> R.string.settings_my_profile
    SettingsPage.ASSISTANT -> R.string.settings_page_assistant
    SettingsPage.GENERAL -> R.string.settings_page_general
    SettingsPage.PROVIDERS -> R.string.settings_page_providers
    SettingsPage.ATTACHMENTS -> R.string.settings_page_attachments
    SettingsPage.VOICE -> R.string.settings_page_voice
    SettingsPage.MEDIA -> R.string.settings_page_media
    SettingsPage.INTERFACE -> R.string.settings_page_interface
    SettingsPage.PRIVACY -> R.string.settings_page_privacy
    SettingsPage.HARDWARE -> R.string.settings_page_hardware
    SettingsPage.EXTENSIONS -> R.string.settings_page_extensions
    SettingsPage.HTTPS_PROXY -> R.string.settings_page_proxy
    SettingsPage.REMOTE_LAN -> R.string.settings_page_remote_lan
    SettingsPage.ARCHIVED -> R.string.settings_archived_title
    SettingsPage.PERFORMANCE -> R.string.settings_page_performance
    SettingsPage.LANGUAGE -> R.string.settings_page_language
    SettingsPage.API -> R.string.settings_page_api
}

/**
 * The top three at the head of Settings (user, 2026-12-12):
 * My Profile (the person), My Assistant (the robot's personality,
 * active one named) and My Device (the hardware page). Simple
 * list rows in one group card, exactly like the sections below —
 * the three-card row was rejected on device (2026-12-13).
 */
@Composable
private fun SettingsTopThree(
    profile: UserProfile?,
    assistant: Pal?,
    agentMode: Boolean = false,
    onProfile: () -> Unit,
    onAssistant: () -> Unit,
    onDevice: () -> Unit,
) {
    Box(modifier = Modifier.padding(top = 16.dp)) {
        SettingsGroupCard {
            SettingsRow(
                R.drawable.ic_keyline_users,
                stringResource(R.string.settings_my_profile),
                profile?.displayName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.settings_my_profile_sub),
                onClick = onProfile,
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                modifier = Modifier.padding(start = 36.dp),
                color = hairlineColor(),
            )
            SettingsRow(
                R.drawable.ic_keyline_bot,
                stringResource(
                    if (agentMode) R.string.settings_my_agents
                    else R.string.settings_page_assistant,
                ),
                assistant?.let {
                    stringResource(R.string.settings_my_assistant_sub, it.name)
                } ?: stringResource(R.string.pals_create),
                onClick = onAssistant,
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                modifier = Modifier.padding(start = 36.dp),
                color = hairlineColor(),
            )
            SettingsRow(
                R.drawable.ic_keyline_smartphone,
                stringResource(R.string.settings_page_hardware),
                stringResource(
                    R.string.settings_my_device_sub,
                    DeviceProfile.deviceLabel,
                ),
                onClick = onDevice,
            )
        }
    }
}
