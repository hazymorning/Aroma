package app.aroma.data.ai

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** The AI the user has set up: Claude, a service that works like OpenAI's, or the one in their Mealie. */
class Ai(private val settings: AiSettings, private val client: OkHttpClient, private val mealie: suspend () -> RecipeAi?) {
    suspend fun reader(): RecipeAi? {
        val state = settings.state.first()
        return when {
            !state.ready -> null
            state.setup.provider == AiProvider.Mealie -> mealie()
            else -> RecipeAi { request -> ask(state.setup) { it.read(request) } }
        }
    }

    suspend fun models(setup: AiSetup): List<String> = ask(setup) { it.models() }

    private suspend fun <T> ask(setup: AiSetup, question: suspend (AiService) -> T): T =
        try {
            withContext(Dispatchers.IO) { service(setup, settings.keyFor(setup.address)).use { question(it) } }
        } catch (_: IllegalArgumentException) {
            // Nothing was sent: the address is none, or the key has a letter that no request can carry.
            throw AromaError.AiFailed(if (setup.host == null) Reason.BadRequest else Reason.KeyRejected)
        }

    private fun service(setup: AiSetup, key: String?): AiService =
        when (setup.provider) {
            AiProvider.Anthropic -> AnthropicAi(setup, key ?: throw AromaError.AiFailed(Reason.KeyRejected))
            AiProvider.OpenAiCompatible -> OpenAiCompatibleAi(client, setup, key)
            AiProvider.Mealie -> error("Mealie's AI is asked through Mealie")
        }
}
