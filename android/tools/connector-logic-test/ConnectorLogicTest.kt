package com.vibelocal.app.core

import java.io.File
import java.nio.file.Files

// Standalone check for core/FileScan.kt + core/Reminders.kt:
// the Files connector's confined, bounded scan and the
// Reminders connector's stored-list bookkeeping.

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
    val base = Files.createTempDirectory("connector-logic-test")
        .toFile()
    try {
        val download = File(base, "Download").apply { mkdirs() }
        val documents = File(base, "Documents").apply { mkdirs() }
        val dcim = File(base, "DCIM").apply { mkdirs() }
        File(download, "invoice.txt").writeText("a")
        File(documents, "notes.md").writeText("b")
        File(dcim, "photo.jpg").writeText("c")
        val nested = File(download, "a/b").apply { mkdirs() }
        File(nested, "deep.txt").writeText("d")
        val tooDeep = File(download, "a/b/c").apply { mkdirs() }
        File(tooDeep, "toodeep.txt").writeText("e")

        val roots = listOf(download, documents)
        fun scan(
            query: String = "",
            maxScanned: Int = 5000,
            maxFound: Int = 500,
            deadlineMs: Long = Long.MAX_VALUE,
        ) = scanFiles(
            roots, query, maxScanned, maxFound, 2, deadlineMs,
        )

        val all = scan()
        val names = all.files.map { it.name }.toSet()
        check("download file found", "invoice.txt" in names)
        check("documents file found", "notes.md" in names)
        check("dcim never scanned", "photo.jpg" !in names)
        check("depth 2 file found", "deep.txt" in names)
        check("depth 3 file not reached", "toodeep.txt" !in names)
        check("full scan not truncated", !all.truncated)
        check(
            "query filters by name",
            scan("invoice").files.map { it.name } ==
                listOf("invoice.txt"),
        )

        // Budgets stop the walk and say so.
        val capped = scan(maxScanned = 2)
        check("scan cap honoured", capped.scanned <= 2)
        check("scan cap marks truncated", capped.truncated)
        val foundCapped = scan(maxFound = 1)
        check("found cap honoured", foundCapped.files.size == 1)
        check("found cap marks truncated", foundCapped.truncated)
        val timedOut = scanFiles(
            roots, "", 5000, 500, 2,
            deadlineMs = 1000,
            nowMs = { 2000 },
        )
        check("deadline stops scan", timedOut.files.isEmpty())
        check("deadline marks truncated", timedOut.truncated)

        // Symlinks out of the roots are neither listed nor
        // descended into; links staying inside still work.
        val outside = File(base, "outside").apply { mkdirs() }
        File(outside, "secret.txt").writeText("s")
        val linked = runCatching {
            Files.createSymbolicLink(
                File(download, "escape").toPath(),
                outside.toPath(),
            )
            Files.createSymbolicLink(
                File(download, "escape.txt").toPath(),
                File(outside, "secret.txt").toPath(),
            )
            Files.createSymbolicLink(
                File(documents, "inside-link.txt").toPath(),
                File(documents, "notes.md").toPath(),
            )
            true
        }.getOrDefault(false)
        if (linked) {
            val afterLinks = scan()
            val linkedNames = afterLinks.files.map { it.name }
            check(
                "symlinked dir outside not descended",
                "secret.txt" !in linkedNames,
            )
            check(
                "symlinked file outside not listed",
                "escape.txt" !in linkedNames,
            )
            check(
                "symlink inside root listed",
                "inside-link.txt" in linkedNames,
            )
            val canonical = canonicalRoots(roots)
            check(
                "read check refuses escape",
                !isUnderRoots(
                    File(download, "escape/secret.txt"),
                    canonical,
                ),
            )
            check(
                "read check refuses dot-dot",
                !isUnderRoots(
                    File(download, "../DCIM/photo.jpg"),
                    canonical,
                ),
            )
            check(
                "read check allows inside",
                isUnderRoots(
                    File(download, "invoice.txt"),
                    canonical,
                ),
            )
        } else {
            println("symlink checks skipped: cannot create links")
        }

        // Reminders bookkeeping.
        val stored = "1|2000|Call Sara\n2|1000|Old\nbad line\n" +
            "3|3000|Title | with pipe"
        val parsed = parseReminders(stored)
        check("parse skips bad lines", parsed.size == 3)
        check(
            "parse keeps pipes in title",
            parsed[2].title == "Title | with pipe",
        )
        check(
            "format round-trips",
            parseReminders(formatReminders(parsed)) == parsed,
        )
        val pending = pendingReminders(parsed, nowMs = 1500)
        check(
            "pending drops past, soonest first",
            pending.map { it.id } == listOf(1, 3),
        )
        check("cap is sane", MAX_PENDING_REMINDERS in 1..200)
        val seed = 1_700_000_000_000L
        val firstId = nextReminderId(emptyList(), seed)
        check("id positive", firstId > 0)
        check(
            "same-minute id does not collide",
            nextReminderId(listOf(firstId), seed) != firstId,
        )
        check(
            "id walks past a run of taken ids",
            nextReminderId(
                listOf(firstId, firstId + 1, firstId + 2),
                seed,
            ) == firstId + 3,
        )
    } finally {
        base.deleteRecursively()
    }

    println("connector-logic: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
