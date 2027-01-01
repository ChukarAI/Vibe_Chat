package com.vibelocal.app.ui.onboarding

// Standalone check for onboarding/OnboardingFlow.kt: step
// order/resume, honest Auto-tune wording inputs, model
// ranking, and the survey profile merge.

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL: $name")
    }
}

fun main() {
    // Step order and resume.
    check("welcome next is check", OnboardingStep.WELCOME.next() == OnboardingStep.CHECK)
    check("morph next stays morph", OnboardingStep.MORPH.next() == OnboardingStep.MORPH)
    check("welcome previous stays", OnboardingStep.WELCOME.previous() == OnboardingStep.WELCOME)
    check(
        "stored model resumes at model",
        OnboardingStep.fromStored("MODEL") == OnboardingStep.MODEL,
    )
    check(
        "unknown stored step restarts at welcome",
        OnboardingStep.fromStored("NOPE") == OnboardingStep.WELCOME,
    )
    check(
        "null stored step restarts at welcome",
        OnboardingStep.fromStored(null) == OnboardingStep.WELCOME,
    )

    // Auto-tune wording: never claim more than was checked.
    check(
        "no model wins over everything",
        tuneMessage(hasModel = false, communityChecked = true, hasCommunityRows = true) ==
            TuneMessage.NO_MODEL,
    )
    check(
        "rows mean known phone",
        tuneMessage(hasModel = true, communityChecked = true, hasCommunityRows = true) ==
            TuneMessage.KNOWN_PHONE,
    )
    check(
        "checked without rows is new phone",
        tuneMessage(hasModel = true, communityChecked = true, hasCommunityRows = false) ==
            TuneMessage.NEW_PHONE,
    )
    check(
        "unchecked never claims unknown phone",
        tuneMessage(hasModel = true, communityChecked = false, hasCommunityRows = false) ==
            TuneMessage.UNCHECKED,
    )

    // Ranking: downloaded first, then fits (defaults and
    // measured ahead, smaller first), unknown, then no-fit.
    fun input(
        id: String,
        fits: Boolean?,
        def: Boolean = false,
        size: Long = 1_000,
        row: Boolean = false,
        downloaded: Boolean = false,
    ) = ModelFitInput(id, fits, def, size, row, downloaded)

    val ranked = rankOnboardingModels(
        listOf(
            input("nofit", fits = false, size = 100),
            input("unknown", fits = null, size = 100),
            input("big-fit", fits = true, size = 900),
            input("small-fit", fits = true, size = 300),
            input("default-fit", fits = true, def = true, size = 800),
            input("measured-fit", fits = true, row = true, size = 700),
            input("on-device", fits = false, size = 5_000, downloaded = true),
        ),
    ).map { it.id }
    check(
        "ranking order",
        ranked == listOf(
            "on-device", "default-fit", "measured-fit",
            "small-fit", "big-fit", "unknown", "nofit",
        ),
    )
    check("ranking keeps every model", ranked.size == 7)

    // Survey merge: no duplicates, existing text preserved.
    check(
        "merge interests appends new picks",
        mergeInterests("music", listOf("coding", "chat")) == "music, coding, chat",
    )
    check(
        "merge interests dedupes case-insensitively",
        mergeInterests("Coding", listOf("coding", "chat")) == "Coding, chat",
    )
    check(
        "merge interests from blank",
        mergeInterests("", listOf("chat", " chat ", "")) == "chat",
    )
    check(
        "style note appended once",
        mergeStyleNote("likes tea", "short answers") ==
            "likes tea\nAnswer style: short answers",
    )
    check(
        "style note not duplicated",
        mergeStyleNote("Answer style: short answers", "short answers") ==
            "Answer style: short answers",
    )
    check(
        "blank style keeps notes",
        mergeStyleNote("  likes tea  ", null) == "likes tea",
    )

    println("onboarding-flow: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
