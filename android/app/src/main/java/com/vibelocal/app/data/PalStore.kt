package com.vibelocal.app.data

import android.content.Context
import com.vibelocal.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Named assistants ("pals"): a system prompt plus a default model, an
 * optional greeting with suggested-prompt chips, and a colour.
 *
 * Stored as one JSON document at `<dataDir>/pals.json`. Two built-in
 * assistants are seeded on first launch; they are ordinary rows afterwards
 * (editable and deletable like any other).
 */
data class Pal(
    val id: String,
    val name: String,
    val description: String,
    val systemPrompt: String,
    val defaultModelPath: String?,
    val greeting: String?,
    val suggestedPrompts: List<String>,
    val colorHex: String,
    /** Tone preset key (see [PalStore.TONES]); "custom" = prompt only. */
    val tone: String = "friendly",
    /** Icon key (see [PalStore.ICONS]) shown in the assistant disc. */
    val icon: String = "bot",
    /** Sampling temperature for chats with this assistant, null = session default. */
    val temperature: Float? = null,
    /** Character key (see [PalStore.CHARACTERS]) shown at the top
     * of the chat in agent mode. */
    val character: String = "pipo",
    /** Expressiveness key (core EXPRESSIVENESS_LEVELS): how often
     * this agent's model may react with emoji + character
     * animation. Idle/thinking/listening always play. */
    val expressiveness: String = "balanced",
) {
    /** System prompt with the tone preset folded in. */
    val effectiveSystemPrompt: String
        get() {
            val toneLine = PalStore.TONE_PROMPTS[tone]
            return listOfNotNull(systemPrompt.takeIf { it.isNotBlank() }, toneLine)
                .joinToString("\n\n")
        }
}

class PalStore(
    private val context: Context,
    private val dataDirs: DataDirManager,
) {

    private fun file(): File = File(dataDirs.dataDirPath, "pals.json")

    fun newId(): String = UUID.randomUUID().toString()

    suspend fun list(): List<Pal> = withContext(Dispatchers.IO) {
        val f = file()
        if (!f.isFile) {
            val seeded = builtIns()
            runCatching { saveAll(seeded) }
            return@withContext seeded
        }
        runCatching {
            val arr = JSONObject(f.readText()).optJSONArray("pals") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i -> parse(arr.optJSONObject(i)) }
        }.getOrDefault(emptyList())
    }

    suspend fun save(pal: Pal) = withContext(Dispatchers.IO) {
        val all = list().filter { it.id != pal.id } + pal
        saveAll(all)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        saveAll(list().filter { it.id != id })
    }

    private fun saveAll(pals: List<Pal>) {
        val arr = JSONArray()
        for (p in pals) {
            val o = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("description", p.description)
                .put("system_prompt", p.systemPrompt)
                .put("greeting", p.greeting ?: JSONObject.NULL)
                .put("color_hex", p.colorHex)
                .put("tone", p.tone)
                .put("icon", p.icon)
                .put("character", p.character)
                .put("expressiveness", p.expressiveness)
            p.defaultModelPath?.let { o.put("default_model_path", it) }
            p.temperature?.let { o.put("temperature", it.toDouble()) }
            val prompts = JSONArray()
            p.suggestedPrompts.forEach { prompts.put(it) }
            o.put("suggested_prompts", prompts)
            arr.put(o)
        }
        runCatching { file().writeText(JSONObject().put("pals", arr).toString()) }
    }

    private fun parse(o: JSONObject?): Pal? {
        if (o == null) return null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
        val prompts = mutableListOf<String>()
        val arr = o.optJSONArray("suggested_prompts") ?: JSONArray()
        for (i in 0 until arr.length()) {
            arr.optString(i).takeIf { it.isNotBlank() }?.let { prompts += it }
        }
        return Pal(
            id = id,
            name = name,
            description = o.optString("description"),
            systemPrompt = o.optString("system_prompt"),
            defaultModelPath = o.optString("default_model_path").takeIf { it.isNotBlank() },
            greeting = o.optString("greeting").takeIf { it.isNotBlank() },
            suggestedPrompts = prompts,
            colorHex = o.optString("color_hex").takeIf { it.isNotBlank() } ?: PALETTE.first(),
            // Fields added with My Assistant (2026-12-12): older
            // pals.json files simply lack them and take defaults.
            tone = o.optString("tone").takeIf { it in TONES } ?: "friendly",
            icon = o.optString("icon").takeIf { it in ICONS } ?: "bot",
            character = o.optString("character").takeIf { it in CHARACTERS } ?: "pipo",
            expressiveness = o.optString("expressiveness")
                .takeIf { it in EXPRESSIVENESS } ?: "balanced",
            temperature = if (o.isNull("temperature")) {
                null
            } else {
                o.optDouble("temperature").toFloat()
                    .takeIf { !it.isNaN() }?.coerceIn(0f, 2f)
            },
        )
    }

    companion object {
        /** Small fixed palette for pal colours (hex, no alpha). */
        val PALETTE = listOf(
            "#DB2777", "#22D3EE", "#3DDC97", "#FFB454",
            "#F472B6", "#60A5FA", "#A3E635", "#FF5470",
        )

        /** Tone presets offered in the assistant editor. */
        val TONES = listOf(
            "friendly", "professional", "playful", "concise", "mentor", "custom",
        )

        /** What each tone adds to the system prompt ("custom" adds nothing). */
        val TONE_PROMPTS = mapOf(
            "friendly" to "Tone: warm and friendly. Be approachable, use plain language, and keep a light, encouraging manner.",
            "professional" to "Tone: professional and precise. Be structured, factual and to the point, with no filler.",
            "playful" to "Tone: playful and witty. Keep it fun and lively while still answering the question.",
            "concise" to "Tone: as concise as possible. Short answers, no preamble, no repetition.",
            "mentor" to "Tone: a patient mentor. Explain the why, challenge weak assumptions kindly, and help the user think it through.",
        )

        /** Icon keys for the assistant disc (mapped to drawables in the UI). */
        /** Character variants an agent can wear (PIPO family). */
        val CHARACTERS = listOf("pipo", "pipo-mint", "pipo-rose", "pipo-sky")

        /** Expressiveness keys (mirror core EXPRESSIVENESS_LEVELS). */
        val EXPRESSIVENESS = listOf("off", "rare", "balanced", "expressive")

        val ICONS = listOf(
            "bot", "sparkles", "brain", "message", "code", "palette", "shield", "rocket",
        )
    }

    /** Seeded assistants; visible text in the app language. */
    private fun builtIns(): List<Pal> = listOf(
        Pal(
            id = "pal-assistant",
            name = context.getString(R.string.pals_builtin_assistant_name),
            description = context.getString(R.string.pals_builtin_assistant_desc),
            systemPrompt = "You are a helpful, concise assistant running locally on the user's phone. Answer directly and say when you do not know something.",
            defaultModelPath = null,
            greeting = context.getString(R.string.pals_builtin_assistant_greeting),
            suggestedPrompts = listOf(
                context.getString(R.string.pals_builtin_assistant_prompt1),
                context.getString(R.string.pals_builtin_assistant_prompt2),
                context.getString(R.string.pals_builtin_assistant_prompt3),
            ),
            colorHex = "#DB2777",
            tone = "friendly",
            icon = "bot",
        ),
        Pal(
            id = "pal-code",
            name = context.getString(R.string.pals_builtin_code_name),
            description = context.getString(R.string.pals_builtin_code_desc),
            systemPrompt = "You are a pragmatic coding assistant. Give short, working answers with small code examples. Prefer the simplest correct solution and note trade-offs briefly.",
            defaultModelPath = null,
            greeting = context.getString(R.string.pals_builtin_code_greeting),
            suggestedPrompts = listOf(
                context.getString(R.string.pals_builtin_code_prompt1),
                context.getString(R.string.pals_builtin_code_prompt2),
                context.getString(R.string.pals_builtin_code_prompt3),
            ),
            colorHex = "#22D3EE",
            tone = "concise",
            icon = "code",
            temperature = 0.4f,
        ),
    )
}
