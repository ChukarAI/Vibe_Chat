package com.vibelocal.app.core

// Standalone check for core/PromptContext.kt: optional profile,
// photo and connector context is admitted only when the newest
// user turn calls for it.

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
    // Ordinary conversation admits nothing optional — the exact
    // greeting that used to come back reciting Phone control.
    val greeting = promptContextNeeds("سلام! امروز چه کمکی می‌تونی بکنی؟")
    check("greeting: no profile", !greeting.profile)
    check("greeting: no photo", !greeting.profilePhoto)
    check("greeting: no connectors", greeting.connectors.isEmpty())
    check("greeting: no catalog", !greeting.connectorCatalog)

    val plain = promptContextNeeds("Explain binary search simply.")
    check(
        "plain question admits nothing",
        !plain.profile && !plain.profilePhoto &&
            plain.connectors.isEmpty() && !plain.connectorCatalog,
    )

    // Writing about a domain is not using the connector.
    val draft = promptContextNeeds("Write a polite email to my boss.")
    check("email draft is not Gmail access", PromptConnector.GMAIL !in draft.connectors)
    val code = promptContextNeeds("Write code for a calendar algorithm.")
    check("calendar code is not Calendar access", PromptConnector.CALENDAR !in code.connectors)

    // Profile and photo only on request.
    check(
        "interests request admits profile",
        promptContextNeeds("علایقم چیه؟").profile,
    )
    check(
        "recommendation from interests admits profile",
        promptContextNeeds("Based on my interests, recommend a book.").profile,
    )
    val photo = promptContextNeeds("عکس پروفایلم رو توصیف کن")
    check("profile photo request admits photo", photo.profilePhoto)
    check("profile photo does not drag in interests", !photo.profile)
    val galleryPhoto = promptContextNeeds("Find my photo from the beach in my gallery")
    check(
        "gallery search is Gallery, not profile photo",
        PromptConnector.GALLERY in galleryPhoto.connectors &&
            !galleryPhoto.profilePhoto,
    )

    // Each connector group only for its own request.
    check(
        "calendar request",
        PromptConnector.CALENDAR in
            promptContextNeeds("فردا چه برنامه‌ای دارم؟").connectors,
    )
    check(
        "contacts request",
        PromptConnector.CONTACTS in
            promptContextNeeds("شماره تماس سارا تو مخاطب‌ها چیه؟").connectors,
    )
    check(
        "web request",
        PromptConnector.WEB in
            promptContextNeeds("Search the web for the latest news").connectors,
    )
    // Exact phone phrasing that denied access (2026-12-31):
    // no fixed phrase matched, so neither the tool nor the
    // off-connector note reached the model.
    check(
        "search on internet with browser admits web",
        PromptConnector.WEB in promptContextNeeds(
            "can you do a search on the internet with my " +
                "internet browser ?",
            previousUserText = "can you use connectors in this app?",
        ).connectors,
    )
    for (webText in listOf(
        "Can you search on the internet for chukars?",
        "Search in the web for today's price",
        "Use my browser to search for this",
        "Can you browse the internet?",
        "Do you have internet access?",
        "با مرورگرم سرچ کن قیمت دلار چنده",
        "جستجو در اینترنت درباره کبک",
    )) check(
        "web trigger $webText",
        PromptConnector.WEB in promptContextNeeds(webText).connectors,
    )
    check(
        "binary search is not web",
        PromptConnector.WEB !in
            promptContextNeeds("Explain binary search simply.").connectors,
    )
    check(
        "searching photos is not web",
        PromptConnector.WEB !in
            promptContextNeeds("Search my photos for a beach").connectors,
    )
    check(
        "writing about browser history is not web",
        PromptConnector.WEB !in promptContextNeeds(
            "Write an essay about internet browser history",
        ).connectors,
    )
    check(
        "files request",
        PromptConnector.FILES in
            promptContextNeeds("Find the file invoice in my downloads").connectors,
    )
    check(
        "reminder request",
        PromptConnector.REMINDERS in
            promptContextNeeds("یادم بنداز ساعت پنج زنگ بزنم").connectors,
    )
    check(
        "location request",
        PromptConnector.LOCATION in
            promptContextNeeds("Where am I right now?").connectors,
    )
    check(
        "gmail request",
        PromptConnector.GMAIL in
            promptContextNeeds("Check my inbox for the invoice").connectors,
    )
    val phone = promptContextNeeds("Open the Settings app and tap Wi-Fi")
    check(
        "phone action request",
        PromptConnector.PHONE in phone.connectors && !phone.connectorCatalog,
    )

    // Capability question: catalog only, no tool-spec teaching.
    val catalog = promptContextNeeds("به چی دسترسی داری؟")
    check("access question is catalog", catalog.connectorCatalog)
    check(
        "catalog knows every connector",
        catalog.connectors == PromptConnector.entries.toSet(),
    )

    // A short continuation inherits the previous request; a new
    // topic does not.
    val continued = promptContextNeeds(
        "آره انجامش بده",
        previousUserText = "Open the Settings app for me",
    )
    check(
        "continuation inherits phone request",
        PromptConnector.PHONE in continued.connectors,
    )
    val newTopic = promptContextNeeds(
        "سلام، یه جوک بگو",
        previousUserText = "Open the Settings app for me",
    )
    check("new topic inherits nothing", newTopic.connectors.isEmpty())

    // Explicit refusal wins over keyword matches.
    val refused = promptContextNeeds(
        "Based on my interests recommend a book, but do not use my profile",
    )
    check("refused profile stays out", !refused.profile)
    val refusedTools = promptContextNeeds(
        "Search the web for news, but do not use connectors",
    )
    check("refused connectors stay out", refusedTools.connectors.isEmpty())

    // Grid relevance: capability requests admit GRID, ordinary
    // talk about images/speech does not.
    check(
        "image generation request admits grid (en)",
        PromptConnector.GRID in
            promptContextNeeds("Generate an image of a chukar in snow")
                .connectors,
    )
    check(
        "image generation request admits grid (fa)",
        PromptConnector.GRID in
            promptContextNeeds("یه عکس بکش از یه کبک تو برف").connectors,
    )
    check(
        "grid node question admits grid",
        PromptConnector.GRID in
            promptContextNeeds("Which grid nodes are online?")
                .connectors,
    )
    check(
        "api provider request admits grid",
        PromptConnector.GRID in
            promptContextNeeds("Use the API provider for this")
                .connectors,
    )
    check(
        "tts request admits grid (fa)",
        PromptConnector.GRID in
            promptContextNeeds("این متن رو با صدا بخون").connectors,
    )
    check(
        "describing an image is not grid",
        PromptConnector.GRID !in
            promptContextNeeds("Describe this image for me").connectors,
    )
    check(
        "writing about speech is not grid",
        PromptConnector.GRID !in
            promptContextNeeds("Write a speech about spring").connectors,
    )
    check(
        "greeting admits no grid",
        PromptConnector.GRID !in
            promptContextNeeds("سلام! امروز چه کمکی می‌تونی بکنی؟")
                .connectors,
    )

    check(
        "gallery fa colloquial admits gallery",
        PromptConnector.GALLERY in
            promptContextNeeds("عکسامو ببین، آخرین عکسم چیه؟").connectors,
    )
    check(
        "gallery access question is catalog",
        promptContextNeeds("به گالریم دسترسی داری؟").connectorCatalog,
    )
    check(
        "recent photos admits gallery",
        PromptConnector.GALLERY in
            promptContextNeeds("Show my recent photos").connectors,
    )

    for ((fa, want) in listOf(
        "تقویم رو ببین امروز چی دارم" to PromptConnector.CALENDAR,
        "شماره علی چنده تو مخاطبین" to PromptConnector.CONTACTS,
        "قیمت دلار چنده سرچ کن" to PromptConnector.WEB,
        "خبر امروز چیه" to PromptConnector.WEB,
        "پرونده هام رو ببین" to PromptConnector.FILES,
        "یادآوری بذار یک ساعت دیگه" to PromptConnector.REMINDERS,
        "الان کجام" to PromptConnector.LOCATION,
    )) check("fa trigger $fa", want in promptContextNeeds(fa).connectors)


    // Explicit web requests become a real tool call the app
    // makes itself (2027-01-01: the model invented results
    // under "[Searching...]" and denied browsing a bare URL,
    // so the Allow dialog never appeared).
    check(
        "search about becomes web_search",
        explicitWebToolCall("search about new AI news .") ==
            ToolCall("web_search", mapOf("query" to "new AI news")),
    )
    check(
        "search about on a site keeps the site",
        explicitWebToolCall(
            "Search about SDT by ChukarAI on Github.com",
        ) == ToolCall(
            "web_search",
            mapOf("query" to "SDT by ChukarAI site:github.com"),
        ),
    )
    check(
        "bare URL becomes web_fetch",
        explicitWebToolCall("https://chukarai.cv/") ==
            ToolCall(
                "web_fetch",
                mapOf("url" to "https://chukarai.cv/"),
            ),
    )
    check(
        "capability question makes no call",
        explicitWebToolCall(
            "can you do a search on the internet with my " +
                "internet browser ?",
        ) == null,
    )
    check(
        "connect request makes no call",
        explicitWebToolCall("yes connect to internet now") == null,
    )
    check(
        "allowance reply makes no call",
        explicitWebToolCall("i will allow it") == null,
    )
    check(
        "local photo search makes no web call",
        explicitWebToolCall("Search my photos for a beach") == null,
    )
    check(
        "binary search makes no web call",
        explicitWebToolCall("Explain binary search simply.") == null,
    )
    check(
        "refused search makes no call",
        explicitWebToolCall(
            "Search about news, but do not search",
        ) == null,
    )
    check(
        "persian search becomes web_search",
        explicitWebToolCall("در اینترنت سرچ کن درباره کبک") ==
            ToolCall("web_search", mapOf("query" to "کبک")),
    )
    check(
        "search about admits web relevance",
        PromptConnector.WEB in
            promptContextNeeds("search about new AI news").connectors,
    )

    println("prompt-context: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
