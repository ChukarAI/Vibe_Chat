package com.vibelocal.app.data

import android.content.Context
import com.vibelocal.app.R
import com.vibelocal.app.core.BridgeResult
import com.vibelocal.app.core.ChatMessage
import com.vibelocal.app.core.ChatStreamCallback
import com.vibelocal.app.core.LoadStageCallback
import com.vibelocal.app.core.ChatReplyStats
import com.vibelocal.app.core.HardwareInfo
import com.vibelocal.app.core.LeaderboardData
import com.vibelocal.app.core.MmprojMatch
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.NativeLib
import com.vibelocal.app.core.Recommendations
import com.vibelocal.app.core.SafeBridge
import com.vibelocal.app.core.ServerStatus
import com.vibelocal.app.core.VibeBenchResult
import com.vibelocal.app.core.buildMessagesArray
import com.vibelocal.app.core.extractChatContent
import com.vibelocal.app.core.isBitNetModel
import com.vibelocal.app.core.parseChatReply
import com.vibelocal.app.util.DeviceProfile
import com.vibelocal.app.util.NetUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single source of truth for engine access.
 *
 * Transport selection:
 *  - native lib loaded  -> JNI via [SafeBridge] (loadModel / chatMessages
 *    included — model loading and multi-turn chat never leave the process);
 *  - native lib missing -> HTTP fallback against the user-entered Vibe-Link
 *    host ([remoteHost]), with the optional remote token header.
 *
 * All calls are suspend + Dispatchers.IO and never throw: failures surface as
 * [Result.failure] so ViewModels can render proper error states.
 */
class VibeRepository(
    private val context: Context,
    private val prefs: AppPrefs,
    val dataDirs: DataDirManager,
    private val http: VibeHttpClient,
) {

    /** Resident `.sdt` Tucy chat runner, when one is loaded.
     *  Raw .sdt containers cannot go through the GGUF chat
     *  server; they chat through this process instead, in the
     *  normal model list like any other local model. */
    val tucyChat = TucyChatRunner(context)

    val nativeAvailable: Boolean get() = NativeLib.isAvailable
    val nativeLoadError: String? get() = NativeLib.loadError

    /** Whether a model is loaded, as last reported by the
     * engine (null = not known yet). Safety polls use it to
     * keep guarding a loaded model in the background while
     * sleeping completely when nothing is loaded and nobody
     * is looking. Updated by every status read and by
     * load/unload outcomes — never guessed. */
    private val _modelLoaded = MutableStateFlow<Boolean?>(null)
    val modelLoaded: StateFlow<Boolean?> = _modelLoaded.asStateFlow()

    /** Path of the model load in flight, whoever started it
     *  (chat auto-load on entry, picker, Models page, cron):
     *  the picker reads this so its Cancel disc lands on the
     *  loading row for every load, not only chat-started
     *  ones (2027-01-01: auto/manual load had no cancel). */
    private val _loadingPath = MutableStateFlow<String?>(null)
    val loadingPath: StateFlow<String?> = _loadingPath.asStateFlow()

    /** True while a generation (chat reply or bench run) is in
     * flight. Background guards — idle auto-unload, memory
     * trim — must never kill it (user, 2026-12-14: cropping a
     * screenshot mid-thinking errored the reply and unloaded
     * the model). They defer through [unloadModelIfIdle] and
     * the idle countdown restarts when this flips back to
     * false. An explicit user unload still force-kills, as
     * before — that one is the user's own hand. */
    private val activeGenerations = AtomicInteger(0)
    private val _generationActive = MutableStateFlow(false)
    val generationActive: StateFlow<Boolean> = _generationActive.asStateFlow()

    /**
     * Hold [generationActive] true across a whole reply, not
     * just one engine call. The chat tool loop generates,
     * runs a tool, waits for the user's Allow (up to the
     * confirmation timeout), then generates again: between
     * engine calls the flag used to drop, and the idle
     * auto-unload could kill the model mid-loop while the
     * user was deciding. ChatViewModel acquires once per
     * send and releases in its finally; the per-call wrapper
     * below nests inside it. Every acquire must pair with
     * exactly one release.
     */
    fun acquireGeneration() {
        if (activeGenerations.incrementAndGet() == 1) {
            _generationActive.value = true
        }
    }

    fun releaseGeneration() {
        if (activeGenerations.decrementAndGet() == 0) {
            _generationActive.value = false
        }
    }

    private suspend fun <T> withGenerationActive(block: suspend () -> T): T {
        acquireGeneration()
        try {
            return block()
        } finally {
            releaseGeneration()
        }
    }

    private val _remoteHost = MutableStateFlow(prefs.remoteHost)
    val remoteHost: StateFlow<String> = _remoteHost.asStateFlow()

    fun setRemoteHost(raw: String): Boolean {
        val normalized = NetUtils.normalizeBaseUrl(raw) ?: return false
        prefs.remoteHost = normalized
        _remoteHost.value = normalized
        return true
    }

    fun setRemoteToken(token: String) {
        prefs.remoteToken = token.trim()
    }

    val remoteToken: String get() = prefs.remoteToken

    /** Base URL + token for HTTP calls in the current transport mode. */
    private fun prepareHttp(): String {
        return if (nativeAvailable) {
            http.token = prefs.lanToken
            LOCAL_BASE
        } else {
            http.token = prefs.remoteToken.takeIf { it.isNotBlank() }
            prefs.remoteHost
        }
    }

    private fun <T> bridgeToResult(r: BridgeResult, parse: (Any?) -> T): Result<T> = when (r) {
        is BridgeResult.Ok -> runCatching { parse(r.data) }
        is BridgeResult.Err -> Result.failure(IOException(r.message))
    }

    // ------------------------------------------------------------- discovery

    suspend fun scanHardware(): Result<HardwareInfo> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.scanHardware()) { HardwareInfo.fromJson(it as JSONObject) }
        } else {
            http.hardware(prepareHttp())
        }
    }

    suspend fun recommendations(): Result<Recommendations> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.recommend()) { Recommendations.fromJson(it as JSONObject) }
        } else {
            http.recommendations(prepareHttp())
        }
    }

    suspend fun leaderboard(profile: String): Result<LeaderboardData> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.leaderboard(profile)) { LeaderboardData.fromJson(it as JSONObject) }
        } else {
            http.leaderboard(prepareHttp(), profile)
        }
    }

    suspend fun inspectGguf(path: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        if (path.endsWith(".sdt", ignoreCase = true)) {
            // A .sdt container has no GGUF header to inspect;
            // its package config beside the file is the honest
            // metadata (product, architecture, loop default).
            val config = java.io.File(
                java.io.File(path).parentFile,
                "phone_config.json",
            )
            val kv = JSONObject()
                .put("sdt.container", true)
                .put(
                    "tucy.loops_default",
                    prefs.tucyLoops,
                )
            if (config.isFile) {
                runCatching {
                    val root = JSONObject(config.readText())
                    root.optString("product")
                        .takeIf { it.isNotBlank() }
                        ?.let { kv.put("general.name", it) }
                    kv.put("general.organization", "ChukarAI")
                    root.optJSONObject("architecture")?.let { arch ->
                        arch.keys().forEach { key ->
                            kv.put("architecture.$key", arch.opt(key))
                        }
                    }
                }
            }
            return@withContext Result.success(
                JSONObject()
                    .put("kv", kv)
                    .put("organization", "ChukarAI"),
            )
        }
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.inspectGguf(path)) { it as JSONObject }
        } else {
            Result.failure(IOException("inspectGguf requires the native engine"))
        }
    }

    // ---------------------------------------------------------------- server

    suspend fun status(): Result<ServerStatus> = withContext(Dispatchers.IO) {
        val result = if (nativeAvailable) {
            bridgeToResult(SafeBridge.serverStatus()) { data ->
                when (data) {
                    is JSONObject -> ServerStatus.fromJson(data)
                    else -> ServerStatus(
                        ok = false, loadedModel = null, backend = null, engine = null,
                        idleTimeoutSecs = 0, thermal = null, lan = false, port = 0,
                    )
                }
            }
        } else {
            http.status(prepareHttp())
        }
        // A resident Tucy runner is a loaded model even though
        // the GGUF server reports none: the picker, sleep and
        // reply gates all read loadedModel from here.
        val effective = if (tucyChat.isAlive) {
            val base = result.getOrNull()
            Result.success(
                ServerStatus(
                    ok = true,
                    loadedModel = tucyChat.loadedPath,
                    backend = "cpu",
                    engine = "tucy",
                    idleTimeoutSecs = base?.idleTimeoutSecs ?: 0,
                    thermal = base?.thermal,
                    lan = base?.lan ?: false,
                    port = base?.port ?: 0,
                    nThreads = tucyChat.threads,
                    loadSecs = tucyChat.loadSecs,
                ),
            )
        } else {
            result
        }
        effective.getOrNull()?.let { _modelLoaded.value = it.loadedModel != null }
        effective
    }

    /**
     * Makes sure the loopback Vibe-Link server is up in native mode
     * (starting it with lan=false when needed). Used by the HTTP fallback
     * path of [loadModel] and by features that serve LAN clients; native
     * model loading itself goes through JNI and does not need the server.
     */
    suspend fun ensureLocalServer(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!nativeAvailable) return@withContext Result.success(Unit)
        val st = status().getOrNull()
        if (st != null && st.ok && st.port > 0) return@withContext Result.success(Unit)
        bridgeToResult(
            SafeBridge.startServer(DEFAULT_PORT, false, "", dataDirs.dataDirPath),
        ) { }
    }

    suspend fun startServer(port: Int, lan: Boolean, token: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (!nativeAvailable) {
                return@withContext Result.failure(IOException(context.getString(R.string.lan_native_required)))
            }
            bridgeToResult(
                SafeBridge.startServer(port, lan, token, dataDirs.dataDirPath),
            ) { }
        }

    suspend fun stopServer(): Result<Unit> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.stopServer()) { }
        } else {
            Result.success(Unit)
        }
    }

    // ----------------------------------------------------------------- model

    /**
     * Native mode: direct JNI `loadModel` with a LoadRequest JSON
     * (path / backend / ngl / ctx plus optional draft_model_path,
     * mmproj_path and embedding). HTTP fallback (no native lib):
     * POST /api/load against the configured Vibe-Link host. The advanced
     * parameters are all nullable: null means "do not pass the flag"
     * (llama-server default), so existing callers keep today's behavior.
     */
    /** True when [path] is an SDT GGUF (sdt.format_version in
     *  its header), whatever the filename says. */
    suspend fun isSdtModel(path: String): Boolean {
        if (path.endsWith(".sdt", ignoreCase = true)) return true
        if (path.substringAfterLast('/').contains("sdt", ignoreCase = true)) {
            return true
        }
        val kv = inspectGguf(path).getOrNull()?.optJSONObject("kv")
            ?: return false
        return kv.has("sdt.format_version") &&
            !kv.isNull("sdt.format_version")
    }

    suspend fun loadModel(
        path: String,
        backend: String?,
        ngl: Int,
        ctx: Int,
        draftModelPath: String? = null,
        draftMax: Int? = null,
        draftBackend: String? = null,
        mmprojPath: String? = null,
        embedding: Boolean = false,
        nBatch: Int? = null,
        nUbatch: Int? = null,
        nThreads: Int? = null,
        useMlock: Boolean? = null,
        useMmap: Boolean? = null,
        flashAttn: String? = null,
        cacheTypeK: String? = null,
        cacheTypeV: String? = null,
        sdtNgramEnabled: Boolean? = null,
        onStage: ((String) -> Unit)? = null,
    ): Result<Unit> {
        _loadingPath.value = path
        try {
            return loadModelLocked(
                path, backend, ngl, ctx, draftModelPath, draftMax,
                draftBackend, mmprojPath, embedding, nBatch, nUbatch,
                nThreads, useMlock, useMmap, flashAttn, cacheTypeK,
                cacheTypeV, sdtNgramEnabled, onStage,
            )
        } finally {
            if (_loadingPath.value == path) _loadingPath.value = null
        }
    }

    private suspend fun loadModelLocked(
        path: String,
        backend: String?,
        ngl: Int,
        ctx: Int,
        draftModelPath: String? = null,
        draftMax: Int? = null,
        draftBackend: String? = null,
        mmprojPath: String? = null,
        embedding: Boolean = false,
        nBatch: Int? = null,
        nUbatch: Int? = null,
        nThreads: Int? = null,
        useMlock: Boolean? = null,
        useMmap: Boolean? = null,
        flashAttn: String? = null,
        cacheTypeK: String? = null,
        cacheTypeV: String? = null,
        sdtNgramEnabled: Boolean? = null,
        onStage: ((String) -> Unit)? = null,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            // Raw .sdt containers chat through the packaged
            // Tucy runner in the normal model list; the GGUF
            // chat server cannot serve them. Loop count is
            // the manual picker choice (default loop2). Free
            // any resident GGUF model first, like a GGUF load
            // frees the previous one.
            if (path.endsWith(".sdt", ignoreCase = true)) {
                if (nativeAvailable) {
                    runCatching { SafeBridge.unloadModel() }
                }
                val loaded = tucyChat.start(
                    path, nThreads, system = null,
                    loops = prefs.tucyLoops, onStage = onStage,
                )
                if (loaded.isSuccess) _modelLoaded.value = true
                return@withContext loaded
            }
            // A GGUF load replaces a resident Tucy runner.
            if (tucyChat.isAlive) tucyChat.stop()
            // Auto-pair the vision projector: loading a vision model
            // without its mmproj makes every image send fail with the
            // server's raw "image input is not supported" error. When
            // the caller picked none, look for a confident match in
            // the models folder (see MmprojMatch — conservative, a
            // wrong projector breaks the load).
            // An explicit projector (the Settings "default mmproj")
            // is only honoured when it plausibly belongs to THIS
            // model. It used to ride along on every chat load:
            // paired with a text model it breaks the load or makes
            // the status claim vision that is not there, and paired
            // with a different vision model it blocks the correct
            // auto-pair below. Incompatible explicit values fall
            // through to auto-pairing, then to a plain text load.
            // BitNet (bitnet.cpp) serves none of vision/embedding/
            // draft; the engine rejects those loads. An auto-paired
            // mmproj or a global embedding default must not make
            // every BitNet chat load fail.
            val bitNet = isBitNetModel(null, path)
            val explicitMmproj = if (bitNet) null else mmprojPath?.takeIf { it.isNotBlank() }?.takeIf {
                MmprojMatch.isCompatible(
                    path.substringAfterLast('/'),
                    it.substringAfterLast('/'),
                )
            }
            val effectiveMmproj = explicitMmproj
                ?: if (embedding || bitNet) {
                    null
                } else {
                    val files = runCatching { listModels() }.getOrDefault(emptyList())
                    MmprojMatch.findFor(
                        path.substringAfterLast('/'),
                        files.map { it.name },
                    )?.let { name -> files.firstOrNull { it.name == name }?.path }
                }
            if (nativeAvailable) {
                val config = JSONObject()
                    .put("path", path)
                    .put("ngl", ngl)
                    .put("ctx", ctx)
                if (!backend.isNullOrBlank()) config.put("backend", backend)
                if (!bitNet && !draftModelPath.isNullOrBlank()) {
                    config.put("draft_model_path", draftModelPath)
                    draftMax?.let { config.put("draft_max", it) }
                    draftBackend?.takeIf { it.isNotBlank() }
                        ?.let { config.put("draft_backend", it) }
                }
                // SDT n-gram state for this load. The engine
                // default is off, so the wire field always says
                // which state was decided here, and only for a
                // real SDT file: spec_type "none" on a llama
                // draft load would disable that draft. A renamed
                // SDT file is recognised by its GGUF
                // sdt.format_version, not its filename.
                if (sdtNgramEnabled != null && isSdtModel(path)) {
                    config.put(
                        "spec_type",
                        if (sdtNgramEnabled) "ngram-map-k" else "none",
                    )
                }
                if (!effectiveMmproj.isNullOrBlank()) config.put("mmproj_path", effectiveMmproj)
                if (embedding && !bitNet) config.put("embedding", true)
                // Snapdragon Hexagon toggle (default on when detected;
                // the engine decides honestly per quant/device).
                config.put("use_npu", prefs.npuEnabled)
                nBatch?.let { config.put("n_batch", it) }
                nUbatch?.let { config.put("n_ubatch", it) }
                nThreads?.let { config.put("n_threads", it) }
                useMlock?.let { config.put("use_mlock", it) }
                useMmap?.let { config.put("use_mmap", it) }
                flashAttn?.takeIf { it.isNotBlank() }?.let { config.put("flash_attn", it) }
                cacheTypeK?.takeIf { it.isNotBlank() }?.let { config.put("cache_type_k", it) }
                cacheTypeV?.takeIf { it.isNotBlank() }?.let { config.put("cache_type_v", it) }
                val nativeLoaded = if (onStage != null) {
                    // Real stages from the engine (starting /
                    // loading weights / ready), called on the
                    // native worker thread.
                    bridgeToResult(
                        SafeBridge.loadModelWithStages(
                            config.toString(),
                            object : LoadStageCallback {
                                override fun onStage(stage: String) = onStage(stage)
                            },
                        ),
                    ) { }
                } else {
                    bridgeToResult(SafeBridge.loadModel(config.toString())) { }
                }
                if (nativeLoaded.isSuccess) _modelLoaded.value = true
                return@withContext nativeLoaded
            }
            // HTTP fallback: the only honest stages are the ones
            // this side can see — starting the local server, then
            // waiting on the load request, then ready.
            onStage?.invoke("starting")
            val base = prepareHttp()
            val ensured = ensureLocalServer()
            if (ensured.isFailure) {
                return@withContext Result.failure(ensured.exceptionOrNull() ?: IOException("Server start failed"))
            }
            onStage?.invoke("loading")
            val loaded = http.load(
                base, path, backend, ngl, ctx,
                nBatch = nBatch, nUbatch = nUbatch, nThreads = nThreads,
                useMlock = useMlock, useMmap = useMmap, flashAttn = flashAttn,
                cacheTypeK = cacheTypeK, cacheTypeV = cacheTypeV,
                draftPath = draftModelPath, draftMax = draftMax,
                draftBackend = draftBackend,
            )
            if (loaded.isSuccess) {
                _modelLoaded.value = true
                onStage?.invoke("ready")
            }
            loaded
        }

    /**
     * Loads a model with the advanced defaults from Settings (batch,
     * threads, mlock/mmap, flash attention, KV cache types). The mapping
     * from prefs to [LoadRequest] fields lives here and nowhere else, so
     * the chat and models screens can never drift apart.
     */
    suspend fun loadModelWithDefaults(
        path: String,
        backend: String?,
        ngl: Int,
        ctx: Int,
        draftModelPath: String? = null,
        mmprojPath: String? = null,
        embedding: Boolean = false,
        sdtNgramEnabled: Boolean? = null,
        onStage: ((String) -> Unit)? = null,
    ): Result<Unit> = loadModel(
        path, backend, ngl, ctx,
        // Speculative decoding is Pro-only and opt-in: outside
        // Pro mode (or with the toggle off) the draft never
        // rides along, whatever path is stored.
        draftModelPath = if (prefs.proMode && prefs.speculativeEnabled && !embedding) {
            draftModelPath ?: prefs.draftModelPath
        } else {
            null
        },
        draftMax = prefs.draftLength,
        draftBackend = prefs.draftBackend,
        mmprojPath = mmprojPath,
        embedding = embedding,
        nBatch = prefs.defaultNBatch,
        nUbatch = prefs.defaultNUbatch,
        nThreads = prefs.defaultNThreads,
        useMlock = prefs.defaultMlock?.let { it == "on" },
        useMmap = prefs.defaultMmap?.let { it == "on" },
        flashAttn = prefs.defaultFlashAttn,
        cacheTypeK = prefs.defaultCacheTypeK,
        cacheTypeV = prefs.defaultCacheTypeV,
        // Stored mode by default: explicit on loads with
        // n-gram, explicit off and auto both load without it
        // (auto is ordinary-chat off; the chat passes true
        // itself for a code/edit turn, and the same-prompt
        // test forces either state per run).
        sdtNgramEnabled = sdtNgramEnabled
            ?: (prefs.sdtNgramMode == "on"),
        onStage = onStage,
    )

    /** Abort an in-flight load (native: kills the sidecar
     *  mid-load; the load call then returns a cancelled error).
     *  HTTP fallback has no cancel endpoint, so this is a no-op
     *  there and the load finishes or fails on its own. */
    fun cancelLoad() {
        tucyChat.stop()
        if (nativeAvailable) SafeBridge.cancelLoad()
    }

    /** Background-guard unload: refuses while a generation is
     * in flight (returns false, model untouched) so leaving
     * the app mid-thinking can never error the reply. */
    suspend fun unloadModelIfIdle(): Boolean {
        if (_generationActive.value) return false
        return unloadModel().isSuccess
    }

    suspend fun unloadModel(): Result<Unit> = withContext(Dispatchers.IO) {
        if (tucyChat.isAlive) {
            tucyChat.stop()
            _modelLoaded.value = false
            return@withContext Result.success(Unit)
        }
        val result = if (nativeAvailable) {
            bridgeToResult(SafeBridge.unloadModel()) { }
        } else {
            http.unload(prepareHttp())
        }
        if (result.isSuccess) _modelLoaded.value = false
        result
    }

    fun listModels(): List<ModelFile> = dataDirs.listModels()

    // -------------------------------------------------------------- vibebench

    /**
     * A Vibe Bench run and the leaderboard entry the engine built for it.
     * [entryJson] is the Rust-built [CatalogEntry] JSON (real-device
     * profile, throughput pillars, seed-inherited quality pillars) — the
     * exact payload [submitLeaderboard] posts. Null in HTTP fallback mode,
     * where submitting is unavailable.
     */
    data class VibeBenchOutcome(val result: VibeBenchResult, val entryJson: String?)

    suspend fun runVibeBench(
        path: String,
        budgetSecs: Int,
        backend: com.vibelocal.app.core.BenchmarkBackend,
        gpuOffloadFraction: Double? = null,
        nThreads: Int? = null,
        draftPath: String? = null,
        draftMax: Int? = null,
        draftBackend: String? = null,
        smallProbe: Boolean = false,
    ): Result<VibeBenchOutcome> =
        withGenerationActive { withContext(Dispatchers.IO) {
            val result = if (nativeAvailable) {
                bridgeToResult(
                    SafeBridge.runVibeMark(
                        path,
                        budgetSecs,
                        DeviceProfile.profileId,
                        DeviceProfile.deviceLabel,
                        backend.wire,
                        gpuOffloadFraction ?: 0.0,
                        nThreads ?: 0,
                        draftPath ?: "",
                        draftMax ?: 0,
                        draftBackend ?: "",
                        smallProbe,
                    ),
                ) { raw ->
                    // The native call returns {"vibemark": {...}, "entry": {...}}.
                    val root = raw as JSONObject
                    VibeBenchOutcome(
                        result = VibeBenchResult.fromJson(root.optJSONObject("vibemark") ?: root),
                        entryJson = root.optJSONObject("entry")?.toString(),
                    )
                }
            } else {
                http.vibebench(prepareHttp(), path, budgetSecs, backend.wire, gpuOffloadFraction, nThreads, draftPath, draftMax, draftBackend, smallProbe)
                    .map { VibeBenchOutcome(it, null) }
            }
            if (result.isSuccess) _modelLoaded.value = true
            result
        } }

    suspend fun submitLeaderboard(entryJson: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!nativeAvailable) {
            Result.failure(IOException(context.getString(R.string.vb_submit_unavailable_http)))
        } else {
            bridgeToResult(SafeBridge.submitLeaderboard(entryJson)) { }
        }
    }

    // ------------------------------------------------------------------ chat

    /**
     * Both modes send the structured OpenAI messages array built from
     * [history]: native mode via JNI `chatMessages`, HTTP mode via
     * POST /v1/chat/completions with the extra strip_think flag.
     * [history] must already include the newest user message. [prompt] is
     * the latest user text, kept for call-site compatibility.
     * [sampling] is forwarded to the engine (native) or the remote server
     * (HTTP); absent fields mean the engine default.
     */
    suspend fun chat(prompt: String, history: List<ChatMessage>, stripThink: Boolean, sampling: GenerationSettings = GenerationSettings.DEFAULT): Result<String> =
        chatJson(buildMessagesArray(history), stripThink, sampling)

    /**
     * Same as [chat] but with a caller-built messages array. Used for
     * multimodal turns: a user message may carry a content-part array
     * (`[{"type":"text",...},{"type":"image_url",...}]`) which the engine
     * preserves verbatim for llama-server (the builtin fallback reads only
     * the text parts). Plain-string messages behave exactly like [chat].
     */
    suspend fun chatJson(messagesJson: JSONArray, stripThink: Boolean, sampling: GenerationSettings = GenerationSettings.DEFAULT): Result<String> =
        withGenerationActive { withContext(Dispatchers.IO) {
            if (tucyChat.isAlive) {
                tucyChat.turn(messagesJson, sampling.maxTokens) { _, _ -> true }
                    .map { it.content }
            } else if (nativeAvailable) {
                bridgeToResult(
                    SafeBridge.chatMessages(
                        messagesJson.toString(),
                        stripThink,
                        sampling.toSamplingJson().toString(),
                    ),
                ) { data ->
                    extractChatContent(data) ?: throw JSONException("No content in chat response")
                }
            } else {
                http.chat(prepareHttp(), messagesJson, model = null, stripThink = stripThink, sampling = sampling)
            }
        } }

    /**
     * Same as [chatJson] but returns the reply with its usage and
     * timing ([ChatReplyStats]) for the message-details line: date/time,
     * token speed, token usage, model, reply duration, thinking tokens.
     * Anything the engine shape does not carry stays null.
     */
    suspend fun chatDetailed(messagesJson: JSONArray, stripThink: Boolean, sampling: GenerationSettings = GenerationSettings.DEFAULT): Result<ChatReplyStats> =
        withGenerationActive { withContext(Dispatchers.IO) {
            if (tucyChat.isAlive) {
                tucyChat.turn(messagesJson, sampling.maxTokens) { _, _ -> true }
            } else if (nativeAvailable) {
                bridgeToResult(
                    SafeBridge.chatMessages(
                        messagesJson.toString(),
                        stripThink,
                        sampling.toSamplingJson().toString(),
                    ),
                ) { data ->
                    parseChatReply(data) ?: throw JSONException("No content in chat response")
                }
            } else {
                http.chatRaw(prepareHttp(), messagesJson, model = null, stripThink = stripThink, sampling = sampling)
                    .mapCatching { parseChatReply(it) ?: throw JSONException("No content in chat response") }
            }
        } }

    /**
     * Streaming [chatDetailed]: [onDelta] receives each piece of
     * the reply as it generates (thinking pieces flagged) on a
     * native worker thread — it must be cheap and thread-safe.
     * Returning false stops generation natively; the result is
     * then the partial reply with `cancelled = true`. The HTTP
     * fallback has no streaming shape, so it emits the finished
     * reply as a single delta (honest: no fake typing) and a stop
     * there only discards the result, as before.
     */
    suspend fun chatDetailedStreaming(
        messagesJson: JSONArray,
        stripThink: Boolean,
        sampling: GenerationSettings = GenerationSettings.DEFAULT,
        onDelta: (text: String, thinking: Boolean) -> Boolean,
    ): Result<ChatReplyStats> =
        withGenerationActive { withContext(Dispatchers.IO) {
            if (tucyChat.isAlive) {
                tucyChat.turn(messagesJson, sampling.maxTokens, onDelta)
            } else if (nativeAvailable) {
                bridgeToResult(
                    SafeBridge.chatMessagesStreaming(
                        messagesJson.toString(),
                        stripThink,
                        sampling.toSamplingJson().toString(),
                        object : ChatStreamCallback {
                            override fun onDelta(text: String, thinking: Boolean): Boolean =
                                onDelta(text, thinking)
                        },
                    ),
                ) { data ->
                    parseChatReply(data) ?: throw JSONException("No content in chat response")
                }
            } else {
                val result = http.chatRaw(
                    prepareHttp(), messagesJson, model = null,
                    stripThink = stripThink, sampling = sampling,
                ).mapCatching {
                    parseChatReply(it) ?: throw JSONException("No content in chat response")
                }
                result.getOrNull()?.let { stats ->
                    if (stats.content.isNotEmpty()) onDelta(stats.content, false)
                }
                result
            }
        } }

    // ---------------------------------------------------------------- guards

    /** Best-effort: feeds device temperature into the native governor. */
    suspend fun setThermalReading(celsius: Double) {
        if (nativeAvailable) {
            withContext(Dispatchers.IO) { SafeBridge.setThermalReading(celsius) }
        }
    }

    /** Best-effort: keeps the native idle timer in sync with the UI setting. */
    suspend fun setIdleTimeout(seconds: Int) {
        if (nativeAvailable) {
            withContext(Dispatchers.IO) { SafeBridge.setIdleTimeout(seconds) }
        }
    }

    // ------------------------------------------------------------- vibe grid

    /**
     * Start the pull-based worker agent (native only; outward connections).
     * [capabilities] are the explicit labels to advertise (llm, vision,
     * embed_rag, stt, tts, ...); empty = auto-detect on the Rust side.
     */
    suspend fun gridAgentStart(workers: Int, capabilities: List<String> = emptyList()): Result<JSONObject> = withContext(Dispatchers.IO) {
        if (!nativeAvailable) {
            return@withContext Result.failure(IOException("Worker node requires the native engine"))
        }
        // Back the llm capability: agent probes/serves :20129.
        // If that server cannot start, do not join advertising
        // llm (explicitly, or via auto-detect when no labels were
        // chosen) — the coordinator would route llm jobs here to
        // fail. An explicit non-llm selection may still start.
        val ensured = ensureLocalServer()
        if (ensured.isFailure && (capabilities.isEmpty() || "llm" in capabilities)) {
            return@withContext Result.failure(
                ensured.exceptionOrNull()
                    ?: IOException("Local LLM server failed to start; not advertising llm")
            )
        }
        val dir = dataDirs.dataDirPath
        bridgeToResult(
            SafeBridge.clusterAgentStart(
                prefs.gridCoordinator, prefs.gridKey, workers,
                prefs.gridDisplayName.ifBlank { android.os.Build.MODEL ?: "android" }, dir,
                capabilities.joinToString(","),
                JSONObject()
                    .put("display_name", prefs.gridDisplayName)
                    // Capability, not current role: hub_capable
                    // means "can act as hub" (hub election filters
                    // on it), and this device always can — the
                    // full UI is here. gridHubMode is only which
                    // face it shows now; sending it made a
                    // node-mode phone ineligible to ever take over
                    // as hub.
                    .put("hub_capable", true)
                    .put("wifi_approved", prefs.gridWifiApproved)
                    .put("always_ready", prefs.gridAlwaysReady)
                    .toString(),
            )
        ) { it as JSONObject }
    }

    /**
     * Discover Vibe Grid coordinators on the LAN via the
     * VIBE_GRID_DISCOVER_V1 UDP broadcast (:20132). Returns base URLs
     * ("http://host:port") ready to paste into the coordinator field;
     * an empty list means nobody answered within [timeoutMs].
     */
    suspend fun gridDiscover(timeoutMs: Long = 1500): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!nativeAvailable) {
            return@withContext Result.failure(IOException("Grid discovery requires the native engine"))
        }
        // Many Android Wi-Fi stacks filter broadcast replies without this.
        val wm = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val lock = wm?.createMulticastLock("vibe-grid-discover")?.apply {
            setReferenceCounted(false); acquire()
        }
        try {
        bridgeToResult(SafeBridge.clusterDiscoverJson(timeoutMs)) { data ->
            val urls = mutableListOf<String>()
            val arr = data as? org.json.JSONArray
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val host = o.optString("host")
                val port = o.optInt("coordinator_port", 7900)
                if (host.isNotBlank()) urls.add("http://$host:$port")
            }
            urls.distinct()
        }
        } finally {
            try { lock?.release() } catch (e: Exception) { }
        }
    }

    suspend fun gridAgentStop(): Result<Unit> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.clusterAgentStop()) { Unit }
        } else {
            Result.failure(IOException("Worker node requires the native engine"))
        }
    }

    /** Fleet health + state; HTTP fallback talks to the coordinator directly. */
    suspend fun gridStatus(): Result<JSONObject> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.clusterStatusJson(prefs.gridCoordinator, prefs.gridKey)) { it as JSONObject }
        } else {
            gridHttpGet("/healthz").mapCatching { health ->
                val state = gridHttpGet("/api/v1/state").getOrThrow()
                JSONObject().put("health", health).put("state", state)
            }
        }
    }

    /** MoE expert shard plan across the live fleet. */
    suspend fun gridPlanMoe(modelId: String, context: Int): Result<JSONObject> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.clusterPlanMoeJson(modelId, context, prefs.gridCoordinator, prefs.gridKey)) { it as JSONObject }
        } else {
            // Without native, plan against the local device only via the
            // Vibe-Link proxy if reachable; otherwise report the limitation.
            Result.failure(IOException("MoE planning requires the native engine"))
        }
    }

    suspend fun gridSubmitJob(body: JSONObject): Result<JSONObject> = withContext(Dispatchers.IO) {
        gridHttpPost("/api/v1/jobs", body).mapCatching { it as JSONObject }
    }

    /** Hub control command for one node; delivered on its next poll. */
    suspend fun gridNodeCommand(nodeId: String, body: JSONObject): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            gridHttpPost("/api/v1/nodes/$nodeId/command", body).mapCatching { it as JSONObject }
        }

    suspend fun gridCancelJob(jobId: String): Result<Unit> = withContext(Dispatchers.IO) {
        gridHttpPost("/api/v1/jobs/$jobId/cancel", JSONObject()).map { Unit }
    }

    suspend fun gridCoordinatorStart(addr: String, protectArtifacts: Boolean): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            if (!nativeAvailable) {
                return@withContext Result.failure(IOException("Coordinator requires the native engine"))
            }
            val statePath = java.io.File(dataDirs.dataDirPath, "grid-state.json.gz").absolutePath
            bridgeToResult(SafeBridge.clusterCoordinatorStart(addr, prefs.gridKey, protectArtifacts, statePath)) { it as JSONObject }
        }

    suspend fun gridCoordinatorStop(): Result<Unit> = withContext(Dispatchers.IO) {
        if (nativeAvailable) {
            bridgeToResult(SafeBridge.clusterCoordinatorStop()) { Unit }
        } else {
            Result.failure(IOException("Coordinator requires the native engine"))
        }
    }

    /** Finished job output (artifact), as text for display. */
    suspend fun gridJobArtifact(jobId: String): Result<String> = withContext(Dispatchers.IO) {
        http.getText(prefs.gridCoordinator, "/api/v1/jobs/$jobId/artifact", gridHeaders())
    }

    private fun gridHeaders(): Map<String, String> =
        prefs.gridKey.takeIf { it.isNotBlank() }
            ?.let { mapOf("X-Compost-Key" to it) } ?: emptyMap()

    private suspend fun gridHttpGet(path: String): Result<Any> =
        http.getJson(prefs.gridCoordinator, path, gridHeaders())

    private suspend fun gridHttpPost(path: String, body: JSONObject): Result<Any> =
        http.postJson(prefs.gridCoordinator, path, body, gridHeaders())

    companion object {
        const val DEFAULT_PORT = 20129
        const val LOCAL_BASE = "http://127.0.0.1:$DEFAULT_PORT"
    }
}