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
        // `mmproj-model-f16.gguf` is the generic projector name
        // several publishers use (MiniCPM-V, llava): "model"
        // describes the file, not which model it belongs to.
        "model", "qat",
    )

    private val QUANT = Regex(
        """^(i?q\d(_[a-z0-9]+)*|ud|tq\d(_\d)?|mxfp\d|nvfp\d|q\d_\d)$""",
    )

    /** Multimodal families whose projector ships as plain `mmproj-F16`. */
    private val GENERIC_VISION_HINTS = listOf(
        "vl", "vision", "llava", "smolvlm", "pixtral", "internvl",
        "moondream", "minicpm-v", "minicpmv", "gemma-3", "gemma-4",
        "qwen3.5", "glm-4v", "kimi-vl", "ovis", "paligemma",
        "fastvlm", "mllama", "janus",
        // Omni/multimodal models see images through their
        // projector (LFM3-Omni-2B, user 2026-12-23): without
        // these hints a generic mmproj never paired and the
        // app told the user the model can't see.
        "omni", "multimodal", "mllm", "vlm",
    )

    /** The filename itself says this is a multimodal model. */
    fun isVisionModelName(filename: String): Boolean {
        if (isMmproj(filename)) return false
        val lower = filename.lowercase()
        return GENERIC_VISION_HINTS.any { lower.contains(it) }
    }

    /**
     * Whether [projectorFilename] plausibly belongs to
     * [modelFilename]: a named projector whose stem matches (or is
     * a unique subset of) the model's, or a generic projector for
     * a known multimodal family. Used to stop a stale "default
     * mmproj" setting from riding along on every load — paired
     * with a text model it either breaks the load or makes the
     * status claim vision the model does not have.
     */
    fun isCompatible(modelFilename: String, projectorFilename: String): Boolean {
        if (isMmproj(modelFilename) || !isMmproj(projectorFilename)) return false
        val modelTokens = stemTokens(modelFilename)
        val projectorTokens = stemTokens(projectorFilename)
        if (projectorTokens.isEmpty()) return isVisionModelName(modelFilename)
        return projectorTokens == modelTokens ||
            subsetMatch(modelFilename, modelTokens, projectorTokens)
    }

    /** Stem tokens that mark a projector as belonging to the
     * vision sibling of a text model (`Qwen2.5-3B` vs
     * `mmproj-Qwen2.5-VL-3B`). */
    private val VISION_TOKENS = setOf(
        "vl", "vision", "v", "4v", "vlm", "multimodal", "image",
        // Omni/OCR/visual/mllm siblings are just as much a
        // different model as the -VL one (Qwen2.5-7B text vs
        // mmproj-Qwen2.5-Omni-7B).
        "omni", "ocr", "visual", "mllm",
    )

    /** Size token (`7b`, `1.6b`, `e2b`): which size a stem is. */
    private val SIZE_TOKEN = Regex("""^e?\d+(\.\d+)?b$""")

    /**
     * Subset pairing, either direction, with one guard: when the
     * projector stem is the superset and its extra tokens are
     * vision markers the model name does not carry, the projector
     * belongs to the model's vision sibling — pairing it with the
     * text model would break the load or fake vision. A model
     * whose own name already says vision (`llava-...` with a
     * `-vision` projector suffix) is unaffected.
     */
    private fun subsetMatch(
        modelFilename: String,
        modelTokens: Set<String>,
        projectorTokens: Set<String>,
    ): Boolean {
        if (projectorTokens.size < 3) return false
        // A size token on one side only means the other side's
        // size is unknown: `mmproj-Qwen2.5-VL-f16` is a subset
        // of both the 7B and the 32B stem, and pairing the
        // wrong size breaks the load. Conservative: no pair.
        val modelSizes = modelTokens.filter { SIZE_TOKEN.matches(it) }
        val projectorSizes =
            projectorTokens.filter { SIZE_TOKEN.matches(it) }
        if (modelSizes.isNotEmpty() != projectorSizes.isNotEmpty()) {
            return false
        }
        if (modelTokens.containsAll(projectorTokens)) return true
        if (!projectorTokens.containsAll(modelTokens)) return false
        val extra = projectorTokens - modelTokens
        return extra.none { it in VISION_TOKENS } ||
            isVisionModelName(modelFilename)
    }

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

        // Named projector whose stem is a subset of the model's
        // (a variant suffix on the model file, e.g. `-Extract`),
        // or the reverse. The size token rides in both stems, so
        // a subset match cannot pair the wrong size; require at
        // least three shared tokens and one unambiguous stem
        // (several quants of that stem are fine — highest
        // precision wins, as with the exact match above).
        val subset = projectors.filter { projector ->
            subsetMatch(modelFilename, modelTokens, stemTokens(projector))
        }
        if (subset.isNotEmpty() &&
            subset.map { stemTokens(it) }.distinct().size == 1
        ) {
            return subset.sortedByDescending { precisionRank(it) }.first()
        }

        // Generic projector (`mmproj-F16`, `mmproj-model-f16`):
        // pairs when it is the only generic projector and the
        // model is a known multimodal family. Named projectors
        // for other models in the same folder do not make it
        // ambiguous — they already failed to match this model.
        val generic = projectors.filter { stemTokens(it).isEmpty() }
        if (generic.size == 1 && isVisionModelName(modelFilename)) {
            return generic.single()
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
