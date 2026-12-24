package app.aroma.feature.settings

import app.aroma.data.AromaError
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.AiSetup
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.sync.ServerImports
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class AiChoice(val setup: AiSetup) {
    companion object {
        val Mealie = AiChoice(AiSetup(AiProvider.Mealie, address = "", model = ""))
        val Claude = AiChoice(AiSetup())

        /** Any other service that works like OpenAI's, at an address the user types. */
        val OtherAddress = compatible(address = "")
        val All = listOf(Mealie, Claude) + AiSetup.Compatible.map { compatible(it.address) } + OtherAddress

        fun of(setup: AiSetup): AiChoice =
            when (setup.provider) {
                AiProvider.Mealie -> Mealie
                AiProvider.Anthropic -> Claude
                AiProvider.OpenAiCompatible -> compatible(setup.service?.address.orEmpty())
            }

        private fun compatible(address: String) = AiChoice(AiSetup(AiProvider.OpenAiCompatible, address, model = ""))
    }
}

sealed interface ServiceAnswer {
    data object Waiting : ServiceAnswer

    data class Models(val names: List<String>) : ServiceAnswer

    data class Failed(val error: AromaError) : ServiceAnswer
}

data class AiSettingsUiState(
    val ai: AiSettingsState = AiSettingsState(),
    val test: ServiceAnswer? = null,
    val models: ServiceAnswer? = null,
) {
    val choice: AiChoice get() = AiChoice.of(ai.setup)

    /** Mealie only while it is connected, or still the choice. */
    val choices: List<AiChoice> get() = AiChoice.All.filter { it != AiChoice.Mealie || ai.server.address != null || choice == it }
}

class AiSettingsViewModel(private val settings: AiSettings, private val ai: Ai, private val server: ServerImports) :
    AromaViewModel<Nothing>() {
    private val test = MutableStateFlow<ServiceAnswer?>(null)
    private val models = MutableStateFlow<ServiceAnswer?>(null)
    private var testing: Job? = null
    private var loading: Job? = null

    val state: StateFlow<AiSettingsUiState> = combine(settings.state, test, models, ::AiSettingsUiState).whileShown(AiSettingsUiState())

    fun setOn(on: Boolean) = change { settings.setOn(on) }

    /** The service in use keeps its address, model and key when it is chosen again. */
    fun choose(choice: AiChoice) = changeSetup { if (AiChoice.of(it) == choice) it else choice.setup }

    fun setAddress(address: String): Boolean {
        val trimmed = address.trim()
        if (trimmed.toHttpUrlOrNull() == null) return false
        changeSetup { it.copy(provider = AiProvider.OpenAiCompatible, address = trimmed) }
        return true
    }

    fun setModel(model: String) = changeSetup { it.copy(model = model.trim()) }

    /** A key belongs to the service it was entered for; a blank one removes it. */
    fun setKey(key: String) =
        change {
            forgetAnswers()
            settings.save(settings.state.first().setup, key)
        }

    /** Asks for the service's models with the key saved, which tries the address, the key and the model chosen in one go. */
    fun testConnection() {
        testing?.cancel()
        testing =
            change {
                ask(test) { setup ->
                    if (setup.provider == AiProvider.Mealie) emptyList<String>().also { server.check() } else ai.models(setup)
                }
                if (test.value is ServiceAnswer.Models) models.value = test.value
            }
    }

    fun loadModels() {
        if (models.value is ServiceAnswer.Models || models.value == ServiceAnswer.Waiting) return
        loading = change { ask(models, ai::models) }
    }

    private suspend fun ask(answer: MutableStateFlow<ServiceAnswer?>, question: suspend (AiSetup) -> List<String>) {
        answer.value = ServiceAnswer.Waiting
        attempt { question(settings.state.first().setup) }
            .onSuccess { answer.value = ServiceAnswer.Models(it) }
            .onError { answer.value = ServiceAnswer.Failed(it) }
    }

    private fun changeSetup(transform: (AiSetup) -> AiSetup) =
        change {
            val current = settings.state.first().setup
            val changed = transform(current)
            if (changed == current) return@change
            // What one service answered must never show beside another.
            if (changed.provider != current.provider || changed.address != current.address) forgetAnswers()
            settings.save(changed)
        }

    private fun forgetAnswers() {
        testing?.cancel()
        loading?.cancel()
        test.value = null
        models.value = null
    }
}
