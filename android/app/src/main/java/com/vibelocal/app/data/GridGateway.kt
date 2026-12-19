package com.vibelocal.app.data

import android.util.Base64
import com.vibelocal.app.core.GridModelSummary
import com.vibelocal.app.core.GridNodeSummary
import com.vibelocal.app.core.stripLlmBatchReport
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * The slice of the Grid the chat model's grid_* tools need:
 * who is online with what, and running one local job to its
 * artifact. DeviceTools depends on this interface, not on the
 * repository, so the connector stays testable and the wiring
 * lives in AppContainer.
 */
interface GridGateway {
    /** Current fleet, or a failure (coordinator unreachable). */
    suspend fun nodes(): Result<List<GridNodeSummary>>

    /**
     * Submit one local job of [kind] for [capability] and wait
     * (bounded) for its artifact text. [imageBase64] is only
     * for vision_batch. Failure is reported, never retried
     * against an API provider by the caller.
     */
    suspend fun runLocal(
        kind: String,
        capability: String,
        prompt: String,
        imageBase64: String?,
    ): Result<String>
}

/** [GridGateway] over the coordinator HTTP API via the repository. */
class RepositoryGridGateway(
    private val repository: VibeRepository,
    private val prefs: AppPrefs,
) : GridGateway {

    override suspend fun nodes(): Result<List<GridNodeSummary>> =
        repository.gridStatus().map { data ->
            val na = data.optJSONObject("state")
                ?.optJSONArray("nodes")
            buildList {
                if (na != null) for (i in 0 until na.length()) {
                    na.optJSONObject(i)?.let { add(parseNode(it)) }
                }
            }
        }

    override suspend fun runLocal(
        kind: String,
        capability: String,
        prompt: String,
        imageBase64: String?,
    ): Result<String> {
        val input = when (kind) {
            // vision_batch input is JSONL: one object per image.
            "vision_batch" -> JSONObject()
                .put("prompt", prompt)
                .put("image_base64", imageBase64.orEmpty())
                .put("mime_type", "image/png")
                .toString()
            // llm_batch / embed_batch accept plain text input.
            else -> prompt
        }
        val meta = JSONObject()
        // The user's first-choice device, resolved from the
        // stored UUID to the coordinator's ephemeral id against
        // the live fleet (same rule as the Grid screen chat).
        val preferredId = prefs.gridPreferredNodeId
        if (preferredId.isNotBlank()) {
            nodes().getOrNull()
                ?.firstOrNull {
                    it.online &&
                        (it.uuid == preferredId || it.id == preferredId)
                }
                ?.id?.takeIf { it.isNotBlank() }
                ?.let { meta.put("priority_nodes", it) }
        }
        val body = JSONObject()
            .put("kind", kind)
            .put("params", JSONObject())
            .put("meta", meta)
            .put("replicate", false)
            .put("priority", 5)
            .put("required_capability", capability)
            .put(
                "input",
                Base64.encodeToString(
                    input.toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP,
                ),
            )
        val submitted = repository.gridSubmitJob(body)
        val jobId = submitted.getOrNull()
            ?.optJSONObject("job")?.optString("id").orEmpty()
        if (submitted.isFailure || jobId.isEmpty()) {
            return Result.failure(
                submitted.exceptionOrNull()
                    ?: IllegalStateException(
                        "coordinator did not return a job id",
                    ),
            )
        }
        // Bounded poll, same budget as Grid-screen chat:
        // 120 × 2 s, then report the timeout honestly.
        repeat(POLL_ATTEMPTS) {
            delay(POLL_DELAY_MS)
            val jobs = repository.gridStatus().getOrNull()
                ?.optJSONObject("state")?.optJSONArray("jobs")
            var jobState: String? = null
            var jobError = ""
            if (jobs != null) for (i in 0 until jobs.length()) {
                val j = jobs.optJSONObject(i) ?: continue
                if (j.optString("id") == jobId) {
                    jobState = j.optString("status")
                    jobError = j.optString("error")
                }
            }
            when (jobState) {
                "done" -> return repository.gridJobArtifact(jobId)
                    .map { raw ->
                        if (kind == "llm_batch") {
                            stripLlmBatchReport(raw)
                        } else {
                            raw.trim()
                        }
                    }
                "failed", "cancelled" -> return Result.failure(
                    IllegalStateException(
                        jobError.ifEmpty { "job $jobState" },
                    ),
                )
            }
        }
        return Result.failure(
            IllegalStateException(
                "Grid job $jobId did not finish within " +
                    "${POLL_ATTEMPTS * POLL_DELAY_MS / 1000} seconds",
            ),
        )
    }

    /**
     * Tolerant node parsing, same wire rules as the Grid
     * screen: device-list fields are optional and may sit in
     * `caps` or at node level; `loaded_models` stands in for
     * `models` on older nodes.
     */
    private fun parseNode(n: JSONObject): GridNodeSummary {
        val c = n.optJSONObject("caps") ?: JSONObject()
        fun str(key: String): String =
            c.optString(key).ifEmpty { n.optString(key) }
        fun stringList(key: String): List<String> {
            val arr = c.optJSONArray(key) ?: n.optJSONArray(key)
                ?: return emptyList()
            return (0 until arr.length()).mapNotNull {
                arr.optString(it).takeIf { s -> s.isNotEmpty() }
            }
        }
        val models = mutableListOf<GridModelSummary>()
        val ma = c.optJSONArray("models") ?: n.optJSONArray("models")
        if (ma != null) for (i in 0 until ma.length()) {
            val m = ma.optJSONObject(i) ?: continue
            val name = m.optString("name")
            if (name.isEmpty()) continue
            models += GridModelSummary(
                name = name,
                task = m.optString("task"),
                loaded = m.optBoolean("loaded"),
            )
        }
        if (models.isEmpty()) {
            stringList("loaded_models").forEach { name ->
                models += GridModelSummary(name, "", loaded = true)
            }
        }
        val label = str("display_name")
            .ifEmpty { n.optString("name") }
            .ifEmpty { n.optString("id") }
        return GridNodeSummary(
            label = label,
            id = n.optString("id"),
            uuid = n.optString("node_uuid"),
            online = n.optBoolean("online"),
            capabilities = stringList("capabilities"),
            models = models,
        )
    }

    private companion object {
        const val POLL_ATTEMPTS = 120
        const val POLL_DELAY_MS = 2_000L
    }
}
