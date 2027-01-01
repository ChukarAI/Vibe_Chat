package com.vibelocal.app.core

/**
 * Which optional context belongs in one chat payload.
 *
 * Profile details, the profile photo and connector capabilities used
 * to be injected into every turn. On a small local model that made
 * them salient in ordinary conversation: greetings came back with
 * Phone control, profile interests and the photo, and thinking spent
 * itself on machinery the user had not asked about (2026-12-17).
 *
 * The rule now is need-to-know per turn. This pure classifier looks
 * at the newest user request (plus the previous user request for a
 * short continuation such as "yes, do it") and only admits the
 * profile, photo or connector groups that request actually calls
 * for. Everything else is absent from the prompt, not merely
 * instructed to stay quiet.
 */
enum class PromptConnector {
    GALLERY,
    CALENDAR,
    CONTACTS,
    WEB,
    FILES,
    REMINDERS,
    LOCATION,
    GMAIL,
    PHONE,
    GRID,
    CRON,
    SMART_HOME,
}

data class PromptContextNeeds(
    val profile: Boolean = false,
    val profilePhoto: Boolean = false,
    val connectors: Set<PromptConnector> = emptySet(),
    /** The user asked what access/capabilities exist, rather than
     *  asking for one connector action. A compact status list is
     *  enough; full tool specs stay out. */
    val connectorCatalog: Boolean = false,
) {
    operator fun plus(other: PromptContextNeeds): PromptContextNeeds =
        PromptContextNeeds(
            profile = profile || other.profile,
            profilePhoto = profilePhoto || other.profilePhoto,
            connectors = connectors + other.connectors,
            connectorCatalog = connectorCatalog || other.connectorCatalog,
        )
}

fun promptContextNeeds(
    latestUserText: String,
    previousUserText: String? = null,
): PromptContextNeeds {
    val latest = normalizePromptText(latestUserText)
    if (latest.isBlank()) return PromptContextNeeds()

    var needs = directNeeds(latest)
    if (isContinuation(latest) && !previousUserText.isNullOrBlank()) {
        needs += directNeeds(normalizePromptText(previousUserText))
    }
    return needs.withoutRefusedContext(latest)
}

/**
 * A web action the user explicitly asked for, as a ready tool
 * call — or null when they only asked whether searching is
 * possible, talked about searching, or gave no topic.
 *
 * Small local models reliably fail this step on their own
 * (2027-01-01): told Browser & search was available, LFM3
 * answered "search about new AI news" with invented results
 * under a literal "[Searching...]" line, and a bare URL with
 * "I don't have live web browsing". The model never emitted
 * the tool-call block, so the Allow dialog never appeared.
 * An explicit request therefore does not wait for the model
 * to volunteer the call: the app makes it, the existing
 * per-search Allow dialog shows the exact query/URL, and the
 * real result is handed to the model to answer from.
 */
fun explicitWebToolCall(rawText: String): ToolCall? {
    val text = rawText.trim()
    if (text.isEmpty()) return null
    val lower = text.lowercase()
    if (listOf(
            "do not search", "don't search", "dont search",
            "do not use connectors", "without searching",
            "no internet", "offline only",
            "سرچ نکن", "جستجو نکن", "بدون اینترنت",
        ).any { it in lower }
    ) return null
    // Writing about a search/browser is not asking for one.
    if (Regex(
            "^(write|explain|describe|tell me about|what is|" +
                "how does|how do)\\b",
        ).containsMatchIn(lower) &&
        !lower.startsWith("what is http")
    ) return null

    val url = Regex("""https?://[^\s<>"']+""")
        .find(text)?.value
        ?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
    if (url != null) {
        val rest = text.replace(url, " ").trim()
            .trim('.', '!', '?', ' ')
        val asksToRead = rest.isEmpty() || listOf(
            "check", "open", "read", "fetch", "look", "search",
            "visit", "summarize", "summarise", "what", "tell",
            "ببین", "باز کن", "بخون", "بخوان", "چک کن",
        ).any { it in rest.lowercase() }
        if (asksToRead) {
            return ToolCall("web_fetch", mapOf("url" to url))
        }
    }

    // Local-data searches belong to their own connectors.
    if (listOf(
            "my photos", "my gallery", "my files", "my downloads",
            "my documents", "my contacts", "my calendar",
            "my email", "my inbox", "عکسام", "فایل هام",
            "مخاطب هام", "تقویمم", "ایمیلم",
        ).any { it in lower }
    ) return null

    val patterns = listOf(
        Regex(
            "(?i)^(?:please\\s+)?(?:can|could|would)\\s+you\\s+" +
                "(?:please\\s+)?(?:do\\s+a\\s+)?search\\s+" +
                "(?:about|for)\\s+(.+)$",
        ),
        Regex(
            "(?i)^(?:please\\s+)?search\\s+(?:about|for)\\s+(.+)$",
        ),
        Regex(
            "(?i)^(?:please\\s+)?(?:can|could|would)\\s+you\\s+" +
                "(?:please\\s+)?search\\s+(.+?)\\s+(?:on|in|using|via)\\s+" +
                "(?:the\\s+)?(?:internet|web|google|browser|" +
                "[a-z0-9-]+\\.[a-z]{2,})\\b.*$",
        ),
        Regex(
            "(?i)^(?:please\\s+)?search\\s+(.+?)\\s+" +
                "(?:on|in|using|via)\\s+(?:the\\s+)?" +
                "(?:internet|web|google|browser|" +
                "[a-z0-9-]+\\.[a-z]{2,})\\b.*$",
        ),
        Regex("(?i)^(?:please\\s+)?google\\s+(.+)$"),
        Regex(
            "(?i)^(?:please\\s+)?look\\s+up\\s+(.+?)\\s+" +
                "(?:online|on\\s+the\\s+(?:internet|web))\\b.*$",
        ),
        Regex(
            "^(?:در\\s+اینترنت\\s+|تو\\s+اینترنت\\s+|آنلاین\\s+)?" +
                "(?:سرچ|جستجو|جست‌وجو)\\s+کن\\s+" +
                "(?:درباره\\s+|برای\\s+)?(.+)$",
        ),
        Regex("^(.+?)\\s+(?:رو|را)\\s+(?:سرچ|جستجو|جست‌وجو)\\s+کن.*$"),
    )
    for (pattern in patterns) {
        val topic = pattern.find(text)?.groupValues?.getOrNull(1)
            ?.let { cleanWebQuery(it) } ?: continue
        if (topic.isNotBlank()) {
            return ToolCall("web_search", mapOf("query" to topic))
        }
    }
    return null
}

private fun cleanWebQuery(raw: String): String {
    var query = raw.trim().trim('.', '!', '?', '،', '؟')
    val site = Regex(
        "(?i)\\s+(?:on|in|at)\\s+([a-z0-9-]+\\.[a-z]{2,})\\s*$",
    ).find(query)
    if (site != null) {
        query = query.removeRange(site.range).trim() +
            " site:" + site.groupValues[1].lowercase()
    }
    query = query.replace(
        Regex(
            "(?i)\\s+(?:on|in|using|via)\\s+(?:the\\s+)?" +
                "(?:internet|web|google|browser|online)\\s*$",
        ),
        "",
    ).trim().trim('.', '!', '?')
    return query
}

private fun directNeeds(text: String): PromptContextNeeds {
    val connectors = mutableSetOf<PromptConnector>()
    val catalog = containsAny(
        text,
        "connectors", "connector",
        "what can you access", "what access do you have",
        "what can you do on my phone", "what can you do with my phone",
        "can you access my phone", "access to my phone",
        "کانکتور", "به چی دسترسی داری", "به چه چیزهایی دسترسی داری",
        "دسترسی داری", "می تونی دسترسی داشته باشی",
        "روی گوشیم چه کارهایی می تونی", "روی گوشی من چه کارهایی می تونی",
        "به گوشیم دسترسی داری", "دسترسی به گوشیم",
    )
    if (catalog) connectors += PromptConnector.entries

    if (containsAny(
            text,
            "gallery", "my gallery", "my photos", "my pictures",
            "photo album", "recent photos", "latest photo",
            "photos on my phone", "pictures on my phone",
            "find a photo", "find my photo", "search my photos",
            "look at my photos", "see my photos", "my screenshots",
            "گالری", "گالریم", "عکس هام", "عکسام", "عکس های من",
            "عکس های اخیرم", "آخرین عکسم", "آخرین عکس",
            "عکس های گوشیم", "عکس های گوشی", "تصاویرم",
            "آلبومم", "آلبوم عکس", "اسکرین شات هام",
            "عکسامو ببین", "عکس هامو ببین", "به عکسام دسترسی",
            "عکس ها رو ببین", "عکس ها را ببین", "تصاویر من",
            "عکس پیدا کن", "دنبال عکس", "آخرین عکس ها",
        )
    ) connectors += PromptConnector.GALLERY

    if (containsAny(
            text,
            "my calendar", "my schedule", "my events", "my meetings",
            "my appointments", "what do i have today",
            "what do i have tomorrow", "what is on my calendar",
            "تقویمم", "تقویم من", "تقویم رو چک", "جلسه هام", "قرارهام",
            "برنامه ام چیه", "برنامه م چیه", "فردا چه برنامه ای دارم",
            "امروز چه برنامه ای دارم", "چه قرارهایی دارم", "تقویم رو ببین", "تقویم را ببین",
            "تقویم چک کن", "امروز چی دارم", "فردا چی دارم",
            "قرار بعدی", "جلسه بعدی", "برنامه امروز",
            "برنامه فردا", "رویدادهای من", "قرار دارم",
        )
    ) connectors += PromptConnector.CALENDAR

    if (containsAny(
            text,
            "my contacts", "in my contacts", "contact list",
            "phone number for", "phone number of",
            "مخاطب هام", "مخاطبام", "تو مخاطب ها", "در مخاطب ها",
            "شماره تماس", "شماره موبایل", "مخاطبین", "مخاطب ها",
            "شماره اش چنده", "شماره ش چنده", "شماره او چنده",
        )
    ) connectors += PromptConnector.CONTACTS

    if (containsAny(
            text,
            "search the web", "search online", "search the internet",
            "search about", "search for", "connect to internet",
            "connect to the internet",
            "search on the internet", "search in the internet",
            "search on internet", "search in internet",
            "search on the web", "search in the web",
            "browse the internet", "browse the web", "browse online",
            "can you browse", "could you browse",
            "internet access", "access the internet",
            "access to the internet", "online access",
            "search google", "google it", "google this",
            "look it up online", "look this up", "latest news",
            "current news", "today s news", "weather today",
            "weather tomorrow", "current price", "price today",
            "read this page", "open this link", "http://", "https://",
            "سرچ کن", "جستجو کن", "تو اینترنت", "در اینترنت", "آنلاین بگرد",
            "جستجو در اینترنت", "جست و جو در اینترنت",
            "سرچ در اینترنت", "سرچ تو اینترنت", "اینترنت سرچ",
            "با مرورگر سرچ", "با مرورگرم سرچ", "تو مرورگر سرچ",
            "مرورگر اینترنت", "دسترسی به اینترنت",
            "آخرین خبر", "خبرهای امروز", "آب و هوا", "هوا چطوره",
            "هوای امروز",
            "هوای فردا", "قیمت امروز", "قیمت الان", "آخرین قیمت",
            "قیمت دلار", "نرخ ارز", "نرخ دلار", "قیمت طلا",
            "خبر امروز", "اخبار امروز", "آخرین اخبار", "سرچ",
            "جست و جو کن", "اینترنت رو بگرد", "وب رو بگرد",
            "تو وب", "در وب", "لینک رو باز کن", "لینک را باز کن",
            "این سایت", "صفحه وب", "آب و هوای", "هواشناسی",
        ) ||
        // The exact phone phrasing that missed (2026-12-31):
        // "can you do a search on the internet with my
        // internet browser?" matched no fixed phrase, so no
        // web tool and no unavailable-connector note reached
        // the model and it denied access outright. Word order
        // around search/internet/browser varies too much for
        // phrases alone; these stay anchored to a search or
        // browse verb so writing about browsers admits nothing.
        Regex(
            "\\bsearch\\b.{0,24}\\b(on|in|using|with|via)\\b" +
                ".{0,24}\\b(internet|web|browser|online)\\b",
        ).containsMatchIn(text) ||
        Regex(
            "\\b(browse|search|google)\\b.{0,16}" +
                "\\b(internet|web|online)\\b",
        ).containsMatchIn(text) ||
        Regex(
            "\\b(internet|web) browser\\b.{0,32}" +
                "\\b(search|browse|look up)\\b",
        ).containsMatchIn(text) ||
        Regex(
            "\\b(search|browse|look up)\\b.{0,32}" +
                "\\b(internet|web) browser\\b",
        ).containsMatchIn(text) ||
        Regex(
            "\\bbrowser\\b.{0,24}\\b(search|browse|look up)\\b",
        ).containsMatchIn(text)
    ) connectors += PromptConnector.WEB

    if (containsAny(
            text,
            "my files", "my downloads", "my documents",
            "find the file", "find a file", "read the file",
            "in downloads", "in documents",
            "فایل هام", "فایل های من", "دانلودها", "دانلود هام",
            "اسنادم", "سند هام", "فایل رو پیدا", "فایل را پیدا",
            "فایل رو بخون", "فایل را بخوان", "پرونده هام",
            "پرونده های من", "پرونده رو بخون", "پرونده پیدا کن",
            "فایل پیدا کن", "دنبال فایل", "دانلودها رو ببین",
        )
    ) connectors += PromptConnector.FILES

    if (containsAny(
            text,
            "remind me", "set a reminder", "set an alarm",
            "my reminders", "list reminders",
            "یادآوری کن", "یادآوری بذار", "یادم بنداز", "یادم بینداز",
            "آلارم بذار",
            "یادآوری هام", "یادآوری های من", "یادآوری بزار",
            "یادآور بذار", "زنگ یادآوری",
        )
    ) connectors += PromptConnector.REMINDERS

    if (containsAny(
            text,
            "where am i", "my location", "near me", "nearby",
            "directions to", "route to", "on the map",
            "find the address", "address of",
            "کجام", "موقعیتم", "موقعیت من", "نزدیک من", "نزدیکم",
            "نزدیک ترین", "نزدیکترین", "مسیریابی",
            "مسیر تا", "چطور برم", "آدرس", "روی نقشه",
            "کجا هستم", "الان کجام", "موقعیت الان", "مکان من",
        )
    ) connectors += PromptConnector.LOCATION

    if (containsAny(
            text,
            "my email", "my emails", "my inbox", "in gmail",
            "search gmail", "check my mail", "read my email",
            "ایمیلم", "ایمیل هام", "اینباکس", "جیمیل",
            "ایمیل رو چک", "ایمیلم رو چک",
        )
    ) connectors += PromptConnector.GMAIL

    if (containsAny(
            text,
            "phone control", "control my phone", "operate my phone",
            "read the screen",
            "what is on the screen", "what s on the screen",
            "open the app", "open app", "tap on", "click on",
            "type into", "scroll down", "scroll up",
            "in another app", "on my phone itself",
            "گوشی رو کنترل", "گوشی را کنترل", "صفحه رو بخون",
            "صفحه را بخوان", "روی صفحه چیه", "اپ رو باز کن",
            "برنامه رو باز کن", "اپلیکیشن رو باز کن",
            "روش بزن", "روی اون بزن", "تایپ کن تو", "اسکرول کن",
            "تو یه اپ دیگه", "در یک برنامه دیگر",
        ) || Regex("""\bopen\s+[a-z][a-z0-9 ]{1,30}\s+app\b""")
            .containsMatchIn(text)
    ) connectors += PromptConnector.PHONE

    // Grid / API-provider relevance (2026-12-19): nodes and
    // providers are need-to-know exactly like the other
    // connectors. The request must actually call for a
    // capability the chat model itself does not have — asking
    // for an image, speech, transcription, another device/model
    // or an API provider. Merely mentioning an image ("describe
    // this image") or writing about speech does not admit it;
    // generation/command phrasing does.
    if (containsAny(
            text,
            "vibe grid", "the grid", "grid node", "grid nodes",
            "my other device", "my other devices", "other device",
            "my pc", "on my computer", "my laptop", "my server",
            "api provider", "api providers", "external api",
            "use the api", "via api", "through the api",
            "generate an image", "generate image", "create an image",
            "make an image", "draw me", "draw an image",
            "image generation", "generate a picture",
            "create a picture", "make a picture",
            "text to speech", "read it aloud", "read this aloud",
            "say it out loud", "speak this", "voice it",
            "transcribe", "transcription", "speech to text",
            "bigger model", "stronger model", "another model",
            "embedding", "embeddings",
            "گرید", "نود", "دستگاه دیگه", "دستگاه دیگر",
            "کامپیوترم", "لپ تاپم", "سرورم",
            "ارائه دهنده api", "پروایدر", "با api", "از طریق api",
            "عکس بساز", "عکس تولید کن", "تصویر بساز",
            "تصویر تولید کن", "یه عکس بکش", "یک عکس بکش",
            "عکس درست کن", "تصویر درست کن", "تولید عکس",
            "تولید تصویر", "نقاشی بکش",
            "با صدا بخون", "بلند بخون", "صداش کن", "تبدیل متن به صدا",
            "تبدیل صدا به متن", "رونویسی کن", "پیاده کن صدا",
            "مدل بزرگتر", "مدل بزرگ تر", "مدل قوی تر", "مدل دیگه", "مدل دیگر",
        )
    ) connectors += PromptConnector.GRID

    if (containsAny(
            text,
            "schedule a job", "scheduled job", "every day at",
            "every night at", "cron", "at 2am", "at 2 am",
            "while i sleep", "overnight",
            "زمان بندی کن", "زمانبندی", "کرون", "هر روز ساعت",
            "هر شب ساعت", "ساعت ۲ شب", "ساعت دو شب",
            "وقتی خوابم", "نصف شب انجام", "کار زمان بندی شده",
        )
    ) connectors += PromptConnector.CRON

    if (containsAny(
            text,
            "smart home", "home assistant", "kettle", "smart plug",
            "turn on the light", "turn off the light",
            "turn on the lamp", "turn off the lamp",
            "lights on", "lights off", "the heater", "thermostat",
            "خانه هوشمند", "هوم اسیستنت", "کتری", "پریز هوشمند",
            "چراغ رو روشن", "چراغ را روشن", "چراغ رو خاموش",
            "چراغ را خاموش", "لامپ رو روشن", "لامپ را روشن",
            "بخاری رو روشن", "بخاری را روشن", "سماور",
            "وسایل خانه", "دستگاه های خانه",
        )
    ) connectors += PromptConnector.SMART_HOME

    val profilePhoto = containsAny(
        text,
        "profile photo", "profile picture", "photo of me",
        "picture of me", "my face", "what do i look like",
        "describe how i look", "describe my appearance",
        "عکس پروفایل", "عکس پروفایلم", "عکس من", "عکسم",
        "چهره ام", "چهره م", "قیافه ام", "قیافه م",
        "چه شکلی ام", "چه شکلیم", "ظاهرم چطوره",
    ) && !containsAny(
        text,
        "find my photo", "search my photo", "find a photo",
        "عکس هام", "عکس های من", "گالری",
    )

    // "Profile photo" alone is a photo request; it must not
    // drag the whole profile (interests, notes) in with it.
    val profileText = text
        .replace("profile photo", " ")
        .replace("profile picture", " ")
        .replace("عکس پروفایلم", " ")
        .replace("عکس پروفایل", " ")
    val profile = containsAny(
        profileText,
        "my profile", "about me", "who am i", "what is my name",
        "what s my name", "what do you call me", "my interests",
        "my preferences", "what do you know about me",
        "based on my interests", "based on what i like",
        "recommend something for me", "suggest something for me",
        "write my bio", "write a bio for me", "my resume",
        "my cv", "cover letter for me",
        "پروفایلم", "پروفایل من", "علایقم", "علاقه هام",
        "منو می شناسی", "درباره ام چی می دونی",
        "علاقه مندی هام", "درباره من", "من کی ام", "من کیم",
        "اسمم چیه", "چی صدام می کنی", "سلیقه ام", "سلیقه م",
        "ترجیحم", "بر اساس علایق", "بر اساس سلیقه",
        "برای من پیشنهاد بده", "مناسب من پیشنهاد",
        "بیوگرافی من", "رزومه ام", "رزومه م",
    )

    return PromptContextNeeds(
        profile = profile,
        profilePhoto = profilePhoto,
        connectors = connectors,
        connectorCatalog = catalog,
    )
}

private fun PromptContextNeeds.withoutRefusedContext(
    text: String,
): PromptContextNeeds {
    var result = this
    if (containsAny(
            text,
            "do not use my profile", "don t use my profile",
            "ignore my profile", "without my profile",
            "از پروفایلم استفاده نکن", "پروفایلم رو نادیده بگیر",
            "بدون پروفایلم",
        )
    ) {
        result = result.copy(profile = false, profilePhoto = false)
    }
    if (containsAny(
            text,
            "do not use my photo", "don t use my photo",
            "ignore my photo", "do not look at my photo",
            "از عکسم استفاده نکن", "عکسم رو نبین", "عکس پروفایلم رو نبین",
        )
    ) {
        result = result.copy(profilePhoto = false)
    }
    if (containsAny(
            text,
            "do not use connectors", "don t use connectors",
            "do not connect", "don t connect", "without tools",
            "do not use tools", "don t use tools",
            "به کانکتورها وصل نشو", "از کانکتور استفاده نکن",
            "بدون ابزار", "ابزار استفاده نکن",
        )
    ) {
        result = result.copy(
            connectors = emptySet(),
            connectorCatalog = false,
        )
    }
    return result
}

private fun isContinuation(text: String): Boolean {
    val words = text.split(' ').filter { it.isNotBlank() }
    if (words.size > 10) return false
    return containsAny(
        text,
        "yes", "yeah", "ok", "okay", "do it", "go ahead",
        "continue", "and tomorrow", "what about", "how about",
        "also check", "then check",
        "آره", "اره", "بله", "انجامش بده", "انجام بده", "ادامه بده",
        "پس فردا چی", "فردا چی", "حالا چی", "اون رو هم چک کن",
    )
}

private fun containsAny(text: String, vararg phrases: String): Boolean =
    phrases.any { phrase ->
        val needle = normalizePromptText(phrase)
        if (needle.all { it.code < 128 }) {
            // English phrases match on word boundaries so "address"
            // does not fire inside unrelated words.
            Regex(
                "(?<![a-z0-9])" + Regex.escape(needle) +
                    "(?![a-z0-9])",
            ).containsMatchIn(text)
        } else {
            text.contains(needle)
        }
    }

private fun normalizePromptText(text: String): String =
    text.lowercase()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('\u200c', ' ')
        .replace(Regex("[^\\p{L}\\p{N}:/._-]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
