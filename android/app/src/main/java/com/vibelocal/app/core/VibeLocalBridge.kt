package com.vibelocal.app.core

/**
 * Raw JNI surface of the Vibe Local engine.
 *
 * Contract (must match the Rust `vibe-local-jni` crate exactly):
 * every function returns a JSON string of shape
 *   {"ok":true,"data":...}   or   {"ok":false,"error":"..."}
 *
 * These are instance methods on the Kotlin `object` singleton (INSTANCE);
 * the Rust side binds them via JNI RegisterNatives or the
 * Java_com_vibelocal_app_core_VibeLocalBridge_<name> symbol convention.
 *
 * NEVER call these directly from UI code — go through [SafeBridge], which
 * catches UnsatisfiedLinkError / JSON errors and wraps results in [BridgeResult].
 */
/**
 * Sink for streamed reply deltas, called from the native engine
 * worker thread (never the UI thread) as each piece of the reply
 * is generated. [thinking] marks reasoning text that must not be
 * shown as the answer. Return false to stop generation: the
 * engine closes the server connection, generation really stops,
 * and the partial reply comes back with `cancelled: true`.
 * Implementations must be cheap, thread-safe, and must NEVER call
 * back into the bridge (the native state lock is held for the
 * whole chat call — re-entry would deadlock).
 */
interface ChatStreamCallback {
    fun onDelta(text: String, thinking: Boolean): Boolean
}

/**
 * Sink for real model-load stages ("starting" / "loading" /
 * "ready"), called from the native engine worker thread. Same
 * threading rules as [ChatStreamCallback].
 */
interface LoadStageCallback {
    fun onStage(stage: String)
}

/**
 * Sink for Rust-downloader progress, called from the native worker
 * thread at most every ~200 ms and on stage changes
 * ("connecting" / "downloading" / "retrying" / "stalled" /
 * "verifying"). Return false to cancel; the partial file is kept
 * for resume. Same threading rules as [ChatStreamCallback].
 */
interface DownloadCallback {
    fun onProgress(done: Long, total: Long, stage: String, attempt: Int): Boolean
}

object VibeLocalBridge {

    init {
        // Trigger the one-time System.loadLibrary attempt. Failure is tolerated:
        // SafeBridge checks NativeLib.isAvailable before every call.
        NativeLib.ensureLoaded()
    }

    external fun scanHardware(): String

    external fun recommend(): String

    external fun inspectGguf(path: String): String

    // Kept name: the JNI symbol Java_..._runVibeMark is fixed by the
    // native side (crates/vibe-local-jni kept it deliberately); renaming
    // this declaration would break the link at runtime.
    external fun runVibeMark(path: String, budgetSecs: Int, profileId: String, deviceLabel: String, backend: String, gpuOffloadFraction: Double, nThreads: Int, draftPath: String, draftMax: Int, draftBackend: String, smallProbe: Boolean): String

    external fun leaderboard(profile: String): String

    external fun submitLeaderboard(entryJson: String): String

    external fun startServer(port: Int, lan: Boolean, token: String, dataDir: String): String

    external fun stopServer(): String

    external fun serverStatus(): String

    external fun chat(prompt: String, stripThink: Boolean): String

    /** LoadRequest JSON: path required; ctx 0/omitted auto-sizes; optional
     *  draft_model_path / draft_max / draft_backend for speculative decoding,
     *  mmproj_path for vision models, embedding=true for embedding mode. */
    external fun loadModel(configJson: String): String

    /** JSON array of OpenAI-style {"role","content"} messages (multi-turn).
     *  [samplingJson] is the `GenerationSettings` wire object (sampling
     *  fields plus optional `max_tokens`); "{}" = engine defaults. */
    external fun chatMessages(messagesJson: String, stripThink: Boolean, samplingJson: String): String

    /** Streaming [chatMessages]: deltas go to [callback] as they
     *  generate; the return value is the same final-reply envelope.
     *  A false return from the callback stops generation natively
     *  and the partial reply returns with `cancelled: true`. */
    external fun chatMessagesStreaming(
        messagesJson: String,
        stripThink: Boolean,
        samplingJson: String,
        callback: ChatStreamCallback,
    ): String

    /** [loadModel] with real load stages reported to [callback]
     *  ("starting" / "loading" / "ready" — no invented %). */
    external fun loadModelWithStages(configJson: String, callback: LoadStageCallback): String

    /** Abort an in-flight [loadModel]/[loadModelWithStages]: the
     *  engine kills the sidecar mid-load and the load call returns
     *  a "load cancelled by user" error. Safe to call while a load
     *  is blocked on another thread; no-op when idle. */
    external fun cancelLoad(): String

    /** Blocking weak-network download (Range resume, stall
     *  detection, backoff retries, SHA-256 verify) in Rust.
     *  [specJson]: {"id","url","dest","size","sha256","headers"}.
     *  Error envelope carries "kind": cancelled | hard |
     *  hash_mismatch | exhausted. Worker thread only. */
    external fun downloadFile(specJson: String, callback: DownloadCallback): String

    /** Stop the in-flight [downloadFile] with this id; partial kept. */
    external fun cancelDownload(id: String): String

    external fun unloadModel(): String

    external fun setThermalReading(celsius: Double): String

    external fun setIdleTimeout(seconds: Int): String

    /** Pass the app's `nativeLibraryDir` so the engine can find the
     *  packaged `libllama_server.so`. Call once at app startup, before
     *  any other bridge call (see `VibeLocalApp.onCreate`); a later call
     *  fails honestly on the Rust side. */
    external fun setNativeLibraryDir(dir: String): String

    // --- Vibe Grid cluster (compost v0.7.0 wire-compatible) ---

    /** [capabilities]: comma-separated labels ("llm,embed_rag") or a JSON
     *  array; empty string = auto-detect on the Rust side. */
    external fun clusterAgentStart(coordinatorUrl: String, key: String, workers: Int, name: String, dataDir: String, capabilities: String, optionsJson: String): String

    /** Broadcasts VIBE_GRID_DISCOVER_V1 on UDP :20132 and returns the
     *  discovered coordinators as a JSON array in the data envelope. */
    external fun clusterDiscoverJson(timeoutMs: Long): String

    external fun clusterAgentStop(): String

    external fun clusterStatusJson(coordinatorUrl: String, key: String): String

    external fun clusterPlanMoeJson(modelId: String, context: Int, coordinatorUrl: String, key: String): String

    external fun clusterCoordinatorStart(addr: String, key: String, protectArtifacts: Boolean, statePath: String): String

    external fun clusterCoordinatorStop(): String
}