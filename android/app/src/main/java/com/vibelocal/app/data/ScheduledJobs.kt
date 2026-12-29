package com.vibelocal.app.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.ScheduledJob
import com.vibelocal.app.core.SdtNgramPolicy
import com.vibelocal.app.core.MissedJobAction
import com.vibelocal.app.core.missedJobAction
import com.vibelocal.app.core.nextFireMs
import com.vibelocal.app.core.parseToolCall
import com.vibelocal.app.core.toolPrompt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * In-app cron: scheduled agent jobs. A job fires an alarm, a
 * foreground service loads the model and runs the prompt with
 * the connector tools; phone-control actions run only inside
 * the scope the user approved at creation. Results land in
 * the job log and a notification. Honest Android limits:
 * exact alarms need the user's exact-alarm grant (otherwise
 * inexact, minutes late possible), and mobile-data/Wi-Fi
 * cannot be toggled silently on modern Android; the model
 * must do it through Phone control tapping Settings or the
 * quick-settings tile, and fails honestly without it.
 */
object ScheduledJobStore {
    fun list(prefs: AppPrefs): List<ScheduledJob> =
        runCatching {
            val arr = JSONArray(prefs.scheduledJobs)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ScheduledJob(
                    id = o.optString("id").ifBlank { return@mapNotNull null },
                    title = o.optString("title"),
                    prompt = o.optString("prompt"),
                    time = o.optString("time"),
                    daily = o.optBoolean("daily", true),
                    phoneScope = o.optBoolean("phone_scope"),
                    smartHomeScope = o.optBoolean("smart_home_scope"),
                    modelPath = o.optString("model_path")
                        .takeIf { it.isNotBlank() },
                    enabled = o.optBoolean("enabled", true),
                    lastRunMs = o.optLong("last_run_ms"),
                    lastResult = o.optString("last_result"),
                    armedForMs = o.optLong("armed_for_ms"),
                )
            }
        }.getOrDefault(emptyList())

    fun save(prefs: AppPrefs, jobs: List<ScheduledJob>) {
        val arr = JSONArray()
        jobs.forEach { j ->
            arr.put(
                JSONObject()
                    .put("id", j.id).put("title", j.title)
                    .put("prompt", j.prompt).put("time", j.time)
                    .put("daily", j.daily)
                    .put("phone_scope", j.phoneScope)
                    .put("smart_home_scope", j.smartHomeScope)
                    .put("model_path", j.modelPath ?: "")
                    .put("enabled", j.enabled)
                    .put("last_run_ms", j.lastRunMs)
                    .put("last_result", j.lastResult.take(2000))
                    .put("armed_for_ms", j.armedForMs),
            )
        }
        prefs.scheduledJobs = arr.toString()
    }

    fun add(
        context: Context,
        prefs: AppPrefs,
        job: ScheduledJob,
    ): Boolean {
        save(prefs, list(prefs).filter { it.id != job.id } + job)
        return arm(context, job)
    }

    fun remove(context: Context, prefs: AppPrefs, id: String) {
        save(prefs, list(prefs).filter { it.id != id })
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms?.cancel(pendingIntent(context, id))
    }

    fun newId(): String = UUID.randomUUID().toString()

    /** Arm the next occurrence. Exact when granted, else
     * inexact-and-allow-while-idle (may run minutes late). */
    fun arm(context: Context, job: ScheduledJob): Boolean {
        if (!job.enabled) return false
        val fireAt = nextFireMs(job.time, System.currentTimeMillis())
            ?: return false
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return false
        val pending = pendingIntent(context, job.id)
        val armed = runCatching {
            if (Build.VERSION.SDK_INT < 31 ||
                alarms.canScheduleExactAlarms()
            ) {
                alarms.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt, pending,
                )
            } else {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt, pending,
                )
            }
            true
        }.getOrDefault(false)
        if (armed) {
            val prefs = AppPrefs(context)
            save(
                prefs,
                list(prefs).map {
                    if (it.id == job.id) {
                        it.copy(armedForMs = fireAt)
                    } else {
                        it
                    }
                },
            )
        }
        return armed
    }

    /** Arm to fire almost immediately (missed-job catch-up). */
    fun armNow(context: Context, job: ScheduledJob): Boolean {
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return false
        val fireAt = System.currentTimeMillis() + 5_000
        return runCatching {
            if (Build.VERSION.SDK_INT < 31 ||
                alarms.canScheduleExactAlarms()
            ) {
                alarms.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt,
                    pendingIntent(context, job.id),
                )
            } else {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, fireAt,
                    pendingIntent(context, job.id),
                )
            }
            true
        }.getOrDefault(false)
    }

    fun rearmAll(context: Context) {
        val prefs = AppPrefs(context)
        if (!prefs.connectorCronEnabled) return
        val now = System.currentTimeMillis()
        list(prefs).filter { it.enabled }.forEach { job ->
            when (missedJobAction(job.armedForMs, now)) {
                MissedJobAction.RUN_NOW -> armNow(context, job)
                MissedJobAction.MARK_MISSED -> {
                    save(
                        prefs,
                        list(prefs).map {
                            if (it.id == job.id) {
                                it.copy(
                                    lastRunMs = now,
                                    lastResult = "Missed: phone " +
                                        "was off or the app " +
                                        "could not run it in " +
                                        "time.",
                                    enabled = it.enabled &&
                                        it.daily,
                                    armedForMs = 0,
                                )
                            } else {
                                it
                            }
                        },
                    )
                    if (job.daily) arm(context, job)
                }
                MissedJobAction.NOT_MISSED -> arm(context, job)
            }
        }
    }

    private fun pendingIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, ScheduledJobReceiver::class.java)
            .putExtra(EXTRA_JOB_ID, id)
        return PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    const val EXTRA_JOB_ID = "job_id"
}

class ScheduledJobReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_TIMEZONE_CHANGED ||
            intent.action == Intent.ACTION_TIME_CHANGED
        ) {
            ScheduledJobStore.rearmAll(context)
            return
        }
        val id = intent.getStringExtra(ScheduledJobStore.EXTRA_JOB_ID)
            ?: return
        val service = Intent(context, ScheduledJobService::class.java)
            .putExtra(ScheduledJobStore.EXTRA_JOB_ID, id)
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(service)
            } else {
                context.startService(service)
            }
        }
    }
}

/** Foreground service that runs one job: load model, agent
 * loop with tools, log + notify, re-arm daily jobs. Stop
 * action cancels the run. */
class ScheduledJobService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runMutex = Mutex()
    private val activeIds = mutableSetOf<String>()
    private var activeCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Cancel every queued/running job; each records
            // its own stopped result. Daily jobs re-arm.
            scope.coroutineContext[Job]?.children
                ?.forEach { it.cancel() }
            return START_NOT_STICKY
        }
        val id = intent?.getStringExtra(ScheduledJobStore.EXTRA_JOB_ID)
        startForeground(NOTIF_ID, notification(getString(R.string.cron_running)))
        if (id == null) {
            if (activeCount == 0) stopSelf()
            return START_NOT_STICKY
        }
        ComputerUseSession.setStatus(
            "Scheduled task queued: $id")
        synchronized(activeIds) {
            if (!activeIds.add(id)) {
                // Same job fired twice (alarm + catch-up):
                // one run only.
                return START_NOT_STICKY
            }
            activeCount++
        }
        scope.launch {
            try {
                // Jobs queue instead of overlapping: one
                // model, one phone screen.
                val result = runMutex.withLock {
                    try {
                        runJob(id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "Failed: ${e.message ?: "unknown error"}"
                    }
                }
                notifyResult(result)
            } catch (e: CancellationException) {
                notifyResult("Scheduled job stopped.")
            } finally {
                val last = synchronized(activeIds) {
                    activeIds.remove(id)
                    --activeCount == 0
                }
                if (last) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runJob(id: String): String {
        val container = (application as VibeLocalApp).container
        val prefs = container.prefs
        val job = ScheduledJobStore.list(prefs)
            .firstOrNull { it.id == id }
            ?: return "Job no longer exists."
        if (!prefs.connectorCronEnabled || !job.enabled) {
            return "Scheduled jobs are off; \"${job.title}\" did not run."
        }
        val log = StringBuilder()
        // Thermal/battery guard: never cook the phone or
        // drain a dying battery for a scheduled task.
        guardReason()?.let { reason ->
            return finish(job, "Deferred by guard: $reason. " +
                "It will run at its next scheduled time.")
        }
        val wakeLock = runCatching {
            getSystemService(android.os.PowerManager::class.java)
                ?.newWakeLock(
                    android.os.PowerManager.PARTIAL_WAKE_LOCK,
                    "vibe-chat:scheduled-job")
                ?.apply { acquire(30 * 60 * 1000L) }
        }.getOrNull()
        var loadedByJob = false
        try {
            val modelPath = job.modelPath ?: prefs.lastLoadedModelPath
            val status = container.repository.status().getOrNull()
            val loadedName = status?.loadedModel
                ?.substringAfterLast('/')
            val wantedName = modelPath?.substringAfterLast('/')
            if (loadedName == null ||
                (wantedName != null && loadedName != wantedName)
            ) {
                if (modelPath.isNullOrBlank()) {
                    return finish(job, "No model to load: load one " +
                        "in Vibe Chat first, then the job can reuse it.")
                }
                // Auto-load with retry: a transient load
                // failure at 2am must not kill the task.
                var loadedOk = false
                var lastError = "unknown"
                for (attempt in 1..3) {
                    log.appendLine("Loading model " +
                        "${modelPath.substringAfterLast('/')} " +
                        "(attempt $attempt)")
                    ComputerUseSession.setStatus(
                        "Loading model for \"${job.title}\"")
                    val loaded = container.repository
                        .loadModelWithDefaults(
                            modelPath, backend = null,
                            ngl = 0, ctx = 4096,
                            // Auto: only a code/edit job loads
                            // with n-gram; explicit on/off wins.
                            sdtNgramEnabled =
                                SdtNgramPolicy.desired(
                                    mode = prefs.sdtNgramMode,
                                    prompt = job.prompt,
                                ),
                        )
                    if (loaded.isSuccess) {
                        loadedOk = true
                        loadedByJob = true
                        break
                    }
                    lastError = loaded.exceptionOrNull()
                        ?.message ?: "unknown"
                    if (attempt < 3) delay(attempt * 10_000L)
                }
                if (!loadedOk) {
                    return finish(job,
                        "Model load failed after 3 attempts: " +
                            lastError)
                }
            }
            val tools = container.deviceTools.availableTools()
                .filter {
                    it != DeviceTool.CRON &&
                        (job.phoneScope || it != DeviceTool.PHONE) &&
                        (job.smartHomeScope ||
                            it != DeviceTool.SMART_HOME)
                }
            val toolNames = tools.flatMap { it.specs }
                .map { it.name }.toSet()
            val payload = JSONArray()
                .put(
                    JSONObject().put("role", "system").put(
                        "content",
                        "You are running a scheduled job the user " +
                            "approved: \"${job.title}\". Do the task, " +
                            "verify each step, never type passwords " +
                            "or confirm payments. Mobile data/Wi-Fi " +
                            "cannot be toggled silently on Android: " +
                            "use Phone control on Settings or quick " +
                            "settings, and report honestly if you " +
                            "cannot.\n\n" +
                            toolPrompt(tools.flatMap { it.specs }),
                    ),
                )
                .put(JSONObject().put("role", "user").put("content", job.prompt))
            var rounds = 0
            while (rounds < 16) {
                val guard = guardReason()
                if (guard != null) {
                    log.appendLine("Stopped by guard: $guard")
                    break
                }
                val reply = container.repository.chatJson(payload, true)
                    .getOrElse {
                        return finish(job, log.toString() +
                            "Generation failed: ${it.message}")
                    }
                val call = parseToolCall(reply, toolNames)
                if (call == null) {
                    log.appendLine(reply.take(1500))
                    break
                }
                rounds++
                log.appendLine("Tool: ${call.tool} ${call.arguments}")
                val visionModel = container.repository
                    .status().getOrNull()?.hasVision == true
                val result = container.deviceTools.execute(
                    call,
                    preauthorizedPhone = job.phoneScope,
                    preauthorizedSmartHome = job.smartHomeScope,
                    visionModel = visionModel,
                )
                val stepShot = container.deviceTools
                    .consumeStepScreenshot()
                    .takeIf { visionModel }
                log.appendLine("Result: ${result.take(500)}")
                payload.put(
                    JSONObject().put("role", "assistant")
                        .put("content", reply.trim()),
                )
                val shotFile = stepShot ?: if (
                    call.tool == "phone_screenshot"
                ) {
                    Regex("Screenshot saved: (\\S+)")
                        .find(result)?.groupValues?.get(1)
                        ?.let { java.io.File(it) }
                        ?.takeIf {
                            it.isFile && it.length() in 1..2_000_000
                        }
                } else {
                    null
                }
                if (shotFile != null) {
                    // Vision models actually see the shot;
                    // text models read the text part only.
                    val b64 = android.util.Base64.encodeToString(
                        shotFile.readBytes(),
                        android.util.Base64.NO_WRAP,
                    )
                    payload.put(
                        JSONObject().put("role", "user").put(
                            "content",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put(
                                            "text",
                                            "[Tool result: " +
                                                "phone_screenshot] " +
                                                "Screenshot attached. " +
                                                "Continue the job " +
                                                "or finish with a " +
                                                "short summary.",
                                        ),
                                )
                                .put(
                                    JSONObject()
                                        .put("type", "image_url")
                                        .put(
                                            "image_url",
                                            JSONObject().put(
                                                "url",
                                                "data:image/png;" +
                                                    "base64,$b64",
                                            ),
                                        ),
                                ),
                        ),
                    )
                } else {
                    payload.put(
                        JSONObject().put("role", "user").put(
                            "content",
                            "[Tool result: ${call.tool}]\n" +
                                "$result\n\nContinue the job " +
                                "or finish with a short summary.",
                        ),
                    )
                }
            }
            return finish(job, log.toString().trim())
        } catch (e: CancellationException) {
            finish(job, log.toString() +
                "Stopped by the user.")
            throw e
        } finally {
            // Wake/unload: a model this job loaded goes back
            // to sleep after, unless a chat is using it.
            if (loadedByJob) {
                runCatching {
                    container.repository.unloadModelIfIdle()
                }
                log.appendLine("Model unloaded after job.")
            }
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
            ComputerUseSession.setStatus("Idle")
            val current = ScheduledJobStore.list(
                AppPrefs(this),
            ).firstOrNull { it.id == job.id }
            if (current != null && current.daily &&
                current.enabled
            ) {
                ScheduledJobStore.arm(this, current)
            }
        }
    }

    /** Thermal/battery guard reason, or null to proceed.
     * Serious/critical OS thermal status, or battery under
     * 15% and not charging, defers the task. */
    private fun guardReason(): String? {
        val power = getSystemService(
            android.os.PowerManager::class.java)
        if (Build.VERSION.SDK_INT >= 29 && power != null &&
            power.currentThermalStatus >=
            android.os.PowerManager.THERMAL_STATUS_SEVERE
        ) {
            return "phone is too hot (thermal status " +
                "${power.currentThermalStatus})"
        }
        val battery = registerReceiver(null,
            android.content.IntentFilter(
                Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(
            android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(
            android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = battery?.getIntExtra(
            android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pct = if (level >= 0 && scale > 0) {
            level * 100 / scale
        } else {
            -1
        }
        if (pct in 0 until 15 && plugged == 0) {
            return "battery is $pct% and not charging"
        }
        return null
    }

    private fun finish(job: ScheduledJob, result: String): String {
        val prefs = AppPrefs(this)
        val jobs = ScheduledJobStore.list(prefs).map {
            if (it.id == job.id) {
                it.copy(
                    lastRunMs = System.currentTimeMillis(),
                    lastResult = result.take(2000),
                    enabled = it.enabled && it.daily,
                )
            } else {
                it
            }
        }
        ScheduledJobStore.save(prefs, jobs)
        return "\"${job.title}\": ${result.take(300)}"
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, getString(R.string.cron_title),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, ScheduledJobService::class.java)
                .setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_keyline_calendar)
            .setContentTitle(getString(R.string.cron_title))
            .setContentText(text)
            .addAction(0, getString(R.string.cron_stop), stop)
            .setOngoing(true)
            .build()
    }

    private fun notifyResult(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching {
            manager?.notify(
                NOTIF_ID + 1,
                NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_keyline_calendar)
                    .setContentTitle(getString(R.string.cron_title))
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    companion object {
        private const val CHANNEL = "scheduled_jobs"
        private const val NOTIF_ID = 4201
        const val ACTION_STOP = "com.vibelocal.app.CRON_STOP"
    }
}
