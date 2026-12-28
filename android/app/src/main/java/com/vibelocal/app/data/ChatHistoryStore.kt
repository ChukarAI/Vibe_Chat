package com.vibelocal.app.data

import com.vibelocal.app.core.ChatMessage
import com.vibelocal.app.core.ChatRoles
import com.vibelocal.app.core.ReplyReference
import com.vibelocal.app.core.parseAiReactionMarker
import com.vibelocal.app.core.parseReactionEmoji
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Persistent chat sessions, one JSON file per session under
 * `<dataDir>/chats/<id>.json`.
 *
 * A session keeps its title, pin, assistant (pal) reference, system prompt,
 * per-session generation settings and the full transcript. Messages are
 * stored as `{role, content}` objects plus optional per-message details
 * (timestamp, model, token counts, speed, duration, thinking tokens,
 * sampling settings — see [ChatMessage]) and reactions (`reaction` /
 * `ai_reaction`); error bubbles are never
 * persisted. Attached images are not persisted either — a reloaded session
 * keeps the text of an image turn, not the image bytes.
 *
 * All I/O runs on Dispatchers.IO and every function is defensive: a corrupt
 * file is skipped (listed as unreadable, never crashing the drawer).
 */
data class ChatSession(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    /** Last-message time: rewritten by persistCurrent() after every
     * turn, and by nothing else (rename/pin/duplicate aside — the
     * duplicate is a new session). The drawer sorts by this. A chat
     * with no messages yet keeps its creation time. */
    val updatedAtMs: Long,
    val pinned: Boolean,
    /** Archived chats leave the history list (they are not deleted)
     * and live on the Archived chats page in Settings until restored
     * or deleted. */
    val archived: Boolean = false,
    /**
     * Id of the session this chat was branched from, or null for a
     * chat that started on its own. Set once by branching and never
     * changed after — the drawer shows a branch icon for it.
     */
    val branchedFrom: String? = null,
    val palId: String?,
    val systemPrompt: String?,
    val generation: GenerationSettings,
    val messages: List<ChatMessage>,
    /**
     * Auto-compress summary covering the first [compressedCount]
     * messages: it replaces them in the engine payload only — the
     * visible transcript above stays complete. Null = never
     * compressed (or the summary was invalidated by an edit).
     */
    val compressedSummary: String? = null,
    val compressedCount: Int = 0,
)

/** Lightweight row for the drawer list (no transcript attached). */
data class ChatSessionMeta(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    /** Last-message time — see [ChatSession.updatedAtMs]. */
    val updatedAtMs: Long,
    val pinned: Boolean,
    val palId: String?,
    val messageCount: Int,
    /** Role of the last stored message ("user" / "assistant"),
     * null for an empty chat. The drawer history dot reads it:
     * assistant last = answered (solid theme dot); while that
     * chat is generating the dot slow-blinks instead. */
    val lastRole: String? = null,
    /** Id of the session this chat was branched from, null when it
     * started on its own — the drawer shows a branch icon for it. */
    val branchedFrom: String? = null,
)

class ChatHistoryStore(private val dataDirs: DataDirManager) {

    private fun chatsDir(): File = File(dataDirs.dataDirPath, "chats").apply { mkdirs() }

    private fun fileFor(id: String): File {
        // Defense in depth: ids are our own UUIDs, but importJson feeds
        // user-supplied ids here — strip anything that could escape
        // <dataDir>/chats/ (e.g. "../"). Valid ids pass through unchanged.
        val safe = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
            .takeIf { it.isNotBlank() } ?: newId()
        return File(chatsDir(), "$safe.json")
    }

    fun newId(): String = UUID.randomUUID().toString()

    /** The drawer list: everything except archived chats (they live
     * on the Archived chats page in Settings). A session file written
     * before archiving existed has no `archived` key and counts as
     * not archived. */
    suspend fun listMetas(): List<ChatSessionMeta> = withContext(Dispatchers.IO) {
        listMetasInternal(archivedOnly = false)
    }

    /** Archived chats only, same sort (pinned first, then last-message time). */
    suspend fun listArchivedMetas(): List<ChatSessionMeta> = withContext(Dispatchers.IO) {
        listMetasInternal(archivedOnly = true)
    }

    private fun listMetasInternal(archivedOnly: Boolean): List<ChatSessionMeta> {
        val dir = chatsDir()
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
        return files.mapNotNull { f ->
            runCatching {
                val o = JSONObject(f.readText())
                if (o.optBoolean("archived", false) != archivedOnly) return@runCatching null
                ChatSessionMeta(
                    id = o.optString("id", f.nameWithoutExtension),
                    title = o.optString("title", "New chat").takeIf { it.isNotBlank() } ?: "New chat",
                    createdAtMs = o.optLong("created_at_ms", f.lastModified()),
                    updatedAtMs = o.optLong("updated_at_ms", f.lastModified()),
                    pinned = o.optBoolean("pinned", false),
                    palId = o.optString("pal_id").takeIf { it.isNotBlank() },
                    messageCount = o.optJSONArray("messages")?.length() ?: 0,
                    lastRole = o.optJSONArray("messages")?.let { messages ->
                        if (messages.length() == 0) {
                            null
                        } else {
                            messages.optJSONObject(messages.length() - 1)
                                ?.optString("role")
                                ?.takeIf { it.isNotBlank() }
                        }
                    },
                    branchedFrom = o.optString("branched_from").takeIf { it.isNotBlank() },
                )
            }.getOrNull()
        }.sortedWith(
            compareByDescending<ChatSessionMeta> { it.pinned }
                .thenByDescending { it.updatedAtMs },
        )
    }

    suspend fun load(id: String): ChatSession? = withContext(Dispatchers.IO) {
        val f = fileFor(id)
        if (!f.isFile) return@withContext null
        runCatching {
            val o = JSONObject(f.readText())
            val messages = mutableListOf<ChatMessage>()
            val arr = o.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val role = m.optString("role")
                val content = m.optString("content")
                if (role.isNotBlank() && content.isNotBlank()) {
                    var message = ChatMessage(
                        role = role,
                        content = content,
                        createdAtMs = if (m.isNull("created_at_ms")) null else m.optLong("created_at_ms"),
                        modelName = m.optString("model").takeIf { it.isNotBlank() },
                        promptTokens = if (m.isNull("prompt_tokens")) null else m.optLong("prompt_tokens"),
                        completionTokens = if (m.isNull("completion_tokens")) null else m.optLong("completion_tokens"),
                        tokensPerSec = if (m.isNull("tok_per_sec")) null else m.optDouble("tok_per_sec"),
                        elapsedSecs = if (m.isNull("elapsed_secs")) null else m.optDouble("elapsed_secs"),
                        decodeTokens = if (m.isNull("decode_tokens")) null else m.optLong("decode_tokens").takeIf { it > 0 },
                        decodeSecs = if (m.isNull("decode_secs")) null else m.optDouble("decode_secs").takeIf { it > 0.0 },
                        thinkingTokens = if (m.isNull("thinking_tokens")) null else m.optLong("thinking_tokens"),
                        prefillTokens = if (m.isNull("prefill_tokens")) null else m.optLong("prefill_tokens"),
                        prefillSecs = if (m.isNull("prefill_secs")) null else m.optDouble("prefill_secs"),
                        prefillTokensPerSec = if (m.isNull("prefill_tok_per_sec")) null else m.optDouble("prefill_tok_per_sec"),
                        draftTokens = if (m.isNull("draft_tokens")) null else m.optLong("draft_tokens"),
                        nThreads = if (m.isNull("n_threads")) null else m.optInt("n_threads").takeIf { it > 0 },
                        nThreadsBatch = if (m.isNull("n_threads_batch")) null else m.optInt("n_threads_batch").takeIf { it > 0 },
                        perfCores = m.optJSONArray("perf_cores")?.let { arr ->
                            (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it >= 0 }
                        },
                        inferenceNice = if (m.isNull("inference_nice")) {
                            null
                        } else {
                            m.optInt("inference_nice").takeIf { it in -20..19 }
                        },
                        uiCores = m.optJSONArray("ui_cores")?.let { arr ->
                            (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it >= 0 }
                        },
                        draftAccepted = if (m.isNull("draft_accepted")) null else m.optLong("draft_accepted"),
                        thinkingLevel = m.optString("thinking_level").takeIf { it.isNotBlank() },
                        temperature = if (m.isNull("temperature")) null else m.optDouble("temperature"),
                        topP = if (m.isNull("top_p")) null else m.optDouble("top_p"),
                        topK = if (m.isNull("top_k")) null else m.optInt("top_k"),
                        repeatPenalty = if (m.isNull("repeat_penalty")) null else m.optDouble("repeat_penalty"),
                        hasAttachments = m.optBoolean("has_attachments", false),
                        replyTo = m.optJSONObject("reply_to")?.let { r ->
                            val role = r.optString("role")
                            val text = r.optString("text")
                            if (role.isNotBlank() && text.isNotBlank()) {
                                ReplyReference(
                                    role = role,
                                    text = text,
                                    modelName = r.optString("model").takeIf { it.isNotBlank() },
                                    isExcerpt = r.optBoolean("excerpt", false),
                                    targetCreatedAtMs = if (r.isNull("target_created_at_ms")) {
                                        null
                                    } else {
                                        r.optLong("target_created_at_ms")
                                    },
                                    targetIndex = if (r.isNull("target_index")) {
                                        null
                                    } else {
                                        r.optInt("target_index")
                                    },
                                )
                            } else {
                                null
                            }
                        },
                        // Stored reactions keep their emoji: quick,
                        // toneable and heart variants normalise to
                        // the base, while an extra/AI emoji such as
                        // 😊 is preserved. Words are dropped rather
                        // than shown as a wrong reaction.
                        reaction = m.optString("reaction").takeIf { it.isNotBlank() }
                            ?.let { parseReactionEmoji(it) },
                        aiReaction = m.optString("ai_reaction").takeIf { it.isNotBlank() }
                            ?.let { parseReactionEmoji(it) },
                    )
                    // Repair replies saved before the marker parser
                    // accepted model variants (e.g. `[react:😊 ]`),
                    // and replies carrying a literalised
                    // `[no marker]` token: strip the visible
                    // machinery and put a real marker's emoji on
                    // the preceding user message as the badge.
                    if (role == ChatRoles.ASSISTANT) {
                        val (clean, aiReaction) = parseAiReactionMarker(content)
                        if (clean != content) {
                            message = message.copy(content = clean)
                        }
                        if (aiReaction != null) {
                            val lastUser = messages.indexOfLast {
                                it.role == ChatRoles.USER && !it.isError
                            }
                            if (lastUser >= 0 && messages[lastUser].aiReaction == null) {
                                messages[lastUser] =
                                    messages[lastUser].copy(aiReaction = aiReaction)
                            }
                        }
                    }
                    messages += message
                }
            }
            ChatSession(
                id = o.optString("id", id),
                title = o.optString("title", "New chat").takeIf { it.isNotBlank() } ?: "New chat",
                createdAtMs = o.optLong("created_at_ms", f.lastModified()),
                updatedAtMs = o.optLong("updated_at_ms", f.lastModified()),
                pinned = o.optBoolean("pinned", false),
                archived = o.optBoolean("archived", false),
                branchedFrom = o.optString("branched_from").takeIf { it.isNotBlank() },
                palId = o.optString("pal_id").takeIf { it.isNotBlank() },
                systemPrompt = o.optString("system_prompt").takeIf { it.isNotBlank() },
                generation = GenerationSettings.fromJson(o.optJSONObject("generation")),
                messages = messages,
                compressedSummary = o.optString("compressed_summary")
                    .takeIf { it.isNotBlank() },
                compressedCount = o.optInt("compressed_count", 0)
                    .coerceIn(0, messages.size),
            )
        }.getOrNull()
    }

    suspend fun save(session: ChatSession) = withContext(Dispatchers.IO) {
        val o = JSONObject()
            .put("id", session.id)
            .put("title", session.title)
            .put("created_at_ms", session.createdAtMs)
            .put("updated_at_ms", session.updatedAtMs)
            .put("pinned", session.pinned)
            .put("archived", session.archived)
            .put("generation", session.generation.toJson())
        session.branchedFrom?.let { o.put("branched_from", it) }
        session.palId?.let { o.put("pal_id", it) }
        session.systemPrompt?.let { o.put("system_prompt", it) }
        session.compressedSummary?.let {
            o.put("compressed_summary", it)
            o.put("compressed_count", session.compressedCount)
        }
        val arr = JSONArray()
        for (m in session.messages) {
            if (m.isError) continue
            val mo = JSONObject().put("role", m.role).put("content", m.content)
            m.createdAtMs?.let { mo.put("created_at_ms", it) }
            m.modelName?.let { mo.put("model", it) }
            m.promptTokens?.let { mo.put("prompt_tokens", it) }
            m.completionTokens?.let { mo.put("completion_tokens", it) }
            m.tokensPerSec?.let { mo.put("tok_per_sec", it) }
            m.elapsedSecs?.let { mo.put("elapsed_secs", it) }
            m.decodeTokens?.let { mo.put("decode_tokens", it) }
            m.decodeSecs?.let { mo.put("decode_secs", it) }
            m.thinkingTokens?.let { mo.put("thinking_tokens", it) }
            m.prefillTokens?.let { mo.put("prefill_tokens", it) }
            m.prefillSecs?.let { mo.put("prefill_secs", it) }
            m.prefillTokensPerSec?.let { mo.put("prefill_tok_per_sec", it) }
            m.draftTokens?.let { mo.put("draft_tokens", it) }
            m.nThreads?.let { mo.put("n_threads", it) }
            m.nThreadsBatch?.let { mo.put("n_threads_batch", it) }
            m.perfCores?.let { cores ->
                mo.put("perf_cores", org.json.JSONArray(cores))
            }
            m.inferenceNice?.let { mo.put("inference_nice", it) }
            m.uiCores?.let { cores ->
                mo.put("ui_cores", org.json.JSONArray(cores))
            }
            m.draftAccepted?.let { mo.put("draft_accepted", it) }
            m.thinkingLevel?.let { mo.put("thinking_level", it) }
            m.temperature?.let { mo.put("temperature", it) }
            m.topP?.let { mo.put("top_p", it) }
            m.topK?.let { mo.put("top_k", it) }
            m.repeatPenalty?.let { mo.put("repeat_penalty", it) }
            if (m.hasAttachments) mo.put("has_attachments", true)
            m.reaction?.let { mo.put("reaction", it) }
            m.aiReaction?.let { mo.put("ai_reaction", it) }
            m.replyTo?.let { ref ->
                val ro = JSONObject().put("role", ref.role).put("text", ref.text)
                ref.modelName?.let { ro.put("model", it) }
                if (ref.isExcerpt) ro.put("excerpt", true)
                ref.targetCreatedAtMs?.let { ro.put("target_created_at_ms", it) }
                ref.targetIndex?.let { ro.put("target_index", it) }
                mo.put("reply_to", ro)
            }
            arr.put(mo)
        }
        o.put("messages", arr)
        runCatching { fileFor(session.id).writeText(o.toString()) }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(id).delete() }
    }

    /** Renders one session as Markdown (title + turns). */
    fun toMarkdown(session: ChatSession): String {
        val b = StringBuilder()
        b.append("# ").append(session.title).append("\n\n")
        for (m in session.messages) {
            when (m.role) {
                ChatRoles.USER -> b.append("## You\n\n").append(m.content).append("\n\n")
                ChatRoles.ASSISTANT -> b.append("## Assistant\n\n").append(m.content).append("\n\n")
                ChatRoles.SYSTEM -> b.append("## System\n\n").append(m.content).append("\n\n")
            }
        }
        return b.toString()
    }

    /** Renders all sessions as one JSON document (for export / import). */
    suspend fun exportAllJson(): String = withContext(Dispatchers.IO) {
        val out = JSONObject().put("version", 1)
        val arr = JSONArray()
        val dir = chatsDir()
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
            .forEach { f ->
                runCatching {
                    val o = JSONObject(f.readText())
                    o.put("id", o.optString("id", f.nameWithoutExtension))
                    arr.put(o)
                }
            }
        out.put("sessions", arr)
        out.toString(2)
    }

    /**
     * Imports sessions from an export document. Sessions whose id already
     * exists get a fresh id. Returns the number of sessions imported.
     * An id that is not a plain [A-Za-z0-9_-] token is rejected (a crafted
     * export could otherwise smuggle `../` into a filename — see [fileFor]).
     */
    suspend fun importJson(raw: String): Int = withContext(Dispatchers.IO) {
        val doc = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext 0
        val arr = doc.optJSONArray("sessions") ?: return@withContext 0
        var imported = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rawId = o.optString("id")
            val id = if (rawId.isBlank() || !ID_REGEX.matches(rawId) || fileFor(rawId).exists()) {
                newId()
            } else {
                rawId
            }
            o.put("id", id)
            runCatching {
                fileFor(id).writeText(o.toString())
                imported++
            }
        }
        imported
    }

    companion object {
        /** Session ids are UUIDs; imports must match this to be kept. */
        private val ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        /** Title from the first user turn, truncated to a readable length. */
        fun deriveTitle(messages: List<ChatMessage>): String {
            val first = messages.firstOrNull { it.role == ChatRoles.USER && !it.isError }
                ?.content?.trim()?.replace("\n", " ")
                ?: return "New chat"
            return if (first.length > 48) first.take(47) + "…" else first
        }
    }
}
