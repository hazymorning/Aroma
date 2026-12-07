package app.aroma.data.ai

import app.aroma.data.AromaError
import okhttp3.OkHttpClient
import java.util.Locale

/** Anthropic, OpenAI-compatible or Mealie's AI (via [server]), prompted in the app [language]. */
class Ai(
    private val settings: AiSettings,
    private val client: OkHttpClient,
    private val language: () -> Locale,
    private val server: suspend () -> RecipeAi?,
) {
    /** Null when no AI is configured and switched on. */
    suspend fun reader(): RecipeAi? {
        val (setup, key) = settings.current() ?: return null
        if (setup.provider == AiProvider.Mealie) return server()
        return RecipeAi { request -> service(setup, key)?.use { it.read(request) } }
    }

    /**
     * Doubles as a connection test; uses the [key] just entered, else the stored key.
     * Empty for Mealie, whose admin picks the model.
     */
    suspend fun models(setup: AiSetup, key: String?): List<String> =
        service(setup, key?.trim()?.takeIf { it.isNotEmpty() } ?: settings.keyFor(setup.address))?.use { it.models() }.orEmpty()

    /** Null for Mealie's AI, which is reached through the sync server instead; closed after each use. */
    private fun service(setup: AiSetup, key: String?): AiService? {
        val prompt = AiPrompt.of(language())
        return when (setup.provider) {
            AiProvider.Anthropic -> AnthropicAi(setup, key ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off), prompt)
            AiProvider.OpenAiCompatible -> OpenAiCompatibleAi(client, setup, key, prompt)
            AiProvider.Mealie -> null
        }
    }
}
