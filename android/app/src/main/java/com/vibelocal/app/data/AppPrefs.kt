package com.vibelocal.app.data

import android.content.Context
import org.json.JSONArray

/** Persistent app settings backed by SharedPreferences. */
class AppPrefs(context: Context) {

    private val sp = context.getSharedPreferences("vibe_local_prefs", Context.MODE_PRIVATE)

    init {
        // One-time migration (2026-12-12): SILVER (grey/silver)
        // became the default Chat theme; the colour is changed
        // from within Customization itself. The old PEACH default was
        // never persisted by the app — `accent_color` is written
        // only by an explicit Customization pick (or the Customization
        // reset) — so a stored value IS an explicit choice and is
        // never overridden here. Only a never-chosen default (no
        // stored value) is filled in as SILVER, exactly once; the
        // getter already defaults to SILVER, so this just makes
        // the default explicit on disk. The flag stops this ever
        // running again.
        if (!sp.getBoolean(KEY_ACCENT_SILVER_MIGRATED, false)) {
            val edit = sp.edit().putBoolean(KEY_ACCENT_SILVER_MIGRATED, true)
            if (sp.getString(KEY_ACCENT_COLOR, null) == null) {
                edit.putString(KEY_ACCENT_COLOR, AccentColor.SILVER.name)
            }
            edit.apply()
        }
    }

    /** Remote Vibe-Link base URL used when the native library is unavailable. */
    var remoteHost: String
        get() = sp.getString(KEY_REMOTE_HOST, DEFAULT_REMOTE_HOST) ?: DEFAULT_REMOTE_HOST
        set(value) = sp.edit().putString(KEY_REMOTE_HOST, value).apply()

    /** Optional X-Vibe-Local-Token for the remote host. */
    var remoteToken: String
        get() = sp.getString(KEY_REMOTE_TOKEN, "") ?: ""
        set(value) = sp.edit().putString(KEY_REMOTE_TOKEN, value).apply()

    /** Token of the LAN server this device currently hosts (null when offline). */
    var lanToken: String?
        get() = sp.getString(KEY_LAN_TOKEN, null)
        set(value) = sp.edit().putString(KEY_LAN_TOKEN, value).apply()

    var idleTimeoutSecs: Int
        get() = sp.getInt(KEY_IDLE_TIMEOUT, DEFAULT_IDLE_TIMEOUT).coerceIn(MIN_IDLE_TIMEOUT, MAX_IDLE_TIMEOUT)
        set(value) = sp.edit().putInt(KEY_IDLE_TIMEOUT, value.coerceIn(MIN_IDLE_TIMEOUT, MAX_IDLE_TIMEOUT)).apply()

    var safTreeUri: String?
        get() = sp.getString(KEY_SAF_TREE, null)
        set(value) = sp.edit().putString(KEY_SAF_TREE, value).apply()

    /**
     * User-picked models folder (SAF tree URI from the folder picker).
     * The picked folder IS the models folder — models live directly in
     * it, not in a "models" subfolder. Null = no custom folder; the
     * resolution in DataDirManager.modelsFolderInfo() decides instead.
     * Kept even when the drive is unplugged so replugging restores it.
     */
    var modelsFolderUri: String?
        get() = sp.getString(KEY_MODELS_FOLDER_URI, null)
        set(value) = sp.edit().putString(KEY_MODELS_FOLDER_URI, value).apply()

    var stripThink: Boolean
        get() = sp.getBoolean(KEY_STRIP_THINK, true)
        set(value) = sp.edit().putBoolean(KEY_STRIP_THINK, value).apply()

    /** Vibe Grid coordinator URL (the fleet brain, default port 7900). */
    var gridCoordinator: String
        get() = sp.getString(KEY_GRID_COORDINATOR, DEFAULT_GRID_COORDINATOR) ?: DEFAULT_GRID_COORDINATOR
        set(value) = sp.edit().putString(KEY_GRID_COORDINATOR, value).apply()

    /** Vibe Grid fleet secret (X-Compost-Key). */
    var gridKey: String
        get() = sp.getString(KEY_GRID_KEY, "") ?: ""
        set(value) = sp.edit().putString(KEY_GRID_KEY, value).apply()

    /** Local worker concurrency for the grid agent. */
    var gridWorkers: Int
        get() = sp.getInt(KEY_GRID_WORKERS, 2).coerceIn(1, 16)
        set(value) = sp.edit().putInt(KEY_GRID_WORKERS, value.coerceIn(1, 16)).apply()

    /**
     * Vibe Grid role of this device: true (default) = hub — the
     * one device with the full UI that controls devices, models,
     * roles and permissions. False = node — a simple status
     * screen (status, role, loaded model) while a hub elsewhere
     * drives it. The hub role is transferable: flip this on the
     * new hub and off here.
     */
    var gridHubMode: Boolean
        get() = sp.getBoolean(KEY_GRID_HUB_MODE, true)
        set(value) = sp.edit().putBoolean(KEY_GRID_HUB_MODE, value).apply()

    /** Name this device shows to the grid (device list, BLE
     * advertising). Blank = the node name the agent reports. */
    var gridDisplayName: String
        get() = sp.getString(KEY_GRID_DISPLAY_NAME, "") ?: ""
        set(value) = sp.edit().putString(KEY_GRID_DISPLAY_NAME, value.trim()).apply()

    /**
     * User priority for chat on the grid: stable node UUID of the
     * device tapped in the device list (e.g. the PC first, the
     * phone only if the PC is off), resolved to the coordinator's
     * ephemeral node id at submit time. Values saved by older
     * builds are ephemeral ids ("n3"); they still resolve while
     * that id is current and are ignored once it is not. Blank =
     * no preference, the coordinator chooses.
     */
    var gridPreferredNodeId: String
        get() = sp.getString(KEY_GRID_PREFERRED_NODE, "") ?: ""
        set(value) = sp.edit().putString(KEY_GRID_PREFERRED_NODE, value.trim()).apply()

    /**
     * Standing approval for large transfers (photo batches, big
     * files, film) over Wi-Fi. Default OFF: small things (text,
     * commands, wake, 1–2 photos under ~1 MB) travel over
     * Bluetooth without asking; anything large needs this
     * approval plus the user's permission at send time.
     */
    var gridWifiApproved: Boolean
        get() = sp.getBoolean(KEY_GRID_WIFI_APPROVED, false)
        set(value) = sp.edit().putBoolean(KEY_GRID_WIFI_APPROVED, value).apply()

    /**
     * Keep this device's models loaded and ready at all times.
     * Default OFF (opt-in only): models — STT and vision on a
     * weak phone especially — load on request and unload when
     * idle, which saves battery and RAM.
     */
    var gridAlwaysReady: Boolean
        get() = sp.getBoolean(KEY_GRID_ALWAYS_READY, false)
        set(value) = sp.edit().putBoolean(KEY_GRID_ALWAYS_READY, value).apply()

    /**
     * Explicit capability labels the grid worker advertises
     * (llm, vision, embed_rag); empty = auto-detect. Persisted
     * so the selection survives process death.
     */
    /** Always-on hub/worker: sticky FGS, boot restore, watchdog. */
    var gridAlwaysOn: Boolean
        get() = sp.getBoolean(KEY_GRID_ALWAYS_ON, false)
        set(value) = sp.edit().putBoolean(KEY_GRID_ALWAYS_ON, value).apply()

    /** Drawer-node assigned model name/URL restored on boot. */
    var gridAssignedModel: String
        get() = sp.getString(KEY_GRID_ASSIGNED_MODEL, "") ?: ""
        set(value) = sp.edit().putString(KEY_GRID_ASSIGNED_MODEL, value.trim()).apply()

    var gridCapabilities: Set<String>
        get() = (sp.getString(KEY_GRID_CAPABILITIES, "") ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        set(value) =
            sp.edit().putString(KEY_GRID_CAPABILITIES, value.joinToString(",")).apply()

    /** Hugging Face access token (optional; unlocks gated models in search). */
    var hfToken: String
        get() = sp.getString(KEY_HF_TOKEN, "") ?: ""
        set(value) = sp.edit().putString(KEY_HF_TOKEN, value.trim()).apply()

    /** Default GPU layers for a fresh model load (0 = CPU only). */
    var defaultNgl: Int
        get() = sp.getInt(KEY_DEFAULT_NGL, 0).coerceIn(0, 999)
        set(value) = sp.edit().putInt(KEY_DEFAULT_NGL, value.coerceIn(0, 999)).apply()

    /** Default context length for a fresh model load. */
    var defaultCtx: Int
        get() = sp.getInt(KEY_DEFAULT_CTX, DEFAULT_CTX).coerceIn(512, 131072)
        set(value) = sp.edit().putInt(KEY_DEFAULT_CTX, value.coerceIn(512, 131072)).apply()

    /** Default backend override for a fresh model load (blank = engine default). */
    var defaultBackendOverride: String
        get() = sp.getString(KEY_DEFAULT_BACKEND, "") ?: ""
        set(value) = sp.edit().putString(KEY_DEFAULT_BACKEND, value).apply()

    /** Default vision projector path, null = none. */
    var defaultMmprojPath: String?
        get() = sp.getString(KEY_DEFAULT_MMPROJ, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_DEFAULT_MMPROJ, value).apply()

    /** Default embedding mode for a fresh model load. */
    var defaultEmbedding: Boolean
        get() = sp.getBoolean(KEY_DEFAULT_EMBEDDING, false)
        set(value) = sp.edit().putBoolean(KEY_DEFAULT_EMBEDDING, value).apply()

    /** Pro mode (My Profile, default off): technical control
     * and information for users who know what it means —
     * selectable thinking levels instead of the simple Think
     * harder switch, message metadata, context numbers and
     * generation speed. Off = clean chat only (beginners,
     * elderly). Key name kept from its first home. */
    var proMode: Boolean
        get() = sp.getBoolean(KEY_ADVANCED_THINKING, false)
        set(value) = sp.edit().putBoolean(KEY_ADVANCED_THINKING, value).apply()

    /** Snapdragon Hexagon NPU use: on when detected (default), off
     * forces CPU. No Hexagon (e.g. MediaTek) = CPU either way. */
    var npuEnabled: Boolean
        get() = sp.getBoolean(KEY_NPU_ENABLED, true)
        set(value) = sp.edit().putBoolean(KEY_NPU_ENABLED, value).apply()

    /** Show the live RAM chip in the chat header. */
    var showMemoryUsage: Boolean
        get() = sp.getBoolean(KEY_SHOW_MEMORY_USAGE, false)
        set(value) = sp.edit().putBoolean(KEY_SHOW_MEMORY_USAGE, value).apply()

    /** Draft (speculative decoding) model path, null = none. */
    var draftModelPath: String?
        get() = sp.getString(KEY_DRAFT_MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_DRAFT_MODEL, value).apply()

    /** Pro speculative decoding on/off (default off). Only
     *  honoured in Pro mode; the draft picker/length/backend
     *  below are Pro controls. */
    var speculativeEnabled: Boolean
        get() = sp.getBoolean(KEY_SPECULATIVE_ENABLED, false)
        set(value) = sp.edit().putBoolean(KEY_SPECULATIVE_ENABLED, value).apply()

    /** SDT n-gram mode (map-k n=3, m=4): "auto" (default),
     *  "on" or "off" (core SdtNgramPolicy). Auto is off for
     *  ordinary chat and on only for code/edit work; an
     *  explicit on/off is the user's and always wins. A
     *  boolean stored by the old on/off toggle was an explicit
     *  choice, so it keeps mapping to on/off. */
    var sdtNgramMode: String
        get() = sp.getString(KEY_SDT_NGRAM_MODE, null)
            ?.takeIf { it in listOf("auto", "on", "off") }
            ?: if (sp.contains(KEY_SDT_NGRAM_ENABLED)) {
                if (sp.getBoolean(KEY_SDT_NGRAM_ENABLED, false)) {
                    "on"
                } else {
                    "off"
                }
            } else {
                "auto"
            }
        set(value) = sp.edit()
            .putString(
                KEY_SDT_NGRAM_MODE,
                value.takeIf { it in listOf("auto", "on", "off") }
                    ?: "auto",
            )
            .remove(KEY_SDT_NGRAM_ENABLED)
            .apply()

    /** Tucy recurrent loops, manual picker control: 1, 2 or 4
     *  (default 2, user decision 2027-01-01 — the phone
     *  package config said 4 and generation_config said 2;
     *  the manual choice wins over both). */
    var tucyLoops: Int
        get() = sp.getInt(KEY_TUCY_LOOPS, 2)
            .takeIf { it in listOf(1, 2, 4) } ?: 2
        set(value) = sp.edit()
            .putInt(
                KEY_TUCY_LOOPS,
                value.takeIf { it in listOf(1, 2, 4) } ?: 2,
            )
            .apply()

    /** Draft length: one of 2/4/6/8 (default 4). */
    var draftLength: Int
        get() = sp.getInt(KEY_DRAFT_LENGTH, 4).takeIf { it in listOf(2, 4, 6, 8) } ?: 4
        set(value) = sp.edit()
            .putInt(KEY_DRAFT_LENGTH, value.takeIf { it in listOf(2, 4, 6, 8) } ?: 4)
            .apply()

    /** Draft backend wire name: cpu | vulkan | hybrid. */
    var draftBackend: String
        get() = sp.getString(KEY_DRAFT_BACKEND, "cpu")
            ?.takeIf { it in listOf("cpu", "vulkan", "hybrid") } ?: "cpu"
        set(value) = sp.edit()
            .putString(
                KEY_DRAFT_BACKEND,
                value.takeIf { it in listOf("cpu", "vulkan", "hybrid") } ?: "cpu",
            )
            .apply()

    /** Default generation settings (JSON), null = engine defaults. */
    var generationPresetJson: String?
        get() = sp.getString(KEY_GENERATION_PRESET, null)
        set(value) = sp.edit().putString(KEY_GENERATION_PRESET, value).apply()

    /** First-run welcome shown once (null = not completed). */
    var onboardingDone: Boolean
        get() = sp.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = sp.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    /** Highest onboarding flow version completed/skipped
     *  (0 = none). The old welcome only set [onboardingDone],
     *  so existing installs read 0 here and see the new flow
     *  once; see ONBOARDING_FLOW_VERSION. */
    var onboardingFlowVersion: Int
        get() = sp.getInt(KEY_ONBOARDING_FLOW_VERSION, 0)
        set(value) = sp.edit().putInt(KEY_ONBOARDING_FLOW_VERSION, value).apply()

    /** Onboarding step the user reached (WELCOME / CHECK / MODEL /
     * TUNE / SURVEY / MORPH): a process kill mid-onboarding
     * resumes at that step instead of restarting at Welcome.
     * Reset when onboarding completes. */
    var onboardingStep: String
        get() = sp.getString(KEY_ONBOARDING_STEP, "WELCOME")
            ?.takeIf { it in ONBOARDING_STEPS } ?: "WELCOME"
        set(value) = sp.edit().putString(
            KEY_ONBOARDING_STEP,
            value.takeIf { it in ONBOARDING_STEPS } ?: "WELCOME",
        ).apply()

    /** Model filename picked during onboarding, so a process
     *  kill on the Auto-tune step resumes with the same model
     *  instead of whichever catalog file happens to be first
     *  on disk. Cleared when onboarding completes. */
    var onboardingSelectedModel: String?
        get() = sp.getString(KEY_ONBOARDING_SELECTED_MODEL, null)
        set(value) = sp.edit().apply {
            if (value == null) remove(KEY_ONBOARDING_SELECTED_MODEL)
            else putString(KEY_ONBOARDING_SELECTED_MODEL, value)
        }.apply()

    /** Light/dark theme. AUTO (the default) follows the OS — the
     * reference's default. Switched in Settings → Customization; the
     * preference is read by MainActivity + VibeLocalTheme, and the
     * activity is recreated when it changes. */
    /** Interface language (Settings → Language). RTL text only;
     *  layout stays LTR — see [AppLanguage]. */
    var appLanguage: AppLanguage
        get() = runCatching { AppLanguage.valueOf(sp.getString(KEY_APP_LANGUAGE, null) ?: "SYSTEM") }
            .getOrDefault(AppLanguage.SYSTEM)
        set(value) = sp.edit().putString(KEY_APP_LANGUAGE, value.name).apply()

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString(KEY_THEME_MODE, null) ?: "AUTO") }
            .getOrDefault(ThemeMode.AUTO)
        set(value) = sp.edit().putString(KEY_THEME_MODE, value.name).apply()

    /** App accent colour (Settings → Customization).
     * SILVER is the default theme (2026-12-12), changed from
     * within Customization; the one-time migration in `init` fills
     * in SILVER only when no colour was ever explicitly chosen.
     * Drives the app accent (`primary`) and the user chat bubble
     * (`primaryContainer`); the yellow-bird logo and brand marks
     * stay as they are. A stored name from the retired saturated
     * set fails `valueOf` and falls back to SILVER. */
    var accentColor: AccentColor
        get() = when (val stored = sp.getString(KEY_ACCENT_COLOR, null)) {
            // SKY (sky blue) became OLIVE (pastel olive green)
            // 2026-12-13 — a stored SKY choice lands on OLIVE,
            // not back on the SILVER default.
            "SKY" -> AccentColor.OLIVE
            else -> runCatching { AccentColor.valueOf(stored ?: "SILVER") }
                .getOrDefault(AccentColor.SILVER)
        }
        set(value) = sp.edit().putString(KEY_ACCENT_COLOR, value.name).apply()

    /** Temperature display unit (Settings → Customization). Celsius is
     * the default — the strip shows the bare number ("30" means
     * Celsius); the System Monitor screen shows the value with its
     * unit symbol. */
    /** Floating-surface material (Settings -> Customization).
     * GLASS (default) is the refraction/prism backdrop effect;
     * FROSTED is the near-opaque frosted body the menus use. */
    var surfaceEffect: SurfaceEffect
        get() = runCatching { SurfaceEffect.valueOf(sp.getString(KEY_SURFACE_EFFECT, null) ?: "GLASS") }
            .getOrDefault(SurfaceEffect.GLASS)
        set(value) = sp.edit().putString(KEY_SURFACE_EFFECT, value.name).apply()

    /** Chat bubble fill (Settings -> Customization): a soft
     * theme gradient (default, user 2026-12-21) or the flat
     * theme pastel. */
    var bubbleGradient: Boolean
        get() = sp.getBoolean(KEY_BUBBLE_GRADIENT, true)
        set(value) = sp.edit().putBoolean(KEY_BUBBLE_GRADIENT, value).apply()

    /** Chat background dressing (Settings -> Customization).
     * Plain/off by default; see [ChatBackgroundSettings]. A
     * stored shape is always on (user, 2026-12-26); the old
     * always-on flag is ignored, so an existing shape with it
     * off becomes always on, and Off stays inactive. */
    var chatBackground: ChatBackgroundSettings
        get() = ChatBackgroundSettings(
            particleShape = runCatching {
                ParticleShape.valueOf(sp.getString(KEY_BG_PARTICLE_SHAPE, null) ?: "CIRCLE")
            }.getOrDefault(ParticleShape.CIRCLE),
            pattern = runCatching {
                BackgroundPattern.valueOf(sp.getString(KEY_BG_PATTERN, null) ?: "NONE")
            }.getOrDefault(BackgroundPattern.NONE),
            patternColor = sp.getString(KEY_BG_PATTERN_COLOR, null)
                ?.takeIf { it != "THEME" }
                ?.let { stored ->
                    if (stored == "SKY") {
                        AccentColor.OLIVE
                    } else {
                        runCatching { AccentColor.valueOf(stored) }.getOrNull()
                    }
                },
        )
        set(value) = sp.edit()
            .putString(KEY_BG_PARTICLE_SHAPE, value.particleShape.name)
            .putString(KEY_BG_PATTERN, value.pattern.name)
            .putString(KEY_BG_PATTERN_COLOR, value.patternColor?.name ?: "THEME")
            .apply()

    var temperatureUnit: TemperatureUnit
        get() = runCatching { TemperatureUnit.valueOf(sp.getString(KEY_TEMPERATURE_UNIT, null) ?: "CELSIUS") }
            .getOrDefault(TemperatureUnit.CELSIUS)
        set(value) = sp.edit().putString(KEY_TEMPERATURE_UNIT, value.name).apply()

    /**
     * Temperature ring ceiling in °C (Settings → Customization):
     * the drawer Temp ring reads full at this temperature (the
     * scale floor stays 15 °C). Display scale only — the thermal
     * warning (40 °C), throttle (42 °C) and pause (45 °C)
     * thresholds never move with it. Default 45 (user, 2026-12-12:
     * 45 is low as a ceiling, so it is theirs to raise).
     */
    var tempRingCeilingCelsius: Int
        get() = sp.getInt(KEY_TEMP_RING_CEILING, DEFAULT_TEMP_RING_CEILING)
            .coerceIn(MIN_TEMP_RING_CEILING, MAX_TEMP_RING_CEILING)
        set(value) = sp.edit().putInt(
            KEY_TEMP_RING_CEILING,
            value.coerceIn(MIN_TEMP_RING_CEILING, MAX_TEMP_RING_CEILING),
        ).apply()

    /** Image attachments in chat (Settings → Attachments). The composer
     * hides its attach button while this is off. */
    var attachmentsEnabled: Boolean
        get() = sp.getBoolean(KEY_ATTACHMENTS_ENABLED, true)
        set(value) = sp.edit().putBoolean(KEY_ATTACHMENTS_ENABLED, value).apply()

    /**
     * Image-count limit per message (Settings → Attachments):
     * 5 (default), 10, 20, or 0 = unlimited. Only images count
     * against it; videos/text files keep their own cap of 5.
     */
    var attachmentImageLimit: Int
        get() = sp.getInt(KEY_ATTACHMENT_IMAGE_LIMIT, 5)
            .takeIf { it in ATTACHMENT_IMAGE_LIMITS } ?: 5
        set(value) = sp.edit().putInt(
            KEY_ATTACHMENT_IMAGE_LIMIT,
            value.takeIf { it in ATTACHMENT_IMAGE_LIMITS } ?: 5,
        ).apply()

    /**
     * Maximum long-edge size (px) for attached images before sending
     * (Settings → Attachments): 480, 720, 1024 (default), 2048,
     * 4096 (4K), or 0 = unlimited (original dimensions). A cap only:
     * smaller images are never upscaled. Migrates the old resize
     * toggle: OFF → unlimited, ON/absent → 1024.
     */
    var attachmentResizeMaxDim: Int
        get() {
            if (!sp.contains(KEY_ATTACHMENT_RESIZE_MAX_DIM)) {
                return if (sp.getBoolean(KEY_ATTACHMENT_RESIZE, true)) 1024 else 0
            }
            return sp.getInt(KEY_ATTACHMENT_RESIZE_MAX_DIM, 1024)
                .takeIf { it in ATTACHMENT_RESIZE_MAX_DIMS } ?: 1024
        }
        set(value) = sp.edit().putInt(
            KEY_ATTACHMENT_RESIZE_MAX_DIM,
            value.takeIf { it in ATTACHMENT_RESIZE_MAX_DIMS } ?: 1024,
        ).apply()

    /**
     * Path of the selected local voice model (a Piper .onnx in the
     * models folder's `voice/` subfolder), null = none selected. The
     * local Piper engine is not wired yet (see VoiceReader), so the
     * selection is stored for it and playback today uses the Android
     * system voice instead.
     */
    var activeVoiceModelPath: String?
        get() = sp.getString(KEY_VOICE_MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_VOICE_MODEL, value).apply()

    /** Read each assistant reply aloud automatically when it arrives. */
    var voiceAutoRead: Boolean
        get() = sp.getBoolean(KEY_VOICE_AUTO_READ, false)
        set(value) = sp.edit().putBoolean(KEY_VOICE_AUTO_READ, value).apply()

    /**
     * The one-time POST_NOTIFICATIONS ask for the reply-ready
     * notification (user, 2026-12-21) has been shown. Asked once,
     * on the first send after the feature landed; a refusal is
     * never nagged again — the user can still grant it from
     * system settings, and the notifier checks the live grant.
     */
    var replyNotificationPermissionAsked: Boolean
        get() = sp.getBoolean(KEY_REPLY_NOTIFICATION_ASKED, false)
        set(value) = sp.edit()
            .putBoolean(KEY_REPLY_NOTIFICATION_ASKED, value).apply()

    /**
     * Auto-compress (chat ⋯ menu toggle, default ON): when the
     * context window passes 80% full before a send, older turns
     * are summarised by the loaded model into a compact summary
     * that replaces them in the payload (the visible chat is
     * untouched). See core/ContextBudget.kt.
     */
    var autoCompress: Boolean
        get() = sp.getBoolean(KEY_AUTO_COMPRESS, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_COMPRESS, value).apply()

    /**
     * Path of the selected local speech-to-text model (a Whisper GGML
     * `.bin` in the models folder's `voice/stt/` subfolder), null =
     * none selected. The local whisper.cpp engine is not wired yet
     * (see the Voice page), so the selection is stored for it and
     * the mic meanwhile uses the system speech recogniser.
     */
    var activeSttModelPath: String?
        get() = sp.getString(KEY_STT_MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_STT_MODEL, value).apply()

    /**
     * Online (system/Google) speech recognition for the mic
     * (Settings -> Voice). ON by default — the current behaviour:
     * the Android system recogniser transcribes, which means
     * Google's service when the phone is online. OFF = local
     * models only: the mic must use the selected local STT model
     * (`voice/stt/`) and must NEVER silently fall back to the
     * online recogniser (privacy). Until the local whisper
     * engine lands, OFF means the mic honestly reports that
     * instead of transcribing.
     */
    var onlineSpeechRecognition: Boolean
        get() = sp.getBoolean(KEY_ONLINE_SPEECH_RECOGNITION, true)
        set(value) = sp.edit().putBoolean(KEY_ONLINE_SPEECH_RECOGNITION, value).apply()

    /**
     * Temperature warning in chat (the red thermometer under the ⋯
     * button): ON by default. Warns at 40 °C, before the native
     * governor throttles at 42 °C and pauses at 45 °C; it never
     * blocks sending. Off hides the icon entirely.
     */
    var tempWarningEnabled: Boolean
        get() = sp.getBoolean(KEY_TEMP_WARNING, true)
        set(value) = sp.edit().putBoolean(KEY_TEMP_WARNING, value).apply()

    /**
     * Size of the assistant avatar next to assistant messages
     * (Settings → Customization). HIDDEN removes it entirely.
     */
    var avatarSize: AvatarSize
        get() = runCatching {
            AvatarSize.valueOf(sp.getString(KEY_AVATAR_SIZE, null) ?: AvatarSize.MEDIUM.name)
        }.getOrDefault(AvatarSize.MEDIUM)
        set(value) = sp.edit().putString(KEY_AVATAR_SIZE, value.name).apply()

    /**
     * Chat font size in sp (Settings → Customization, stepped slider).
     * The body text size; the greeting, headers, code and composer
     * input scale by the same factor.
     */
    var chatFontSizeSp: Float
        get() {
            // One-time migration (2026-12-12 size+weight round): the
            // slider stops moved down (13/14.5/16/18/20 ->
            // 12/13.5/14.5/16/18). A stored old stop maps to the
            // SAME position on the new scale, so a user who never
            // touched the slider (or left it at M) gets the new
            // smaller base instead of silently keeping 16 sp. The
            // flag makes it run once — 16 sp is also the new L stop
            // and must not be remapped on later reads.
            if (!sp.getBoolean(KEY_CHAT_FONT_SIZE_V2, false)) {
                // No stored value = never touched the slider: the
                // new MEDIUM, NOT a remap of it (14.5 was the old S
                // stop and would otherwise drop to 13.5).
                val stored = if (sp.contains(KEY_CHAT_FONT_SIZE_SP)) {
                    sp.getFloat(KEY_CHAT_FONT_SIZE_SP, ChatFontSize.MEDIUM.bodySp)
                } else {
                    null
                }
                val migrated = when (stored) {
                    null -> ChatFontSize.MEDIUM.bodySp
                    13f -> 12f
                    14.5f -> 13.5f
                    16f -> 14.5f
                    18f -> 16f
                    20f -> 18f
                    else -> stored
                }
                sp.edit()
                    .putFloat(KEY_CHAT_FONT_SIZE_SP, migrated)
                    .putBoolean(KEY_CHAT_FONT_SIZE_V2, true)
                    .apply()
                return migrated
            }
            return sp.getFloat(KEY_CHAT_FONT_SIZE_SP, ChatFontSize.MEDIUM.bodySp)
        }
        set(value) = sp.edit().putFloat(KEY_CHAT_FONT_SIZE_SP, value).apply()

    // ------------------------------------------------------------ reactions
    // Settings → Customization → Reactions. All variants are display-only:
    // the stored reaction and the model's note always use the BASE
    // emoji (see core/Reactions.kt) — a tone or heart colour never
    // reaches storage or the model.

    /** Double-tap an assistant message to like it (default ON). */
    var doubleTapLikeEnabled: Boolean
        get() = sp.getBoolean(KEY_DOUBLE_TAP_LIKE, true)
        set(value) = sp.edit().putBoolean(KEY_DOUBLE_TAP_LIKE, value).apply()

    /** The emoji a double-tap attaches (default ❤️; one of the 7 fixed). */
    var doubleTapEmoji: String
        get() = sp.getString(KEY_DOUBLE_TAP_EMOJI, "❤️")
            ?.takeIf { it in com.vibelocal.app.core.QUICK_REACTIONS } ?: "❤️"
        set(value) = sp.edit().putString(
            KEY_DOUBLE_TAP_EMOJI,
            value.takeIf { it in com.vibelocal.app.core.QUICK_REACTIONS } ?: "❤️",
        ).apply()

    /** Skin tone for hand emoji (👍 👏 💪 🤝 👋 🤘): 0 = none, 1..5 =
     * light..dark (U+1F3FB..U+1F3FF). Display only. */
    var reactionSkinTone: Int
        get() = sp.getInt(KEY_REACTION_SKIN_TONE, 0).coerceIn(0, 5)
        set(value) = sp.edit().putInt(KEY_REACTION_SKIN_TONE, value.coerceIn(0, 5)).apply()

    /**
     * Heart colour for ❤️: HEART_COLOUR_THEME (follow the theme
     * accent — the default) or one of the HEART_COLOURS picked by
     * hand. Display only. A heart stored before the theme default
     * existed was a manual pick and stays manual; no stored value
     * means the user never picked, so the theme default applies.
     */
    var reactionHeartColour: String
        get() = sp.getString(KEY_REACTION_HEART_COLOUR, null)
            ?.takeIf {
                it == com.vibelocal.app.core.HEART_COLOUR_THEME ||
                    it in com.vibelocal.app.core.HEART_COLOURS
            } ?: com.vibelocal.app.core.HEART_COLOUR_THEME
        set(value) = sp.edit().putString(
            KEY_REACTION_HEART_COLOUR,
            value.takeIf {
                it == com.vibelocal.app.core.HEART_COLOUR_THEME ||
                    it in com.vibelocal.app.core.HEART_COLOURS
            } ?: com.vibelocal.app.core.HEART_COLOUR_THEME,
        ).apply()

    /** Quick-row order: false = automatic by usage/recency (default),
     * true = the user's manual order. */
    var reactionOrderManual: Boolean
        get() = sp.getBoolean(KEY_REACTION_ORDER_MANUAL, false)
        set(value) = sp.edit().putBoolean(KEY_REACTION_ORDER_MANUAL, value).apply()

    /** Manual quick-row order, comma-joined base emoji (see
     * [com.vibelocal.app.core.encodeManualOrder]). Empty = fixed order. */
    var reactionManualOrder: String
        get() = sp.getString(KEY_REACTION_MANUAL_ORDER, "") ?: ""
        set(value) = sp.edit().putString(KEY_REACTION_MANUAL_ORDER, value).apply()

    /** Per-emoji usage counts + recency (see
     * [com.vibelocal.app.core.encodeReactionUsage]). Empty = no usage yet. */
    var reactionUsage: String
        get() = sp.getString(KEY_REACTION_USAGE, "") ?: ""
        set(value) = sp.edit().putString(KEY_REACTION_USAGE, value).apply()

    /**
     * AI reactions (the model may end a reply with a trailing
     * `[react:<emoji>]` marker, parsed and shown on the user's
     * message). Default OFF: a trailing exact-format marker is a
     * hard instruction-following task for a 1–2B local model and it
     * was not verified against a live small model in the round that
     * added it — the parser is fail-closed (missing/malformed =
     * no reaction), but the invite stays off until a live probe on
     * the real on-device model shows the marker arriving
     * well-formed. See core/Reactions.kt (AI_REACTION_INVITE).
     */
    var aiReactionsEnabled: Boolean
        get() = sp.getBoolean(KEY_AI_REACTIONS, false)
        set(value) = sp.edit().putBoolean(KEY_AI_REACTIONS, value).apply()

    /**
     * Built-in connector tools (Connectors screen): gallery,
     * calendar, contacts. All default OFF — the model only gets
     * a tool when its toggle is on AND the Android permission
     * is granted. Data stays on the phone.
     */
    var connectorGalleryEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_GALLERY, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_GALLERY, value).apply()

    var connectorCalendarEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_CALENDAR, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_CALENDAR, value).apply()

    var connectorContactsEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_CONTACTS, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_CONTACTS, value).apply()

    var connectorWebEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_WEB, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_WEB, value).apply()

    /**
     * Saved from the web approval card's "Always allow":
     * web searches/fetches then run without the per-action
     * Allow while Browser & search itself stays on. The
     * Connectors card shows the same switch so it can be
     * turned back off; turning the connector off never
     * clears it silently.
     */
    var connectorWebAlwaysAllow: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_WEB_ALWAYS_ALLOW, false)
        set(value) = sp.edit()
            .putBoolean(KEY_CONNECTOR_WEB_ALWAYS_ALLOW, value).apply()

    var connectorFilesEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_FILES, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_FILES, value).apply()

    var connectorRemindersEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_REMINDERS, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_REMINDERS, value).apply()

    var connectorLocationEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_LOCATION, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_LOCATION, value).apply()

    /** Gmail toggle: stored, but no OAuth account is connected
     * yet, so the tool is never advertised (see DeviceTools). */
    var connectorGmailEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_GMAIL, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_GMAIL, value).apply()

    /** Phone control (accessibility): default OFF, and the
     * service must also be on in system Settings. Every
     * action still needs the user's Allow in chat. */
    var connectorPhoneControlEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_PHONE_CONTROL, false)
        set(value) = sp.edit()
            .putBoolean(KEY_CONNECTOR_PHONE_CONTROL, value).apply()

    /** Grid connector (grid_list/grid_run for the chat model):
     * default OFF like every connector. Local nodes run first;
     * an API provider below is only a fallback and every
     * external call still asks the user's Allow. */
    var connectorGridEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_GRID, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_GRID, value).apply()

    /** User-added OpenAI-compatible API providers for Grid
     * fallback, encoded by core/GridRouting.kt
     * (formatGridApiProviders). Contains API keys: never log
     * this value or show it to the model. */
    /** Computer Use app allowlist (package or app name,
     * comma separated). Empty = any app the user Allows. */
    var computerUseAllowlist: String
        get() = sp.getString(KEY_CU_ALLOWLIST, "") ?: ""
        set(value) = sp.edit().putString(KEY_CU_ALLOWLIST, value).apply()

    /** Phone Use: attach a screenshot after each step when
     * the loaded model can see images. Default on. */
    var phoneUseScreenshotEachStep: Boolean
        get() = sp.getBoolean(KEY_PHONE_USE_SHOT, true)
        set(value) = sp.edit()
            .putBoolean(KEY_PHONE_USE_SHOT, value).apply()

    /** Phone Use floating bubble over other apps. Default on
     * while a live session runs; draggable, settles at edge. */
    var phoneUseBubbleEnabled: Boolean
        get() = sp.getBoolean(KEY_PHONE_USE_BUBBLE, true)
        set(value) = sp.edit()
            .putBoolean(KEY_PHONE_USE_BUBBLE, value).apply()

    /** Phone Use action speed: "slow" or "normal". Slow
     * gives the user time to watch and stop each step. */
    var phoneUseSpeed: String
        get() = sp.getString(KEY_PHONE_USE_SPEED, "normal")
            ?: "normal"
        set(value) = sp.edit()
            .putString(KEY_PHONE_USE_SPEED, value).apply()

    var connectorSmartHomeEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_SMART_HOME, false)
        set(value) = sp.edit()
            .putBoolean(KEY_CONNECTOR_SMART_HOME, value).apply()

    var connectorCronEnabled: Boolean
        get() = sp.getBoolean(KEY_CONNECTOR_CRON, false)
        set(value) = sp.edit().putBoolean(KEY_CONNECTOR_CRON, value).apply()

    /** Scheduled agent jobs JSON (data/ScheduledJobs.kt). */
    var scheduledJobs: String
        get() = sp.getString(KEY_SCHEDULED_JOBS, "[]") ?: "[]"
        set(value) = sp.edit().putString(KEY_SCHEDULED_JOBS, value).apply()

    var gridApiProviders: String
        get() = sp.getString(KEY_GRID_API_PROVIDERS, "") ?: ""
        set(value) = sp.edit()
            .putString(KEY_GRID_API_PROVIDERS, value).apply()

    /** Pending model reminders, one `id|fireAtMs|title` per line. */
    var connectorReminders: String
        get() = sp.getString(KEY_CONNECTOR_REMINDER_LIST, "") ?: ""
        set(value) = sp.edit()
            .putString(KEY_CONNECTOR_REMINDER_LIST, value).apply()

    /** HTTPS proxy URL (Settings → HTTPS proxy). Stored only: the
     * download and Hub clients connect directly today, so the stored
     * value is not used yet — the screen says so instead of pretending
     * traffic goes through it. */
    var proxyUrl: String
        get() = sp.getString(KEY_PROXY_URL, "") ?: ""
        set(value) = sp.edit().putString(KEY_PROXY_URL, value.trim()).apply()

    /**
     * Preload the last used model on startup (Settings → General).
     * Off by default, so the app opens fast (the reference's General
     * page carries the same switch with the same default).
     */
    var preloadLastModel: Boolean
        get() = sp.getBoolean(KEY_PRELOAD_LAST_MODEL, false)
        set(value) = sp.edit().putBoolean(KEY_PRELOAD_LAST_MODEL, value).apply()

    /** Path of the model that loaded most recently; null = none yet.
     * Written on every successful load, read only by the preload. */
    var lastLoadedModelPath: String?
        get() = sp.getString(KEY_LAST_LOADED_MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_LAST_LOADED_MODEL, value).apply()

    /**
     * The user's manual model-picker order, as model paths in
     * drop order (long-press drag in the picker). JSON, because a
     * path may contain almost any separator character. Paths for
     * files that no longer exist are harmless: the ordering helper
     * skips them, and newly discovered models follow the saved
     * ones in repository order.
     */
    var modelOrderPaths: List<String>
        get() = runCatching {
            val arr = JSONArray(sp.getString(KEY_MODEL_ORDER, "[]") ?: "[]")
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.distinct().forEach { arr.put(it) }
            sp.edit().putString(KEY_MODEL_ORDER, arr.toString()).apply()
        }

    /**
     * The assistant ("My Assistant") active for new chats. Null =
     * none chosen yet; ChatViewModel then applies the first
     * assistant and stores it here. Existing chats keep the
     * assistant they were started with.
     */
    /** Agent mode (Settings, default off): off = today's chat,
     * model pill only. On = My Agent (merged with My Assistant):
     * several agents with personalities and characters, the
     * active agent's PIPO lives at the top of the chat. The model
     * pill stays the model selector either way. */
    var agentModeEnabled: Boolean
        get() = sp.getBoolean(KEY_AGENT_MODE, false)
        set(value) = sp.edit().putBoolean(KEY_AGENT_MODE, value).apply()

    /** Diameter of the circle PIPO lives in at the top of
     * the chat (Settings -> Customization). */
    var pipoSize: PipoSize
        get() = runCatching {
            PipoSize.valueOf(sp.getString(KEY_PIPO_SIZE, null) ?: PipoSize.MEDIUM.name)
        }.getOrDefault(PipoSize.MEDIUM)
        set(value) = sp.edit().putString(KEY_PIPO_SIZE, value.name).apply()

    var activeAssistantId: String?
        get() = sp.getString(KEY_ACTIVE_ASSISTANT, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(KEY_ACTIVE_ASSISTANT, value).apply()

    /** One-time move of the default assistant to Everyday
     * Help (2026-12-28): installs still on the old builtin
     * default switch once; any later pick in My Assistant,
     * including back to Assistant, is the user's and stays. */
    var everydayDefaultMigrated: Boolean
        get() = sp.getBoolean(KEY_EVERYDAY_DEFAULT, false)
        set(value) = sp.edit().putBoolean(KEY_EVERYDAY_DEFAULT, value).apply()

    /** Clears every stored preference back to its default. Model files,
     * chats, assistants and downloads are untouched. */
    fun resetToDefaults() {
        sp.edit().clear().apply()
    }

    // ------------------------------------------- advanced load defaults
    // All nullable: null means "do not pass the flag" (llama-server
    // default). Integers use -1 as the stored sentinel for null.

    /** Prompt batch size for a fresh model load (1..4096). */
    var defaultNBatch: Int?
        get() = sp.getInt(KEY_DEFAULT_N_BATCH, -1).takeIf { it in 1..4096 }
        set(value) = sp.edit().putInt(KEY_DEFAULT_N_BATCH, value?.coerceIn(1, 4096) ?: -1).apply()

    /** Physical (micro) batch size for a fresh model load (1..4096). */
    var defaultNUbatch: Int?
        get() = sp.getInt(KEY_DEFAULT_N_UBATCH, -1).takeIf { it in 1..4096 }
        set(value) = sp.edit().putInt(KEY_DEFAULT_N_UBATCH, value?.coerceIn(1, 4096) ?: -1).apply()

    /** CPU threads for a fresh model load (1..256). */
    var defaultNThreads: Int?
        get() = sp.getInt(KEY_DEFAULT_N_THREADS, -1).takeIf { it in 1..256 }
        set(value) = sp.edit().putInt(KEY_DEFAULT_N_THREADS, value?.coerceIn(1, 256) ?: -1).apply()

    /** Lock the model in RAM ("on" / "off", null = server default). */
    var defaultMlock: String?
        get() = sp.getString(KEY_DEFAULT_MLOCK, null)?.takeIf { it == "on" || it == "off" }
        set(value) = sp.edit().putString(KEY_DEFAULT_MLOCK, value?.takeIf { it == "on" || it == "off" }).apply()

    /** Memory-map the model file ("on" / "off", null = server default). */
    var defaultMmap: String?
        get() = sp.getString(KEY_DEFAULT_MMAP, null)?.takeIf { it == "on" || it == "off" }
        set(value) = sp.edit().putString(KEY_DEFAULT_MMAP, value?.takeIf { it == "on" || it == "off" }).apply()

    /** Flash attention ("auto" / "on" / "off", null = server default). */
    var defaultFlashAttn: String?
        get() = sp.getString(KEY_DEFAULT_FLASH_ATTN, null)?.takeIf { it in FLASH_ATTN_MODES }
        set(value) = sp.edit().putString(KEY_DEFAULT_FLASH_ATTN, value?.takeIf { it in FLASH_ATTN_MODES }).apply()

    /** KV cache type for keys ("f32" / "f16" / "bf16" / "q8_0" / "q4_0" / "q4_1" / "iq4_nl", null = server default). */
    var defaultCacheTypeK: String?
        get() = sp.getString(KEY_DEFAULT_CACHE_K, null)?.takeIf { it in CACHE_TYPES }
        set(value) = sp.edit().putString(KEY_DEFAULT_CACHE_K, value?.takeIf { it in CACHE_TYPES }).apply()

    /** KV cache type for values (same values as [defaultCacheTypeK]). */
    var defaultCacheTypeV: String?
        get() = sp.getString(KEY_DEFAULT_CACHE_V, null)?.takeIf { it in CACHE_TYPES }
        set(value) = sp.edit().putString(KEY_DEFAULT_CACHE_V, value?.takeIf { it in CACHE_TYPES }).apply()

    /**
     * Composer draft for one chat, keyed by session id (or "new"
     * for a chat with no messages yet — its session id is not
     * stable across process death until the first send persists
     * it). Write-through on every change: a draft must survive
     * the process being killed mid-typing. Empty removes the key.
     */
    fun composerDraft(key: String): String =
        sp.getString(KEY_COMPOSER_DRAFT_PREFIX + key, "") ?: ""

    fun setComposerDraft(key: String, text: String) {
        val edit = sp.edit()
        if (text.isEmpty()) {
            edit.remove(KEY_COMPOSER_DRAFT_PREFIX + key)
        } else {
            edit.putString(KEY_COMPOSER_DRAFT_PREFIX + key, text)
        }
        edit.apply()
    }

    companion object {
        const val DEFAULT_REMOTE_HOST = "http://127.0.0.1:20129"
        const val DEFAULT_IDLE_TIMEOUT = 300
        const val MIN_IDLE_TIMEOUT = 60
        const val MAX_IDLE_TIMEOUT = 1800
        const val DEFAULT_GRID_COORDINATOR = "http://127.0.0.1:7900"
        const val DEFAULT_CTX = 4096
        const val DEFAULT_TEMP_RING_CEILING = 45
        const val MIN_TEMP_RING_CEILING = 35
        const val MAX_TEMP_RING_CEILING = 70

        private const val KEY_REMOTE_HOST = "remote_host"
        private const val KEY_REMOTE_TOKEN = "remote_token"
        private const val KEY_LAN_TOKEN = "lan_token"
        private const val KEY_IDLE_TIMEOUT = "idle_timeout_secs"
        private const val KEY_SAF_TREE = "saf_tree_uri"
        private const val KEY_MODELS_FOLDER_URI = "models_folder_uri"
        private const val KEY_STRIP_THINK = "strip_think"
        private const val KEY_GRID_COORDINATOR = "grid_coordinator"
        private const val KEY_GRID_KEY = "grid_key"
        private const val KEY_GRID_WORKERS = "grid_workers"
        private const val KEY_GRID_HUB_MODE = "grid_hub_mode"
        private const val KEY_GRID_DISPLAY_NAME = "grid_display_name"
        private const val KEY_GRID_PREFERRED_NODE = "grid_preferred_node_id"
        private const val KEY_GRID_WIFI_APPROVED = "grid_wifi_approved"
        private const val KEY_GRID_ALWAYS_READY = "grid_always_ready"
        private const val KEY_GRID_CAPABILITIES = "grid_capabilities"
        private const val KEY_GRID_ALWAYS_ON = "grid_always_on"
        private const val KEY_GRID_ASSIGNED_MODEL = "grid_assigned_model"
        private const val KEY_HF_TOKEN = "hf_token"
        private const val KEY_DEFAULT_NGL = "default_ngl"
        private const val KEY_DEFAULT_CTX = "default_ctx"
        private const val KEY_DEFAULT_BACKEND = "default_backend_override"
        private const val KEY_DEFAULT_MMPROJ = "default_mmproj_path"
        private const val KEY_DEFAULT_EMBEDDING = "default_embedding"
        private const val KEY_SHOW_MEMORY_USAGE = "show_memory_usage"
        private const val KEY_NPU_ENABLED = "npu_enabled"
        private const val KEY_ADVANCED_THINKING = "advanced_thinking"
        private const val KEY_DRAFT_MODEL = "draft_model_path"
        private const val KEY_SPECULATIVE_ENABLED = "speculative_enabled"
        private const val KEY_SDT_NGRAM_ENABLED = "sdt_ngram_enabled"
        private const val KEY_SDT_NGRAM_MODE = "sdt_ngram_mode"
        private const val KEY_TUCY_LOOPS = "tucy_loops"
        private const val KEY_DRAFT_LENGTH = "draft_length"
        private const val KEY_DRAFT_BACKEND = "draft_backend"
        private const val KEY_COMPOSER_DRAFT_PREFIX = "composer_draft_"
        private const val KEY_GENERATION_PRESET = "generation_preset_json"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_ONBOARDING_FLOW_VERSION = "onboarding_flow_version"
        private const val KEY_ONBOARDING_STEP = "onboarding_step"
        private const val KEY_ONBOARDING_SELECTED_MODEL = "onboarding_selected_model"
        private val ONBOARDING_STEPS = setOf(
            "WELCOME", "CHECK", "MODEL", "TUNE", "SURVEY", "MORPH",
        )
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_ACCENT_SILVER_MIGRATED = "accent_silver_migrated"
        private const val KEY_TEMPERATURE_UNIT = "temperature_unit"
        private const val KEY_SURFACE_EFFECT = "surface_effect"
        private const val KEY_BUBBLE_GRADIENT = "bubble_gradient"
        private const val KEY_BG_PARTICLE_SHAPE = "bg_particle_shape"
        private const val KEY_BG_PATTERN = "bg_pattern"
        private const val KEY_BG_PATTERN_COLOR = "bg_pattern_color"
        private const val KEY_TEMP_RING_CEILING = "temp_ring_ceiling_celsius"
        private const val KEY_ATTACHMENTS_ENABLED = "attachments_enabled"
        private const val KEY_ATTACHMENT_IMAGE_LIMIT = "attachment_image_limit"
        private const val KEY_ATTACHMENT_RESIZE = "attachment_resize_enabled"
        private const val KEY_ATTACHMENT_RESIZE_MAX_DIM = "attachment_resize_max_dim"

        /** Selectable resize caps (long edge, px); 0 = unlimited. */
        val ATTACHMENT_RESIZE_MAX_DIMS = listOf(480, 720, 1024, 2048, 4096, 0)

        /** Selectable image limits; 0 = unlimited. */
        val ATTACHMENT_IMAGE_LIMITS = listOf(5, 10, 20, 0)
        private const val KEY_VOICE_MODEL = "voice_model_path"
        private const val KEY_VOICE_AUTO_READ = "voice_auto_read"
        private const val KEY_REPLY_NOTIFICATION_ASKED =
            "reply_notification_permission_asked"
        private const val KEY_AUTO_COMPRESS = "auto_compress"
        private const val KEY_STT_MODEL = "stt_model_path"
        private const val KEY_ONLINE_SPEECH_RECOGNITION = "online_speech_recognition"
        private const val KEY_TEMP_WARNING = "temp_warning_enabled"
        private const val KEY_AVATAR_SIZE = "avatar_size"
        private const val KEY_CHAT_FONT_SIZE_SP = "chat_font_size_sp"
        private const val KEY_CHAT_FONT_SIZE_V2 = "chat_font_size_v2"
        private const val KEY_DOUBLE_TAP_LIKE = "double_tap_like_enabled"
        private const val KEY_DOUBLE_TAP_EMOJI = "double_tap_emoji"
        private const val KEY_REACTION_SKIN_TONE = "reaction_skin_tone"
        private const val KEY_REACTION_HEART_COLOUR = "reaction_heart_colour"
        private const val KEY_REACTION_ORDER_MANUAL = "reaction_order_manual"
        private const val KEY_REACTION_MANUAL_ORDER = "reaction_manual_order"
        private const val KEY_REACTION_USAGE = "reaction_usage"
        private const val KEY_AI_REACTIONS = "ai_reactions_enabled"
        private const val KEY_CONNECTOR_GALLERY = "connector_gallery_enabled"
        private const val KEY_CONNECTOR_CALENDAR = "connector_calendar_enabled"
        private const val KEY_CONNECTOR_CONTACTS = "connector_contacts_enabled"
        private const val KEY_CONNECTOR_WEB = "connector_web_enabled"
        private const val KEY_CONNECTOR_WEB_ALWAYS_ALLOW =
            "connector_web_always_allow"
        private const val KEY_CONNECTOR_FILES = "connector_files_enabled"
        private const val KEY_CONNECTOR_REMINDERS = "connector_reminders_enabled"
        private const val KEY_CONNECTOR_LOCATION = "connector_location_enabled"
        private const val KEY_CONNECTOR_GMAIL = "connector_gmail_enabled"
        private const val KEY_CONNECTOR_PHONE_CONTROL =
            "connector_phone_control_enabled"
        private const val KEY_CONNECTOR_REMINDER_LIST = "connector_reminder_list"
        private const val KEY_CONNECTOR_GRID = "connector_grid_enabled"
        private const val KEY_CU_ALLOWLIST = "computer_use_allowlist"
        private const val KEY_PHONE_USE_SHOT = "phone_use_screenshot_each_step"
        private const val KEY_PHONE_USE_BUBBLE = "phone_use_bubble"
        private const val KEY_PHONE_USE_SPEED = "phone_use_speed"
        private const val KEY_CONNECTOR_CRON = "connector_cron_enabled"
        private const val KEY_CONNECTOR_SMART_HOME =
            "connector_smart_home_enabled"
        private const val KEY_SCHEDULED_JOBS = "scheduled_jobs"
        private const val KEY_GRID_API_PROVIDERS = "grid_api_providers"
        private const val KEY_PROXY_URL = "proxy_url"
        private const val KEY_PRELOAD_LAST_MODEL = "preload_last_model"
        private const val KEY_LAST_LOADED_MODEL = "last_loaded_model"
        private const val KEY_MODEL_ORDER = "model_order_paths"
        private const val KEY_DEFAULT_N_BATCH = "default_n_batch"
        private const val KEY_DEFAULT_N_UBATCH = "default_n_ubatch"
        private const val KEY_DEFAULT_N_THREADS = "default_n_threads"
        private const val KEY_DEFAULT_MLOCK = "default_mlock"
        private const val KEY_DEFAULT_MMAP = "default_mmap"
        private const val KEY_DEFAULT_FLASH_ATTN = "default_flash_attn"
        private const val KEY_DEFAULT_CACHE_K = "default_cache_type_k"
        private const val KEY_DEFAULT_CACHE_V = "default_cache_type_v"
        private const val KEY_ACTIVE_ASSISTANT = "active_assistant_id"
        private const val KEY_EVERYDAY_DEFAULT = "everyday_default_migrated"
        private const val KEY_AGENT_MODE = "agent_mode_enabled"
        private const val KEY_PIPO_SIZE = "pipo_size"

        /** Flash-attention modes the engine accepts. */
        val FLASH_ATTN_MODES = listOf("auto", "on", "off")

        /** KV cache types the engine accepts. */
        val CACHE_TYPES = listOf("f32", "f16", "bf16", "q8_0", "q4_0", "q4_1", "iq4_nl")
    }
}