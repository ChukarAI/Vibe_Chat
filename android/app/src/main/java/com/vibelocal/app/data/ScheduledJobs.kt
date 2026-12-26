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
import com.vibelocal.app.core.nextFireMs
import com.vibelocal.app.core.parseToolCall
import com.vibelocal.app.core.toolPrompt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
                    modelPath = o.optString("model_path")
                        .takeIf { it.isNotBlank() },
                    enabled = o.optBoolean("enabled", true),
                    lastRunMs = o.optLong("last_run_ms"),
                    lastResult = o.optString("last_result"),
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
                    .put("model_path", j.modelPath ?: "")
                    .put("enabled", j.enabled)
                    .put("last_run_ms", j.lastRunMs)
                    .put("last_result", j.lastResult.take(2000)),
            )
        }
        prefs.scheduledJobs = arr.toString()
    }

    fun add(context: Context, prefs: AppPrefs, job: ScheduledJob) {
        save(prefs, list(prefs).filter { it.id != job.id } + job)
        arm(context, job)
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
        return runCatching {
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
    }

    fun rearmAll(context: Context) {
        val prefs = AppPrefs(context)
        if (!prefs.connectorCronEnabled) return
        list(prefs).forEach { arm(context, it) }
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
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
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
    private var run: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            run?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        val id = intent?.getStringExtra(ScheduledJobStore.EXTRA_JOB_ID)
        startForeground(NOTIF_ID, notification(getString(R.string.cron_running)))
        if (id == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        run = scope.launch {
            val result = runCatching { runJob(id) }
                .getOrElse { "Failed: ${it.message ?: "unknown error"}" }
            notifyResult(result)
            stopSelf()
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
        try {
            val modelPath = job.modelPath ?: prefs.lastLoadedModelPath
            val status = container.repository.status().getOrNull()
            if (status?.loadedModel == null) {
                if (modelPath.isNullOrBlank()) {
                    return finish(job, "No model to load: load one " +
                        "in Vibe Chat first, then the job can reuse it.")
                }
                log.appendLine("Loading model ${modelPath.substringAfterLast('/')}")
                val loaded = container.repository.loadModelWithDefaults(
                    modelPath, backend = null, ngl = 0, ctx = 4096,
                )
                if (loaded.isFailure) {
                    return finish(
                        job,
                        "Model load failed: " +
                            (loaded.exceptionOrNull()?.message ?: "unknown"),
                    )
                }
            }
            val tools = container.deviceTools.availableTools()
                .filter {
                    it != DeviceTool.CRON &&
                        (job.phoneScope || it != DeviceTool.PHONE)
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
                val result = container.deviceTools.execute(
                    call,
                    preauthorizedPhone = job.phoneScope,
                )
                log.appendLine("Result: ${result.take(500)}")
                payload.put(
                    JSONObject().put("role", "assistant")
                        .put("content", reply.trim()),
                )
                payload.put(
                    JSONObject().put("role", "user").put(
                        "content",
                        "[Tool result: ${call.tool}]\n$result\n\n" +
                            "Continue the job or finish with a " +
                            "short summary.",
                    ),
                )
            }
            return finish(job, log.toString().trim())
        } finally {
            if (job.daily) {
                ScheduledJobStore.arm(this, job)
            }
        }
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
