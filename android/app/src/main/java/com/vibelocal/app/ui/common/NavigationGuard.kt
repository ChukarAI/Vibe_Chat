package com.vibelocal.app.ui.common

import android.os.SystemClock

/**
 * App-wide navigation debounce (user, 2026-12-13: tapping Back on a
 * Settings sub-page sometimes landed on Chat instead of the Settings
 * landing — the sub-page and landing back discs sit in exactly the
 * same spot, so an accidental double-tap fired both).
 *
 * One shared timestamp for EVERY navigation step — destination
 * changes in MainScreen, Settings sub-page open/back, project
 * detail open/back, drawer close, picker dismiss — so a second
 * step chained within [WINDOW_MS] of the first is swallowed,
 * whichever screen it lands on. A deliberate tap after the window
 * works normally; 400 ms is above a double-tap interval and below
 * the time it takes to read the new screen and aim again.
 */
object NavigationGuard {
    private const val WINDOW_MS = 400L

    @Volatile
    private var lastNavigationAtMs = 0L

    /** True (and records the step) when navigation may proceed. */
    fun tryNavigate(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNavigationAtMs < WINDOW_MS) return false
        lastNavigationAtMs = now
        return true
    }
}
