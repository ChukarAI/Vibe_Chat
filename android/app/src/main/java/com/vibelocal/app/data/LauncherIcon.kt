package com.vibelocal.app.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/**
 * Theme-matched launcher icon with a slowly moving halo
 * (user, 2026-12-12: the halo colour follows the chosen theme,
 * and like a clock/Duolingo icon its position changes with
 * time — lightest method, no background worker, no battery
 * cost).
 *
 * Android launcher icons are static resources, so each accent
 * gets four `activity-alias` entries in the manifest, one per
 * halo position (top-right, bottom-right, bottom-left,
 * top-left), each with its own adaptive icon (silver gradient
 * + halo blob in the accent colour at that corner; SILVER is
 * grey, lemon YELLOW only when that theme is chosen, BLACK
 * goes charcoal with a white VL). 9 accents x 4 positions =
 * 36 aliases, exactly one enabled at a time, so the launcher
 * always shows a single Vibe Local entry.
 *
 * The position is picked from the current hour in 6-hour
 * blocks and re-applied on app open and on accent change —
 * no worker, no alarm, no battery cost; the halo simply sits
 * in a different corner next time the app is opened in a new
 * block. Switching uses [PackageManager.DONT_KILL_APP], so
 * the running app is not restarted. Some launchers refresh
 * the icon slowly or only after a restart — that is launcher
 * behaviour, not an app error; the enabled alias is correct
 * immediately.
 */
object LauncherIcon {

    /** Halo corner suffixes, clockwise from top-right. */
    private val positions = listOf("Tr", "Br", "Bl", "Tl")

    /** Position index for [hour] (0-23): one corner per 6h. */
    fun positionForHour(hour: Int): Int = (hour.coerceIn(0, 23) / 6) % 4

    /** Alias class name; must match AndroidManifest. */
    private fun aliasName(accent: AccentColor, position: Int): String {
        val name = accent.name.lowercase()
            .replaceFirstChar { it.uppercase() }
        return "com.vibelocal.app.MainActivity$name${positions[position]}"
    }

    /**
     * Enable the alias for [accent] at the current time-of-day
     * halo position and disable the rest. Idempotent:
     * components already in the right state are left untouched,
     * so calling this on every app start is free. Enable first,
     * then disable, so there is never a moment with no launcher
     * entry. Failures are swallowed — a launcher icon must
     * never crash the app.
     */
    fun apply(
        context: Context,
        accent: AccentColor,
        hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    ) {
        runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val wanted = aliasName(accent, positionForHour(hour))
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
                for (position in positions.indices) {
                    val name = aliasName(candidate, position)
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
            }
        }
    }
}
