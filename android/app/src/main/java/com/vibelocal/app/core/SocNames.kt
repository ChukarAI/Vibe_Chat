package com.vibelocal.app.core

import android.os.Build

/**
 * SoC codename → marketing name, for display only.
 *
 * Android reports chips by part number / codename (`Build.SOC_MODEL`
 * e.g. "MT6886", `Build.HARDWARE` e.g. "mt6886", "kalama", "zuma"),
 * which means nothing to most people. This table maps the common
 * ones to the name on the box ("MediaTek Dimensity 7200 Pro").
 *
 * Only mappings that are certain are included — a codename that is
 * shared by several differently-clocked marketing variants is either
 * mapped to its base part or left out entirely. Anything unknown
 * falls back to the raw value the device reported, never a guess.
 * The raw codename is kept alongside so the UI can show it small
 * and faint underneath the marketing name.
 */
/** Chip maker, for the small monochrome mark in the Processor card. */
enum class SocMaker { MEDIATEK, QUALCOMM, SAMSUNG, GOOGLE, APPLE, HISILICON }

data class SocName(
    /** Marketing name when known, otherwise the raw reported value. */
    val marketing: String,
    /** Raw codename as reported, when it differs from [marketing]. */
    val codename: String?,
    /** Maker when known; null = no logo shown, never guessed. */
    val maker: SocMaker? = null,
)

private val SOC_MARKETING_NAMES: Map<String, String> = mapOf(
    // MediaTek Dimensity / Helio (part number MTxxxx).
    "mt6789" to "MediaTek Helio G99",
    "mt6833" to "MediaTek Dimensity 700",
    "mt6835" to "MediaTek Dimensity 6100+",
    "mt6873" to "MediaTek Dimensity 800",
    "mt6875" to "MediaTek Dimensity 820",
    "mt6878" to "MediaTek Dimensity 7300",
    "mt6879" to "MediaTek Dimensity 1050",
    "mt6886" to "MediaTek Dimensity 7200 Pro",
    "mt6889" to "MediaTek Dimensity 1000",
    "mt6891" to "MediaTek Dimensity 1100",
    "mt6893" to "MediaTek Dimensity 1200",
    "mt6893z" to "MediaTek Dimensity 1300",
    "mt6895" to "MediaTek Dimensity 8000",
    "mt6895z" to "MediaTek Dimensity 8100",
    "mt6896" to "MediaTek Dimensity 8200",
    "mt6897" to "MediaTek Dimensity 8300",
    "mt6899" to "MediaTek Dimensity 8400",
    "mt6983" to "MediaTek Dimensity 9000",
    "mt6985" to "MediaTek Dimensity 9200",
    "mt6989" to "MediaTek Dimensity 9300",
    "mt6991" to "MediaTek Dimensity 9400",
    "mt6993" to "MediaTek Dimensity 9500",
    // Qualcomm Snapdragon (part number SMxxxx).
    "sm4350" to "Qualcomm Snapdragon 480",
    "sm6375" to "Qualcomm Snapdragon 695",
    "sm7125" to "Qualcomm Snapdragon 720G",
    "sm7250" to "Qualcomm Snapdragon 765G",
    "sm7325" to "Qualcomm Snapdragon 778G",
    "sm7435" to "Qualcomm Snapdragon 7s Gen 2",
    "sm7450" to "Qualcomm Snapdragon 7 Gen 1",
    "sm7475" to "Qualcomm Snapdragon 7+ Gen 2",
    "sm7550" to "Qualcomm Snapdragon 7 Gen 3",
    "sm7635" to "Qualcomm Snapdragon 7s Gen 3",
    "sm7675" to "Qualcomm Snapdragon 7+ Gen 3",
    "sm8150" to "Qualcomm Snapdragon 855",
    "sm8250" to "Qualcomm Snapdragon 865",
    "sm8350" to "Qualcomm Snapdragon 888",
    "sm8450" to "Qualcomm Snapdragon 8 Gen 1",
    "sm8475" to "Qualcomm Snapdragon 8+ Gen 1",
    "sm8550" to "Qualcomm Snapdragon 8 Gen 2",
    "sm8635" to "Qualcomm Snapdragon 8s Gen 3",
    "sm8650" to "Qualcomm Snapdragon 8 Gen 3",
    "sm8750" to "Qualcomm Snapdragon 8 Elite",
    "sm8850" to "Qualcomm Snapdragon 8 Elite Gen 5",
    // Qualcomm platform codenames, as reported by Build.HARDWARE.
    "kona" to "Qualcomm Snapdragon 865",
    "lahaina" to "Qualcomm Snapdragon 888",
    "waipio" to "Qualcomm Snapdragon 8 Gen 1",
    "kalama" to "Qualcomm Snapdragon 8 Gen 2",
    "pineapple" to "Qualcomm Snapdragon 8 Gen 3",
    "sun" to "Qualcomm Snapdragon 8 Elite",
    // Samsung Exynos (part number S5Exxxx).
    "s5e3830" to "Samsung Exynos 850",
    "s5e8535" to "Samsung Exynos 1330",
    "s5e8825" to "Samsung Exynos 1280",
    "s5e8835" to "Samsung Exynos 1380",
    "s5e8845" to "Samsung Exynos 1480",
    "s5e8855" to "Samsung Exynos 1580",
    "s5e9840" to "Samsung Exynos 2100",
    "s5e9925" to "Samsung Exynos 2200",
    "s5e9945" to "Samsung Exynos 2400",
    // Google Tensor (model GSxxx and platform codename).
    "gs101" to "Google Tensor",
    "whitechapel" to "Google Tensor",
    "gs201" to "Google Tensor G2",
    "cloudripper" to "Google Tensor G2",
    "gs301" to "Google Tensor G3",
    "zuma" to "Google Tensor G3",
    "gs401" to "Google Tensor G4",
    "zuma_pro" to "Google Tensor G4",
    "zumapro" to "Google Tensor G4",
    "laguna" to "Google Tensor G5",
    // Apple A-series / M-series. Unused on Android; ready for a
    // future iOS build, where the chip is reported by these names.
    "a12" to "Apple A12 Bionic",
    "a13" to "Apple A13 Bionic",
    "a14" to "Apple A14 Bionic",
    "a15" to "Apple A15 Bionic",
    "a16" to "Apple A16 Bionic",
    "a17pro" to "Apple A17 Pro",
    "a17_pro" to "Apple A17 Pro",
    "a18" to "Apple A18",
    "a18pro" to "Apple A18 Pro",
    "a18_pro" to "Apple A18 Pro",
    "a19" to "Apple A19",
    "a19pro" to "Apple A19 Pro",
    "a19_pro" to "Apple A19 Pro",
    "m1" to "Apple M1",
    "m1pro" to "Apple M1 Pro",
    "m1_pro" to "Apple M1 Pro",
    "m1max" to "Apple M1 Max",
    "m1_max" to "Apple M1 Max",
    "m1ultra" to "Apple M1 Ultra",
    "m1_ultra" to "Apple M1 Ultra",
    "m2" to "Apple M2",
    "m2pro" to "Apple M2 Pro",
    "m2_pro" to "Apple M2 Pro",
    "m2max" to "Apple M2 Max",
    "m2_max" to "Apple M2 Max",
    "m2ultra" to "Apple M2 Ultra",
    "m2_ultra" to "Apple M2 Ultra",
    "m3" to "Apple M3",
    "m3pro" to "Apple M3 Pro",
    "m3_pro" to "Apple M3 Pro",
    "m3max" to "Apple M3 Max",
    "m3_max" to "Apple M3 Max",
    "m4" to "Apple M4",
    "m4pro" to "Apple M4 Pro",
    "m4_pro" to "Apple M4 Pro",
    "m4max" to "Apple M4 Max",
    "m4_max" to "Apple M4 Max",
)

/**
 * GPU that is part of each SoC above, keyed the same way.
 * The GPU is silicon on the same die, so this is as certain
 * as the marketing name — used only when the GLES renderer
 * probe reports nothing (the Nothing Phone (2a) / MT6886
 * card sat at "Not detected" that way, user 2026-12-15).
 * Only mappings that are certain are included; a missing
 * entry means unknown, never a guess. Core counts (MC4,
 * MP7…) are omitted: the card shows the GPU model.
 */
private val SOC_GPU_NAMES: Map<String, String> = mapOf(
    // MediaTek.
    "mt6789" to "Mali-G57",
    "mt6833" to "Mali-G57",
    "mt6835" to "Mali-G57",
    "mt6873" to "Mali-G57",
    "mt6875" to "Mali-G57",
    "mt6878" to "Mali-G615",
    "mt6886" to "Mali-G610",
    "mt6889" to "Mali-G77",
    "mt6891" to "Mali-G77",
    "mt6893" to "Mali-G77",
    "mt6893z" to "Mali-G77",
    "mt6895" to "Mali-G610",
    "mt6895z" to "Mali-G610",
    "mt6896" to "Mali-G610",
    "mt6897" to "Mali-G615",
    "mt6899" to "Mali-G720",
    "mt6983" to "Mali-G710",
    "mt6985" to "Immortalis-G715",
    "mt6989" to "Immortalis-G720",
    "mt6991" to "Immortalis-G925",
    // Qualcomm.
    "sm4350" to "Adreno 619",
    "sm6375" to "Adreno 619",
    "sm7125" to "Adreno 618",
    "sm7250" to "Adreno 620",
    "sm7325" to "Adreno 642L",
    "sm7435" to "Adreno 710",
    "sm7450" to "Adreno 644",
    "sm7475" to "Adreno 725",
    "sm7550" to "Adreno 720",
    "sm7675" to "Adreno 732",
    "sm8150" to "Adreno 640",
    "sm8250" to "Adreno 650",
    "sm8350" to "Adreno 660",
    "sm8450" to "Adreno 730",
    "sm8475" to "Adreno 730",
    "sm8550" to "Adreno 740",
    "sm8635" to "Adreno 735",
    "sm8650" to "Adreno 750",
    "sm8750" to "Adreno 830",
    "sm8850" to "Adreno 840",
    "kona" to "Adreno 650",
    "lahaina" to "Adreno 660",
    "waipio" to "Adreno 730",
    "kalama" to "Adreno 740",
    "pineapple" to "Adreno 750",
    "sun" to "Adreno 830",
    // Samsung Exynos.
    "s5e3830" to "Mali-G52",
    "s5e8535" to "Mali-G68",
    "s5e8825" to "Mali-G68",
    "s5e8835" to "Mali-G68",
    "s5e8845" to "Xclipse 530",
    "s5e8855" to "Xclipse 540",
    "s5e9840" to "Mali-G78",
    "s5e9925" to "Xclipse 920",
    "s5e9945" to "Xclipse 940",
    // Google Tensor.
    "gs101" to "Mali-G78",
    "whitechapel" to "Mali-G78",
    "gs201" to "Mali-G710",
    "cloudripper" to "Mali-G710",
    "gs301" to "Immortalis-G715s",
    "zuma" to "Immortalis-G715s",
    "gs401" to "Mali-G715",
    "zuma_pro" to "Mali-G715",
    "zumapro" to "Mali-G715",
)

/**
 * Certain GPU model for this device's SoC, or null when the
 * SoC is not in the table. [model] is `Build.SOC_MODEL`
 * (API 31+, may be null), [hardware] is `Build.HARDWARE`.
 */
fun gpuNameForSoc(model: String?, hardware: String?): String? {
    val reported = listOfNotNull(model, hardware)
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
    for (raw in reported) {
        val key = raw.lowercase().replace(' ', '_')
        val gpu = SOC_GPU_NAMES[key]
            ?: PART_NUMBER.find(key)?.value?.let { SOC_GPU_NAMES[it] }
        if (gpu != null) return gpu
    }
    return null
}

/** Part-number token inside a reported value, e.g. "SM8550-AB" → "sm8550". */
private val PART_NUMBER = Regex("""(mt\d{4}z?|sm\d{4}|s5e\d{4}|gs\d{3})""")

/** "exynos2400" / "kirin9000s" already carry the marketing number. */
private val EXYNOS_RAW = Regex("""exynos(\d{3,4})""")
private val KIRIN_RAW = Regex("""kirin(\d{3,4}[a-z]?)""")

/**
 * Resolve the display name for this device's SoC from whatever the
 * device reports. [model] is `Build.SOC_MODEL` (API 31+, may be
 * null), [hardware] is `Build.HARDWARE`, [manufacturer] is
 * `Build.SOC_MANUFACTURER` (used only for the unknown fallback).
 */
fun socDisplayName(
    manufacturer: String?,
    model: String?,
    hardware: String?,
): SocName {
    val reported = listOfNotNull(model, hardware)
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }

    for (raw in reported) {
        val key = raw.lowercase().replace(' ', '_')
        val marketing = SOC_MARKETING_NAMES[key]
            ?: PART_NUMBER.find(key)?.value?.let { SOC_MARKETING_NAMES[it] }
            ?: EXYNOS_RAW.matchEntire(key)?.let { "Samsung Exynos ${it.groupValues[1]}" }
            ?: KIRIN_RAW.matchEntire(key)?.let {
                "HiSilicon Kirin ${it.groupValues[1].uppercase()}"
            }
        if (marketing != null) {
            return SocName(
                marketing = marketing,
                codename = raw,
                maker = when {
                    marketing.startsWith("MediaTek") -> SocMaker.MEDIATEK
                    marketing.startsWith("Qualcomm") -> SocMaker.QUALCOMM
                    marketing.startsWith("Samsung") -> SocMaker.SAMSUNG
                    marketing.startsWith("Google") -> SocMaker.GOOGLE
                    marketing.startsWith("Apple") -> SocMaker.APPLE
                    marketing.startsWith("HiSilicon") -> SocMaker.HISILICON
                    else -> null
                },
            )
        }
    }

    val fallback = listOfNotNull(
        manufacturer?.trim()?.takeIf { it.isNotBlank() },
        reported.firstOrNull(),
    ).joinToString(" ").ifBlank { "—" }
    return SocName(marketing = fallback, codename = null)
}

/**
 * The SoC model this device actually reports, from every source
 * that carries it: `Build.SOC_MODEL` (API 31+) first, then the
 * `ro.soc.model` system property, then `ro.board.platform`
 * (MediaTek boards report the part number there, e.g. mt6886).
 *
 * This exists because `Build.SOC_MODEL` alone is NOT reliable:
 * on the Nothing Phone (2a) it comes back empty/unknown and
 * `Build.HARDWARE` is the board codename, so a fallback keyed
 * only on those two never matched the table and the GPU card
 * stayed at "Not detected" even though MT6886 -> Mali-G610 was
 * in it (user, 2026-12-15). The benchmark identity already knew
 * to read `ro.soc.model`; now every SoC/GPU lookup shares this
 * one resolution, so they cannot disagree again.
 */
fun reportedSocModel(): String? =
    (if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else null)
        .cleanReported()
        ?: androidSystemProperty("ro.soc.model")
        ?: androidSystemProperty("ro.board.platform")

/** SoC maker as reported: `Build.SOC_MANUFACTURER`, else the property. */
fun reportedSocManufacturer(): String? =
    (if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else null)
        .cleanReported()
        ?: androidSystemProperty("ro.soc.manufacturer")

/** Hidden Android system property, or null when unreadable/blank. */
internal fun androidSystemProperty(name: String): String? = runCatching {
    val clazz = Class.forName("android.os.SystemProperties")
    val get = clazz.getMethod("get", String::class.java, String::class.java)
    (get.invoke(null, name, "") as? String).cleanReported()
}.getOrNull()

private fun String?.cleanReported(): String? =
    this?.trim()?.takeIf {
        it.isNotBlank() && !it.equals("unknown", ignoreCase = true)
    }
