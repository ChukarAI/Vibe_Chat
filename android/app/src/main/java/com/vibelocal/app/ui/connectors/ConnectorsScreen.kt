package com.vibelocal.app.ui.connectors

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import com.vibelocal.app.ui.common.EmptyHint
import com.vibelocal.app.ui.common.InfoBanner
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.VibePrimaryButton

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

    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        BackTopBar(
            title = stringResource(R.string.connectors_title),
            onBack = onBack,
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).padding(top = 4.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.connectors_device_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.deviceTools, key = { it.tool.name }) { row ->
                SectionCard(
                    iconRes = when (row.tool) {
                        DeviceTool.GALLERY -> R.drawable.ic_keyline_image
                        DeviceTool.CALENDAR -> R.drawable.ic_keyline_calendar
                        DeviceTool.CONTACTS -> R.drawable.ic_keyline_users
                        DeviceTool.WEB -> R.drawable.ic_keyline_globe
                        DeviceTool.FILES -> R.drawable.ic_keyline_folder
                        DeviceTool.REMINDERS -> R.drawable.ic_keyline_bell
                        DeviceTool.LOCATION -> R.drawable.ic_keyline_map_pin
                        DeviceTool.GMAIL -> R.drawable.ic_keyline_mail
                        DeviceTool.PHONE -> R.drawable.ic_keyline_smartphone
                    },
                    title = stringResource(
                        when (row.tool) {
                            DeviceTool.GALLERY ->
                                R.string.connectors_gallery_title
                            DeviceTool.CALENDAR ->
                                R.string.connectors_calendar_title
                            DeviceTool.CONTACTS ->
                                R.string.connectors_contacts_title
                            DeviceTool.WEB ->
                                R.string.connectors_web_title
                            DeviceTool.FILES ->
                                R.string.connectors_files_title
                            DeviceTool.REMINDERS ->
                                R.string.connectors_reminders_title
                            DeviceTool.LOCATION ->
                                R.string.connectors_location_title
                            DeviceTool.GMAIL ->
                                R.string.connectors_gmail_title
                            DeviceTool.PHONE ->
                                R.string.connectors_phone_title
                        },
                    ),
                ) {
                    Text(
                        text = stringResource(
                            when (row.tool) {
                                DeviceTool.GALLERY ->
                                    R.string.connectors_gallery_body
                                DeviceTool.CALENDAR ->
                                    R.string.connectors_calendar_body
                                DeviceTool.CONTACTS ->
                                    R.string.connectors_contacts_body
                                DeviceTool.WEB ->
                                    R.string.connectors_web_body
                                DeviceTool.FILES ->
                                    R.string.connectors_files_body
                                DeviceTool.REMINDERS ->
                                    R.string.connectors_reminders_body
                                DeviceTool.LOCATION ->
                                    R.string.connectors_location_body
                                DeviceTool.GMAIL ->
                                    R.string.connectors_gmail_body
                                DeviceTool.PHONE ->
                                    R.string.connectors_phone_body
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(
                                if (row.tool == DeviceTool.GMAIL) {
                                    R.string.connectors_tool_not_connected
                                } else if (row.enabled &&
                                    row.permissionGranted
                                ) {
                                    R.string.connectors_tool_ready
                                } else if (row.enabled) {
                                    R.string.connectors_tool_needs_permission
                                } else {
                                    R.string.connectors_tool_off
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(16.dp))
                        VibeSwitch(
                            checked = row.enabled,
                            onCheckedChange = { enabled ->
                                viewModel.setDeviceToolEnabled(
                                    row.tool,
                                    enabled,
                                )
                                if (enabled &&
                                    viewModel.needsNotificationPermission(
                                        row.tool,
                                    )
                                ) {
                                    // Approval notification first;
                                    // accessibility Settings (phone)
                                    // follows from the result.
                                    pendingAccessTool =
                                        if (row.permissionGranted) {
                                            null
                                        } else {
                                            row.tool.name
                                        }
                                    pendingPermission =
                                        Manifest.permission
                                            .POST_NOTIFICATIONS
                                    permissionLauncher.launch(
                                        Manifest.permission
                                            .POST_NOTIFICATIONS,
                                    )
                                } else if (enabled &&
                                    !row.permissionGranted
                                ) {
                                    requestAccess(row.tool)
                                }
                            },
                        )
                    }
                    if (row.enabled && !row.permissionGranted &&
                        row.tool != DeviceTool.GMAIL
                    ) {
                        TextButton(
                            onClick = { requestAccess(row.tool) },
                        ) {
                            Text(
                                stringResource(
                                    if (row.tool == DeviceTool.PHONE ||
                                        (row.tool == DeviceTool.FILES &&
                                            Build.VERSION.SDK_INT >= 30) ||
                                        viewModel.permissionFor(
                                            row.tool,
                                        ) in deniedPermissions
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
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.connectors_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                items(state.servers, key = { it.id }) { server ->
                    SectionCard(
                        title = server.name,
                        iconRes = R.drawable.ic_keyline_plug,
                    ) {
                        Text(
                            text = server.command,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = stringResource(R.string.connectors_tools),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.connectors_new_chats),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(16.dp))
                            VibeSwitch(
                                checked = server.enabledForNewChats,
                                onCheckedChange = { viewModel.setEnabledForNewChats(server, it) },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editing = server }) {
                                Text(stringResource(R.string.common_edit))
                            }
                            TextButton(onClick = { deleting = server }) {
                                Text(stringResource(R.string.common_delete))
                            }
                        }
                    }
                }
            }
        }
        VibePrimaryButton(
            onClick = { creating = true },
            modifier = Modifier.padding(top = 8.dp),
        ) { Text(stringResource(R.string.connectors_add)) }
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
