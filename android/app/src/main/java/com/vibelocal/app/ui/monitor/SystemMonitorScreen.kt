package com.vibelocal.app.ui.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.ui.batteryIconRes
import com.vibelocal.app.data.format
import com.vibelocal.app.ui.common.KeyValueRow
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.topScrollFade
import com.vibelocal.app.util.formatBytes
import kotlin.math.roundToInt

/**
 * System Monitor (parity spec §2.12, route `/system-monitor`): the
 * phone's own info — device, CPU, memory, battery, connectivity,
 * Bluetooth, USB. Every value is real and measured on-device (see
 * SystemMonitorViewModel); anything the device does not report
 * hides its row instead of showing a bare n/a. Live values
 * refresh every 5 s; static values are
 * read once. The column scrolls: the full screen is far taller than
 * one phone viewport.
 */
@Composable
fun SystemMonitorScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SystemMonitorViewModel = viewModel(factory = SystemMonitorViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Sampler runs only while someone can see it.
    androidx.compose.runtime.DisposableEffect(viewModel) {
        viewModel.setVisible("monitor", true)
        onDispose { viewModel.setVisible("monitor", false) }
    }
    val permissionNeeded = stringResource(R.string.monitor_permission_needed)
    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .topScrollFade(scrollState)
            .verticalScroll(scrollState)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackTopBar(
            title = stringResource(R.string.monitor_title),
            onBack = onBack,
        )
        SectionCard(
            title = stringResource(R.string.monitor_device_title),
            iconRes = R.drawable.ic_keyline_smartphone,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_device_name),
                state.deviceName,
            )
            KeyValueRow(
                stringResource(R.string.monitor_android),
                state.androidVersion,
            )
            KeyValueRow(
                stringResource(R.string.monitor_chipset),
                state.chipset,
                valueDetail = state.chipsetCodename,
            )
            state.cpuModel?.let { cpuModel ->
                KeyValueRow(
                    stringResource(R.string.monitor_cpu_model),
                    cpuModel,
                )
            }
            KeyValueRow(
                stringResource(R.string.monitor_cores),
                state.cpuCores.toString(),
            )
            state.displaySize?.let { displaySize ->
                KeyValueRow(
                    stringResource(R.string.monitor_display),
                    displaySize,
                )
            }
            state.refreshRates?.let { rates ->
                val maxHz = rates.maxHz?.roundToInt()
                val currentHz = rates.currentHz?.roundToInt()
                val value = when {
                    maxHz != null && currentHz != null && maxHz > currentHz ->
                        stringResource(
                            R.string.display_refresh_max_now,
                            maxHz, currentHz,
                        )
                    maxHz != null -> "$maxHz Hz"
                    currentHz != null -> "$currentHz Hz"
                    else -> null
                }
                value?.let {
                    KeyValueRow(
                        stringResource(R.string.monitor_refresh),
                        it,
                    )
                }
            }
            KeyValueRow(
                stringResource(R.string.monitor_thermal),
                stringResource(thermalStatusLabelRes(state.thermalStatus)) +
                    (state.thermalCelsius?.let { " · " + state.temperatureUnit.format(it) } ?: ""),
            )
        }
        SectionCard(
            title = stringResource(R.string.monitor_cpu_title),
            iconRes = R.drawable.ic_keyline_cpu,
        ) {
            state.cpuPercent?.let { cpuPercent ->
                KeyValueRow(
                    stringResource(R.string.monitor_cpu_app),
                    "%.2f%%".format(java.util.Locale.US, cpuPercent),
                )
            }
            Text(
                text = stringResource(R.string.monitor_cpu_app_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // GPU model only when the probe reported one; GPU
            // usage has no public Android API, so no row at all
            // instead of a permanent "not reported".
            state.gpuModel?.takeIf { it.isNotBlank() }?.let { gpuModel ->
                KeyValueRow(
                    stringResource(R.string.monitor_gpu_model),
                    gpuModel,
                )
            }
        }
        SectionCard(
            title = stringResource(R.string.monitor_engine_title),
            iconRes = R.drawable.ic_keyline_cpu,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_engine_name),
                state.engineName
                    ?: stringResource(R.string.monitor_engine_none),
            )
            state.engineDevice?.let { engineDevice ->
                KeyValueRow(
                    stringResource(R.string.monitor_engine_device),
                    engineDevice,
                )
            }
            state.engineDeviceNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SectionCard(
            title = stringResource(R.string.monitor_ram_title),
            iconRes = R.drawable.ic_keyline_circuit_board,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_ram_used),
                stringResource(R.string.units_mb, state.ramUsedMb.toInt()) +
                    " / " + stringResource(R.string.units_mb, state.ramTotalMb.toInt()),
            )
            KeyValueRow(
                stringResource(R.string.monitor_ram_percent),
                "%.2f%%".format(java.util.Locale.US, state.ramPercent),
            )
            if (state.storageTotalBytes > 0) {
                KeyValueRow(
                    stringResource(R.string.monitor_storage),
                    stringResource(
                        R.string.monitor_storage_value,
                        formatBytes(state.storageFreeBytes),
                        formatBytes(state.storageTotalBytes),
                    ),
                )
            }
        }
        SectionCard(
            title = stringResource(R.string.monitor_battery_title),
            iconRes = batteryIconRes(state.batteryPercent, state.batteryCharging),
        ) {
            state.batteryPercent?.let { batteryPercent ->
                KeyValueRow(
                    stringResource(R.string.monitor_battery),
                    "$batteryPercent%",
                )
            }
            KeyValueRow(
                stringResource(R.string.monitor_charging),
                if (state.batteryCharging) {
                    stringResource(R.string.common_yes)
                } else {
                    stringResource(R.string.common_no)
                },
            )
            state.batteryTempCelsius?.let { batteryTempCelsius ->
                KeyValueRow(
                    stringResource(R.string.monitor_battery_temp),
                    state.temperatureUnit.format(batteryTempCelsius),
                )
            }
            state.batteryHealth?.let { batteryHealth ->
                KeyValueRow(
                    stringResource(R.string.monitor_battery_health),
                    stringResource(batteryHealth),
                )
            }
        }
        SectionCard(
            title = stringResource(R.string.monitor_connectivity_title),
            iconRes = R.drawable.ic_keyline_wifi,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_wifi),
                if (state.wifiEnabled) {
                    stringResource(R.string.settings_option_on)
                } else {
                    stringResource(R.string.settings_option_off)
                },
            )
            // Connection rows only while connected (or when the
            // SSID needs a permission the app never asks for
            // silently); Wi-Fi off shows just the Off row above.
            if (state.wifiEnabled) {
                when {
                    state.wifiSsidPermissionNeeded -> KeyValueRow(
                        stringResource(R.string.monitor_wifi_ssid),
                        permissionNeeded,
                    )
                    else -> state.wifiSsid?.let { ssid ->
                        KeyValueRow(
                            stringResource(R.string.monitor_wifi_ssid),
                            ssid,
                        )
                    }
                }
                state.wifiIp?.let { wifiIp ->
                    KeyValueRow(
                        stringResource(R.string.monitor_wifi_ip),
                        wifiIp,
                    )
                }
                state.wifiRssiDbm?.let { wifiRssiDbm ->
                    KeyValueRow(
                        stringResource(R.string.monitor_wifi_signal),
                        "%d dBm".format(java.util.Locale.US, wifiRssiDbm),
                    )
                }
                state.wifiLinkSpeedMbps?.let { wifiLinkSpeedMbps ->
                    KeyValueRow(
                        stringResource(R.string.monitor_wifi_speed),
                        "%d Mbps".format(java.util.Locale.US, wifiLinkSpeedMbps),
                    )
                }
                state.wifiBand?.let { wifiBand ->
                    KeyValueRow(
                        stringResource(R.string.monitor_wifi_band),
                        wifiBand,
                    )
                }
            }
            KeyValueRow(
                stringResource(R.string.monitor_grid_coordinator),
                state.gridCoordinator,
            )
        }
        SectionCard(
            title = stringResource(R.string.monitor_bluetooth_title),
            iconRes = R.drawable.ic_keyline_bluetooth,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_bt),
                when {
                    !state.btPermitted -> permissionNeeded
                    state.btEnabled == true -> stringResource(R.string.settings_option_on)
                    state.btEnabled == false -> stringResource(R.string.settings_option_off)
                    else -> stringResource(R.string.settings_option_off)
                },
            )
            if (state.btPermitted && state.btEnabled == true) {
                state.btName?.let { btName ->
                    KeyValueRow(
                        stringResource(R.string.monitor_bt_name),
                        btName,
                    )
                }
                state.btPairedCount?.let { btPairedCount ->
                    KeyValueRow(
                        stringResource(R.string.monitor_bt_paired),
                        btPairedCount.toString(),
                    )
                }
            }
        }
        SectionCard(
            title = stringResource(R.string.monitor_usb_title),
            iconRes = R.drawable.ic_keyline_plug,
        ) {
            KeyValueRow(
                stringResource(R.string.monitor_usb_connected),
                if (state.usbConnected) {
                    stringResource(R.string.common_yes)
                } else {
                    stringResource(R.string.common_no)
                },
            )
            if (state.usbConnected) {
                KeyValueRow(
                    stringResource(R.string.monitor_usb_mode),
                    usbModeName(state.usbFunction),
                )
                state.usbVoltageVolts?.let { usbVoltageVolts ->
                    KeyValueRow(
                        stringResource(R.string.monitor_usb_voltage),
                        "%.2f V".format(java.util.Locale.US, usbVoltageVolts),
                    )
                }
                when {
                    state.usbCurrentMa != null -> KeyValueRow(
                        stringResource(R.string.monitor_usb_current),
                        "%d mA".format(java.util.Locale.US, state.usbCurrentMa),
                    )
                    !state.batteryCharging -> KeyValueRow(
                        stringResource(R.string.monitor_usb_current),
                        stringResource(R.string.monitor_not_charging),
                    )
                }
            }
            KeyValueRow(
                stringResource(R.string.monitor_usb_devices),
                state.usbDeviceCount.toString(),
            )
            if (state.usbDeviceNames.isNotEmpty()) {
                KeyValueRow(
                    stringResource(R.string.monitor_usb_device_names),
                    state.usbDeviceNames.joinToString(", "),
                )
            }
        }
        Text(
            text = stringResource(R.string.monitor_poll_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * USB mode from the raw USB_STATE function string. The function can
 * be a comma list (e.g. "mtp,adb"), so each case is a contains-check.
 * Null means the device reported no function: charging only.
 */
@Composable
private fun usbModeName(function: String?): String = when {
    function == null -> stringResource(R.string.monitor_usb_mode_charging)
    "mtp" in function -> stringResource(R.string.monitor_usb_mode_mtp)
    "ptp" in function -> stringResource(R.string.monitor_usb_mode_ptp)
    "midi" in function -> stringResource(R.string.monitor_usb_mode_midi)
    "rndis" in function -> stringResource(R.string.monitor_usb_mode_tether)
    "accessory" in function -> stringResource(R.string.monitor_usb_mode_accessory)
    else -> stringResource(R.string.monitor_usb_mode_unknown)
}
