package com.vibelocal.app.ui

import com.vibelocal.app.R

/**
 * Battery icon for the current charge state. Charging always shows
 * the filled bolt; otherwise the bars follow the level in thirds:
 * up to 33% one bar, 34–66% two bars, above 66% three bars. An
 * unknown level keeps the neutral two-bar icon rather than guessing.
 */
internal fun batteryIconRes(batteryPercent: Int?, batteryCharging: Boolean): Int = when {
    batteryCharging -> R.drawable.ic_keyline_battery_charging
    batteryPercent == null -> R.drawable.ic_keyline_battery_medium
    batteryPercent <= 33 -> R.drawable.ic_keyline_battery_low
    batteryPercent <= 66 -> R.drawable.ic_keyline_battery_medium
    else -> R.drawable.ic_keyline_battery_high
}
