package com.vibelocal.app.data

import android.content.Context
import com.vibelocal.app.core.ChatReplyStats
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Normal-chat backend for raw `.sdt` Tucy containers.
 *
 * The chat server only serves GGUF, so a `.sdt` model runs in
 * the packaged native chat runner (`libtucy_chat.so --jsonl`):
 * one JSON object per stdin line, `{"prompt": "..."}`, token
 * and done JSON lines back on stdout, load/stats lines on
 * stderr. The runner keeps its per-loop KV/GDP cache across
 * turns, so this class tracks which user turns the resident
 * process has already consumed: a follow-up turn sends only
 * the new user text, while an edited, regenerated or switched
 * conversation restarts the runner and replays the earlier
 * user turns silently (greedy package defaults make the
 * replay land on the same cache the original turns built).
 *
 * Loop count: `n_recurrent_loops` from `phone_config.json`
 * beside the model file is the default (user decision,
 * 2026-12-31); without that file the runner's own fallback
 * applies and is reported as 2 here. The tokenizer is
 * `tokenizer.json` beside the model, as in the phone package.
 * Sampling is the package default (greedy, repetition penalty
 * 1.05, stop ids 11/13) baked into the runner; app sampling
 * fields other than a token cap are not forwarded, because
 * the runner fixes them at spawn and a mid-chat respawn to
 * change temperature would lose the cache.
 */
class TucyChatRunner(private val context: Context) {

    @Volatile
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var stderrThread: Thread? = null

    @Volatile
    var loadedPath: String? = null
        private set

    @Volatile
    var loops: Int = 2
        private set

    @Volatile
    var threads: Int = 2
        private set

    @Volatile
    var loadSecs: Double? = null
        private set

    @Volatile
    private var pinnedBigCores: Boolean = false

    @Volatile
    private var lastStderr: String = ""

    /** System line the resident process was spawned with. */
    private var spawnedSystem: String? = null

    /** User turns already consumed by the resident cache. */
    private var consumedUsers: List<String> = emptyList()

    private val turnMutex = Mutex()

    val isAlive: Boolean get() = process?.isAlive == true && loadedPath != null

    private fun binaryFile(): File = File(
        context.applicationInfo.nativeLibraryDir ?: "",
        "libtucy_chat.so",
    )

    /** Loops declared beside the model, or null when the
     *  package config is absent/unreadable. */
    fun phoneConfigLoops(modelPath: String): Int? {
        val config = File(File(modelPath).parentFile, "phone_config.json")
        if (!config.isFile) return null
        return runCatching {
            val root = JSONObject(config.readText())
            val arch = root.optJSONObject("architecture") ?: root
            arch.optInt("n_recurrent_loops", 0).takeIf { it in 1..4 }
        }.getOrNull()
    }

    /**
     * Spawn the runner and wait for its loaded line. Blocking;
     * call on an IO dispatcher. [system] null keeps the package
     * identity line inside the runner.
     */
    fun start(
        path: String,
        nThreads: Int?,
        system: String?,
        onStage: ((String) -> Unit)? = null,
    ): Result<Unit> {
        stop()
        val binary = binaryFile()
        if (!binary.exists()) {
            return Result.failure(
                IOException(
                    "Tucy chat runner (libtucy_chat.so) is not " +
                        "packaged in this build.",
                ),
            )
        }
        val model = File(path)
        if (!model.isFile) {
            return Result.failure(IOException("Model file not found: $path"))
        }
        val tokenizer = File(model.parentFile, "tokenizer.json")
        if (!tokenizer.isFile) {
            return Result.failure(
                IOException(
                    "Tucy needs tokenizer.json beside the .sdt " +
                        "file (the phone package layout).",
                ),
            )
        }
        val useThreads = (nThreads ?: 2).coerceIn(1, 8)
        val useLoops = phoneConfigLoops(path) ?: 2
        val args = mutableListOf(
            binary.absolutePath,
            path,
            "--jsonl",
            "--threads", useThreads.toString(),
            "--loops", useLoops.toString(),
            "--max-new", MAX_NEW_TOKENS.toString(),
        )
        if (!system.isNullOrBlank()) {
            args += listOf("--system", system)
        }
        onStage?.invoke("starting")
        val startedAt = System.nanoTime()
        val proc = try {
            ProcessBuilder(args).start()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        process = proc
        writer = BufferedWriter(
            OutputStreamWriter(proc.outputStream, Charsets.UTF_8),
        )
        reader = BufferedReader(
            InputStreamReader(proc.inputStream, Charsets.UTF_8),
        )
        lastStderr = ""
        pinnedBigCores = false
        val loadedLatch = CountDownLatch(1)
        stderrThread = Thread {
            runCatching {
                BufferedReader(
                    InputStreamReader(proc.errorStream, Charsets.UTF_8),
                ).forEachLine { line ->
                    android.util.Log.i("VibeTucyChat", line)
                    if (line.isNotBlank()) lastStderr = line
                    if (line.contains("[tucy-chat] loaded")) {
                        pinnedBigCores = line.contains("pinned=6,7")
                        loadedLatch.countDown()
                    }
                }
            }
            // Process ended (or stderr closed): never leave a
            // start() waiting on a latch that cannot fire.
            loadedLatch.countDown()
        }.apply {
            isDaemon = true
            name = "tucy-chat-stderr"
            start()
        }
        onStage?.invoke("loading")
        val signalled = loadedLatch.await(LOAD_TIMEOUT_SECS, TimeUnit.SECONDS)
        if (!signalled || !proc.isAlive) {
            val reason = lastStderr.takeIf { it.isNotBlank() }
                ?: "Tucy runner exited during load."
            stop()
            return Result.failure(IOException(reason))
        }
        loadedPath = path
        loops = useLoops
        threads = useThreads
        loadSecs = (System.nanoTime() - startedAt) / 1e9
        spawnedSystem = system?.takeIf { it.isNotBlank() }
        consumedUsers = emptyList()
        onStage?.invoke("ready")
        return Result.success(Unit)
    }

    /** Kill the resident runner (unload / cancel load / stop
     *  generation). The next chat turn needs a fresh load. */
    fun stop() {
        val proc = process
        process = null
        loadedPath = null
        consumedUsers = emptyList()
        spawnedSystem = null
        runCatching { writer?.close() }
        writer = null
        reader = null
        if (proc != null && proc.isAlive) {
            proc.destroy()
            if (!proc.waitFor(2, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
            }
        }
        stderrThread = null
    }

    /**
     * One chat turn from the app's OpenAI-shaped messages.
     * [onDelta] returning false stops generation by killing
     * the runner; the partial reply comes back cancelled and
     * the model must be reloaded before the next turn (the
     * cache dies with the process, honestly reported through
     * [isAlive] / status rather than silently rebuilt).
     */
    suspend fun turn(
        messagesJson: JSONArray,
        maxTokens: Int?,
        onDelta: (text: String, thinking: Boolean) -> Boolean,
    ): Result<ChatReplyStats> = turnMutex.withLock {
        runCatching {
            val parsed = parseMessages(messagesJson)
            val path = loadedPath
                ?: throw IOException("Tucy model is not loaded.")
            if (!isAlive) throw IOException("Tucy runner is not running.")
            // The app system prompt is deliberately not
            // forwarded: Tucy's identity and English-only
            // behaviour were trained and gated on the package
            // system line, and swapping in a generic assistant
            // profile risks exactly the identity leak the gate
            // measured. parsed.system is read only to keep the
            // message shape explicit here.
            val extendsCache = spawnedSystem == null &&
                parsed.users.size == consumedUsers.size + 1 &&
                parsed.users.dropLast(1) == consumedUsers
            if (!extendsCache) {
                // Edited / regenerated / switched conversation:
                // restart and replay earlier user turns so the
                // cache matches this history, then stream the
                // newest turn.
                val restart = start(path, threads, system = null)
                restart.getOrThrow()
                for (earlier in parsed.users.dropLast(1)) {
                    runOneTurn(earlier, maxTokens = null) { _, _ -> true }
                    consumedUsers = consumedUsers + earlier
                }
            }
            val stats = runOneTurn(parsed.users.last(), maxTokens, onDelta)
            if (!stats.cancelled) {
                consumedUsers = consumedUsers + parsed.users.last()
            }
            stats
        }
    }

    private data class ParsedMessages(
        val system: String?,
        val users: List<String>,
    )

    private fun parseMessages(messagesJson: JSONArray): ParsedMessages {
        var system: String? = null
        val users = mutableListOf<String>()
        for (i in 0 until messagesJson.length()) {
            val msg = messagesJson.optJSONObject(i) ?: continue
            val role = msg.optString("role")
            val text = contentText(msg)
            when (role) {
                "system" -> if (system == null && text.isNotBlank()) {
                    system = text
                }
                "user" -> users += text
                // Assistant turns are already in the runner
                // cache (or rebuilt by replay); tool results
                // arrive as user text from the app tool loop.
                else -> Unit
            }
        }
        require(users.isNotEmpty()) { "No user message to send." }
        return ParsedMessages(system, users)
    }

    private fun contentText(msg: JSONObject): String {
        val content = msg.opt("content")
        if (content is String) return content
        if (content is JSONArray) {
            val parts = mutableListOf<String>()
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                when (part.optString("type")) {
                    "text" -> parts += part.optString("text")
                    "image_url", "input_audio", "video_url" ->
                        throw IOException(
                            "Tucy A Chat is text-only; remove the " +
                                "attachment to send this turn.",
                        )
                }
            }
            return parts.joinToString("\n")
        }
        return ""
    }

    private fun runOneTurn(
        prompt: String,
        maxTokens: Int?,
        onDelta: (text: String, thinking: Boolean) -> Boolean,
    ): ChatReplyStats {
        val out = writer ?: throw IOException("Tucy runner is not running.")
        val input = reader ?: throw IOException("Tucy runner is not running.")
        out.write(JSONObject().put("prompt", prompt).toString())
        out.newLine()
        out.flush()
        val content = StringBuilder()
        var generated = 0L
        while (true) {
            val line = input.readLine()
                ?: throw IOException(
                    lastStderr.takeIf { it.isNotBlank() }
                        ?: "Tucy runner ended mid-reply.",
                )
            if (line.isBlank()) continue
            val json = runCatching { JSONObject(line) }.getOrNull()
                ?: continue
            when (json.optString("event")) {
                "token" -> {
                    val text = json.optString("text")
                    if (text.isEmpty()) continue
                    content.append(text)
                    generated++
                    val capHit = maxTokens != null &&
                        generated >= maxTokens
                    if (!onDelta(text, false) || capHit) {
                        // No in-band stop in the runner protocol:
                        // killing it is the honest stop, and the
                        // partial reply is reported cancelled.
                        val partial = content.toString()
                        val modelName =
                            loadedPath?.substringAfterLast('/')
                        stop()
                        return ChatReplyStats(
                            content = partial,
                            promptTokens = null,
                            completionTokens = generated,
                            tokensPerSec = null,
                            elapsedSecs = null,
                            thinkingTokens = 0,
                            model = modelName,
                            cancelled = true,
                            truncated = capHit,
                            nThreads = threads,
                            perfCores = if (pinnedBigCores) {
                                listOf(6, 7)
                            } else {
                                emptyList()
                            },
                        )
                    }
                }
                "done" -> {
                    val decodeSecs = json.optDouble("decode_secs")
                        .takeIf { it > 0 }
                    val generatedTokens = json.optLong("generated_tokens")
                    val decodeTokens =
                        if (generatedTokens > 0) generatedTokens - 1 else 0
                    val prefillSecs = json.optDouble("prefill_secs")
                        .takeIf { it > 0 }
                    return ChatReplyStats(
                        content = content.toString(),
                        promptTokens = json.optLong("prompt_tokens"),
                        completionTokens = generatedTokens,
                        tokensPerSec = json.optDouble("decode_tok_s")
                            .takeIf { it > 0 },
                        elapsedSecs = (prefillSecs ?: 0.0) +
                            (decodeSecs ?: 0.0),
                        decodeTokens = decodeTokens,
                        decodeSecs = decodeSecs,
                        thinkingTokens = 0,
                        prefillTokens = json.optLong("prompt_tokens"),
                        prefillSecs = prefillSecs,
                        prefillTokensPerSec =
                            json.optDouble("prefill_tok_s")
                                .takeIf { it > 0 },
                        model = loadedPath?.substringAfterLast('/'),
                        truncated = json.optString("stop") == "max_new",
                        nThreads = threads,
                        perfCores = if (pinnedBigCores) {
                            listOf(6, 7)
                        } else {
                            emptyList()
                        },
                    )
                }
                "error" -> throw IOException(
                    json.optString("message").ifBlank {
                        "Tucy runner reported an error."
                    },
                )
            }
        }
    }

    companion object {
        /** Runner per-turn generation cap; the app token cap
         *  can only stop earlier (by killing the runner). */
        const val MAX_NEW_TOKENS = 512
        private const val LOAD_TIMEOUT_SECS = 600L
    }
}
