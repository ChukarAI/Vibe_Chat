package com.vibelocal.app.core

import java.util.Calendar
import java.util.TimeZone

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
    /** Pre-approved smart-home control inside this job
     * (heating still needs its auto-off timer). */
    val smartHomeScope: Boolean = false,
    /** Model file to load at fire time; null = last loaded. */
    val modelPath: String?,
    val enabled: Boolean = true,
    val lastRunMs: Long = 0,
    val lastResult: String = "",
    /** Epoch ms the alarm was armed for; 0 = never armed.
     * Lets boot/timezone re-arm tell a missed job from a
     * future one instead of silently skipping to tomorrow. */
    val armedForMs: Long = 0,
)

/** Next fire time for "HH:mm" strictly after [nowMs], or null. */
fun nextFireMs(
    time: String,
    nowMs: Long,
    zone: TimeZone = TimeZone.getDefault(),
): Long? {
    val parts = time.split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    val cal = Calendar.getInstance(zone).apply {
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

enum class MissedJobAction { RUN_NOW, MARK_MISSED, NOT_MISSED }

/** A job whose armed time passed while the phone was off or
 * the process dead: run it late inside the grace window
 * (the 02:00 download job at 07:00 boot still matters),
 * otherwise record it missed instead of pretending. */
fun missedJobAction(
    armedForMs: Long,
    nowMs: Long,
    graceMs: Long = 6 * 60 * 60 * 1000L,
): MissedJobAction = when {
    armedForMs <= 0 || armedForMs > nowMs ->
        MissedJobAction.NOT_MISSED
    nowMs - armedForMs <= graceMs -> MissedJobAction.RUN_NOW
    else -> MissedJobAction.MARK_MISSED
}
