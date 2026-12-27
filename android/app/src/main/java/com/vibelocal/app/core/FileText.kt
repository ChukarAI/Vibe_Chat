package com.vibelocal.app.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * Local text extraction for chat file attachments (user,
 * 2026-12-26: "vibe chat از فایل پشتیبانی نمیکنه ، مثل html ,
 * md , txt , pdf , CSV و بقیه"). Everything runs on-device:
 * plain text and code as-is, HTML stripped to readable text,
 * CSV/TSV/Markdown/JSON/XML/YAML as text, PDF text pulled
 * from its content streams, and Office/OpenDocument/EPUB
 * (zip + XML) unpacked. A scanned PDF has no text layer and
 * reports [ExtractResult.NoText] honestly instead of faking
 * an empty attachment. Kept Android-free so
 * android/tools/file-text-test can check it standalone.
 */

enum class FileKind { TEXT, HTML, PDF, ZIP_XML, RTF, UNSUPPORTED }

sealed interface ExtractResult {
    data class Success(val text: String, val truncated: Boolean) : ExtractResult
    data object NoText : ExtractResult
    data object Unsupported : ExtractResult
}

private val TEXT_EXTENSIONS = setOf(
    "txt", "text", "md", "markdown", "csv", "tsv", "json", "jsonl",
    "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "log",
    "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "c", "h",
    "cpp", "cc", "hpp", "cs", "rs", "go", "rb", "php", "swift",
    "dart", "lua", "pl", "pm", "r", "sql", "sh", "bash", "zsh",
    "css", "scss", "less", "tex", "bib", "srt", "vtt", "ass",
    "diff", "patch", "properties", "gradle", "env", "gitignore",
    "dockerfile", "makefile", "cmake", "proto", "graphql", "vue",
    "svelte", "ex", "exs", "erl", "hs", "ml", "clj", "scala",
    "groovy", "ps1", "bat", "cmd", "asm", "s", "svg",
    "ipynb", "rst", "adoc", "org", "xhtml", "json5", "jsonc",
    "ndjson", "psv", "asc", "me",
    // Extensionless well-known names (matched against the
    // whole file name in classifyFile).
    "readme", "license", "licence", "changelog", "authors",
    "notice", "todo", "copying", "install", "news",
)

private val ZIP_XML_EXTENSIONS = setOf(
    "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub",
)

private val TEXT_MIME_PREFIXES = listOf("text/")
private val TEXT_MIMES = setOf(
    "application/json", "application/ld+json", "application/xml",
    "application/javascript", "application/ecmascript",
    "application/x-yaml", "application/yaml", "application/toml",
    "application/x-sh", "application/sql", "image/svg+xml",
)

fun fileExtension(name: String): String =
    name.substringAfterLast('.', "").lowercase()

fun classifyFile(name: String, mimeType: String?): FileKind {
    val ext = fileExtension(name)
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    return when {
        ext == "pdf" || mime == "application/pdf" -> FileKind.PDF
        ext == "html" || ext == "htm" || mime == "text/html" -> FileKind.HTML
        ext == "rtf" || mime == "application/rtf" || mime == "text/rtf" -> FileKind.RTF
        ext in ZIP_XML_EXTENSIONS -> FileKind.ZIP_XML
        mime.contains("officedocument") || mime.contains("opendocument") ||
            mime == "application/epub+zip" -> FileKind.ZIP_XML
        // A plain zip attaches through its readable text entries
        // (txt/md/csv/... inside); a zip with none reports
        // NoText honestly instead of refusing the pick outright.
        ext == "zip" || mime == "application/zip" ||
            mime == "application/x-zip-compressed" -> FileKind.ZIP_XML
        ext in TEXT_EXTENSIONS -> FileKind.TEXT
        // Extensionless well-known text files (Dockerfile, Makefile).
        name.lowercase() in TEXT_EXTENSIONS -> FileKind.TEXT
        mime in TEXT_MIMES || TEXT_MIME_PREFIXES.any { mime.startsWith(it) } ->
            FileKind.TEXT
        else -> FileKind.UNSUPPORTED
    }
}

/**
 * Extract readable text from [bytes]. [maxChars] caps the
 * result; overflow is cut and flagged, never silently sent
 * whole into a small local context.
 */
fun extractFileText(
    name: String,
    mimeType: String?,
    bytes: ByteArray,
    maxChars: Int,
): ExtractResult {
    val kind = classifyFile(name, mimeType)
    val raw: String = when (kind) {
        // Name and mime both useless (no extension, octet-stream
        // from a share cache, ...): sniff the bytes before
        // refusing, so a readable file still attaches.
        FileKind.UNSUPPORTED -> sniffFileText(bytes)
            ?: return ExtractResult.Unsupported
        FileKind.TEXT -> decodeTextBytes(bytes)
        FileKind.HTML -> htmlToText(decodeWebBytes(bytes, mimeType))
        FileKind.RTF -> rtfToText(decodeTextBytes(bytes))
        FileKind.PDF -> pdfToText(bytes) ?: return ExtractResult.NoText
        FileKind.ZIP_XML -> zipXmlToText(bytes) ?: return ExtractResult.NoText
    }
    val text = raw.trim()
    if (text.isEmpty()) return ExtractResult.NoText
    return if (text.length > maxChars) {
        ExtractResult.Success(text.take(maxChars), truncated = true)
    } else {
        ExtractResult.Success(text, truncated = false)
    }
}

/**
 * Content sniff for files whose name and mime classify as
 * [FileKind.UNSUPPORTED]: PDF and zip by magic bytes, HTML by
 * its opening tag, anything else that is plainly text as text.
 * Null when the bytes are genuinely binary, so the caller can
 * refuse honestly.
 */
fun sniffFileText(bytes: ByteArray): String? {
    if (bytes.size >= 5 &&
        String(bytes, 0, 5, Charsets.ISO_8859_1) == "%PDF-"
    ) {
        return pdfToText(bytes)
    }
    if (bytes.size >= 4 &&
        bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
        bytes[2] == 3.toByte() && bytes[3] == 4.toByte()
    ) {
        return zipXmlToText(bytes)
    }
    if (!looksLikeText(bytes)) return null
    val text = decodeTextBytes(bytes)
    val head = text.trimStart().take(64).lowercase()
    return if (head.startsWith("<!doctype html") ||
        head.startsWith("<html")
    ) {
        htmlToText(text)
    } else {
        text
    }
}

/** Mostly-printable sample test; UTF-16 BOMs count as text
 * even though their bytes are half NUL. */
fun looksLikeText(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false
    if (bytes.size >= 2 &&
        ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
            (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()))
    ) {
        return true
    }
    val sample = minOf(bytes.size, 8192)
    var bad = 0
    for (i in 0 until sample) {
        val b = bytes[i].toInt() and 0xFF
        if (b == 0 || (b < 32 && b != 9 && b != 10 && b != 13) ||
            b == 127
        ) {
            bad++
        }
    }
    return bad * 20 < sample
}

/** BOM-aware decode; UTF-8 default, windows-1256 fallback for
 * legacy Persian/Arabic text files that are not valid UTF-8. */
fun decodeTextBytes(bytes: ByteArray): String {
    fun starts(vararg b: Int) =
        bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
    return when {
        starts(0xEF, 0xBB, 0xBF) ->
            String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        starts(0xFF, 0xFE) ->
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        starts(0xFE, 0xFF) ->
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> {
            val utf8 = String(bytes, Charsets.UTF_8)
            // Invalid UTF-8 decodes to U+FFFD replacements; a
            // legacy single-byte file is full of them. Re-decode
            // as windows-1256 (Persian/Arabic) in that case.
            val replacements = utf8.count { it == '�' }
            if (replacements > 0 && replacements * 20 > utf8.length) {
                runCatching {
                    String(bytes, Charset.forName("windows-1256"))
                }.getOrDefault(utf8)
            } else {
                utf8
            }
        }
    }
}

private val RTF_CONTROL = Regex("""\\[a-zA-Z]+-?\d* ?|\\'([0-9a-fA-F]{2})|[{}]""")

fun rtfToText(rtf: String): String {
    // Drop font/color/info tables whole, then strip control words.
    var s = Regex("""(?s)\{\\(fonttbl|colortbl|stylesheet|info|pict).*?\}""")
        .replace(rtf, " ")
    s = s.replace("\\par", "\n").replace("\\line", "\n").replace("\\tab", "\t")
    s = RTF_CONTROL.replace(s) { m ->
        m.groupValues[1].takeIf { it.isNotEmpty() }
            ?.toIntOrNull(16)?.toChar()?.toString() ?: ""
    }
    return s.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("\n")
}

// ------------------------------------------------------------------ zip

private fun zipXmlToText(bytes: ByteArray): String? {
    val wanted = mutableListOf<Pair<String, String>>()
    // Plain-text entries of an ordinary zip, used only when no
    // Office/OpenDocument/EPUB entry exists (a .docx must not
    // leak its internal XML parts as "text files").
    val textEntries = mutableListOf<Pair<String, String>>()
    runCatching {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            var guard = 0
            while (entry != null && guard < 512) {
                guard++
                val path = entry.name.lowercase()
                val take = path == "word/document.xml" ||
                    path == "xl/sharedstrings.xml" ||
                    path.startsWith("xl/worksheets/sheet") ||
                    path.startsWith("ppt/slides/slide") ||
                    path == "content.xml" ||
                    path.endsWith(".xhtml") || path.endsWith(".html") ||
                    path.endsWith(".htm")
                if (take && !entry.isDirectory) {
                    val data = zip.readBytesCapped(8_000_000)
                    wanted += path to decodeTextBytes(data)
                } else if (!entry.isDirectory &&
                    fileExtension(path) in TEXT_EXTENSIONS &&
                    textEntries.size < 32
                ) {
                    val data = zip.readBytesCapped(2_000_000)
                    if (looksLikeText(data)) {
                        textEntries += entry.name to decodeTextBytes(data)
                    }
                }
                entry = zip.nextEntry
            }
        }
    }.getOrElse { return null }
    if (wanted.isEmpty()) {
        val parts = textEntries.mapNotNull { (path, text) ->
            text.trim().takeIf { it.isNotEmpty() }
                ?.let { "--- $path ---\n$it" }
        }
        return parts.joinToString("\n\n").takeIf { it.isNotBlank() }
    }
    // Reading order: shared strings carry spreadsheet text; sheet
    // XML only references them by index, so prefer sharedStrings
    // and skip sheet bodies when both exist.
    val hasShared = wanted.any { it.first == "xl/sharedstrings.xml" }
    val parts = wanted
        .filter { !(hasShared && it.first.startsWith("xl/worksheets/")) }
        .sortedBy { it.first }
        .map { (path, xml) ->
            if (path.endsWith(".html") || path.endsWith(".htm") ||
                path.endsWith(".xhtml")
            ) {
                htmlToText(xml)
            } else {
                xmlToText(xml)
            }
        }
        .filter { it.isNotBlank() }
    return parts.joinToString("\n\n").takeIf { it.isNotBlank() }
}

private fun ZipInputStream.readBytesCapped(cap: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < cap) {
        val n = read(buf, 0, minOf(buf.size, cap - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

private val XML_BREAK = Regex(
    "(?i)</(w:p|a:p|text:p|text:h|si|row|tr|p|div|li)>|<text:line-break[^>]*/>",
)
private val XML_TAG = Regex("<[^>]+>")

fun xmlToText(xml: String): String {
    var s = XML_BREAK.replace(xml, "\n")
    s = s.replace(Regex("(?i)<(w:tab|text:tab)[^>]*/>"), "\t")
    s = XML_TAG.replace(s, "")
    s = decodeEntities(s)
    return s.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("\n")
}

// ------------------------------------------------------------------ pdf

/**
 * Minimal PDF text-layer extraction: inflate FlateDecode
 * content streams and read the text-showing operators
 * (Tj, TJ, ', ") with literal and hex strings, applying a
 * ToUnicode CMap when the file carries one. Scanned PDFs
 * (images only) and CID fonts without ToUnicode yield null
 * so the caller can say so honestly; OCR is not faked.
 */
fun pdfToText(bytes: ByteArray): String? {
    if (bytes.size < 5 || String(bytes, 0, 5, Charsets.ISO_8859_1) != "%PDF-") {
        return null
    }
    val streams = pdfStreams(bytes)
    if (streams.isEmpty()) return null
    val toUnicode = mutableMapOf<Int, String>()
    for (stream in streams) {
        if (stream.contains("beginbfchar") || stream.contains("beginbfrange")) {
            parseToUnicode(stream, toUnicode)
        }
    }
    val out = StringBuilder()
    for (stream in streams) {
        if (!stream.contains("BT")) continue
        val page = pdfContentText(stream, toUnicode)
        if (page.isNotBlank()) {
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(page)
        }
    }
    val text = out.toString().trim()
    if (text.isEmpty()) return null
    // CID gibberish guard: real text is mostly printable
    // letters/digits/space; unmapped glyph ids are not.
    val printable = text.count {
        it.isLetterOrDigit() || it.isWhitespace() || it in ".,;:!?()[]'\"-/@#%&*+=<>_"
    }
    if (printable * 10 < text.length * 7) return null
    return text
}

/** Decoded stream bodies as Latin-1 views (bytes preserved 1:1). */
private fun pdfStreams(bytes: ByteArray): List<String> {
    val doc = String(bytes, Charsets.ISO_8859_1)
    val result = mutableListOf<String>()
    var from = 0
    while (true) {
        val start = doc.indexOf("stream", from)
        if (start < 0) break
        // "endstream" contains "stream"; skip its tail.
        if (start >= 3 && doc.substring(start - 3, start) == "end") {
            from = start + 6
            continue
        }
        var dataStart = start + 6
        if (dataStart < doc.length && doc[dataStart] == '\r') dataStart++
        if (dataStart < doc.length && doc[dataStart] == '\n') dataStart++
        val end = doc.indexOf("endstream", dataStart)
        if (end < 0) break
        var dataEnd = end
        while (dataEnd > dataStart &&
            (doc[dataEnd - 1] == '\n' || doc[dataEnd - 1] == '\r')
        ) {
            dataEnd--
        }
        val dict = doc.substring(maxOf(0, start - 1024), start)
        val raw = bytes.copyOfRange(dataStart, dataEnd)
        val decoded = if (dict.contains("FlateDecode")) {
            inflate(raw) ?: raw
        } else {
            raw
        }
        result += String(decoded, Charsets.ISO_8859_1)
        from = end + 9
        if (result.size > 2000) break
    }
    return result
}

private fun inflate(raw: ByteArray): ByteArray? {
    for (nowrap in listOf(false, true)) {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(raw)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished() && out.size() < 32_000_000) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, n)
                }
            }
            if (out.size() > 0) return out.toByteArray()
        } catch (e: Exception) {
            // try the other wrapper mode
        } finally {
            inflater.end()
        }
    }
    return null
}

private val BFCHAR = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
private val BFRANGE = Regex(
    """<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*(?:<([0-9A-Fa-f]+)>|\[([^\]]*)\])""",
)

private fun parseToUnicode(cmap: String, into: MutableMap<Int, String>) {
    val rangeBodies = Regex("""(?s)beginbfrange(.*?)endbfrange""")
        .findAll(cmap).map { it.groupValues[1] }.toList()
    val charBodies = Regex("""(?s)beginbfchar(.*?)endbfchar""")
        .findAll(cmap).map { it.groupValues[1] }.toList()
    for (body in rangeBodies) {
        for (m in BFRANGE.findAll(body)) {
            val lo = m.groupValues[1].toIntOrNull(16) ?: continue
            val hi = m.groupValues[2].toIntOrNull(16) ?: continue
            if (hi - lo !in 0..4096) continue
            val dstStart = m.groupValues[3].toIntOrNull(16)
            val dstList = Regex("""<([0-9A-Fa-f]+)>""")
                .findAll(m.groupValues[4])
                .map { it.groupValues[1] }.toList()
            for (code in lo..hi) {
                val dst = when {
                    dstStart != null -> hexToUtf16(
                        (dstStart + (code - lo)).toString(16)
                            .padStart(m.groupValues[3].length, '0'),
                    )
                    code - lo < dstList.size -> hexToUtf16(dstList[code - lo])
                    else -> null
                }
                if (dst != null) into[code] = dst
            }
        }
    }
    for (body in charBodies) {
        for (m in BFCHAR.findAll(body)) {
            val code = m.groupValues[1].toIntOrNull(16) ?: continue
            into.putIfAbsent(code, hexToUtf16(m.groupValues[2]))
        }
    }
}

private fun hexToUtf16(hex: String): String {
    val padded = if (hex.length % 2 == 1) "0$hex" else hex
    val bytes = ByteArray(padded.length / 2) {
        padded.substring(it * 2, it * 2 + 2).toInt(16).toByte()
    }
    return if (bytes.size >= 2 && bytes.size % 2 == 0) {
        String(bytes, Charsets.UTF_16BE)
    } else {
        String(bytes, Charsets.ISO_8859_1)
    }
}

/**
 * Walk one content stream: collect strings shown by Tj/TJ/'/"
 * in order, newline on Td/TD/T* and ET. TJ kerning numbers
 * below -250 (a wide gap) become a space.
 */
private fun pdfContentText(
    content: String,
    toUnicode: Map<Int, String>,
): String {
    val out = StringBuilder()
    var i = 0
    var pending: String? = null // last string seen, awaiting its operator
    var pendingArray: MutableList<Any>? = null // TJ array parts
    val n = content.length
    fun show(text: String) {
        out.append(text)
    }
    fun newline() {
        if (out.isNotEmpty() && !out.endsWith("\n")) out.append("\n")
    }
    while (i < n) {
        val c = content[i]
        when {
            c == '(' -> {
                val (text, next) = readLiteralString(content, i)
                pending = decodePdfString(text, toUnicode)
                i = next
            }
            c == '<' && i + 1 < n && content[i + 1] != '<' -> {
                val close = content.indexOf('>', i)
                if (close < 0) break
                val hex = content.substring(i + 1, close)
                    .filter { !it.isWhitespace() }
                pending = decodePdfHex(hex, toUnicode)
                i = close + 1
            }
            c == '[' -> {
                val (parts, next) = readTextArray(content, i, toUnicode)
                pendingArray = parts
                i = next
            }
            c.isWhitespace() -> i++
            else -> {
                // Operator or operand token.
                var j = i
                while (j < n && !content[j].isWhitespace() &&
                    content[j] !in "()<>[]{}/%"
                ) {
                    j++
                }
                if (j == i) {
                    // Delimiter such as /Name or %comment: skip it.
                    if (c == '%') {
                        val eol = content.indexOf('\n', i)
                        i = if (eol < 0) n else eol + 1
                    } else {
                        var k = i + 1
                        while (k < n && !content[k].isWhitespace() &&
                            content[k] !in "()<>[]{}%"
                        ) {
                            k++
                        }
                        i = k
                    }
                    continue
                }
                when (val op = content.substring(i, j)) {
                    "Tj", "'", "\"" -> {
                        if (op != "Tj") newline()
                        pending?.let { show(it) }
                        pending = null
                    }
                    "TJ" -> {
                        pendingArray?.forEach { part ->
                            when (part) {
                                is String -> show(part)
                                is Double -> if (part < -250) show(" ")
                            }
                        }
                        pendingArray = null
                    }
                    "Td", "TD", "T*", "ET" -> newline()
                    else -> Unit
                }
                i = j
            }
        }
    }
    return out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("\n")
}

private fun readLiteralString(s: String, start: Int): Pair<String, Int> {
    val out = StringBuilder()
    var depth = 1
    var i = start + 1
    while (i < s.length && depth > 0) {
        val c = s[i]
        when {
            c == '\\' && i + 1 < s.length -> {
                val e = s[i + 1]
                when {
                    e in "nrtbf" -> {
                        out.append(
                            when (e) {
                                'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'
                                'b' -> '\b'; else -> ''
                            },
                        )
                        i += 2
                    }
                    e in "()\\" -> {
                        out.append(e); i += 2
                    }
                    e.isDigit() -> {
                        var oct = ""
                        var k = i + 1
                        while (k < s.length && oct.length < 3 && s[k].isDigit()) {
                            oct += s[k]; k++
                        }
                        out.append((oct.toIntOrNull(8) ?: 0).toChar())
                        i = k
                    }
                    e == '\n' -> i += 2
                    e == '\r' -> i += if (i + 2 < s.length && s[i + 2] == '\n') 3 else 2
                    else -> {
                        out.append(e); i += 2
                    }
                }
            }
            c == '(' -> {
                depth++; out.append(c); i++
            }
            c == ')' -> {
                depth--
                if (depth > 0) out.append(c)
                i++
            }
            else -> {
                out.append(c); i++
            }
        }
    }
    return out.toString() to i
}

private fun readTextArray(
    s: String,
    start: Int,
    toUnicode: Map<Int, String>,
): Pair<MutableList<Any>, Int> {
    val parts = mutableListOf<Any>()
    var i = start + 1
    while (i < s.length && s[i] != ']') {
        when {
            s[i] == '(' -> {
                val (text, next) = readLiteralString(s, i)
                parts += decodePdfString(text, toUnicode)
                i = next
            }
            s[i] == '<' && i + 1 < s.length && s[i + 1] != '<' -> {
                val close = s.indexOf('>', i)
                if (close < 0) return parts to s.length
                val hex = s.substring(i + 1, close).filter { !it.isWhitespace() }
                parts += decodePdfHex(hex, toUnicode)
                i = close + 1
            }
            s[i].isWhitespace() -> i++
            else -> {
                var j = i
                while (j < s.length && !s[j].isWhitespace() && s[j] != ']') j++
                s.substring(i, j).toDoubleOrNull()?.let { parts += it }
                i = j
            }
        }
    }
    return parts to minOf(i + 1, s.length)
}

/** Latin-1 view bytes -> text: UTF-16BE when BOM'd, ToUnicode
 * when 2-byte codes map, else windows-1252. */
private fun decodePdfString(latin1: String, toUnicode: Map<Int, String>): String {
    val bytes = ByteArray(latin1.length) { latin1[it].code.toByte() }
    if (bytes.size >= 2 &&
        bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    if (toUnicode.isNotEmpty() && bytes.size % 2 == 0 && bytes.isNotEmpty()) {
        val mapped = StringBuilder()
        var hits = 0
        var i = 0
        while (i < bytes.size) {
            val code = ((bytes[i].toInt() and 0xFF) shl 8) or
                (bytes[i + 1].toInt() and 0xFF)
            val dst = toUnicode[code]
            if (dst != null) {
                mapped.append(dst); hits++
            } else if (code in 32..126) {
                mapped.append(code.toChar())
            }
            i += 2
        }
        if (hits > 0) return mapped.toString()
    }
    return runCatching {
        String(bytes, Charset.forName("windows-1252"))
    }.getOrDefault(latin1)
}

private fun decodePdfHex(hex: String, toUnicode: Map<Int, String>): String {
    val padded = if (hex.length % 2 == 1) hex + "0" else hex
    val latin1 = buildString {
        var i = 0
        while (i + 1 < padded.length) {
            val v = padded.substring(i, i + 2).toIntOrNull(16) ?: break
            append(v.toChar())
            i += 2
        }
    }
    return decodePdfString(latin1, toUnicode)
}
