package com.vibelocal.app.ui.onboarding

import android.content.Context
import androidx.annotation.StringRes
import com.vibelocal.app.R
import com.vibelocal.app.core.ModelCandidate

/**
 * The reference's published mobile model catalog (Wave B2 resolution
 * of parity spec §8 Q1). Source: `models/mobile.json` in the
 * reference's upstream conf repo, HEAD `b3830c6`, fetched 2026-12-08:
 * 25 entries, 17 Android (all engine `llama`), plus
 * Voltron-1.3 Mini added 2026-12-15 at the user's request
 * (18 entries shown). The "13-model" figure
 * in older research matches no current source and is not used.
 *
 * CAVEAT: the reference's main clone contains NO loader for
 * `mobile.json` — the released app falls back to a legacy catalog —
 * so which list the Play Store Hub actually shows is still
 * unverified on a real phone. Present these as the reference's
 * published mobile catalog, not as device-verified. The onboarding
 * step uses this list (plus the real device's free RAM for the fit
 * check); it does NOT use the engine's own Scan & Match recommender,
 * which tiers by the phone's RAM bucket and offers any registry model
 * that fits comfortably — onboarding offers only the three small
 * defaults below as a first model.
 *
 * `isOnboarding` flags the three first-run defaults: LFM 2 (700M),
 * Gemma 3 (1B), Qwen 3.5 (0.8B).
 */
/** Precompiled: toCandidate() runs per catalog card composition
 * and per fit-filter pass; the pattern never changes. */
private val CATALOG_QUANT_REGEX =
    Regex("(UD-Q2_K_XL|Q2_0_g64|MXFP4|Q\\d+_K_M|Q\\d+_K_S|Q\\d+_0|Q1_0)")

data class MobileCatalogEntry(
    /** "<hf-repo>/<file.gguf>" — the download id. */
    val id: String,
    val name: String,
    /** What it is good for (catalog text, localised). */
    @StringRes val descriptionRes: Int,
    val sizeBytes: Long,
    /** "<hf-repo>/<mmproj-file.gguf>", null when text-only. */
    val mmprojId: String?,
    val mmprojSizeBytes: Long?,
    val forceCpu: Boolean,
    val supportsThinking: Boolean,
    val badges: List<String>,
    val isOnboarding: Boolean,
    /**
     * Magnet URI for the same file, when a torrent source is
     * known; null (every current entry) means Hugging Face only.
     * Never invent one: it must point at the exact catalog file.
     */
    val magnetUri: String? = null,
    /**
     * Expected lowercase hex SHA-256 of the file. Pinned for
     * all 18 entries on 2026-12-21 from the Hugging Face API
     * (`/api/models/<repo>/tree/main`, `lfs.oid`); where the
     * published catalog size differed slightly from the API's
     * `lfs.size`, [sizeBytes] was corrected to the API value so
     * the size and the hash describe the same file.
     */
    val sha256: String? = null,
    /** Parameter label from the leaderboard row, when known. */
    val paramsLabel: String? = null,
    /** Exact leaderboard quant, when the filename alone would
     * not parse it back (Q6_K, NVFP4, UD-Q8_K_XL). */
    val quantLabel: String? = null,
) {
    /** "<owner>/<repo>" — id is "<owner>/<repo>/<file.gguf>". */
    val repo: String get() = id.substringBeforeLast("/")
    val filename: String get() = id.substringAfterLast("/")
    /**
     * Quant tag parsed from the filename (Q4_K_M, Q4_0, Q1_0,
     * Q2_0_g64, UD-Q2_K_XL, MXFP4, …); the catalog carries no quant
     * field. "unknown" when the filename has no tag — community
     * speed/score rows then never match this entry, rather than a
     * row for a different quant being shown on its card.
     */
    val quant: String get() = quantLabel ?: CATALOG_QUANT_REGEX.find(filename)?.value ?: "unknown"
    val mmprojFilename: String? get() = mmprojId?.substringAfterLast("/")
    /** Total bytes to fetch (model + mmproj when present). */
    val totalSizeBytes: Long get() = sizeBytes + (mmprojSizeBytes ?: 0L)
    /**
     * False only for the MTP entry: multi-token-prediction draft
     * weights are not a standalone chat model, so onboarding never
     * offers them as a first model (they stay in the catalog list).
     */
    val standalone: Boolean get() = !id.contains("-MTP-")

    /**
     * A [ModelCandidate] for the existing [DownloadController]: the
     * download URL is the Hugging Face resolve URL for the file.
     * Parameter counts are not in the catalog, so they are 0.0 —
     * onboarding shows size + RAM need, never a param count. The size
     * IS the catalog's measured file size, so [ModelCandidate.sizeSource]
     * is "measured" and the mmproj/badges/forceCpu ride along (Wave G).
     */
    fun toCandidate(context: Context? = null): ModelCandidate {
        return ModelCandidate(
            modelId = name,
            hfRepo = repo,
            filename = filename,
            quant = quant,
            family = "dense",
            totalParamsB = 0.0,
            activeParamsB = 0.0,
            sizeBytes = sizeBytes,
            downloadUrl = "https://huggingface.co/$repo/resolve/main/$filename",
            estRamMb = sizeBytes / (1024 * 1024) + 512,
            fit = "ram",
            ngl = 0,
            reasons = context?.let { listOf(it.getString(descriptionRes)) } ?: emptyList(),
            estSpeedupVsDense7b = 0.0,
            sizeSource = "measured",
            mmprojFilename = mmprojFilename,
            mmprojSizeBytes = mmprojSizeBytes ?: 0L,
            badges = badges,
            forceCpu = forceCpu,
            magnetUri = magnetUri,
            sha256 = sha256,
        )
    }

    /** Same as [toCandidate], for the vision projector file. */
    fun toMmprojCandidate(): ModelCandidate? {
        val mmprojFile = mmprojFilename ?: return null
        val mmprojRepo = mmprojId!!.substringBeforeLast("/")
        return ModelCandidate(
            modelId = "$name (mmproj)",
            hfRepo = mmprojRepo,
            filename = mmprojFile,
            quant = "mmproj",
            family = "dense",
            totalParamsB = 0.0,
            activeParamsB = 0.0,
            sizeBytes = mmprojSizeBytes ?: 0L,
            downloadUrl = "https://huggingface.co/$mmprojRepo/resolve/main/$mmprojFile",
            estRamMb = 0,
            fit = "ram",
            ngl = 0,
            reasons = emptyList(),
            estSpeedupVsDense7b = 0.0,
        )
    }
}

/** Android entries of the published mobile catalog, in file order. */
val MOBILE_CATALOG_ANDROID: List<MobileCatalogEntry> = listOf(
    MobileCatalogEntry(
        id = "LiquidAI/LFM2.5-VL-3B-GGUF/LFM2.5-VL-3B-Q4_0.gguf",
        name = "LFM2.5-VL-3B",
        descriptionRes = R.string.catalog_desc_lfm25_vl_3b,
        sizeBytes = 1593894944L,
        mmprojId = "LiquidAI/LFM2.5-VL-3B-GGUF/mmproj-LFM2.5-VL-3B-Q8_0.gguf",
        mmprojSizeBytes = 583109120L,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("vision", "fast"),
        isOnboarding = false,
        sha256 = "364224c6bd45b4ff4bf8af71f7be384ea166fa0f573d68bc0b6e10ef9ae7ae58",
    ),
    MobileCatalogEntry(
        id = "LiquidAI/LFM2.5-2.6B-GGUF/LFM2.5-2.6B-Q4_K_M.gguf",
        name = "LFM2.5-2.6B",
        descriptionRes = R.string.catalog_desc_lfm25_26b,
        sizeBytes = 1674455040L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking", "agentic"),
        isOnboarding = false,
        sha256 = "02a8b7e17487d326e46d68ce0ba24211e1b80a14c4cd0597fa73c1cd697f52ed",
    ),
    MobileCatalogEntry(
        id = "LiquidAI/LFM2.5-VL-1.6B-GGUF/LFM2.5-VL-1.6B-Q4_0.gguf",
        name = "LFM 2.5 VL (1.6B)",
        descriptionRes = R.string.catalog_desc_lfm25_vl_16b,
        sizeBytes = 695752480L,
        mmprojId = "LiquidAI/LFM2.5-VL-1.6B-GGUF/mmproj-LFM2.5-VL-1.6b-Q8_0.gguf",
        mmprojSizeBytes = 583109888L,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("vision"),
        isOnboarding = false,
        sha256 = "8186364a4e7c3ad30f6dd3d3b7a4e0074c77dd91eed6cad5d8be9090ce285804",
    ),
    MobileCatalogEntry(
        id = "LiquidAI/LFM2.5-1.2B-Thinking-GGUF/LFM2.5-1.2B-Thinking-Q4_K_M.gguf",
        name = "LFM 2.5 Thinking (1.2B)",
        descriptionRes = R.string.catalog_desc_lfm25_thinking_12b,
        sizeBytes = 730899072L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking"),
        isOnboarding = false,
        sha256 = "4a1e1824f71091f368137b6966094461019f6af3a5aadd96033bee59fc9eaeea",
    ),
    MobileCatalogEntry(
        id = "LiquidAI/LFM2-700M-GGUF/LFM2-700M-Q4_K_M.gguf",
        name = "LFM 2 (700M)",
        descriptionRes = R.string.catalog_desc_lfm2_700m,
        sizeBytes = 468624320L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("fast", "everyday"),
        isOnboarding = true,
        sha256 = "684e8406dc13321452b3f6aeca432776e2a6a7e1ad6c23f7887b8fe3efbe2efa",
    ),
    MobileCatalogEntry(
        // Voltron-1.3 Mini: Akahsizrr's finetune of
        // LiquidAI/LFM3-1.7B (huggingface.co/Akahsizrr/
        // voltron-1.3-mini, safetensors only there); the GGUF
        // is bartowski's imatrix Q4_K_M quant of it, size
        // verified via the HF API 2026-12-15.
        id = "bartowski/Akahsizrr_voltron-1.3-mini-GGUF/Akahsizrr_voltron-1.3-mini-Q4_K_M.gguf",
        name = "Voltron-1.3 Mini",
        descriptionRes = R.string.catalog_desc_voltron_13_mini,
        sizeBytes = 1297909312L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking"),
        isOnboarding = false,
        sha256 = "a2b488892214d724797f4af766b9e434ee7f0e54a9aa98bb122c4149b4bea8ca",
    ),
    MobileCatalogEntry(
        id = "unsloth/gemma-4-E2B-it-GGUF/gemma-4-E2B-it-Q4_K_M.gguf",
        name = "Gemma 4 E2B IT",
        descriptionRes = R.string.catalog_desc_gemma4_e2b,
        sizeBytes = 3106738272L,
        mmprojId = "unsloth/gemma-4-E2B-it-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 985654080L,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("vision", "fast", "thinking"),
        isOnboarding = false,
        sha256 = "740185b21d22ceb83a11c3aa62ad5842ef32c70f6096d756bbee85a1e4ec34b8",
    ),
    MobileCatalogEntry(
        id = "unsloth/gemma-4-E4B-it-qat-mobile-GGUF/gemma-4-E4B-it-qat-UD-Q2_K_XL.gguf",
        name = "Gemma 4 E4B IT (QAT)",
        descriptionRes = R.string.catalog_desc_gemma4_e4b_qat,
        sizeBytes = 3219532192L,
        mmprojId = "unsloth/gemma-4-E4B-it-qat-mobile-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 990372672L,
        forceCpu = true,
        supportsThinking = true,
        badges = listOf("vision", "thinking"),
        isOnboarding = false,
        sha256 = "79dde517866cfbb5c00230b530de17910fc7fc78f8827554d0e14281ce5faf03",
    ),
    MobileCatalogEntry(
        id = "unsloth/gemma-4-E2B-it-qat-mobile-GGUF/gemma-4-E2B-it-qat-UD-Q2_K_XL.gguf",
        name = "Gemma 4 E2B IT (QAT)",
        descriptionRes = R.string.catalog_desc_gemma4_e2b_qat,
        sizeBytes = 2186186784L,
        mmprojId = "unsloth/gemma-4-E2B-it-qat-mobile-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 985654080L,
        forceCpu = true,
        supportsThinking = true,
        badges = listOf("vision", "fast", "thinking"),
        isOnboarding = false,
        sha256 = "0a5bbc20f91f92da96ab4870fa71b356c45b8500a7b8b9c3e0eb48359b72da28",
    ),
    MobileCatalogEntry(
        id = "ggml-org/gemma-3-1b-it-GGUF/gemma-3-1b-it-Q4_K_M.gguf",
        name = "Gemma 3 (1B)",
        descriptionRes = R.string.catalog_desc_gemma3_1b,
        sizeBytes = 806058240L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("fast", "everyday"),
        isOnboarding = true,
        sha256 = "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135",
    ),
    MobileCatalogEntry(
        id = "unsloth/Qwen3.5-4B-GGUF/Qwen3.5-4B-Q4_K_M.gguf",
        name = "Qwen 3.5 (4B)",
        descriptionRes = R.string.catalog_desc_qwen35_4b,
        sizeBytes = 2740937888L,
        mmprojId = "unsloth/Qwen3.5-4B-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 672423616L,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking", "vision"),
        isOnboarding = false,
        sha256 = "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
    ),
    MobileCatalogEntry(
        id = "unsloth/Qwen3.5-2B-GGUF/Qwen3.5-2B-Q4_K_M.gguf",
        name = "Qwen 3.5 (2B)",
        descriptionRes = R.string.catalog_desc_qwen35_2b,
        sizeBytes = 1280835840L,
        mmprojId = "unsloth/Qwen3.5-2B-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 668227264L,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking", "vision"),
        isOnboarding = false,
        sha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
    ),
    MobileCatalogEntry(
        id = "unsloth/Qwen3.5-0.8B-GGUF/Qwen3.5-0.8B-Q4_K_M.gguf",
        name = "Qwen 3.5 (0.8B)",
        descriptionRes = R.string.catalog_desc_qwen35_08b,
        sizeBytes = 532517120L,
        mmprojId = "unsloth/Qwen3.5-0.8B-GGUF/mmproj-F16.gguf",
        mmprojSizeBytes = 204987232L,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking", "vision"),
        isOnboarding = true,
        sha256 = "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
    ),
    MobileCatalogEntry(
        id = "ggml-org/SmolLM3-3B-GGUF/SmolLM3-Q4_K_M.gguf",
        name = "SmolLM 3 (3B)",
        descriptionRes = R.string.catalog_desc_smollm3_3b,
        sizeBytes = 1915305312L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("thinking", "multilingual"),
        isOnboarding = false,
        sha256 = "8334b850b7bd46238c16b0c550df2138f0889bf433809008cc17a8b05761863e",
    ),
    MobileCatalogEntry(
        id = "prism-ml/Ternary-Bonsai-8B-gguf/Ternary-Bonsai-8B-Q2_0_g64.gguf",
        name = "Ternary Bonsai (8B)",
        descriptionRes = R.string.catalog_desc_ternary_bonsai_8b,
        sizeBytes = 2310125920L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("efficient"),
        isOnboarding = false,
        sha256 = "e17b298d84ee78797916ae5c2ecc8211469cc65cccfe3080cd9a9bb503fbc55e",
    ),
    MobileCatalogEntry(
        id = "prism-ml/Bonsai-8B-gguf/Bonsai-8B-Q1_0.gguf",
        name = "Bonsai (8B)",
        descriptionRes = R.string.catalog_desc_bonsai_8b,
        sizeBytes = 1158654496L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("fast", "everyday"),
        isOnboarding = false,
        sha256 = "284a335aa3fb2ced3b1b01fcb40b08aa783e3b70832767f0dd2e3fdfa134bd54",
    ),
    MobileCatalogEntry(
        id = "prism-ml/Bonsai-27B-gguf/Bonsai-27B-Q1_0.gguf",
        name = "Bonsai (27B)",
        descriptionRes = R.string.catalog_desc_bonsai_27b,
        sizeBytes = 3803452480L,
        mmprojId = "prism-ml/Bonsai-27B-gguf/Bonsai-27B-mmproj-Q8_0.gguf",
        mmprojSizeBytes = 629246880L,
        forceCpu = false,
        supportsThinking = true,
        badges = listOf("vision", "thinking", "efficient"),
        isOnboarding = false,
        sha256 = "17ef842e47450caeb8eaa3ebfbbab5d2f2278b62b79be107985fb69a2f819aa0",
    ),
    MobileCatalogEntry(
        id = "prithivMLmods/Qwen3.5-0.8B-MTP-GGUF/Qwen3.5-0.8B.Q4_K_M.gguf",
        name = "Qwen 3.5 (0.8B) · MTP",
        descriptionRes = R.string.catalog_desc_qwen35_08b_mtp,
        sizeBytes = 541903680L,
        mmprojId = null,
        mmprojSizeBytes = null,
        forceCpu = false,
        supportsThinking = false,
        badges = listOf("MTP", "Q4_K_M"),
        isOnboarding = false,
        sha256 = "5299ead9d218984b28aba772079104c3a2d422f579fc02d7b54a5029db515e00",
    ),
)

/**
 * HF repo id for an installed file, only when the app catalog
 * carries that exact filename at that exact byte size and the
 * match is unique. Anything else — a manually added file, a
 * renamed copy, a different size — returns null and the field is
 * omitted; the repo is never guessed from the filename alone.
 */
fun catalogHfRepoId(filename: String, sizeBytes: Long): String? =
    MOBILE_CATALOG_ANDROID
        .filter { it.filename == filename && it.sizeBytes == sizeBytes }
        .singleOrNull()
        ?.repo
