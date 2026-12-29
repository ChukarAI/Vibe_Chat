package com.vibelocal.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Formats offered by the model Inspect dialog. */
enum class InspectExportFormat(
    val extension: String,
    val mimeType: String,
) {
    JSON("json", "application/json"),
    TXT("txt", "text/plain"),
    MD("md", "text/markdown"),
}

/**
 * Renders one GGUF inspection for export. JSON is the full,
 * untruncated inspection; TXT and MD are the tidy reading
 * forms: summary first, metadata sorted by key, RAM estimates,
 * then tensors. Long or multi-line values (a chat template,
 * a token list) keep their full text in their own block
 * instead of breaking a table row.
 */
fun renderInspectExport(
    modelName: String,
    info: JSONObject,
    format: InspectExportFormat,
): String = when (format) {
    InspectExportFormat.JSON -> info.toString(2) + "\n"
    InspectExportFormat.TXT -> renderInspectTxt(modelName, info)
    InspectExportFormat.MD -> renderInspectMd(modelName, info)
}

/** File stem for an export: the model name without `.gguf`. */
fun inspectExportStem(modelName: String): String {
    val stem = modelName
        .removeSuffix(".gguf")
        .removeSuffix(".GGUF")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .trim('.')
    return (stem.ifBlank { "model" }) + "-inspect"
}

private val SUMMARY_FIELDS = listOf(
    "path",
    "architecture",
    "name",
    "organization",
    "quant",
    "file_type",
    "version",
    "tensor_count",
    "metadata_kv_count",
    "context_length",
    "block_count",
    "embedding_length",
    "head_count",
    "head_count_kv",
    "expert_count",
    "expert_used_count",
    "is_moe",
    "file_size_bytes",
    "data_offset",
)

private fun summaryEntries(info: JSONObject): List<Pair<String, String>> =
    SUMMARY_FIELDS.mapNotNull { key ->
        if (!info.has(key) || info.isNull(key)) {
            null
        } else {
            key to formatValue(info.opt(key))
        }
    }

private fun metadataEntries(info: JSONObject): List<Pair<String, String>> {
    val kv = info.optJSONObject("kv") ?: return emptyList()
    val keys = buildList {
        val iterator = kv.keys()
        while (iterator.hasNext()) add(iterator.next())
    }.sorted()
    return keys.map { key -> key to formatValue(kv.opt(key)) }
}

private fun ramRows(info: JSONObject): List<List<String>> {
    val ram = info.optJSONArray("ram") ?: return emptyList()
    return buildList {
        for (i in 0 until ram.length()) {
            val row = ram.optJSONObject(i) ?: continue
            add(
                listOf(
                    formatValue(row.opt("ctx")),
                    formatValue(row.opt("weights_mb")),
                    formatValue(row.opt("kv_cache_mb")),
                    formatValue(row.opt("compute_mb")),
                    formatValue(row.opt("total_mb")),
                ),
            )
        }
    }
}

private fun tensorRows(info: JSONObject): List<List<String>> {
    val tensors = info.optJSONArray("tensors") ?: return emptyList()
    return buildList {
        for (i in 0 until tensors.length()) {
            val tensor = tensors.optJSONObject(i) ?: continue
            val dims = tensor.optJSONArray("dims")
            val dimsText = if (dims == null) {
                ""
            } else {
                buildList {
                    for (d in 0 until dims.length()) {
                        add(formatValue(dims.opt(d)))
                    }
                }.joinToString(" x ")
            }
            add(
                listOf(
                    tensor.optString("name"),
                    dimsText,
                    formatValue(tensor.opt("ty")),
                    formatValue(tensor.opt("offset")),
                ),
            )
        }
    }
}

private fun formatValue(value: Any?): String = when (value) {
    null, JSONObject.NULL -> ""
    is JSONArray -> buildList {
        for (i in 0 until value.length()) {
            add(formatValue(value.opt(i)))
        }
    }.joinToString(", ")
    is JSONObject -> value.toString()
    else -> value.toString()
}

private fun isLongValue(value: String): Boolean =
    value.length > 120 || value.contains('\n')

private fun renderInspectTxt(modelName: String, info: JSONObject): String =
    buildString {
        appendLine(modelName)
        appendLine("=".repeat(modelName.length.coerceAtLeast(1)))
        appendLine()
        appendLine("Summary")
        appendLine("-------")
        for ((key, value) in summaryEntries(info)) {
            appendLine("$key: $value")
        }
        val metadata = metadataEntries(info)
        if (metadata.isNotEmpty()) {
            appendLine()
            appendLine("Metadata")
            appendLine("--------")
            for ((key, value) in metadata) {
                if (isLongValue(value)) {
                    appendLine("$key:")
                    value.lineSequence().forEach { appendLine("  $it") }
                } else {
                    appendLine("$key: $value")
                }
            }
        }
        val ram = ramRows(info)
        if (ram.isNotEmpty()) {
            appendLine()
            appendLine("RAM estimate (MB)")
            appendLine("-----------------")
            appendLine("ctx | weights | kv_cache | compute | total")
            for (row in ram) appendLine(row.joinToString(" | "))
        }
        val tensors = tensorRows(info)
        if (tensors.isNotEmpty()) {
            appendLine()
            appendLine("Tensors (${tensors.size})")
            appendLine("-------")
            appendLine("name | dims | type | offset")
            for (row in tensors) appendLine(row.joinToString(" | "))
        }
    }

private fun mdCell(value: String): String =
    value.replace("|", "\\|").replace("\n", "<br>")

private fun renderInspectMd(modelName: String, info: JSONObject): String =
    buildString {
        appendLine("# $modelName")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| Field | Value |")
        appendLine("| --- | --- |")
        for ((key, value) in summaryEntries(info)) {
            appendLine("| `${mdCell(key)}` | ${mdCell(value)} |")
        }
        val metadata = metadataEntries(info)
        if (metadata.isNotEmpty()) {
            appendLine()
            appendLine("## Metadata")
            appendLine()
            appendLine("| Key | Value |")
            appendLine("| --- | --- |")
            val longValues = mutableListOf<Pair<String, String>>()
            for ((key, value) in metadata) {
                if (isLongValue(value)) {
                    longValues += key to value
                    appendLine("| `${mdCell(key)}` | _see below_ |")
                } else {
                    appendLine("| `${mdCell(key)}` | ${mdCell(value)} |")
                }
            }
            for ((key, value) in longValues) {
                appendLine()
                appendLine("### `$key`")
                appendLine()
                appendLine("```text")
                appendLine(value.replace("```", "` ` `"))
                appendLine("```")
            }
        }
        val ram = ramRows(info)
        if (ram.isNotEmpty()) {
            appendLine()
            appendLine("## RAM estimate (MB)")
            appendLine()
            appendLine("| Context | Weights | KV cache | Compute | Total |")
            appendLine("| ---: | ---: | ---: | ---: | ---: |")
            for (row in ram) {
                appendLine("| ${row.joinToString(" | ") { mdCell(it) }} |")
            }
        }
        val tensors = tensorRows(info)
        if (tensors.isNotEmpty()) {
            appendLine()
            appendLine("## Tensors (${tensors.size})")
            appendLine()
            appendLine("| Name | Dims | Type | Offset |")
            appendLine("| --- | --- | ---: | ---: |")
            for (row in tensors) {
                appendLine("| ${row.joinToString(" | ") { mdCell(it) }} |")
            }
        }
    }
