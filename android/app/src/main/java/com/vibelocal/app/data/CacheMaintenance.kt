package com.vibelocal.app.data

import java.io.File
import java.nio.file.Files

/**
 * Conservative cache maintenance.
 *
 * The app itself writes only a few kinds of temporary files into
 * cacheDir: model-import staging, skill-upload staging and camera
 * captures. None of those operations can resume after process death,
 * so leftovers found at process start are orphans and are removed
 * before any UI can create a fresh one.
 *
 * The much larger cache on a heavily used phone is normally the
 * platform GPU shader cache. That cache is valuable: deleting it
 * wholesale would make the next launch / GPU model load recompile
 * shaders and could visibly stutter. We therefore never clear it.
 * Only known Android shader-cache entries that are both stale and
 * above a generous cap are trimmed, oldest first, so the shaders
 * for the current build stay resident.
 */
object CacheMaintenance {

    /** Generous ceiling for known platform shader caches combined. */
    const val SHADER_CACHE_CAP_BYTES: Long = 128L * 1024L * 1024L

    /** Multifile shader entries younger than this are never touched. */
    const val SHADER_ENTRY_MIN_AGE_MS: Long = 24L * 60L * 60L * 1000L

    /**
     * A legacy single-file shader cache cannot be trimmed entry by
     * entry. It is removed only when it alone exceeds the cap and
     * has not been touched for a week, so an active build never
     * pays a full shader recompile for this cleanup.
     */
    const val SINGLE_FILE_SHADER_MIN_AGE_MS: Long =
        7L * 24L * 60L * 60L * 1000L

    private val SHADER_CACHE_NAMES = setOf(
        "com.android.opengl.shaders_cache",
        "com.android.opengl.shaders_cache.multifile",
        "com.android.skia.shaders_cache",
        "com.android.skia.shaders_cache.multifile",
        "com.android.vulkan.shaders_cache",
        "com.android.vulkan.shaders_cache.multifile",
    )

    private data class ShaderEntry(
        val file: File,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val eligibleAtMs: Long,
    )

    /**
     * Removes app-owned temporary files orphaned by a previous
     * process. Call synchronously during Application startup, before
     * activities can start a new import/capture that might reuse a
     * name. Returns bytes removed (best effort).
     */
    fun cleanupOrphanedTempFiles(cacheDir: File): Long {
        var removed = 0L
        val children = runCatching { cacheDir.listFiles() }.getOrNull()
            ?: return 0L
        for (child in children) {
            if (!isRegularFile(child)) continue
            val name = child.name
            val orphan = name.startsWith("import-") ||
                (name.startsWith("skill-upload-") &&
                    (name.endsWith(".zip") || name.endsWith(".skill")))
            if (orphan) removed += deleteCounted(child)
        }

        val cameraDir = File(cacheDir, "camera")
        val captures = runCatching { cameraDir.listFiles() }.getOrNull()
            ?: return removed
        for (capture in captures) {
            if (!isRegularFile(capture)) continue
            val name = capture.name
            val orphan = name == "profile-capture.jpg" ||
                (name.startsWith("camera_") && name.endsWith(".jpg"))
            if (orphan) removed += deleteCounted(capture)
        }
        return removed
    }

    /**
     * Trims known Android shader caches across [roots] (credential
     * and device-protected cache/code-cache directories may both
     * hold them, depending on Android version). Unknown cache
     * contents are never inspected for deletion. Returns bytes
     * removed (best effort).
     */
    fun trimShaderCaches(
        roots: Collection<File>,
        nowMs: Long = System.currentTimeMillis(),
        capBytes: Long = SHADER_CACHE_CAP_BYTES,
    ): Long {
        if (capBytes < 0) return 0L
        val entries = mutableListOf<ShaderEntry>()
        val seenRoots = mutableSetOf<String>()
        for (root in roots) {
            val key = runCatching { root.canonicalPath }.getOrDefault(root.path)
            if (!seenRoots.add(key)) continue
            for (name in SHADER_CACHE_NAMES) {
                val candidate = File(root, name)
                when {
                    isRegularFile(candidate) -> entries += ShaderEntry(
                        file = candidate,
                        sizeBytes = candidate.length().coerceAtLeast(0L),
                        lastModifiedMs = candidate.lastModified(),
                        eligibleAtMs = candidate.lastModified() +
                            SINGLE_FILE_SHADER_MIN_AGE_MS,
                    )
                    candidate.isDirectory && !Files.isSymbolicLink(candidate.toPath()) ->
                        collectShaderEntries(candidate, entries, depth = 0)
                }
            }
        }

        var total = entries.sumOf { it.sizeBytes }
        if (total <= capBytes) return 0L

        var removed = 0L
        val staleOldestFirst = entries
            .filter { it.eligibleAtMs <= nowMs }
            .sortedBy { it.lastModifiedMs }
        for (entry in staleOldestFirst) {
            if (total <= capBytes) break
            val deleted = deleteCounted(entry.file)
            if (deleted > 0L) {
                removed += deleted
                total -= entry.sizeBytes
            }
        }
        return removed
    }

    private fun collectShaderEntries(
        dir: File,
        out: MutableList<ShaderEntry>,
        depth: Int,
    ) {
        if (depth > 4) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            when {
                isRegularFile(child) -> out += ShaderEntry(
                    file = child,
                    sizeBytes = child.length().coerceAtLeast(0L),
                    lastModifiedMs = child.lastModified(),
                    eligibleAtMs = child.lastModified() + SHADER_ENTRY_MIN_AGE_MS,
                )
                child.isDirectory && !Files.isSymbolicLink(child.toPath()) ->
                    collectShaderEntries(child, out, depth + 1)
            }
        }
    }

    private fun isRegularFile(file: File): Boolean =
        file.isFile && !Files.isSymbolicLink(file.toPath())

    private fun deleteCounted(file: File): Long {
        val size = file.length().coerceAtLeast(0L)
        return if (runCatching { file.delete() }.getOrDefault(false)) size else 0L
    }
}
