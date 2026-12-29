package com.vibelocal.app.core

import org.json.JSONObject

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean) {
    if (cond) passed++ else { failed++; println("FAIL: $name") }
}

fun main() {
    val info = JSONObject(
        """
        {
          "path": "/storage/emulated/0/Vibe Chat/Chat models/qwen3.gguf",
          "architecture": "qwen3",
          "name": "Qwen3",
          "quant": "Q3_K_S",
          "tensor_count": 2,
          "metadata_kv_count": 3,
          "is_moe": false,
          "file_size_bytes": 123,
          "kv": {
            "general.architecture": "qwen3",
            "tokenizer.chat_template": "line one\nline | two",
            "qwen3.context_length": 40960
          },
          "ram": [{"ctx": 4096, "weights_mb": 900.0,
                   "kv_cache_mb": 10.0, "compute_mb": 20.0,
                   "total_mb": 930.0}],
          "tensors": [
            {"name": "token_embd.weight", "dims": [1024, 151936],
             "ty": 10, "offset": 0},
            {"name": "output.weight", "dims": [1024, 151936],
             "ty": 10, "offset": 100}
          ]
        }
        """.trimIndent(),
    )
    val json = renderInspectExport("qwen3.gguf", info, InspectExportFormat.JSON)
    check("json is full and parseable",
        JSONObject(json).optString("architecture") == "qwen3")
    val txt = renderInspectExport("qwen3.gguf", info, InspectExportFormat.TXT)
    check("txt summary", "architecture: qwen3" in txt)
    check("txt metadata sorted",
        txt.indexOf("general.architecture") <
            txt.indexOf("qwen3.context_length"))
    check("txt long value block", "  line | two" in txt)
    check("txt tensors", "token_embd.weight | 1024 x 151936" in txt)
    val md = renderInspectExport("qwen3.gguf", info, InspectExportFormat.MD)
    check("md title", md.startsWith("# qwen3.gguf"))
    check("md summary table", "| `architecture` | qwen3 |" in md)
    check("md long value fenced", "### `tokenizer.chat_template`" in md)
    check("md ram table", "| 4096 | 900 | 10 | 20 | 930 |" in md ||
        "| 4096 | 900.0 | 10.0 | 20.0 | 930.0 |" in md)
    check("md tensors", "## Tensors (2)" in md)
    check("stem", inspectExportStem("qwen3-1.7b.gguf") ==
        "qwen3-1.7b-inspect")
    check("stem sanitised",
        inspectExportStem("a/b:c.gguf") == "a_b_c-inspect")
    println("inspect-export: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
