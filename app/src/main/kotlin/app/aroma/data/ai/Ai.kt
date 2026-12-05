package app.aroma.data.ai

import app.aroma.data.AromaError
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * The AI the importer and the recipe page read with, as the settings set it up: Claude through
 * Anthropic's own API, or any service that answers as OpenAI's API does, told what to do in the
 * [language] the app speaks; or the AI of the user's Mealie, which the [server] stands for.
 */
class Ai(
    private val settings: AiSettings,
    private val client: OkHttpClient,
    private val language: () -> Locale,
    private val server: suspend () -> RecipeAi?,
) {
    /** The AI to read with; null where none is set up and in use. */
    suspend fun reader(): RecipeAi? {
        val (setup, key) = settings.current() ?: return null
        return service(setup, key) ?: server()
    }

    /**
     * The models the service at [setup] offers, for the settings to choose from and to test the
     * connection with: asked with the [key] just entered, or else with the one kept for its address.
     * Mealie's AI offers none to choose from: its admin chose.
     */
    suspend fun models(setup: AiSetup, key: String?): List<String> =
        service(setup, key?.trim()?.takeIf { it.isNotEmpty() } ?: settings.keyFor(setup.address))?.models().orEmpty()

    /** The service at [setup]; null for Mealie's AI, which Aroma asks through Mealie. */
    private fun service(setup: AiSetup, key: String?): AiService? {
        val prompt = AiPrompt.of(language())
        return when (setup.provider) {
            AiProvider.Anthropic -> AnthropicAi(setup, key ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off), prompt)
            AiProvider.OpenAiCompatible -> OpenAiCompatibleAi(client, setup, key, prompt)
            AiProvider.Mealie -> null
        }
    }
}
