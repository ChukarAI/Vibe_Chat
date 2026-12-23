package com.vibelocal.app.core

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Chukar Profile stats for the drawer profile card (Mentor
 * contract, 2026-12-21): one GET with the session token when
 * the drawer opens, cached on device, never polled. Signed
 * out (no token stored) means no request at all and the card
 * keeps its local line, so no numbers are ever invented.
 *
 * The worker's stats shape is read flexibly: a dedicated
 * /api/me/stats answer wins; until it exists the same counts
 * are derived from /api/me + /api/me/hardware, and the
 * published count stays absent rather than guessed.
 */
data class ProfileStats(
    val hardwareCount: Int,
    val publicHardwareCount: Int,
    val privateHardwareCount: Int,
    val publishedCount: Int?,
    val isPublic: Boolean,
)

object ChukarProfileStats {
    const val BASE_URL = "https://chukar-profile.chukarprofile.workers.dev"
    private const val PREFS = "chukar_profile"
    private const val KEY_TOKEN = "session_token"
    private const val KEY_CACHE = "stats_cache"

    fun sessionToken(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, "").orEmpty()

    /** Stored by the future in-app login; clearing signs out. */
    fun setSessionToken(context: Context, token: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (token.isBlank()) {
            prefs.edit().remove(KEY_TOKEN).remove(KEY_CACHE).apply()
        } else {
            if (sessionToken(context) != token.trim()) {
                prefs.edit().putString(KEY_TOKEN, token.trim())
                    .remove(KEY_CACHE).apply()
            }
        }
    }

    fun cached(context: Context): ProfileStats? {
        if (sessionToken(context).isBlank()) return null
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null) ?: return null
        return runCatching { parseStats(JSONObject(raw)) }.getOrNull()
    }

    /**
     * Blocking network call; run off the main thread. Returns
     * the fresh stats, the cache on a transient failure, or
     * null when signed out / the session is rejected.
     */
    fun refresh(context: Context): ProfileStats? {
        val token = sessionToken(context)
        if (token.isBlank()) return null
        val stats = get("/api/me/stats", token)
        if (stats.code == 401) {
            setSessionToken(context, "")
            return null
        }
        val parsed = when {
            stats.code == 200 && stats.body != null ->
                runCatching { parseStats(JSONObject(stats.body)) }.getOrNull()
            stats.code == 404 -> try {
                deriveFromMe(token)
            } catch (_: SecurityException) {
                setSessionToken(context, "")
                return null
            }
            else -> null
        }
        if (parsed == null) return cached(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CACHE, statsJson(parsed)).apply()
        return parsed
    }

    private fun deriveFromMe(token: String): ProfileStats? {
        val me = get("/api/me", token)
        if (me.code == 401 || me.code == 403) throw SecurityException("session rejected")
        if (me.code != 200 || me.body == null) return null
        val hardware = get("/api/me/hardware", token)
        if (hardware.code == 401 || hardware.code == 403) {
            throw SecurityException("session rejected")
        }
        if (hardware.code != 200 || hardware.body == null) return null
        return runCatching {
            val user = JSONObject(me.body).optJSONObject("user") ?: JSONObject()
            val list = JSONObject(hardware.body).optJSONArray("hardware")
            var publicCount = 0
            var total = 0
            if (list != null) {
                total = list.length()
                for (i in 0 until total) {
                    if (list.optJSONObject(i)?.optBoolean("public") == true) publicCount++
                }
            }
            ProfileStats(
                hardwareCount = total,
                publicHardwareCount = publicCount,
                privateHardwareCount = total - publicCount,
                publishedCount = null,
                isPublic = user.optBoolean("is_public"),
            )
        }.getOrNull()
    }

    /** Flexible reader for the stats answer and our own cache. */
    fun parseStats(root: JSONObject): ProfileStats {
        val s = root.optJSONObject("stats") ?: root
        fun count(vararg names: String): Int? {
            for (name in names) {
                if (s.has(name) && !s.isNull(name)) return s.optInt(name).coerceAtLeast(0)
            }
            return null
        }
        val hardware = count("hardware_count", "hardware", "devices") ?: 0
        val publicHardware = count("public_hardware_count", "public_hardware")
            ?: if (s.optBoolean("is_public")) hardware else 0
        val privateHardware = count("private_hardware_count", "private_hardware")
            ?: (hardware - publicHardware).coerceAtLeast(0)
        return ProfileStats(
            hardwareCount = hardware,
            publicHardwareCount = publicHardware,
            privateHardwareCount = privateHardware,
            publishedCount = count("published_count", "published", "published_results"),
            isPublic = s.optBoolean("is_public", s.optBoolean("public")),
        )
    }

    private fun statsJson(stats: ProfileStats): String = JSONObject()
        .put("hardware_count", stats.hardwareCount)
        .put("public_hardware_count", stats.publicHardwareCount)
        .put("private_hardware_count", stats.privateHardwareCount)
        .apply { stats.publishedCount?.let { put("published_count", it) } }
        .put("is_public", stats.isPublic)
        .toString()

    private data class Reply(val code: Int, val body: String?)

    private fun get(path: String, token: String): Reply {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            val body = if (code in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            Reply(code, body)
        } catch (_: Exception) {
            Reply(-1, null)
        } finally {
            connection?.disconnect()
        }
    }
}
