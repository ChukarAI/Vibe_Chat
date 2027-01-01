package com.vibelocal.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.ModelFolderScan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

/**
 * Resolves the Vibe Chat data directory and the models folder.
 *
 * Data dir — default: context.filesDir/vibe_data (internal, always
 * writable). Optional: a user-chosen USB OTG root via Storage Access
 * Framework with a persisted URI permission. Java-side I/O then goes
 * through DocumentFile; the native engine receives the derived
 * /storage/<volume> filesystem path.
 *
 * Models folder — where downloaded and manually added model files
 * live, resolved by [modelsFolderInfo] in this precedence (highest
 * first):
 *   1. A user-picked custom folder (SAF tree, [AppPrefs.modelsFolderUri]).
 *      The picked folder IS the models folder: models live directly in
 *      it. The picker exposes SD cards and USB flash drives as roots.
 *   2. An existing SAF data root's "<root>/models" (preserves the
 *      current OTG behaviour — nobody's models are silently moved).
 *   3. The default shared folder, "/storage/emulated/0/Vibe Chat",
 *      when all-files access ([Environment.isExternalStorageManager])
 *      is granted. The app is sideloaded, not via Play, so
 *      MANAGE_EXTERNAL_STORAGE is viable; it is the only way the
 *      default works with zero user navigation (SAF cannot create a
 *      folder in the shared-storage root without the user picking it).
 *      Migration: the pre-rename default "/storage/emulated/0/Vibe
 *      Local" is also scanned in this case (see
 *      [legacyDefaultModelsDir]) so models downloaded before the
 *      rename keep listing and loading. Files there are never
 *      moved — Vibe Local is a separate product and may still use
 *      that folder — and new downloads/imports land in "Vibe Chat".
 *   4. The app-private "<dataDir>/models".
 *
 * Inside the models folder, friendly category subfolders
 * ([ModelCategory]) are created up front so people can see where
 * each kind of model belongs: "Chat models", "Vision models",
 * "Text to speech", "Speech to text", "Image generation" and
 * "Video generation". They are only a fast-identification hint —
 * a model added from anywhere else (top level, a legacy folder, or
 * a file picked in place) keeps working. Legacy names from before
 * the friendly folders (`llm/`, `vlm/`, `voice/`, `tts/`, `stt/`,
 * `voice/stt/`, `image-generation/`, `video-generation/`) are still
 * scanned, so nobody has to move existing files. On a name clash
 * the friendly folder wins. New GGUF imports land in "Chat models"
 * (vision projectors in "Vision models"). Scanning also covers
 * the other category folders and nested subfolders (bounded —
 * see [ModelFolderScan]), because the folders are a hint, not a
 * requirement: a GGUF in "Text to speech" or in "Chat
 * models/Qwen" is still a model. Shadow copies of one filename
 * in several places list once (friendly first); deleting or
 * importing that filename removes every copy, so a shadow can
 * never resurface after a delete or outlive a fresh import.
 *
 * A saved folder whose path is gone (drive unplugged) is UNAVAILABLE,
 * never silently fallen back from: the saved URI is kept so replugging
 * restores it, the models list is empty with an explanation, and new
 * downloads/imports are refused honestly. Note this deliberately does
 * NOT follow [restore]'s internal fallback for the data dir — that
 * fallback exists so chats and settings keep working; the models list
 * must never pretend a different folder's models are the user's.
 *
 * When all-files access is NOT granted, the state is PERMISSION_NEEDED
 * and the app-private folder is used as a fallback — the UI says so
 * instead of pretending the shared folder is in use.
 */
class DataDirManager(
    private val context: Context,
    private val prefs: AppPrefs,
) {

    sealed class Root {
        data class Internal(val dir: File) : Root()
        data class Saf(val treeUri: Uri, val fsPath: String) : Root()
    }

    /** Where the models folder came from. */
    enum class ModelsFolderKind { CUSTOM, SAF_DATA_ROOT, DEFAULT_EXTERNAL, INTERNAL }

    /** Whether the resolved models folder is usable right now. */
    enum class ModelsFolderState { IN_USE, PERMISSION_NEEDED, UNAVAILABLE }

    /**
     * One resolution of the models folder. [dir] is null when the folder
     * is only reachable through SAF (a non-external-storage provider)
     * or when it is unavailable; [fallbackPath] is set only for
     * PERMISSION_NEEDED (the app-private folder actually in use).
     */
    data class ModelsFolderInfo(
        val kind: ModelsFolderKind,
        val state: ModelsFolderState,
        val dir: File?,
        val treeUri: Uri?,
        /** Path shown in the UI, e.g. "Internal storage/Vibe Chat". */
        val displayPath: String,
        val fallbackPath: String? = null,
    )

    private val _root = MutableStateFlow<Root>(restore())
    val root: StateFlow<Root> = _root.asStateFlow()

    /** Human readable location for the UI. */
    val rootLabel: String
        get() = when (val r = _root.value) {
            is Root.Internal -> r.dir.absolutePath
            is Root.Saf -> r.fsPath
        }

    /** Filesystem path handed to native startServer()/load/vibebench. */
    val dataDirPath: String
        get() = when (val r = _root.value) {
            is Root.Internal -> r.dir.absolutePath
            is Root.Saf -> r.fsPath
        }

    val isSaf: Boolean get() = _root.value is Root.Saf

    // ------------------------------------------------------------- switching

    fun useInternal() {
        prefs.safTreeUri = null
        _root.value = Root.Internal(internalDir())
        invalidateListModelsCache()
    }

    /**
     * Persists access to a tree picked with ACTION_OPEN_DOCUMENT_TREE.
     * Returns false when the permission grant or path derivation fails.
     */
    fun useSafTree(uri: Uri): Boolean {
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            val path = deriveFsPath(uri) ?: return false
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) return false
            prefs.safTreeUri = uri.toString()
            _root.value = Root.Saf(uri, path)
            invalidateListModelsCache()
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Persists a user-picked MODELS folder (ACTION_OPEN_DOCUMENT_TREE).
     * The picked folder IS the models folder. Returns false when the
     * permission grant fails or the folder is not a readable directory
     * — nothing is persisted then, so a bad pick cannot strand the
     * models list. Accepts external-storage trees (path-derived) and
     * other providers (reachable only through SAF).
     */
    fun useModelsFolder(uri: Uri): Boolean {
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            val unchecked = deriveFsPathUnchecked(uri)
            if (unchecked != null) {
                if (!File(unchecked).isDirectory) return false
            } else {
                val tree = DocumentFile.fromTreeUri(context, uri)
                if (tree == null || !tree.exists() || !tree.isDirectory) return false
            }
            prefs.modelsFolderUri = uri.toString()
            invalidateListModelsCache()
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Drops the custom models folder; resolution falls back to the
     * SAF data root, the default shared folder, or app-private, in
     * that order. */
    fun clearModelsFolder() {
        prefs.modelsFolderUri = null
        invalidateListModelsCache()
    }

    /**
     * True when the app may read/write shared storage directly
     * (Android 11+ all-files access). Below API 30 there is no
     * all-files toggle and the shared root is reachable as before.
     */
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

    /**
     * Resolves the models folder, highest precedence first (see the
     * class KDoc). Recomputed on every call: the permission can change
     * while the app runs, and a drive can be unplugged at any time.
     */
    fun modelsFolderInfo(): ModelsFolderInfo {
        val info = resolveModelsFolderInfo()
        ensureCategoryFolders(info)
        return info
    }

    private fun resolveModelsFolderInfo(): ModelsFolderInfo {
        // (1) User-picked custom folder.
        prefs.modelsFolderUri?.let { saved ->
            runCatching { Uri.parse(saved) }.getOrNull()?.let { uri ->
                val unchecked = deriveFsPathUnchecked(uri)
                if (unchecked != null) {
                    val dir = File(unchecked)
                    return if (dir.isDirectory) {
                        ModelsFolderInfo(
                            ModelsFolderKind.CUSTOM, ModelsFolderState.IN_USE,
                            dir, uri, friendlyPath(unchecked),
                        )
                    } else {
                        ModelsFolderInfo(
                            ModelsFolderKind.CUSTOM, ModelsFolderState.UNAVAILABLE,
                            null, uri, friendlyPath(unchecked),
                        )
                    }
                }
                // Non-external-storage provider: SAF only, no fs path.
                val tree = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
                if (tree != null && tree.exists() && tree.isDirectory) {
                    return ModelsFolderInfo(
                        ModelsFolderKind.CUSTOM, ModelsFolderState.IN_USE,
                        null, uri, tree.name ?: uri.toString(),
                    )
                }
                return ModelsFolderInfo(
                    ModelsFolderKind.CUSTOM, ModelsFolderState.UNAVAILABLE,
                    null, uri, uri.toString(),
                )
            }
        }
        // (2) An existing SAF data root's <root>/models. A saved root
        // whose path is gone is UNAVAILABLE — never silently fall back
        // to another folder and lose the models list.
        prefs.safTreeUri?.let { saved ->
            runCatching { Uri.parse(saved) }.getOrNull()?.let { uri ->
                val unchecked = deriveFsPathUnchecked(uri)
                if (unchecked != null) {
                    val rootDir = File(unchecked)
                    val modelsDir = File(rootDir, "models")
                    return if (rootDir.isDirectory) {
                        ModelsFolderInfo(
                            ModelsFolderKind.SAF_DATA_ROOT, ModelsFolderState.IN_USE,
                            modelsDir, uri, friendlyPath(modelsDir.absolutePath),
                        )
                    } else {
                        ModelsFolderInfo(
                            ModelsFolderKind.SAF_DATA_ROOT, ModelsFolderState.UNAVAILABLE,
                            null, uri, friendlyPath(modelsDir.absolutePath),
                        )
                    }
                }
                val tree = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
                val models = tree?.findFile("models")
                if (models != null && models.exists() && models.isDirectory) {
                    return ModelsFolderInfo(
                        ModelsFolderKind.SAF_DATA_ROOT, ModelsFolderState.IN_USE,
                        null, uri, tree.name ?: uri.toString(),
                    )
                }
                return ModelsFolderInfo(
                    ModelsFolderKind.SAF_DATA_ROOT, ModelsFolderState.UNAVAILABLE,
                    null, uri, uri.toString(),
                )
            }
        }
        // (3) The default shared folder, when all-files access is granted.
        if (hasAllFilesAccess()) {
            val dir = defaultExternalModelsDir()
            val ready = runCatching { dir.mkdirs(); dir.isDirectory }.getOrDefault(false)
            return if (ready) {
                ModelsFolderInfo(
                    ModelsFolderKind.DEFAULT_EXTERNAL, ModelsFolderState.IN_USE,
                    dir, null, friendlyPath(dir.absolutePath),
                )
            } else {
                ModelsFolderInfo(
                    ModelsFolderKind.DEFAULT_EXTERNAL, ModelsFolderState.UNAVAILABLE,
                    null, null, friendlyPath(dir.absolutePath),
                )
            }
        }
        // (4) App-private fallback, stated honestly in the UI.
        val internal = File(internalDir(), "models").apply { mkdirs() }
        return ModelsFolderInfo(
            ModelsFolderKind.INTERNAL, ModelsFolderState.PERMISSION_NEEDED,
            internal, null, friendlyPath(defaultExternalModelsDir().absolutePath),
            fallbackPath = friendlyPath(internal.absolutePath),
        )
    }

    // Category folders are created once per resolved models folder
    // (keyed by kind + path/URI), not on every resolution — SAF
    // directory creation is IPC and modelsFolderInfo() is hot and
    // called from the main thread (ViewModel init/refresh). The
    // creation itself runs on a background thread: it is a hint
    // for the file manager, never something listing waits for.
    // A failed attempt is NOT marked done (the old code marked
    // the key before trying, so one transient failure — drive
    // still mounting, provider hiccup — meant the folders were
    // never created until the folder changed or the app
    // restarted); it retries on a later resolution, throttled
    // so a permanently read-only folder is not hammered.
    private val ensuredFoldersLock = Any()
    private var ensuredFoldersKey: String? = null
    private var ensuringFoldersKey: String? = null
    private var ensureFailedKey: String? = null
    private var ensureFailedAtMs = 0L
    private val ensureExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "vibe-category-folders").apply { isDaemon = true }
    }

    /**
     * Schedules creation of the friendly category subfolders
     * inside the models folder so they are visible in the file
     * manager before the user adds anything. Best-effort and
     * asynchronous: a folder that cannot be created (read-only
     * mount, provider refusal) never blocks listing — the
     * folders are a hint, not a requirement — and is retried
     * after [ENSURE_RETRY_MS] on the next resolution.
     */
    private fun ensureCategoryFolders(info: ModelsFolderInfo) {
        if (info.state == ModelsFolderState.UNAVAILABLE) return
        val key = "${info.kind}|${info.state}|${info.dir?.absolutePath}|${info.treeUri}"
        synchronized(ensuredFoldersLock) {
            if (ensuredFoldersKey == key) return
            if (ensuringFoldersKey == key) return
            if (ensureFailedKey == key &&
                System.currentTimeMillis() - ensureFailedAtMs < ENSURE_RETRY_MS
            ) {
                return
            }
            ensuringFoldersKey = key
        }
        ensureExecutor.execute {
            val ensured = runCatching { tryEnsureCategoryFolders(info) }
                .getOrDefault(false)
            synchronized(ensuredFoldersLock) {
                if (ensuringFoldersKey == key) ensuringFoldersKey = null
                if (ensured) {
                    ensuredFoldersKey = key
                    if (ensureFailedKey == key) ensureFailedKey = null
                } else {
                    ensureFailedKey = key
                    ensureFailedAtMs = System.currentTimeMillis()
                }
            }
        }
    }

    /**
     * One creation attempt; true only when every category folder
     * exists afterwards. Filesystem first, SAF fallback when the
     * path is not writable (a SAF-granted volume whose mount
     * refuses direct writes) — the old code returned after the
     * filesystem attempt either way, so such a folder never got
     * its category folders at all.
     */
    private fun tryEnsureCategoryFolders(info: ModelsFolderInfo): Boolean {
        val dir = info.dir
        if (dir != null) {
            dir.mkdirs()
            for (category in ModelCategory.entries) {
                File(dir, category.folderName).mkdirs()
            }
            if (ModelCategory.entries.all {
                    File(dir, it.folderName).isDirectory
                }
            ) {
                return true
            }
            // Fall through to SAF when a tree grant exists.
            if (info.treeUri == null) return false
        }
        val treeUri = info.treeUri ?: return false
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return false
        val modelsDir = if (info.kind == ModelsFolderKind.CUSTOM) {
            tree
        } else {
            tree.findFile("models") ?: tree.createDirectory("models")
        } ?: return false
        var allExist = true
        for (category in ModelCategory.entries) {
            val existing = modelsDir.findFile(category.folderName)
            val created = existing
                ?: modelsDir.createDirectory(category.folderName)
            if (created == null || !created.isDirectory) allExist = false
        }
        return allExist
    }

    private fun restore(): Root {
        val saved = prefs.safTreeUri
        if (saved != null) {
            try {
                val uri = Uri.parse(saved)
                val path = deriveFsPath(uri)
                if (path != null && File(path).isDirectory) {
                    return Root.Saf(uri, path)
                }
            } catch (e: Exception) {
                // Fall through to internal storage.
            }
        }
        return Root.Internal(internalDir())
    }

    private fun internalDir(): File =
        context.filesDir.resolve("vibe_data").apply { mkdirs() }

    // ---------------------------------------------------------------- models

    /**
     * The models directory as a java File, when the mount allows path
     * access. Null when the folder is unavailable (drive unplugged) or
     * only reachable through SAF — callers must not treat null as
     * "use internal instead".
     */
    fun modelsDirFile(): File? {
        val info = modelsFolderInfo()
        return when (info.state) {
            ModelsFolderState.IN_USE -> info.dir?.apply { mkdirs() }
            ModelsFolderState.PERMISSION_NEEDED -> info.dir
            ModelsFolderState.UNAVAILABLE -> null
        }
    }

    /**
     * The pre-rename default folder ("Vibe Local"), scanned for
     * migration when — and only when — the resolved folder is
     * the new default ("Vibe Chat") in use. Models downloaded
     * before the rename keep listing and loading from there;
     * nothing is moved or copied, because Vibe Local is a
     * separate product that may still use that folder, and new
     * downloads/imports land in "Vibe Chat". On a name clash
     * the "Vibe Chat" copy wins (it is scanned first); deleting
     * or importing a filename also removes the legacy copy, so
     * a shadow there can never resurface after a delete.
     *
     * A user-picked custom folder, a SAF data root, or the
     * app-private fallback never scans it: those resolutions
     * are an explicit choice (or no shared-storage access),
     * and the models list must not silently merge in another
     * folder's models.
     */
    private fun legacyDefaultModelsDir(info: ModelsFolderInfo): File? {
        if (info.kind != ModelsFolderKind.DEFAULT_EXTERNAL) return null
        if (info.state != ModelsFolderState.IN_USE) return null
        val primary = info.dir ?: return null
        val legacy = legacyExternalModelsDir()
        if (!legacy.isDirectory) return null
        val sameFolder = runCatching {
            legacy.canonicalPath == primary.canonicalPath
        }.getOrDefault(false)
        return if (sameFolder) null else legacy
    }

    /** Scan roots in priority order: resolved folder, then legacy. */
    private fun modelScanRoots(info: ModelsFolderInfo): List<File> =
        listOfNotNull(info.dir, legacyDefaultModelsDir(info))

    /**
     * Category subfolders inside the models folder. [folderName] is
     * the friendly name shown to (and created for) the user;
     * [legacyFolderNames] are older/technical names still scanned
     * for backward compatibility — files there keep working and are
     * never moved.
     */
    enum class ModelCategory(
        val folderName: String,
        val legacyFolderNames: List<String>,
    ) {
        /** .gguf chat models. */
        CHAT("Chat models", listOf("llm")),
        /** Vision .gguf models and their mmproj projectors. */
        VISION("Vision models", listOf("vlm", "vision")),
        /** Piper .onnx text-to-speech voices (+ .onnx.json configs). */
        TEXT_TO_SPEECH("Text to speech", listOf("voice", "tts")),
        /** Whisper GGML `.bin` speech-to-text models. */
        SPEECH_TO_TEXT("Speech to text", listOf("stt")),
        /** Reserved for a future image engine; nothing reads it yet. */
        IMAGE_GENERATION("Image generation", listOf("image-generation")),
        /** Reserved for a future video engine; nothing reads it yet. */
        VIDEO_GENERATION("Video generation", listOf("video-generation", "video"));

        /** Friendly folder first, then legacy names — scan priority. */
        val allFolderNames: List<String> get() = listOf(folderName) + legacyFolderNames
    }

    /** Display path of a category subfolder, e.g. "Internal storage/Vibe Chat/Text to speech". */
    fun categoryDisplayPath(category: ModelCategory): String {
        val info = modelsFolderInfo()
        val base = when (info.state) {
            ModelsFolderState.PERMISSION_NEEDED -> info.fallbackPath ?: info.displayPath
            else -> info.displayPath
        }
        return "$base/${category.folderName}"
    }

    /**
     * The category directory as a java File, creating it when the
     * folder is in use and path-accessible. Null when the folder is
     * unavailable or only reachable through SAF.
     */
    fun categoryDirFile(category: ModelCategory): File? {
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return null
        val dir = info.dir ?: return null
        return File(dir, category.folderName).apply {
            if (info.state == ModelsFolderState.IN_USE) mkdirs()
        }
    }

    /**
     * Writes one Inspect export into an "Inspect" subfolder of
     * the models folder (the "Vibe Chat" folder by default), so
     * exports stay tidy beside the models instead of scattering
     * through the category folders. An existing export is never
     * overwritten: the next free "-2", "-3", ... name is used.
     * Returns the display path written, or null when the folder
     * is unavailable or the write fails. Call off the main
     * thread: SAF writes are IPC.
     */
    fun writeInspectExport(
        stem: String,
        extension: String,
        mimeType: String,
        content: String,
    ): String? {
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return null
        val baseDisplay = when (info.state) {
            ModelsFolderState.PERMISSION_NEEDED ->
                info.fallbackPath ?: info.displayPath
            else -> info.displayPath
        }
        // Filesystem first, like the category folders; SAF when
        // the mount refuses direct writes or only SAF reaches it.
        info.dir?.let { dir ->
            val inspectDir = File(dir, INSPECT_FOLDER_NAME)
            if (inspectDir.mkdirs() || inspectDir.isDirectory) {
                var candidate = File(inspectDir, "$stem.$extension")
                var suffix = 2
                while (candidate.exists()) {
                    candidate = File(
                        inspectDir,
                        "$stem-$suffix.$extension",
                    )
                    suffix++
                }
                val written = runCatching {
                    candidate.writeText(content)
                    candidate.isFile
                }.getOrDefault(false)
                if (written) {
                    return "$baseDisplay/$INSPECT_FOLDER_NAME/" +
                        candidate.name
                }
            }
            if (info.treeUri == null) return null
        }
        val treeUri = info.treeUri ?: return null
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: return null
        val modelsDir = if (info.kind == ModelsFolderKind.CUSTOM) {
            tree
        } else {
            tree.findFile("models") ?: tree.createDirectory("models")
        } ?: return null
        val inspectDir = modelsDir.findFile(INSPECT_FOLDER_NAME)
            ?: modelsDir.createDirectory(INSPECT_FOLDER_NAME)
            ?: return null
        if (!inspectDir.isDirectory) return null
        var name = "$stem.$extension"
        var suffix = 2
        while (inspectDir.findFile(name) != null) {
            name = "$stem-$suffix.$extension"
            suffix++
        }
        val file = inspectDir.createFile(mimeType, name) ?: return null
        val written = runCatching {
            context.contentResolver.openOutputStream(file.uri)
                ?.use { it.write(content.toByteArray()) }
                ?: return null
            true
        }.getOrDefault(false)
        if (!written) return null
        // A provider may rename on create; report its real name.
        return "$baseDisplay/$INSPECT_FOLDER_NAME/" +
            (file.name ?: name)
    }

    /** GGUF priority folders: Chat, then Vision (friendly, then legacy). */
    private val ggufPriorityFolders: List<String>
        get() = ModelCategory.CHAT.allFolderNames +
            ModelCategory.VISION.allFolderNames

    /** Every other category folder — scanned after the root. */
    private val ggufOtherFolders: List<String>
        get() = ModelCategory.entries
            .filter {
                it != ModelCategory.CHAT && it != ModelCategory.VISION
            }
            .flatMap { it.allFolderNames }

    /**
     * Lists .gguf files, preferring fast filesystem access and
     * merging SAF results when the filesystem listing is empty
     * or incomplete (a directory the mount would not list).
     * Re-reads the folder on every call, so a .gguf dropped into
     * the folder by hand appears on the next refresh or app
     * start. An unavailable folder lists zero models — never
     * another folder's.
     *
     * Category-aware with bounded nesting (see
     * [ModelFolderScan]): "Chat models"/"Vision models" and
     * their legacy names first, then the top level, then the
     * other category folders, then nested subfolders. On a name
     * clash the earlier folder wins; shadow copies list once.
     */
    // Burst dedupe: startup asks for the model list from
    // several ViewModels within milliseconds, and each ask is a
    // folder scan (SAF IPC on a custom folder). Calls inside
    // one second share one scan; a later refresh re-reads, so
    // a hand-dropped .gguf still appears on the next refresh.
    private val listModelsLock = Any()
    private var listModelsCache: List<ModelFile>? = null
    private var listModelsCacheAtMs = 0L
    private var listModelsCacheKey: String? = null

    fun listModels(): List<ModelFile> {
        // Permission and data-root changes alter resolution, so
        // they belong in the key — a grant landing inside the
        // burst window must not serve the pre-grant listing.
        val key = "${prefs.modelsFolderUri}|${prefs.safTreeUri}|" +
            "${hasAllFilesAccess()}|${_root.value}"
        synchronized(listModelsLock) {
            val cached = listModelsCache
            if (cached != null && listModelsCacheKey == key &&
                System.currentTimeMillis() - listModelsCacheAtMs < 1_000
            ) {
                return cached
            }
            val fresh = listModelsUncached()
            listModelsCache = fresh
            listModelsCacheKey = key
            listModelsCacheAtMs = System.currentTimeMillis()
            return fresh
        }
    }

    private fun listModelsUncached(): List<ModelFile> {
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return emptyList()
        val isSafKind = info.kind == ModelsFolderKind.CUSTOM ||
            info.kind == ModelsFolderKind.SAF_DATA_ROOT
        val byName = LinkedHashMap<String, ModelFile>()
        var fsIncomplete = false
        // Resolved folder first, then the legacy "Vibe Local"
        // migration root — first copy of a filename wins.
        for (root in modelScanRoots(info)) {
            runCatching {
                val scan = ModelFolderScan.scanDirs(
                    root, ggufPriorityFolders, ggufOtherFolders,
                )
                fsIncomplete = fsIncomplete || scan.incomplete
                for (scanDir in scan.dirs) {
                    val files = ModelFolderScan.filesIn(scanDir, ".gguf")?.plus(ModelFolderScan.filesIn(scanDir, ".sdt") ?: emptyList())
                    if (files == null) {
                        fsIncomplete = true
                        continue
                    }
                    for (file in files) {
                        byName.putIfAbsent(
                            file.name.lowercase(),
                            ModelFile(
                                file.name, file.absolutePath,
                                file.length(), saf = isSafKind,
                                isChatModel = ModelFolderScan
                                    .isChatPickerModel(
                                        scanDir.relativePath,
                                        file.name,
                                    ),
                            ),
                        )
                    }
                }
            }.onFailure { fsIncomplete = true }
        }
        // SAF merge: an empty or incomplete filesystem listing
        // may mean the mount is not path-readable; the tree
        // grant still sees the files. Filesystem entries win
        // name clashes (their paths are loadable).
        if (info.treeUri != null && (byName.isEmpty() || fsIncomplete)) {
            runCatching {
                val modelsDir = safModelsDir(info) ?: return@runCatching
                val scanDirs = safScanDirs(
                    modelsDir, ggufPriorityFolders, ggufOtherFolders,
                    includeRootAndTopLevel = true,
                )
                for (scanDir in scanDirs) {
                    val fsDir = info.dir?.let {
                        if (scanDir.relativePath.isEmpty()) {
                            it
                        } else {
                            File(it, scanDir.relativePath)
                        }
                    }
                    for (doc in scanDir.children ?: safChildren(scanDir.doc)) {
                        val name = doc.name ?: continue
                        if (!doc.isFile ||
                            !(name.endsWith(".gguf", ignoreCase = true) || name.endsWith(".sdt", ignoreCase = true))
                        ) {
                            continue
                        }
                        byName.putIfAbsent(
                            name.lowercase(),
                            ModelFile(
                                name = name,
                                path = fsDir?.let { File(it, name).absolutePath }
                                    ?: doc.uri.toString(),
                                sizeBytes = doc.length(),
                                saf = true,
                                isChatModel = ModelFolderScan
                                    .isChatPickerModel(
                                        scanDir.relativePath,
                                        name,
                                    ),
                            ),
                        )
                    }
                }
            }
        }
        return byName.values.sortedBy { it.name.lowercase() }
    }

    /** The models directory as a SAF document, or null. */
    private fun safModelsDir(info: ModelsFolderInfo): DocumentFile? {
        val treeUri = info.treeUri ?: return null
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        // A custom folder IS the models folder; a SAF data root
        // keeps its models in a "models" subfolder.
        return if (info.kind == ModelsFolderKind.CUSTOM) {
            tree
        } else {
            tree.findFile("models")
        }
    }

    private data class SafScanDir(
        val doc: DocumentFile,
        val relativePath: String,
        // Listing already taken while discovering nested
        // folders; reusing it halves SAF IPC per scan.
        val children: List<DocumentFile>? = null,
    )

    private fun safChildren(dir: DocumentFile): List<DocumentFile> =
        runCatching { dir.listFiles().toList() }
            .getOrDefault(emptyList())
            .sortedBy { it.name?.lowercase() ?: "" }
            .take(ModelFolderScan.MAX_ENTRIES_PER_DIR)

    private fun safFindPath(
        root: DocumentFile,
        relativePath: String,
    ): DocumentFile? {
        var current: DocumentFile? = root
        for (segment in relativePath.split('/')) {
            current = current?.findFile(segment) ?: return null
        }
        return current
    }

    /**
     * SAF twin of [ModelFolderScan.scanDirs]: same priority
     * tiers and depth cap, with a tighter directory bound —
     * every SAF directory listing is IPC.
     */
    private fun safScanDirs(
        modelsDir: DocumentFile,
        priorityFolders: List<String>,
        otherFolders: List<String> = emptyList(),
        includeRootAndTopLevel: Boolean,
    ): List<SafScanDir> {
        val dirs = mutableListOf<SafScanDir>()
        val seen = mutableSetOf<String>()
        val childrenByUri = mutableMapOf<String, List<DocumentFile>>()
        fun add(doc: DocumentFile?, relativePath: String): Boolean {
            if (doc == null || dirs.size >= MAX_SAF_SCAN_DIRS) return false
            if (!doc.isDirectory) return false
            if (!seen.add(doc.uri.toString())) return false
            dirs += SafScanDir(doc, relativePath)
            return true
        }
        val namedFolders = priorityFolders + otherFolders
        for (folder in priorityFolders) {
            add(safFindPath(modelsDir, folder), folder)
        }
        if (includeRootAndTopLevel) add(modelsDir, "")
        for (folder in otherFolders) {
            add(safFindPath(modelsDir, folder), folder)
        }
        data class Seed(
            val doc: DocumentFile,
            val relativePath: String,
            val depth: Int,
        )
        val queue = ArrayDeque<Seed>()
        for (folder in namedFolders) {
            val doc = safFindPath(modelsDir, folder)
            if (doc != null && doc.isDirectory) {
                queue += Seed(doc, folder, 0)
            }
        }
        if (includeRootAndTopLevel) {
            val rootChildren = safChildren(modelsDir)
            childrenByUri[modelsDir.uri.toString()] = rootChildren
            for (child in rootChildren) {
                val name = child.name ?: continue
                if (!child.isDirectory || name.startsWith(".")) continue
                if (name in namedFolders) continue
                if (add(child, name)) queue += Seed(child, name, 1)
            }
        }
        while (queue.isNotEmpty() && dirs.size < MAX_SAF_SCAN_DIRS) {
            val seed = queue.removeFirst()
            if (seed.depth >= ModelFolderScan.MAX_NESTED_DEPTH) continue
            val seedChildren = safChildren(seed.doc)
            childrenByUri[seed.doc.uri.toString()] = seedChildren
            for (child in seedChildren) {
                val name = child.name ?: continue
                if (!child.isDirectory || name.startsWith(".")) continue
                val relative = "${seed.relativePath}/$name"
                if (add(child, relative)) {
                    queue += Seed(child, relative, seed.depth + 1)
                }
                if (dirs.size >= MAX_SAF_SCAN_DIRS) break
            }
        }
        return dirs.map { scanDir ->
            scanDir.copy(
                children = childrenByUri[scanDir.doc.uri.toString()],
            )
        }
    }

    /** Display path of the "Speech to text" subfolder (Whisper .bin models). */
    fun sttDisplayPath(): String = categoryDisplayPath(ModelCategory.SPEECH_TO_TEXT)

    /**
     * Lists Whisper speech-to-text models in the "Speech to text"
     * subfolder (legacy `stt/` and `voice/stt/` are scanned too,
     * nested subfolders included): `<name>.bin` GGML files (e.g.
     * `ggml-tiny.en-q5_0.bin` from ggerganov/whisper.cpp). Unlike
     * a Piper voice there is no config pair — a `.bin` in the
     * folder IS the model. The local whisper.cpp engine is not
     * wired yet, so the selection is stored for it and the mic
     * meanwhile uses the system speech recogniser (see the Voice
     * page). Re-reads the folder on every call.
     */
    fun listSttModels(): List<SttModel> {
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return emptyList()
        val folders = ModelCategory.SPEECH_TO_TEXT.allFolderNames +
            "voice/stt"
        val byName = LinkedHashMap<String, SttModel>()
        var fsIncomplete = false
        for (root in modelScanRoots(info)) {
            runCatching {
                val scan = ModelFolderScan.scanDirs(
                    root, folders, includeRootAndTopLevel = false,
                )
                fsIncomplete = fsIncomplete || scan.incomplete
                for (scanDir in scan.dirs) {
                    val files = ModelFolderScan.filesIn(scanDir, ".bin")
                    if (files == null) {
                        fsIncomplete = true
                        continue
                    }
                    for (file in files) {
                        val model = SttModel(
                            name = file.name.dropLast(".bin".length),
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                        )
                        byName.putIfAbsent(model.name.lowercase(), model)
                    }
                }
            }.onFailure { fsIncomplete = true }
        }
        if (info.treeUri != null && (byName.isEmpty() || fsIncomplete)) {
            runCatching {
                val modelsDir = safModelsDir(info) ?: return@runCatching
                val scanDirs = safScanDirs(
                    modelsDir, folders, includeRootAndTopLevel = false,
                )
                for (scanDir in scanDirs) {
                    for (doc in scanDir.children ?: safChildren(scanDir.doc)) {
                        val name = doc.name ?: continue
                        if (!doc.isFile ||
                            !name.endsWith(".bin", ignoreCase = true)
                        ) {
                            continue
                        }
                        val base = name.dropLast(".bin".length)
                        val model = SttModel(
                            name = base,
                            path = info.dir?.let {
                                File(File(it, scanDir.relativePath), name)
                                    .absolutePath
                            } ?: doc.uri.toString(),
                            sizeBytes = doc.length(),
                        )
                        byName.putIfAbsent(base.lowercase(), model)
                    }
                }
            }
        }
        return byName.values.sortedBy { it.name.lowercase() }
    }

    /**
     * Lists Piper text-to-speech voices in the "Text to speech"
     * subfolder (legacy `voice/` and `tts/` are scanned too,
     * nested subfolders included): `<name>.onnx` files, each
     * paired with its `<name>.onnx.json` config when present. A
     * voice without its config lists as not ready instead of
     * failing at playback time. Re-reads the folder on every call.
     */
    fun listVoiceModels(): List<VoiceModel> {
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return emptyList()
        val folders = ModelCategory.TEXT_TO_SPEECH.allFolderNames
        val byName = LinkedHashMap<String, VoiceModel>()
        var fsIncomplete = false
        for (root in modelScanRoots(info)) {
            runCatching {
                val scan = ModelFolderScan.scanDirs(
                    root, folders, includeRootAndTopLevel = false,
                )
                fsIncomplete = fsIncomplete || scan.incomplete
                for (scanDir in scan.dirs) {
                    val files = ModelFolderScan.filesIn(scanDir, ".onnx")
                    if (files == null) {
                        fsIncomplete = true
                        continue
                    }
                    for (file in files) {
                        val base = file.name.dropLast(".onnx".length)
                        val config = File(scanDir.dir, "$base.onnx.json")
                        val model = VoiceModel(
                            name = base,
                            path = file.absolutePath,
                            configPath = config.takeIf { it.isFile }
                                ?.absolutePath,
                            sizeBytes = file.length(),
                            ready = config.isFile,
                        )
                        byName.putIfAbsent(base.lowercase(), model)
                    }
                }
            }.onFailure { fsIncomplete = true }
        }
        if (info.treeUri != null && (byName.isEmpty() || fsIncomplete)) {
            runCatching {
                val modelsDir = safModelsDir(info) ?: return@runCatching
                val scanDirs = safScanDirs(
                    modelsDir, folders, includeRootAndTopLevel = false,
                )
                for (scanDir in scanDirs) {
                    for (doc in scanDir.children ?: safChildren(scanDir.doc)) {
                        val name = doc.name ?: continue
                        if (!doc.isFile ||
                            !name.endsWith(".onnx", ignoreCase = true)
                        ) {
                            continue
                        }
                        val base = name.dropLast(".onnx".length)
                        val config = scanDir.doc.findFile("$base.onnx.json")
                        val fsDir = info.dir?.let {
                            File(it, scanDir.relativePath)
                        }
                        val model = VoiceModel(
                            name = base,
                            path = fsDir?.let { File(it, name).absolutePath }
                                ?: doc.uri.toString(),
                            configPath = if (config == null) {
                                null
                            } else {
                                fsDir?.let {
                                    File(it, "$base.onnx.json").absolutePath
                                } ?: config.uri.toString()
                            },
                            sizeBytes = doc.length(),
                            ready = config != null,
                        )
                        byName.putIfAbsent(base.lowercase(), model)
                    }
                }
            }
        }
        return byName.values.sortedBy { it.name.lowercase() }
    }

    /**
     * Moves a finished download into the models folder's
     * "Chat models" subfolder (vision projectors into
     * "Vision models"). Uses the filesystem when possible and falls back to
     * a DocumentFile stream copy for SAF roots.
     *
     * The filename is sanitized to a bare name and the file must start with
     * the GGUF magic bytes — a download or picked file that is not a GGUF
     * model is refused here with a clear error instead of importing and
     * failing confusingly at load time. An unavailable folder refuses
     * the import instead of writing somewhere else. After a
     * successful write, shadow copies of the same filename in
     * other scanned folders are removed, so the imported file is
     * the only copy a later delete has to reckon with.
     */
    fun importModel(temp: File, filename: String): Result<ModelFile> = runCatching {
        val safeName = sanitizeModelFilename(filename)
            ?: error("Refusing to import model with unsafe filename")
        require(isGgufFile(temp)) { "File is not a GGUF model (bad magic header)" }
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) {
            error("Models folder unavailable — reconnect the drive or choose another folder")
        }
        val isSafKind = info.kind == ModelsFolderKind.CUSTOM ||
            info.kind == ModelsFolderKind.SAF_DATA_ROOT
        // A vision projector belongs with the vision models;
        // everything else GGUF is a chat model. The folder is only
        // an identification hint — listing scans both either way.
        val category = if (safeName.contains("mmproj", ignoreCase = true)) {
            ModelCategory.VISION
        } else {
            ModelCategory.CHAT
        }
        // Fast path: direct copy when the volume mount permits it.
        // Top-level .gguf files still list (backward compat) but
        // are no longer written here.
        val dir = info.dir?.let { File(it, category.folderName) }
        if (dir != null) {
            val direct = runCatching {
                val targetDir = dir.apply { mkdirs() }
                val target = File(targetDir, safeName)
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                check(target.exists() && target.length() > 0) { "Could not write $safeName" }
                ModelFile(
                                target.name, target.absolutePath,
                                target.length(), saf = isSafKind,
                                isChatModel = ModelFolderScan
                                    .isChatPickerModel(
                                        category.folderName,
                                        target.name,
                                    ),
                            )
            }.getOrNull()
            if (direct != null) {
                deleteAllCopies(
                    info, safeName,
                    excludeFsPaths = setOf(
                        runCatching {
                            File(direct.path).canonicalPath
                        }.getOrDefault(direct.path),
                    ),
                )
                invalidateListModelsCache()
                return@runCatching direct
            }
            if (info.treeUri == null) error("Could not write $safeName to the models folder")
            // Otherwise fall through to the SAF stream copy.
        }
        // Slow path: SAF stream copy.
        val treeUri = info.treeUri
            ?: error("Models folder is no longer accessible")
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Models folder is no longer accessible")
        // A custom folder IS the models folder; a SAF data root keeps
        // its models in a "models" subfolder. Either way the model
        // lands in its friendly category subfolder inside it.
        val modelsDir = if (info.kind == ModelsFolderKind.CUSTOM) {
            tree
        } else {
            tree.findFile("models")
                ?: tree.createDirectory("models")
                ?: error("Could not create models directory on the USB volume")
        }
        val categoryDir = modelsDir.findFile(category.folderName)
            ?: modelsDir.createDirectory(category.folderName)
            ?: error("Could not create ${category.folderName} directory on the USB volume")
        categoryDir.findFile(safeName)?.delete()
        val doc = categoryDir.createFile("application/octet-stream", safeName)
            ?: error("Could not create $safeName on the USB volume")
        context.contentResolver.openOutputStream(doc.uri, "w")?.use { out ->
            temp.inputStream().use { input -> input.copyTo(out) }
        } ?: error("Could not open output stream for $safeName")
        temp.delete()
        val imported = ModelFile(
            name = doc.name ?: safeName,
            path = info.dir?.let { File(File(it, category.folderName), safeName).absolutePath } ?: doc.uri.toString(),
            sizeBytes = doc.length(),
            saf = true,
            isChatModel = ModelFolderScan.isChatPickerModel(
                category.folderName,
                doc.name ?: safeName,
            ),
        )
        deleteAllCopies(
            info, safeName,
            excludeFsPaths = info.dir?.let {
                setOf(
                    runCatching {
                        File(
                            File(it, category.folderName), safeName,
                        ).canonicalPath
                    }.getOrDefault(imported.path),
                )
            } ?: emptySet(),
            excludeSafUris = setOf(doc.uri.toString()),
        )
        invalidateListModelsCache()
        imported
    }

    /**
     * Deletes a model by filename — every copy, in every
     * scanned folder (friendly, legacy, top level, other
     * categories, nested; filesystem and SAF). Deleting only
     * the listed copy let a shadow copy resurface in the list
     * as if the delete had not happened. True only when at
     * least one copy was deleted and none remain.
     */
    fun deleteModel(name: String): Boolean {
        val safeName = sanitizeModelFilename(name) ?: return false
        val info = modelsFolderInfo()
        if (info.state == ModelsFolderState.UNAVAILABLE) return false
        val result = deleteAllCopies(info, safeName)
        invalidateListModelsCache()
        return result.deletedAny && result.remaining == 0
    }

    /**
     * Renames a model file everywhere it lives: every shadow
     * copy of [oldName] across the scan roots (legacy folder
     * included) takes the new name, so an old copy cannot
     * resurface under the old name. [newNameRaw] may omit the
     * `.gguf` extension. Refuses path separators, a name that
     * already belongs to another model, and any partial rename
     * (already-renamed copies are rolled back). Returns the new
     * filename. Call off the main thread.
     */
    fun renameModel(oldName: String, newNameRaw: String): Result<String> =
        runCatching {
            val oldSafe = sanitizeModelFilename(oldName)
                ?: error("rename_failed")
            val trimmed = newNameRaw.trim()
            require(
                trimmed.isNotEmpty() &&
                    '/' !in trimmed && '\\' !in trimmed,
            ) { "rename_failed" }
            // The extension may be omitted; anything else is
            // treated as part of the stem, so the file always
            // stays inside the .gguf scan.
            val ext = if (oldSafe.endsWith(".sdt", true)) ".sdt" else ".gguf"
            val newSafe = if (
                trimmed.endsWith(ext, ignoreCase = true)
            ) {
                trimmed
            } else {
                "$trimmed$ext"
            }.let { sanitizeModelFilename(it) }
                ?: error("rename_failed")
            if (newSafe == oldSafe) return@runCatching newSafe
            val info = modelsFolderInfo()
            check(info.state != ModelsFolderState.UNAVAILABLE) {
                "rename_failed"
            }
            // Another model already owns the new name (listing
            // is name-keyed, so it would shadow this one).
            val clash = listModels().any {
                it.name.equals(newSafe, ignoreCase = true) &&
                    !it.name.equals(oldSafe, ignoreCase = true)
            }
            check(!clash) { "rename_exists" }

            val copies = modelScanRoots(info).flatMap { root ->
                runCatching {
                    ModelFolderScan.findCopies(
                        root,
                        ggufPriorityFolders,
                        ggufOtherFolders,
                        oldSafe,
                    )
                }.getOrDefault(emptyList())
            }.distinctBy {
                runCatching { it.canonicalPath }
                    .getOrDefault(it.absolutePath)
            }
            // No target may already sit beside a copy.
            for (copy in copies) {
                val target = File(copy.parentFile, newSafe)
                val sameFile = runCatching {
                    target.canonicalPath == copy.canonicalPath
                }.getOrDefault(false)
                check(!target.exists() || sameFile) {
                    "rename_exists"
                }
            }
            val renamed = mutableListOf<Pair<File, File>>()
            try {
                for (copy in copies) {
                    val target = File(copy.parentFile, newSafe)
                    if (copy.name == newSafe) continue
                    check(copy.renameTo(target)) { "rename_failed" }
                    renamed += target to copy
                }
            } catch (e: Exception) {
                // Roll back: a half-renamed set would list as
                // two models.
                for ((target, original) in renamed) {
                    runCatching { target.renameTo(original) }
                }
                throw e
            }
            var renamedAny = renamed.isNotEmpty()
            // SAF copies the filesystem could not see (or could
            // not rename): rename the documents still carrying
            // the old name.
            if (info.treeUri != null) {
                runCatching {
                    val modelsDir = safModelsDir(info)
                        ?: return@runCatching
                    val scanDirs = safScanDirs(
                        modelsDir,
                        ggufPriorityFolders,
                        ggufOtherFolders,
                        includeRootAndTopLevel = true,
                    )
                    for (scanDir in scanDirs) {
                        for (doc in scanDir.children
                            ?: safChildren(scanDir.doc)) {
                            val name = doc.name ?: continue
                            if (!doc.isFile ||
                                !name.equals(
                                    oldSafe,
                                    ignoreCase = true,
                                )
                            ) {
                                continue
                            }
                            val done = runCatching {
                                DocumentsContract.renameDocument(
                                    context.contentResolver,
                                    doc.uri,
                                    newSafe,
                                ) != null
                            }.getOrDefault(false)
                            if (done) renamedAny = true
                        }
                    }
                }
            }
            check(renamedAny) { "rename_failed" }
            invalidateListModelsCache()
            newSafe
        }

    /**
     * Best-effort removal of every copy of [safeName] except
     * the excluded fresh import. Both access paths are tried:
     * the same underlying file may be reachable by path and by
     * SAF, and a copy only one path can see must not survive.
     */
    private fun deleteAllCopies(
        info: ModelsFolderInfo,
        safeName: String,
        excludeFsPaths: Set<String> = emptySet(),
        excludeSafUris: Set<String> = emptySet(),
    ): ModelFolderScan.DeleteResult {
        var deletedAny = false
        var remaining = 0
        // Every scan root, legacy "Vibe Local" included: a
        // shadow copy left there would resurface in the list
        // as if the delete had not happened.
        for (root in modelScanRoots(info)) {
            val fsResult = runCatching {
                ModelFolderScan.deleteCopies(
                    root, ggufPriorityFolders, ggufOtherFolders,
                    safeName, excludeFsPaths,
                )
            }.getOrNull()
            if (fsResult != null) {
                deletedAny = deletedAny || fsResult.deletedAny
                remaining += fsResult.remaining
            }
        }
        if (info.treeUri != null) {
            runCatching {
                val modelsDir = safModelsDir(info) ?: return@runCatching
                val scanDirs = safScanDirs(
                    modelsDir, ggufPriorityFolders, ggufOtherFolders,
                    includeRootAndTopLevel = true,
                )
                for (scanDir in scanDirs) {
                    for (doc in scanDir.children ?: safChildren(scanDir.doc)) {
                        val name = doc.name ?: continue
                        if (!doc.isFile ||
                            !name.equals(safeName, ignoreCase = true)
                        ) {
                            continue
                        }
                        if (doc.uri.toString() in excludeSafUris) continue
                        val mappedPath = info.dir?.let {
                            val mapped = if (
                                scanDir.relativePath.isEmpty()
                            ) {
                                File(it, name)
                            } else {
                                File(File(it, scanDir.relativePath), name)
                            }
                            runCatching { mapped.canonicalPath }
                                .getOrDefault(mapped.absolutePath)
                        }
                        if (mappedPath != null &&
                            mappedPath in excludeFsPaths
                        ) {
                            continue
                        }
                        if (doc.delete()) {
                            deletedAny = true
                        } else if (runCatching { doc.exists() }
                                .getOrDefault(false)
                        ) {
                            remaining++
                        }
                        // A failed delete of a document that no
                        // longer exists is the filesystem side
                        // having already removed the same file.
                    }
                }
            }
        }
        return ModelFolderScan.DeleteResult(deletedAny, remaining)
    }

    private fun invalidateListModelsCache() {
        synchronized(listModelsLock) {
            listModelsCache = null
            listModelsCacheKey = null
        }
    }

    companion object {
        /** Throttle between category-folder creation retries. */
        private const val ENSURE_RETRY_MS = 30_000L

        /** SAF scan directory bound (each listing is IPC). */
        private const val MAX_SAF_SCAN_DIRS = 96

        /** Exact name of the default shared models folder. */
        const val DEFAULT_MODELS_FOLDER_NAME = "Vibe Chat"

        /** Inspect exports live here, inside the models folder. */
        const val INSPECT_FOLDER_NAME = "Inspect"

        /**
         * Exact name of the pre-rename default shared models
         * folder, still scanned for migration (see
         * [legacyDefaultModelsDir]). It is also the folder the
         * separate Vibe Local product uses, so it is never
         * renamed, moved, or written to by this app.
         */
        const val LEGACY_MODELS_FOLDER_NAME = "Vibe Local"

        /** Default shared models folder: /storage/emulated/0/Vibe Chat. */
        fun defaultExternalModelsDir(): File =
            File(Environment.getExternalStorageDirectory(), DEFAULT_MODELS_FOLDER_NAME)

        /** Pre-rename default folder: /storage/emulated/0/Vibe Local. */
        fun legacyExternalModelsDir(): File =
            File(Environment.getExternalStorageDirectory(), LEGACY_MODELS_FOLDER_NAME)

        /**
         * Reduces a model filename (from the HF API or a file picker) to a
         * bare name. Anything with a directory component is flattened to
         * its last segment; ".", ".." and empty names are rejected (null).
         * A repo file such as "subdir/model.gguf" therefore lands flat in
         * the models folder as "model.gguf", and "../evil" can never
         * escape it.
         */
        fun sanitizeModelFilename(name: String): String? {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            if (base.isEmpty() || base == "." || base == "..") return null
            return base
        }

        /** True when the file starts with the GGUF magic bytes ("GGUF"). */
        private fun isGgufFile(f: File): Boolean = runCatching {
            f.inputStream().use { input ->
                val magic = ByteArray(4)
                var read = 0
                while (read < 4) {
                    val n = input.read(magic, read, 4 - read)
                    if (n < 0) return@runCatching false
                    read += n
                }
                magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))
            }
        }.getOrDefault(false)

        /**
         * Derives a filesystem path from an external-storage tree URI.
         * "1234-ABCD:sub/dir" -> /storage/1234-ABCD/sub/dir
         * "primary:dir"       -> /storage/emulated/0/dir
         * Returns null for non-externalstorage providers or unmounted volumes.
         */
        fun deriveFsPath(treeUri: Uri): String? {
            return deriveFsPathUnchecked(treeUri)
                ?.let { path -> File(path).takeIf { it.exists() }?.absolutePath }
        }

        /**
         * Same as [deriveFsPath] but without the existence check, so the
         * caller can tell "saved folder, drive unplugged" (a path that
         * used to exist) apart from "not an external-storage tree"
         * (null). Never hand the unchecked path to the engine.
         */
        fun deriveFsPathUnchecked(treeUri: Uri): String? {
            return try {
                if (treeUri.authority != "com.android.externalstorage.documents") return null
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                docIdToFsPath(docId)
            } catch (e: Exception) {
                null
            }
        }

        /**
         * Derives a filesystem path from a single-document URI
         * (ACTION_OPEN_DOCUMENT). A document URI carries its own id —
         * [DocumentsContract.getDocumentId], not the tree id:
         * "primary:Download/model.gguf" ->
         * /storage/emulated/0/Download/model.gguf. Returns null for
         * other providers or files that are not on a mounted volume.
         */
        fun deriveFsPathForDocument(docUri: Uri): String? {
            return try {
                if (docUri.authority != "com.android.externalstorage.documents") return null
                val docId = DocumentsContract.getDocumentId(docUri)
                docIdToFsPath(docId)
                    ?.let { path -> File(path).takeIf { it.exists() }?.absolutePath }
            } catch (e: Exception) {
                null
            }
        }

        /**
         * Plain filesystem path for a file picked with the system file
         * picker, or null when the file has no plain path (content URI
         * from another provider) — the caller must copy it first, and
         * say so, instead of claiming to load it in place.
         */
        fun resolvePickedFilePath(uri: Uri): String? {
            if (uri.scheme == "file") {
                return uri.path
                    ?.let { File(it).takeIf { f -> f.isFile }?.absolutePath }
            }
            return deriveFsPathForDocument(uri)
        }

        /** "primary:rel/path" -> /storage/emulated/0/rel/path;
         * "<volume>:rel/path" -> /storage/<volume>/rel/path. */
        private fun docIdToFsPath(docId: String): String? {
            val parts = docId.split(":", limit = 2)
            val volume = parts[0]
            val rel = parts.getOrElse(1) { "" }
            val base = if (volume.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory().absolutePath
            } else {
                "/storage/$volume"
            }
            return if (rel.isEmpty()) base else "$base/$rel"
        }

        /**
         * Short display form of a shared-storage path:
         * /storage/emulated/0/Vibe Chat -> "Internal storage/Vibe Chat";
         * /storage/1234-ABCD/... -> "Storage/1234-ABCD/...".
         * App-private paths pass through unchanged.
         */
        fun friendlyPath(path: String): String {
            val ext = Environment.getExternalStorageDirectory().absolutePath
            return when {
                path == ext -> "Internal storage"
                path.startsWith("$ext/") -> "Internal storage/" + path.removePrefix("$ext/")
                path.startsWith("/storage/") -> "Storage/" + path.removePrefix("/storage/")
                else -> path
            }
        }
    }
}
