package com.vibelocal.app.ui.common

import android.content.Context
import com.vibelocal.app.R
import com.vibelocal.app.core.KnownError
import com.vibelocal.app.core.classifyKnownError

/**
 * The cause of a raw engine/server/download failure in the
 * selected app language (user, 2026-12-26). Known causes map
 * to their string; unknown causes say so instead of leaking
 * the raw English error into the UI. The raw text belongs in
 * logcat, not in a Hindi/Persian/... error bubble.
 */
fun localizedErrorCause(context: Context, raw: String?): String {
    val res = when (classifyKnownError(raw.orEmpty())) {
        KnownError.OUT_OF_MEMORY -> R.string.error_cause_oom
        KnownError.MODEL_FILE_MISSING -> R.string.error_cause_model_missing
        KnownError.NETWORK -> R.string.error_cause_network
        KnownError.SERVER_UNAVAILABLE -> R.string.error_cause_server_stopped
        KnownError.DOWNLOAD_TOKEN -> R.string.error_cause_download_token
        KnownError.DOWNLOAD_NOT_FOUND -> R.string.error_cause_download_not_found
        KnownError.DOWNLOAD_INTEGRITY -> R.string.error_cause_download_integrity
        KnownError.DOWNLOAD_INTERRUPTED ->
            R.string.error_cause_download_interrupted
        KnownError.TIMEOUT -> R.string.chat_error_timeout
        KnownError.CONTEXT_OVERFLOW -> R.string.chat_error_context_full
        KnownError.LENGTH_LIMIT -> R.string.chat_error_length
        KnownError.IMAGE_UNSUPPORTED -> R.string.chat_error_image_unsupported
        KnownError.TUCY_TOKENIZER_MISSING ->
            R.string.error_cause_tucy_tokenizer
        KnownError.TUCY_RUNNER_FAILED -> R.string.error_cause_tucy_runner
        KnownError.MODEL_FILE_CORRUPT -> R.string.error_cause_model_corrupt
        KnownError.UNKNOWN -> R.string.error_cause_unknown
    }
    return context.getString(res)
}
