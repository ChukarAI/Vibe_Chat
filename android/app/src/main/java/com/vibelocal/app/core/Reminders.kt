package com.vibelocal.app.core

/**
 * Pure bookkeeping for the Reminders connector: the stored
 * `id|fireAtMs|title` lines, the pending cap and id choice.
 * Kept Android-free so android/tools/connector-logic-test can
 * check it standalone; alarm arming/cancelling lives in
 * DeviceTools.
 */

/** Sane ceiling on pending reminders: a model loop must not
 * fill the alarm table or the stored list without bound. */
const val MAX_PENDING_REMINDERS = 50

data class Reminder(val id: Int, val fireAtMs: Long, val title: String)

fun parseReminders(stored: String): List<Reminder> =
    stored.lines().filter { it.isNotBlank() }.mapNotNull { line ->
        val parts = line.split("|", limit = 3)
        if (parts.size < 3) return@mapNotNull null
        val id = parts[0].toIntOrNull() ?: return@mapNotNull null
        val at = parts[1].toLongOrNull() ?: return@mapNotNull null
        Reminder(id, at, parts[2])
    }

fun formatReminders(reminders: List<Reminder>): String =
    reminders.joinToString("\n") {
        "${it.id}|${it.fireAtMs}|${it.title}"
    }

/** Still in the future, soonest first. */
fun pendingReminders(
    reminders: List<Reminder>,
    nowMs: Long,
): List<Reminder> =
    reminders.filter { it.fireAtMs > nowMs }
        .sortedBy { it.fireAtMs }

/**
 * An id no pending reminder uses. The seed is the fire time,
 * so two reminders for the same minute would collide on the
 * alarm PendingIntent (same request code) and overwrite each
 * other; walk forward until free instead.
 */
fun nextReminderId(existing: Collection<Int>, seed: Long): Int {
    val taken = existing.toSet()
    var id = (seed % Int.MAX_VALUE).toInt()
    if (id <= 0) id = 1
    while (id in taken) {
        id = if (id == Int.MAX_VALUE - 1) 1 else id + 1
    }
    return id
}
