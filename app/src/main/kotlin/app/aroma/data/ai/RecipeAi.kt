package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.inTheClear
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class AiSetup(val provider: AiProvider = AiProvider.Anthropic, val address: String = ANTHROPIC, val model: String = CLAUDE) {
    /** Plain HTTP beyond the home network; local servers such as Ollama are fine, and Mealie takes no key. */
    val sendsKeyInTheClear: Boolean get() = provider != AiProvider.Mealie && inTheClear(address)

    /** Scheme, host and port; a key is bound to this, not to the path. */
    val server: String? get() = serverOf(address)

    /** Shown to the user as where requests go. */
    val host: String? get() = address.toHttpUrlOrNull()?.host

    /** Null for services Aroma does not know. */
    val serviceName: String?
        get() =
            when (provider) {
                AiProvider.Anthropic -> "Anthropic"
                AiProvider.OpenAiCompatible -> Compatible.firstOrNull { serverOf(it.address) == server }?.name
                AiProvider.Mealie -> "Mealie"
            }

    companion object {
        const val ANTHROPIC = "https://api.anthropic.com"
        const val CLAUDE = "claude-opus-5-5"

        /** Known OpenAI-compatible services. */
        val Compatible =
            listOf(
                CompatibleService("OpenAI", "https://api.openai.com/v1"),
                CompatibleService("Mistral", "https://api.mistral.ai/v1"),
                CompatibleService("OpenRouter", "https://openrouter.ai/api/v1"),
                CompatibleService("Ollama", "http://localhost:11434/v1"),
                CompatibleService("LM Studio", "http://localhost:1234/v1"),
            )

        /** Null for anything but an http(s) URL. */
        fun serverOf(address: String): String? = address.trim().toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
    }
}

/** "Service (host)" for known services, else the host, as shown to the user. */
fun AiSetup.place(): String = serviceName?.let { name -> "$name (${host ?: address})" } ?: host ?: address

/** Mealie uses the AI its admin set up there and needs no key from Aroma. */
enum class AiProvider { Anthropic, OpenAiCompatible, Mealie }

data class CompatibleService(val name: String, val address: String)

/**
 * Text, photos or a [recipe] to rework, translated into [language] if set. [categories] and [tags] are
 * existing ones for the AI to prefer.
 */
data class AiRequest(
    val text: String = "",
    val photos: List<ByteArray> = emptyList(),
    val source: String? = null,
    val recipe: Recipe? = null,
    val language: String? = null,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

fun interface RecipeAi {
    suspend fun read(request: AiRequest): Recipe?
}
