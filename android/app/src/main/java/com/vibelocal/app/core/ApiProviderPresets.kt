package com.vibelocal.app.core

/**
 * Known OpenAI-compatible API providers for Settings → API
 * providers. Vibe Router (our own, local-first) is always first;
 * Custom (blank form) is always last. [logoKey] names the bundled
 * brand mark the UI shows (vector drawable where one exists in
 * the maker set, PNG otherwise — see THIRD_PARTY_NOTICES.md);
 * null = generic plug glyph, never an invented logo.
 * Base URLs are the providers' documented OpenAI-compatible
 * endpoints; the user can edit every field before saving.
 */
class ApiProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val capabilities: Set<String>,
    val logoKey: String?,
    val local: Boolean = false,
)

val API_PROVIDER_PRESETS: List<ApiProviderPreset> = listOf(
    ApiProviderPreset(
        id = "vibe-router",
        name = "Vibe Router",
        baseUrl = "http://127.0.0.1:20128/v1",
        defaultModel = "auto",
        capabilities = setOf("llm", "vision", "image_gen", "tts", "embed_rag"),
        logoKey = "chukarai",
        local = true,
    ),
    ApiProviderPreset(
        id = "openai",
        name = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        capabilities = setOf("llm", "vision", "image_gen", "tts", "embed_rag"),
        logoKey = "openai",
    ),
    ApiProviderPreset(
        id = "anthropic",
        name = "Anthropic",
        baseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-sonnet-4-5",
        capabilities = setOf("llm", "vision"),
        logoKey = null,
    ),
    ApiProviderPreset(
        id = "google-gemini",
        name = "Google Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.0-flash",
        capabilities = setOf("llm", "vision", "embed_rag"),
        logoKey = "google",
    ),
    ApiProviderPreset(
        id = "openrouter",
        name = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini",
        capabilities = setOf("llm", "vision"),
        logoKey = null,
    ),
    ApiProviderPreset(
        id = "groq",
        name = "Groq",
        baseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        capabilities = setOf("llm"),
        logoKey = null,
    ),
    ApiProviderPreset(
        id = "mistral",
        name = "Mistral AI",
        baseUrl = "https://api.mistral.ai/v1",
        defaultModel = "mistral-small-latest",
        capabilities = setOf("llm", "embed_rag"),
        logoKey = "mistralai",
    ),
    ApiProviderPreset(
        id = "deepseek",
        name = "DeepSeek",
        baseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        capabilities = setOf("llm"),
        logoKey = "deepseek",
    ),
    ApiProviderPreset(
        id = "xai",
        name = "xAI",
        baseUrl = "https://api.x.ai/v1",
        defaultModel = "grok-4",
        capabilities = setOf("llm", "vision", "image_gen"),
        logoKey = "xai",
    ),
    ApiProviderPreset(
        id = "cohere",
        name = "Cohere",
        baseUrl = "https://api.cohere.com/compatibility/v1",
        defaultModel = "command-a-03-2025",
        capabilities = setOf("llm", "embed_rag"),
        logoKey = "cohere",
    ),
    ApiProviderPreset(
        id = "qwen",
        name = "Qwen (DashScope)",
        baseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-plus",
        capabilities = setOf("llm", "vision", "embed_rag"),
        logoKey = "qwen",
    ),
    ApiProviderPreset(
        id = "huggingface",
        name = "Hugging Face",
        baseUrl = "https://router.huggingface.co/v1",
        defaultModel = "meta-llama/Llama-3.3-70B-Instruct",
        capabilities = setOf("llm"),
        logoKey = "huggingface",
    ),
    ApiProviderPreset(
        id = "nvidia",
        name = "NVIDIA NIM",
        baseUrl = "https://integrate.api.nvidia.com/v1",
        defaultModel = "meta/llama-3.3-70b-instruct",
        capabilities = setOf("llm", "vision", "embed_rag"),
        logoKey = "nvidia",
    ),
    ApiProviderPreset(
        id = "ollama",
        name = "Ollama (local)",
        baseUrl = "http://127.0.0.1:11434/v1",
        defaultModel = "llama3.1",
        capabilities = setOf("llm", "vision", "embed_rag"),
        logoKey = null,
        local = true,
    ),
    ApiProviderPreset(
        id = "lmstudio",
        name = "LM Studio (local)",
        baseUrl = "http://127.0.0.1:1234/v1",
        defaultModel = "local-model",
        capabilities = setOf("llm", "vision", "embed_rag"),
        logoKey = null,
        local = true,
    ),
    ApiProviderPreset(
        id = "custom",
        name = "Custom",
        baseUrl = "",
        defaultModel = "",
        capabilities = setOf("llm"),
        logoKey = null,
    ),
)

/** Preset whose name matches a saved provider (for its logo). */
fun apiPresetForName(name: String): ApiProviderPreset? =
    API_PROVIDER_PRESETS.firstOrNull {
        it.name.equals(name.trim(), ignoreCase = true)
    }
