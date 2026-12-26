package com.vibelocal.app.core

import java.util.Calendar
import java.util.TimeZone

private var passed = 0
private var failed = 0
private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}
private fun epoch(zone: TimeZone, y:Int, mo:Int, d:Int, h:Int, mi:Int): Long =
    Calendar.getInstance(zone).apply {
        set(y, mo-1, d, h, mi, 0); set(Calendar.MILLISECOND,0)
    }.timeInMillis
private fun fields(zone: TimeZone, ms: Long): List<Int> {
    val c = Calendar.getInstance(zone).apply { timeInMillis = ms }
    return listOf(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

fun main() {
    val tehran = TimeZone.getTimeZone("Asia/Tehran")
    val ny = TimeZone.getTimeZone("America/New_York")
    // basic next fire
    val now = epoch(tehran, 2026,12,26,1,0)
    check("02:00 same day", fields(tehran, nextFireMs("02:00", now, tehran)!!) == listOf(26,2,0))
    check("01:00 exactly -> tomorrow", fields(tehran, nextFireMs("01:00", now, tehran)!!) == listOf(27,1,0))
    check("invalid 24:00", nextFireMs("24:00", now, tehran) == null)
    check("invalid junk", nextFireMs("2am", now, tehran) == null)
    check("invalid minute", nextFireMs("02:60", now, tehran) == null)
    // DST spring gap 2026-03-08 02:30 does not exist in NY
    val beforeGap = epoch(ny, 2026,3,8,0,30)
    val gapFire = nextFireMs("02:30", beforeGap, ny)!!
    check("DST gap fires after gap, not before", gapFire > beforeGap && fields(ny, gapFire)[1] >= 3)
    // DST fall overlap 2026-11-01 01:30 occurs twice
    val beforeOverlap = epoch(ny, 2026,11,1,0,30)
    val overlapFire = nextFireMs("01:30", beforeOverlap, ny)!!
    check("DST overlap fires 01:30", fields(ny, overlapFire) == listOf(1,1,30))
    // timezone change: same wall time, different epoch
    check("tz matters", nextFireMs("02:00", now, tehran) != nextFireMs("02:00", now, ny))
    // missed jobs
    check("not armed", missedJobAction(0, now) == MissedJobAction.NOT_MISSED)
    check("future", missedJobAction(now+1000, now) == MissedJobAction.NOT_MISSED)
    check("missed 1h -> run now", missedJobAction(now-3600_000, now) == MissedJobAction.RUN_NOW)
    check("missed 5h -> run now (02:00 job at 07:00)", missedJobAction(now-5*3600_000L, now) == MissedJobAction.RUN_NOW)
    check("missed 7h -> mark", missedJobAction(now-7*3600_000L, now) == MissedJobAction.MARK_MISSED)
    // sensitive labels
    check("Pay blocked", isSensitiveActionLabel("Pay"))
    check("Pay now blocked", isSensitiveActionLabel("Pay now"))
    check("Confirm purchase blocked", isSensitiveActionLabel("Confirm purchase"))
    check("پرداخت blocked", isSensitiveActionLabel("پرداخت"))
    check("Resume blocked? no", !isSensitiveActionLabel("Resume"))
    check("Download not blocked", !isSensitiveActionLabel("Download"))
    check("null not blocked", !isSensitiveActionLabel(null))
    check("Send irreversible", isIrreversibleActionLabel("Send"))
    check("Delete irreversible", isIrreversibleActionLabel("Delete"))
    check("حذف irreversible", isIrreversibleActionLabel("حذف"))
    check("Resume reversible", !isIrreversibleActionLabel("Resume"))
    check("Sender not irreversible", !isIrreversibleActionLabel("Sender"))
    // receipt idempotency key
    val k1 = receiptKey("a1","phone_tap",mapOf("element" to "e3"))
    check("same action same key", k1 == receiptKey("a1","phone_tap",mapOf("element" to "e3")))
    check("diff element diff key", k1 != receiptKey("a1","phone_tap",mapOf("element" to "e4")))
    check("diff tool diff key", k1 != receiptKey("a1","phone_type",mapOf("element" to "e3")))
    check("typed text not in key", "hunter2" !in receiptKey("a1","phone_type",mapOf("text" to "hunter2")))
    // allowlist exact only
    val allow = setOf("com.example.download", "download manager")
    check("pkg match", allowlistMatches(allow, "com.example.download", null))
    check("label match", allowlistMatches(allow, null, "Download Manager"))
    check("substring no match", !allowlistMatches(allow, "com.example.download.evil", null))
    check("empty allowlist no match", !allowlistMatches(emptySet(), "com.example.download", null))
    // boolean parsing
    check("true", parseJobBoolean("true", false))
    check("True", parseJobBoolean("True", false))
    check("1", parseJobBoolean("1", false))
    check("false", !parseJobBoolean("false", true))
    check("junk default", parseJobBoolean("maybe", true))
    println("phone-use-cron: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
