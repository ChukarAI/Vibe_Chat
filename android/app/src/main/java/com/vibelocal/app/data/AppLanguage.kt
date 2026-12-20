package com.vibelocal.app.data

import java.util.Locale

/**
 * Interface language (Settings → Language). SYSTEM follows the
 * device. RTL languages change text only — the layout always
 * stays left-to-right (user, 2026-12-19): MainActivity forces
 * LTR layout direction and Compose provides Ltr, so picking
 * Persian never mirrors the UI.
 *
 * Digits are always Latin (nu-latn), whatever the language:
 * the drawer strip showed Persian digits for CPU/RAM/Temp
 * (String.format under a Persian locale) beside a Latin
 * battery number (Int.toString) — user screenshot
 * 2026-12-20. Technical numbers (tok/s, %, °C, model sizes)
 * read the same in every language, and data formats (hex
 * keys, CSV) must never localise.
 */
enum class AppLanguage(val locale: Locale?) {
    SYSTEM(null),
    ENGLISH(Locale.US),
    CHINESE(Locale.forLanguageTag("zh-CN-u-nu-latn")),
    GERMAN(Locale.forLanguageTag("de-u-nu-latn")),
    FRENCH(Locale.forLanguageTag("fr-u-nu-latn")),
    SPANISH(Locale.forLanguageTag("es-u-nu-latn")),
    JAPANESE(Locale.forLanguageTag("ja-u-nu-latn")),
    PERSIAN(Locale.forLanguageTag("fa-u-nu-latn")),
    RUSSIAN(Locale.forLanguageTag("ru-u-nu-latn")),
    ARABIC(Locale.forLanguageTag("ar-u-nu-latn")),
    HINDI(Locale.forLanguageTag("hi-u-nu-latn")),
}

/** Same language/region, Latin digits forced. */
fun Locale.withLatinDigits(): Locale =
    runCatching {
        Locale.Builder().setLocale(this).setExtension('u', "nu-latn").build()
    }.getOrDefault(this)
