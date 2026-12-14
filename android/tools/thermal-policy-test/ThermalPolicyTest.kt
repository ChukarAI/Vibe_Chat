package com.vibelocal.app.core

// Standalone check for core/ThermalPolicy.kt: heat only raises
// the fire warning and never unloads/blocks; no sensor is
// never heat (user screenshots, 2026-12-14: "inference paused
// (no_sensor). Model unloaded; chat is blocked").

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL: $name")
    }
}

fun main() {
    // PowerManager values: NONE 0, LIGHT 1, MODERATE 2,
    // SEVERE 3, CRITICAL 4, EMERGENCY 5, SHUTDOWN 6.
    for (status in 0..6) {
        check(
            "no sensor is never hot (status $status)",
            !ThermalPolicy.isHot(status, null),
        )
    }
    check("cool reading: not hot", !ThermalPolicy.isHot(0, 35.0))
    check("41.9C: not hot yet", !ThermalPolicy.isHot(0, 41.9))
    check("42C: hot", ThermalPolicy.isHot(0, 42.0))
    check("60C: hot (warning only)", ThermalPolicy.isHot(0, 60.0))
    check(
        "OS moderate with a reading: hot",
        ThermalPolicy.isHot(2, 35.0),
    )
    check(
        "OS light with a cool reading: not hot",
        !ThermalPolicy.isHot(1, 35.0),
    )

    println("thermal-policy: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
