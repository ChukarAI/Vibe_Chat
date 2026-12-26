package com.vibelocal.app.core

/**
 * The on-device tool-call protocol, pure Kotlin so it can be
 * checked standalone (android/tools/tool-call-test).
 *
 * Local models have no uniform native function-calling shape
 * across llama.cpp / bitnet.cpp / the builtin fallback, so the
 * app teaches one strict marker in the system prompt and runs
 * the loop itself:
 *
 *   <tool_call>{"tool":"gallery_search","arguments":{"query":"beach","limit":10}}</tool_call>
 *
 * The reply must be exactly that block and nothing else. The
 * parser is fail-closed: prose around the marker, an unknown
 * tool, or malformed JSON is not a tool call — the text stands
 * as the reply. Arguments are a flat object of strings,
 * numbers and booleans; anything nested is rejected.
 */
data class ToolCall(
    val tool: String,
    val arguments: Map<String, String>,
) {
    fun stringArg(name: String): String? =
        arguments[name]?.takeIf { it.isNotBlank() }

    fun intArg(name: String, default: Int, range: IntRange): Int =
        (arguments[name]?.toIntOrNull() ?: default).coerceIn(range)
}

/** One tool the model may call, as advertised in the prompt. */
data class ToolSpec(
    val name: String,
    val description: String,
    val argumentsHint: String,
)

fun parseToolCall(content: String, allowedTools: Set<String>): ToolCall? {
    // Small models often add a short sentence or a code fence
    // around the block despite the instruction. One single
    // block anywhere in the reply still counts; two blocks or
    // an unknown tool stay refused.
    val openAt = content.indexOf(TOOL_CALL_OPEN)
    val closeAt = content.indexOf(TOOL_CALL_CLOSE)
    if (openAt < 0 || closeAt <= openAt ||
        content.indexOf(TOOL_CALL_OPEN, openAt + 1) >= 0
    ) {
        return null
    }
    val body = content
        .substring(openAt + TOOL_CALL_OPEN.length, closeAt)
        .trim()
        .removePrefix("```json").removePrefix("```")
        .removeSuffix("```")
        .trim()
    val tool = TOOL_NAME.find(body)?.groupValues?.get(1) ?: return null
    if (tool !in allowedTools) return null
    val argsBody = argumentsObject(body) ?: return null
    val arguments = mutableMapOf<String, String>()
    var rest = argsBody.trim()
    while (rest.isNotEmpty()) {
        val match = ARG_PAIR.find(rest) ?: return null
        if (match.range.first != 0) return null
        val key = match.groupValues[1]
        val rawValue = match.groupValues[2]
        arguments[key] = if (rawValue.startsWith("\"")) {
            unescapeJsonString(rawValue.drop(1).dropLast(1))
        } else {
            rawValue
        }
        rest = rest.substring(match.range.last + 1).trim()
        if (rest.startsWith(",")) {
            rest = rest.drop(1).trim()
            if (rest.isEmpty()) return null
        } else if (rest.isNotEmpty()) {
            return null
        }
    }
    return ToolCall(tool, arguments)
}

/**
 * True when the whole reply is a tool-call block, parseable or
 * not. A hallucinated/unknown/malformed block is machinery the
 * user must never see stored as the reply, even though
 * [parseToolCall] rightly refuses to execute it.
 */
fun isToolCallWrapper(content: String): Boolean {
    return TOOL_CALL_OPEN in content &&
        TOOL_CALL_CLOSE in content
}

/** True while [text] could still become a tool call (streaming). */
fun looksLikeToolCallStart(text: String): Boolean {
    val t = text.trimStart()
    return TOOL_CALL_OPEN.startsWith(t) || t.startsWith(TOOL_CALL_OPEN)
}

/** The system-prompt block teaching the protocol. */
fun toolPrompt(tools: List<ToolSpec>): String = buildString {
    append(
        "Only for this request, these phone tools are " +
            "relevant and available. Use one only if the " +
            "request needs its real data or action; do not " +
            "mention tools, connectors or access otherwise:\n",
    )
    for (tool in tools) {
        append("- ${tool.name}: ${tool.description} ")
        append("Arguments: ${tool.argumentsHint}\n")
    }
    append(
        "To call a tool, reply with EXACTLY one block and " +
            "nothing else, no explanation before or after:\n",
    )
    append(
        "<tool_call>{\"tool\":\"<name>\",\"arguments\":{...}}</tool_call>\n",
    )
    append(
        "The tool result will come back in the next message; " +
            "then answer the user from it. Never invent tool " +
            "results. If no tool is needed, answer normally " +
            "without the block.",
    )
}

const val TOOL_CALL_OPEN = "<tool_call>"
const val TOOL_CALL_CLOSE = "</tool_call>"

private val TOOL_NAME = Regex(""""tool"\s*:\s*"([a-z_]+)"""")
private val ARG_PAIR = Regex(
    """"([a-z_]+)"\s*:\s*("(?:[^"\\]|\\.)*"|-?\d+(?:\.\d+)?|true|false)""",
)

/** The balanced `{...}` after `"arguments":`, or null. */
private fun argumentsObject(body: String): String? {
    val keyAt = body.indexOf("\"arguments\"")
    if (keyAt < 0) return ""
    val open = body.indexOf('{', keyAt)
    if (open < 0) return null
    var depth = 0
    var inString = false
    var i = open
    while (i < body.length) {
        val ch = body[i]
        when {
            inString && ch == '\\' -> i++
            ch == '"' -> inString = !inString
            !inString && ch == '{' -> depth++
            !inString && ch == '}' -> {
                depth--
                if (depth == 0) return body.substring(open + 1, i)
            }
        }
        i++
    }
    return null
}

private fun unescapeJsonString(s: String): String = buildString {
    var i = 0
    while (i < s.length) {
        if (s[i] == '\\' && i + 1 < s.length) {
            when (s[i + 1]) {
                'n' -> append('\n')
                't' -> append('\t')
                'r' -> append('\r')
                'b' -> append('\b')
                'f' -> append('\u000C')
                'u' -> {
                    // JSON unicode escape: models emit these for
                    // non-ASCII names; dropping the backslash
                    // alone would search for "u00e4" literally.
                    val hex = s.substring(i + 2, minOf(i + 6, s.length))
                    val code = hex.takeIf { it.length == 4 }
                        ?.toIntOrNull(16)
                    if (code != null) {
                        append(code.toChar())
                        i += 6
                        continue
                    }
                    append('u')
                }
                else -> append(s[i + 1])
            }
            i += 2
        } else {
            append(s[i])
            i++
        }
    }
}
