package com.vibelocal.app.util

import android.os.Build
import com.vibelocal.app.core.socDisplayName

/**
 * The real device this phone is — measured from [android.os.Build], never
 * a hard-coded hardware profile (HF-1.2/HF-1.3). The leaderboard profile
 * and the Vibe Bench submission identity both come from here, so a run is
 * always recorded under the device that actually ran it.
 *
 * On a Nothing Phone (2a) this is profile id "nothing_a065" and label
 * "Nothing A065" — the label is the measured model string, not a
 * selectable profile name (HF-1.5).
 */
object DeviceProfile {

    /** Stable profile id, e.g. "nothing_a065". */
    val profileId: String = slug("${Build.MANUFACTURER} ${Build.MODEL}")

    /** Human-readable measured device string, e.g. "Nothing A065". */
    val deviceLabel: String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android device" }

    /**
     * Commercial device name for benchmark submissions:
     * `ro.product.marketname` only (e.g. "Nothing Phone (2a)").
     * The user-visible device name setting (Settings.Global
     * DEVICE_NAME) is deliberately NOT a fallback: users rename
     * their phone to personal strings ("Mohmmad's phone"), and
     * submitting that as the commercial name would leak it to the
     * leaderboard. Null when no marketname is reported; the
     * board/model code stays in `device_model` and the field is
     * omitted. The exact value is visible in the submission
     * preview.
     */
    fun commercialDeviceName(): String? =
        systemProperty("ro.product.marketname")

    /**
     * SoC identity for benchmark grouping. Android's own
     * SOC_MODEL/SOC_MANUFACTURER (API 31+) first, `ro.soc.model`
     * as the fallback, resolved through the same marketing-name
     * table as My Device (MT6886 -> "MediaTek Dimensity 7200 Pro").
     * Null only when the device reports nothing usable — never
     * the literal "unknown".
     */
    fun socChip(): String? {
        val manufacturer = if (Build.VERSION.SDK_INT >= 31) {
            Build.SOC_MANUFACTURER.cleanReported()
        } else {
            null
        }
        val model = if (Build.VERSION.SDK_INT >= 31) {
            Build.SOC_MODEL.cleanReported()
        } else {
            null
        } ?: systemProperty("ro.soc.model")
        if (model == null && manufacturer == null) return null
        return socDisplayName(
            manufacturer = manufacturer,
            model = model,
            hardware = Build.HARDWARE,
        ).marketing.cleanReported()
    }

    /** Hidden Android system property, or null when unreadable. */
    private fun systemProperty(name: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, name, "") as? String).cleanReported()
    }.getOrNull()

    private fun String?.cleanReported(): String? =
        this?.trim()?.takeIf {
            it.isNotBlank() && !it.equals("unknown", ignoreCase = true)
        }

    private fun slug(raw: String): String {
        val slug = raw.lowercase()
            .map { c -> if (c.isLetterOrDigit()) c else '_' }
            .joinToString("")
            .trim('_')
            .replace(Regex("_+"), "_")
        return slug.ifBlank { "android_device" }
    }
}
