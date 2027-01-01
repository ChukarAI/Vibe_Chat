package com.vibelocal.app.core

// Standalone check for core/ModelFolderScan.kt: priority order,
// nested/other-category discovery, bounds, and all-copies delete.

import java.io.File
import java.nio.file.Files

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

private fun touch(root: File, relative: String): File {
    val file = File(root, relative)
    file.parentFile?.mkdirs()
    file.writeText("x")
    return file
}

fun main() {
    val root = Files.createTempDirectory("vibe-scan-test").toFile()
    try {
        val priority = listOf("Chat models", "llm", "Vision models", "vlm")
        val other = listOf("Text to speech", "Speech to text")

        touch(root, "Chat models/model.gguf")
        touch(root, "llm/model.gguf")
        touch(root, "model.gguf")
        touch(root, "Text to speech/model.gguf")
        touch(root, "Chat models/Qwen/nested.gguf")
        touch(root, "AuthorFolder/deep.gguf")
        touch(root, "AuthorFolder/sub/deeper.gguf")
        touch(root, "AuthorFolder/sub/sub2/too-deep.gguf")
        touch(root, ".hidden/secret.gguf")
        touch(root, "Chat models/notes.txt")

        val scan = ModelFolderScan.scanDirs(root, priority, other)
        val relatives = scan.dirs.map { it.relativePath }
        check(
            "priority before root before other",
            relatives.indexOf("Chat models") <
                relatives.indexOf("") &&
                relatives.indexOf("") <
                    relatives.indexOf("Text to speech"),
        )
        check("nested category folder scanned", "Chat models/Qwen" in relatives)
        check("top-level author folder scanned", "AuthorFolder" in relatives)
        check(
            "author subfolder scanned",
            "AuthorFolder/sub" in relatives,
        )
        check(
            "too-deep folder not scanned",
            "AuthorFolder/sub/sub2" !in relatives,
        )
        check("hidden folder skipped", relatives.none { it.contains(".hidden") })
        check("scan complete", !scan.incomplete)

        // Shadow copies: every copy is found, priority first.
        val copies = ModelFolderScan.findCopies(
            root, priority, other, "MODEL.GGUF",
        )
        check("all shadow copies found", copies.size == 4)
        check(
            "friendly copy first",
            copies.first().parentFile?.name == "Chat models",
        )

        // Delete removes every copy, not just the visible one.
        val deleted = ModelFolderScan.deleteCopies(
            root, priority, other, "model.gguf",
        )
        check("delete reported", deleted.deletedAny)
        check("no copies remain", deleted.remaining == 0)
        check(
            "rescan finds none",
            ModelFolderScan.findCopies(
                root, priority, other, "model.gguf",
            ).isEmpty(),
        )

        // Import cleanup keeps the excluded fresh copy.
        val fresh = touch(root, "Chat models/fresh.gguf")
        touch(root, "llm/FRESH.gguf")
        touch(root, "fresh.gguf")
        val cleaned = ModelFolderScan.deleteCopies(
            root, priority, other, "fresh.gguf",
            excludePaths = setOf(fresh.canonicalPath),
        )
        check("cleanup deleted shadows", cleaned.deletedAny)
        check("fresh copy kept", fresh.exists())
        check(
            "only fresh remains",
            ModelFolderScan.findCopies(
                root, priority, other, "fresh.gguf",
            ).size == 1,
        )

        // Bounds: maxDirs caps the walk.
        val bounded = ModelFolderScan.scanDirs(
            root, priority, other, maxDirs = 3,
        )
        check("maxDirs honoured", bounded.dirs.size == 3)

        // Voice-style scan: named folders + nested, no root.
        touch(root, "Text to speech/voice.onnx")
        touch(root, "voice.onnx")
        val voiceScan = ModelFolderScan.scanDirs(
            root,
            listOf("Text to speech"),
            includeRootAndTopLevel = false,
        )
        check(
            "root excluded for voice scan",
            "" !in voiceScan.dirs.map { it.relativePath },
        )
    } finally {
        root.deleteRecursively()
    }

    // Top chat picker: chat/vision/root/author models in,
    // STT/TTS/image/video category models out.
    check(
        "chat folder model in picker",
        ModelFolderScan.isChatPickerModel(
            "Chat models", "qwen3-1.7b.gguf",
        ),
    )
    check(
        "vision folder model in picker",
        ModelFolderScan.isChatPickerModel(
            "Vision models", "lfm3-omni.gguf",
        ),
    )
    check(
        "root model in picker",
        ModelFolderScan.isChatPickerModel("", "model.gguf"),
    )
    check(
        "stt folder model out of picker",
        !ModelFolderScan.isChatPickerModel(
            "Speech to text", "parakeet.gguf",
        ),
    )
    check(
        "legacy stt folder model out of picker",
        !ModelFolderScan.isChatPickerModel(
            "stt", "model.gguf",
        ),
    )
    check(
        "nested stt folder model out of picker",
        !ModelFolderScan.isChatPickerModel(
            "Speech to text/small", "model.gguf",
        ),
    )
    check(
        "tts folder model out of picker",
        !ModelFolderScan.isChatPickerModel(
            "Text to speech", "voice.gguf",
        ),
    )
    check(
        "whisper filename out of picker anywhere",
        !ModelFolderScan.isChatPickerModel(
            "Chat models", "ggml-whisper-small.gguf",
        ),
    )
    check(
        "mmproj projector out of picker",
        !ModelFolderScan.isChatPickerModel(
            "Vision models", "mmproj-lfm3.gguf",
        ),
    )
    check(
        "tucy sdt in picker",
        ModelFolderScan.isChatPickerModel(
            "Chat models", "tucy_next_final_rans.sdt",
        ),
    )

    println("ModelFolderScanTest: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
