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

    println("web-text: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
