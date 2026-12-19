package com.vibelocal.app.data

import java.util.Locale

/**
 * Interface language (Settings → Language). SYSTEM follows the
 * device. RTL languages change text only — the layout always
 * stays left-to-right (user, 2026-12-19): MainActivity forces
 * LTR layout direction and Compose provides Ltr, so picking
 * Persian never mirrors the UI.
 */
enum class AppLanguage(val locale: Locale?) {
    SYSTEM(null),
    ENGLISH(Locale.US),
    PERSIAN(Locale.forLanguageTag("fa")),
}
