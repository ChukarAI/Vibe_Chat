package com.vibelocal.app.core

/**
 * Grid/API routing for the chat model (user, 2026-12-19): when a
 * request needs a capability this phone's chat model does not
 * have (image generation, TTS, a bigger LLM, ...), the model may
 * ask the Grid. Local devices always win; an external API
 * provider is only ever the fallback, and only after the user's
 * Allow. That priority is enforced here in code, not left to the
 * prompt: [decideGridRoute] never returns an API route while an
 * online local node can actually execute the capability.
 *
 * Pure Kotlin (no Android, no JSON) so it can be checked
 * standalone (android/tools/grid-routing-test). The API key is
 * carried in [GridApiProvider] but never rendered: toString is
 * redacted and nothing here formats a key into a model-visible
 * string.
 */

/** Canonical capability labels shared by nodes and providers. */
val GRID_CAPABILITIES = listOf(
    "llm", "vision", "embed_rag", "image_gen", "tts", "stt",
)

private val CAPABILITY_ALIASES = mapOf(
    "llm" to "llm", "chat" to "llm", "text" to "llm",
    "vision" to "vision", "image_understanding" to "vision",
    "embed_rag" to "embed_rag", "embed" to "embed_rag",
    "embedding" to "embed_rag", "embeddings" to "embed_rag",
    "image_gen" to "image_gen", "image" to "image_gen",
    "image_generation" to "image_gen", "img_gen" to "image_gen",
    "tts" to "tts", "speech" to "tts", "text_to_speech" to "tts",
    "stt" to "stt", "transcription" to "stt",
    "speech_to_text" to "stt", "asr" to "stt",
)

/** Canonical label for a model/user-supplied capability, or null. */
fun normalizeGridCapability(raw: String?): String? =
    raw?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_')
        ?.let { CAPABILITY_ALIASES[it] }

/**
 * Local workload kind that can execute [capability] on a Grid
 * node today, or null when no such workload exists. This is the
 * honest line: llm/embed_rag/vision have cluster workloads
 * (llm_batch / embed_batch / vision_batch); image_gen, tts and
 * stt are only advertised labels so far — a node claiming them
 * cannot be commanded yet, and the route says so instead of
 * faking a job.
 */
fun localWorkloadKind(capability: String): String? = when (capability) {
    "llm" -> "llm_batch"
    "embed_rag" -> "embed_batch"
    "vision" -> "vision_batch"
    else -> null
}

/** One model a node offers, by task (mirrors the Grid screen). */
data class GridModelSummary(
    val name: String,
    val task: String,
    val loaded: Boolean,
)

/** What routing and grid_list need to know about one node. */
data class GridNodeSummary(
    val label: String,
    /** Coordinator ephemeral id ("n3"); "" when unknown. */
    val id: String = "",
    /** Stable node UUID; "" on older nodes. */
    val uuid: String = "",
    val online: Boolean,
    val capabilities: List<String>,
    val models: List<GridModelSummary> = emptyList(),
) {
    /** Canonical capabilities, aliases folded, unknowns dropped. */
    val canonicalCapabilities: Set<String> =
        capabilities.mapNotNull { normalizeGridCapability(it) }.toSet()
}

/**
 * One user-added OpenAI-compatible API provider. [capabilities]
 * are canonical labels; [model] is the provider-side model id
 * sent with every call. The key is a secret: it is stored in
 * prefs, sent only as the Authorization header to [baseUrl]
 * after the user's Allow, and never shown to the model.
 */
class GridApiProvider(
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val capabilities: Set<String>,
) {
    override fun toString(): String =
        "GridApiProvider(name=$name, baseUrl=$baseUrl, " +
            "model=$model, capabilities=$capabilities, apiKey=<redacted>)"

    override fun equals(other: Any?): Boolean =
        other is GridApiProvider && name == other.name &&
            baseUrl == other.baseUrl && apiKey == other.apiKey &&
            model == other.model && capabilities == other.capabilities

    override fun hashCode(): Int =
        listOf(name, baseUrl, apiKey, model, capabilities).hashCode()
}

// ---- Provider storage (prefs string) ------------------------------
// One provider per line, tab-separated escaped fields:
// name \t baseUrl \t apiKey \t model \t capability,capability
// Escaping keeps tabs/newlines/backslashes inside a field (a key
// or URL should not contain them, but a pasted one might).

private fun escapeField(value: String): String = value
    .replace("\\", "\\\\")
    .replace("\t", "\\t")
    .replace("\n", "\\n")
    .replace("\r", "\\r")

private fun unescapeField(value: String): String {
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '\\' && i + 1 < value.length) {
            when (value[i + 1]) {
                't' -> { out.append('\t'); i += 2 }
                'n' -> { out.append('\n'); i += 2 }
                'r' -> { out.append('\r'); i += 2 }
                '\\' -> { out.append('\\'); i += 2 }
                else -> { out.append(c); i++ }
            }
        } else {
            out.append(c); i++
        }
    }
    return out.toString()
}

fun formatGridApiProviders(providers: List<GridApiProvider>): String =
    providers.joinToString("\n") { p ->
        listOf(
            p.name, p.baseUrl, p.apiKey, p.model,
            p.capabilities.sorted().joinToString(","),
        ).joinToString("\t") { escapeField(it) }
    }

/**
 * Tolerant parse: malformed lines (wrong field count, blank
 * name/baseUrl/model, no known capability) are skipped, never
 * fatal — a hand-edited or half-written prefs value must not
 * take the connector down. Capabilities are canonicalised.
 */
fun parseGridApiProviders(raw: String): List<GridApiProvider> =
    raw.lines().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val fields = line.split('\t').map { unescapeField(it) }
        if (fields.size != 5) return@mapNotNull null
        val (name, baseUrl, apiKey, model, caps) = fields
        val capabilities = caps.split(',')
            .mapNotNull { normalizeGridCapability(it) }
            .toSet()
        if (name.isBlank() || baseUrl.isBlank() || model.isBlank() ||
            capabilities.isEmpty()
        ) {
            return@mapNotNull null
        }
        GridApiProvider(
            name = name.trim(),
            baseUrl = baseUrl.trim().trimEnd('/'),
            apiKey = apiKey.trim(),
            model = model.trim(),
            capabilities = capabilities,
        )
    }

// ---- Routing -------------------------------------------------------

/** Where one grid_run goes. Decided before any confirmation. */
sealed interface GridRoute {
    /** An online local node can execute this; submit [kind]. */
    data class Local(val nodeLabel: String, val kind: String) : GridRoute

    /**
     * No local node can execute this, so an external provider
     * may — after the user's Allow. [localGap] explains why
     * local lost (advertised-but-not-executable, offline, ...)
     * so the result can state it plainly.
     */
    data class Api(val providerName: String, val localGap: String) : GridRoute

    /** Nothing can run this; [reason] is the honest gap. */
    data class Unavailable(val reason: String) : GridRoute
}

/**
 * Local-first routing for one capability.
 *
 * - An online node advertising the capability with a real
 *   workload kind wins, always. (vision additionally needs an
 *   image payload: without one the workload cannot run, so it
 *   counts as not executable rather than submitting a job that
 *   must fail.)
 * - A node advertising a capability with no workload yet
 *   (image_gen/tts/stt) does not block the API fallback, but
 *   the gap is named in the route so the user/model hear it.
 * - stt never routes to an API provider here: transcription
 *   needs an audio file upload, which grid_run does not carry.
 *   Advertising it in a provider list stays honest in
 *   grid_list, execution says the gap.
 * - A local execution FAILURE does not re-route here: the
 *   caller reports it and stops. Silently sending the prompt
 *   outside after a local failure is exactly what local-first
 *   exists to prevent; the user can ask again.
 */
fun decideGridRoute(
    capability: String,
    nodes: List<GridNodeSummary>,
    providers: List<GridApiProvider>,
    hasImage: Boolean = false,
): GridRoute {
    val advertising = nodes.filter {
        capability in it.canonicalCapabilities
    }
    val online = advertising.filter { it.online }
    val kind = localWorkloadKind(capability)
    val executable = kind != null &&
        (capability != "vision" || hasImage)
    if (executable && online.isNotEmpty()) {
        return GridRoute.Local(online.first().label, kind)
    }
    val localGap = when {
        capability == "vision" && !hasImage ->
            "vision needs an image payload (image_base64), " +
                "which this call did not carry"
        online.isNotEmpty() ->
            "node ${online.first().label} advertises " +
                "$capability but no executable workload exists " +
                "for it yet"
        advertising.isNotEmpty() ->
            "node ${advertising.first().label} advertises " +
                "$capability but is offline"
        else -> "no Grid node advertises $capability"
    }
    if (capability == "stt") {
        return GridRoute.Unavailable(
            "$localGap; API transcription needs an audio file " +
                "upload, which grid_run does not carry yet",
        )
    }
    if (capability == "vision" && !hasImage) {
        return GridRoute.Unavailable(localGap)
    }
    val provider = providers.firstOrNull {
        capability in it.capabilities
    }
    return if (provider != null) {
        GridRoute.Api(provider.name, localGap)
    } else {
        GridRoute.Unavailable(
            "$localGap, and no API provider is configured " +
                "for $capability (add one in Grid → API providers)",
        )
    }
}

/**
 * The llm_batch artifact is a markdown report; for one chat
 * prompt only the response belongs in the tool result. (Same
 * extraction the Grid screen uses for its chat card.)
 */
fun stripLlmBatchReport(raw: String): String {
    val marker = "**Response:**"
    val start = raw.indexOf(marker)
    if (start < 0) return raw.trim()
    val rest = raw.substring(start + marker.length)
    val end = rest.indexOf("\n---")
    return (if (end >= 0) rest.substring(0, end) else rest).trim()
}
