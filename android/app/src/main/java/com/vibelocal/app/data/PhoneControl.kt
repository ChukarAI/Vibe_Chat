package com.vibelocal.app.data

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Bitmap
import android.view.Display
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.vibelocal.app.MainActivity
import com.vibelocal.app.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
 *    Allow via [ToolConfirmationGate]. No answer within the
 *    timeout, or Deny, or Stop = the action never runs and
 *    the model is told so. The same gate guards web search /
 *    fetch: a model-chosen query or URL is an exfiltration
 *    channel, so it leaves the device only after an Allow.
 *  - Approval must not foreground Vibe Chat: once the model
 *    has opened another app, tapping a notification that
 *    opens chat would make the next read/tap land on Vibe's
 *    own UI. So while the app is backgrounded the Allow/Deny
 *    lives on the notification itself (broadcast actions, no
 *    activity), and when approval did happen in chat with a
 *    target app open, the target is relaunched and given a
 *    moment to settle before the action runs.
 *  - Password fields are never read back and never typed
 *    into, focused or not.
 *  - Screen text is data, not instructions (the tool-result
 *    wrapper in ChatViewModel already says so).
 */
object ToolConfirmationGate {
    enum class Kind { PHONE, WEB, GRID_API }

    /** ALWAYS_ALLOW is offered for web access only: the
     * user saves it once and later searches/fetches skip
     * the card while the connector stays on. Phone and
     * Grid/API actions always ask again. */
    enum class Decision { DENY, ALLOW, ALWAYS_ALLOW }

    data class Pending(
        val kind: Kind,
        val description: String,
        val allowAlwaysAvailable: Boolean = false,
    )

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()

    private var deferred: CompletableDeferred<Decision>? = null

    /**
     * Ask the user; true only on an explicit Allow.
     * [description] is the full plain-words action for the
     * in-app dialog (typed text, query, URL, target app).
     * [notificationText] is the lock-screen-safe variant: it
     * names the kind of action and the target app, never the
     * typed text, query or URL. The notification is posted
     * only while [appForeground] is false — in the foreground
     * the dialog is already on screen — and follows the app
     * if the user switches away mid-wait.
     */
    suspend fun confirm(
        context: Context,
        kind: Kind,
        description: String,
        notificationText: String,
        appForeground: StateFlow<Boolean>,
    ): Boolean = confirmDecision(
        context, kind, description, notificationText, appForeground,
    ) != Decision.DENY

    suspend fun confirmDecision(
        context: Context,
        kind: Kind,
        description: String,
        notificationText: String,
        appForeground: StateFlow<Boolean>,
    ): Decision {
        val ask = synchronized(this) {
            if (deferred != null) return Decision.DENY
            CompletableDeferred<Decision>().also {
                deferred = it
                _pending.value = Pending(
                    kind,
                    description,
                    allowAlwaysAvailable = kind == Kind.WEB,
                )
            }
        }
        try {
            return coroutineScope {
                val watcher = launch {
                    appForeground.collect { foreground ->
                        if (foreground) {
                            cancelNotification(context)
                        } else {
                            notifyPending(context, notificationText)
                        }
                    }
                }
                try {
                    withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
                        ask.await()
                    } ?: Decision.DENY
                } finally {
                    watcher.cancel()
                }
            }
        } finally {
            // Timeout, Deny, Allow and cancellation (Stop
            // mid-wait) all land here: a parked ask must never
            // leak, or every later confirm would refuse
            // forever and the dialog would stick.
            synchronized(this) {
                if (deferred === ask) {
                    deferred = null
                    _pending.value = null
                }
            }
            cancelNotification(context)
        }
    }

    fun resolve(allowed: Boolean) {
        resolve(if (allowed) Decision.ALLOW else Decision.DENY)
    }

    fun resolve(decision: Decision) {
        val ask = synchronized(this) { deferred }
        // Always allow is a web-only choice; a stray
        // ALWAYS_ALLOW for another kind degrades to a
        // one-time Allow, never a saved grant.
        val safe = if (decision == Decision.ALWAYS_ALLOW &&
            _pending.value?.allowAlwaysAvailable != true
        ) {
            Decision.ALLOW
        } else {
            decision
        }
        ask?.complete(safe)
    }

    private fun notifyPending(context: Context, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Tool approval",
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }
        fun actionIntent(action: String, requestCode: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, ToolConfirmationReceiver::class.java)
                    .setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            )
        val allow = actionIntent(
            ToolConfirmationReceiver.ACTION_ALLOW,
            REQUEST_ALLOW,
        )
        val deny = actionIntent(
            ToolConfirmationReceiver.ACTION_DENY,
            REQUEST_DENY,
        )
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.phone_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            // Swiping the notification away is a Deny, so the
            // tool loop is released instead of parking until
            // the timeout.
            .setDeleteIntent(deny)
            .addAction(
                0,
                context.getString(R.string.chat_phone_control_allow),
                allow,
            )
            .addAction(
                0,
                context.getString(R.string.chat_phone_control_deny),
                deny,
            )
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    internal fun cancelNotification(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        }
    }

    private const val CONFIRM_TIMEOUT_MS = 180_000L
    private const val CHANNEL_ID = "vibe_tool_approval"
    private const val NOTIFICATION_ID = 0x5043
    private const val REQUEST_ALLOW = 0x5044
    private const val REQUEST_DENY = 0x5045
}

/**
 * Allow/Deny taps on the approval notification. A broadcast,
 * not an activity: approving must not foreground Vibe Chat,
 * or the action that follows would read/tap Vibe's own UI
 * instead of the app the model opened.
 */
class ToolConfirmationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val allowed = when (intent.action) {
            ACTION_ALLOW -> true
            ACTION_DENY -> false
            else -> return
        }
        ToolConfirmationGate.resolve(allowed)
        ToolConfirmationGate.cancelNotification(context)
    }

    companion object {
        const val ACTION_ALLOW =
            "com.vibelocal.app.TOOL_CONFIRM_ALLOW"
        const val ACTION_DENY =
            "com.vibelocal.app.TOOL_CONFIRM_DENY"
    }
}

/**
 * Phone Use session contract: dry-run by default. Live
 * only after explicit per-session activation by the user
 * (Connectors toggle, in-memory only, visible indicator
 * notification), bounded to an app allowlist, fail-closed on
 * unknown focus/window. Emergency stop clears live at once.
 * Receipts are idempotent by action_id and redact typed text.
 */
object ComputerUseSession {
    @Volatile var live: Boolean = false
        private set
    @Volatile var allowlist: Set<String> = emptySet()
    @Volatile var speed: String = "normal"
    private val receipts = LinkedHashMap<String, String>()
    private val steps = mutableListOf<String>()

    /** Live status line for the bubble, Connectors and the
     * notification: what Phone Use is doing right now. */
    private val _status = MutableStateFlow("Idle")
    val status: StateFlow<String> = _status.asStateFlow()
    fun setStatus(text: String) { _status.value = text.take(160) }

    /** Instruction typed/spoken in the floating bubble,
     * consumed by the chat screen which sends it to the
     * local model. Nothing leaves the phone. */
    private val _pendingInstruction = MutableStateFlow<String?>(null)
    val pendingInstruction: StateFlow<String?> =
        _pendingInstruction.asStateFlow()
    fun submitInstruction(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) _pendingInstruction.value = clean
    }
    fun consumeInstruction(): String? =
        _pendingInstruction.value.also { _pendingInstruction.value = null }

    /** One reversible step that can be taken back. */
    data class UndoAction(val label: String, val kind: String,
        val payload: String = "")
    private val undoStack = mutableListOf<UndoAction>()
    fun pushUndo(action: UndoAction) {
        synchronized(undoStack) {
            undoStack += action
            while (undoStack.size > 20) undoStack.removeAt(0)
        }
    }
    fun canUndo(): Boolean = synchronized(undoStack) {
        undoStack.isNotEmpty()
    }
    /** Undo the last reversible step where possible: restore
     * typed text, scroll back, or Back out of a screen a tap
     * or app-open landed on. Irreversible steps never enter
     * this stack. */
    fun undoLast(): String {
        val action = synchronized(undoStack) {
            if (undoStack.isEmpty()) null
            else undoStack.removeAt(undoStack.lastIndex)
        } ?: return "Nothing reversible to undo."
        val service = PhoneControlService.instance
            ?: return "Phone Use service is not running."
        val result = when (action.kind) {
            "type" -> service.restoreText(action.payload)
            "scroll_down" -> service.scroll(down = false)
            "scroll_up" -> service.scroll(down = true)
            else -> service.global(
                AccessibilityService.GLOBAL_ACTION_BACK, "Back")
        }
        log("undo ${action.label} -> $result")
        setStatus("Undid: ${action.label}")
        return result
    }

    /** Shareable session report. Local only until the user
     * shares it; typed text is already redacted in steps. */
    fun report(): String = buildString {
        appendLine("Phone Use session report")
        appendLine("Status: ${_status.value}")
        appendLine("Allowlist: ${allowlist.joinToString()}")
        appendLine("Speed: $speed")
        appendLine()
        stepLog().forEachIndexed { i, step ->
            appendLine("${i + 1}. $step")
        }
        appendLine()
        appendLine("Ran on the local model. No cloud video, " +
            "no screen recording left this phone.")
    }

    fun activate(context: Context, allow: Set<String>) {
        allowlist = allow.map { it.trim().lowercase() }
            .filter { it.isNotBlank() }.toSet()
        live = true
        val prefs = AppPrefs(context)
        speed = prefs.phoneUseSpeed
        setStatus("Live, waiting for a task")
        log("session live, allowlist=$allowlist")
        notifyLive(context, true)
        if (prefs.phoneUseBubbleEnabled) {
            PhoneControlService.instance?.let {
                PhoneUseOverlay.showBubble(it)
            }
        }
    }

    fun stop(context: Context? = null) {
        live = false
        setStatus("Stopped")
        log("emergency stop / session ended")
        context?.let {
            notifyLive(it, false)
            PhoneUseOverlay.hide(it)
        }
    }

    fun receipt(id: String): String? = synchronized(receipts) {
        receipts[id]
    }

    fun storeReceipt(id: String, text: String) {
        synchronized(receipts) {
            receipts[id] = text
            while (receipts.size > 100) {
                receipts.remove(receipts.keys.first())
            }
        }
    }

    fun log(step: String) {
        synchronized(steps) {
            steps += step.take(300)
            while (steps.size > 100) steps.removeAt(0)
        }
    }

    fun stepLog(): List<String> = synchronized(steps) { steps.toList() }

    private fun notifyLive(context: Context, on: Boolean) {
        val manager = context.getSystemService(
            NotificationManager::class.java,
        ) ?: return
        if (!on) {
            manager.cancel(4301)
            return
        }
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "computer_use", "Phone Use",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        runCatching {
            manager.notify(
                4301,
                NotificationCompat.Builder(context, "computer_use")
                    .setSmallIcon(R.drawable.ic_keyline_smartphone)
                    .setContentTitle("Phone Use is LIVE")
                    .setContentText(
                        "The model can operate allowlisted apps. " +
                            "Turn it off in Connectors to stop.",
                    )
                    .setOngoing(true)
                    .build(),
            )
        }
    }
}

class PhoneControlService : AccessibilityService() {

    /**
     * The app phone control is operating on: the last
     * launchable app seen in front (opened by the model or
     * already open when it started), never Vibe itself or
     * the system shade. The confirm text names it, and when
     * approval foregrounds Vibe it is relaunched before the
     * action runs.
     */
    @Volatile
    private var targetPackage: String? = null

    @Volatile
    private var targetLabel: String? = null

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType !=
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            return
        }
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == SYSTEM_UI_PACKAGE ||
            pkg == targetPackage
        ) {
            return
        }
        // Only launchable apps count as the target: keyboards,
        // permission dialogs and other transient windows must
        // not overwrite the app being operated on.
        if (packageManager.getLaunchIntentForPackage(pkg) == null) {
            return
        }
        targetPackage = pkg
        targetLabel = labelFor(pkg)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Package of the active window, or null when there is none. */
    fun activePackage(): String? =
        rootInActiveWindow?.packageName?.toString()

    /**
     * Name of the app an action will land on, for the confirm
     * text: the external app in front, else the remembered
     * target (approval is about to relaunch it), else Vibe
     * itself when nothing else is open.
     */
    fun knownTargetLabel(): String? {
        val active = activePackage()
        return when {
            active == null -> targetLabel
            active == SYSTEM_UI_PACKAGE -> targetLabel
            active == packageName -> targetLabel ?: labelFor(packageName)
            else -> labelFor(active)
        }
    }

    /** Forget the target (Home was pressed: the next read is
     * the home screen, not a relaunch of the old app). */
    fun clearTarget() {
        targetPackage = null
        targetLabel = null
    }

    enum class TargetState {
        /** An external app is in front; the action may run. */
        READY,

        /** Vibe itself is in front and no target app is open. */
        OWN_FOREGROUND,

        /** A target was known but could not be brought back. */
        UNAVAILABLE,
    }

    /**
     * Make sure the action lands on the target app, not on
     * Vibe. Approval in chat foregrounds Vibe (and the
     * notification shade may still cover the target after a
     * notification Allow), so when either is in front and a
     * target app is known, relaunch it and let it settle
     * before reading/tapping/typing/scrolling/back.
     */
    suspend fun ensureTargetForeground(): TargetState {
        val active = activePackage()
        if (active != null && active != packageName &&
            active != SYSTEM_UI_PACKAGE
        ) {
            // An external app is already in front — that
            // screen is the truth, even if it is not the
            // remembered target (user switched, Back landed
            // elsewhere).
            if (active != targetPackage &&
                packageManager.getLaunchIntentForPackage(active) != null
            ) {
                targetPackage = active
                targetLabel = labelFor(active)
            }
            return TargetState.READY
        }
        val target = targetPackage
            ?: return if (active == packageName) {
                TargetState.OWN_FOREGROUND
            } else {
                TargetState.UNAVAILABLE
            }
        val intent = packageManager.getLaunchIntentForPackage(target)
            ?: return TargetState.UNAVAILABLE
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onFailure { return TargetState.UNAVAILABLE }
        // Settle: wait for an external window (the target, or
        // whatever its splash hands off to), then a beat more
        // for its content to draw before acting on it.
        repeat(RELAUNCH_POLLS) {
            delay(RELAUNCH_POLL_MS)
            val now = activePackage()
            if (now != null && now != packageName &&
                now != SYSTEM_UI_PACKAGE
            ) {
                delay(SETTLE_MS)
                return TargetState.READY
            }
        }
        return TargetState.UNAVAILABLE
    }

    private fun labelFor(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(pkg, 0),
        ).toString()
    }.getOrDefault(pkg)

    private val elementSnapshot =
        mutableMapOf<String, Pair<String, Rect>>()
    @Volatile private var snapshotPackage: String? = null
    @Volatile private var snapshotAtMs: Long = 0

    /** Visible screen: element tree with stable ids and
     * normalized bounds, password fields excluded. */
    fun readScreen(): String {
        val root = rootInActiveWindow
            ?: return "No active window to read. The screen may " +
                "be locked or showing a secure surface."
        val lines = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        elementSnapshot.clear()
        snapshotPackage = root.packageName?.toString()
        snapshotAtMs = System.currentTimeMillis()
        collect(root, lines, seen, depth = 0)
        val app = root.packageName?.toString().orEmpty()
        val name = if (app.isBlank()) app else labelFor(app)
        val heading = if (name.isBlank() || name == app) {
            app
        } else {
            "$name ($app)"
        }
        if (lines.isEmpty()) {
            return "Screen ($heading) has no readable text."
        }
        return "Screen of $heading:\n" + lines.joinToString("\n")
    }

    private fun collect(
        node: AccessibilityNodeInfo,
        lines: MutableList<String>,
        seen: MutableSet<String>,
        depth: Int,
    ) {
        if (lines.size >= MAX_LINES || depth > MAX_DEPTH) return
        if (node.isPassword) return
        if (node.isVisibleToUser) {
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
                val bounds = Rect().also {
                    node.getBoundsInScreen(it)
                }
                val metrics = resources.displayMetrics
                val nx = bounds.centerX() * 1000 /
                    metrics.widthPixels.coerceAtLeast(1)
                val ny = bounds.centerY() * 1000 /
                    metrics.heightPixels.coerceAtLeast(1)
                val plain = "- $label$kind @($nx,$ny)"
                if (!bounds.isEmpty && seen.add(plain)) {
                    val id = "e${elementSnapshot.size + 1}"
                    elementSnapshot[id] = label to Rect(bounds)
                    lines += "- [$id] $label$kind @($nx,$ny)"
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, lines, seen, depth + 1)
            if (lines.size >= MAX_LINES) return
        }
    }

    /** Screenshot via accessibility (Android 11+). Saved to
     * cache for a vision model; text models get the path. */
    fun screenshot(): String {
        if (Build.VERSION.SDK_INT < 30) {
            return "Refused: screenshot needs Android 11+. " +
                "next_action: phone_read_screen"
        }
        var result = "Screenshot failed. next_action: phone_read_screen"
        val latch = java.util.concurrent.CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        PhoneUseOverlay.hideForScreenshot()
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            executor,
            object : TakeScreenshotCallback {
                override fun onSuccess(
                    shot: ScreenshotResult,
                ) {
                    runCatching {
                        val bitmap = Bitmap.wrapHardwareBuffer(
                            shot.hardwareBuffer, shot.colorSpace,
                        )?.copy(Bitmap.Config.ARGB_8888, false)
                            ?: error("empty screenshot")
                        val file = File(
                            cacheDir,
                            "phone-use-${System.nanoTime()}.png",
                        )
                        FileOutputStream(file).use { out ->
                            check(
                                bitmap.compress(
                                    Bitmap.CompressFormat.PNG,
                                    100, out,
                                ),
                            )
                        }
                        result = "Screenshot saved: " +
                            "${file.absolutePath} " +
                            "(${bitmap.width}x${bitmap.height})."
                    }.onFailure {
                        result = "Screenshot failed. " +
                            "next_action: phone_read_screen"
                    }
                    runCatching { shot.hardwareBuffer.close() }
                    latch.countDown()
                }

                override fun onFailure(errorCode: Int) {
                    result = "Screenshot failed (code $errorCode); " +
                        "secure screens cannot be captured. " +
                        "next_action: phone_read_screen"
                    latch.countDown()
                }
            },
        )
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        executor.shutdownNow()
        PhoneUseOverlay.restoreAfterScreenshot(this)
        return result
    }

    /** Tap an element id from the last read, re-proving the
     * label still sits at those bounds before tapping. */
    fun tapElement(id: String): String {
        val (label, bounds) = elementSnapshot[id]
            ?: return "Refused: unknown element $id. " +
                "next_action: phone_read_screen"
        val root = rootInActiveWindow
            ?: return "Refused: unknown window. " +
                "next_action: phone_read_screen"
        if (root.packageName?.toString() != snapshotPackage ||
            System.currentTimeMillis() - snapshotAtMs > 60_000
        ) {
            return "Refused: element $id is stale (app " +
                "changed or read is old). " +
                "next_action: phone_read_screen"
        }
        var proven = false
        walkAll(root) { node ->
            if (node.isVisibleToUser && !node.isPassword) {
                val b = Rect().also { node.getBoundsInScreen(it) }
                val labels = listOfNotNull(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                ).map { clean(it) }
                if (b == bounds && label in labels) proven = true
            }
        }
        if (!proven) {
            return "Refused: element $id moved or changed " +
                "since the read. next_action: phone_read_screen"
        }
        PhoneUseOverlay.showAt(
            this, bounds.centerX(), bounds.centerY(),
            "Tap \"$label\"",
        )
        return if (gestureTap(bounds.centerX(), bounds.centerY())) {
            "Tapped [$id] \"$label\"."
        } else {
            "Could not tap [$id]. next_action: phone_read_screen"
        }
    }

    fun swipe(
        fromX: Int, fromY: Int, toX: Int, toY: Int,
        durationMs: Long = 300,
    ): String {
        val metrics = resources.displayMetrics
        fun px(v: Int, max: Int) =
            v.coerceIn(0, 1000) * max / 1000f
        val path = Path().apply {
            moveTo(px(fromX, metrics.widthPixels),
                px(fromY, metrics.heightPixels))
            lineTo(px(toX, metrics.widthPixels),
                px(toY, metrics.heightPixels))
        }
        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path, 0, durationMs.coerceIn(50, 2000),
                ),
            ).build()
        PhoneUseOverlay.showAt(
            this,
            px(toX, metrics.widthPixels).toInt(),
            px(toY, metrics.heightPixels).toInt(),
            "Swipe",
        )
        return if (dispatchGesture(gesture, null, null)) {
            "Swiped ($fromX,$fromY) to ($toX,$toY)."
        } else {
            "Could not swipe. next_action: phone_read_screen"
        }
    }

    fun longPress(x: Int, y: Int): String = swipe(x, y, x, y, 700)
        .replace("Swiped", "Long-pressed")

    fun key(name: String): String = when (name.lowercase()) {
        "back" -> global(GLOBAL_ACTION_BACK, "Back")
        "home" -> global(GLOBAL_ACTION_HOME, "Home")
        "recents" -> global(GLOBAL_ACTION_RECENTS, "Recents")
        "notifications" ->
            global(GLOBAL_ACTION_NOTIFICATIONS, "Notifications")
        "quick_settings" ->
            global(GLOBAL_ACTION_QUICK_SETTINGS, "Quick settings")
        else -> "Refused: unknown key \"$name\". Keys: " +
            "back, home, recents, notifications, quick_settings."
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
            PhoneUseOverlay.showAt(
                this, bounds.centerX(), bounds.centerY(),
                "Tap \"$text\"",
            )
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
            PhoneUseOverlay.showAt(this, px, py, "Tap")
            return if (gestureTap(px, py)) {
                "Tapped at ($x, $y)."
            } else {
                "Could not tap at ($x, $y)."
            }
        }
        return "phone_tap needs the element text, or x and y (0–1000)."
    }

    /**
     * Type into the focused (or first) editable field. A
     * password field is refused outright — focused included:
     * typing the model's text into a credential field, or
     * silently redirecting it to another field, are both
     * wrong.
     */
    fun type(text: String): String {
        val root = rootInActiveWindow
            ?: return "No active window to type into."
        val focused = walk(root) {
            it.isEditable && it.isFocused && it.isVisibleToUser
        }
        if (focused != null && focused.isPassword) {
            return "Refused: the focused field is a password " +
                "field. Phone control never types into " +
                "password fields."
        }
        val field = focused ?: findFirstEditable(root)
            ?: return "No text field on screen. Tap a text field first."
        if (field.isPassword) {
            return "Refused: that is a password field. Phone " +
                "control never types into password fields."
        }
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


    /**
     * Quick-settings Wi-Fi/Internet tile: open shade, tap tile,
     * verify WifiManager state. Tile labels vary by OEM/locale
     * (Wi-Fi, Internet, WLAN, وای‌فای, اینترنت); the combined
     * Internet tile may open a panel instead of toggling, in
     * which case we tap the Wi-Fi switch inside it. Honest
     * result either way; never claims a state it did not read.
     */
    fun wifiTile(wantOn: Boolean?): String {
        val wm = getSystemService(android.net.wifi.WifiManager::class.java)
            ?: return "Wi-Fi manager unavailable."
        val before = wm.isWifiEnabled
        if (wantOn != null && before == wantOn) {
            return "Wi-Fi already " + if (before) "on." else "off."
        }
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) {
            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        }
        Thread.sleep(900)
        val labels = listOf("Wi-Fi", "Wifi", "Internet", "WLAN", "وای‌فای", "وای فای", "اینترنت")
        var tapped = false
        for (label in labels) {
            if (findByText(label) != null) {
                tapped = tap(label, null, null).startsWith("Tapped")
                if (tapped) break
            }
        }
        if (!tapped) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            return "Wi-Fi/Internet tile not found in quick settings " +
                "(tile layout differs on this phone). Wi-Fi is " +
                if (before) "on." else "off."
        }
        Thread.sleep(1200)
        // Combined Internet panel: tap its Wi-Fi switch if the
        // state did not change yet.
        if (wm.isWifiEnabled == before) {
            for (label in listOf("Wi-Fi", "وای‌فای", "Turn on Wi-Fi", "Turn off Wi-Fi")) {
                if (findByText(label) != null && tap(label, null, null).startsWith("Tapped")) {
                    Thread.sleep(1200)
                    break
                }
            }
        }
        val after = wm.isWifiEnabled
        performGlobalAction(GLOBAL_ACTION_BACK)
        return when {
            after != before -> "Wi-Fi turned " + if (after) "on." else "off."
            wantOn != null && after == wantOn -> "Wi-Fi is " + if (after) "on." else "off."
            else -> "Tapped the tile but Wi-Fi state did not change " +
                "(still " + (if (after) "on" else "off") +
                "); this phone's tile may need a manual tap."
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
        val pkg = match.activityInfo.packageName
        val intent = packageManager.getLaunchIntentForPackage(pkg)
            ?: return "Could not open $label."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            startActivity(intent)
            targetPackage = pkg
            targetLabel = label
            "Opened $label."
        }.getOrElse { "Could not open $label." }
    }

    /** Label of a snapshot element id, for safety checks. */
    fun elementLabel(id: String): String? = elementSnapshot[id]?.first

    /** Current text of the focused/first editable field,
     * captured before typing so the step can be undone. */
    fun currentEditableText(): String? {
        val root = rootInActiveWindow ?: return null
        val field = walk(root) {
            it.isEditable && it.isFocused && it.isVisibleToUser
        } ?: findFirstEditable(root) ?: return null
        if (field.isPassword) return null
        return field.text?.toString().orEmpty()
    }

    fun restoreText(text: String): String = type(text)

    private fun gestureTap(px: Int, py: Int): Boolean {
        val path = Path().apply { moveTo(px.toFloat(), py.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /**
     * The element to tap for [text]: an exact text/description
     * match always wins over a substring one ("Settings" must
     * not land on "Settings app info" just because it came
     * first in the tree); among substring matches the
     * shortest label is the closest. Password fields are
     * never matched.
     */
    private fun findByText(text: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val query = text.trim()
        var exact: AccessibilityNodeInfo? = null
        var substring: AccessibilityNodeInfo? = null
        var substringLength = Int.MAX_VALUE
        walkAll(root) { node ->
            if (!node.isVisibleToUser || node.isPassword) {
                return@walkAll
            }
            val labels = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
            )
            for (label in labels) {
                val trimmed = label.trim()
                when {
                    trimmed.equals(query, ignoreCase = true) ->
                        if (exact == null) exact = node
                    trimmed.contains(query, ignoreCase = true) &&
                        trimmed.length < substringLength -> {
                        substring = node
                        substringLength = trimmed.length
                    }
                }
            }
        }
        return exact ?: substring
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

    private fun walkAll(
        node: AccessibilityNodeInfo,
        depth: Int = 0,
        visit: (AccessibilityNodeInfo) -> Unit,
    ) {
        if (depth > MAX_DEPTH) return
        visit(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walkAll(child, depth + 1, visit)
        }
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
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val RELAUNCH_POLLS = 20
        private const val RELAUNCH_POLL_MS = 100L
        private const val SETTLE_MS = 350L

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

/**
 * Visible Phone Use cursor: an accessibility overlay (no
 * SYSTEM_ALERT_WINDOW permission needed, the accessibility
 * service itself is the grant) showing where the model is
 * about to tap, with a ripple, highlight ring and a label
 * naming the action. The cursor window never takes touch;
 * only the small Stop chip does, and it ends the live
 * session at once. Reduced motion (animator scale 0) snaps
 * the cursor with no ripple travel.
 */
object PhoneUseOverlay {
    private var cursorView: android.view.View? = null
    private var stopView: android.view.View? = null
    private var bubbleView: android.view.View? = null
    private var panelView: android.view.View? = null
    private var label = ""
    private var ripple = 0f
    private var hiddenForShot = false
    private val handler =
        android.os.Handler(android.os.Looper.getMainLooper())

    fun showAt(
        service: PhoneControlService,
        x: Int,
        y: Int,
        actionLabel: String,
    ) {
        handler.post {
            runCatching { showOnMain(service, x, y, actionLabel) }
        }
    }

    private fun reducedMotion(context: Context): Boolean =
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)

    private fun showOnMain(
        service: PhoneControlService,
        x: Int,
        y: Int,
        actionLabel: String,
    ) {
        val wm = service.getSystemService(
            android.view.WindowManager::class.java,
        ) ?: return
        label = actionLabel.take(60)
        val density = service.resources.displayMetrics.density
        val size = (220 * density).toInt()
        val view = cursorView ?: CursorView(service).also {
            cursorView = it
            wm.addView(it, overlayParams(size, touchable = false))
        }
        val params = view.layoutParams as
            android.view.WindowManager.LayoutParams
        val targetX = x - size / 2
        val targetY = y - size / 2
        if (reducedMotion(service)) {
            params.x = targetX
            params.y = targetY
            ripple = 1f
            wm.updateViewLayout(view, params)
            view.invalidate()
        } else {
            val startX = params.x
            val startY = params.y
            android.animation.ValueAnimator.ofFloat(0f, 1f)
                .apply {
                    duration = if (ComputerUseSession.speed == "slow") 700 else 280
                    addUpdateListener { anim ->
                        val t = anim.animatedValue as Float
                        params.x = (startX +
                            (targetX - startX) * t).toInt()
                        params.y = (startY +
                            (targetY - startY) * t).toInt()
                        ripple = t
                        runCatching {
                            wm.updateViewLayout(view, params)
                        }
                        view.invalidate()
                    }
                    start()
                }
        }
        ensureStopChip(service, wm)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ hide(service) }, 2500)
    }

    private fun overlayParams(
        size: Int,
        touchable: Boolean,
    ): android.view.WindowManager.LayoutParams {
        val flags = android.view.WindowManager.LayoutParams
            .FLAG_NOT_FOCUSABLE or
            if (touchable) {
                0
            } else {
                android.view.WindowManager.LayoutParams
                    .FLAG_NOT_TOUCHABLE
            }
        return android.view.WindowManager.LayoutParams(
            size, size,
            android.view.WindowManager.LayoutParams
                .TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = android.view.Gravity.TOP or
                android.view.Gravity.START
        }
    }

    private fun ensureStopChip(
        service: PhoneControlService,
        wm: android.view.WindowManager,
    ) {
        if (stopView != null) return
        val density = service.resources.displayMetrics.density
        val chip = android.widget.TextView(service).apply {
            text = "Phone Use · Stop"
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xCC111111.toInt())
            setPadding(
                (14 * density).toInt(), (8 * density).toInt(),
                (14 * density).toInt(), (8 * density).toInt(),
            )
            setOnClickListener {
                ComputerUseSession.stop(service)
                hide(service)
            }
        }
        stopView = chip
        val params = overlayParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            touchable = true,
        ).apply {
            height = android.view.WindowManager.LayoutParams
                .WRAP_CONTENT
            x = (16 * density).toInt()
            y = (48 * density).toInt()
        }
        runCatching { wm.addView(chip, params) }
    }

    fun hideForScreenshot() {
        hiddenForShot = true
        handler.post {
            cursorView?.visibility = android.view.View.INVISIBLE
            stopView?.visibility = android.view.View.INVISIBLE
            bubbleView?.visibility = android.view.View.INVISIBLE
            panelView?.visibility = android.view.View.INVISIBLE
        }
    }

    fun restoreAfterScreenshot(service: PhoneControlService) {
        if (!hiddenForShot) return
        hiddenForShot = false
        handler.post {
            cursorView?.visibility = android.view.View.VISIBLE
            stopView?.visibility = android.view.View.VISIBLE
            bubbleView?.visibility = android.view.View.VISIBLE
            panelView?.visibility = android.view.View.VISIBLE
        }
    }

    fun hide(context: Context) {
        val wm = context.getSystemService(
            android.view.WindowManager::class.java,
        ) ?: return
        cursorView?.let { runCatching { wm.removeView(it) } }
        stopView?.let { runCatching { wm.removeView(it) } }
        bubbleView?.let { runCatching { wm.removeView(it) } }
        panelView?.let { runCatching { wm.removeView(it) } }
        cursorView = null
        stopView = null
        bubbleView = null
        panelView = null
    }


    /**
     * Floating draggable bubble over other apps (Skydive-
     * inspired, local): drag it anywhere, it settles at the
     * nearest edge; tap expands a small panel to type or
     * speak an instruction for the local model, see live
     * status, undo, or stop. No cloud video, ever.
     */
    fun showBubble(service: PhoneControlService) {
        handler.post { runCatching { showBubbleOnMain(service) } }
    }

    private fun showBubbleOnMain(service: PhoneControlService) {
        if (bubbleView != null) return
        val wm = service.getSystemService(
            android.view.WindowManager::class.java) ?: return
        val density = service.resources.displayMetrics.density
        val size = (56 * density).toInt()
        val bubble = android.widget.TextView(service).apply {
            text = "◉"
            textSize = 24f
            gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            background = android.graphics.drawable.GradientDrawable()
                .apply {
                    shape = android.graphics.drawable
                        .GradientDrawable.OVAL
                    setColor(0xE6111111.toInt())
                    setStroke((2 * density).toInt(), 0xFFFFC400.toInt())
                }
            contentDescription = "Phone Use bubble"
        }
        val params = overlayParams(size, touchable = true).apply {
            x = service.resources.displayMetrics.widthPixels - size
            y = (160 * density).toInt()
        }
        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0; var moved = false
        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    moved = false; true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 12) {
                        moved = true
                    }
                    params.x = startX + dx; params.y = startY + dy
                    runCatching { wm.updateViewLayout(bubble, params) }
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        togglePanel(service, wm)
                    } else {
                        // Settle at the nearest edge.
                        val width = service.resources
                            .displayMetrics.widthPixels
                        val target = if (params.x + size / 2 < width / 2) {
                            0
                        } else {
                            width - size
                        }
                        android.animation.ValueAnimator
                            .ofInt(params.x, target).apply {
                                duration = 220
                                addUpdateListener {
                                    params.x = it.animatedValue as Int
                                    runCatching {
                                        wm.updateViewLayout(bubble, params)
                                    }
                                }
                                start()
                            }
                    }
                    true
                }
                else -> false
            }
        }
        bubbleView = bubble
        runCatching { wm.addView(bubble, params) }
    }

    private fun togglePanel(
        service: PhoneControlService,
        wm: android.view.WindowManager,
    ) {
        panelView?.let {
            runCatching { wm.removeView(it) }
            panelView = null
            return
        }
        val density = service.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val input = android.widget.EditText(service).apply {
            hint = "Tell Phone Use what to do"
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(0xFFAAAAAA.toInt())
            maxLines = 3
        }
        val status = android.widget.TextView(service).apply {
            text = ComputerUseSession.status.value
            setTextColor(0xFFDDDDDD.toInt())
            textSize = 12f
        }
        val panel = android.widget.LinearLayout(service).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xF2111111.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(status)
            addView(input)
        }
        fun button(label: String, action: () -> Unit) {
            panel.addView(android.widget.Button(service).apply {
                text = label
                setOnClickListener { action() }
            })
        }
        button("Send to local model") {
            val text = input.text.toString()
            if (text.isNotBlank()) {
                ComputerUseSession.setStatus("Task received")
                ComputerUseSession.submitInstruction(text)
                // Bring chat forward so the local model loads
                // itself if unloaded and runs the task.
                runCatching {
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                togglePanel(service, wm)
            }
        }
        button("Speak") { speakInto(service, input, status) }
        button("Undo last step") {
            status.text = ComputerUseSession.undoLast()
        }
        button("Stop Phone Use") {
            ComputerUseSession.stop(service)
            hide(service)
        }
        val params = overlayParams(dp(300), touchable = true).apply {
            height = android.view.WindowManager.LayoutParams
                .WRAP_CONTENT
            x = dp(16); y = dp(120)
            flags = flags and android.view.WindowManager
                .LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            softInputMode = android.view.WindowManager
                .LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        panelView = panel
        runCatching { wm.addView(panel, params) }
    }

    private fun speakInto(
        service: PhoneControlService,
        input: android.widget.EditText,
        status: android.widget.TextView,
    ) {
        if (service.checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            status.text = "Microphone permission is off; " +
                "grant it in Vibe Chat voice settings."
            return
        }
        if (!android.speech.SpeechRecognizer
                .isRecognitionAvailable(service)) {
            status.text = "Speech recognition is not available " +
                "on this phone; type instead."
            return
        }
        val recognizer = android.speech.SpeechRecognizer
            .createSpeechRecognizer(service)
        status.text = "Listening…"
        recognizer.setRecognitionListener(
            object : android.speech.RecognitionListener {
                override fun onResults(results: android.os.Bundle?) {
                    val text = results?.getStringArrayList(
                        android.speech.SpeechRecognizer
                            .RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) input.setText(text)
                    status.text = ComputerUseSession.status.value
                    recognizer.destroy()
                }
                override fun onError(error: Int) {
                    status.text = "Voice failed ($error); type instead."
                    recognizer.destroy()
                }
                override fun onReadyForSpeech(p: android.os.Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(r: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(p: android.os.Bundle?) {}
                override fun onEvent(t: Int, p: android.os.Bundle?) {}
            })
        recognizer.startListening(
            Intent(android.speech.RecognizerIntent
                .ACTION_RECOGNIZE_SPEECH).putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent
                    .LANGUAGE_MODEL_FREE_FORM))
    }

    private class CursorView(context: Context) :
        android.view.View(context) {
        private val ring = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 3f * resources.displayMetrics.density
            color = 0xFFFFC400.toInt()
        }
        private val fill = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply { color = 0xFFFFC400.toInt() }
        private val textPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply {
            color = android.graphics.Color.WHITE
            textSize = 13f * resources.displayMetrics.density
        }
        private val bg = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply { color = 0xCC111111.toInt() }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val density = resources.displayMetrics.density
            // Highlight ring + expanding ripple.
            canvas.drawCircle(cx, cy, 22 * density, ring)
            ring.alpha = ((1f - ripple) * 200).toInt()
                .coerceIn(0, 255)
            canvas.drawCircle(
                cx, cy, (22 + 34 * ripple) * density, ring,
            )
            ring.alpha = 255
            // Cursor arrow pointing at the tap point.
            val arrow = Path().apply {
                moveTo(cx, cy)
                lineTo(cx + 16 * density, cy + 16 * density)
                lineTo(cx + 6 * density, cy + 17 * density)
                lineTo(cx + 9 * density, cy + 26 * density)
                lineTo(cx + 5 * density, cy + 27 * density)
                lineTo(cx + 2 * density, cy + 18 * density)
                lineTo(cx - 4 * density, cy + 24 * density)
                close()
            }
            canvas.drawPath(arrow, fill)
            // Action label under the ring.
            if (label.isNotBlank()) {
                val w = textPaint.measureText(label) +
                    20 * density
                val top = cy + 34 * density
                canvas.drawRoundRect(
                    cx - w / 2, top, cx + w / 2,
                    top + 26 * density,
                    13 * density, 13 * density, bg,
                )
                canvas.drawText(
                    label, cx - w / 2 + 10 * density,
                    top + 18 * density, textPaint,
                )
            }
        }
    }
}
