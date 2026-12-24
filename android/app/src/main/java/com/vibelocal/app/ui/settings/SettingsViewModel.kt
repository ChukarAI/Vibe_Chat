package com.vibelocal.app.ui.settings

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.LanWorkerController
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.QUICK_REACTIONS
import com.vibelocal.app.core.decodeManualOrder
import com.vibelocal.app.core.encodeManualOrder
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.data.ChatBackgroundSettings
import com.vibelocal.app.data.SurfaceEffect
import com.vibelocal.app.data.AppPrefs
import com.vibelocal.app.data.AvatarSize
import com.vibelocal.app.data.ChatFontSize
import com.vibelocal.app.data.DataDirManager
import com.vibelocal.app.data.GenerationSettings
import com.vibelocal.app.data.LauncherIcon
import com.vibelocal.app.data.PipoSize
import com.vibelocal.app.data.SttModel
import com.vibelocal.app.data.TemperatureUnit
import com.vibelocal.app.data.ThemeMode
import com.vibelocal.app.data.VoiceModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val defaultNgl: Int = 0,
    val defaultCtx: Int = AppPrefs.DEFAULT_CTX,
    val draftModelPath: String? = null,
    /** Pro speculative decoding controls. */
    val proMode: Boolean = false,
    val speculativeEnabled: Boolean = false,
    val draftLength: Int = 4,
    val draftBackend: String = "cpu",
    val defaultBackendOverride: String = "",
    val defaultMmprojPath: String? = null,
    val defaultEmbedding: Boolean = false,
    val models: List<ModelFile> = emptyList(),
    val generationPreset: GenerationSettings = GenerationSettings.DEFAULT,
    val stripThink: Boolean = true,
    val hfToken: String = "",
    val idleTimeoutSecs: Int = AppPrefs.DEFAULT_IDLE_TIMEOUT,
    val remoteHost: String = AppPrefs.DEFAULT_REMOTE_HOST,
    val remoteToken: String = "",
    val showMemoryUsage: Boolean = false,
    /** Snapdragon Hexagon NPU use (default on when detected). */
    val npuEnabled: Boolean = true,
    // Advanced load defaults (null = llama-server default).
    val defaultNBatch: Int? = null,
    val defaultNUbatch: Int? = null,
    val defaultNThreads: Int? = null,
    val defaultMlock: String? = null,
    val defaultMmap: String? = null,
    val defaultFlashAttn: String? = null,
    val defaultCacheTypeK: String? = null,
    val defaultCacheTypeV: String? = null,
    val lanState: LanWorkerController.LanWorkerState = LanWorkerController.LanWorkerState(),
    val dataDirPath: String = "",
    val modelsDirPath: String = "",
    /** Current models folder (path, origin, usable or not). */
    val modelsFolder: DataDirManager.ModelsFolderInfo? = null,
    /** A folder pick that could not be used (shown under the Models row). */
    val folderError: String? = null,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    /** App accent colour (Settings → Customization). */
    val accentColor: AccentColor = AccentColor.SILVER,
    /** Temperature display unit (Settings → Customization). */
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    /** Floating-surface material (Settings -> Customization). */
    val surfaceEffect: SurfaceEffect = SurfaceEffect.GLASS,
    /** Chat bubble fill: theme gradient (default) or flat. */
    val bubbleGradient: Boolean = true,
    /** Diameter of the circle PIPO lives in (Customization). */
    val pipoSize: PipoSize = PipoSize.MEDIUM,
    /** Chat background dressing (Settings -> Customization). */
    val chatBackground: ChatBackgroundSettings = ChatBackgroundSettings(),
    /** Temperature ring ceiling °C (Settings → Customization). */
    val tempRingCeilingCelsius: Int = 45,
    val appVersion: String = "?",
    val attachmentsEnabled: Boolean = true,
    /** Image-count limit per message; 0 = unlimited. */
    val attachmentImageLimit: Int = 5,
    /** Resize cap for attached images (long edge px); 0 = unlimited. */
    val attachmentResizeMaxDim: Int = 1024,
    val proxyUrl: String = "",
    /** Load the last used model on startup (Settings → General). */
    val preloadLastModel: Boolean = false,
    /** False while the native library failed to load (HTTP fallback). */
    val nativeAvailable: Boolean = false,
    /** Piper voices found in the models folder's "Text to speech" subfolder. */
    val voiceModels: List<VoiceModel> = emptyList(),
    /** Selected voice model path (null = none). */
    val activeVoiceModelPath: String? = null,
    /** Read each assistant reply aloud automatically. */
    val voiceAutoRead: Boolean = false,
    /** Display path of the "Text to speech" subfolder. */
    val voiceFolderDisplay: String = "",
    /** Whisper GGML models found in the models folder's "Speech to text" subfolder. */
    val sttModels: List<SttModel> = emptyList(),
    /** Selected speech-to-text model path (null = none). */
    val activeSttModelPath: String? = null,
    /** Online (system/Google) speech recognition; OFF = local only. */
    val onlineSpeechRecognition: Boolean = true,
    /** Display path of the "Speech to text" subfolder. */
    val sttFolderDisplay: String = "",
    /** Temperature warning in chat (Settings → General, default ON). */
    val tempWarningEnabled: Boolean = true,
    /** Assistant avatar size (Settings → Customization). */
    val avatarSize: AvatarSize = AvatarSize.MEDIUM,
    /** Chat font size in sp (Settings → Customization). */
    val chatFontSizeSp: Float = ChatFontSize.MEDIUM.bodySp,
    /** Double-tap a reply to like it (Settings → Customization → Reactions). */
    val doubleTapLikeEnabled: Boolean = true,
    /** The emoji a double-tap attaches (one of the 7 fixed). */
    val doubleTapEmoji: String = "❤️",
    /** Skin tone for hand emoji, 0 = none, 1..5 light..dark. */
    val reactionSkinTone: Int = 0,
    /** Stored heart-colour setting: HEART_COLOUR_THEME or a heart. */
    val reactionHeartColour: String = com.vibelocal.app.core.HEART_COLOUR_THEME,
    /** Quick-row order: false = automatic, true = manual. */
    val reactionOrderManual: Boolean = false,
    /** The user's manual quick-row order. */
    val reactionManualOrder: List<String> = emptyList(),
    /** AI reactions (model trailing marker), default OFF. */
    val aiReactionsEnabled: Boolean = false,
    /** Saved API providers (Settings → API providers; same store Grid uses). */
    val apiProviders: List<com.vibelocal.app.core.GridApiProvider> = emptyList(),
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(
        SettingsUiState(
            defaultNgl = container.prefs.defaultNgl,
            defaultCtx = container.prefs.defaultCtx,
            draftModelPath = container.prefs.draftModelPath,
            proMode = container.prefs.proMode,
            speculativeEnabled = container.prefs.speculativeEnabled,
            draftLength = container.prefs.draftLength,
            draftBackend = container.prefs.draftBackend,
            defaultBackendOverride = container.prefs.defaultBackendOverride,
            defaultMmprojPath = container.prefs.defaultMmprojPath,
            defaultEmbedding = container.prefs.defaultEmbedding,
            generationPreset = GenerationSettings.fromJsonString(container.prefs.generationPresetJson),
            stripThink = container.prefs.stripThink,
            hfToken = container.prefs.hfToken,
            idleTimeoutSecs = container.prefs.idleTimeoutSecs,
            remoteHost = container.prefs.remoteHost,
            remoteToken = container.prefs.remoteToken,
            showMemoryUsage = container.prefs.showMemoryUsage,
            npuEnabled = container.prefs.npuEnabled,
            defaultNBatch = container.prefs.defaultNBatch,
            defaultNUbatch = container.prefs.defaultNUbatch,
            defaultNThreads = container.prefs.defaultNThreads,
            defaultMlock = container.prefs.defaultMlock,
            defaultMmap = container.prefs.defaultMmap,
            defaultFlashAttn = container.prefs.defaultFlashAttn,
            defaultCacheTypeK = container.prefs.defaultCacheTypeK,
            defaultCacheTypeV = container.prefs.defaultCacheTypeV,
            dataDirPath = container.dataDirs.dataDirPath,
            // Folder-derived fields start empty and land with
            // the async refresh() below — no disk scan here.
            themeMode = container.prefs.themeMode,
            accentColor = container.prefs.accentColor,
            temperatureUnit = container.prefs.temperatureUnit,
            surfaceEffect = container.prefs.surfaceEffect,
            bubbleGradient = container.prefs.bubbleGradient,
            pipoSize = container.prefs.pipoSize,
                chatBackground = container.prefs.chatBackground,
                tempRingCeilingCelsius = container.prefs.tempRingCeilingCelsius,
            appVersion = readAppVersion(container),
            attachmentsEnabled = container.prefs.attachmentsEnabled,
            attachmentImageLimit = container.prefs.attachmentImageLimit,
            attachmentResizeMaxDim = container.prefs.attachmentResizeMaxDim,
            proxyUrl = container.prefs.proxyUrl,
            preloadLastModel = container.prefs.preloadLastModel,
            nativeAvailable = container.repository.nativeAvailable,
            activeVoiceModelPath = container.prefs.activeVoiceModelPath,
            voiceAutoRead = container.prefs.voiceAutoRead,
            activeSttModelPath = container.prefs.activeSttModelPath,
            onlineSpeechRecognition = container.prefs.onlineSpeechRecognition,
            tempWarningEnabled = container.prefs.tempWarningEnabled,
            avatarSize = container.prefs.avatarSize,
            chatFontSizeSp = container.prefs.chatFontSizeSp,
            doubleTapLikeEnabled = container.prefs.doubleTapLikeEnabled,
            doubleTapEmoji = container.prefs.doubleTapEmoji,
            reactionSkinTone = container.prefs.reactionSkinTone,
            reactionHeartColour = container.prefs.reactionHeartColour,
            reactionOrderManual = container.prefs.reactionOrderManual,
            reactionManualOrder = decodeManualOrder(container.prefs.reactionManualOrder),
            aiReactionsEnabled = container.prefs.aiReactionsEnabled,
            apiProviders = com.vibelocal.app.core.parseGridApiProviders(container.prefs.gridApiProviders),
        ),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    // One IO lane for every folder scan this VM does, so a
    // refresh never races itself and never touches the main
    // thread. Settings opening used to run the GGUF, voice
    // and STT folder scans synchronously on main, twice
    // (constructor + refresh), during the drawer animation.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scanIo = Dispatchers.IO.limitedParallelism(1)
    private var refreshJob: Job? = null
    private var refreshPending = false
    private var refreshPendingClearError = true

    init {
        viewModelScope.launch {
            container.lanWorker.state.collect { lan ->
                _state.update { it.copy(lanState = lan) }
            }
        }
        refresh()
    }

    /** PIPO circle size (Settings -> Customization): persists;
     * the preview and the chat top bar follow the same pref. */
    fun setPipoSize(size: PipoSize) {
        container.prefs.pipoSize = size
        _state.update { it.copy(pipoSize = size) }
    }

    fun refreshModels() {
        viewModelScope.launch {
            val models = withContext(scanIo) {
                container.repository.listModels()
            }
            _state.update { it.copy(models = models) }
        }
    }

    /**
     * Persists a folder picked with the SAF folder picker. Returns
     * false (and shows an error under the Models row) when the folder
     * could not be used — nothing is persisted then.
     */
    fun useModelsFolder(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(scanIo) {
                container.dataDirs.useModelsFolder(uri)
            }
            refresh(clearFolderError = false)
            if (!ok) {
                // After refresh() is queued, so its folderError
                // reset cannot swallow this. The pending rerun
                // keeps the error: refresh preserves a set error
                // unless the folder actually changed hands.
                _state.update {
                    it.copy(folderError = container.appContext.getString(R.string.models_folder_pick_failed))
                }
            }
        }
    }

    /** Drops the custom models folder; the default precedence applies. */
    fun clearModelsFolder() {
        viewModelScope.launch {
            withContext(scanIo) { container.dataDirs.clearModelsFolder() }
            refresh()
        }
    }

    fun clearFolderError() {
        _state.update { it.copy(folderError = null) }
    }

    /**
     * Re-reads every preference (they can change on the Chat screen — the
     * strip-think switch, the draft model — or in the Models screen's
     * remote-server dialog). Called when the Settings screen is shown.
     */
    fun refresh(clearFolderError: Boolean = true) {
        // Coalesce bursts (constructor + destination effect on
        // first open): one scan runs, one rerun is queued if a
        // caller arrived mid-scan, so a folder change made
        // during the scan is never lost.
        if (refreshJob?.isActive == true) {
            refreshPending = true
            // A caller preserving the folder error wins over
            // one clearing it.
            refreshPendingClearError =
                refreshPendingClearError && clearFolderError
            return
        }
        refreshJob = viewModelScope.launch {
            var clearError = clearFolderError
            do {
                refreshPending = false
                refreshPendingClearError = true
                val snapshot = withContext(scanIo) { readSnapshot() }
                _state.update { current ->
                    snapshot.copy(
                        folderError = if (clearError) {
                            null
                        } else {
                            current.folderError
                        },
                        lanState = current.lanState,
                    )
                }
                clearError = refreshPendingClearError
            } while (refreshPending)
        }
    }

    /** Every preference + folder scan, on [scanIo]. The folder
     * info is resolved once and the display paths derived from
     * it; the old code resolved it three times per refresh. */
    private fun readSnapshot(): SettingsUiState {
        val folder = container.dataDirs.modelsFolderInfo()
        val folderBase = when (folder.state) {
            DataDirManager.ModelsFolderState.PERMISSION_NEEDED ->
                folder.fallbackPath ?: folder.displayPath
            else -> folder.displayPath
        }
        return _state.value.copy(
            defaultNgl = container.prefs.defaultNgl,
            defaultCtx = container.prefs.defaultCtx,
            draftModelPath = container.prefs.draftModelPath,
            proMode = container.prefs.proMode,
            speculativeEnabled = container.prefs.speculativeEnabled,
            draftLength = container.prefs.draftLength,
            draftBackend = container.prefs.draftBackend,
            defaultBackendOverride = container.prefs.defaultBackendOverride,
            defaultMmprojPath = container.prefs.defaultMmprojPath,
            defaultEmbedding = container.prefs.defaultEmbedding,
            models = container.repository.listModels(),
            generationPreset = GenerationSettings.fromJsonString(container.prefs.generationPresetJson),
            stripThink = container.prefs.stripThink,
            hfToken = container.prefs.hfToken,
            idleTimeoutSecs = container.prefs.idleTimeoutSecs,
            remoteHost = container.prefs.remoteHost,
            remoteToken = container.prefs.remoteToken,
            showMemoryUsage = container.prefs.showMemoryUsage,
            npuEnabled = container.prefs.npuEnabled,
            defaultNBatch = container.prefs.defaultNBatch,
            defaultNUbatch = container.prefs.defaultNUbatch,
            defaultNThreads = container.prefs.defaultNThreads,
            defaultMlock = container.prefs.defaultMlock,
            defaultMmap = container.prefs.defaultMmap,
            defaultFlashAttn = container.prefs.defaultFlashAttn,
            defaultCacheTypeK = container.prefs.defaultCacheTypeK,
            defaultCacheTypeV = container.prefs.defaultCacheTypeV,
            dataDirPath = container.dataDirs.dataDirPath,
            modelsDirPath = folderBase,
            modelsFolder = folder,
            themeMode = container.prefs.themeMode,
            accentColor = container.prefs.accentColor,
            temperatureUnit = container.prefs.temperatureUnit,
            surfaceEffect = container.prefs.surfaceEffect,
            bubbleGradient = container.prefs.bubbleGradient,
            pipoSize = container.prefs.pipoSize,
            chatBackground = container.prefs.chatBackground,
            tempRingCeilingCelsius = container.prefs.tempRingCeilingCelsius,
            attachmentsEnabled = container.prefs.attachmentsEnabled,
            attachmentImageLimit = container.prefs.attachmentImageLimit,
            attachmentResizeMaxDim = container.prefs.attachmentResizeMaxDim,
            proxyUrl = container.prefs.proxyUrl,
            preloadLastModel = container.prefs.preloadLastModel,
            nativeAvailable = container.repository.nativeAvailable,
            voiceModels = container.dataDirs.listVoiceModels(),
            activeVoiceModelPath = container.prefs.activeVoiceModelPath,
            voiceAutoRead = container.prefs.voiceAutoRead,
            onlineSpeechRecognition = container.prefs.onlineSpeechRecognition,
            activeSttModelPath = container.prefs.activeSttModelPath,
            voiceFolderDisplay = "$folderBase/" +
                DataDirManager.ModelCategory.TEXT_TO_SPEECH.folderName,
            sttModels = container.dataDirs.listSttModels(),
            sttFolderDisplay = "$folderBase/" +
                DataDirManager.ModelCategory.SPEECH_TO_TEXT.folderName,
            tempWarningEnabled = container.prefs.tempWarningEnabled,
            avatarSize = container.prefs.avatarSize,
            chatFontSizeSp = container.prefs.chatFontSizeSp,
            doubleTapLikeEnabled = container.prefs.doubleTapLikeEnabled,
            doubleTapEmoji = container.prefs.doubleTapEmoji,
            reactionSkinTone = container.prefs.reactionSkinTone,
            reactionHeartColour = container.prefs.reactionHeartColour,
            reactionOrderManual = container.prefs.reactionOrderManual,
            reactionManualOrder = decodeManualOrder(container.prefs.reactionManualOrder),
            aiReactionsEnabled = container.prefs.aiReactionsEnabled,
            apiProviders = com.vibelocal.app.core.parseGridApiProviders(container.prefs.gridApiProviders),
        )
    }

    // ------------------------------------------------------------ reactions

    /** Double-tap to like (Settings → Customization → Reactions). */
    fun setDoubleTapLikeEnabled(value: Boolean) {
        container.prefs.doubleTapLikeEnabled = value
        _state.update { it.copy(doubleTapLikeEnabled = value) }
    }

    /** The double-tap emoji: one of the 7 fixed; anything else is ignored. */
    fun setDoubleTapEmoji(emoji: String) {
        if (emoji !in QUICK_REACTIONS) return
        container.prefs.doubleTapEmoji = emoji
        _state.update { it.copy(doubleTapEmoji = emoji) }
    }

    /** Skin tone for hand emoji (0 = none, 1..5 light..dark). */
    fun setReactionSkinTone(index: Int) {
        val clean = index.coerceIn(0, 5)
        container.prefs.reactionSkinTone = clean
        _state.update { it.copy(reactionSkinTone = clean) }
    }

    /**
     * Heart colour for ❤️: HEART_COLOUR_THEME (follow the accent,
     * the default) or one of the HEART_COLOURS picked by hand;
     * anything else ignored.
     */
    fun setReactionHeartColour(heart: String) {
        if (heart != com.vibelocal.app.core.HEART_COLOUR_THEME &&
            heart !in com.vibelocal.app.core.HEART_COLOURS
        ) return
        container.prefs.reactionHeartColour = heart
        _state.update { it.copy(reactionHeartColour = heart) }
    }

    /** Quick-row order mode: false = automatic by usage, true = manual. */
    fun setReactionOrderManual(manual: Boolean) {
        container.prefs.reactionOrderManual = manual
        _state.update { it.copy(reactionOrderManual = manual) }
    }

    /** Moves one emoji in the manual quick-row order. The order is
     * completed with any missing fixed emoji (in fixed order) so the
     * row never loses one. */
    fun moveReactionInManualOrder(emoji: String, up: Boolean) {
        if (emoji !in QUICK_REACTIONS) return
        val order = _state.value.reactionManualOrder.toMutableList()
        val index = order.indexOf(emoji)
        if (index < 0) return
        val swap = if (up) index - 1 else index + 1
        if (swap !in order.indices) return
        order[index] = order[swap]
        order[swap] = emoji
        container.prefs.reactionManualOrder = encodeManualOrder(order)
        _state.update { it.copy(reactionManualOrder = order) }
    }

    /** Persists a whole manual quick-row order (drag-to-reorder
     * drop). Same prefs path as the arrow moves; an order that is
     * not exactly the fixed emoji set is ignored. */
    fun setReactionManualOrder(order: List<String>) {
        if (order.size != QUICK_REACTIONS.size || order.toSet() != QUICK_REACTIONS.toSet()) return
        container.prefs.reactionManualOrder = encodeManualOrder(order)
        _state.update { it.copy(reactionManualOrder = order) }
    }

    /** AI reactions (model trailing marker). Default OFF — see AppPrefs. */
    fun setAiReactionsEnabled(value: Boolean) {
        container.prefs.aiReactionsEnabled = value
        _state.update { it.copy(aiReactionsEnabled = value) }
    }

    /** Assistant avatar size (Settings → Customization). Applies on the
     * next visit to Chat (the chat screen re-reads prefs then). */
    fun setAvatarSize(size: AvatarSize) {
        container.prefs.avatarSize = size
        _state.update { it.copy(avatarSize = size) }
    }

    /**
     * Font size while the slider is being dragged: updates the
     * in-memory state (the slider's label/value) without writing
     * prefs on every tick — [setChatFontSizeSp] persists on
     * release. The preview frame's bubbles are empty, so there
     * is no in-frame size preview to update.
     */
    fun previewChatFontSizeSp(value: Float) {
        _state.update { it.copy(chatFontSizeSp = value) }
    }

    /** Font size (Settings → Customization): persists and updates state. */
    fun setChatFontSizeSp(value: Float) {
        container.prefs.chatFontSizeSp = value
        _state.update { it.copy(chatFontSizeSp = value) }
    }

    /** Re-reads the voice models (a .onnx dropped into Text to speech/ appears). */
    fun refreshVoiceModels() {
        viewModelScope.launch {
            val models = withContext(scanIo) {
                container.dataDirs.listVoiceModels()
            }
            _state.update { it.copy(voiceModels = models) }
        }
    }

    /** Selects the voice model the local engine will use when it lands. */
    fun setActiveVoiceModel(path: String?) {
        container.prefs.activeVoiceModelPath = path
        _state.update { it.copy(activeVoiceModelPath = path) }
    }

    /** Re-reads the STT models (a .bin dropped into Speech to text/ appears). */
    fun refreshSttModels() {
        viewModelScope.launch {
            val models = withContext(scanIo) {
                container.dataDirs.listSttModels()
            }
            _state.update { it.copy(sttModels = models) }
        }
    }

    /** Selects the speech-to-text model the local engine will use when it lands. */
    fun setActiveSttModel(path: String?) {
        container.prefs.activeSttModelPath = path
        _state.update { it.copy(activeSttModelPath = path) }
    }

    /** Temperature warning in chat (Settings → General). */
    fun setTempWarningEnabled(value: Boolean) {
        container.prefs.tempWarningEnabled = value
        _state.update { it.copy(tempWarningEnabled = value) }
    }

    /** Online speech recognition toggle (Settings -> Voice).
     * OFF = local STT models only, never a silent online fallback. */
    fun setOnlineSpeechRecognition(value: Boolean) {
        container.prefs.onlineSpeechRecognition = value
        _state.update { it.copy(onlineSpeechRecognition = value) }
    }

    /** Read each assistant reply aloud automatically when it arrives. */
    fun setVoiceAutoRead(value: Boolean) {
        container.prefs.voiceAutoRead = value
        _state.update { it.copy(voiceAutoRead = value) }
    }

    fun setPreloadLastModel(value: Boolean) {
        container.prefs.preloadLastModel = value
        _state.update { it.copy(preloadLastModel = value) }
    }

    /** Theme (Settings → Customization). Writes prefs + the container
     * flow, so the running app re-themes live — no recreate, and the
     * Customization list keeps its scroll position. */
    fun setThemeMode(mode: ThemeMode) {
        container.prefs.themeMode = mode
        container.themeModeFlow.value = mode
        _state.update { it.copy(themeMode = mode) }
    }

    /**
     * App accent colour. Writes prefs + the container flow, so the
     * running app re-themes immediately with no restart.
     */
    fun setAccentColor(color: AccentColor) {
        container.prefs.accentColor = color
        container.accentColorFlow.value = color
        // Icon halo follows, but the alias switch is deferred
        // to activity finish — switching now would close the
        // running activity (see LauncherIcon).
        LauncherIcon.request(color)
        _state.update { it.copy(accentColor = color) }
    }

    /** Floating-surface material: Glass (refraction/prism
     * backdrop) or Frosted (the menu material everywhere).
     * Writes prefs + the container flow, applies live. */
    fun setSurfaceEffect(effect: SurfaceEffect) {
        container.prefs.surfaceEffect = effect
        container.surfaceEffectFlow.value = effect
        _state.update { it.copy(surfaceEffect = effect) }
    }

    /** Chat background dressing: writes prefs + the container
     * flow, applies live in chat and the preview. */
    /** Chat bubble gradient/flat: writes prefs + the container
     * flow, applies live in chat and the preview. */
    fun setBubbleGradient(gradient: Boolean) {
        container.prefs.bubbleGradient = gradient
        container.bubbleGradientFlow.value = gradient
        _state.update { it.copy(bubbleGradient = gradient) }
    }

    fun setChatBackground(settings: ChatBackgroundSettings) {
        container.prefs.chatBackground = settings
        container.chatBackgroundFlow.value = settings
        _state.update { it.copy(chatBackground = settings) }
    }

    /** Temperature display unit (strip + System Monitor screen). */
    fun setTemperatureUnit(unit: TemperatureUnit) {
        container.prefs.temperatureUnit = unit
        _state.update { it.copy(temperatureUnit = unit) }
    }

    /** Temperature ring ceiling (display scale only). */
    fun setTempRingCeilingCelsius(value: Int) {
        container.prefs.tempRingCeilingCelsius = value
        _state.update { it.copy(tempRingCeilingCelsius = container.prefs.tempRingCeilingCelsius) }
    }

    fun setAttachmentsEnabled(enabled: Boolean) {
        container.prefs.attachmentsEnabled = enabled
        _state.update { it.copy(attachmentsEnabled = enabled) }
    }

    fun setAttachmentImageLimit(limit: Int) {
        container.prefs.attachmentImageLimit = limit
        _state.update { it.copy(attachmentImageLimit = container.prefs.attachmentImageLimit) }
    }

    fun setAttachmentResizeMaxDim(maxDim: Int) {
        container.prefs.attachmentResizeMaxDim = maxDim
        _state.update { it.copy(attachmentResizeMaxDim = container.prefs.attachmentResizeMaxDim) }
    }

    fun setProxyUrl(url: String) {
        container.prefs.proxyUrl = url
        _state.update { it.copy(proxyUrl = url) }
    }

    /** Clears every stored preference (model files, chats, assistants
     * and downloads are untouched). The caller recreates the activity. */
    fun resetSettings() {
        container.prefs.resetToDefaults()
        // Re-sync the live theme flows so the reset applies
        // without recreating the activity.
        container.accentColorFlow.value = container.prefs.accentColor
        LauncherIcon.request(container.prefs.accentColor)
        container.themeModeFlow.value = container.prefs.themeMode
        container.surfaceEffectFlow.value = container.prefs.surfaceEffect
        container.chatBackgroundFlow.value = container.prefs.chatBackground
        container.bubbleGradientFlow.value = container.prefs.bubbleGradient
        refresh()
    }

    // ------------------------------------------------- advanced load defaults

    /** Null clears the override (back to the server default). */
    fun setDefaultNBatch(value: Int?) {
        val clamped = value?.coerceIn(1, 4096)
        container.prefs.defaultNBatch = clamped
        _state.update { it.copy(defaultNBatch = clamped) }
    }

    fun setDefaultNUbatch(value: Int?) {
        val clamped = value?.coerceIn(1, 4096)
        container.prefs.defaultNUbatch = clamped
        _state.update { it.copy(defaultNUbatch = clamped) }
    }

    fun setDefaultNThreads(value: Int?) {
        val clamped = value?.coerceIn(1, 256)
        container.prefs.defaultNThreads = clamped
        _state.update { it.copy(defaultNThreads = clamped) }
    }

    /** "on" / "off" / null (server default); anything else is ignored. */
    fun setDefaultMlock(value: String?) {
        val clean = value?.takeIf { it == "on" || it == "off" }
        container.prefs.defaultMlock = clean
        _state.update { it.copy(defaultMlock = clean) }
    }

    fun setDefaultMmap(value: String?) {
        val clean = value?.takeIf { it == "on" || it == "off" }
        container.prefs.defaultMmap = clean
        _state.update { it.copy(defaultMmap = clean) }
    }

    /** "auto" / "on" / "off" / null (server default). */
    fun setDefaultFlashAttn(value: String?) {
        val clean = value?.takeIf { it in AppPrefs.FLASH_ATTN_MODES }
        container.prefs.defaultFlashAttn = clean
        _state.update { it.copy(defaultFlashAttn = clean) }
    }

    fun setDefaultCacheTypeK(value: String?) {
        val clean = value?.takeIf { it in AppPrefs.CACHE_TYPES }
        container.prefs.defaultCacheTypeK = clean
        _state.update { it.copy(defaultCacheTypeK = clean) }
    }

    fun setDefaultCacheTypeV(value: String?) {
        val clean = value?.takeIf { it in AppPrefs.CACHE_TYPES }
        container.prefs.defaultCacheTypeV = clean
        _state.update { it.copy(defaultCacheTypeV = clean) }
    }

    // ------------------------------------------------------------ model init

    fun setDefaultNgl(value: Int) {
        val clamped = value.coerceIn(0, 999)
        container.prefs.defaultNgl = clamped
        _state.update { it.copy(defaultNgl = clamped) }
    }

    fun setDefaultCtx(value: Int) {
        val clamped = value.coerceIn(512, 131072)
        container.prefs.defaultCtx = clamped
        _state.update { it.copy(defaultCtx = clamped) }
    }

    fun setDraftModel(path: String?) {
        container.prefs.draftModelPath = path
        _state.update { it.copy(draftModelPath = path) }
    }

    fun setSpeculativeEnabled(value: Boolean) {
        container.prefs.speculativeEnabled = value
        _state.update { it.copy(speculativeEnabled = value) }
    }

    fun setDraftLength(value: Int) {
        container.prefs.draftLength = value
        _state.update { it.copy(draftLength = container.prefs.draftLength) }
    }

    fun setDraftBackend(value: String) {
        container.prefs.draftBackend = value
        _state.update { it.copy(draftBackend = container.prefs.draftBackend) }
    }

    fun setDefaultBackendOverride(value: String) {
        container.prefs.defaultBackendOverride = value
        _state.update { it.copy(defaultBackendOverride = value) }
    }

    fun setDefaultMmprojPath(path: String?) {
        container.prefs.defaultMmprojPath = path
        _state.update { it.copy(defaultMmprojPath = path) }
    }

    fun setDefaultEmbedding(value: Boolean) {
        container.prefs.defaultEmbedding = value
        _state.update { it.copy(defaultEmbedding = value) }
    }

    // ------------------------------------------------------------- generation

    fun setStripThink(value: Boolean) {
        container.prefs.stripThink = value
        _state.update { it.copy(stripThink = value) }
    }

    fun setGenerationPreset(settings: GenerationSettings) {
        container.prefs.generationPresetJson = settings.toJson().toString()
        _state.update { it.copy(generationPreset = settings) }
    }

    // ------------------------------------------------------------------- hf

    /** Add an API provider; false = invalid, nothing stored. */
    fun addApiProvider(name: String, baseUrl: String, apiKey: String, model: String, capabilitiesCsv: String): Boolean {
        val capabilities = capabilitiesCsv.split(',')
            .mapNotNull { com.vibelocal.app.core.normalizeGridCapability(it) }.toSet()
        val url = baseUrl.trim().trimEnd('/')
        if (name.isBlank() || url.isBlank() || model.isBlank() ||
            capabilities.isEmpty() ||
            !(url.startsWith("https://") || url.startsWith("http://"))
        ) return false
        val next = _state.value.apiProviders + com.vibelocal.app.core.GridApiProvider(
            name = name.trim(), baseUrl = url, apiKey = apiKey.trim(),
            model = model.trim(), capabilities = capabilities,
        )
        container.prefs.gridApiProviders = com.vibelocal.app.core.formatGridApiProviders(next)
        _state.update { it.copy(apiProviders = next) }
        return true
    }

    fun removeApiProvider(provider: com.vibelocal.app.core.GridApiProvider) {
        val next = _state.value.apiProviders - provider
        container.prefs.gridApiProviders = com.vibelocal.app.core.formatGridApiProviders(next)
        _state.update { it.copy(apiProviders = next) }
    }

    fun setHfToken(token: String) {
        container.prefs.hfToken = token
        _state.update { it.copy(hfToken = token) }
    }

    // ------------------------------------------------------------------ idle

    fun setIdleTimeout(seconds: Int) {
        container.idleTimer.setTimeout(seconds)
        _state.update { it.copy(idleTimeoutSecs = container.prefs.idleTimeoutSecs) }
    }

    // ---------------------------------------------------------------- remote

    fun setRemoteHost(url: String): Boolean {
        val ok = container.repository.setRemoteHost(url)
        if (ok) _state.update { it.copy(remoteHost = container.prefs.remoteHost) }
        return ok
    }

    fun setRemoteToken(token: String) {
        container.repository.setRemoteToken(token)
        _state.update { it.copy(remoteToken = token) }
    }

    // ------------------------------------------------------------------ app

    fun setShowMemoryUsage(value: Boolean) {
        container.prefs.showMemoryUsage = value
        _state.update { it.copy(showMemoryUsage = value) }
    }

    fun setNpuEnabled(value: Boolean) {
        container.prefs.npuEnabled = value
        _state.update { it.copy(npuEnabled = value) }
    }

    // ------------------------------------------------------- local api server

    fun setLanEnabled(enabled: Boolean) {
        if (enabled) container.lanWorker.enable() else container.lanWorker.disable()
    }

    fun clearLanError() {
        container.lanWorker.clearError()
    }

    companion object {
        /**
         * Path shown for the models folder in Storage: the folder
         * actually in use — the app-private fallback while file access
         * is missing, the saved folder when it is unavailable.
         */

        /** Same version read as App Info (name + build number). */
        private fun readAppVersion(container: AppContainer): String {
            return runCatching {
                val context = container.appContext
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                val name = info.versionName ?: "?"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    "$name (${info.longVersionCode})"
                } else {
                    @Suppress("DEPRECATION")
                    "$name (${info.versionCode})"
                }
            }.getOrDefault("?")
        }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                SettingsViewModel(app.container)
            }
        }
    }
}
