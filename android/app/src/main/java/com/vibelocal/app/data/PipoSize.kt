package com.vibelocal.app.data

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R

/**
 * Diameter of the circle the active agent's PIPO lives in
 * at the top of the chat (Settings -> Customization, where
 * the preview wears the same circle). MEDIUM is the
 * original 46 dp, aligned with the top-bar discs; the larger
 * steps intentionally rise above that row. Stored as the enum
 * name in [AppPrefs.pipoSize]; unknown stored values fall back
 * to MEDIUM.
 */
enum class PipoSize(val sizeDp: Dp, val labelRes: Int) {
    SMALL(34.dp, R.string.avatar_size_small),
    MEDIUM(46.dp, R.string.avatar_size_medium),
    LARGE(56.dp, R.string.avatar_size_large),
    EXTRA_LARGE(68.dp, R.string.avatar_size_extra_large),
}
