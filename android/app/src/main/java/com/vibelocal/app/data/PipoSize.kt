package com.vibelocal.app.data

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R

/**
 * Diameter of the circle the active agent's PIPO lives in
 * at the top of the chat (Settings -> Customization, where
 * the preview wears the same circle). All steps increased (user, 2026-12-23:
 * even the largest was still small); the circle top-aligns
 * with the top-bar buttons. Stored as the enum
 * name in [AppPrefs.pipoSize]; unknown stored values fall back
 * to MEDIUM.
 */
enum class PipoSize(val sizeDp: Dp, val labelRes: Int) {
    SMALL(48.dp, R.string.avatar_size_small),
    MEDIUM(60.dp, R.string.avatar_size_medium),
    LARGE(76.dp, R.string.avatar_size_large),
    EXTRA_LARGE(92.dp, R.string.avatar_size_extra_large),
}
