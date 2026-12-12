package com.vibelocal.app.data

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Theme-matched launcher icon (user, 2026-12-13: the default
 * theme is grey, and if the user changes the theme the icon
 * halo changes colour with it).
 *
 * Android launcher icons are static resources, so each accent
 * gets one `activity-alias` in the manifest with its own
 * adaptive icon (silver gradient + halo blob top-right in the
 * accent colour; SILVER is plain grey with no coloured blob,
 * lemon YELLOW only when that theme is chosen, BLACK goes
 * charcoal with a white VL). Exactly one alias is enabled at
 * a time, so the launcher always shows a single entry.
 *
 * CRITICAL — why switching is deferred: disabling the alias
 * that launched the running activity makes Android close that
 * activity even with [PackageManager.DONT_KILL_APP] (the
 * process survives, the screen does not). Switching the icon
 * the moment the accent was picked therefore threw the user
 * out of the app on every theme change (2026-12-12). So an
 * accent pick only records a pending icon here; the actual
 * component switch happens exclusively once the app is fully
 * backgrounded (every activity stopped), when there is no
 * visible screen to close. The user sees the new halo next
 * time they look at the launcher, and returning to the app
 * resumes the same task. A pick followed by force-stop
 * before backgrounding simply syncs on the next backgrounding
 * after launch, because the stored accent is re-requested at
 * startup.
 *
 * Some launchers refresh the icon slowly, and a home-screen
 * shortcut pinned to the previous alias may need re-adding
 * after a switch — launcher behaviour, not an app error; the
 * enabled alias is correct immediately.
 */
object LauncherIcon {

    /** Accent whose alias should be enabled; applied only in
     * the background. */
    @Volatile
    private var pending: AccentColor? = null

    /** Activities currently started; the switch is allowed
     * only at zero. Main thread only (lifecycle callbacks). */
    private var startedCount = 0

    /** Alias class name; must match AndroidManifest. OLIVE
     * keeps the old MainActivitySky component name — renaming
     * it would orphan the persisted enabled-state of users
     * whose launcher entry it already is. */
    private fun aliasName(accent: AccentColor): String {
        if (accent == AccentColor.OLIVE) {
            return "com.vibelocal.app.MainActivitySky"
        }
        val name = accent.name.lowercase()
            .replaceFirstChar { it.uppercase() }
        return "com.vibelocal.app.MainActivity$name"
    }

    /**
     * Record that the icon should follow [accent]. Never
     * touches PackageManager, so calling this from the accent
     * picker is always safe in the foreground.
     */
    fun request(accent: AccentColor) {
        pending = accent
    }

    /**
     * Track foreground state and apply any pending switch the
     * moment the last activity stops. Call once from
     * Application.onCreate.
     */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    startedCount++
                }

                override fun onActivityStopped(activity: Activity) {
                    startedCount = (startedCount - 1).coerceAtLeast(0)
                    if (startedCount == 0) applyPending(app)
                }

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    /**
     * Enable the pending accent's alias and disable the rest.
     * Defence in depth: refuses while any activity is started,
     * whatever the caller. Idempotent — components already in
     * the right state are untouched. Enable first, then
     * disable, so there is never a moment with no launcher
     * entry. Failures are swallowed — a launcher icon must
     * never crash the app.
     */
    private fun applyPending(context: Context) {
        if (startedCount > 0) return
        val accent = pending ?: return
        runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val wanted = aliasName(accent)
            val wantedComponent = ComponentName(pkg, wanted)
            if (pm.getComponentEnabledSetting(wantedComponent) !=
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ) {
                pm.setComponentEnabledSetting(
                    wantedComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            for (candidate in AccentColor.entries) {
                val name = aliasName(candidate)
                if (name == wanted) continue
                val component = ComponentName(pkg, name)
                if (pm.getComponentEnabledSetting(component) !=
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                ) {
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
            pending = null
        }
    }
}
