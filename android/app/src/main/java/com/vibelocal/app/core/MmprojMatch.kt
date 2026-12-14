package com.vibelocal.app.core

/**
 * Pairs a vision model file with its mmproj projector file from the
 * same models folder, so loading a vision model just works instead
 * of failing every image send with the server's raw "image input
 * is not supported - hint: provide the mmproj" error (user
 * screenshot, 2026-12-14).
 *
 * Matching is deliberately conservative — a wrong projector breaks
 * the load, which is worse than none:
 *  - A named projector (`mmproj-LFM2.5-VL-1.6b-Q8_0.gguf`,
 *    `Bonsai-27B-mmproj-Q8_0.gguf`) pairs only when its stem tokens
 *    match the model stem tokens exactly once quant/format tokens
 *    are stripped from both sides.
 *  - A generic projector (`mmproj-F16.gguf`, the unsloth layout)
 *    pairs only when it is the ONLY projector in the folder and
 *    the model name is a known multimodal family.
 * Anything else returns null and the load proceeds text-only; the
 * chat then says so plainly before an image is sent.
 */
object MmprojMatch {

    /** Tokens that describe the file, not the model. */
    private val NOISE = setOf(
        "mmproj", "gguf", "instruct", "it", "chat", "base",
        "f16", "f32", "bf16", "fp16", "fp32",
    )

    private val QUANT = Regex(
        """^(i?q\d(_[a-z0-9]+)*|ud|tq\d(_\d)?|mxfp\d|nvfp\d|q\d_\d)$""",
    )

    /** Multimodal families whose projector ships as plain `mmproj-F16`. */
    private val GENERIC_VISION_HINTS = listOf(
        "vl", "vision", "llava", "smolvlm", "pixtral", "internvl",
        "moondream", "minicpm-v", "gemma-3", "gemma-4", "qwen3.5",
        "glm-4v", "kimi-vl", "ovis", "paligemma",
    )

    /** Quant suffix as one unit (`Q4_K_M`, `Q8_0`, `UD-Q4_K_XL`):
     * stripped before tokenising, or its pieces (`k`, `m`, `0`)
     * pollute the stem and no pair ever matches. */
    private val QUANT_SUFFIX = Regex(
        """[-_](ud[-_])?(i?q\d+(_[a-z0-9]+)*|tq\d+(_\d+)?|mxfp\d+|nvfp\d+)(?=[-_.]|$)""",
    )

    private fun stemTokens(filename: String): Set<String> =
        filename.lowercase()
            .removeSuffix(".gguf")
            .replace(QUANT_SUFFIX, "")
            .split(Regex("""[-_.\s]+"""))
            .filter { it.isNotBlank() && it !in NOISE && !QUANT.matches(it) }
            .toSet()

    fun isMmproj(filename: String): Boolean =
        filename.contains("mmproj", ignoreCase = true)

    /**
     * The projector filename for [modelFilename] among [filenames]
     * (the models folder listing), or null when no confident match
     * exists. The model file itself is never returned.
     */
    fun findFor(modelFilename: String, filenames: List<String>): String? {
        if (isMmproj(modelFilename)) return null
        val projectors = filenames.filter { isMmproj(it) && it != modelFilename }
        if (projectors.isEmpty()) return null
        val modelTokens = stemTokens(modelFilename)
        if (modelTokens.isEmpty()) return null

        // Named projector: exact stem match after noise stripping.
        val named = projectors.filter { stemTokens(it) == modelTokens }
        if (named.size == 1) return named.single()
        if (named.size > 1) {
            // Same stem, several quants: prefer the highest precision.
            return named.sortedByDescending { precisionRank(it) }.first()
        }

        // Generic projector: only when unambiguous and the model is
        // a known multimodal family.
        val generic = projectors.filter { stemTokens(it).isEmpty() }
        if (generic.size == 1 && projectors.size == 1) {
            val lower = modelFilename.lowercase()
            if (GENERIC_VISION_HINTS.any { lower.contains(it) }) {
                return generic.single()
            }
        }
        return null
    }

    private fun precisionRank(filename: String): Int {
        val lower = filename.lowercase()
        return when {
            "f32" in lower -> 5
            "f16" in lower || "bf16" in lower -> 4
            "q8" in lower -> 3
            "q6" in lower -> 2
            "q5" in lower -> 1
            else -> 0
        }
    }
}
