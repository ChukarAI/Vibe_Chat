package com.vibelocal.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.vibelocal.app.core.SmartHomeEntity
import com.vibelocal.app.core.isControllableEntity
import com.vibelocal.app.core.normalizeHomeAssistantUrl
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Home Assistant REST client + credential store.
 *
 * The long-lived access token is encrypted with an
 * AndroidKeyStore AES-GCM key before it touches prefs, and
 * prefs are already excluded from cloud backup / device
 * transfer. The token is never shown to the model, never
 * logged, and never put in a URL.
 *
 * Matter: devices paired into Home Assistant (including
 * Matter ones) appear as entities here. The app has no
 * direct Matter stack and does not claim one.
 */
object HomeAssistantStore {
    private const val PREFS = "vibe_smart_home"
    private const val KEY_URL = "ha_url"
    private const val KEY_TOKEN_ENC = "ha_token_enc"
    private const val KEY_AUTO_OFF = "ha_auto_off"
    private const val KEYSTORE_ALIAS = "vibe_ha_token"

    fun url(context: Context): String =
        prefs(context).getString(KEY_URL, "") ?: ""

    fun hasToken(context: Context): Boolean =
        !prefs(context).getString(KEY_TOKEN_ENC, "").isNullOrBlank()

    fun isConfigured(context: Context): Boolean =
        normalizeHomeAssistantUrl(url(context)) != null &&
            hasToken(context)

    fun save(context: Context, rawUrl: String, token: String) {
        val edit = prefs(context).edit()
            .putString(KEY_URL, normalizeHomeAssistantUrl(rawUrl)
                ?: rawUrl.trim())
        if (token.isNotBlank()) {
            edit.putString(KEY_TOKEN_ENC, encrypt(token.trim()))
        }
        edit.apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_URL)
            .remove(KEY_TOKEN_ENC).apply()
    }

    internal fun token(context: Context): String? {
        val enc = prefs(context).getString(KEY_TOKEN_ENC, null)
            ?: return null
        return runCatching { decrypt(enc) }.getOrNull()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore")
            .apply { load(null) }
        (store.getEntry(KEYSTORE_ALIAS, null)
            as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_NONE,
                )
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
            ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String {
        val (ivB64, bodyB64) = enc.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, key(),
            GCMParameterSpec(
                128, Base64.decode(ivB64, Base64.NO_WRAP),
            ),
        )
        return String(
            cipher.doFinal(Base64.decode(bodyB64, Base64.NO_WRAP)),
            Charsets.UTF_8,
        )
    }

    // ---- auto-off timers (heating safety) -------------------

    /** entity_id -> fireAtMs, persisted so reboot re-arms. */
    fun pendingAutoOff(context: Context): Map<String, Long> =
        runCatching {
            val obj = JSONObject(
                prefs(context).getString(KEY_AUTO_OFF, "{}") ?: "{}",
            )
            obj.keys().asSequence()
                .associateWith { obj.optLong(it) }
                .filterValues { it > 0 }
        }.getOrDefault(emptyMap())

    fun scheduleAutoOff(
        context: Context,
        entityId: String,
        minutes: Int,
    ): Long {
        val fireAt = System.currentTimeMillis() + minutes * 60_000L
        val all = pendingAutoOff(context) + (entityId to fireAt)
        prefs(context).edit().putString(
            KEY_AUTO_OFF,
            JSONObject(all).toString(),
        ).apply()
        armAutoOff(context, entityId, fireAt)
        return fireAt
    }

    fun cancelAutoOff(context: Context, entityId: String) {
        val all = pendingAutoOff(context) - entityId
        prefs(context).edit().putString(
            KEY_AUTO_OFF,
            JSONObject(all).toString(),
        ).apply()
        context.getSystemService(AlarmManager::class.java)
            ?.cancel(autoOffIntent(context, entityId))
    }

    /** Re-arm after reboot; overdue timers fire now (off is
     * the safe direction for a heating appliance). */
    fun rearmAutoOff(context: Context) {
        val now = System.currentTimeMillis()
        pendingAutoOff(context).forEach { (entityId, fireAt) ->
            armAutoOff(context, entityId, maxOf(fireAt, now + 2_000))
        }
    }

    private fun armAutoOff(
        context: Context,
        entityId: String,
        fireAt: Long,
    ) {
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return
        runCatching {
            if (Build.VERSION.SDK_INT < 31 ||
                alarms.canScheduleExactAlarms()
            ) {
                alarms.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt,
                    autoOffIntent(context, entityId),
                )
            } else {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt,
                    autoOffIntent(context, entityId),
                )
            }
        }
    }

    private fun autoOffIntent(
        context: Context,
        entityId: String,
    ): PendingIntent {
        val intent = Intent(context, SmartHomeAutoOffReceiver::class.java)
            .putExtra(EXTRA_ENTITY, entityId)
        return PendingIntent.getBroadcast(
            context, ("ha-off:" + entityId).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    const val EXTRA_ENTITY = "entity_id"
}

class SmartHomeAutoOffReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            HomeAssistantStore.rearmAutoOff(context)
            return
        }
        val entityId = intent.getStringExtra(
            HomeAssistantStore.EXTRA_ENTITY,
        ) ?: return
        val pending = goAsync()
        Thread {
            runCatching {
                HomeAssistantClient(context).control(entityId, on = false)
            }
            HomeAssistantStore.cancelAutoOff(context, entityId)
            pending.finish()
        }.start()
    }
}

/** Blocking REST calls; call from IO. Errors are plain text
 * with no token and no URL credentials in them. */
class HomeAssistantClient(private val context: Context) {

    private fun base(): String =
        normalizeHomeAssistantUrl(HomeAssistantStore.url(context))
            ?: error("Home Assistant is not configured in Connectors.")

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
    ): String {
        val token = HomeAssistantStore.token(context)
            ?: error("Home Assistant token is missing; " +
                "re-enter it in Connectors.")
        val conn = URL(base() + path)
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            })?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                error(
                    when (code) {
                        401, 403 -> "Home Assistant refused the " +
                            "token (HTTP $code). Create a new " +
                            "long-lived token and save it in " +
                            "Connectors."
                        404 -> "Home Assistant returned 404 for " +
                            "$path. Check the URL and entity id."
                        else -> "Home Assistant HTTP $code: " +
                            text.take(200)
                    },
                )
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseEntity(o: JSONObject): SmartHomeEntity {
        val attrs = o.optJSONObject("attributes") ?: JSONObject()
        return SmartHomeEntity(
            entityId = o.optString("entity_id"),
            state = o.optString("state"),
            friendlyName = attrs.optString("friendly_name"),
            deviceClass = attrs.optString("device_class"),
        )
    }

    fun entities(query: String = ""): List<SmartHomeEntity> {
        val arr = JSONArray(request("GET", "/api/states"))
        val all = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { parseEntity(it) }
        }.filter { isControllableEntity(it.entityId) }
        if (query.isBlank()) return all
        val q = query.lowercase()
        return all.filter {
            q in it.entityId.lowercase() ||
                q in it.friendlyName.lowercase()
        }
    }

    fun state(entityId: String): SmartHomeEntity =
        parseEntity(JSONObject(request("GET", "/api/states/$entityId")))

    fun control(entityId: String, on: Boolean): SmartHomeEntity {
        val domain = entityId.substringBefore('.')
        val service = if (on) "turn_on" else "turn_off"
        request(
            "POST", "/api/services/$domain/$service",
            JSONObject().put("entity_id", entityId),
        )
        return state(entityId)
    }
}
