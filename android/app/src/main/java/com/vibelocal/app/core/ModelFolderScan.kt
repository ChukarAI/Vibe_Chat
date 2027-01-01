package com.vibelocal.app.core

import java.io.File

/**
 * Bounded folder scanning for the models folder (pure java.io,
 * no Android dependency, so it is standalone-testable).
 *
 * The friendly category folders are only an identification
 * hint, so a model file is found wherever a person plausibly
 * put it: the priority category folders first (friendly name
 * before legacy names), then the models root, then the other
 * category folders, then nested subfolders — a quant folder
 * inside "Chat models", an author folder at the root — up to
 * [MAX_NESTED_DEPTH] levels below a category/root folder.
 * The scan is bounded ([MAX_DIRS] directories,
 * [MAX_ENTRIES_PER_DIR] entries each, hidden folders skipped,
 * symlink loops cut by canonical-path dedupe) so a huge or
 * pathological tree on a USB drive cannot turn a refresh into
 * an unbounded walk.
 *
 * Priority order is the shadow rule: on a name clash the
 * earlier directory wins, exactly as the flat scan behaved
 * before nesting existed.
 */
object ModelFolderScan {

    const val MAX_DIRS = 256
    const val MAX_ENTRIES_PER_DIR = 4096
    const val MAX_NESTED_DEPTH = 2

    /**
     * One directory to scan, with its path relative to the root.
     * [children] is the listing already taken while discovering
     * nested folders, when there is one — reusing it halves the
     * directory listings on slow USB mounts.
     */
    data class ScanDir(
        val dir: File,
        val relativePath: String,
        val children: List<File>? = null,
    )

    /**
     * [dirs] in priority order; [incomplete] when an existing
     * directory could not be listed (permission/mount), so the
     * caller can fall back to SAF for the missing part instead
     * of treating the partial listing as the whole truth.
     */
    data class ScanResult(
        val dirs: List<ScanDir>,
        val incomplete: Boolean,
    )

    data class DeleteResult(
        val deletedAny: Boolean,
        /** Matching copies still present after the attempt. */
        val remaining: Int,
    )


    private val nonChatTopFolders = setOf(
        "text to speech", "voice", "tts",
        "speech to text", "stt",
        "image generation", "image-generation",
        "video generation", "video-generation", "video",
    )

    private val speechToTextNameTokens = listOf(
        "whisper", "parakeet", "moonshine", "sensevoice",
        "sense-voice", "wav2vec", "speech-to-text",
        "speech_to_text", "conformer-asr", "conformer_asr",
    )

    /**
     * True when a discovered model belongs in the top chat
     * picker. The scan deliberately finds GGUFs in every
     * category folder (a file put in the wrong place still
     * lists in Hub), but an STT/TTS/image/video model is not
     * a chat model and must not sit in the chat picker
     * (user, 2027-01-01). Chat/Vision folders, the root and
     * author folders stay; a recognisable speech-to-text
     * filename and a lone mmproj projector stay out wherever
     * they were dropped.
     */
    fun isChatPickerModel(
        relativePath: String,
        filename: String,
    ): Boolean {
        val top = relativePath.replace('\\', '/')
            .substringBefore('/').trim().lowercase()
        if (top in nonChatTopFolders) return false
        val name = filename.lowercase()
        if ("mmproj" in name) return false
        if (speechToTextNameTokens.any { it in name }) return false
        val stem = name.removeSuffix(".gguf").removeSuffix(".sdt")
        if (stem.split('-', '_', '.', ' ').any { it == "stt" }) {
            return false
        }
        return true
    }

    /**
     * Directories to scan under [root]. [priorityFolders] and
     * [otherFolders] are folder names (or relative paths such
     * as "voice/stt") directly under the root, in priority
     * order. With [includeRootAndTopLevel] the root itself and
     * nested folders under it are scanned too (GGUF models);
     * without it only the named folders and their nested
     * subfolders are (voice/STT, where a stray file at the
     * root is not a voice).
     */
    fun scanDirs(
        root: File,
        priorityFolders: List<String>,
        otherFolders: List<String> = emptyList(),
        includeRootAndTopLevel: Boolean = true,
        maxDirs: Int = MAX_DIRS,
        maxNestedDepth: Int = MAX_NESTED_DEPTH,
    ): ScanResult {
        if (!root.isDirectory) return ScanResult(emptyList(), false)
        val dirs = mutableListOf<ScanDir>()
        val seen = mutableSetOf<String>()
        val childrenByCanonical = mutableMapOf<String, List<File>>()
        var incomplete = false

        fun canonical(file: File): String =
            runCatching { file.canonicalPath }
                .getOrDefault(file.absolutePath)

        fun add(dir: File, relativePath: String): Boolean {
            if (dirs.size >= maxDirs) return false
            if (!dir.isDirectory) return false
            if (!seen.add(canonical(dir))) return false
            dirs += ScanDir(dir, relativePath)
            return true
        }

        val namedFolders = priorityFolders + otherFolders
        for (folder in priorityFolders) {
            add(File(root, folder), folder)
        }
        if (includeRootAndTopLevel) add(root, "")
        for (folder in otherFolders) {
            add(File(root, folder), folder)
        }

        // Nested folders, breadth-first so shallower (more
        // plausible) locations win name clashes over deeper
        // ones. Seeds: every named folder, plus — for GGUF —
        // the root's other top-level folders.
        data class Seed(val dir: File, val relativePath: String, val depth: Int)
        val queue = ArrayDeque<Seed>()
        for (folder in namedFolders) {
            val dir = File(root, folder)
            if (dir.isDirectory) queue += Seed(dir, folder, 0)
        }
        if (includeRootAndTopLevel) {
            val rootChildren = listChildren(root)
            if (rootChildren == null) {
                incomplete = true
            } else {
                childrenByCanonical[canonical(root)] = rootChildren
                for (child in rootChildren) {
                    if (!child.isDirectory) continue
                    if (child.name.startsWith(".")) continue
                    if (child.name in namedFolders) continue
                    // Top-level author/quant folder: scan it,
                    // then its subfolders up to the depth cap.
                    if (add(child, child.name)) {
                        queue += Seed(child, child.name, 1)
                    }
                }
            }
        }
        while (queue.isNotEmpty() && dirs.size < maxDirs) {
            val seed = queue.removeFirst()
            if (seed.depth >= maxNestedDepth) continue
            val children = listChildren(seed.dir)
            if (children == null) {
                incomplete = true
                continue
            }
            childrenByCanonical[canonical(seed.dir)] = children
            for (child in children) {
                if (!child.isDirectory) continue
                if (child.name.startsWith(".")) continue
                val relative = "${seed.relativePath}/${child.name}"
                if (add(child, relative)) {
                    queue += Seed(child, relative, seed.depth + 1)
                }
                if (dirs.size >= maxDirs) break
            }
        }
        return ScanResult(
            dirs.map { scanDir ->
                scanDir.copy(
                    children = childrenByCanonical[
                        canonical(scanDir.dir)
                    ],
                )
            },
            incomplete,
        )
    }

    /**
     * Files directly inside [dir] with [extension] (with dot,
     * case-insensitive), name-sorted. Null when the directory
     * exists but cannot be listed — the incomplete signal.
     */
    fun filesIn(dir: File, extension: String): List<File>? {
        if (!dir.isDirectory) return emptyList()
        val children = listChildren(dir) ?: return null
        return children
            .filter {
                it.isFile && it.name.endsWith(extension, ignoreCase = true)
            }
            .sortedBy { it.name.lowercase() }
    }

    /** [filesIn] reusing the scan's cached listing when present. */
    fun filesIn(scanDir: ScanDir, extension: String): List<File>? {
        val children = scanDir.children
            ?: return filesIn(scanDir.dir, extension)
        return children
            .filter {
                it.isFile && it.name.endsWith(extension, ignoreCase = true)
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun listChildren(dir: File): List<File>? {
        val children = runCatching { dir.listFiles() }.getOrNull()
            ?: return null
        return children
            .sortedBy { it.name.lowercase() }
            .take(MAX_ENTRIES_PER_DIR)
    }

    /**
     * Every copy of [filename] (case-insensitive — listing
     * dedupes by lowercase name, so a case variant shadows
     * just the same) in the scanned directories, priority
     * order first.
     */
    fun findCopies(
        root: File,
        priorityFolders: List<String>,
        otherFolders: List<String>,
        filename: String,
    ): List<File> {
        val scan = scanDirs(root, priorityFolders, otherFolders)
        val copies = mutableListOf<File>()
        for (scanDir in scan.dirs) {
            val children = scanDir.children
                ?: listChildren(scanDir.dir) ?: continue
            for (child in children) {
                if (child.isFile &&
                    child.name.equals(filename, ignoreCase = true)
                ) {
                    copies += child
                }
            }
        }
        return copies
    }

    /**
     * Deletes every copy of [filename] except [excludePaths]
     * (canonical paths — the freshly imported file). Deleting
     * only the visible copy left shadow copies in legacy,
     * top-level, other-category or nested folders to resurface
     * in the list as if the delete had not happened.
     */
    fun deleteCopies(
        root: File,
        priorityFolders: List<String>,
        otherFolders: List<String>,
        filename: String,
        excludePaths: Set<String> = emptySet(),
    ): DeleteResult {
        var deletedAny = false
        var remaining = 0
        for (copy in findCopies(root, priorityFolders, otherFolders, filename)) {
            val canonical = runCatching { copy.canonicalPath }
                .getOrDefault(copy.absolutePath)
            if (canonical in excludePaths) continue
            if (copy.delete() || !copy.exists()) {
                deletedAny = true
            } else {
                remaining++
            }
        }
        return DeleteResult(deletedAny, remaining)
    }
}
