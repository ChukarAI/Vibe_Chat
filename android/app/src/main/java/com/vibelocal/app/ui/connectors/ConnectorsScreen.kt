package com.vibelocal.app.ui.connectors

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.data.ConnectorServer
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.vibelocal.app.data.DeviceTool
import kotlinx.coroutines.launch
import com.vibelocal.app.ui.common.EmptyHint
import com.vibelocal.app.ui.common.InfoBanner
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.TenderCard
import com.vibelocal.app.ui.common.bottomScrollFade
import com.vibelocal.app.ui.common.topScrollFade
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.hairlineColor

/**
 * Connectors (parity spec §2.10, route `/connectors`).
 *
 * Built-in tools (user, 2026-12-14): gallery, calendar,
 * contacts, browser/search, files, reminders, location/maps
 * and Gmail, each behind its own toggle (default off) and
 * permission. Browser is the one that leaves the device and
 * its card says so. Gmail has no OAuth account connected
 * yet and is labelled as such, never shown as connected.
 * MCP servers below remain
 * configuration only — no MCP runtime on the phone, always Off
 * with 0 tools, nothing faked.
 *
 * Card grid (user, 2026-12-14): the tender-fireant-6 product
 * form the Models Catalog already uses — logo centred on a
 * neutral disc, status dot in the top-right corner (green only when
 * truly connected: on AND permission granted; grey otherwise,
 * Gmail included until OAuth exists), and a full-width Connect
 * pill where the component has Download. A second tap
 * unfolds the detail inside the card itself — description,
 * status, switch and permission grant, nothing hidden, and
 * no second window below the row (user, 2026-12-15).
 */
@Composable
fun ConnectorsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ConnectorsViewModel = viewModel(factory = ConnectorsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ConnectorServer?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ConnectorServer?>(null) }
    var expandedTool by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedServer by rememberSaveable { mutableStateOf<String?>(null) }
    // The card currently revealed (the component's hover
    // state): first tap raises its Connect pill, second
    // tap unfolds the detail inside the card. One revealed card
    // across BOTH grids — revealing a server collapses the
    // tool card and vice versa, like one hovered card.
    var revealedTool by rememberSaveable { mutableStateOf<String?>(null) }
    var revealedServer by rememberSaveable { mutableStateOf<String?>(null) }

    // Toggling Phone control on needs two grants in sequence:
    // POST_NOTIFICATIONS (approval while backgrounded) first,
    // then the accessibility service in system Settings.
    // Launching both at once would bury the permission dialog
    // under Settings, so the second step waits for the first.
    var pendingAccessTool by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    // The runtime permission currently being asked for, and
    // the ones Android will no longer show a dialog for
    // (denied for good): re-asking those is a silent no-op,
    // so their button routes to system Settings instead.
    var pendingPermission by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var deniedPermissions by rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    val contextForSettings = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val asked = pendingPermission
        pendingPermission = null
        if (!granted && asked != null) {
            val activity = contextForSettings as? Activity
            val canAskAgain = activity
                ?.shouldShowRequestPermissionRationale(asked)
                ?: true
            if (!canAskAgain &&
                ContextCompat.checkSelfPermission(
                    contextForSettings,
                    asked,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                deniedPermissions = deniedPermissions + asked
            }
        }
        viewModel.refresh()
        val pending = pendingAccessTool
        pendingAccessTool = null
        if (pending == DeviceTool.PHONE.name &&
            !viewModel.hasPermission(DeviceTool.PHONE)
        ) {
            runCatching {
                contextForSettings.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                )
            }
        }
    }

    // All-files access is granted in system Settings; refresh
    // the rows when the user comes back from there.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val context = LocalContext.current
    val requestAccess: (DeviceTool) -> Unit = { tool ->
        val permission = viewModel.permissionFor(tool)
        when {
            // Denied for good: the dialog will not show
            // again, so send the user where the grant lives.
            permission != null && permission in deniedPermissions ->
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings
                                .ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + context.packageName),
                        ),
                    )
                }
            // All-files access exists on Android 11+ only;
            // older versions use the storage permission below.
            tool == DeviceTool.FILES &&
                Build.VERSION.SDK_INT >= 30 -> runCatching {
                    context.startActivity(
                        Intent(
                            Settings
                                .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + context.packageName),
                        ),
                    )
                }
            tool == DeviceTool.GMAIL -> Unit
            tool == DeviceTool.PHONE -> runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                )
            }
            else -> permission?.let {
                pendingPermission = it
                permissionLauncher.launch(it)
            }
        }
    }

    // One enable path for the card Connect pill and the detail
    // switch, so the permission sequence cannot drift apart.
    val setToolEnabled: (DeviceToolUiState, Boolean) -> Unit = { row, enabled ->
        viewModel.setDeviceToolEnabled(row.tool, enabled)
        if (enabled && viewModel.needsNotificationPermission(row.tool)) {
            // Approval notification first; accessibility
            // Settings (phone) follows from the result.
            pendingAccessTool =
                if (row.permissionGranted) null else row.tool.name
            pendingPermission = Manifest.permission.POST_NOTIFICATIONS
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (enabled && !row.permissionGranted) {
            requestAccess(row.tool)
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        BackTopBar(
            title = stringResource(R.string.connectors_title),
            onBack = onBack,
        )
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            // Bottom padding so the final row (the Add
            // connector button) scrolls fully clear of the
            // bottom edge instead of resting clipped against
            // it; the bottom fade melts cards scrolling under
            // that edge (user, 2026-12-15: bottom cut off).
            contentPadding = PaddingValues(bottom = 12.dp),
            modifier = Modifier.weight(1f)
                .topScrollFade(listState)
                .bottomScrollFade(listState)
                .padding(top = 4.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.connectors_device_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Two-column card grid, same form and margins as
            // the Models Catalog cards: 12 dp gutter, detail
            // unfolded inside the card, neighbour untouched.
            items(
                state.deviceTools.chunked(2),
                key = { row -> row.joinToString("+") { it.tool.name } },
            ) { rowTools ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    rowTools.forEach { row ->
                        val connected = row.tool != DeviceTool.GMAIL &&
                            row.enabled && row.permissionGranted
                        ConnectorCard(
                            iconRes = toolIconRes(row.tool),
                            title = stringResource(toolTitleRes(row.tool)),
                            status = stringResource(toolStatusRes(row)),
                            connected = connected,
                            // Connect until truly connected
                            // (on + permission), then
                            // Disconnect. Gmail has no OAuth
                            // yet, so its pill never claims a
                            // connection: it unfolds the detail
                            // inside the card, where the honest
                            // status and the toggle live.
                            // Connect takes the theme bubble
                            // pastel like Download; the rest
                            // stay neutral.
                            actionLabel = stringResource(
                                when {
                                    row.tool == DeviceTool.GMAIL ->
                                        R.string.hub_detail
                                    connected ->
                                        R.string.connectors_disconnect
                                    else ->
                                        R.string.connectors_connect
                                },
                            ),
                            actionFilled = !connected &&
                                row.tool != DeviceTool.GMAIL,
                            revealed = revealedTool == row.tool.name,
                            expanded = expandedTool == row.tool.name,
                            onTap = {
                                if (revealedTool != row.tool.name) {
                                    revealedTool = row.tool.name
                                    revealedServer = null
                                    expandedTool = null
                                    expandedServer = null
                                } else {
                                    expandedTool =
                                        if (expandedTool ==
                                            row.tool.name
                                        ) {
                                            null
                                        } else {
                                            row.tool.name
                                        }
                                }
                            },
                            onAction = {
                                if (row.tool == DeviceTool.GMAIL) {
                                    expandedTool =
                                        if (expandedTool ==
                                            row.tool.name
                                        ) {
                                            null
                                        } else {
                                            row.tool.name
                                        }
                                } else if (row.enabled &&
                                    !row.permissionGranted &&
                                    row.tool != DeviceTool.GMAIL
                                ) {
                                    // On but not connected yet:
                                    // Connect finishes the grant
                                    // instead of disconnecting.
                                    requestAccess(row.tool)
                                } else {
                                    setToolEnabled(row, !row.enabled)
                                }
                            },
                            detail = {
                                Column(
                                    verticalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            toolBodyRes(row.tool),
                                        ),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(
                                        verticalAlignment =
                                            Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                toolStatusRes(row),
                                            ),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = MaterialTheme
                                                .colorScheme
                                                .onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        VibeSwitch(
                                            checked = row.enabled,
                                            onCheckedChange = { enabled ->
                                                setToolEnabled(
                                                    row,
                                                    enabled,
                                                )
                                            },
                                        )
                                    }
                                    if (row.tool == DeviceTool.WEB) {
                                        var alwaysAllow by remember {
                                            mutableStateOf(
                                                viewModel.webAlwaysAllow,
                                            )
                                        }
                                        Row(
                                            verticalAlignment =
                                                Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier =
                                                    Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string
                                                            .connectors_web_always_allow,
                                                    ),
                                                    style = MaterialTheme
                                                        .typography.bodySmall,
                                                )
                                                Text(
                                                    text = stringResource(
                                                        R.string
                                                            .connectors_web_always_allow_body,
                                                    ),
                                                    style = MaterialTheme
                                                        .typography.bodySmall,
                                                    color = MaterialTheme
                                                        .colorScheme
                                                        .onSurfaceVariant,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            VibeSwitch(
                                                checked = alwaysAllow,
                                                onCheckedChange = {
                                                    alwaysAllow = it
                                                    viewModel
                                                        .setWebAlwaysAllow(it)
                                                },
                                            )
                                        }
                                    }
                                    if (row.tool ==
                                        DeviceTool.SMART_HOME
                                    ) {
                                        var haUrl by remember {
                                            mutableStateOf(
                                                viewModel.smartHomeUrl,
                                            )
                                        }
                                        var haToken by remember {
                                            mutableStateOf("")
                                        }
                                        var haStatus by remember {
                                            mutableStateOf("")
                                        }
                                        val scope =
                                            androidx.compose.runtime
                                                .rememberCoroutineScope()
                                        TextField(
                                            value = haUrl,
                                            onValueChange = {
                                                haUrl = it
                                            },
                                            label = {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .smart_home_url,
                                                    ),
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        )
                                        TextField(
                                            value = haToken,
                                            onValueChange = {
                                                haToken = it
                                            },
                                            label = {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .smart_home_token,
                                                    ),
                                                )
                                            },
                                            visualTransformation =
                                                androidx.compose.ui
                                                    .text.input
                                                    .PasswordVisualTransformation(),
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        )
                                        Row(
                                            horizontalArrangement =
                                                Arrangement
                                                    .spacedBy(8.dp),
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    viewModel
                                                        .saveSmartHome(
                                                            haUrl,
                                                            haToken,
                                                        )
                                                    haToken = ""
                                                    haStatus = "saved"
                                                },
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .common_save,
                                                    ),
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        haStatus =
                                                            viewModel
                                                                .testSmartHome()
                                                    }
                                                },
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .smart_home_test,
                                                    ),
                                                )
                                            }
                                        }
                                        if (haStatus.isNotBlank()) {
                                            Text(
                                                text = haStatus,
                                                style = MaterialTheme
                                                    .typography
                                                    .bodySmall,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                    if (row.tool == DeviceTool.PHONE) {
                                        var allowlist by remember {
                                            mutableStateOf(
                                                viewModel
                                                    .computerUseAllowlist,
                                            )
                                        }
                                        var live by remember {
                                            mutableStateOf(
                                                viewModel
                                                    .computerUseLive,
                                            )
                                        }
                                        Text(
                                            text = stringResource(
                                                R.string.cu_live_body,
                                            ),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = MaterialTheme
                                                .colorScheme
                                                .onSurfaceVariant,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        TextField(
                                            value = allowlist,
                                            onValueChange = {
                                                allowlist = it
                                            },
                                            label = {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .cu_allowlist,
                                                    ),
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        )
                                        Row(
                                            verticalAlignment =
                                                Alignment
                                                    .CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.cu_live,
                                                ),
                                                style = MaterialTheme
                                                    .typography
                                                    .bodySmall,
                                                modifier = Modifier
                                                    .weight(1f),
                                            )
                                            VibeSwitch(
                                                checked = live,
                                                onCheckedChange = {
                                                    live = it
                                                    viewModel
                                                        .setComputerUseLive(
                                                            it, allowlist,
                                                        )
                                                },
                                            )
                                        }
                                        Row(
                                            verticalAlignment =
                                                Alignment
                                                    .CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string
                                                        .cu_screenshot_step,
                                                ),
                                                style = MaterialTheme
                                                    .typography
                                                    .bodySmall,
                                                modifier = Modifier
                                                    .weight(1f),
                                            )
                                            var shotStep by remember {
                                                mutableStateOf(
                                                    viewModel
                                                        .phoneUseScreenshotEachStep,
                                                )
                                            }
                                            VibeSwitch(
                                                checked = shotStep,
                                                onCheckedChange = {
                                                    shotStep = it
                                                    viewModel
                                                        .setPhoneUseScreenshotEachStep(
                                                            it,
                                                        )
                                                },
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment
                                                .CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.cu_bubble),
                                                style = MaterialTheme
                                                    .typography.bodySmall,
                                                modifier = Modifier
                                                    .weight(1f),
                                            )
                                            var bubble by remember {
                                                mutableStateOf(
                                                    viewModel
                                                        .phoneUseBubble)
                                            }
                                            VibeSwitch(
                                                checked = bubble,
                                                onCheckedChange = {
                                                    bubble = it
                                                    viewModel
                                                        .setPhoneUseBubble(it)
                                                },
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment
                                                .CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.cu_speed),
                                                style = MaterialTheme
                                                    .typography.bodySmall,
                                                modifier = Modifier
                                                    .weight(1f),
                                            )
                                            var speed by remember {
                                                mutableStateOf(
                                                    viewModel
                                                        .phoneUseSpeed)
                                            }
                                            TextButton(onClick = {
                                                speed = if (speed ==
                                                    "slow") "normal"
                                                else "slow"
                                                viewModel
                                                    .setPhoneUseSpeed(speed)
                                            }) {
                                                Text(stringResource(
                                                    if (speed == "slow")
                                                        R.string
                                                            .cu_speed_slow
                                                    else R.string
                                                        .cu_speed_normal))
                                            }
                                        }
                                        val puStatus by viewModel
                                            .phoneUseStatus
                                            .collectAsStateWithLifecycle()
                                        Text(
                                            text = stringResource(
                                                R.string.cu_status,
                                                puStatus),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = MaterialTheme
                                                .colorScheme
                                                .onSurfaceVariant,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.cu_privacy),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = MaterialTheme
                                                .colorScheme
                                                .onSurfaceVariant,
                                        )
                                        val puContext = LocalContext.current
                                        Row(modifier = Modifier
                                            .fillMaxWidth()) {
                                            TextButton(
                                                onClick = {
                                                    viewModel.undoPhoneUse()
                                                },
                                                modifier = Modifier
                                                    .weight(1f),
                                            ) {
                                                Text(stringResource(
                                                    R.string.cu_undo))
                                            }
                                            TextButton(
                                                onClick = {
                                                    val send = Intent(
                                                        Intent.ACTION_SEND)
                                                        .setType("text/plain")
                                                        .putExtra(
                                                            Intent.EXTRA_TEXT,
                                                            viewModel
                                                                .phoneUseReport())
                                                    puContext.startActivity(
                                                        Intent.createChooser(
                                                            send, null))
                                                },
                                                modifier = Modifier
                                                    .weight(1f),
                                            ) {
                                                Text(stringResource(
                                                    R.string
                                                        .cu_report_share))
                                            }
                                        }
                                        if (live) {
                                            TextButton(
                                                onClick = {
                                                    live = false
                                                    viewModel
                                                        .setComputerUseLive(
                                                            false,
                                                            allowlist,
                                                        )
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth(),
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .cron_stop,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                    if (row.enabled &&
                                        !row.permissionGranted &&
                                        row.tool != DeviceTool.GMAIL
                                    ) {
                                        TextButton(
                                            onClick = {
                                                requestAccess(row.tool)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                stringResource(
                                                    if (row.tool ==
                                                        DeviceTool.PHONE ||
                                                        (row.tool ==
                                                            DeviceTool
                                                                .FILES &&
                                                            Build.VERSION
                                                                .SDK_INT >=
                                                            30) ||
                                                        viewModel
                                                            .permissionFor(
                                                                row.tool,
                                                            ) in
                                                            deniedPermissions
                                                    ) {
                                                        R.string
                                                            .connectors_open_settings
                                                    } else {
                                                        R.string
                                                            .connectors_grant_permission
                                                    },
                                                ),
                                            )
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowTools.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (state.jobs.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.cron_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(state.jobs, key = { it.id }) { job ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${job.time} · ${job.title}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (job.lastResult.isNotBlank()) {
                                Text(
                                    text = job.lastResult.take(160),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        TextButton(onClick = {
                            viewModel.cancelJob(job.id)
                        }) {
                            Text(stringResource(R.string.cron_stop))
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.connectors_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                InfoBanner(
                    text = stringResource(R.string.connectors_no_runtime),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (state.servers.isEmpty()) {
                item {
                    EmptyHint(stringResource(R.string.connectors_empty))
                }
            } else {
                // MCP servers in the same card form. No runtime
                // on the phone, so the dot is always grey and
                // the pill unfolds the detail inside the card
                // instead of faking a connection.
                items(
                    state.servers.chunked(2),
                    key = { row -> row.joinToString("+") { it.id } },
                ) { rowServers ->
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        rowServers.forEach { server ->
                            ConnectorCard(
                                iconRes = R.drawable.ic_keyline_plug,
                                brandLogo = false,
                                title = server.name,
                                status = stringResource(
                                    R.string.connectors_tools,
                                ),
                                connected = false,
                                // No runtime: the pill unfolds
                                // the detail inside the card, it
                                // does not connect anything.
                                actionLabel = stringResource(
                                    R.string.hub_detail,
                                ),
                                actionFilled = false,
                                revealed = revealedServer ==
                                    server.id,
                                expanded = expandedServer ==
                                    server.id,
                                onTap = {
                                    if (revealedServer != server.id) {
                                        revealedServer = server.id
                                        revealedTool = null
                                        expandedServer = null
                                        expandedTool = null
                                    } else {
                                        expandedServer =
                                            if (expandedServer ==
                                                server.id
                                            ) {
                                                null
                                            } else {
                                                server.id
                                            }
                                    }
                                },
                                onAction = {
                                    expandedServer =
                                        if (expandedServer ==
                                            server.id
                                        ) {
                                            null
                                        } else {
                                            server.id
                                        }
                                },
                                detail = {
                                    Column(
                                        verticalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = server.command,
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string
                                                    .connectors_tools,
                                            ),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = MaterialTheme
                                                .colorScheme
                                                .onSurfaceVariant,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(
                                            verticalAlignment =
                                                Alignment
                                                    .CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string
                                                        .connectors_new_chats,
                                                ),
                                                style = MaterialTheme
                                                    .typography
                                                    .bodySmall,
                                                modifier = Modifier
                                                    .weight(1f),
                                            )
                                            Spacer(
                                                Modifier.width(8.dp),
                                            )
                                            VibeSwitch(
                                                checked =
                                                    server
                                                        .enabledForNewChats,
                                                onCheckedChange = {
                                                    viewModel
                                                        .setEnabledForNewChats(
                                                            server,
                                                            it,
                                                        )
                                                },
                                            )
                                        }
                                        Row(
                                            horizontalArrangement =
                                                Arrangement
                                                    .spacedBy(8.dp),
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    editing = server
                                                },
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .common_edit,
                                                    ),
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    deleting = server
                                                },
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string
                                                            .common_delete,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowServers.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            // Add connector lives inside the scroll, as the
            // final item: pinned below the list it drew a
            // hard horizontal boundary across the page and
            // the cards scrolling under it were cut mid-card
            // against the button row (user, 2026-12-15).
            item {
                VibePrimaryButton(
                    onClick = { creating = true },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(stringResource(R.string.connectors_add)) }
            }
        }
    }

    val draft = editing ?: if (creating) {
        ConnectorServer(
            id = viewModel.newServerId(),
            name = "",
            command = "",
            arguments = "",
            envText = "",
            enabledForNewChats = true,
        )
    } else {
        null
    }
    if (draft != null) {
        ConnectorEditDialog(
            server = draft,
            onDismiss = { editing = null; creating = false },
            onSave = { saved ->
                viewModel.saveServer(saved)
                editing = null
                creating = false
            },
        )
    }
    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.connectors_delete_title)) },
            text = { Text(stringResource(R.string.connectors_delete_body, server.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteServer(server)
                    deleting = null
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/**
 * One connector card: the tender-fireant-6 component with
 * its hover behaviour (see TenderCard) — fixed 254 dp card,
 * logo centred in the tall image area, name and one muted
 * status line under it, status dot top-right (green only
 * when truly connected, grey otherwise, functional colours
 * in every theme). The Connect pill starts clipped below
 * the card edge; the first tap shrinks the logo area and
 * raises it, the second tap unfolds the detail inside
 * this same card.
 * Connect takes the exact theme bubble pastel with
 * on-bubble text, like Download; Disconnect stays neutral.
 */
@Composable
private fun ConnectorCard(
    iconRes: Int,
    title: String,
    status: String,
    connected: Boolean,
    actionLabel: String,
    actionFilled: Boolean,
    revealed: Boolean,
    expanded: Boolean,
    onTap: () -> Unit,
    onAction: () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    brandLogo: Boolean = true,
) {
    // Dark contrast: the soft card is #2A2A2A and the plain
    // surface #232323, so a surface disc / Disconnect pill
    // nearly vanished into the card (1.09:1). In dark the
    // neutral pieces step up to surfaceVariant #3A3A3A
    // (1.26:1 separation, hairline on top); light keeps the
    // white disc on the #F7F7F7 card as before.
    val neutral = if (LocalVibeDark.current) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.surface
    }
    TenderCard(
        revealed = revealed,
        expanded = expanded,
        detail = detail,
        onTap = onTap,
        modifier = modifier,
        connected = connected,
        dotDescription = status,
        logo = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(84.dp)
                    .background(neutral, CircleShape)
                    .border(0.5.dp, hairlineColor(), CircleShape),
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = if (brandLogo) {
                        Color.Unspecified
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(48.dp),
                )
            }
        },
        title = title,
        subtitle = status,
    ) {
        Surface(
            onClick = onAction,
            shape = CircleShape,
            color = if (actionFilled) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                neutral
            },
            // Hairline always: in the black theme the
            // filled pill is #2C2C2E on the #2A2A2A
            // card (1.03:1) and its edge disappeared.
            border = BorderStroke(0.5.dp, hairlineColor()),
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.bodyLarge
                        .copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                    color = if (actionFilled) {
                        MaterialTheme.colorScheme
                            .onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

private fun toolIconRes(tool: DeviceTool): Int = when (tool) {
    // Real product logos, vector only (SVG sources in
    // each drawable header). Grid is our own ChukarAI
    // mark; cron has no Google Clock logo SVG, so it
    // uses a vector clock face in Google Clock colours.
    DeviceTool.GALLERY -> R.drawable.ic_connector_gallery
    DeviceTool.CALENDAR -> R.drawable.ic_connector_calendar
    DeviceTool.CONTACTS -> R.drawable.ic_connector_contacts
    DeviceTool.WEB -> R.drawable.ic_connector_web
    DeviceTool.FILES -> R.drawable.ic_connector_files
    DeviceTool.REMINDERS -> R.drawable.ic_connector_reminders
    DeviceTool.LOCATION -> R.drawable.ic_connector_location
    DeviceTool.GMAIL -> R.drawable.ic_connector_gmail
    DeviceTool.PHONE -> R.drawable.ic_connector_phone_use
    DeviceTool.GRID -> R.drawable.ic_connector_grid
    DeviceTool.CRON -> R.drawable.ic_connector_cron
    DeviceTool.SMART_HOME -> R.drawable.ic_connector_smart_home
}

private fun toolTitleRes(tool: DeviceTool): Int = when (tool) {
    DeviceTool.GALLERY -> R.string.connectors_gallery_title
    DeviceTool.CALENDAR -> R.string.connectors_calendar_title
    DeviceTool.CONTACTS -> R.string.connectors_contacts_title
    DeviceTool.WEB -> R.string.connectors_web_title
    DeviceTool.FILES -> R.string.connectors_files_title
    DeviceTool.REMINDERS -> R.string.connectors_reminders_title
    DeviceTool.LOCATION -> R.string.connectors_location_title
    DeviceTool.GMAIL -> R.string.connectors_gmail_title
    DeviceTool.PHONE -> R.string.connectors_phone_title
    DeviceTool.GRID -> R.string.connectors_grid_title
    DeviceTool.CRON -> R.string.cron_title
    DeviceTool.SMART_HOME -> R.string.connectors_smart_home_title
}

private fun toolBodyRes(tool: DeviceTool): Int = when (tool) {
    DeviceTool.GALLERY -> R.string.connectors_gallery_body
    DeviceTool.CALENDAR -> R.string.connectors_calendar_body
    DeviceTool.CONTACTS -> R.string.connectors_contacts_body
    DeviceTool.WEB -> R.string.connectors_web_body
    DeviceTool.FILES -> R.string.connectors_files_body
    DeviceTool.REMINDERS -> R.string.connectors_reminders_body
    DeviceTool.LOCATION -> R.string.connectors_location_body
    DeviceTool.GMAIL -> R.string.connectors_gmail_body
    DeviceTool.PHONE -> R.string.connectors_phone_body
    DeviceTool.GRID -> R.string.connectors_grid_body
    DeviceTool.CRON -> R.string.cron_body
    DeviceTool.SMART_HOME -> R.string.connectors_smart_home_body
}

private fun toolStatusRes(row: DeviceToolUiState): Int =
    if (row.tool == DeviceTool.GMAIL) {
        R.string.connectors_tool_not_connected
    } else if (row.enabled && row.permissionGranted) {
        R.string.connectors_tool_ready
    } else if (row.enabled) {
        R.string.connectors_tool_needs_permission
    } else {
        R.string.connectors_tool_off
    }

@Composable
private fun ConnectorEditDialog(
    server: ConnectorServer,
    onDismiss: () -> Unit,
    onSave: (ConnectorServer) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(server.name) }
    var command by rememberSaveable { mutableStateOf(server.command) }
    var args by rememberSaveable { mutableStateOf(server.arguments) }
    var env by rememberSaveable { mutableStateOf(server.envText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (server.name.isBlank()) {
                    stringResource(R.string.connectors_create_title)
                } else {
                    stringResource(R.string.connectors_edit_title)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.connectors_field_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text(stringResource(R.string.connectors_field_command)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = args,
                    onValueChange = { args = it },
                    label = { Text(stringResource(R.string.connectors_field_args)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = env,
                    onValueChange = { env = it },
                    label = { Text(stringResource(R.string.connectors_field_env)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && command.isNotBlank(),
                onClick = {
                    onSave(server.copy(name = name, command = command, arguments = args, envText = env))
                },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
