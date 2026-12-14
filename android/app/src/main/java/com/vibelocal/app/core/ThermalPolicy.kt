package com.vibelocal.app.core

/**
 * The thermal "hot" signal, pure Kotlin so it can be checked
 * standalone (android/tools/thermal-policy-test).
 *
 * Heat never unloads or blocks the model (user, 2026-12-14,
 * after "inference paused (no_sensor). Model unloaded; chat
 * is blocked" on a phone with no readable sensor): the only
 * consequence of a hot reading is the fire warning in the
 * chat top bar. No sensor means not even that — a missing
 * reading is never treated as heat. The OS throttles the CPU
 * itself when it must; the app just tells the user.
 */
object ThermalPolicy {
    // PowerManager.THERMAL_STATUS_MODERATE value, duplicated so
    // this file stays Android-free.
    const val STATUS_MODERATE = 2

    /** At/above this the device counts as hot (fire warning). */
    const val HOT_CELSIUS = 42.0

    /** True only on a real hot reading; no sensor = not hot. */
    fun isHot(powerStatus: Int, effectiveCelsius: Double?): Boolean {
        val celsius = effectiveCelsius ?: return false
        return powerStatus >= STATUS_MODERATE || celsius >= HOT_CELSIUS
    }
}
