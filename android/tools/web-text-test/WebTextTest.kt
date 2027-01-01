package com.vibelocal.app.core

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}

fun main() {
    check("localhost private", isPrivateHost("localhost"))
    check("lan private", isPrivateHost("192.168.1.1"))
    check("10 private", isPrivateHost("10.0.0.5"))
    check("172.16 private", isPrivateHost("172.16.0.1"))
    check("172.32 public", !isPrivateHost("172.32.0.1"))
    check("mdns private", isPrivateHost("router.local"))
    check("public host", !isPrivateHost("example.com"))
    check("public ip", !isPrivateHost("8.8.8.8"))

    // SSRF literal forms a resolver might accept.
    check("bare integer loopback", isPrivateHost("2130706433"))
    check("shorthand loopback", isPrivateHost("127.1"))
    check("shorthand lan", isPrivateHost("192.168.257"))
    check("hex loopback", isPrivateHost("0x7f000001"))
    check("hex part loopback", isPrivateHost("0x7f.1"))
    check("octal loopback", isPrivateHost("0177.0.0.1"))
    check("trailing dot localhost", isPrivateHost("localhost."))
    check("trailing dot loopback", isPrivateHost("127.0.0.1."))
    check("trailing dot public", !isPrivateHost("example.com."))
    check("cgnat private", isPrivateHost("100.64.0.1"))
    check("cgnat edge public", !isPrivateHost("100.128.0.1"))
    check("link local", isPrivateHost("169.254.1.1"))
    check("multicast", isPrivateHost("224.0.0.1"))
    check("reserved", isPrivateHost("240.0.0.1"))
    check("broadcast", isPrivateHost("255.255.255.255"))
    check("this-host", isPrivateHost("0.0.0.0"))
    check("documentation v4", isPrivateHost("192.0.2.1"))
    check("single label local", isPrivateHost("router"))
    check("overflow numeric refused", isPrivateHost("9999999999"))
    // A hostname starting with hex letters is not an address.
    check("fcbarcelona public", !isPrivateHost("fcbarcelona.com"))
    check("fd host public", !isPrivateHost("fdroid.org"))
    check("fe80 host public", !isPrivateHost("fe80.example.com"))

    // IPv6 literals, incl. embedded IPv4.
    check("v6 loopback", isPrivateHost("::1"))
    check("v6 unspecified", isPrivateHost("::"))
    check("v6 ula", isPrivateHost("fd00::1"))
    check("v6 ula fc", isPrivateHost("fc00::1"))
    check("v6 link local", isPrivateHost("fe80::1"))
    check("v6 link local zone", isPrivateHost("fe80::1%25eth0"))
    check("v6 multicast", isPrivateHost("ff02::1"))
    check("v6 mapped loopback", isPrivateHost("::ffff:127.0.0.1"))
    check("v6 mapped hex loopback", isPrivateHost("::ffff:7f00:1"))
    check("v6 mapped lan", isPrivateHost("::ffff:192.168.0.1"))
    check("v6 mapped public", !isPrivateHost("::ffff:8.8.8.8"))
    check("v6 nat64 private", isPrivateHost("64:ff9b::a00:1"))
    check("v6 nat64 public", !isPrivateHost("64:ff9b::808:808"))
    check("v6 6to4 private", isPrivateHost("2002:7f00:1::1"))
    check("v6 documentation", isPrivateHost("2001:db8::1"))
    check("v6 public", !isPrivateHost("2606:4700:4700::1111"))
    check("v6 malformed refused", isPrivateHost(":::1"))

    // Resolved-address classification (A/AAAA answers).
    fun addr(vararg b: Int) =
        ByteArray(b.size) { b[it].toByte() }
    check("resolved private", isBlockedAddress(addr(10, 0, 0, 1)))
    check("resolved cgnat", isBlockedAddress(addr(100, 100, 0, 1)))
    check("resolved public", !isBlockedAddress(addr(8, 8, 8, 8)))
    check(
        "resolved v6 ula",
        isBlockedAddress(
            addr(0xfd, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
        ),
    )
    check(
        "resolved v6 public",
        !isBlockedAddress(
            addr(
                0x26, 0x06, 0x47, 0x00, 0x47, 0x00, 0, 0,
                0, 0, 0, 0, 0, 0, 0x11, 0x11,
            ),
        ),
    )
    check(
        "resolved mapped loopback",
        isBlockedAddress(
            addr(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff, 127, 0, 0, 1),
        ),
    )
    check("resolved bad size", isBlockedAddress(addr(1, 2, 3)))

    val text = htmlToText(
        "<html><head><title>T</title><style>x{}</style></head>" +
            "<body><h1>Hello &amp; welcome</h1>" +
            "<script>evil()</script><p>First&nbsp;para</p>" +
            "<p>Second &#39;para&#39;</p></body></html>",
    )
    check("script stripped", "evil" !in text)
    check("entities decoded", "Hello & welcome" in text)
    check("paragraphs kept", "First para" in text && "Second 'para'" in text)

    val html = """
        <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fpage&rut=x">Example <b>Title</b></a>
        <a class="result__snippet" href="#">A snippet &amp; more</a>
        <a class="result__a" href="https://other.example/x">Other</a>
        <a class="result__snippet" href="#">Second snippet</a>
    """.trimIndent()
    val hits = parseSearchResults(html, 5)
    check("two hits", hits.size == 2)
    check("redirect unwrapped", hits[0].url == "https://example.com/page")
    check("title cleaned", hits[0].title == "Example Title")
    check("snippet paired", hits[1].snippet == "Second snippet")
    check("limit honoured", parseSearchResults(html, 1).size == 1)

    // A result without a snippet must not steal the next
    // result's snippet (index pairing used to shift them).
    val gapHtml = """
        <a class="result__a" href="https://a.example/1">First</a>
        <a class="result__a" href="https://b.example/2">Second</a>
        <a class="result__snippet" href="#">Second snippet</a>
        <a class="result__a" href="https://c.example/3">Third</a>
        <a class="result__snippet" href="#">Third snippet</a>
    """.trimIndent()
    val gapHits = parseSearchResults(gapHtml, 5)
    check("gap: three hits", gapHits.size == 3)
    check("gap: first has no snippet", gapHits[0].snippet.isEmpty())
    check("gap: second keeps its own", gapHits[1].snippet == "Second snippet")
    check("gap: third keeps its own", gapHits[2].snippet == "Third snippet")

    // Entities decode once, hex and astral code points work.
    check("entity not double-decoded", decodeEntities("&amp;lt;") == "&lt;")
    check("hex entity", decodeEntities("&#x41;") == "A")
    check(
        "astral entity",
        decodeEntities("&#128512;") == "\uD83D\uDE00",
    )
    check("unknown entity kept", decodeEntities("&nosuch;") == "&nosuch;")

    // Charset: header wins, meta sniffed, BOM honoured,
    // unknown names fall back instead of throwing.
    val persian = "سلام"
    val cp1256 = persian.toByteArray(charset("windows-1256"))
    check(
        "content-type charset",
        decodeWebBytes(cp1256, "text/html; charset=windows-1256") == persian,
    )
    check(
        "quoted charset",
        decodeWebBytes(cp1256, "text/html; charset=\"windows-1256\"") == persian,
    )
    val metaPage = (
        "<html><head><meta charset=\"windows-1256\"></head><body>"
        ).toByteArray(Charsets.US_ASCII) + cp1256
    check(
        "meta charset sniffed",
        decodeWebBytes(metaPage, "text/html").endsWith(persian),
    )
    val bomPage = byteArrayOf(
        0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(),
    ) + "hi".toByteArray(Charsets.UTF_8)
    check("utf-8 bom stripped", decodeWebBytes(bomPage, null) == "hi")
    check(
        "unknown charset falls back",
        decodeWebBytes(
            "hi".toByteArray(Charsets.UTF_8),
            "text/html; charset=no-such-charset",
        ) == "hi",
    )
    check(
        "no header defaults utf-8",
        decodeWebBytes(persian.toByteArray(Charsets.UTF_8), null) == persian,
    )

    val lite = parseSearchResults(
        "<a href=\"//duckduckgo.com/l/?uddg=" +
            "https%3A%2F%2Fexample.com%2Fa\" class='result-link'>Lite Title</a>" +
            "<td class='result-snippet'>Lite snippet</td>",
        5,
    )
    check(
        "lite results parse",
        lite.size == 1 && lite[0].url == "https://example.com/a" &&
            lite[0].snippet == "Lite snippet",
    )

    // DNS fallback: dedicated hosts first, then the same
    // editions on the main host, query carried unchanged.
    val endpoints = duckDuckGoSearchUrls("chukarai%20sdt")
    check(
        "ddg fallback hosts",
        endpoints == listOf(
            "https://html.duckduckgo.com/html/?q=chukarai%20sdt",
            "https://lite.duckduckgo.com/lite/?q=chukarai%20sdt",
            "https://duckduckgo.com/html/?q=chukarai%20sdt",
            "https://duckduckgo.com/lite/?q=chukarai%20sdt",
        ),
    )

    println("web-text: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
