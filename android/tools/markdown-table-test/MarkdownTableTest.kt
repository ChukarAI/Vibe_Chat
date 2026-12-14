package com.vibelocal.app.core

// Standalone check for core/MarkdownTable.kt: GFM table parsing
// against the exact Vibe Bench table the user pasted into the
// chat (2026-12-14), plus the ragged/escaped edge cases.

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

private val VIBE_TABLE = """
### Vibe Bench Suite v1.3 · Alborz — `LiquidAI/LFM3-1.7B-GGUF`

| Quant | Mode | Overall | Reasoning | Math/Sci | Coding | Agentic | Knowledge | Long Ctx | Quant Health | KLD | Top-1% | Speed | Peak VRAM | Status |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :--- |
| **Q4_0** | off | **1195.5** | 125.0 | 204.2 | 167.5 | 488.0 | 210.8 | 0.0 | 65 pts | 0.0101 | 100.0% | 114.1 t/s | 1.6 GB | degraded |
| **Q4_K_M** | high | **2206.1** | 166.7 | 441.7 | 377.5 | 520.0 | 340.2 | 360.0 | 87 pts | 0.0040 | 100.0% | 110.9 t/s | 1.6 GB | healthy |
| **Q8_0** | non_reasoning | **1594.3** | 125.0 | 219.6 | 242.5 | 482.7 | 269.6 | 255.0 | 66 pts | 0.0000 | 100.0% | 86.4 t/s | 2.3 GB | healthy |

*Min Safe Quant: `Q8_0` · Deterministic anti-cheat evaluation by **Chukar AI / Vibe Bench**.*
""".trimIndent()

fun main() {
    val lines = VIBE_TABLE.split('\n')
    val headerAt = lines.indexOfFirst { it.startsWith("| Quant") }
    val parsed = parseMarkdownTable(lines, headerAt)
    check("vibe table parses", parsed != null)
    val (table, next) = parsed!!
    check("15 columns", table.headers.size == 15)
    check(
        "headers exact",
        table.headers.first() == "Quant" && table.headers.last() == "Status",
    )
    check(
        "alignments from separator",
        table.alignments[0] == TableAlignment.LEFT &&
            table.alignments[2] == TableAlignment.RIGHT &&
            table.alignments[14] == TableAlignment.LEFT,
    )
    check("3 rows in sample", table.rows.size == 3)
    check(
        "bold cell kept for inline rendering",
        table.rows[0][0] == "**Q4_0**" && table.rows[0][2] == "**1195.5**",
    )
    check(
        "underscore names intact",
        table.rows[1][0] == "**Q4_K_M**" &&
            table.rows[2][1] == "non_reasoning",
    )
    check("stops at blank line", lines[next].isBlank())

    // Matrix table with a blank corner header cell.
    val matrix = parseMarkdownTable(
        listOf("| | A | B |", "| --- | --- | --- |", "| x | 1 | 2 |"),
        0,
    )
    check(
        "empty corner header parses",
        matrix?.first?.headers == listOf("", "A", "B") &&
            matrix.first.rows == listOf(listOf("x", "1", "2")),
    )

    // No leading/trailing pipes, centre alignment.
    val bare = listOf("A | B", ":--: | --:", "1 | 2", "3 | 4")
    val bareParsed = parseMarkdownTable(bare, 0)
    check(
        "bare pipes + centre",
        bareParsed?.first?.alignments ==
            listOf(TableAlignment.CENTER, TableAlignment.RIGHT) &&
            bareParsed.first.rows.size == 2 &&
            bareParsed.second == 4,
    )

    // Ragged rows pad/truncate to the header width.
    val ragged = listOf("| A | B | C |", "| --- | --- | --- |", "| 1 |", "| 1 | 2 | 3 | 4 |")
    val raggedParsed = parseMarkdownTable(ragged, 0)!!.first
    check(
        "ragged rows normalised",
        raggedParsed.rows[0] == listOf("1", "", "") &&
            raggedParsed.rows[1] == listOf("1", "2", "3"),
    )

    // Escaped pipe and pipe inside code do not split cells.
    val escaped = listOf(
        "| A | B |",
        "| --- | --- |",
        "| a \\| b | `x|y` |",
    )
    val escapedParsed = parseMarkdownTable(escaped, 0)!!.first
    check(
        "escaped/code pipes stay in cell",
        escapedParsed.rows[0] == listOf("a | b", "`x|y`"),
    )

    // Not tables: prose with a pipe, separator width mismatch,
    // header still streaming (no separator yet).
    check(
        "prose pipe is not a table",
        parseMarkdownTable(listOf("a | b", "just text"), 0) == null,
    )
    check(
        "separator mismatch is not a table",
        parseMarkdownTable(listOf("| A | B |", "| --- |"), 0) == null,
    )
    check(
        "streaming header alone is not a table",
        parseMarkdownTable(listOf("| A | B |"), 0) == null,
    )
    check(
        "single column is not a table",
        parseMarkdownTable(listOf("| A |", "| --- |", "| 1 |"), 0) == null,
    )

    println("markdown-table: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
