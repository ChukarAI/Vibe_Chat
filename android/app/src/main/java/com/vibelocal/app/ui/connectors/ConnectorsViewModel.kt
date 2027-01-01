package com.vibelocal.app.ui.connectors

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.data.ConnectorServer
import com.vibelocal.app.core.ScheduledJob
import com.vibelocal.app.data.DeviceTool
import com.vibelocal.app.data.ComputerUseSession
import com.vibelocal.app.data.ScheduledJobStore
import com.vibelocal.app.data.HomeAssistantClient
import com.vibelocal.app.data.HomeAssistantStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One built-in connector tool row: toggle + permission state. */
data class DeviceToolUiState(
    val tool: DeviceTool,
    val enabled: Boolean,
    val permissionGranted: Boolean,
)

data class ConnectorsUiState(
    val servers: List<ConnectorServer> = emptyList(),
    val deviceTools: List<DeviceToolUiState> = emptyList(),
    val jobs: List<ScheduledJob> = emptyList(),
)

class ConnectorsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(ConnectorsUiState())
    val state: StateFlow<ConnectorsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.update {
            it.copy(
                jobs = ScheduledJobStore.list(container.prefs),
                deviceTools = DeviceTool.entries.map { tool ->
                    DeviceToolUiState(
                        tool = tool,
                        enabled = container.deviceTools.isEnabled(tool),
                        permissionGranted =
                            container.deviceTools.hasPermission(tool),
                    )
                },
            )
        }
        viewModelScope.launch {
            _state.update { it.copy(servers = container.connectors.list()) }
        }
    }

    fun setDeviceToolEnabled(tool: DeviceTool, enabled: Boolean) {
        container.deviceTools.setEnabled(tool, enabled)
        refresh()
    }

    fun permissionFor(tool: DeviceTool): String? =
        container.deviceTools.permissionFor(tool)

    fun hasPermission(tool: DeviceTool): Boolean =
        container.deviceTools.hasPermission(tool)

    /** Phone/web approval happens on a notification while
     * backgrounded, so their toggles ask for it up front. */
    fun needsNotificationPermission(tool: DeviceTool): Boolean =
        container.deviceTools.needsNotificationPermission(tool)

    val webAlwaysAllow: Boolean
        get() = container.prefs.connectorWebAlwaysAllow

    fun setWebAlwaysAllow(on: Boolean) {
        container.prefs.connectorWebAlwaysAllow = on
        refresh()
    }

    val computerUseLive: Boolean get() = ComputerUseSession.live
    val computerUseAllowlist: String
        get() = container.prefs.computerUseAllowlist

    fun setComputerUseLive(live: Boolean, allowlist: String) {
        container.prefs.computerUseAllowlist = allowlist
        if (live) {
            ComputerUseSession.activate(
                container.appContext,
                allowlist.split(",").toSet(),
            )
        } else {
            ComputerUseSession.stop(container.appContext)
        }
        refresh()
    }

    val phoneUseScreenshotEachStep: Boolean
        get() = container.prefs.phoneUseScreenshotEachStep

    fun setPhoneUseScreenshotEachStep(on: Boolean) {
        container.prefs.phoneUseScreenshotEachStep = on
        refresh()
    }

    val phoneUseBubble: Boolean
        get() = container.prefs.phoneUseBubbleEnabled
    fun setPhoneUseBubble(on: Boolean) {
        container.prefs.phoneUseBubbleEnabled = on
        refresh()
    }
    val phoneUseSpeed: String get() = container.prefs.phoneUseSpeed
    fun setPhoneUseSpeed(speed: String) {
        container.prefs.phoneUseSpeed = speed
        ComputerUseSession.speed = speed
        refresh()
    }
    val phoneUseStatus get() = ComputerUseSession.status
    fun phoneUseReport(): String = ComputerUseSession.report()
    fun undoPhoneUse(): String = ComputerUseSession.undoLast()

    val smartHomeUrl: String
        get() = HomeAssistantStore.url(container.appContext)
    val smartHomeConfigured: Boolean
        get() = HomeAssistantStore.isConfigured(container.appContext)

    fun saveSmartHome(url: String, token: String) {
        HomeAssistantStore.save(container.appContext, url, token)
        refresh()
    }

    /** Real connection test: list entities, count them. */
    suspend fun testSmartHome(): String = withContext(Dispatchers.IO) {
        runCatching {
            val n = HomeAssistantClient(container.appContext)
                .entities().size
            "OK: $n"
        }.getOrElse { it.message ?: "failed" }
    }

    fun cancelJob(id: String) {
        ScheduledJobStore.remove(
            container.appContext, container.prefs, id,
        )
        refresh()
    }

    fun saveServer(server: ConnectorServer) {
        viewModelScope.launch {
            container.connectors.save(server)
            refresh()
        }
    }

    fun newServerId(): String = container.connectors.newId()

    fun setEnabledForNewChats(server: ConnectorServer, enabled: Boolean) {
        saveServer(server.copy(enabledForNewChats = enabled))
    }

    fun deleteServer(server: ConnectorServer) {
        viewModelScope.launch {
            container.connectors.delete(server.id)
            refresh()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                ConnectorsViewModel(app.container)
            }
        }
    }
}
