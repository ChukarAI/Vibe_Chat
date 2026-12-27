package com.vibelocal.app.core

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}

private fun text(name: String, mime: String?, body: String): String? =
    (extractFileText(name, mime, body.toByteArray(Charsets.UTF_8), 100_000)
        as? ExtractResult.Success)?.text

private fun pdfWithStream(content: String, compress: Boolean): ByteArray {
    val raw = content.toByteArray(Charsets.ISO_8859_1)
    val data = if (compress) {
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            out.write(buf, 0, n)
        }
        deflater.end()
        out.toByteArray()
    } else {
        raw
    }
    val head = "%PDF-1.4\n1 0 obj\n<< /Length ${data.size}" +
        (if (compress) " /Filter /FlateDecode" else "") +
        " >>\nstream\n"
    val tail = "\nendstream\nendobj\n%%EOF"
    return head.toByteArray(Charsets.ISO_8859_1) + data +
        tail.toByteArray(Charsets.ISO_8859_1)
}

private fun zipOf(entries: Map<String, String>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((path, body) in entries) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(body.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

fun main() {
    // Classification by extension when mime is useless.
    check("md octet-stream", classifyFile("notes.md", "application/octet-stream") == FileKind.TEXT)
    check("csv", classifyFile("data.csv", "text/csv") == FileKind.TEXT)
    check("html", classifyFile("page.html", "text/html") == FileKind.HTML)
    check("pdf", classifyFile("doc.pdf", null) == FileKind.PDF)
    check("docx", classifyFile("doc.docx", null) == FileKind.ZIP_XML)
    check("exe unsupported", classifyFile("x.exe", "application/octet-stream") == FileKind.UNSUPPORTED)
    check("zip readable entries", classifyFile("x.zip", "application/zip") == FileKind.ZIP_XML)
    check("ipynb text", classifyFile("nb.ipynb", "application/octet-stream") == FileKind.TEXT)
    check("extensionless readme", classifyFile("README", null) == FileKind.TEXT)

    check("txt as-is", text("a.txt", "text/plain", "hello\nworld") == "hello\nworld")
    check("md as-is", text("a.md", null, "# Title\n\n- item")!!.contains("# Title"))
    check("csv as-is", text("a.csv", null, "a,b\n1,2") == "a,b\n1,2")
    check("json as-is", text("a.json", "application/json", "{\"a\":1}") == "{\"a\":1}")
    check(
        "html stripped",
        text(
            "a.html", "text/html",
            "<html><head><title>T</title><style>x{}</style></head>" +
                "<body><h1>Hi &amp; bye</h1><script>evil()</script>" +
                "<p>one</p><p>two</p></body></html>",
        ) == "Hi & bye\none\ntwo",
    )
    check(
        "rtf stripped",
        text("a.rtf", "application/rtf", "{\\rtf1\\ansi Hello\\par World}")!!
            .contains("Hello"),
    )

    // PDF: plain and FlateDecode content streams, Tj and TJ.
    val content = "BT /F1 12 Tf (Hello PDF) Tj T* [(Wor) 40 (ld) -300 (!)] TJ ET"
    for (compress in listOf(false, true)) {
        val got = (extractFileText(
            "a.pdf", "application/pdf", pdfWithStream(content, compress), 100_000,
        ) as? ExtractResult.Success)?.text
        check("pdf text compress=$compress", got == "Hello PDF\nWorld !")
    }
    // Hex string + escapes.
    val hexContent = "BT <48656C6C6F> Tj (a \\(b\\) c) Tj ET"
    val hexGot = (extractFileText(
        "a.pdf", null, pdfWithStream(hexContent, false), 100_000,
    ) as? ExtractResult.Success)?.text
    check("pdf hex+escape", hexGot == "Helloa (b) c")
    // ToUnicode CMap maps 2-byte codes.
    val cmap = "1 beginbfchar\n<0001> <0048>\n<0002> <0069>\nendbfchar"
    val cidPdf = pdfWithStream(cmap, true) +
        pdfWithStream("BT <00010002> Tj ET", true)
    // pdfToText needs the %PDF header once; second stream rides along.
    val cidGot = (extractFileText("a.pdf", null, cidPdf, 100_000)
        as? ExtractResult.Success)?.text
    check("pdf tounicode", cidGot == "Hi")
    // Scanned PDF: image stream, no BT text -> NoText, not empty success.
    val scanned = pdfWithStream("q 100 0 0 100 0 0 cm /Im1 Do Q", true)
    check(
        "scanned pdf no text",
        extractFileText("scan.pdf", "application/pdf", scanned, 100_000) ==
            ExtractResult.NoText,
    )
    check(
        "not a pdf",
        extractFileText("a.pdf", null, "nope".toByteArray(), 100_000) ==
            ExtractResult.NoText,
    )

    // Office zip XML.
    val docx = zipOf(
        mapOf(
            "word/document.xml" to
                "<w:document><w:body><w:p><w:r><w:t>Hello docx</w:t></w:r></w:p>" +
                "<w:p><w:r><w:t>Second &amp; last</w:t></w:r></w:p></w:body></w:document>",
        ),
    )
    val docxGot = (extractFileText("a.docx", null, docx, 100_000)
        as? ExtractResult.Success)?.text
    check("docx text", docxGot == "Hello docx\nSecond & last")
    val xlsx = zipOf(
        mapOf(
            "xl/sharedStrings.xml" to
                "<sst><si><t>apple</t></si><si><t>banana</t></si></sst>",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData/></worksheet>",
        ),
    )
    val xlsxGot = (extractFileText("a.xlsx", null, xlsx, 100_000)
        as? ExtractResult.Success)?.text
    check("xlsx shared strings", xlsxGot == "apple\nbanana")

    // Caps and honesty.
    val capped = extractFileText(
        "a.txt", "text/plain", "x".repeat(5000).toByteArray(), 100,
    ) as? ExtractResult.Success
    check("truncation flagged", capped?.truncated == true && capped.text.length == 100)
    check(
        "unsupported result",
        extractFileText("a.exe", null, byteArrayOf(1, 2, 3), 100) ==
            ExtractResult.Unsupported,
    )
    check(
        "empty text no-text",
        extractFileText("a.txt", "text/plain", ByteArray(0), 100) ==
            ExtractResult.NoText,
    )

    // Sniffing: useless name + octet-stream still attaches when
    // the bytes are readable; binary stays refused.
    check(
        "sniff plain text",
        text("download", "application/octet-stream", "hello sniff") ==
            "hello sniff",
    )
    check(
        "sniff html",
        text(
            "page", "application/octet-stream",
            "<!DOCTYPE html><html><body><p>Hi</p></body></html>",
        ) == "Hi",
    )
    val sniffPdf = (extractFileText(
        "download", "application/octet-stream",
        pdfWithStream(content, false), 100_000,
    ) as? ExtractResult.Success)?.text
    check("sniff pdf magic", sniffPdf == "Hello PDF\nWorld !")
    check(
        "sniff binary refused",
        extractFileText(
            "blob", "application/octet-stream",
            byteArrayOf(0, 1, 2, 3, 0, 5, 6, 7), 100,
        ) == ExtractResult.Unsupported,
    )
    // Plain zip: text entries attach, named; binary-only zip
    // reports NoText.
    val plainZip = zipOf(
        mapOf("notes.txt" to "inside zip", "data.csv" to "a,b\n1,2"),
    )
    val zipGot = (extractFileText("a.zip", "application/zip", plainZip, 100_000)
        as? ExtractResult.Success)?.text
    check(
        "zip text entries",
        zipGot != null && zipGot.contains("inside zip") &&
            zipGot.contains("notes.txt"),
    )
    val binaryZip = zipOf(mapOf("x.bin" to ""))
    check(
        "zip no readable entry",
        extractFileText("a.zip", "application/zip", binaryZip, 100_000) ==
            ExtractResult.NoText,
    )

    println("file-text: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
