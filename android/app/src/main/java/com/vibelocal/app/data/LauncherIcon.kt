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
 * charcoal with a white VC). Exactly one alias is enabled at
 * a time, so the launcher always shows a single entry.
 *
 * CRITICAL — why switching is deferred to activity finish:
 * disabling the alias that launched the task makes Android
 * destroy that task even with [PackageManager.DONT_KILL_APP],
 * and the recents entry / home shortcut pinned to the old
 * alias then reports "app is not installed" (2026-12-14:
 * backgrounding to crop a screenshot applied the switch,
 * and returning found the app gone). Backgrounded is NOT
 * safe — the task is still alive and resumable. So an accent
 * pick only records a pending icon here; the component
 * switch happens exclusively when the last activity is
 * destroyed because it is finishing (the user backed out),
 * when no task remains to destroy. The halo therefore
 * updates after the app is closed, not merely backgrounded.
 * A pick followed by force-stop or a recents swipe (process
 * killed, no destroy callback) simply re-requests the stored
 * accent at next startup and syncs on the next finish.
 *
 * Some launchers refresh the icon slowly, and a home-screen
 * shortcut pinned to the previous alias may need re-adding
 * after a switch — launcher behaviour, not an app error; the
 * enabled alias is correct immediately.
 */
object LauncherIcon {

    /** Accent whose alias should be enabled; applied only
     * once the last activity finishes. */
    @Volatile
    private var pending: AccentColor? = null

    /** Activities currently created (task alive); the switch
     * is allowed only at zero. Main thread only. */
    private var createdCount = 0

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
     * Track task lifetime and apply any pending switch only
     * when the last activity is destroyed finishing. Call
     * once from Application.onCreate.
     */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) {
                    createdCount++
                }

                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    createdCount = (createdCount - 1).coerceAtLeast(0)
                    // Finishing only: a config-change destroy
                    // recreates into the same task, and applying
                    // then would kill that task. Backgrounding
                    // (stopped) never applies — see class doc.
                    if (createdCount == 0 && activity.isFinishing) {
                        applyPending(app)
                    }
                }
            },
        )
    }

    /**
     * Enable the pending accent's alias and disable the rest.
     * Defence in depth: refuses while any activity exists,
     * whatever the caller. Idempotent — components already in
     * the right state are untouched. Enable first, then
     * disable, so there is never a moment with no launcher
     * entry. Failures are swallowed — a launcher icon must
     * never crash the app.
     */
    private fun applyPending(context: Context) {
        if (createdCount > 0) return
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
