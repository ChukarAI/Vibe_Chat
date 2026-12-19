package com.vibelocal.app.core

// Standalone check for core/GridRouting.kt: local-first routing,
// provider storage round-trip, and key redaction.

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

private fun node(
    label: String,
    online: Boolean,
    vararg caps: String,
) = GridNodeSummary(
    label = label, online = online, capabilities = caps.toList(),
)

private fun provider(vararg caps: String) = GridApiProvider(
    name = "Example",
    baseUrl = "https://api.example.com/v1",
    apiKey = "sk-secret-value",
    model = "model-1",
    capabilities = caps.toSet(),
)

fun main() {
    // Capability normalisation and aliases.
    check("alias chat->llm", normalizeGridCapability("chat") == "llm")
    check(
        "alias image->image_gen",
        normalizeGridCapability("Image") == "image_gen",
    )
    check(
        "alias embedding->embed_rag",
        normalizeGridCapability("embedding") == "embed_rag",
    )
    check("unknown capability", normalizeGridCapability("video") == null)
    check("null capability", normalizeGridCapability(null) == null)

    // Local executable wins over an API provider, always.
    val localFirst = decideGridRoute(
        "llm",
        listOf(node("PC", online = true, "llm")),
        listOf(provider("llm")),
    )
    check(
        "online llm node beats provider",
        localFirst is GridRoute.Local &&
            localFirst.nodeLabel == "PC" &&
            localFirst.kind == "llm_batch",
    )
    val embedLocal = decideGridRoute(
        "embed_rag",
        listOf(node("PC", online = true, "embed_rag")),
        listOf(provider("embed_rag")),
    )
    check(
        "embed routes to embed_batch",
        embedLocal is GridRoute.Local &&
            embedLocal.kind == "embed_batch",
    )

    // Offline local node: provider fallback, gap named.
    val offline = decideGridRoute(
        "llm",
        listOf(node("PC", online = false, "llm")),
        listOf(provider("llm")),
    )
    check(
        "offline node falls back to provider",
        offline is GridRoute.Api &&
            offline.localGap.contains("offline"),
    )

    // Advertised but not executable (image_gen): provider
    // fallback with the honest gap, or Unavailable without one.
    val imageApi = decideGridRoute(
        "image_gen",
        listOf(node("PC", online = true, "image_gen")),
        listOf(provider("image_gen")),
    )
    check(
        "image_gen node cannot block provider",
        imageApi is GridRoute.Api &&
            imageApi.localGap.contains("no executable workload"),
    )
    val imageNone = decideGridRoute(
        "image_gen",
        listOf(node("PC", online = true, "image_gen")),
        emptyList(),
    )
    check(
        "image_gen without provider is honest gap",
        imageNone is GridRoute.Unavailable &&
            imageNone.reason.contains("no executable workload"),
    )

    // Nothing anywhere: Unavailable naming the missing provider.
    val nothing = decideGridRoute("tts", emptyList(), emptyList())
    check(
        "tts nowhere is unavailable",
        nothing is GridRoute.Unavailable &&
            nothing.reason.contains("no API provider"),
    )

    // Vision needs an image payload even with a capable node
    // and provider; with one, local vision_batch wins.
    val visionNoImage = decideGridRoute(
        "vision",
        listOf(node("PC", online = true, "vision")),
        listOf(provider("vision")),
        hasImage = false,
    )
    check(
        "vision without image is unavailable",
        visionNoImage is GridRoute.Unavailable,
    )
    val visionLocal = decideGridRoute(
        "vision",
        listOf(node("PC", online = true, "vision")),
        listOf(provider("vision")),
        hasImage = true,
    )
    check(
        "vision with image runs locally",
        visionLocal is GridRoute.Local &&
            visionLocal.kind == "vision_batch",
    )

    // STT never routes to a provider (needs a file upload).
    val stt = decideGridRoute(
        "stt", emptyList(), listOf(provider("stt")),
    )
    check(
        "stt provider does not fake execution",
        stt is GridRoute.Unavailable &&
            stt.reason.contains("audio file"),
    )

    // Provider storage round-trip, including escaped fields and
    // capability canonicalisation; malformed lines skipped.
    val stored = formatGridApiProviders(
        listOf(
            provider("llm", "image_gen"),
            GridApiProvider(
                name = "Odd\tName",
                baseUrl = "https://x.example/v1/",
                apiKey = "k\\ey",
                model = "m",
                capabilities = setOf("chat", "speech"),
            ),
        ),
    )
    val parsed = parseGridApiProviders(
        stored + "\nnot-a-provider\n\t\t\t\t\n",
    )
    check("round-trip count", parsed.size == 2)
    check(
        "round-trip fields",
        parsed[0].name == "Example" &&
            parsed[0].apiKey == "sk-secret-value" &&
            parsed[0].capabilities == setOf("llm", "image_gen"),
    )
    check(
        "escaped fields survive",
        parsed[1].name == "Odd\tName" && parsed[1].apiKey == "k\\ey",
    )
    check(
        "capabilities canonicalised, url trimmed",
        parsed[1].capabilities == setOf("llm", "tts") &&
            parsed[1].baseUrl == "https://x.example/v1",
    )
    check(
        "blank storage parses empty",
        parseGridApiProviders("").isEmpty(),
    )

    // The key never renders.
    check(
        "provider toString redacts key",
        "sk-secret-value" !in provider("llm").toString(),
    )

    // llm_batch report stripping.
    check(
        "report response extracted",
        stripLlmBatchReport(
            "header\n**Response:**\nhello\n---\nfooter",
        ) == "hello",
    )
    check(
        "plain artifact untouched",
        stripLlmBatchReport("  just text  ") == "just text",
    )

    println("grid-routing: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
