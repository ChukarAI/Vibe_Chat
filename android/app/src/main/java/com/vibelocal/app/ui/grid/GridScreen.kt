package com.vibelocal.app.ui.grid

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibelocal.app.R
import com.vibelocal.app.ui.common.ErrorBanner
import com.vibelocal.app.ui.common.InfoBanner
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.ShardPalette
import com.vibelocal.app.ui.theme.chartColors
import com.vibelocal.app.ui.theme.statusOkColor
import com.vibelocal.app.ui.theme.statusWarningColor
import com.vibelocal.app.ui.common.VibeCheckbox
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.VibeSlider
import com.vibelocal.app.ui.common.topScrollFade

@Composable
fun GridScreen(vm: GridViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        vm.onVisible()
        onDispose { vm.onHidden() }
    }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().topScrollFade(listState).padding(start = 12.dp, end = 12.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            BackTopBar(
                title = stringResource(R.string.grid_title),
                onBack = onBack,
            )
            Text(
                stringResource(R.string.grid_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // Keyed items: the conditional error banner used to shift
        // every following item's index, moving the cards'
        // rememberSaveable state (typed URL/key/params, expanded)
        // onto the wrong card or resetting it.
        state.error?.let { item(key = "error") { ErrorBanner(it) } }

        // Node mode: the simple status card leads — status, role
        // and loaded model are all a node needs to show.
        if (!state.hubMode) {
            item(key = "node_status") { NodeStatusCard(state) }
        }
        item(key = "setup") { SetupCard(state, vm) }
        item(key = "connection") { ConnectionCard(state, vm) }
        item(key = "devices") { DevicesCard(state, vm) }
        item(key = "api_providers") { ApiProvidersCard(state, vm) }
        item(key = "nearby") { NearbyCard(state, vm) }
        item(key = "transport_test") { TransportTestCard(state, vm) }
        item(key = "grid_chat") { GridChatCard(state, vm) }
        item(key = "worker") { WorkerCard(state, vm) }
        item(key = "planner") { PlannerCard(state, vm) }
        item(key = "jobs") { JobsCard(state, vm) }
        item(key = "submit") { SubmitCard(state, vm) }
        item(key = "coordinator") { CoordinatorCard(state, vm) }
        item {
            Text(
                stringResource(R.string.grid_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun ConnectionCard(state: GridUiState, vm: GridViewModel) {
    // Local text state: typing only updates the field (and a
    // prefs draft, so prefs-reading actions see it); normalize +
    // commit to state happens on blur or Connect.
    // Writing normalized state back on every keystroke used to
    // fight the cursor (e.g. "http://" appearing mid-type).
    var url by rememberSaveable { mutableStateOf(state.coordinator) }
    var key by rememberSaveable { mutableStateOf(state.key) }
    // External changes fill the fields: LAN discovery sets the
    // coordinator, starting a coordinator may auto-generate the
    // fleet key. The guards keep our own blur-commit (which
    // normalizes/trims) from rewriting what the user typed.
    LaunchedEffect(state.coordinator) {
        if (normalizeCoordinator(url) != state.coordinator) url = state.coordinator
    }
    LaunchedEffect(state.key) {
        if (key.trim() != state.key) key = state.key
    }
    // Commit on blur only after the field actually held focus:
    // an unfocused field must never overwrite an externally set
    // value (discovery URL, auto-generated key) with stale text.
    var urlFocused by remember { mutableStateOf(false) }
    var keyFocused by remember { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.grid_connection)) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; vm.setCoordinatorDraft(it) },
            label = { Text(stringResource(R.string.grid_coordinator_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().onFocusChanged {
                if (it.isFocused) {
                    urlFocused = true
                } else if (urlFocused) {
                    urlFocused = false
                    vm.setCoordinator(url)
                }
            },
        )
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; vm.setKeyDraft(it) },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            label = { Text(stringResource(R.string.grid_fleet_key)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().onFocusChanged {
                if (it.isFocused) {
                    keyFocused = true
                } else if (keyFocused) {
                    keyFocused = false
                    vm.setKey(key)
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            VibePrimaryButton(onClick = {
                vm.setCoordinator(url)
                vm.setKey(key)
                vm.refresh()
            }) { Text(stringResource(R.string.grid_connect)) }
            Text(
                if (state.connected) stringResource(R.string.grid_connected) else stringResource(R.string.grid_disconnected),
                color = if (state.connected) statusOkColor() else MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { vm.discoverCoordinators() },
                enabled = !state.discovering,
            ) { Text(stringResource(R.string.grid_discover)) }
            if (state.discovering) {
                Text(
                    stringResource(R.string.grid_discovering),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (state.discoverNote == "none") {
            Text(
                stringResource(R.string.grid_discovered_none),
                style = MaterialTheme.typography.bodySmall,
                color = statusWarningColor(),
            )
        }
        state.discoveredUrls.forEach { found ->
            OutlinedButton(
                onClick = {
                    vm.setCoordinator(found)
                    vm.setKey(key)
                    vm.refresh()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(found) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkerCard(state: GridUiState, vm: GridViewModel) {
    SectionCard(title = stringResource(R.string.grid_worker)) {
        Text(
            stringResource(R.string.grid_worker_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.grid_capabilities),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            GridUiState.CAPABILITY_OPTIONS.forEach { label ->
                FilterChip(
                    selected = label in state.capabilities,
                    onClick = { vm.toggleCapability(label) },
                    label = { Text(label, fontSize = 12.sp) },
                )
            }
        }
        Text(
            stringResource(R.string.grid_capabilities_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.grid_workers_label, state.workers),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        VibeSlider(
            value = state.workers.toFloat(),
            onValueChange = { vm.setWorkers(it.toInt()) },
            valueRange = 1f..16f,
            steps = 14,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VibePrimaryButton(
                onClick = { vm.startAgent() },
                enabled = !state.agentRunning && !state.busy,
            ) { Text(stringResource(R.string.grid_start_worker)) }
            OutlinedButton(
                onClick = { vm.stopAgent() },
                enabled = state.agentRunning && !state.busy,
            ) { Text(stringResource(R.string.grid_stop_worker)) }
        }
        if (state.agentRunning) {
            InfoBanner(stringResource(R.string.grid_worker_running, state.agentNodeId ?: "?"))
        }
    }
}

@Composable
private fun SetupSwitchRow(
    label: String,
    help: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                help,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.width(8.dp))
        VibeSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SetupCard(state: GridUiState, vm: GridViewModel) {
    // Local field state, written through on every change (the
    // connection card's pattern), so typing never fights state.
    var name by rememberSaveable { mutableStateOf(state.displayName) }
    SectionCard(title = stringResource(R.string.grid_setup)) {
        SetupSwitchRow(
            label = stringResource(R.string.grid_hub_mode),
            help = stringResource(
                if (state.hubMode) R.string.grid_hub_mode_help else R.string.grid_node_mode_help
            ),
            checked = state.hubMode,
            onCheckedChange = { vm.setHubMode(it) },
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; vm.setDisplayName(it) },
            label = { Text(stringResource(R.string.grid_display_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        SetupSwitchRow(
            label = stringResource(R.string.grid_wifi_approved),
            help = stringResource(R.string.grid_wifi_approved_help),
            checked = state.wifiApproved,
            onCheckedChange = { vm.setWifiApproved(it) },
        )
        SetupSwitchRow(
            label = stringResource(R.string.grid_always_on),
            help = stringResource(R.string.grid_always_on_help),
            checked = state.alwaysOn,
            onCheckedChange = { vm.setAlwaysOn(it) },
        )
        if (state.alwaysOn) {
            val context = androidx.compose.ui.platform.LocalContext.current
            if (state.batteryExempt) {
                Text(
                    stringResource(R.string.grid_battery_exempt_ok),
                    style = MaterialTheme.typography.bodySmall,
                    color = statusOkColor(),
                )
            } else {
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(
                            com.vibelocal.app.core.GridAlwaysOnReceiver
                                .batteryExemptIntent(context))
                    }
                    vm.refreshBatteryExempt()
                }) { Text(stringResource(R.string.grid_battery_exempt)) }
            }
            OutlinedButton(onClick = { vm.wifiTile() }) {
                Text(stringResource(R.string.grid_wifi_tile))
            }
            Text(
                stringResource(R.string.grid_wifi_tile_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SetupSwitchRow(
            label = stringResource(R.string.grid_always_ready),
            help = stringResource(R.string.grid_always_ready_help),
            checked = state.alwaysReady,
            onCheckedChange = { vm.setAlwaysReady(it) },
        )
    }
}

/**
 * Node mode's whole face: status, role, loaded model — big and
 * plain. The hub elsewhere does the controlling.
 */
@Composable
private fun NodeStatusCard(state: GridUiState) {
    val me = state.nodes.firstOrNull { it.id == state.agentNodeId }
    val loaded = me?.models?.firstOrNull { it.loaded }
    SectionCard(title = stringResource(R.string.grid_node_status)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_smartphone),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    state.displayName.ifEmpty { me?.label ?: stringResource(R.string.grid_node_status) },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(
                        if (state.agentRunning) R.string.grid_node_working else R.string.grid_node_waiting
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.agentRunning) statusOkColor() else statusWarningColor(),
                )
            }
            GuardBadge(
                text = stringResource(if (state.agentRunning) R.string.grid_online else R.string.grid_offline),
                color = if (state.agentRunning) statusOkColor() else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(
                R.string.grid_node_role,
                state.capabilities.takeIf { it.isNotEmpty() }?.joinToString(", ")
                    ?: me?.capabilities?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                    ?: stringResource(R.string.grid_node_role_auto),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            if (loaded != null) {
                stringResource(R.string.grid_node_loaded_model, loaded.name)
            } else {
                stringResource(R.string.grid_node_no_model)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Keyline icon for a device kind; old nodes without a kind are
 * guessed from their OS, anything else gets the grid mark. */
private fun deviceIconRes(node: GridNode): Int = when (node.deviceKind.lowercase()) {
    "phone", "smartphone", "mobile" -> R.drawable.ic_keyline_smartphone
    "pc", "desktop", "monitor", "computer" -> R.drawable.ic_keyline_monitor
    "laptop", "notebook" -> R.drawable.ic_keyline_laptop
    "server" -> R.drawable.ic_keyline_server
    "sensor", "iot", "esp32", "arduino" -> R.drawable.ic_keyline_sensor
    else -> when {
        node.os.contains("android", true) -> R.drawable.ic_keyline_smartphone
        node.os.isNotEmpty() -> R.drawable.ic_keyline_monitor
        else -> R.drawable.ic_keyline_grid_2x2
    }
}

/**
 * API providers: the external fallback for the chat model's
 * grid_run. Local devices always run first (enforced in
 * core/GridRouting.kt); a provider call still needs the user's
 * Allow in chat. Keys are write-only here — listed providers
 * show name/model/capabilities, never the key.
 */
@Composable
private fun ApiProvidersCard(state: GridUiState, vm: GridViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    var apiKey by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var capabilities by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.grid_api_providers)) {
        Text(
            stringResource(R.string.grid_api_providers_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        state.apiProviders.forEach { provider ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        provider.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        provider.model + " · " +
                            provider.capabilities.sorted()
                                .joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedButton(
                    onClick = { vm.removeApiProvider(provider) },
                ) {
                    Text(stringResource(R.string.grid_api_remove))
                }
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.grid_api_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = {
                Text(stringResource(R.string.grid_api_base_url))
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text(stringResource(R.string.grid_api_key)) },
            singleLine = true,
            visualTransformation =
                androidx.compose.ui.text.input
                    .PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text(stringResource(R.string.grid_api_model)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = capabilities,
            onValueChange = { capabilities = it },
            label = {
                Text(stringResource(R.string.grid_api_capabilities))
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (error) {
            Text(
                stringResource(R.string.grid_api_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        VibePrimaryButton(
            onClick = {
                error = !vm.addApiProvider(
                    name, baseUrl, apiKey, model, capabilities,
                )
                if (!error) {
                    name = ""; baseUrl = ""; apiKey = ""
                    model = ""; capabilities = ""
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.grid_api_add)) }
    }
}

@Composable
private fun DevicesCard(state: GridUiState, vm: GridViewModel) {
    var expandedId by rememberSaveable { mutableStateOf("") }
    SectionCard(title = stringResource(R.string.grid_devices)) {
        Text(
            stringResource(R.string.grid_devices_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.nodes.isEmpty()) {
            Text(
                stringResource(R.string.grid_no_nodes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        state.nodes.forEach { n ->
            val preferred = state.isPreferredNode(n)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (preferred) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable { vm.togglePreferredNode(n) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(deviceIconRes(n)),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        n.label,
                        fontWeight = if (preferred) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (preferred) {
                        GuardBadge(stringResource(R.string.grid_preferred_badge), MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (n.hubCapable) {
                        GuardBadge(stringResource(R.string.grid_hub_badge), MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                    }
                    GuardBadge(
                        text = stringResource(if (n.online) R.string.grid_online else R.string.grid_offline),
                        color = if (n.online) statusOkColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (n.paused.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        GuardBadge(
                            text = n.paused,
                            color = if (n.paused.contains("thermal", true)) MaterialTheme.colorScheme.error else statusWarningColor(),
                        )
                    }
                    if (n.hasLlm) {
                        Spacer(Modifier.width(6.dp))
                        GuardBadge("LLM :20129", MaterialTheme.colorScheme.primary)
                    }
                }
                if (n.capabilities.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 4.dp),
                    ) {
                        n.capabilities.forEach { cap ->
                            GuardBadge(cap, MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                val ram = if (n.memMb >= 1024) {
                    stringResource(R.string.grid_node_ram_gb, n.memMb / 1024.0)
                } else {
                    stringResource(R.string.grid_node_ram_mb, n.memMb)
                }
                val battery = if (n.batteryPct >= 0) {
                    " · " + stringResource(R.string.grid_node_battery, n.batteryPct) +
                        if (n.onBattery) {
                            " " + stringResource(R.string.grid_node_on_battery)
                        } else {
                            ""
                        }
                } else {
                    ""
                }
                val temp = if (n.tempC >= 0) " · ${n.tempC.toInt()}°C" else ""
                Text(
                    "${n.os}/${n.arch} · " +
                        stringResource(R.string.grid_node_cores, n.cores) +
                        " · $ram$battery$temp",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(
                        R.string.grid_node_speed,
                        "%.2f".format(java.util.Locale.US, n.speedFactor),
                        n.done,
                        n.failed,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Models on this device, by task. Loaded = resident
                // now; the rest load on demand, one at a time.
                n.models.forEach { m ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 3.dp),
                    ) {
                        Text(
                            if (m.task.isNotEmpty()) "${m.name} · ${m.task}" else m.name,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            m.alwaysReady -> GuardBadge(
                                stringResource(R.string.grid_model_always_ready),
                                statusOkColor(),
                            )
                            m.loaded -> GuardBadge(
                                stringResource(R.string.grid_model_loaded),
                                statusOkColor(),
                            )
                            else -> GuardBadge(
                                stringResource(R.string.grid_model_on_request),
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.sleeping) {
                        GuardBadge(stringResource(R.string.grid_node_sleeping), statusWarningColor())
                        Spacer(Modifier.width(6.dp))
                    }
                    if (n.running > 0) {
                        GuardBadge(stringResource(R.string.grid_node_running, n.running), MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (n.pendingCommands > 0) {
                        GuardBadge(stringResource(R.string.grid_node_pending, n.pendingCommands), statusWarningColor())
                        Spacer(Modifier.width(6.dp))
                    }
                    OutlinedButton(onClick = {
                        expandedId = if (expandedId == n.id) "" else n.id
                    }) { Text(stringResource(R.string.grid_node_control)) }
                }
                if (expandedId == n.id) NodeControls(n, vm)
            }
        }
        if (state.preferredNodeUuid.isNotEmpty()) {
            // Stored value is a UUID: show the device label when
            // it is listed, never the raw UUID.
            val label = state.preferredNode?.label
                ?: stringResource(R.string.grid_preferred_offline)
            Text(
                stringResource(R.string.grid_preferred_line, label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeControls(n: GridNode, vm: GridViewModel) {
    var model by rememberSaveable(n.id) { mutableStateOf("") }
    var url by rememberSaveable(n.id) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedTextField(
            value = model, onValueChange = { model = it }, singleLine = true,
            label = { Text(stringResource(R.string.grid_node_model_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { vm.nodeCommand(n, "load_model", model = model) }, enabled = model.isNotBlank()) {
                Text(stringResource(R.string.grid_node_load))
            }
            OutlinedButton(onClick = { vm.nodeCommand(n, "unload_model") }) {
                Text(stringResource(R.string.grid_node_unload))
            }
            OutlinedButton(onClick = { vm.nodeCommand(n, if (n.sleeping) "wake" else "sleep") }) {
                Text(stringResource(if (n.sleeping) R.string.grid_node_wake else R.string.grid_node_sleep))
            }
            OutlinedButton(onClick = { vm.nodeCommand(n, "restart") }) {
                Text(stringResource(R.string.grid_node_restart))
            }
            OutlinedButton(onClick = { vm.nodeTestTask(n) }) {
                Text(stringResource(R.string.grid_node_test))
            }
            OutlinedButton(onClick = { vm.nodeCommand(n, "remove") }) {
                Text(stringResource(R.string.grid_node_remove))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.grid_node_priority, n.priority), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { vm.nodeCommand(n, "set_priority", priority = n.priority - 1) }) { Text("-") }
            OutlinedButton(onClick = { vm.nodeCommand(n, "set_priority", priority = n.priority + 1) }) { Text("+") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("llm", "vision", "stt", "tts", "image_gen", "embed_rag").forEach { cap ->
                FilterChip(
                    selected = cap in n.capabilities,
                    onClick = {
                        val next = if (cap in n.capabilities) n.capabilities - cap else n.capabilities + cap
                        vm.nodeCommand(n, "set_capabilities", capabilities = next)
                    },
                    label = { Text(cap) },
                )
            }
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it }, singleLine = true,
            label = { Text(stringResource(R.string.grid_node_download_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { vm.nodeCommand(n, "download_model", model = model, url = url) },
            enabled = url.startsWith("https://"),
        ) { Text(stringResource(R.string.grid_node_download_load)) }
        if (n.logs.isNotEmpty()) {
            Text(stringResource(R.string.grid_node_logs), style = MaterialTheme.typography.labelMedium)
            n.logs.takeLast(8).forEach { line ->
                Text(line, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NearbyCard(state: GridUiState, vm: GridViewModel) {
    // Which BLE action waits on the permission grant: "scan" or
    // "advertise". The launcher result resumes it.
    var pendingAction by rememberSaveable { mutableStateOf("") }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants.isNotEmpty() && grants.values.all { it }
        if (granted) {
            when (pendingAction) {
                "scan" -> vm.startBleScan()
                "advertise" -> vm.setBleAdvertising(true)
            }
        } else {
            vm.blePermissionDenied(pendingAction)
        }
        pendingAction = ""
    }
    // Each action asks only for its own permission set: scanning
    // must not demand BLUETOOTH_ADVERTISE, advertising must not
    // demand BLUETOOTH_SCAN.
    fun withBlePermission(action: String, run: () -> Unit) {
        val has = when (action) {
            "scan" -> vm.bleHasScanPermissions()
            else -> vm.bleHasAdvertisePermissions()
        }
        if (has) {
            run()
        } else {
            pendingAction = action
            permissionLauncher.launch(
                when (action) {
                    "scan" -> vm.bleScanPermissions()
                    else -> vm.bleAdvertisePermissions()
                }
            )
        }
    }
    SectionCard(title = stringResource(R.string.grid_nearby)) {
        Text(
            stringResource(R.string.grid_nearby_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.bleScanning) {
                OutlinedButton(onClick = { vm.stopBleScan() }) {
                    Text(stringResource(R.string.grid_ble_stop_scan))
                }
                Text(
                    stringResource(R.string.grid_ble_scanning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                VibePrimaryButton(onClick = { withBlePermission("scan") { vm.startBleScan() } }) {
                    Text(stringResource(R.string.grid_ble_scan))
                }
            }
        }
        SetupSwitchRow(
            label = stringResource(R.string.grid_ble_advertise),
            help = stringResource(R.string.grid_ble_advertise_help),
            checked = state.bleAdvertising,
            onCheckedChange = { on ->
                if (on) {
                    withBlePermission("advertise") { vm.setBleAdvertising(true) }
                } else {
                    vm.setBleAdvertising(false)
                }
            },
        )
        if (state.bleAdvertising) {
            Text(
                stringResource(R.string.grid_ble_pairing_code, vm.ownBlePairingCode()),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.grid_ble_pairing_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        state.bleError?.let { err ->
            Text(
                if (err == "permission_denied") {
                    stringResource(R.string.grid_ble_permission_denied)
                } else {
                    err
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.bleDevices.isEmpty() && !state.bleScanning) {
            Text(
                stringResource(R.string.grid_ble_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        state.bleDevices.forEach { d ->
            val selected = d.address == state.bleSelectedAddress
            val paired = d.address in state.blePairedAddresses
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable { vm.selectBleDevice(d) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_bluetooth),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        d.displayName?.takeIf { it.isNotEmpty() }
                            ?: stringResource(R.string.grid_ble_unnamed),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (paired) {
                        GuardBadge(stringResource(R.string.grid_ble_paired), statusOkColor())
                    }
                }
                Text(
                    "${d.address} · ${d.rssi} dBm",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (selected) {
                    state.blePairingCode?.let { code ->
                        Text(
                            stringResource(R.string.grid_ble_pairing_code, code),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            stringResource(R.string.grid_ble_pairing_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (paired) {
                        Text(
                            stringResource(R.string.grid_ble_command_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        OutlinedButton(
                            onClick = { vm.bleNodeCommand(d.address, "wake") },
                            modifier = Modifier.padding(top = 6.dp),
                        ) { Text(stringResource(R.string.grid_ble_wake)) }
                    }
                    if (!paired) {
                        VibePrimaryButton(
                            onClick = { vm.confirmBlePairing(d.address) },
                            modifier = Modifier.padding(top = 6.dp),
                        ) { Text(stringResource(R.string.grid_ble_confirm_pairing)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportTestCard(state: GridUiState, vm: GridViewModel) {
    var host by rememberSaveable { mutableStateOf("") }
    SectionCard(title = stringResource(R.string.grid_transport_test)) {
        Text(
            stringResource(R.string.grid_transport_test_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text(stringResource(R.string.grid_transport_pc_ip)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        VibePrimaryButton(
            onClick = { vm.runTransportTest(host) },
            enabled = !state.transportRunning,
        ) {
            Text(
                stringResource(
                    if (state.transportRunning) R.string.grid_transport_running
                    else R.string.grid_transport_run
                )
            )
        }
        if (state.transportLog.isNotEmpty()) {
            Text(
                state.transportLog,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun GridChatCard(state: GridUiState, vm: GridViewModel) {
    var prompt by rememberSaveable { mutableStateOf("") }
    SectionCard(title = stringResource(R.string.grid_chat)) {
        Text(
            stringResource(R.string.grid_chat_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            label = { Text(stringResource(R.string.grid_chat_prompt)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        // Sending never waits for earlier Grid chats: they run
        // concurrently on the remote device and share its speed.
        VibePrimaryButton(
            onClick = { vm.sendGridChat(prompt); prompt = "" },
            enabled = prompt.isNotBlank(),
        ) { Text(stringResource(R.string.grid_chat_send)) }
        state.chatEntries.forEach { entry ->
            Text(
                entry.prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            when (entry.phase) {
                GridChatPhase.SUBMITTING -> Text(
                    stringResource(R.string.grid_chat_submitting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                GridChatPhase.WAITING -> Text(
                    stringResource(
                        R.string.grid_chat_waiting,
                        entry.jobId ?: "…",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                GridChatPhase.FAILED -> Text(
                    stringResource(
                        R.string.grid_chat_failed,
                        entry.error ?: "?",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                GridChatPhase.TIMED_OUT -> Text(
                    stringResource(R.string.grid_chat_timeout),
                    style = MaterialTheme.typography.bodySmall,
                    color = statusWarningColor(),
                )
                GridChatPhase.DONE, GridChatPhase.IDLE -> Unit
            }
            entry.answer?.let { answer ->
                Text(
                    answer,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun GuardBadge(text: String, color: Color) {
    // The text sits on a 14% tint of itself. In the light theme the
    // tinted background pulls the full-strength colour below 4.5:1
    // (error 3.78, muted 3.98, ok 4.14, yellow primary 4.09), so the
    // text is darkened 15% toward black there — worst pair 4.93:1.
    // Dark pairs pass as-is (worst 4.56:1) and are left alone.
    // 12 sp Medium: the old 10 sp sat below the app's 12 sp UI floor.
    val textColor = if (LocalVibeDark.current) {
        color
    } else {
        Color(color.red * 0.85f, color.green * 0.85f, color.blue * 0.85f)
    }
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        color = textColor,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlannerCard(state: GridUiState, vm: GridViewModel) {
    var expanded by remember { mutableStateOf(false) }
    var ctxText by rememberSaveable { mutableStateOf(state.planContext.toString()) }
    SectionCard(title = stringResource(R.string.grid_planner)) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = state.planModel,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.grid_model)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                GridUiState.MOE_MODELS.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(m) },
                        onClick = { vm.setPlanModel(m); expanded = false },
                    )
                }
            }
        }
        OutlinedTextField(
            value = ctxText,
            onValueChange = {
                ctxText = it
                it.toIntOrNull()?.let { c -> vm.setPlanContext(c) }
            },
            label = { Text(stringResource(R.string.grid_context)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        VibePrimaryButton(onClick = { vm.planMoe() }, enabled = !state.busy) {
            Text(stringResource(R.string.grid_plan_button))
        }
        state.plan?.let { plan ->
            Text(
                stringResource(
                    R.string.grid_plan_summary,
                    plan.routedExperts, plan.expertsPerToken,
                    "%.1f".format(java.util.Locale.US, plan.estDecodeTps), "%.2f".format(java.util.Locale.US, plan.estSpeedup),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            // Expert shard allocation bar.
            val colorOf = remember(plan) {
                val map = mutableMapOf<String, Color>()
                plan.shards.forEach { s ->
                    map.getOrPut(s.nodeId) { ShardPalette[map.size % ShardPalette.size] }
                }
                map
            }
            Row(modifier = Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(6.dp))) {
                plan.shards.forEach { s ->
                    val span = (s.expertEnd - s.expertStart).coerceAtLeast(0)
                    if (span > 0) {
                        Box(
                            modifier = Modifier
                                .weight(span.toFloat())
                                .height(26.dp)
                                .background(
                                    (colorOf[s.nodeId] ?: MaterialTheme.colorScheme.primary).copy(
                                        alpha = if (s.role == "host_paging") 0.45f else 1f
                                    )
                                )
                        )
                    }
                }
            }
            plan.shards.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Box(
                        Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(3.dp))
                            .background(colorOf[s.nodeId] ?: MaterialTheme.colorScheme.primary)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.nodeName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "experts ${s.expertStart}..${s.expertEnd} · ${s.sizeMb.toInt()} MB",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    GuardBadge(
                        s.role,
                        when (s.role) {
                            "backbone" -> MaterialTheme.colorScheme.primary
                            "host_paging" -> statusWarningColor()
                            else -> chartColors()[0]
                        },
                    )
                }
            }
            if (plan.draftNodes.isNotEmpty()) {
                Text(
                    stringResource(R.string.grid_draft_nodes, plan.draftNodes.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            plan.warnings.forEach { w ->
                // Stroke icon, not the "⚠" text glyph: one icon set
                // everywhere (spec §4.0), and the glyph renders
                // inconsistently across fonts.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_triangle_alert),
                        contentDescription = null,
                        tint = statusWarningColor(),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        w,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusWarningColor(),
                    )
                }
            }
        }
    }
}

/** Localised job status; unknown coordinator states show raw. */
@Composable
private fun jobStatusLabel(status: String): String = when (status) {
    "done" -> stringResource(R.string.grid_job_status_done)
    "failed" -> stringResource(R.string.grid_job_status_failed)
    "cancelled" -> stringResource(R.string.grid_job_status_cancelled)
    "queued" -> stringResource(R.string.grid_job_status_queued)
    "running" -> stringResource(R.string.grid_job_status_running)
    else -> status
}

@Composable
private fun JobsCard(state: GridUiState, vm: GridViewModel) {
    SectionCard(title = stringResource(R.string.grid_jobs)) {
        if (state.jobs.isEmpty()) {
            Text(stringResource(R.string.grid_no_jobs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.jobs.forEach { j ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${j.id} · ${j.kind}${if (j.replicate) " ×2" else ""}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(8.dp))
                    GuardBadge(
                        jobStatusLabel(j.status),
                        when (j.status) {
                            "done" -> statusOkColor()
                            "failed" -> MaterialTheme.colorScheme.error
                            "cancelled" -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> statusWarningColor()
                        },
                    )
                }
                LinearProgressIndicator(
                    progress = { if (j.tasksTotal > 0) j.tasksDone.toFloat() / j.tasksTotal else 0f },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                )
                Text(
                    "${j.tasksDone}/${j.tasksTotal}" +
                        (if (j.etaSeconds > 0) {
                            " · " + stringResource(R.string.grid_job_eta, j.etaSeconds)
                        } else {
                            ""
                        }) +
                        (if (j.waiting.isNotEmpty()) " · ${j.waiting}" else "") +
                        (if (j.error.isNotEmpty()) " · ${j.error}" else ""),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (j.status == "done") {
                    OutlinedButton(onClick = { vm.fetchArtifact(j.id) }) {
                        Text(stringResource(R.string.grid_result), fontSize = 12.sp)
                    }
                    if (state.artifactJobId == j.id) {
                        state.artifactText?.let { txt ->
                            Text(txt, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (j.status == "queued" || j.status == "running") {
                    OutlinedButton(onClick = { vm.cancelJob(j.id) }) {
                        Text(stringResource(R.string.grid_cancel), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubmitCard(state: GridUiState, vm: GridViewModel) {
    var kindExpanded by remember { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf("primes") }
    var params by rememberSaveable { mutableStateOf("limit=1000000") }
    var input by rememberSaveable { mutableStateOf("") }
    var verify by rememberSaveable { mutableStateOf(false) }
    var replicate by rememberSaveable { mutableStateOf(false) }
    var priority by rememberSaveable { mutableStateOf(0f) }
    val kinds = listOf("primes", "mandelbrot", "moe_distributed", "wordcount", "llm_batch", "vision_batch", "embed_batch")

    SectionCard(title = stringResource(R.string.grid_submit)) {
        ExposedDropdownMenuBox(expanded = kindExpanded, onExpandedChange = { kindExpanded = it }) {
            OutlinedTextField(
                value = kind,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.grid_kind)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = kindExpanded) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = kindExpanded, onDismissRequest = { kindExpanded = false }) {
                kinds.forEach { k ->
                    DropdownMenuItem(text = { Text(k) }, onClick = {
                        kind = k
                        params = when (k) {
                            "primes" -> "limit=1000000"
                            "mandelbrot" -> "width=1280 height=720 max_iter=800"
                            "moe_distributed" -> "model_id=OLMoE-1B-7B-0924-Instruct context=4096"
                            else -> ""
                        }
                        kindExpanded = false
                    })
                }
            }
        }
        OutlinedTextField(
            value = params,
            onValueChange = { params = it },
            label = { Text(stringResource(R.string.grid_params)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (kind in listOf("wordcount", "llm_batch", "vision_batch", "embed_batch")) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(stringResource(R.string.grid_input_text)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (kind == "llm_batch") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VibeCheckbox(checked = verify, onCheckedChange = { verify = it })
                Text(stringResource(R.string.grid_verify_mode), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            VibeCheckbox(checked = replicate, onCheckedChange = { replicate = it })
            Text(stringResource(R.string.grid_replicate), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.grid_priority, priority.toInt()), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        VibeSlider(value = priority, onValueChange = { priority = it }, valueRange = 0f..10f, steps = 9)
        VibePrimaryButton(
            onClick = { vm.submitJob(kind, params, input, verify, replicate, priority.toInt()) },
            enabled = !state.busy,
        ) { Text(stringResource(R.string.grid_submit_button)) }
        state.submitStatus?.let { InfoBanner(it) }
    }
}

@Composable
private fun CoordinatorCard(state: GridUiState, vm: GridViewModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var addr by rememberSaveable { mutableStateOf("0.0.0.0:7900") }
    var protect by rememberSaveable { mutableStateOf(true) }
    SectionCard(title = stringResource(R.string.grid_coordinator_mode)) {
        OutlinedButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) stringResource(R.string.grid_hide) else stringResource(R.string.grid_show))
        }
        if (expanded) {
            Text(
                stringResource(R.string.grid_coordinator_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = addr,
                onValueChange = { addr = it },
                label = { Text(stringResource(R.string.grid_listen_addr)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                VibeCheckbox(checked = protect, onCheckedChange = { protect = it })
                Text(stringResource(R.string.grid_protect_artifacts), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VibePrimaryButton(
                    onClick = { vm.startCoordinator(addr, protect) },
                    enabled = !state.coordinatorRunning && !state.busy,
                ) { Text(stringResource(R.string.grid_start_coordinator)) }
                OutlinedButton(
                    onClick = { vm.stopCoordinator() },
                    enabled = state.coordinatorRunning && !state.busy,
                ) { Text(stringResource(R.string.grid_stop_coordinator)) }
            }
            if (state.coordinatorRunning) {
                InfoBanner(stringResource(R.string.grid_coordinator_running, state.coordinatorPort ?: 0))
                state.coordinatorLanUrl?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}