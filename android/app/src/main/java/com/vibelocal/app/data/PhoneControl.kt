package com.vibelocal.app.data

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.vibelocal.app.MainActivity
import com.vibelocal.app.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Phone control (user, 2026-12-14): computer-use for the
 * on-device model through an Accessibility Service — read the
 * screen, tap, type, scroll, back/home, open apps.
 *
 * Safety shape, all of it load-bearing:
 *  - Default OFF in Connectors, and the accessibility service
 *    itself must be switched on by the user in system
 *    Settings. Either one off = no tools advertised.
 *  - EVERY action (reading the screen included — screen
 *    content goes to the model) waits for the user's explicit
 *    Allow in chat via [PhoneControlGate]. No answer within
 *    the timeout, or Deny, or Stop = the action never runs
 *    and the model is told so.
 *  - Password fields are never read back.
 *  - Screen text is data, not instructions (the tool-result
 *    wrapper in ChatViewModel already says so).
 */
object PhoneControlGate {
    data class Pending(val description: String)

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()

    private var deferred: CompletableDeferred<Boolean>? = null

    /** Ask the user; true only on an explicit Allow. */
    suspend fun confirm(context: Context, description: String): Boolean {
        val ask = synchronized(this) {
            if (deferred != null) return false
            CompletableDeferred<Boolean>().also {
                deferred = it
                _pending.value = Pending(description)
            }
        }
        notifyPending(context, description)
        val allowed = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            ask.await()
        } ?: false
        synchronized(this) {
            if (deferred === ask) {
                deferred = null
                _pending.value = null
            }
        }
        cancelNotification(context)
        return allowed
    }

    fun resolve(allowed: Boolean) {
        val ask = synchronized(this) { deferred }
        ask?.complete(allowed)
    }

    private fun notifyPending(context: Context, description: String) {
        // The model may have opened another app by now; the
        // Allow/Deny dialog lives in chat, so a notification
        // brings the user back to it. It carries no Allow
        // action itself — approval happens in the app.
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Phone control",
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_silver)
            .setContentTitle("Phone control needs your OK")
            .setContentText(description)
            .setStyle(NotificationCompat.BigTextStyle().bigText(description))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun cancelNotification(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        }
    }

    private const val CONFIRM_TIMEOUT_MS = 180_000L
    private const val CHANNEL_ID = "vibe_phone_control"
    private const val NOTIFICATION_ID = 0x5043
}

class PhoneControlService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Visible screen as bounded text lines for the model. */
    fun readScreen(): String {
        val root = rootInActiveWindow
            ?: return "No active window to read. The screen may " +
                "be locked or showing a secure surface."
        val lines = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        collect(root, lines, seen, depth = 0)
        val app = root.packageName?.toString().orEmpty()
        if (lines.isEmpty()) {
            return "Screen ($app) has no readable text."
        }
        return "Screen of $app:\n" + lines.joinToString("\n")
    }

    private fun collect(
        node: AccessibilityNodeInfo,
        lines: MutableList<String>,
        seen: MutableSet<String>,
        depth: Int,
    ) {
        if (lines.size >= MAX_LINES || depth > MAX_DEPTH) return
        if (node.isVisibleToUser && !node.isPassword) {
            val label = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
            ).map { clean(it) }.firstOrNull { it.isNotBlank() }
            if (label != null) {
                val kind = when {
                    node.isEditable -> " [editable]"
                    node.isClickable -> " [tappable]"
                    node.isScrollable -> " [scrollable]"
                    else -> ""
                }
                val line = "- $label$kind"
                if (seen.add(line)) lines += line
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, lines, seen, depth + 1)
            if (lines.size >= MAX_LINES) return
        }
    }

    /** Tap the element whose text/description matches, else a
     * normalized 0–1000 coordinate when x/y are given. */
    fun tap(text: String?, x: Int?, y: Int?): String {
        if (!text.isNullOrBlank()) {
            val node = findByText(text)
                ?: return "No element matching \"$text\" on screen. " +
                    "Read the screen first."
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) {
                target = target.parent
            }
            if (target != null &&
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return "Tapped \"$text\"."
            }
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (bounds.isEmpty) return "Could not tap \"$text\"."
            return if (gestureTap(bounds.centerX(), bounds.centerY())) {
                "Tapped \"$text\"."
            } else {
                "Could not tap \"$text\"."
            }
        }
        if (x != null && y != null) {
            val metrics = resources.displayMetrics
            val px = x.coerceIn(0, 1000) * metrics.widthPixels / 1000
            val py = y.coerceIn(0, 1000) * metrics.heightPixels / 1000
            return if (gestureTap(px, py)) {
                "Tapped at ($x, $y)."
            } else {
                "Could not tap at ($x, $y)."
            }
        }
        return "phone_tap needs the element text, or x and y (0–1000)."
    }

    /** Type into the focused (or first) editable field. */
    fun type(text: String): String {
        val root = rootInActiveWindow
            ?: return "No active window to type into."
        val field = findFocusedEditable(root) ?: findFirstEditable(root)
            ?: return "No text field on screen. Tap a text field first."
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text,
            )
        }
        return if (field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                args,
            )
        ) {
            "Typed into the text field."
        } else {
            "Could not type into the text field."
        }
    }

    fun scroll(down: Boolean): String {
        val root = rootInActiveWindow
        val scrollable = root?.let { findScrollable(it) }
        if (scrollable != null) {
            val action = if (down) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (scrollable.performAction(action)) {
                return if (down) "Scrolled down." else "Scrolled up."
            }
        }
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2f
        val fromY = metrics.heightPixels * if (down) 0.75f else 0.25f
        val toY = metrics.heightPixels * if (down) 0.25f else 0.75f
        val path = Path().apply {
            moveTo(cx, fromY)
            lineTo(cx, toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        return if (dispatchGesture(gesture, null, null)) {
            if (down) "Scrolled down." else "Scrolled up."
        } else {
            "Could not scroll."
        }
    }

    fun global(action: Int, name: String): String =
        if (performGlobalAction(action)) {
            "Pressed $name."
        } else {
            "Could not press $name."
        }

    /** Open a launcher app by (partial) name. */
    fun openApp(name: String): String {
        val query = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(query, 0)
        val match = apps.firstOrNull {
            it.loadLabel(packageManager).toString()
                .equals(name, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.loadLabel(packageManager).toString()
                .contains(name, ignoreCase = true)
        } ?: return "No app matching \"$name\" found."
        val label = match.loadLabel(packageManager).toString()
        val intent = packageManager
            .getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "Could not open $label."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            startActivity(intent)
            "Opened $label."
        }.getOrElse { "Could not open $label." }
    }

    private fun gestureTap(px: Int, py: Int): Boolean {
        val path = Path().apply { moveTo(px.toFloat(), py.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findByText(text: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val exact = root.findAccessibilityNodeInfosByText(text)
            .firstOrNull { it.isVisibleToUser }
        if (exact != null) return exact
        // findAccessibilityNodeInfosByText is a substring match
        // on text only; descriptions need the walk.
        return walk(root) { node ->
            node.isVisibleToUser && !node.isPassword && (
                node.text?.toString()
                    ?.contains(text, ignoreCase = true) == true ||
                    node.contentDescription?.toString()
                        ?.contains(text, ignoreCase = true) == true
                )
        }
    }

    private fun findFocusedEditable(
        root: AccessibilityNodeInfo,
    ): AccessibilityNodeInfo? = walk(root) {
        it.isEditable && it.isFocused && it.isVisibleToUser
    }

    private fun findFirstEditable(
        root: AccessibilityNodeInfo,
    ): AccessibilityNodeInfo? = walk(root) {
        it.isEditable && it.isVisibleToUser && !it.isPassword
    }

    private fun findScrollable(
        root: AccessibilityNodeInfo,
    ): AccessibilityNodeInfo? = walk(root) {
        it.isScrollable && it.isVisibleToUser
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int = 0,
        match: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (depth > MAX_DEPTH) return null
        if (match(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walk(child, depth + 1, match)?.let { return it }
        }
        return null
    }

    private fun clean(value: String): String =
        value.replace(Regex("[\\p{Cc}\\p{Cf}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(200)

    companion object {
        @Volatile
        var instance: PhoneControlService? = null
            private set

        private const val MAX_LINES = 120
        private const val MAX_DEPTH = 40

        /** True when the user switched the service on in
         * system Settings (instance may lag a beat behind). */
        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val component = ComponentName(
                context,
                PhoneControlService::class.java,
            ).flattenToString()
            return enabled.split(':').any {
                it.equals(component, ignoreCase = true)
            }
        }
    }
}
