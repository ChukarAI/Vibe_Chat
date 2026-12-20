package com.vibelocal.app.ui.onboarding

/**
 * Pure first-run flow logic (Balloon-style onboarding, 2026-12-19):
 * Welcome -> phone check (consent) -> model -> Auto-tune ->
 * short survey -> the glass bubble morphs into the chat capsule.
 * Kept Android-free so the ordering/ranking rules are testable
 * without a device; the screen renders, this decides.
 */
/** Current onboarding flow version. Version 1 was the old
 *  single welcome screen; its `onboarding_done` flag is already
 *  true on every existing install, so gating the Balloon flow
 *  (check -> model -> tune -> survey -> morph) on that flag
 *  meant existing users never saw it. The flow therefore gates
 *  on this version instead: anyone below it sees the new flow
 *  once, fresh installs included. */
const val ONBOARDING_FLOW_VERSION = 2

/** TEMPORARY (2026-12-20): show the onboarding on every app
 *  entry so its bugs can be caught on a real device. Set to
 *  false to restore the once-per-install behaviour above;
 *  finishing or skipping still records the flow version, so
 *  nobody who already went through it sees it again after
 *  the revert. */
const val ONBOARDING_EVERY_ENTRY = true

fun shouldShowOnboarding(completedFlowVersion: Int): Boolean =
    ONBOARDING_EVERY_ENTRY || completedFlowVersion < ONBOARDING_FLOW_VERSION

enum class OnboardingStep {
    WELCOME, CHECK, MODEL, TUNE, SURVEY, MORPH;

    fun next(): OnboardingStep =
        entries.getOrElse(ordinal + 1) { MORPH }

    fun previous(): OnboardingStep =
        entries.getOrElse(ordinal - 1) { WELCOME }

    companion object {
        /** Stored step name -> step; anything unknown restarts at
         *  Welcome, a stored MODEL from the old two-step flow
         *  still resumes at the model list. */
        fun fromStored(name: String?): OnboardingStep =
            entries.firstOrNull { it.name == name } ?: WELCOME
    }
}

/** What the Auto-tune step may honestly say about this phone. */
enum class TuneMessage {
    /** Community rows exist for this phone/chip. */
    KNOWN_PHONE,

    /** The user let us check and the server has no row yet:
     *  this phone is new to Vibe Bench. */
    NEW_PHONE,

    /** The user did not let us check (or it has not run): we
     *  must not claim the phone is unknown to the server. */
    UNCHECKED,

    /** No model on the device yet, so there is nothing to tune. */
    NO_MODEL,
}

fun tuneMessage(
    hasModel: Boolean,
    communityChecked: Boolean,
    hasCommunityRows: Boolean,
): TuneMessage = when {
    !hasModel -> TuneMessage.NO_MODEL
    hasCommunityRows -> TuneMessage.KNOWN_PHONE
    communityChecked -> TuneMessage.NEW_PHONE
    else -> TuneMessage.UNCHECKED
}

/** Ranking inputs for one catalog entry on this phone. */
data class ModelFitInput(
    val id: String,
    /** True fits free RAM, false does not, null unknown yet. */
    val fits: Boolean?,
    val isOnboardingDefault: Boolean,
    val sizeBytes: Long,
    /** A real community speed/score row matched this entry. */
    val hasCommunityRow: Boolean,
    val downloaded: Boolean,
)

/**
 * Model list order for onboarding: already-downloaded first,
 * then models that fit this phone (onboarding defaults and
 * community-measured ones ahead, smaller first), unknown-fit
 * next, and models that do not fit last — never hidden, the
 * user may still choose one and the load guard warns.
 */
fun rankOnboardingModels(inputs: List<ModelFitInput>): List<ModelFitInput> =
    inputs.sortedWith(
        compareBy<ModelFitInput> { if (it.downloaded) 0 else 1 }
            .thenBy {
                when (it.fits) {
                    true -> 0
                    null -> 1
                    false -> 2
                }
            }
            .thenBy { if (it.isOnboardingDefault) 0 else 1 }
            .thenBy { if (it.hasCommunityRow) 0 else 1 }
            .thenBy { it.sizeBytes },
    )

/**
 * Merge survey picks into the profile interests line without
 * duplicating what is already there (case-insensitive, comma
 * separated — the same shape My Profile edits).
 */
fun mergeInterests(existing: String, picks: List<String>): String {
    val current = existing.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val seen = current.map { it.lowercase() }.toMutableSet()
    val merged = current.toMutableList()
    for (pick in picks) {
        val clean = pick.trim()
        if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
            merged += clean
        }
    }
    return merged.joinToString(", ")
}

/** Survey answer-style note, appended once to profile notes. */
fun mergeStyleNote(existingNotes: String, style: String?): String {
    val clean = style?.trim().orEmpty()
    if (clean.isEmpty()) return existingNotes.trim()
    val note = "Answer style: $clean"
    val current = existingNotes.trim()
    if (current.contains(note, ignoreCase = true)) return current
    return if (current.isEmpty()) note else "$current\n$note"
}
