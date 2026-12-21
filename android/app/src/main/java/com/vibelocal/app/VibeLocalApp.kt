package com.vibelocal.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.vibelocal.app.core.AutoUnloadIdleTimer
import com.vibelocal.app.core.LanWorkerController
import com.vibelocal.app.core.LmkdMemoryGuard
import com.vibelocal.app.core.ThermalGovernor
import com.vibelocal.app.data.AgentWorkspace
import com.vibelocal.app.data.AppPrefs
import com.vibelocal.app.data.BenchmarkHistoryStore
import com.vibelocal.app.data.CacheMaintenance
import com.vibelocal.app.data.ChatHistoryStore
import com.vibelocal.app.data.ConnectorStore
import com.vibelocal.app.data.DataDirManager
import com.vibelocal.app.data.DeviceTools
import com.vibelocal.app.data.RepositoryGridGateway
import com.vibelocal.app.data.DownloadController
import com.vibelocal.app.data.HfApi
import com.vibelocal.app.data.LauncherIcon
import com.vibelocal.app.data.PalStore
import com.vibelocal.app.data.ReplyNotifier
import com.vibelocal.app.data.ThemeMode
import com.vibelocal.app.data.UserProfileStore
import com.vibelocal.app.data.ProjectStore
import com.vibelocal.app.data.SkillStore
import com.vibelocal.app.data.VibeHttpClient
import com.vibelocal.app.data.VibeRepository
import com.vibelocal.app.data.VoiceReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Manual dependency container (no DI framework needed at this size).
 * Owns the repository, the download pipeline and the four safety guards.
 */
class AppContainer(val appContext: Context) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val prefs = AppPrefs(appContext)

    /** App accent colour, reactive: Settings writes prefs + this
     * flow, MainActivity collects it, so picking a colour re-themes
     * the running app with no restart. */
    val accentColorFlow = MutableStateFlow(prefs.accentColor)

    /** Light/dark mode, reactive like the accent: picking a mode
     * re-themes the running app live. It used to recreate the
     * activity, which read as being thrown out of the app
     * (user, 2026-12-12). */
    val themeModeFlow = MutableStateFlow(prefs.themeMode)

    /** Floating-surface material, reactive like the accent:
     * picking Glass/Frosted in Customization applies live. */
    val surfaceEffectFlow = MutableStateFlow(prefs.surfaceEffect)

    /** Chat bubble gradient/flat, reactive like the accent:
     * the Customization toggle applies live in chat and in
     * the preview. Gradient is the default. */
    val bubbleGradientFlow = MutableStateFlow(prefs.bubbleGradient)

    /** Chat background dressing, reactive like the accent:
     * picking shapes/pattern in Customization applies live. */
    val chatBackgroundFlow = MutableStateFlow(prefs.chatBackground)

    /** True while any activity is started. Every periodic poll
     * and decorative clock gates on this (or on its own
     * visibility) so nothing burns CPU the model could use
     * while the user cannot see it (user, 2026-12-13). Starts
     * false: the first activity start flips it, and each poll
     * refreshes immediately on that edge. */
    val appForeground = MutableStateFlow(false)
    private var startedActivities = 0

    fun onActivityStarted() {
        startedActivities++
        appForeground.value = true
        // Back in the app, the finished reply is on screen:
        // its notification has done its job.
        ReplyNotifier.cancel(appContext)
    }

    fun onActivityStopped() {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) appForeground.value = false
    }

    val dataDirs = DataDirManager(appContext, prefs)
    val http = VibeHttpClient()
    val repository = VibeRepository(appContext, prefs, dataDirs, http)

    /** Guard #1: lmkd-aware memory policy. Critical trim
     * unloads the model — but never under an active
     * generation: backgrounding mid-thinking (screenshot
     * crop) must not error the reply. */
    val memoryGuard = LmkdMemoryGuard(
        appContext, appScope, appForeground, repository.modelLoaded,
    ) {
        appScope.launch { repository.unloadModelIfIdle() }
    }

    /** Guard #2: OS + native thermal policy. */
    val thermalGovernor = ThermalGovernor(appContext, repository, appScope, appForeground)

    /** Guard #4: idle auto-unload countdown. */
    val idleTimer = AutoUnloadIdleTimer(repository, appScope, prefs)

    /** LAN worker lifecycle (uses Guard #3, the foreground service). */
    val lanWorker = LanWorkerController(appContext, repository, prefs, appScope)

    val downloads = DownloadController(appContext, dataDirs, appScope, hfToken = { prefs.hfToken.takeIf { it.isNotBlank() } })

    /** Persistent chat sessions (drawer history). */
    val chatHistory = ChatHistoryStore(dataDirs)

    /** Named assistants (pals). */
    val pals = PalStore(appContext, dataDirs)

    /** The user's own profile ("My Profile"), local only. */
    val profile = UserProfileStore(appContext, dataDirs)

    /** Projects grouping chat threads and file associations. */
    val projects = ProjectStore(dataDirs)

    /** MCP connector server configurations (no runtime on-device yet). */
    val connectors = ConnectorStore(dataDirs)

    /** Built-in connector tools: gallery, calendar, contacts.
     * The foreground flow drives the confirmation gate's
     * notification (posted only while backgrounded). */
    val deviceTools = DeviceTools(
        appContext, prefs, appForeground,
        grid = RepositoryGridGateway(repository, prefs),
    )

    /** Agent skills (stored intent; no agent mode on-device yet). */
    val skills = SkillStore(dataDirs)

    /** Agent workspace files (no agent mode on-device yet). */
    val agentWorkspace = AgentWorkspace(dataDirs)

    /** Saved Vibe Bench runs (benchmark history). */
    val benchmarkHistory = BenchmarkHistoryStore(dataDirs)
    val deviceBenchmark = com.vibelocal.app.data.DeviceBenchmarkStore(dataDirs)

    /** Read-aloud for chat replies (Android system voice for now;
     * the local Piper engine is not wired yet — see VoiceReader). */
    val voiceReader = VoiceReader(appContext)

    /** Read-only Hugging Face Hub API client (model search + file lists). */
    val hfApi = HfApi()

    init {
        memoryGuard.start()
        thermalGovernor.start()
    }
}

class VibeLocalApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // App-owned import/camera/skill temp files cannot resume
        // after process death. Remove orphans synchronously, before
        // any activity can create a fresh temp file with the same
        // name. This is metadata-only work plus unlinks.
        runCatching { CacheMaintenance.cleanupOrphanedTempFiles(cacheDir) }
        // Before anything touches the bridge: tell the native engine where
        // the packaged llama-server lives (`nativeLibraryDir`, holding
        // `libllama_server.so`). The engine captures this at first start;
        // a later call cannot change a running engine. Ignored when the
        // native library failed to load (SafeBridge reports it, and the
        // app keeps working in HTTP-fallback mode).
        com.vibelocal.app.core.SafeBridge.setNativeLibraryDir(
            applicationInfo.nativeLibraryDir
        )
        container = AppContainer(this)
        // Bound only stale platform shader-cache entries, off the
        // startup path. Recent entries are kept, so this never
        // trades launch/GPU-load smoothness for storage.
        container.appScope.launch(Dispatchers.IO) {
            runCatching {
                val deviceProtected = createDeviceProtectedStorageContext()
                CacheMaintenance.trimShaderCaches(
                    listOf(
                        cacheDir,
                        codeCacheDir,
                        deviceProtected.cacheDir,
                        deviceProtected.codeCacheDir,
                    ),
                )
            }
        }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) =
                container.onActivityStarted()
            override fun onActivityStopped(activity: Activity) =
                container.onActivityStopped()
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        // Launcher icon halo follows the accent, switched only
        // once the activity finishes (see LauncherIcon).
        // Request the stored accent so an upgrade/first launch
        // syncs on the first finish, never during startup.
        LauncherIcon.install(this)
        LauncherIcon.request(container.prefs.accentColor)
    }
}