package com.vibelocal.app.core

import java.util.Calendar

/**
 * One scheduled agent job (in-app cron). The user approves the
 * exact job at creation; [phoneScope] is that pre-authorised
 * scope: phone-control actions may run without a fresh Allow
 * only inside this job, never passwords or payments.
 */
data class ScheduledJob(
    val id: String,
    val title: String,
    /** Prompt handed to the model when the job fires. */
    val prompt: String,
    /** Local time of day "HH:mm". */
    val time: String,
    /** true = every day, false = next occurrence only. */
    val daily: Boolean,
    val phoneScope: Boolean,
    /** Model file to load at fire time; null = last loaded. */
    val modelPath: String?,
    val enabled: Boolean = true,
    val lastRunMs: Long = 0,
    val lastResult: String = "",
)

/** Next fire time for "HH:mm" strictly after [nowMs], or null. */
fun nextFireMs(time: String, nowMs: Long): Long? {
    val parts = time.split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    if (cal.timeInMillis <= nowMs) {
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return cal.timeInMillis
}

fun validJobTime(time: String): Boolean =
    nextFireMs(time, 0L) != null
