package com.vibelocal.app.core

import java.io.File
import java.nio.file.Files

/**
 * Bounded scan for the Files connector. Kept Android-free so
 * android/tools/connector-logic-test can check it standalone.
 *
 * The connector promises Download and Documents only, so the
 * scan is confined to exactly the roots it is handed:
 * symlinks that resolve outside a root are never followed or
 * listed, and the walk stops at a file-count, result-count,
 * depth and time budget so a huge folder cannot hang the
 * tool loop. Directory entries are streamed, not listed into
 * memory whole.
 */
data class FileScanResult(
    val files: List<File>,
    val scanned: Int,
    /** True when a budget stopped the walk before it finished:
     * more matches may exist than [files] shows. */
    val truncated: Boolean,
)

/** Canonical form of [roots] that exist as directories. */
fun canonicalRoots(roots: List<File>): List<File> =
    roots.mapNotNull { root ->
        runCatching { root.canonicalFile }.getOrNull()
            ?.takeIf { it.isDirectory }
    }.distinctBy { it.path }

/**
 * True when [file]'s canonical path is one of [canonicalRoots]
 * or inside one. Canonicalising resolves `..` and symlinks,
 * so a link inside Download pointing at the rest of the
 * phone does not pass.
 */
fun isUnderRoots(file: File, canonicalRoots: List<File>): Boolean {
    val path = runCatching { file.canonicalPath }.getOrNull()
        ?: return false
    return canonicalRoots.any { root ->
        path == root.path ||
            path.startsWith(root.path + File.separator)
    }
}

fun scanFiles(
    roots: List<File>,
    query: String,
    maxScanned: Int,
    maxFound: Int,
    maxDepth: Int,
    deadlineMs: Long,
    nowMs: () -> Long = System::currentTimeMillis,
): FileScanResult {
    val canonical = canonicalRoots(roots)
    val needle = query.lowercase()
    val found = mutableListOf<File>()
    var scanned = 0
    var truncated = false
    // Canonical dirs already queued: a symlink cycle inside a
    // root must not loop the walk (the budgets would stop it
    // anyway, but only after wasting the whole scan).
    val visited = canonical.map { it.path }.toMutableSet()
    val queue = ArrayDeque(canonical.map { it to 0 })
    while (queue.isNotEmpty() && !truncated) {
        val (dir, depth) = queue.removeFirst()
        val stream = runCatching {
            Files.newDirectoryStream(dir.toPath())
        }.getOrNull() ?: continue
        stream.use { entries ->
            val iterator = entries.iterator()
            while (iterator.hasNext()) {
                if (scanned >= maxScanned ||
                    found.size >= maxFound ||
                    (scanned % 64 == 0 && nowMs() >= deadlineMs)
                ) {
                    truncated = true
                    break
                }
                val entry = iterator.next().toFile()
                scanned++
                // Only a symlink can escape the roots: every
                // directory descended into is canonical and
                // verified, so plain entries are inside by
                // construction.
                val escapes = Files.isSymbolicLink(entry.toPath()) &&
                    !isUnderRoots(entry, canonical)
                if (escapes) continue
                if (entry.isDirectory) {
                    if (depth < maxDepth) {
                        val real = runCatching {
                            entry.canonicalFile
                        }.getOrNull() ?: continue
                        if (visited.add(real.path)) {
                            queue.addLast(real to depth + 1)
                        }
                    }
                } else if (entry.isFile &&
                    (needle.isBlank() ||
                        needle in entry.name.lowercase())
                ) {
                    found += entry
                }
            }
        }
    }
    return FileScanResult(found, scanned, truncated)
}
