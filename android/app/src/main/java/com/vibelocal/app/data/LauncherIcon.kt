package com.vibelocal.app.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Theme-matched launcher icon (user, 2026-12-12: "if the user
 * set a blue theme, the app's halo on their phone should turn
 * blue too — I want the user's phone theme to be the way they
 * want it").
 *
 * Android launcher icons are static resources, so each accent
 * gets its own `activity-alias` in the manifest with its own
 * adaptive icon (silver gradient + halo blob in the accent
 * colour; SILVER keeps the C1A1 yellow halo, BLACK goes
 * charcoal with a white VL). Exactly one alias is enabled at a
 * time, so the launcher always shows a single Vibe Local entry
 * whose halo matches the chosen accent.
 *
 * Switching uses [PackageManager.DONT_KILL_APP], so the running
 * app is not restarted. Some launchers refresh the icon slowly
 * or only after a restart — that is launcher behaviour, not an
 * app error; the enabled alias is correct immediately.
 */
object LauncherIcon {

    /** Alias class name per accent; must match AndroidManifest. */
    private fun aliasName(accent: AccentColor): String = when (accent) {
        AccentColor.SILVER -> "com.vibelocal.app.MainActivitySilver"
        AccentColor.ICE -> "com.vibelocal.app.MainActivityIce"
        AccentColor.BLACK -> "com.vibelocal.app.MainActivityBlack"
        AccentColor.BEIGE -> "com.vibelocal.app.MainActivityBeige"
        AccentColor.SKY -> "com.vibelocal.app.MainActivitySky"
        AccentColor.LAVENDER -> "com.vibelocal.app.MainActivityLavender"
        AccentColor.PINK -> "com.vibelocal.app.MainActivityPink"
        AccentColor.PEACH -> "com.vibelocal.app.MainActivityPeach"
    }

    /**
     * Enable [accent]'s alias and disable the rest. Idempotent:
     * components already in the right state are left untouched,
     * so calling this on every app start is free. Enable first,
     * then disable, so there is never a moment with no launcher
     * entry. Failures are swallowed — a launcher icon must never
     * crash the app.
     */
    fun apply(context: Context, accent: AccentColor) {
        runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            for (candidate in AccentColor.entries) {
                val component = ComponentName(pkg, aliasName(candidate))
                val wanted = if (candidate == accent) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                if (candidate == accent &&
                    pm.getComponentEnabledSetting(component) != wanted
                ) {
                    pm.setComponentEnabledSetting(
                        component,
                        wanted,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
            for (candidate in AccentColor.entries) {
                if (candidate == accent) continue
                val component = ComponentName(pkg, aliasName(candidate))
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
        }
    }
}
