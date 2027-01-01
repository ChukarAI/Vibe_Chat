package com.vibelocal.app.data

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Looper
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.vibelocal.app.R
import com.vibelocal.app.core.MAX_PENDING_REMINDERS
import com.vibelocal.app.core.Reminder
import com.vibelocal.app.core.GRID_CAPABILITIES
import com.vibelocal.app.core.GridApiProvider
import com.vibelocal.app.core.GridRoute
import com.vibelocal.app.core.PromptConnector
import com.vibelocal.app.core.decideGridRoute
import com.vibelocal.app.core.normalizeGridCapability
import com.vibelocal.app.core.parseGridApiProviders
import com.vibelocal.app.core.PromptContextNeeds
import com.vibelocal.app.core.ToolCall
import com.vibelocal.app.core.ToolSpec
import com.vibelocal.app.core.allowlistMatches
import com.vibelocal.app.core.isIrreversibleActionLabel
import com.vibelocal.app.core.isSensitiveActionLabel
import com.vibelocal.app.core.parseJobBoolean
import com.vibelocal.app.core.isHeatingAppliance
import com.vibelocal.app.core.validAutoOffMinutes
import com.vibelocal.app.core.receiptKey
import com.vibelocal.app.core.canonicalRoots
import com.vibelocal.app.core.decodeWebBytes
import com.vibelocal.app.core.formatReminders
import com.vibelocal.app.core.htmlToText
import com.vibelocal.app.core.isUnderRoots
import com.vibelocal.app.core.nextReminderId
import com.vibelocal.app.core.parseReminders
import com.vibelocal.app.core.pendingReminders
import com.vibelocal.app.core.scanFiles
import com.vibelocal.app.core.isBlockedAddress
import com.vibelocal.app.core.isPrivateHost
import com.vibelocal.app.core.WebSearchHit
import com.vibelocal.app.core.duckDuckGoSearchUrls
import com.vibelocal.app.core.parseSearchResults
import com.vibelocal.app.core.ExtractResult
import com.vibelocal.app.core.extractFileText
import android.accessibilityservice.AccessibilityService
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Built-in connector tools (user, 2026-12-14): gallery,
 * calendar, contacts, browser/search, files, reminders,
 * location/maps and Gmail. Each is off by default and needs
 * its permission. On-device data goes to the local model
 * only; the browser tool is the one exception — turning it
 * on lets the model search and read public web pages, and
 * the card says so. Because a model-chosen query or URL can
 * smuggle private data off the device, every web search and
 * fetch still waits for the user's Allow, exactly like a
 * phone-control action. Gmail has no OAuth account connected
 * yet, so its tool is never advertised: the toggle is
 * stored and the card states the gap, nothing is faked.
 *
 * A tool is only advertised to the model when its toggle is
 * on AND its permission is granted, so the model can never
 * call into a permission wall. Execution re-checks both.
 */
enum class DeviceTool(val specs: List<ToolSpec>) {
    GALLERY(
        listOf(ToolSpec(
            name = "gallery_search",
            description = "Search the user's photo gallery by file " +
                "or album name. Returns matching photos with album " +
                "and date, newest first. Empty query lists the " +
                "most recent photos.",
            argumentsHint = "{\"query\":\"beach\",\"limit\":10}",
        )),
    ),
    CALENDAR(
        listOf(ToolSpec(
            name = "calendar_upcoming",
            description = "List the user's upcoming calendar " +
                "events. Optional query filters by title.",
            argumentsHint = "{\"days\":7,\"query\":\"dentist\"}",
        )),
    ),
    CONTACTS(
        listOf(ToolSpec(
            name = "contacts_search",
            description = "Search the user's contacts by name. " +
                "Returns names with phone numbers.",
            argumentsHint = "{\"query\":\"Sara\"}",
        )),
    ),
    WEB(
        listOf(
            ToolSpec(
                name = "web_search",
                description = "Search the public web. Returns " +
                    "titles, URLs and snippets. The user is " +
                    "asked to Allow each search first.",
                argumentsHint = "{\"query\":\"weather Tehran\",\"limit\":5}",
            ),
            ToolSpec(
                name = "web_fetch",
                description = "Read one public web page by URL " +
                    "and return its text. The user is asked " +
                    "to Allow each page first.",
                argumentsHint = "{\"url\":\"https://example.com\"}",
            ),
        ),
    ),
    FILES(
        listOf(
            ToolSpec(
                name = "files_search",
                description = "Search files in shared storage " +
                    "(Download, Documents) by name. Empty query " +
                    "lists recent files.",
                argumentsHint = "{\"query\":\"invoice\",\"limit\":10}",
            ),
            ToolSpec(
                name = "files_read",
                description = "Read a small text file (.txt, " +
                    ".md, .csv, .json) from Download or " +
                    "Documents by its path from files_search.",
                argumentsHint = "{\"path\":\"Download/notes.txt\"}",
            ),
        ),
    ),
    REMINDERS(
        listOf(
            ToolSpec(
                name = "reminder_set",
                description = "Set a reminder notification. " +
                    "Give minutes_from_now (1 to 10080).",
                argumentsHint =
                    "{\"title\":\"Call Sara\",\"minutes_from_now\":30}",
            ),
            ToolSpec(
                name = "reminder_list",
                description = "List pending reminders.",
                argumentsHint = "{}",
            ),
        ),
    ),
    LOCATION(
        listOf(
            ToolSpec(
                name = "location_current",
                description = "Get the phone's current location " +
                    "with the nearest place name.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "maps_search",
                description = "Find a place by name and return " +
                    "its address and coordinates.",
                argumentsHint = "{\"query\":\"Azadi Tower Tehran\"}",
            ),
        ),
    ),
    GMAIL(
        listOf(
            ToolSpec(
                name = "gmail_search",
                description = "Search the user's Gmail. Needs a " +
                    "connected Google account.",
                argumentsHint = "{\"query\":\"invoice\"}",
            ),
        ),
    ),
    PHONE(
        listOf(
            ToolSpec(
                name = "phone_read_screen",
                description = "Read the phone's current screen: " +
                    "visible text and what is tappable/editable. " +
                    "Always read before tapping or typing.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "phone_tap",
                description = "Tap by element id from " +
                    "phone_read_screen, exact text, or x/y " +
                    "coordinates 0-1000 (fallback when the " +
                    "element is only visible in the " +
                    "screenshot). Optional action_id " +
                    "makes the receipt idempotent.",
                argumentsHint = "{\"element\":\"e3\"}",
            ),
            ToolSpec(
                name = "phone_type",
                description = "Type text into the focused text " +
                    "field (tap the field first). Replaces its " +
                    "current content.",
                argumentsHint = "{\"text\":\"hello\"}",
            ),
            ToolSpec(
                name = "phone_scroll",
                description = "Scroll the current screen.",
                argumentsHint = "{\"direction\":\"down\"}",
            ),
            ToolSpec(
                name = "phone_open_app",
                description = "Open an installed app by name.",
                argumentsHint = "{\"name\":\"Gallery\"}",
            ),
            ToolSpec(
                name = "phone_back",
                description = "Press the system Back button.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "phone_home",
                description = "Press the system Home button.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "phone_wait",
                description = "Wait a few seconds for an app " +
                    "or page to load, then read the screen.",
                argumentsHint = "{\"seconds\":2}",
            ),
            ToolSpec(
                name = "phone_screenshot",
                description = "Capture the screen (Android 11+) " +
                    "to a PNG for a vision model.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "phone_swipe",
                description = "Swipe between normalized " +
                    "0-1000 coordinates.",
                argumentsHint = "{\"from_x\":500,\"from_y\":800," +
                    "\"to_x\":500,\"to_y\":300}",
            ),
            ToolSpec(
                name = "phone_long_press",
                description = "Long-press normalized coordinates.",
                argumentsHint = "{\"x\":500,\"y\":500}",
            ),
            ToolSpec(
                name = "phone_wifi_tile",
                description = "Open quick settings and tap " +
                    "the Wi-Fi/Internet tile to turn Wi-Fi " +
                    "on or off, then verify the state. " +
                    "state: on, off, or toggle.",
                argumentsHint = "{\"state\":\"on\"}",
            ),
            ToolSpec(
                name = "phone_key",
                description = "System key: back, home, " +
                    "recents, notifications.",
                argumentsHint = "{\"key\":\"back\"}",
            ),
        ),
    ),
    // Phone Use extras ride the PHONE connector specs
    // above via phone_screenshot etc. (see PHONE list).
    GRID(
        listOf(
            ToolSpec(
                name = "grid_list",
                description = "List Vibe Grid devices (online, " +
                    "capabilities, models by task) and configured " +
                    "API providers (name, model, capabilities). " +
                    "Call this before grid_run when unsure who " +
                    "can do a task.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "grid_run",
                description = "Run one capability on the Grid: " +
                    "llm, vision, embed_rag, image_gen, tts or " +
                    "stt. A local device that can do it always " +
                    "runs it; an external API provider is only " +
                    "a fallback and the user must Allow each " +
                    "external call. vision also needs " +
                    "image_base64.",
                argumentsHint = "{\"capability\":\"image_gen\"," +
                    "\"prompt\":\"a chukar partridge in snow\"}",
            ),
        ),
    ),
    CRON(
        listOf(
            ToolSpec(
                name = "cron_create",
                description = "Create a scheduled agent job that " +
                    "wakes the model at a local time and runs a " +
                    "prompt, optionally with pre-approved phone " +
                    "control. The user must Allow the exact job " +
                    "first. time is HH:mm 24h, daily true/false.",
                argumentsHint = "{\"title\":\"Night download\"," +
                    "\"time\":\"02:00\",\"daily\":true," +
                    "\"phone_scope\":true," +
                    "\"smart_home_scope\":false," +
                    "\"prompt\":\"Open the download manager, " +
                    "turn internet on, resume downloads\" }",
            ),
            ToolSpec(
                name = "cron_list",
                description = "List scheduled agent jobs with " +
                    "their last result.",
                argumentsHint = "{}",
            ),
            ToolSpec(
                name = "cron_cancel",
                description = "Cancel a scheduled job by id " +
                    "from cron_list.",
                argumentsHint = "{\"id\":\"...\"}",
            ),
        ),
    ),
    SMART_HOME(
        listOf(
            ToolSpec(
                name = "smart_home_list",
                description = "List controllable smart-home " +
                    "entities from Home Assistant (Matter " +
                    "devices paired into Home Assistant " +
                    "included). Optional query filters by " +
                    "name. Call before smart_home_control " +
                    "when unsure of the entity_id.",
                argumentsHint = "{\"query\":\"kettle\"}",
            ),
            ToolSpec(
                name = "smart_home_state",
                description = "Read one smart-home entity's " +
                    "current state by entity_id.",
                argumentsHint =
                    "{\"entity_id\":\"switch.kettle\"}",
            ),
            ToolSpec(
                name = "smart_home_control",
                description = "Turn a smart-home entity on " +
                    "or off. The user must Allow each " +
                    "control. Heating appliances (kettle, " +
                    "heater, oven) also need " +
                    "auto_off_minutes (1-120): the app " +
                    "turns them off itself when it expires.",
                argumentsHint = "{\"entity_id\":" +
                    "\"switch.kettle\",\"action\":\"on\"," +
                    "\"auto_off_minutes\":10}",
            ),
        ),
    ),
    ;

    val spec: ToolSpec get() = specs.first()

    val promptConnector: PromptConnector
        get() = PromptConnector.valueOf(name)

    val displayName: String
        get() = when (this) {
            GALLERY -> "Gallery"
            CALENDAR -> "Calendar"
            CONTACTS -> "Contacts"
            WEB -> "Browser & search"
            FILES -> "Files"
            REMINDERS -> "Reminders"
            LOCATION -> "Location & maps"
            GMAIL -> "Gmail"
            PHONE -> "Phone control"
            GRID -> "Grid & API providers"
            CRON -> "Scheduled jobs"
            SMART_HOME -> "Smart home"
        }
}

class DeviceTools(
    private val context: Context,
    private val prefs: AppPrefs,
    /**
     * Whether Vibe is in the foreground. The confirmation
     * gate posts its Allow/Deny notification only while
     * backgrounded; in the foreground the chat dialog is the
     * approval surface.
     */
    private val appForeground: StateFlow<Boolean> =
        MutableStateFlow(true),
    /** Grid fleet access for grid_list/grid_run; null = no
     * coordinator wiring (tools then report that honestly and
     * only API providers can run, after Allow). */
    private val grid: GridGateway? = null,
) {
    fun isEnabled(tool: DeviceTool): Boolean = when (tool) {
        DeviceTool.GALLERY -> prefs.connectorGalleryEnabled
        DeviceTool.CALENDAR -> prefs.connectorCalendarEnabled
        DeviceTool.CONTACTS -> prefs.connectorContactsEnabled
        DeviceTool.WEB -> prefs.connectorWebEnabled
        DeviceTool.FILES -> prefs.connectorFilesEnabled
        DeviceTool.REMINDERS -> prefs.connectorRemindersEnabled
        DeviceTool.LOCATION -> prefs.connectorLocationEnabled
        DeviceTool.GMAIL -> prefs.connectorGmailEnabled
        DeviceTool.PHONE -> prefs.connectorPhoneControlEnabled
        DeviceTool.GRID -> prefs.connectorGridEnabled
        DeviceTool.CRON -> prefs.connectorCronEnabled
        DeviceTool.SMART_HOME -> prefs.connectorSmartHomeEnabled
    }

    fun setEnabled(tool: DeviceTool, enabled: Boolean) {
        when (tool) {
            DeviceTool.GALLERY -> prefs.connectorGalleryEnabled = enabled
            DeviceTool.CALENDAR -> prefs.connectorCalendarEnabled = enabled
            DeviceTool.CONTACTS -> prefs.connectorContactsEnabled = enabled
            DeviceTool.WEB -> prefs.connectorWebEnabled = enabled
            DeviceTool.FILES -> prefs.connectorFilesEnabled = enabled
            DeviceTool.REMINDERS -> {
                prefs.connectorRemindersEnabled = enabled
                if (!enabled) {
                    // Off means off: pending reminders the
                    // connector created are cancelled, not
                    // left to fire behind the user's back.
                    cancelAllReminders(context, prefs)
                }
            }
            DeviceTool.LOCATION -> prefs.connectorLocationEnabled = enabled
            DeviceTool.GMAIL -> prefs.connectorGmailEnabled = enabled
            DeviceTool.PHONE ->
                prefs.connectorPhoneControlEnabled = enabled
            DeviceTool.GRID -> prefs.connectorGridEnabled = enabled
            DeviceTool.CRON -> {
                prefs.connectorCronEnabled = enabled
                if (enabled) {
                    ScheduledJobStore.rearmAll(context)
                }
            }
            DeviceTool.SMART_HOME ->
                prefs.connectorSmartHomeEnabled = enabled
        }
    }

    /** Runtime permission to request, or null when access is
     * granted another way (web: none; files on Android 11+:
     * all-files access in system Settings; Gmail: Google
     * sign-in, not wired). */
    fun permissionFor(tool: DeviceTool): String? = when (tool) {
        DeviceTool.GALLERY -> if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        DeviceTool.CALENDAR -> Manifest.permission.READ_CALENDAR
        DeviceTool.CONTACTS -> Manifest.permission.READ_CONTACTS
        DeviceTool.WEB -> null
        // Android 8–10 have no all-files access screen; the
        // storage runtime permission is the grant there.
        DeviceTool.FILES -> if (Build.VERSION.SDK_INT < 30) {
            Manifest.permission.READ_EXTERNAL_STORAGE
        } else {
            null
        }
        DeviceTool.REMINDERS -> if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }
        DeviceTool.LOCATION -> Manifest.permission.ACCESS_FINE_LOCATION
        DeviceTool.GMAIL -> null
        // Accessibility is switched on in system Settings,
        // not a runtime permission.
        DeviceTool.PHONE -> null
        // Grid: no Android permission; the coordinator and any
        // API provider are reached over the network, and
        // external calls still need the user's Allow.
        DeviceTool.GRID -> null
        DeviceTool.CRON -> null
        // Home Assistant URL + token in Connectors, no
        // Android runtime permission.
        DeviceTool.SMART_HOME -> null
    }

    /**
     * Phone control and web access approve from a
     * notification while the app is backgrounded (approving
     * must not foreground Vibe), so turning either toggle on
     * also asks for POST_NOTIFICATIONS on Android 13+. It is
     * not a hard gate: without it the in-chat dialog still
     * works, the user just has to come back to the app.
     */
    fun needsNotificationPermission(tool: DeviceTool): Boolean =
        (tool == DeviceTool.PHONE || tool == DeviceTool.WEB ||
            tool == DeviceTool.GRID ||
            tool == DeviceTool.SMART_HOME) &&
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED

    fun hasPermission(tool: DeviceTool): Boolean = when (tool) {
        // No OAuth account is connected yet: never ready, so
        // gmail_search is never advertised to the model.
        DeviceTool.GMAIL -> false
        DeviceTool.PHONE ->
            PhoneControlService.isServiceEnabled(context)
        DeviceTool.WEB -> true
        // Toggle is the only gate: whether a coordinator or a
        // provider can actually serve a capability is answered
        // per call by grid_list/grid_run, honestly.
        DeviceTool.GRID -> true
        DeviceTool.CRON -> true
        // Ready only once a Home Assistant URL + token are
        // saved; otherwise the tools stay unadvertised.
        DeviceTool.SMART_HOME ->
            HomeAssistantStore.isConfigured(context)
        DeviceTool.FILES -> if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            // Pre-Android 11 the runtime permission is real:
            // claiming access without it advertised tools
            // that then found nothing.
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
        DeviceTool.GALLERY -> listOfNotNull(
            permissionFor(tool),
            // Android 14+ "Select photos": partial access is a
            // real grant — the gallery query then returns only
            // the picked photos, which is exactly what the user
            // chose to share.
            if (Build.VERSION.SDK_INT >= 34) {
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            } else {
                null
            },
        ).any {
            ContextCompat.checkSelfPermission(context, it) ==
                PackageManager.PERMISSION_GRANTED
        }
        DeviceTool.LOCATION -> listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ).any {
            ContextCompat.checkSelfPermission(context, it) ==
                PackageManager.PERMISSION_GRANTED
        }
        else -> permissionFor(tool)?.let {
            ContextCompat.checkSelfPermission(context, it) ==
                PackageManager.PERMISSION_GRANTED
        } ?: true
    }

    /** Tools the model may call right now: toggle on + granted. */
    fun availableTools(): List<DeviceTool> =
        DeviceTool.entries.filter { isEnabled(it) && hasPermission(it) }

    /**
     * Available tools that this turn actually calls for. Teaching
     * every enabled connector on every message made small models
     * talk about access instead of answering (2026-12-17), so the
     * prompt and the execution loop share this relevance gate.
     */
    fun relevantTools(needs: PromptContextNeeds): List<DeviceTool> =
        if (needs.connectorCatalog) {
            emptyList()
        } else {
            availableTools().filter {
                it.promptConnector in needs.connectors
            }
        }

    /**
     * The one access note admitted for this turn, or null. A
     * relevant-but-unavailable connector is remembered only long
     * enough for the model to ask the user to connect it; a
     * capability question gets a compact status list instead of
     * every tool spec. Phone control keeps its detailed note in
     * [phoneControlNote] for a specific phone-action request.
     */
    fun connectorAccessNote(needs: PromptContextNeeds): String? {
        if (needs.connectorCatalog) {
            val statuses = DeviceTool.entries.joinToString("; ") {
                "${it.displayName}: ${connectorStatus(it)}"
            }
            return "Connector access, only because the user asked " +
                "about it: $statuses. Answer that question " +
                "briefly and include Browser & search; do not " +
                "claim access that is off or not permitted. " +
                "Browser & search, when available, searches " +
                "the public web inside Vibe Chat after the " +
                "user Allows each search; it does not open or " +
                "control the user's personal browser app, " +
                "history or logins."
        }
        val unavailable = DeviceTool.entries.filter {
            it.promptConnector in needs.connectors &&
                it != DeviceTool.PHONE &&
                !(isEnabled(it) && hasPermission(it))
        }
        val gridNote = if (
            PromptConnector.GRID in needs.connectors &&
            isEnabled(DeviceTool.GRID)
        ) {
            "For this request only: Grid is available. If it " +
                "needs a capability you do not have (image " +
                "generation, speech, a bigger model, another " +
                "device), call grid_list to see which local " +
                "device or API provider can do it, then " +
                "grid_run. Local devices always run first; an " +
                "external API provider is only a fallback and " +
                "the user must Allow that call. Never claim a " +
                "device or provider did something grid_run did " +
                "not return."
        } else {
            null
        }
        // Gallery granted but the model still answered "I
        // cannot access your gallery" (2026-12-20): a small
        // model needs the available state stated plainly,
        // not only the tool spec.
        // Every relevant granted connector gets the same
        // plain statement (gallery was first, 2026-12-20):
        // small models otherwise refuse access they have.
        val granted = DeviceTool.entries.filter {
            it.promptConnector in needs.connectors &&
                it != DeviceTool.PHONE && it != DeviceTool.GRID &&
                isEnabled(it) && hasPermission(it)
        }
        val galleryNote = if (granted.isEmpty()) {
            null
        } else {
            "For this request only: " +
                granted.joinToString("; ") {
                    "${it.displayName} access is ON and " +
                        "permission is granted; call " +
                        it.specs.joinToString("/") { s -> s.name }
                } +
                ". Do not say you cannot access these; " +
                "use the tool and answer from its result."
        }
        // "With my internet browser" (2026-12-31): the model
        // denied web access outright. The connector is not
        // the user's browser app, and a capability question
        // with no topic must not invent a query to search.
        val webNote = when {
            DeviceTool.WEB in granted ->
                "Browser & search is ON: you can search the " +
                    "public web inside Vibe Chat, and the " +
                    "user Allows each search first. It does " +
                    "not open or control the user's personal " +
                    "browser app, history or logins. If the " +
                    "user only asked whether you can search " +
                    "or browse and gave no topic or URL, say " +
                    "yes and ask what to search; do not " +
                    "invent a query or call the tool yet. " +
                    "If a topic or URL was given, call " +
                    "web_search or web_fetch."
            DeviceTool.WEB in unavailable ->
                "Browser & search is off, so you cannot " +
                    "search yet. Tell the user to turn on " +
                    "Browser & search in Connectors; after " +
                    "that you can search the public web " +
                    "inside Vibe Chat with their Allow per " +
                    "search. It still would not open or " +
                    "control their personal browser app, " +
                    "history or logins."
            else -> null
        }
        if (unavailable.isEmpty()) {
            return listOfNotNull(galleryNote, webNote, gridNote)
                .joinToString(" ").ifBlank { null }
        }
        val details = unavailable.joinToString("; ") {
            if (it == DeviceTool.GMAIL) {
                "Gmail is not connected yet because Google " +
                    "sign-in is not set up in this build"
            } else {
                "${it.displayName} exists in Connectors but " +
                    "is ${connectorStatus(it)}"
            }
        }
        val note = "For this request only: $details. If that " +
            "access is needed, ask the user to connect or " +
            "permit it in Connectors. Never claim you " +
            "accessed it."
        return listOfNotNull(note, galleryNote, webNote, gridNote)
            .joinToString(" ")
    }

    private fun connectorStatus(tool: DeviceTool): String = when {
        tool == DeviceTool.GMAIL -> "not connected"
        !isEnabled(tool) -> "off"
        !hasPermission(tool) -> "on, permission not granted"
        else -> "available"
    }

    /** Screenshot captured after the last Phone Use step,
     * for the caller to attach when the model has vision. */
    @Volatile var lastStepScreenshot: java.io.File? = null
        private set

    fun consumeStepScreenshot(): java.io.File? =
        lastStepScreenshot.also { lastStepScreenshot = null }

    suspend fun execute(
        call: ToolCall,
        preauthorizedPhone: Boolean = false,
        visionModel: Boolean = false,
        preauthorizedSmartHome: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val tool = DeviceTool.entries.firstOrNull { entry ->
            entry.specs.any { it.name == call.tool }
        } ?: return@withContext "Unknown tool: ${call.tool}"
        if (!isEnabled(tool)) {
            return@withContext "The ${tool.spec.name} connector is " +
                "turned off in Connectors."
        }
        if (!hasPermission(tool)) {
            return@withContext if (tool == DeviceTool.GMAIL) {
                "Gmail is not connected yet. It needs Google " +
                    "sign-in (OAuth), which is not set up in " +
                    "this build."
            } else {
                "Permission for ${call.tool} is not granted. " +
                    "The user can grant it in Connectors."
            }
        }
        // Malformed calls are refused before any confirmation:
        // the user is never asked to Allow a no-op.
        missingArgument(call)?.let { return@withContext it }
        // Phone Use contract: dry-run by default. Live
        // only in an explicitly activated session (or an
        // approved cron job scope), allowlisted app, known
        // window, never password/payment. Receipts are
        // idempotent by action_id and redact typed text.
        if (tool == DeviceTool.PHONE) {
            val actionId = call.stringArg("action_id")
                ?.let { receiptKey(it, call.tool, call.arguments) }
            if (actionId != null &&
                call.tool != "phone_read_screen" &&
                call.tool != "phone_screenshot"
            ) {
                ComputerUseSession.receipt(actionId)?.let {
                    return@withContext it +
                        " (idempotent replay, not re-run)"
                }
            }
            if (isSensitiveActionLabel(call.stringArg("text")) &&
                call.tool == "phone_tap"
            ) {
                return@withContext "Refused: payment/" +
                    "password actions are never done by " +
                    "Phone Use. next_action: ask the user " +
                    "to do it themselves"
            }
            val secretText = listOfNotNull(
                call.stringArg("text"),
            ).joinToString(" ").lowercase()
            if (listOf(
                    "password", "رمز عبور", "گذرواژه", "pay now",
                    "confirm payment", "پرداخت", "خرید را تأیید",
                ).any { it in secretText }
            ) {
                return@withContext "Refused: password/payment " +
                    "actions are never done by Phone Use. " +
                    "next_action: ask the user to do it themselves"
            }
            if (!ComputerUseSession.live && !preauthorizedPhone) {
                val plan = "DRY-RUN (Phone Use not live): " +
                    "would run ${call.tool} " +
                    call.arguments.filterKeys { it != "text" } +
                    ". Nothing was done. next_action: user " +
                    "activates Phone Use live in Connectors"
                ComputerUseSession.log(plan)
                return@withContext plan
            }
            val active = PhoneControlService.instance
                ?.activePackage()
            val quickSettings = active == "com.android.systemui" &&
                call.tool in setOf(
                    "phone_read_screen", "phone_tap",
                    "phone_swipe", "phone_key", "phone_back",
                )
            if (!quickSettings &&
                call.tool != "phone_open_app" &&
                call.tool != "phone_home" &&
                call.tool != "phone_wait" &&
                (active == null ||
                    active == "com.android.systemui")
            ) {
                return@withContext "Refused: unknown " +
                    "focus/window (fail-closed). " +
                    "next_action: phone_read_screen"
            }
            val allow = ComputerUseSession.allowlist
            val openName = if (call.tool == "phone_open_app") {
                call.stringArg("name")
            } else {
                null
            }
            if (!preauthorizedPhone && allow.isNotEmpty() &&
                !quickSettings &&
                ((openName != null &&
                    !allowlistMatches(allow, null, openName)) ||
                    (openName == null && active != null &&
                        active != context.packageName &&
                        !allowlistMatches(
                            allow, active,
                            PhoneControlService.instance
                                ?.knownTargetLabel(),
                        )))
            ) {
                return@withContext "Refused: ${openName ?: active} is not " +
                    "in the Phone Use allowlist. " +
                    "next_action: user edits the allowlist"
            }
        }

        if (call.tool == "web_fetch") {
            // Literal-host refusal also comes first, and with
            // no DNS lookup: resolving a model-chosen host
            // before the Allow would itself leak the hostname
            // (a subdomain can carry data). Resolution and the
            // resolved-address check happen inside fetchUrl,
            // after approval.
            val host = normalizedWebUrl(call)
                ?.let { runCatching { URL(it).host }.getOrNull() }
                ?: return@withContext "That URL is not valid."
            if (isPrivateHost(host)) {
                return@withContext "Refused: $host is a " +
                    "private/local address. The browser tool " +
                    "only reads public web pages."
            }
        }
        // Irreversible pause: send/delete/submit/share and
        // friends always stop for the user, even inside a
        // pre-approved scheduled job. In a live session the
        // per-action Allow below is that pause.
        if (tool == DeviceTool.PHONE && preauthorizedPhone &&
            call.tool == "phone_tap"
        ) {
            val label = call.stringArg("text")
                ?: call.stringArg("element")?.let {
                    PhoneControlService.instance?.elementLabel(it)
                }
            if (isIrreversibleActionLabel(label)) {
                ComputerUseSession.setStatus(
                    "Paused: confirm irreversible \"$label\"")
                val allowed = ToolConfirmationGate.confirm(
                    context, ToolConfirmationGate.Kind.PHONE,
                    "Phone Use is about to tap \"$label\", " +
                        "which cannot be undone. Allow?",
                    "Phone Use paused before an irreversible action",
                    appForeground,
                )
                if (!allowed) {
                    return@withContext "Paused and refused: " +
                        "the user did not confirm the " +
                        "irreversible tap \"$label\". " +
                        "Do not retry it."
                }
            }
        }
        if ((tool == DeviceTool.PHONE && !preauthorizedPhone) ||
            (tool == DeviceTool.WEB &&
                !prefs.connectorWebAlwaysAllow)
        ) {
            // Every phone action — reading the screen included
            // — and every web search/fetch waits for the
            // user's explicit Allow, unless they saved
            // Always allow for web access. The web half is
            // the exfiltration guard: a query or URL the
            // model composed can encode anything it has read,
            // so it is shown to the user before it leaves the
            // phone.
            val (description, notificationText) =
                if (tool == DeviceTool.PHONE) {
                    describePhoneAction(call)
                } else {
                    describeWebAction(call)
                }
            val decision = ToolConfirmationGate.confirmDecision(
                context,
                if (tool == DeviceTool.PHONE) {
                    ToolConfirmationGate.Kind.PHONE
                } else {
                    ToolConfirmationGate.Kind.WEB
                },
                description,
                notificationText,
                appForeground,
            )
            if (decision ==
                ToolConfirmationGate.Decision.ALWAYS_ALLOW &&
                tool == DeviceTool.WEB
            ) {
                prefs.connectorWebAlwaysAllow = true
            }
            if (decision == ToolConfirmationGate.Decision.DENY) {
                return@withContext if (tool == DeviceTool.PHONE) {
                    "The user did not allow this phone action. " +
                        "Stop controlling the phone and explain " +
                        "what you wanted to do instead of retrying."
                } else {
                    "The user did not allow this web access. " +
                        "Do not retry it or rephrase the query " +
                        "to get around the refusal; answer " +
                        "without the web or explain what you " +
                        "wanted to look up."
                }
            }
            if (!isEnabled(tool) || !hasPermission(tool)) {
                return@withContext if (tool == DeviceTool.PHONE) {
                    "Phone control was turned off before the " +
                        "action ran."
                } else {
                    "Browser & search was turned off before " +
                        "the request ran."
                }
            }
        }
        if (call.tool == "smart_home_control" &&
            !preauthorizedSmartHome
        ) {
            val entityId = call.stringArg("entity_id").orEmpty()
            val action = call.stringArg("action")
                ?.lowercase().orEmpty()
            // Read the entity first so the Allow names the
            // real device and heating is detected from its
            // real name, not the model's claim.
            val entity = runCatching {
                HomeAssistantClient(context).state(entityId)
            }.getOrElse {
                return@withContext "Smart home: " +
                    (it.message ?: "could not read $entityId")
            }
            val heating = isHeatingAppliance(entity)
            val autoOff = call.arguments["auto_off_minutes"]
                ?.toIntOrNull()
            if (heating && action == "on" &&
                !validAutoOffMinutes(autoOff)
            ) {
                return@withContext "Refused: " +
                    "${entity.displayName} is a heating " +
                    "appliance; turning it on needs " +
                    "auto_off_minutes (1-120) so the app " +
                    "turns it off itself. next_action: " +
                    "ask the user how long, then retry"
            }
            val allowed = ToolConfirmationGate.confirm(
                context,
                ToolConfirmationGate.Kind.PHONE,
                "Turn ${entity.displayName} " +
                    "(${entity.entityId}, now " +
                    "${entity.state}) $action?" +
                    if (heating && action == "on") {
                        "\n\nHeating appliance: it will " +
                            "be turned off automatically " +
                            "after $autoOff minutes."
                    } else {
                        ""
                    },
                "Smart home control",
                appForeground,
            )
            if (!allowed) {
                return@withContext "The user did not allow " +
                    "this smart-home control. Do not retry it."
            }
        }
        if (call.tool == "smart_home_control" &&
            preauthorizedSmartHome
        ) {
            // Inside an approved scheduled job the job
            // approval is the confirmation, but heating
            // still never runs without its auto-off.
            val entityId = call.stringArg("entity_id").orEmpty()
            val action = call.stringArg("action")
                ?.lowercase().orEmpty()
            val entity = runCatching {
                HomeAssistantClient(context).state(entityId)
            }.getOrElse {
                return@withContext "Smart home: " +
                    (it.message ?: "could not read $entityId")
            }
            if (isHeatingAppliance(entity) && action == "on" &&
                !validAutoOffMinutes(
                    call.arguments["auto_off_minutes"]
                        ?.toIntOrNull(),
                )
            ) {
                return@withContext "Refused: heating " +
                    "appliance ${entity.displayName} needs " +
                    "auto_off_minutes (1-120) even inside " +
                    "a scheduled job."
            }
        }
        val inQuickSettings =
            PhoneControlService.instance?.activePackage() ==
                "com.android.systemui" &&
                call.tool in setOf(
                    "phone_read_screen", "phone_tap",
                    "phone_swipe", "phone_back",
                )
        if (call.tool in TARGET_PHONE_TOOLS &&
            !inQuickSettings
        ) {
            // Approval may have foregrounded Vibe (chat dialog)
            // or left the notification shade over the target:
            // bring the target app back and let it settle, or
            // the action would land on Vibe's own UI.
            val service = PhoneControlService.instance
                ?: return@withContext "Phone control " +
                    "accessibility service is not running. The " +
                    "user can switch it on in system Settings " +
                    "> Accessibility."
            when (service.ensureTargetForeground()) {
                PhoneControlService.TargetState.READY -> Unit
                PhoneControlService.TargetState.OWN_FOREGROUND ->
                    if (call.tool != "phone_read_screen") {
                        return@withContext "Vibe Chat itself is " +
                            "in front and no target app is open, " +
                            "so this action would land on Vibe's " +
                            "own screen. Open an app first with " +
                            "phone_open_app."
                    }
                PhoneControlService.TargetState.UNAVAILABLE ->
                    return@withContext "The target app could " +
                        "not be brought back to the front, so " +
                        "the action was not run. Read the " +
                        "screen or open the app again."
            }
        }
        val beforeScreen = if (tool == DeviceTool.PHONE) {
            runCatching { phoneService().readScreen() }
                .getOrDefault("")
        } else {
            ""
        }
        if (tool == DeviceTool.PHONE) {
            ComputerUseSession.speed = prefs.phoneUseSpeed
            ComputerUseSession.setStatus("Running ${call.tool}")
            // Action speed: slow leaves time to watch the
            // cursor and stop; normal stays snappy.
            if (call.tool !in setOf(
                    "phone_read_screen", "phone_screenshot",
                    "phone_wait")) {
                delay(if (prefs.phoneUseSpeed == "slow") 1100 else 200)
            }
            // Capture reversible state before mutating.
            when (call.tool) {
                "phone_type" -> PhoneControlService.instance
                    ?.currentEditableText()?.let { before ->
                        ComputerUseSession.pushUndo(
                            ComputerUseSession.UndoAction(
                                "typing", "type", before))
                    }
                "phone_scroll" -> ComputerUseSession.pushUndo(
                    ComputerUseSession.UndoAction(
                        "scroll",
                        if (call.stringArg("direction")
                                ?.lowercase() == "up") {
                            "scroll_up"
                        } else {
                            "scroll_down"
                        }))
                "phone_open_app", "phone_tap" ->
                    ComputerUseSession.pushUndo(
                        ComputerUseSession.UndoAction(
                            call.tool, "back"))
                else -> Unit
            }
        }
        try {
            val outcome = when (call.tool) {
                "gallery_search" -> gallerySearch(call)
                "calendar_upcoming" -> calendarUpcoming(call)
                "contacts_search" -> contactsSearch(call)
                "web_search" -> webSearch(call)
                "web_fetch" -> webFetch(call)
                "files_search" -> filesSearch(call)
                "files_read" -> filesRead(call)
                "reminder_set" -> reminderSet(call)
                "reminder_list" -> reminderList()
                "cron_create" -> cronCreate(call)
                "cron_list" -> cronList()
                "cron_cancel" -> cronCancel(call)
                "smart_home_list" -> smartHomeList(call)
                "smart_home_state" -> smartHomeState(call)
                "smart_home_control" -> smartHomeControl(call)
                "grid_list" -> gridList()
                "grid_run" -> gridRun(call)
                "location_current" -> locationCurrent()
                "maps_search" -> mapsSearch(call)
                "phone_read_screen" -> phoneService().readScreen()
                "phone_screenshot" -> phoneService().screenshot()
                "phone_swipe" -> phoneService().swipe(
                    call.intArg("from_x", 500, 0..1000),
                    call.intArg("from_y", 800, 0..1000),
                    call.intArg("to_x", 500, 0..1000),
                    call.intArg("to_y", 300, 0..1000),
                )
                "phone_long_press" -> phoneService().longPress(
                    call.intArg("x", 500, 0..1000),
                    call.intArg("y", 500, 0..1000),
                )
                "phone_wifi_tile" -> phoneService().wifiTile(
                    when (call.stringArg("state")?.lowercase()) {
                        "on" -> true
                        "off" -> false
                        else -> null
                    },
                )
                "phone_key" -> phoneService().key(
                    call.stringArg("key").orEmpty(),
                )
                "phone_tap" -> call.stringArg("element")
                    ?.let { phoneService().tapElement(it) }
                    ?: phoneService().tap(
                    call.stringArg("text"),
                    call.arguments["x"]?.toIntOrNull(),
                    call.arguments["y"]?.toIntOrNull(),
                )
                "phone_type" -> call.stringArg("text")
                    ?.let { phoneService().type(it) }
                    ?: "phone_type needs text."
                "phone_scroll" -> phoneService().scroll(
                    down = call.stringArg("direction")
                        ?.lowercase() != "up",
                )
                "phone_open_app" -> call.stringArg("name")
                    ?.let { phoneService().openApp(it) }
                    ?: "phone_open_app needs an app name."
                "phone_back" -> phoneService().global(
                    AccessibilityService.GLOBAL_ACTION_BACK, "Back",
                )
                "phone_home" -> phoneService().let { service ->
                    val result = service.global(
                        AccessibilityService.GLOBAL_ACTION_HOME, "Home",
                    )
                    // The next read is the home screen; do not
                    // relaunch the app Home just left.
                    service.clearTarget()
                    result
                }
                "phone_wait" -> {
                    val seconds = call.intArg(
                        "seconds", default = 2, range = 1..10,
                    )
                    delay(seconds * 1000L)
                    "Waited $seconds seconds."
                }
                else -> "Unknown tool: ${call.tool}"
            }
            val receipt = if (tool == DeviceTool.PHONE &&
                call.tool != "phone_read_screen"
            ) {
                val afterScreen = runCatching {
                    phoneService().readScreen()
                }.getOrDefault("")
                val changed = afterScreen != beforeScreen
                val text = outcome +
                    if (prefs.phoneUseScreenshotEachStep &&
                        !visionModel &&
                        call.tool != "phone_screenshot"
                    ) {
                        " (Text-only model: screenshot not " +
                            "attached; accessibility tree " +
                            "above is the source of truth.)"
                    } else {
                        ""
                    } +
                    " Receipt: screen " +
                    (if (changed) "changed" else "unchanged") +
                    " after action; verify with " +
                    "phone_read_screen before continuing."
                ComputerUseSession.log(
                    "${call.tool} -> ${outcome.take(120)} " +
                        "(changed=$changed)",
                )
                ComputerUseSession.setStatus(
                    "${call.tool}: ${outcome.take(80)}")
                if (prefs.phoneUseScreenshotEachStep &&
                    call.tool != "phone_screenshot"
                ) {
                    // Hybrid Phone Use: accessibility tree is
                    // primary for exact taps; the screenshot
                    // is attached by the caller only when the
                    // loaded model can actually see it.
                    val shot = runCatching {
                        phoneService().screenshot()
                    }.getOrDefault("")
                    lastStepScreenshot = Regex(
                        "Screenshot saved: (\\S+)",
                    ).find(shot)?.groupValues?.get(1)
                        ?.let { java.io.File(it) }
                        ?.takeIf { it.isFile }
                }
                call.stringArg("action_id")?.let {
                    ComputerUseSession.storeReceipt(
                        receiptKey(it, call.tool, call.arguments),
                        text,
                    )
                }
                text
            } else {
                if (tool == DeviceTool.PHONE &&
                    prefs.phoneUseScreenshotEachStep &&
                    call.tool == "phone_read_screen"
                ) {
                    val shot = runCatching {
                        phoneService().screenshot()
                    }.getOrDefault("")
                    lastStepScreenshot = Regex(
                        "Screenshot saved: (\\S+)",
                    ).find(shot)?.groupValues?.get(1)
                        ?.let { java.io.File(it) }
                        ?.takeIf { it.isFile }
                }
                outcome
            }
            receipt.take(MAX_RESULT_CHARS)
        } catch (e: CancellationException) {
            // Stop must actually stop: swallowing cancellation
            // here would hand the loop a fake result and keep
            // generating after the user stopped it.
            throw e
        } catch (e: Exception) {
            "Tool ${call.tool} failed: " +
                (e.message ?: "unknown error")
        }
    }

    /** Required-argument check, run before any confirmation. */
    private fun missingArgument(call: ToolCall): String? =
        when (call.tool) {
            "phone_type" -> if (call.stringArg("text") == null) {
                "phone_type needs text."
            } else {
                null
            }
            "phone_open_app" -> if (call.stringArg("name") == null) {
                "phone_open_app needs an app name."
            } else {
                null
            }
            "phone_tap" -> if (call.stringArg("element") == null &&
                call.stringArg("text") == null &&
                (call.arguments["x"]?.toIntOrNull() == null ||
                    call.arguments["y"]?.toIntOrNull() == null)
            ) {
                "phone_tap needs the element text, or x and " +
                    "y (0–1000)."
            } else {
                null
            }
            "web_search" -> if (call.stringArg("query") == null) {
                "web_search needs a query."
            } else {
                null
            }
            "web_fetch" -> if (call.stringArg("url") == null) {
                "web_fetch needs a url."
            } else {
                null
            }
            "cron_create" -> when {
                call.stringArg("title").isNullOrBlank() ->
                    "cron_create needs a title."
                call.stringArg("prompt").isNullOrBlank() ->
                    "cron_create needs a prompt."
                !com.vibelocal.app.core.validJobTime(
                    call.stringArg("time").orEmpty(),
                ) -> "cron_create needs time as HH:mm (24h)."
                else -> null
            }
            "cron_cancel" -> if (call.stringArg("id") == null) {
                "cron_cancel needs an id from cron_list."
            } else {
                null
            }
            "smart_home_state" ->
                if (call.stringArg("entity_id") == null) {
                    "smart_home_state needs entity_id " +
                        "from smart_home_list."
                } else {
                    null
                }
            "smart_home_control" -> when {
                call.stringArg("entity_id") == null ->
                    "smart_home_control needs entity_id " +
                        "from smart_home_list."
                call.stringArg("action")?.lowercase()
                    !in setOf("on", "off") ->
                    "smart_home_control needs action " +
                        "\"on\" or \"off\"."
                else -> null
            }
            "grid_run" -> when {
                call.stringArg("capability") == null ->
                    "grid_run needs a capability (one of " +
                        GRID_CAPABILITIES.joinToString(", ") + ")."
                call.stringArg("prompt") == null ->
                    "grid_run needs a prompt."
                else -> null
            }
            else -> null
        }

    private fun phoneService(): PhoneControlService =
        PhoneControlService.instance
            ?: error(
                "Phone control accessibility service is not " +
                    "running. The user can switch it on in " +
                    "system Settings > Accessibility.",
            )

    /**
     * Plain-words phone action for the Allow/Deny dialog,
     * plus the generic notification variant. Both name the
     * target app when it is known — approving "Tap Send"
     * means little without knowing in which app — but the
     * notification never carries the typed text or the
     * tapped element's label.
     */
    private fun describePhoneAction(
        call: ToolCall,
    ): Pair<String, String> {
        val target = PhoneControlService.instance
            ?.knownTargetLabel()
        val inApp = target?.let {
            context.getString(R.string.phone_action_in_app, it)
        }.orEmpty()
        return when (call.tool) {
            "phone_read_screen" -> {
                val text = context.getString(
                    R.string.phone_action_read_screen, inApp,
                )
                text to text
            }
            "phone_tap" -> {
                val dialog = call.stringArg("text")
                    ?.let {
                        context.getString(R.string.phone_action_tap, it, inApp)
                    }
                    ?: context.getString(
                        R.string.phone_action_tap_at,
                        call.arguments["x"].toString(),
                        call.arguments["y"].toString(),
                        inApp,
                    )
                dialog to context.getString(
                    R.string.phone_action_tap_element, inApp,
                )
            }
            "phone_type" ->
                context.getString(
                    R.string.phone_action_type,
                    call.stringArg("text") ?: "",
                    inApp,
                ) to context.getString(R.string.phone_action_type_text, inApp)
            "phone_scroll" -> {
                val direction = when (call.stringArg("direction") ?: "down") {
                    "down" -> context.getString(R.string.phone_scroll_down)
                    "up" -> context.getString(R.string.phone_scroll_up)
                    "left" -> context.getString(R.string.phone_scroll_left)
                    "right" -> context.getString(R.string.phone_scroll_right)
                    else -> call.stringArg("direction") ?: "down"
                }
                val text = context.getString(
                    R.string.phone_action_scroll, direction, inApp,
                )
                text to text
            }
            "phone_open_app" -> {
                val text = context.getString(
                    R.string.phone_action_open_app,
                    call.stringArg("name") ?: "",
                )
                text to text
            }
            "phone_back" -> {
                val text = context.getString(R.string.phone_action_back, inApp)
                text to text
            }
            "phone_home" -> {
                val text = context.getString(R.string.phone_action_home)
                text to text
            }
            "phone_wait" -> {
                val text = context.getString(
                    R.string.phone_action_wait,
                    (call.arguments["seconds"] ?: "2").toString(),
                )
                text to text
            }
            else -> call.tool to call.tool
        }
    }

    /**
     * Plain-words web action for the Allow/Deny dialog, plus
     * the generic notification variant. The dialog shows the
     * exact query/URL — that is the exfiltration check — the
     * notification shows neither.
     */
    private fun describeWebAction(
        call: ToolCall,
    ): Pair<String, String> = when (call.tool) {
        "web_search" ->
            context.getString(
                R.string.web_action_search_for,
                call.stringArg("query") ?: "",
            ) to context.getString(R.string.web_action_search)
        "web_fetch" ->
            context.getString(
                R.string.web_action_read_page,
                normalizedWebUrl(call) ?: "",
            ) to context.getString(R.string.web_action_read_a_page)
        else -> call.tool to call.tool
    }

    /**
     * What the model is told about phone control for a turn
     * that actually asks for a phone action. It must know the
     * capability can be connected while it is off, so it asks
     * the user to enable it instead of claiming it cannot —
     * or worse, claiming it did something it did not. The
     * note is no longer injected into unrelated turns: that
     * made the model bring Phone control up unprompted
     * (2026-12-17).
     */
    fun phoneControlNote(): String =
        if (isEnabled(DeviceTool.PHONE) &&
            hasPermission(DeviceTool.PHONE)
        ) {
            "For this phone-action request, Phone control is " +
                "ON. Use the phone_* tools: read the screen " +
                "first, do one action at a time, and read " +
                "again after each change. Every action asks " +
                "the user to Allow it; if they deny, stop " +
                "and explain. Never enter passwords, payment " +
                "details or codes, and never send messages " +
                "or confirm purchases unless the user " +
                "explicitly asked for exactly that."
        } else {
            "For this phone-action request: Phone control " +
                "exists in Connectors, plus the Vibe Chat " +
                "accessibility service in system Settings, " +
                "but it is currently OFF. Ask the user to " +
                "turn both on so you can do it. Never claim " +
                "you opened, tapped or typed anything while " +
                "it is off."
        }

    private fun gallerySearch(call: ToolCall): String {
        val query = call.stringArg("query").orEmpty()
        val limit = call.intArg("limit", default = 10, range = 1..30)
        val projection = arrayOf(
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.SIZE,
        )
        val selection = if (query.isBlank()) {
            null
        } else {
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR " +
                "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ? ESCAPE '\\'"
        }
        val args = if (query.isBlank()) {
            null
        } else {
            arrayOf("%${escapeLike(query)}%", "%${escapeLike(query)}%")
        }
        var total = 0
        val lines = mutableListOf<String>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            "${MediaStore.Images.Media.DATE_TAKEN} DESC",
        )?.use { cursor ->
            val nameAt = cursor.getColumnIndexOrThrow(projection[0])
            val albumAt = cursor.getColumnIndexOrThrow(projection[1])
            val dateAt = cursor.getColumnIndexOrThrow(projection[2])
            val sizeAt = cursor.getColumnIndexOrThrow(projection[3])
            while (cursor.moveToNext()) {
                total++
                if (lines.size < limit) {
                    val name = clean(cursor.getString(nameAt) ?: "photo")
                    val album = clean(cursor.getString(albumAt) ?: "")
                    val taken = cursor.getLong(dateAt)
                    val sizeKb = cursor.getLong(sizeAt) / 1024
                    lines += "- $name" +
                        (if (album.isNotBlank()) " · album $album" else "") +
                        (if (taken > 0) " · ${formatDate(taken)}" else "") +
                        " · $sizeKb KB"
                }
                if (total >= MAX_SCAN) break
            }
        }
        if (total == 0) {
            return if (query.isBlank()) {
                "The gallery has no photos."
            } else {
                "No photos match \"$query\"."
            }
        }
        val count = if (total >= MAX_SCAN) "$MAX_SCAN+" else "$total"
        return buildString {
            append(
                if (query.isBlank()) {
                    "$count photos in the gallery, newest first"
                } else {
                    "$count photos match \"${clean(query)}\", newest first"
                },
            )
            append(" (showing ${lines.size}):\n")
            append(lines.joinToString("\n"))
        }
    }

    private fun calendarUpcoming(call: ToolCall): String {
        val days = call.intArg("days", default = 7, range = 1..30)
        val query = call.stringArg("query")?.lowercase()
        val now = System.currentTimeMillis()
        val until = now + days * 24L * 60 * 60 * 1000
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, until)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
        )
        val lines = mutableListOf<String>()
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { cursor ->
            val titleAt = cursor.getColumnIndexOrThrow(projection[0])
            val beginAt = cursor.getColumnIndexOrThrow(projection[1])
            val endAt = cursor.getColumnIndexOrThrow(projection[2])
            val placeAt = cursor.getColumnIndexOrThrow(projection[3])
            val allDayAt = cursor.getColumnIndexOrThrow(projection[4])
            while (cursor.moveToNext() && lines.size < 31) {
                val title = clean(
                    cursor.getString(titleAt) ?: "(untitled)",
                )
                if (query != null && query !in title.lowercase()) continue
                val begin = cursor.getLong(beginAt)
                val end = cursor.getLong(endAt)
                val place = clean(cursor.getString(placeAt).orEmpty())
                val allDay = cursor.getInt(allDayAt) != 0
                lines += "- $title · " +
                    if (allDay) {
                        // All-day BEGIN is UTC midnight; formatting
                        // in the device zone shows the previous
                        // day west of UTC.
                        "${formatDateUtc(begin)} (all day)"
                    } else {
                        "${formatDateTime(begin)}–${formatTime(end)}"
                    } +
                    if (place.isNotBlank()) " · $place" else ""
            }
        }
        if (lines.isEmpty()) {
            return "No calendar events in the next $days days" +
                (if (query != null) " matching \"$query\"." else ".")
        }
        val more = lines.size > 30
        return "Upcoming events (next $days days):\n" +
            lines.take(30).joinToString("\n") +
            if (more) "\n(more events exist beyond these 30)" else ""
    }

    private fun contactsSearch(call: ToolCall): String {
        val query = call.stringArg("query")
            ?: return "contacts_search needs a name query."
        val limit = call.intArg("limit", default = 10, range = 1..20)
        val lines = linkedSetOf<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} " +
                "LIKE ? ESCAPE '\\'",
            arrayOf("%${escapeLike(query)}%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            val nameAt = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            )
            val numberAt = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            while (cursor.moveToNext() && lines.size <= limit) {
                val name = cursor.getString(nameAt) ?: continue
                val number = cursor.getString(numberAt) ?: continue
                lines += "- ${clean(name)} · ${clean(number)}"
            }
        }
        if (lines.isEmpty()) {
            return "No contacts match \"${clean(query)}\"."
        }
        val more = lines.size > limit
        return "Contacts matching \"${clean(query)}\":\n" +
            lines.take(limit).joinToString("\n") +
            if (more) "\n(more contacts match beyond these)" else ""
    }

    // ---- Browser / search ------------------------------------
    // The one connector that leaves the device: only public
    // pages, private/LAN hosts refused (core/WebText.kt).

    private fun webSearch(call: ToolCall): String {
        val query = call.stringArg("query")
            ?: return "web_search needs a query."
        val limit = call.intArg("limit", default = 5, range = 1..10)
        val encoded = URLEncoder.encode(query, "UTF-8")
        // Try every DuckDuckGo no-JS host before giving up.
        // The html endpoint sometimes answers a block page
        // with zero parseable results, and on some networks
        // one host fails DNS while another resolves; either
        // way the next endpoint is the same search. All
        // fetches happen only after the user's Allow (or
        // their saved Always allow) on this exact query.
        var hits: List<WebSearchHit> = emptyList()
        var lastFailure: IOException? = null
        for (endpoint in duckDuckGoSearchUrls(encoded)) {
            try {
                hits = parseSearchResults(fetchUrl(endpoint), limit)
            } catch (e: IOException) {
                lastFailure = e
                continue
            }
            if (hits.isNotEmpty()) break
        }
        if (hits.isEmpty() && lastFailure != null) {
            throw IOException(
                "Web search could not reach DuckDuckGo " +
                    "(${lastFailure.message ?: "network error"}). " +
                    "Check the connection and try again.",
                lastFailure,
            )
        }
        if (hits.isEmpty()) return "No web results for \"$query\". " +
            "Say so plainly; do not invent results."
        return "Web results for \"$query\" (cite the source " +
            "URLs in your answer; claim nothing beyond " +
            "these results):\n" + hits.joinToString("\n") {
            "- ${clean(it.title)}\n  ${clean(it.url)}" +
                if (it.snippet.isNotBlank()) {
                    "\n  ${clean(it.snippet)}"
                } else {
                    ""
                }
        }
    }

    /** The fetch URL with a scheme, or null without one. */
    private fun normalizedWebUrl(call: ToolCall): String? {
        val raw = call.stringArg("url")?.trim() ?: return null
        return if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            raw
        } else {
            "https://$raw"
        }
    }

    private fun webFetch(call: ToolCall): String {
        val url = normalizedWebUrl(call)
            ?: return "web_fetch needs a url."
        // The literal-host check already ran before the
        // confirmation; fetchUrl re-checks it and the
        // resolved addresses on this and every redirect hop.
        val text = htmlToText(fetchUrl(url))
        if (text.isBlank()) return "No readable text at $url."
        return "Page $url (cite this URL in your answer):\n" +
            text.take(MAX_PAGE_CHARS)
    }

    /**
     * SSRF guard, resolved half: [host] must not be a
     * private/local literal (core/WebText.kt, every literal
     * form), and EVERY address it resolves to — A and AAAA
     * alike — must be globally routable. One private answer
     * among public ones refuses the fetch, because the
     * connection could pick that one. Runs before connecting
     * to each hop, redirects included; a redirect to a LAN
     * address is refused exactly like a direct one.
     */
    private fun requirePublicHost(host: String) {
        if (isPrivateHost(host)) {
            throw IOException(
                "Refused: $host is a private/local address. " +
                    "The browser tool only reads public web pages.",
            )
        }
        val addresses = try {
            InetAddress.getAllByName(host.trimEnd('.'))
        } catch (e: UnknownHostException) {
            throw IOException("Could not resolve $host.")
        }
        if (addresses.isEmpty() ||
            addresses.any { isBlockedAddress(it.address) }
        ) {
            throw IOException(
                "Refused: $host resolves to a private/local " +
                    "address. The browser tool only reads " +
                    "public web pages.",
            )
        }
    }

    private fun fetchUrl(url: String): String {
        var current = url
        repeat(4) {
            val parsed = URL(current)
            if (parsed.protocol != "http" &&
                parsed.protocol != "https"
            ) {
                throw IOException(
                    "Refused: only http and https pages can " +
                        "be read.",
                )
            }
            requirePublicHost(parsed.host)
            val conn = parsed.openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Android) VibeChat/1.0",
            )
            try {
                val code = conn.responseCode
                if (code in 301..308) {
                    val next = conn.getHeaderField("Location")
                        ?: throw IOException(
                            "The page redirected without a " +
                                "destination.",
                        )
                    // Re-validated at the top of the next
                    // hop: scheme, literal host and every
                    // resolved address.
                    current = URL(parsed, next).toString()
                } else {
                    if (code !in 200..299) {
                        throw IOException(
                            "The page answered HTTP $code.",
                        )
                    }
                    val bytes = conn.inputStream.use { input ->
                        val buffer = ByteArray(MAX_FETCH_BYTES)
                        var read = 0
                        while (read < buffer.size) {
                            val n = input.read(
                                buffer,
                                read,
                                buffer.size - read,
                            )
                            if (n < 0) break
                            read += n
                        }
                        buffer.copyOf(read)
                    }
                    // Charset lives in Content-Type, not
                    // Content-Encoding (that is gzip/br).
                    return decodeWebBytes(bytes, conn.contentType)
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects.")
    }

    // ---- Files ------------------------------------------------
    // Exactly what the card promises: Download and Documents
    // only (search used to also scan DCIM/Pictures, which the
    // user never agreed to share with the model). The walk is
    // bounded in entries, results, depth and time, and never
    // follows a symlink out of those two folders.

    private fun sharedRoots(): List<File> {
        val base = Environment.getExternalStorageDirectory()
        return listOf("Download", "Documents")
            .map { File(base, it) }
    }

    private fun filesSearch(call: ToolCall): String {
        val query = call.stringArg("query").orEmpty()
        val limit = call.intArg("limit", default = 10, range = 1..30)
        val base = Environment.getExternalStorageDirectory()
        val result = scanFiles(
            roots = sharedRoots(),
            query = query,
            maxScanned = MAX_SCAN,
            maxFound = MAX_FOUND,
            maxDepth = 2,
            deadlineMs = System.currentTimeMillis() + MAX_SCAN_MS,
        )
        val found = result.files
        if (found.isEmpty()) {
            return if (query.isBlank()) {
                "No files found in Download/Documents."
            } else {
                "No files match \"${clean(query)}\"." +
                    if (result.truncated) {
                        " The scan stopped early (very large " +
                            "folder), so a match may exist " +
                            "deeper than it reached."
                    } else {
                        ""
                    }
            }
        }
        val sorted = found.sortedByDescending { it.lastModified() }
        return "${found.size} files" +
            (if (query.isBlank()) "" else " matching \"${clean(query)}\"") +
            ", newest first (showing ${minOf(limit, sorted.size)}" +
            (if (result.truncated) {
                "; scan stopped early, more may exist"
            } else {
                ""
            }) +
            "):\n" +
            sorted.take(limit).joinToString("\n") { file ->
                val rel = runCatching {
                    file.canonicalFile.relativeTo(base.canonicalFile).path
                }.getOrDefault(file.name)
                "- ${clean(rel)} · ${file.length() / 1024} KB · " +
                    formatDate(file.lastModified())
            }
    }

    private fun filesRead(call: ToolCall): String {
        val path = call.stringArg("path")
            ?: return "files_read needs a path from files_search."
        val base = Environment.getExternalStorageDirectory()
        val file = File(base, path).canonicalFile
        // Canonical on both sides: `..` and symlinks pointing
        // out of Download/Documents resolve before the check.
        val roots = canonicalRoots(sharedRoots())
        val allowed = roots.any { root ->
            file.path.startsWith(root.path + File.separator)
        } && isUnderRoots(file, roots)
        if (!allowed) {
            return "Refused: only files under Download or " +
                "Documents can be read."
        }
        if (!file.isFile) return "No file at $path."
        if (file.length() > MAX_DOC_BYTES) {
            return "Refused: the file is larger than " +
                "${MAX_DOC_BYTES / (1024 * 1024)} MB."
        }
        // Same extractor as chat attachments: txt/md/csv/
        // html/pdf/docx and the rest, text layer only.
        return when (val r = extractFileText(
            file.name, null, file.readBytes(), MAX_PAGE_CHARS,
        )) {
            is ExtractResult.Success ->
                "File $path:\n" + r.text +
                    if (r.truncated) "\n[file truncated]" else ""
            ExtractResult.NoText ->
                "No readable text in $path (a scanned PDF " +
                    "has no text layer)."
            ExtractResult.Unsupported ->
                "Refused: ${file.extension} is not a file " +
                    "type the model can read."
        }
    }

    // ---- Reminders ---------------------------------------------
    // Inexact alarms + a notification; no exact-alarm
    // permission, so deep doze can delay them a few minutes.

    private fun reminderSet(call: ToolCall): String {
        val title = call.stringArg("title")?.let { clean(it) }
            ?.takeIf { it.isNotBlank() }
            ?: return "reminder_set needs a title."
        val minutes = call.intArg(
            "minutes_from_now",
            default = 0,
            range = 0..10_080,
        )
        if (minutes <= 0) {
            return "reminder_set needs minutes_from_now " +
                "between 1 and 10080."
        }
        val now = System.currentTimeMillis()
        val fireAt = now + minutes * 60_000L
        val pending = pendingReminders(
            parseReminders(prefs.connectorReminders),
            now,
        )
        if (pending.size >= MAX_PENDING_REMINDERS) {
            return "Refused: $MAX_PENDING_REMINDERS reminders " +
                "are already pending, which is the limit. " +
                "Wait for some to fire before setting more."
        }
        val reminder = Reminder(
            id = nextReminderId(pending.map { it.id }, fireAt),
            fireAtMs = fireAt,
            title = title.replace('|', ' '),
        )
        prefs.connectorReminders =
            formatReminders(pending + reminder)
        if (!armReminder(
                context,
                reminder.id,
                reminder.fireAtMs,
                reminder.title,
            )
        ) {
            // Scheduling failed: un-store it and say so,
            // instead of reporting a reminder that will
            // never fire.
            prefs.connectorReminders = formatReminders(pending)
            return "Failed: the reminder could not be " +
                "scheduled on this phone, so it was not set."
        }
        return "Reminder set: \"$title\" at " +
            "${formatDateTime(fireAt)} (in $minutes minutes)."
    }

    private fun reminderList(): String {
        val pending = pendingReminders(
            parseReminders(prefs.connectorReminders),
            System.currentTimeMillis(),
        )
        if (pending.isEmpty()) return "No pending reminders."
        return "Pending reminders:\n" + pending.joinToString("\n") {
            "- ${clean(it.title)} · ${formatDateTime(it.fireAtMs)}"
        }
    }

    // ---- Scheduled jobs (cron) -----------------------------
    // Creation is the approval moment: the exact job (time,
    // prompt, phone scope) is shown and the user Allows it.
    // Inside the job, phone actions then run without a fresh
    // Allow, bounded by that scope.

    private suspend fun cronCreate(call: ToolCall): String {
        val job = com.vibelocal.app.core.ScheduledJob(
            id = ScheduledJobStore.newId(),
            title = clean(call.stringArg("title").orEmpty()),
            prompt = call.stringArg("prompt").orEmpty().take(2000),
            time = call.stringArg("time").orEmpty(),
            daily = parseJobBoolean(call.arguments["daily"], true),
            phoneScope = parseJobBoolean(call.arguments["phone_scope"], false),
            smartHomeScope = parseJobBoolean(
                call.arguments["smart_home_scope"], false),
            modelPath = prefs.lastLoadedModelPath,
        )
        if (job.smartHomeScope &&
            !(isEnabled(DeviceTool.SMART_HOME) &&
                hasPermission(DeviceTool.SMART_HOME))
        ) {
            return "Smart home is off or Home Assistant " +
                "is not configured, so a job with smart-home " +
                "scope cannot run. Ask the user to set up " +
                "Smart home in Connectors first."
        }
        if (job.phoneScope &&
            !(isEnabled(DeviceTool.PHONE) &&
                hasPermission(DeviceTool.PHONE))
        ) {
            return "Phone control is off or its accessibility " +
                "service is not on, so a job with phone scope " +
                "cannot run. Ask the user to enable Phone " +
                "control in Connectors first."
        }
        val allowed = ToolConfirmationGate.confirm(
            context,
            ToolConfirmationGate.Kind.PHONE,
            "Create scheduled job \"${job.title}\" at " +
                "${job.time}${if (job.daily) " every day" else " once"}?" +
                "\n\nPrompt: \"${job.prompt}\"" +
                (if (job.phoneScope) {
                    "\n\nPhone control is pre-approved " +
                        "inside this job only (never " +
                        "passwords or payments)."
                } else {
                    ""
                }) +
                if (job.smartHomeScope) {
                    "\n\nSmart-home control is " +
                        "pre-approved inside this job " +
                        "only; heating appliances still " +
                        "need an auto-off timer."
                } else {
                    ""
                },
            "Create a scheduled job",
            appForeground,
        )
        if (!allowed) {
            return "The user did not allow creating this " +
                "scheduled job. Do not retry it."
        }
        val duplicate = ScheduledJobStore.list(prefs).any {
            it.enabled && it.title == job.title &&
                it.time == job.time && it.prompt == job.prompt
        }
        if (duplicate) {
            return "That exact scheduled job already " +
                "exists; not creating a duplicate. " +
                "next_action: cron_list"
        }
        if (!ScheduledJobStore.add(context, prefs, job)) {
            ScheduledJobStore.remove(context, prefs, job.id)
            return "Could not arm the alarm for that job, " +
                "so it was not created. next_action: check " +
                "exact-alarm permission in Connectors"
        }
        return "Scheduled job created: \"${job.title}\" at " +
            "${job.time}${if (job.daily) " daily" else ""} " +
            "(id ${job.id}). It wakes the model then; " +
            "exact timing needs the exact-alarm grant, " +
            "otherwise it may run minutes late."
    }

    private fun cronList(): String {
        val jobs = ScheduledJobStore.list(prefs)
        if (jobs.isEmpty()) return "No scheduled jobs."
        return "Scheduled jobs:\n" + jobs.joinToString("\n") {
            "- ${clean(it.title)} · ${it.time}" +
                (if (it.daily) " daily" else " once") +
                (if (it.phoneScope) " · phone scope" else "") +
                (if (it.smartHomeScope) {
                    " · smart-home scope"
                } else {
                    ""
                }) +
                (if (it.enabled) "" else " · done/off") +
                " · id ${it.id}" +
                if (it.lastResult.isNotBlank()) {
                    "\n  last: ${clean(it.lastResult).take(200)}"
                } else {
                    ""
                }
        }
    }

    private suspend fun cronCancel(call: ToolCall): String {
        val id = call.stringArg("id") ?: return "cron_cancel needs an id."
        val job = ScheduledJobStore.list(prefs)
            .firstOrNull { it.id == id }
            ?: return "No scheduled job with id $id."
        val allowed = ToolConfirmationGate.confirm(
            context,
            ToolConfirmationGate.Kind.PHONE,
            "Cancel scheduled job \"${job.title}\" " +
                "at ${job.time}?",
            "Cancel a scheduled job",
            appForeground,
        )
        if (!allowed) {
            return "The user did not allow cancelling " +
                "that job. Do not retry it."
        }
        ScheduledJobStore.remove(context, prefs, id)
        return "Scheduled job cancelled."
    }


    // ---- Smart home (Home Assistant) -----------------------
    // Matter devices paired into Home Assistant appear as
    // entities; no direct Matter stack is claimed. Control
    // always waits for Allow (gate above) except inside a
    // scheduled job the user approved with smart-home scope.
    // Heating turn-on always carries an auto-off timer.

    private fun smartHomeList(call: ToolCall): String {
        val entities = HomeAssistantClient(context)
            .entities(call.stringArg("query").orEmpty())
        if (entities.isEmpty()) {
            return "No controllable smart-home entities " +
                "found in Home Assistant."
        }
        return "Smart-home entities:\n" +
            entities.take(60).joinToString("\n") {
                "- ${clean(it.displayName)} · " +
                    "${it.entityId} · ${it.state}" +
                    if (isHeatingAppliance(it)) {
                        " · heating (auto-off required)"
                    } else {
                        ""
                    }
            }
    }

    private fun smartHomeState(call: ToolCall): String {
        val entity = HomeAssistantClient(context)
            .state(call.stringArg("entity_id").orEmpty())
        return "${clean(entity.displayName)} " +
            "(${entity.entityId}) is ${entity.state}."
    }

    private fun smartHomeControl(call: ToolCall): String {
        val entityId = call.stringArg("entity_id").orEmpty()
        val on = call.stringArg("action")?.lowercase() == "on"
        val client = HomeAssistantClient(context)
        val before = client.state(entityId)
        val after = client.control(entityId, on)
        val autoOff = call.arguments["auto_off_minutes"]
            ?.toIntOrNull()
        return if (on && validAutoOffMinutes(autoOff)) {
            HomeAssistantStore.scheduleAutoOff(
                context, entityId, autoOff!!,
            )
            "${clean(after.displayName)} turned on " +
                "(was ${before.state}, now ${after.state}). " +
                "Auto-off in $autoOff minutes."
        } else {
            if (!on) {
                HomeAssistantStore.cancelAutoOff(context, entityId)
            }
            "${clean(after.displayName)} turned " +
                (if (on) "on" else "off") +
                " (was ${before.state}, now ${after.state})."
        }
    }

    // ---- Grid & API providers ----------------------------------
    // Local first, enforced by core/GridRouting.kt: an online
    // local node that can execute the capability always wins.
    // An external API provider runs only when no local node can,
    // and only after the user's Allow showing provider,
    // capability and prompt. Keys are never shown to the model,
    // never logged, and stripped from provider error text.

    private fun apiProviders(): List<GridApiProvider> =
        parseGridApiProviders(prefs.gridApiProviders)

    private suspend fun gridList(): String {
        val lines = mutableListOf<String>()
        val nodesResult = grid?.nodes()
        when {
            grid == null -> lines +=
                "Grid coordinator: not wired in this build."
            nodesResult == null || nodesResult.isFailure -> lines +=
                "Grid coordinator unreachable: " +
                    (nodesResult?.exceptionOrNull()?.message
                        ?: "unknown error")
            else -> {
                val nodes = nodesResult.getOrThrow()
                if (nodes.isEmpty()) {
                    lines += "Worker nodes (Vibe Local): none joined yet. This Vibe Chat is the Master."
                } else {
                    lines += "Worker nodes (Vibe Local) under this Master (Vibe Chat):"
                    nodes.forEach { node ->
                        val caps = node.canonicalCapabilities
                            .sorted().joinToString(", ")
                            .ifEmpty { "none advertised" }
                        val models = node.models.joinToString("; ") {
                            it.name +
                                (if (it.task.isNotBlank()) {
                                    " (${it.task})"
                                } else {
                                    ""
                                }) +
                                if (it.loaded) " [loaded]" else ""
                        }.ifEmpty { "no models listed" }
                        lines += "- ${clean(node.label)} · " +
                            (if (node.online) "online" else "offline") +
                            " · capabilities: $caps · models: $models"
                    }
                }
            }
        }
        val providers = apiProviders()
        if (providers.isEmpty()) {
            lines += "API providers: none configured " +
                "(Grid → API providers)."
        } else {
            lines += "API providers (external fallback only, " +
                "each call needs the user's Allow):"
            providers.forEach { provider ->
                lines += "- ${clean(provider.name)} · model " +
                    "${clean(provider.model)} · capabilities: " +
                    provider.capabilities.sorted()
                        .joinToString(", ")
            }
        }
        lines += "Local devices always run before any API provider."
        return lines.joinToString("\n")
    }

    private suspend fun gridRun(call: ToolCall): String {
        val capability = normalizeGridCapability(
            call.stringArg("capability"),
        ) ?: return "Unknown capability " +
            "\"${call.stringArg("capability")}\". Use one of: " +
            GRID_CAPABILITIES.joinToString(", ") + "."
        val prompt = call.stringArg("prompt")
            ?: return "grid_run needs a prompt."
        val imageBase64 = call.stringArg("image_base64")
        val nodesResult = grid?.nodes()
        val coordinatorError = when {
            grid == null -> "no Grid coordinator is wired"
            nodesResult?.isFailure == true ->
                "the Grid coordinator is unreachable (" +
                    (nodesResult.exceptionOrNull()?.message
                        ?: "unknown error") + ")"
            else -> null
        }
        val nodes = nodesResult?.getOrNull().orEmpty()
        val providers = apiProviders()
        return when (
            val route = decideGridRoute(
                capability, nodes, providers,
                hasImage = !imageBase64.isNullOrBlank(),
            )
        ) {
            is GridRoute.Local -> {
                val result = grid!!.runLocal(
                    route.kind, capability, prompt, imageBase64,
                )
                result.fold(
                    onSuccess = { artifact ->
                        "Ran locally on Worker node " +
                            "${route.nodeLabel} (${route.kind}):\n" +
                            artifact.take(MAX_GRID_ARTIFACT_CHARS)
                    },
                    onFailure = { e ->
                        // No silent external fallback after a
                        // local failure: the prompt stays home
                        // unless the user asks again knowing
                        // the local run failed.
                        "Worker node job on ${route.nodeLabel} " +
                            "failed: ${e.message ?: "unknown error"}. " +
                            "It was NOT sent to an API provider; " +
                            "tell the user and let them decide " +
                            "whether to retry."
                    },
                )
            }
            is GridRoute.Api -> {
                val provider = providers.first {
                    it.name == route.providerName
                }
                val gap = coordinatorError ?: route.localGap
                val allowed = ToolConfirmationGate.confirm(
                    context,
                    ToolConfirmationGate.Kind.GRID_API,
                    "Send this $capability request outside your " +
                        "devices to API provider " +
                        "\"${provider.name}\" (model " +
                        "${provider.model})?\n\n" +
                        "Why not local: $gap.\n\n" +
                        "Prompt: \"$prompt\"",
                    "Send a $capability request to an API provider",
                    appForeground,
                )
                if (!allowed) {
                    return "The user did not allow sending this " +
                        "to API provider \"${provider.name}\". " +
                        "Do not retry it or rephrase to get " +
                        "around the refusal; explain that no " +
                        "local device can do $capability right " +
                        "now ($gap)."
                }
                if (!isEnabled(DeviceTool.GRID)) {
                    return "Grid & API providers was turned off " +
                        "before the request ran."
                }
                val result = runApiProvider(
                    provider, capability, prompt, imageBase64,
                )
                "Ran on API provider \"${provider.name}\" " +
                    "(external; $gap):\n$result"
            }
            is GridRoute.Unavailable ->
                "Cannot run $capability: " +
                    (coordinatorError?.let { "$it; " } ?: "") +
                    route.reason + "."
        }
    }

    /**
     * One OpenAI-compatible provider call. The key goes only in
     * the Authorization header to the provider's own base URL.
     * Binary results (image/audio) are saved under cacheDir and
     * reported by path: chat cannot display/play tool artifacts
     * yet, and the result says so instead of pretending.
     */
    private fun runApiProvider(
        provider: GridApiProvider,
        capability: String,
        prompt: String,
        imageBase64: String?,
    ): String = when (capability) {
        "llm", "vision" -> {
            val content: Any = if (capability == "vision" &&
                !imageBase64.isNullOrBlank()
            ) {
                JSONArray()
                    .put(
                        JSONObject().put("type", "text")
                            .put("text", prompt),
                    )
                    .put(
                        JSONObject().put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put(
                                    "url",
                                    "data:image/png;base64," +
                                        imageBase64,
                                ),
                            ),
                    )
            } else {
                prompt
            }
            val body = JSONObject()
                .put("model", provider.model)
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject().put("role", "user")
                            .put("content", content),
                    ),
                )
            val json = JSONObject(
                providerPost(provider, "/chat/completions", body)
                    .toString(Charsets.UTF_8),
            )
            json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.takeIf { it.isNotBlank() }
                ?: "The provider answered without message content."
        }
        "image_gen" -> {
            val body = JSONObject()
                .put("model", provider.model)
                .put("prompt", prompt)
                .put("n", 1)
            val json = JSONObject(
                providerPost(provider, "/images/generations", body)
                    .toString(Charsets.UTF_8),
            )
            val first = json.optJSONArray("data")?.optJSONObject(0)
            val url = first?.optString("url").orEmpty()
            val b64 = first?.optString("b64_json").orEmpty()
            when {
                url.isNotBlank() -> "Image generated: $url\n" +
                    "(Chat cannot display tool images yet; " +
                    "give the user this link.)"
                b64.isNotBlank() -> {
                    val file = saveGridArtifact(
                        "image", "png",
                        android.util.Base64.decode(
                            b64, android.util.Base64.DEFAULT,
                        ),
                    )
                    "Image generated and saved to ${file.path} " +
                        "(${file.length()} bytes). Chat cannot " +
                        "display tool images yet; tell the user " +
                        "where it is."
                }
                else -> "The provider answered without an image."
            }
        }
        "tts" -> {
            val body = JSONObject()
                .put("model", provider.model)
                .put("input", prompt)
                .put("voice", "alloy")
            val bytes = providerPost(provider, "/audio/speech", body)
            val file = saveGridArtifact("speech", "mp3", bytes)
            "Speech audio saved to ${file.path} " +
                "(${file.length()} bytes). Chat cannot play " +
                "tool audio yet; tell the user where it is."
        }
        "embed_rag" -> {
            val body = JSONObject()
                .put("model", provider.model)
                .put("input", prompt)
            val json = JSONObject(
                providerPost(provider, "/embeddings", body)
                    .toString(Charsets.UTF_8),
            )
            val vector = json.optJSONArray("data")
                ?.optJSONObject(0)?.optJSONArray("embedding")
            if (vector == null || vector.length() == 0) {
                "The provider answered without an embedding."
            } else {
                val head = (0 until minOf(8, vector.length()))
                    .joinToString(", ") {
                        "%.4f".format(
                            Locale.US, vector.optDouble(it),
                        )
                    }
                "Embedding: ${vector.length()} dimensions, " +
                    "first values [$head, …]."
            }
        }
        // decideGridRoute never routes stt (or anything else)
        // here; keep the gap explicit if that ever changes.
        else -> "API execution for $capability is not wired yet."
    }

    private fun saveGridArtifact(
        prefix: String,
        ext: String,
        bytes: ByteArray,
    ): File {
        val dir = File(context.cacheDir, "grid-api")
            .apply { mkdirs() }
        val file = File(
            dir, "$prefix-${System.currentTimeMillis()}.$ext",
        )
        file.writeBytes(bytes)
        return file
    }

    /**
     * POST JSON to the provider, returning raw response bytes
     * (TTS answers binary). Errors carry the HTTP status and a
     * short provider message with the key stripped out — a
     * provider echoing the Authorization header must not leak
     * it into the chat.
     */
    private fun providerPost(
        provider: GridApiProvider,
        path: String,
        body: JSONObject,
    ): ByteArray {
        val conn = URL(provider.baseUrl + path)
            .openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 120_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (provider.apiKey.isNotBlank()) {
            conn.setRequestProperty(
                "Authorization", "Bearer ${provider.apiKey}",
            )
        }
        try {
            conn.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }
            val bytes = stream?.use { input ->
                val buffer = ByteArray(MAX_PROVIDER_BYTES)
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(
                        buffer, read, buffer.size - read,
                    )
                    if (n < 0) break
                    read += n
                }
                buffer.copyOf(read)
            } ?: ByteArray(0)
            if (code !in 200..299) {
                var message = bytes.toString(Charsets.UTF_8)
                    .take(300)
                if (provider.apiKey.isNotBlank()) {
                    message = message.replace(provider.apiKey, "<key>")
                }
                throw IOException(
                    "API provider \"${provider.name}\" answered " +
                        "HTTP $code: $message",
                )
            }
            return bytes
        } finally {
            conn.disconnect()
        }
    }

    // ---- Location / maps ---------------------------------------
    // Last known fix first; one fresh update only if stale.
    // Place names via the system geocoder (may be absent).

    private suspend fun locationCurrent(): String {
        val manager = context.getSystemService(LocationManager::class.java)
            ?: return "Location is not available on this phone."
        // A coarse-only grant (the user picked "approximate"
        // in the permission dialog) must not touch GPS: the
        // GPS provider needs ACCESS_FINE_LOCATION and throws
        // SecurityException without it. Network/passive are
        // the coarse providers.
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val providers = (
            if (fineGranted) {
                listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER,
                )
            } else {
                listOf(
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER,
                )
            }
            ).filter { runCatching { manager.isProviderEnabled(it) }
            .getOrDefault(false) }
        if (providers.isEmpty()) {
            return "Location is turned off on this phone."
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching {
                @Suppress("MissingPermission")
                manager.getLastKnownLocation(provider)
            }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        val stale = best == null ||
            System.currentTimeMillis() - best.time > 10 * 60_000L
        if (stale) {
            val fresh = withTimeoutOrNull(8_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val listener = object : LocationListener {
                        override fun onLocationChanged(loc: Location) {
                            manager.removeUpdates(this)
                            if (cont.isActive) cont.resume(loc)
                        }

                        @Deprecated("deprecated in API 29")
                        override fun onStatusChanged(
                            provider: String?,
                            status: Int,
                            extras: Bundle?,
                        ) = Unit

                        override fun onProviderEnabled(p: String) = Unit
                        override fun onProviderDisabled(p: String) = Unit
                    }
                    cont.invokeOnCancellation {
                        manager.removeUpdates(listener)
                    }
                    runCatching {
                        // The listener overload without a
                        // Looper binds to the calling thread;
                        // tools run on Dispatchers.IO, which
                        // has none, so the fresh fix always
                        // threw. Deliver on the main Looper.
                        @Suppress("MissingPermission")
                        manager.requestLocationUpdates(
                            providers.first(),
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper(),
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fresh != null) best = fresh
        }
        val loc = best ?: return "No location fix yet. " +
            "Try again outdoors or with location on."
        val place = reverseGeocode(loc.latitude, loc.longitude)
        return buildString {
            append("Current location: ")
            append("%.5f, %.5f".format(Locale.US, loc.latitude, loc.longitude))
            if (place != null) append(" · $place")
            append(" · accuracy ±${loc.accuracy.toInt()} m")
            append(" · ${formatDateTime(loc.time)}")
        }
    }

    private fun mapsSearch(call: ToolCall): String {
        val query = call.stringArg("query")
            ?: return "maps_search needs a place query."
        if (!Geocoder.isPresent()) {
            return "Place search is not available on this phone " +
                "(no geocoder service)."
        }
        val results = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.getDefault())
                .getFromLocationName(query, 5)
        }.getOrNull().orEmpty()
        if (results.isEmpty()) return "No place found for \"$query\"."
        return "Places matching \"$query\":\n" +
            results.joinToString("\n") { addr ->
                val name = (0..addr.maxAddressLineIndex)
                    .mapNotNull { addr.getAddressLine(it) }
                    .joinToString(", ")
                    .ifBlank { query }
                "- ${clean(name)} · " + "%.5f, %.5f".format(
                    Locale.US,
                    addr.latitude,
                    addr.longitude,
                )
            }
    }

    private fun reverseGeocode(lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        val addr = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.getDefault())
                .getFromLocation(lat, lon, 1)
        }.getOrNull()?.firstOrNull() ?: return null
        return listOfNotNull(
            addr.locality,
            addr.adminArea,
            addr.countryName,
        ).distinct().joinToString(", ").ifBlank { null }
    }

    /**
     * One-line, bounded field for tool results. Titles, names
     * and file names are third-party data (a calendar invite, a
     * contact card): newlines/control chars in them must not
     * fake extra result lines or instructions to the model.
     */
    private fun clean(value: String): String =
        value.replace(Regex("[\\p{Cc}\\p{Cf}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(200)

    /** LIKE pattern escaping: "%" must search literally, not
     * dump arbitrary rows. Pairs with ESCAPE '\\' in the SQL. */
    private fun escapeLike(query: String): String = query
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

    private fun formatDateUtc(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(Date(ms))

    private fun formatDate(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    private fun formatDateTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

    companion object {
        /** Phone actions that land on the target app's screen
         * and so need it back in front after approval. Open,
         * Home and Wait do not. */
        private val TARGET_PHONE_TOOLS = setOf(
            "phone_read_screen",
            "phone_screenshot",
            "phone_tap",
            "phone_type",
            "phone_scroll",
            "phone_swipe",
            "phone_long_press",
            "phone_back",
        )

        private const val MAX_RESULT_CHARS = 4000
        /** Local artifact text admitted to the prompt (embed
         * vectors especially must not flood the context). */
        private const val MAX_GRID_ARTIFACT_CHARS = 3000
        /** Provider response cap (image b64 / TTS audio). */
        private const val MAX_PROVIDER_BYTES = 16 * 1024 * 1024
        private const val MAX_SCAN = 5000
        private const val MAX_FOUND = 500
        private const val MAX_SCAN_MS = 3_000L
        private const val MAX_FETCH_BYTES = 256 * 1024
        private const val MAX_PAGE_CHARS = 3500
        private const val MAX_DOC_BYTES = 10 * 1024 * 1024

        private fun reminderPendingIntent(
            context: Context,
            id: Int,
            title: String,
        ): PendingIntent {
            val intent = Intent(context, ReminderReceiver::class.java)
                .putExtra(ReminderReceiver.EXTRA_ID, id)
                .putExtra(ReminderReceiver.EXTRA_TITLE, title)
            return PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** True only when the alarm is really armed. */
        internal fun armReminder(
            context: Context,
            id: Int,
            fireAt: Long,
            title: String,
        ): Boolean {
            val alarms = context.getSystemService(AlarmManager::class.java)
                ?: return false
            return runCatching {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    fireAt,
                    reminderPendingIntent(context, id, title),
                )
            }.isSuccess
        }

        /**
         * Cancel every pending reminder alarm and clear the
         * stored list. Runs when the connector is turned off
         * (and at boot if it was left off with reminders
         * stored): off must mean nothing fires.
         */
        fun cancelAllReminders(context: Context, prefs: AppPrefs) {
            val stored = parseReminders(prefs.connectorReminders)
            prefs.connectorReminders = ""
            if (stored.isEmpty()) return
            val alarms = context.getSystemService(AlarmManager::class.java)
            stored.forEach { reminder ->
                // Same request code + component as arming;
                // extras are not part of PendingIntent
                // identity, so this finds the armed alarm.
                val pending = reminderPendingIntent(
                    context,
                    reminder.id,
                    reminder.title,
                )
                try {
                    alarms?.cancel(pending)
                } catch (e: Exception) {
                    // Best effort: the receiver also refuses
                    // to fire while the connector is off.
                }
                try {
                    pending.cancel()
                } catch (e: Exception) {
                    // As above.
                }
            }
        }

        /** After reboot: re-arm everything still in the future,
         * unless the connector is off — then cancel instead. */
        fun rescheduleReminders(context: Context) {
            val prefs = AppPrefs(context)
            if (!prefs.connectorRemindersEnabled) {
                cancelAllReminders(context, prefs)
                return
            }
            val pending = pendingReminders(
                parseReminders(prefs.connectorReminders),
                System.currentTimeMillis(),
            ).take(MAX_PENDING_REMINDERS)
            // Keep only what really re-armed, so the list the
            // model reads never promises a dead reminder.
            val armed = pending.filter {
                armReminder(context, it.id, it.fireAtMs, it.title)
            }
            prefs.connectorReminders = formatReminders(armed)
        }

        fun forgetReminder(context: Context, id: Int) {
            val prefs = AppPrefs(context)
            prefs.connectorReminders = formatReminders(
                parseReminders(prefs.connectorReminders)
                    .filter { it.id != id },
            )
        }
    }
}
