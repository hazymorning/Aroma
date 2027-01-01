package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.inTheClear
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class AiSetup(val provider: AiProvider = AiProvider.Anthropic, val address: String = ANTHROPIC, val model: String = CLAUDE) {
    /** The user is warned before their key crosses the internet unencrypted. Mealie gets no key. */
    val sendsKeyInTheClear: Boolean get() = provider != AiProvider.Mealie && inTheClear(address)

    /** What a key belongs to: another path on the same server keeps it. */
    val server: String? get() = serverOf(address)

    val host: String? get() = address.toHttpUrlOrNull()?.host

    val service: CompatibleService? get() = Compatible.firstOrNull { serverOf(it.address) == server }

    companion object {
        const val ANTHROPIC = "https://api.anthropic.com"
        const val CLAUDE = "claude-opus-5-5"

        val Compatible =
            listOf(
                CompatibleService("OpenAI", "https://api.openai.com/v1"),
                CompatibleService("Mistral", "https://api.mistral.ai/v1"),
                CompatibleService("OpenRouter", "https://openrouter.ai/api/v1"),
                CompatibleService("Ollama", "http://localhost:11434/v1"),
                CompatibleService("LM Studio", "http://localhost:1234/v1"),
            )

        fun serverOf(address: String): String? = address.trim().toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
    }
}

/** Where the user's recipes go: "OpenAI (api.openai.com)", or the host alone for a service Aroma does not know. */
fun AiSetup.place(): String {
    val name = if (provider == AiProvider.Anthropic) "Anthropic" else service?.name
    val host = host ?: address
    return if (name != null) "$name ($host)" else host
}

/** Mealie uses the AI its admin set up there and needs no key from Aroma. */
enum class AiProvider { Anthropic, OpenAiCompatible, Mealie }

data class CompatibleService(val name: String, val address: String)

/**
 * Text, photos or a [recipe] to rework, to be written in [language] if one is given.
 * The AI prefers the [categories] and [tags] there are already.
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
