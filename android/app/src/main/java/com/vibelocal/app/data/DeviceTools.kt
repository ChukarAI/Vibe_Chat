package com.vibelocal.app.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.vibelocal.app.core.ToolCall
import com.vibelocal.app.core.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Built-in on-device connector tools (user, 2026-12-14):
 * gallery first, then calendar and contacts. Each tool is off
 * by default, needs its Android permission, and runs entirely
 * on the phone — results go to the local model and nowhere
 * else. Gmail and browser are a later phase; nothing here
 * pretends they exist.
 *
 * A tool is only advertised to the model when its toggle is
 * on AND its permission is granted, so the model can never
 * call into a permission wall. Execution re-checks both.
 */
enum class DeviceTool(val spec: ToolSpec) {
    GALLERY(
        ToolSpec(
            name = "gallery_search",
            description = "Search the user's photo gallery by file " +
                "or album name. Returns matching photos with album " +
                "and date, newest first. Empty query lists the " +
                "most recent photos.",
            argumentsHint = "{\"query\":\"beach\",\"limit\":10}",
        ),
    ),
    CALENDAR(
        ToolSpec(
            name = "calendar_upcoming",
            description = "List the user's upcoming calendar " +
                "events. Optional query filters by title.",
            argumentsHint = "{\"days\":7,\"query\":\"dentist\"}",
        ),
    ),
    CONTACTS(
        ToolSpec(
            name = "contacts_search",
            description = "Search the user's contacts by name. " +
                "Returns names with phone numbers.",
            argumentsHint = "{\"query\":\"Sara\"}",
        ),
    ),
}

class DeviceTools(
    private val context: Context,
    private val prefs: AppPrefs,
) {
    fun isEnabled(tool: DeviceTool): Boolean = when (tool) {
        DeviceTool.GALLERY -> prefs.connectorGalleryEnabled
        DeviceTool.CALENDAR -> prefs.connectorCalendarEnabled
        DeviceTool.CONTACTS -> prefs.connectorContactsEnabled
    }

    fun setEnabled(tool: DeviceTool, enabled: Boolean) {
        when (tool) {
            DeviceTool.GALLERY -> prefs.connectorGalleryEnabled = enabled
            DeviceTool.CALENDAR -> prefs.connectorCalendarEnabled = enabled
            DeviceTool.CONTACTS -> prefs.connectorContactsEnabled = enabled
        }
    }

    fun permissionFor(tool: DeviceTool): String = when (tool) {
        DeviceTool.GALLERY -> if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        DeviceTool.CALENDAR -> Manifest.permission.READ_CALENDAR
        DeviceTool.CONTACTS -> Manifest.permission.READ_CONTACTS
    }

    fun hasPermission(tool: DeviceTool): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            permissionFor(tool),
        ) == PackageManager.PERMISSION_GRANTED

    /** Tools the model may call right now: toggle on + granted. */
    fun availableTools(): List<DeviceTool> =
        DeviceTool.entries.filter { isEnabled(it) && hasPermission(it) }

    suspend fun execute(call: ToolCall): String = withContext(Dispatchers.IO) {
        val tool = DeviceTool.entries.firstOrNull { it.spec.name == call.tool }
            ?: return@withContext "Unknown tool: ${call.tool}"
        if (!isEnabled(tool)) {
            return@withContext "The ${tool.spec.name} connector is " +
                "turned off in Connectors."
        }
        if (!hasPermission(tool)) {
            return@withContext "Permission for ${tool.spec.name} is " +
                "not granted. The user can grant it in Connectors."
        }
        runCatching {
            when (tool) {
                DeviceTool.GALLERY -> gallerySearch(call)
                DeviceTool.CALENDAR -> calendarUpcoming(call)
                DeviceTool.CONTACTS -> contactsSearch(call)
            }
        }.getOrElse { e ->
            "Tool ${tool.spec.name} failed: ${e.message ?: "unknown error"}"
        }.take(MAX_RESULT_CHARS)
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
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ?"
        }
        val args = if (query.isBlank()) {
            null
        } else {
            arrayOf("%$query%", "%$query%")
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
                    val name = cursor.getString(nameAt) ?: "photo"
                    val album = cursor.getString(albumAt) ?: ""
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
        return buildString {
            append(
                if (query.isBlank()) {
                    "$total photos in the gallery, newest first"
                } else {
                    "$total photos match \"$query\", newest first"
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
            while (cursor.moveToNext() && lines.size < 30) {
                val title = cursor.getString(titleAt) ?: "(untitled)"
                if (query != null && query !in title.lowercase()) continue
                val begin = cursor.getLong(beginAt)
                val end = cursor.getLong(endAt)
                val place = cursor.getString(placeAt).orEmpty()
                val allDay = cursor.getInt(allDayAt) != 0
                lines += "- $title · " +
                    if (allDay) {
                        "${formatDate(begin)} (all day)"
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
        return "Upcoming events (next $days days):\n" +
            lines.joinToString("\n")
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
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            val nameAt = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            )
            val numberAt = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            while (cursor.moveToNext() && lines.size < limit) {
                val name = cursor.getString(nameAt) ?: continue
                val number = cursor.getString(numberAt) ?: continue
                lines += "- $name · $number"
            }
        }
        if (lines.isEmpty()) return "No contacts match \"$query\"."
        return "Contacts matching \"$query\":\n" + lines.joinToString("\n")
    }

    private fun formatDate(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    private fun formatDateTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

    companion object {
        private const val MAX_RESULT_CHARS = 4000
        private const val MAX_SCAN = 5000
    }
}
