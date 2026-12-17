package com.vibelocal.app.data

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

private fun write(root: File, relative: String, bytes: Int, modifiedMs: Long): File {
    val file = File(root, relative)
    file.parentFile?.mkdirs()
    file.writeBytes(ByteArray(bytes))
    check("mtime set for $relative", file.setLastModified(modifiedMs))
    return file
}

fun main() {
    val root = Files.createTempDirectory("vibe-cache-test").toFile()
    try {
        val now = 1_800_000_000_000L
        val hour = 60L * 60L * 1000L
        val day = 24L * hour

        // Orphaned app temp files go; unknown cache content stays.
        val importTemp = write(root, "import-model.gguf", 100, now)
        val skillTemp = write(root, "skill-upload-1.zip", 50, now)
        val cameraTemp = write(root, "camera/camera_1.jpg", 40, now)
        val profileTemp = write(root, "camera/profile-capture.jpg", 30, now)
        val unknown = write(root, "unknown.bin", 20, now)
        val unknownCamera = write(root, "camera/keep.jpg", 10, now)
        val removedTemps = CacheMaintenance.cleanupOrphanedTempFiles(root)
        check("temp bytes counted", removedTemps == 220L)
        check("import temp removed", !importTemp.exists())
        check("skill temp removed", !skillTemp.exists())
        check("camera temp removed", !cameraTemp.exists())
        check("profile temp removed", !profileTemp.exists())
        check("unknown cache kept", unknown.exists())
        check("unknown camera file kept", unknownCamera.exists())

        // Shader trim: over cap, oldest stale entries go first;
        // recent entries (current build) are never touched.
        val shaderDir = "com.android.opengl.shaders_cache.multifile"
        val oldest = write(root, "$shaderDir/oldest", 60, now - 3 * day)
        val old = write(root, "$shaderDir/old", 60, now - 2 * day)
        val recent = write(root, "$shaderDir/recent", 60, now - hour)
        val removedShader = CacheMaintenance.trimShaderCaches(
            listOf(root, root),
            nowMs = now,
            capBytes = 100,
        )
        check("shader bytes counted once", removedShader == 120L)
        check("oldest shader removed", !oldest.exists())
        check("old shader removed", !old.exists())
        check("recent shader kept", recent.exists())

        // Under cap: nothing is touched, however old.
        val ancient = write(root, "$shaderDir/ancient", 10, now - 30 * day)
        check(
            "under cap removes nothing",
            CacheMaintenance.trimShaderCaches(
                listOf(root),
                nowMs = now,
                capBytes = 100,
            ) == 0L && ancient.exists(),
        )

        // Legacy single-file cache: only after a week untouched.
        val single = write(
            root,
            "com.android.skia.shaders_cache",
            200,
            now - 2 * day,
        )
        check(
            "recent single-file cache kept",
            CacheMaintenance.trimShaderCaches(
                listOf(root),
                nowMs = now,
                capBytes = 100,
            ) == 10L && single.exists() && !ancient.exists(),
        )
        check("single mtime aged", single.setLastModified(now - 8 * day))
        check(
            "stale single-file cache removed",
            CacheMaintenance.trimShaderCaches(
                listOf(root),
                nowMs = now,
                capBytes = 100,
            ) == 200L && !single.exists(),
        )
        check("recent multifile still kept", recent.exists())
    } finally {
        root.deleteRecursively()
    }
    println("cache-maintenance: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
