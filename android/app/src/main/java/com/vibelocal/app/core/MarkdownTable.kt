package com.vibelocal.app.core

/**
 * GitHub-flavoured markdown table parsing, pure Kotlin so it can
 * be checked standalone (android/tools/markdown-table-test).
 *
 * A table is a header row, a separator row of dashes with
 * optional alignment colons (`| :--- | ---: | :---: |`), then
 * body rows. Leading/trailing pipes are optional, `\|` is a
 * literal pipe inside a cell, and a pipe inside `code` does not
 * split a cell. Body rows are padded/truncated to the header's
 * column count, so a ragged model row never breaks the grid.
 * The chat renders the result as a sideways-scrolling grid
 * instead of raw pipes wrapping inside the bubble (user,
 * 2026-12-14, ChatGPT reference screenshots).
 */
enum class TableAlignment { LEFT, CENTER, RIGHT }

data class MarkdownTableData(
    val headers: List<String>,
    val alignments: List<TableAlignment>,
    val rows: List<List<String>>,
)

/**
 * If a table starts at [start] in [lines], returns it with the
 * index of the first line after the table; otherwise null.
 * Needs the header and separator lines, so a table still
 * streaming its first line stays a paragraph until the
 * separator lands.
 */
fun parseMarkdownTable(
    lines: List<String>,
    start: Int,
): Pair<MarkdownTableData, Int>? {
    if (start + 1 >= lines.size) return null
    val headerLine = lines[start].trim()
    if (!headerLine.contains('|')) return null
    val headers = splitTableRow(headerLine)
    // Empty header cells are legal (matrix corner cell); the
    // separator row below is what proves this is a table.
    if (headers.size < 2 || headers.all { it.isEmpty() }) return null
    val separator = splitTableRow(lines[start + 1].trim())
    if (separator.size != headers.size) return null
    val alignments = separator.map { cell ->
        val c = cell.replace(" ", "")
        if (!SEPARATOR_CELL.matches(c)) return null
        when {
            c.startsWith(":") && c.endsWith(":") -> TableAlignment.CENTER
            c.endsWith(":") -> TableAlignment.RIGHT
            else -> TableAlignment.LEFT
        }
    }
    val rows = mutableListOf<List<String>>()
    var i = start + 2
    while (i < lines.size) {
        val line = lines[i].trim()
        if (line.isEmpty() || !line.contains('|')) break
        val cells = splitTableRow(line)
        rows += List(headers.size) { col -> cells.getOrElse(col) { "" } }
        i++
    }
    return MarkdownTableData(headers, alignments, rows) to i
}

private val SEPARATOR_CELL = Regex(""":?-{1,}:?""")

/** Splits one table row into trimmed cells. */
private fun splitTableRow(line: String): List<String> {
    var body = line.trim()
    if (body.startsWith("|")) body = body.drop(1)
    if (body.endsWith("|") && !body.endsWith("\\|")) body = body.dropLast(1)
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var inCode = false
    var i = 0
    while (i < body.length) {
        val ch = body[i]
        when {
            ch == '\\' && i + 1 < body.length && body[i + 1] == '|' -> {
                cell.append('|')
                i += 2
            }
            ch == '`' -> {
                inCode = !inCode
                cell.append(ch)
                i++
            }
            ch == '|' && !inCode -> {
                cells += cell.toString().trim()
                cell.clear()
                i++
            }
            else -> {
                cell.append(ch)
                i++
            }
        }
    }
    cells += cell.toString().trim()
    return cells
}
