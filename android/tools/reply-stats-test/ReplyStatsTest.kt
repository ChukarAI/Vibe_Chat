import com.vibelocal.app.core.aggregateDecodeTokensPerSec
import com.vibelocal.app.core.decodeTokensPerSec
import com.vibelocal.app.core.isSustainedDecode
import kotlin.math.abs

/**
 * Standalone JVM checks for core/ReplyStats.kt. Run with
 * `run-check.sh` — it copies the real file from the repo,
 * compiles both files with kotlinc, and runs this main.
 */
private var passed = 0
private var failed = 0

private fun check(name: String, actual: Double?, expected: Double?) {
    val ok = when {
        actual == null || expected == null -> actual == expected
        else -> abs(actual - expected) < 1e-9
    }
    if (ok) {
        passed++
    } else {
        failed++
        println("FAIL $name\n  expected: $expected\n  actual:   $actual")
    }
}

fun main() {
    // One round is its own rate.
    check("single round", aggregateDecodeTokensPerSec(listOf(7.0 to 70L)), 7.0)
    // Equal rates combine to that rate at any token split.
    check(
        "equal rates",
        aggregateDecodeTokensPerSec(listOf(5.0 to 10L, 5.0 to 90L)),
        5.0,
    )
    // The audit case: 10 tok at 10 tok/s (1 s) + 10 tok at
    // 1 tok/s (10 s) = 20 tok / 11 s, not the arithmetic 5.5.
    check(
        "harmonic not arithmetic",
        aggregateDecodeTokensPerSec(listOf(10.0 to 10L, 1.0 to 10L)),
        20.0 / 11.0,
    )
    // A short fast tool round cannot outweigh the long answer:
    // 20 tok at 20 tok/s (1 s) + 140 tok at 7 tok/s (20 s).
    check(
        "short fast round",
        aggregateDecodeTokensPerSec(listOf(20.0 to 20L, 7.0 to 140L)),
        160.0 / 21.0,
    )
    // Unusable parts are dropped, never averaged in as zero.
    check(
        "drops unusable",
        aggregateDecodeTokensPerSec(
            listOf(0.0 to 50L, 7.0 to 0L, Double.NaN to 10L, 7.0 to 70L),
        ),
        7.0,
    )
    check("empty", aggregateDecodeTokensPerSec(emptyList()), null)
    check(
        "all unusable",
        aggregateDecodeTokensPerSec(listOf(0.0 to 0L)),
        null,
    )

    // Recorded basis reproduces the rate: 116 tok / 17.8 s.
    check("basis rate", decodeTokensPerSec(116L, 17.8), 116.0 / 17.8)
    check("basis missing tokens", decodeTokensPerSec(null, 17.8), null)
    check("basis zero secs", decodeTokensPerSec(116L, 0.0), null)
    // Burst vs sustained window label at 30 s.
    check("burst window", if (isSustainedDecode(17.8)) 1.0 else 0.0, 0.0)
    check("sustained window", if (isSustainedDecode(40.6)) 1.0 else 0.0, 1.0)
    check("unknown window", if (isSustainedDecode(null)) 1.0 else 0.0, 0.0)

    println("reply-stats-check: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
