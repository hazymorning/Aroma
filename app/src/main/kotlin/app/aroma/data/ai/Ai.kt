package app.aroma.data.ai

import app.aroma.data.AromaError
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * The AI the importer and the recipe page read with, as the settings set it up: Claude through
 * Anthropic's own API, or any service that answers as OpenAI's API does. It is told what to do in
 * the [language] the app speaks.
 */
class Ai(private val settings: AiSettings, private val client: OkHttpClient, private val language: () -> Locale) {
    /** The AI to read with; null where none is set up and in use. */
    suspend fun reader(): RecipeAi? = settings.current()?.let { (setup, key) -> service(setup, key) }

    /**
     * The models the service at [setup] offers, for the settings to choose from and to test the
     * connection with: asked with the [key] just entered, or else with the one kept for its address.
     */
    suspend fun models(setup: AiSetup, key: String?): List<String> =
        service(setup, key?.trim()?.takeIf { it.isNotEmpty() } ?: settings.keyFor(setup.address)).models()

    private fun service(setup: AiSetup, key: String?): AiService {
        val prompt = AiPrompt.of(language())
        return when (setup.provider) {
            AiProvider.Anthropic -> AnthropicAi(setup, key ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off), prompt)
            AiProvider.OpenAiCompatible -> OpenAiCompatibleAi(client, setup, key, prompt)
        }
    }
}
