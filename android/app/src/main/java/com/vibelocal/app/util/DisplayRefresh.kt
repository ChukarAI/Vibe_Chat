package com.vibelocal.app.util

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * Refresh rates of the built-in display, in Hz.
 *
 * [currentHz] is the rate the display is running at right now —
 * on a 120 Hz phone with the system refresh-rate setting capped
 * (or an adaptive-refresh policy idling the panel) that can read
 * 90 or 60, which used to be all the app showed, so a 120 Hz
 * phone looked like a 90 Hz one. [maxHz] is the highest rate the
 * panel supports at the current resolution, from
 * [Display.getSupportedModes], so the UI can say
 * "120 Hz max · 90 Hz now" instead of underselling the screen.
 * Either may be null when the device does not report it.
 */
data class DisplayRefreshRates(
    val currentHz: Float?,
    val maxHz: Float?,
)

fun readDisplayRefreshRates(context: Context): DisplayRefreshRates? {
    val displayManager =
        context.getSystemService(DisplayManager::class.java) ?: return null
    val display = runCatching {
        displayManager.getDisplay(Display.DEFAULT_DISPLAY)
    }.getOrNull() ?: return null
    return displayRefreshRates(display)
}

fun displayRefreshRates(display: Display): DisplayRefreshRates? {
    val currentHz = runCatching { display.refreshRate }.getOrNull()
        ?.takeIf { it > 0f }
    val modes = runCatching { display.supportedModes.toList() }
        .getOrDefault(emptyList())
    val currentMode = runCatching { display.mode }.getOrNull()
    // Only modes at the resolution in use count towards the max:
    // some panels offer a higher rate only at a lower resolution,
    // and quoting that as the screen's rate would oversell it.
    val sameResolution = if (currentMode != null) {
        modes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
    } else {
        emptyList()
    }
    val supportedMaxHz = sameResolution.ifEmpty { modes }
        .maxOfOrNull { it.refreshRate }
        ?.takeIf { it > 0f }
    // The panel can never be running faster than its own max;
    // guard against a mode list that omits the active mode.
    val maxHz = when {
        supportedMaxHz == null -> currentHz
        currentHz == null -> supportedMaxHz
        else -> maxOf(supportedMaxHz, currentHz)
    }
    if (currentHz == null && maxHz == null) return null
    return DisplayRefreshRates(currentHz = currentHz, maxHz = maxHz)
}
