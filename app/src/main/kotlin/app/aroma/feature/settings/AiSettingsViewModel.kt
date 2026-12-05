package app.aroma.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.CompatibleService
import app.aroma.data.attempt
import app.aroma.data.sync.ServerImports
import app.aroma.data.toAromaError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A service the AI can be had from: the AI of the user's Mealie, Claude through Anthropic, one that
 * answers as OpenAI's API does, or one at an address of the user's.
 */
sealed interface AiChoice {
    data object Mealie : AiChoice

    data object Claude : AiChoice

    data class Compatible(val service: CompatibleService) : AiChoice

    data object OtherAddress : AiChoice

    companion object {
        val All: List<AiChoice> = listOf(Mealie, Claude) + AiSetup.Compatible.map(::Compatible) + OtherAddress

        /** The choice [setup] stands for. */
        fun of(setup: AiSetup): AiChoice =
            when (setup.provider) {
                AiProvider.Anthropic -> {
                    Claude
                }

                AiProvider.OpenAiCompatible -> {
                    AiSetup.Compatible.firstOrNull { AiSetup.serverOf(it.address) == setup.server }?.let(::Compatible)
                        ?: OtherAddress
                }

                AiProvider.Mealie -> {
                    Mealie
                }
            }
    }
}

/** Where the test of the connection stands: not run, under way, answered with the models the service offers, or failed. */
sealed interface ConnectionTest {
    data object None : ConnectionTest

    data object Running : ConnectionTest

    data class Answered(val models: List<String>) : ConnectionTest

    data class Failed(val error: AromaError) : ConnectionTest
}

/** The models a service offers, for the model sheet: none asked for yet, on their way, there, or not to be had. */
sealed interface ModelList {
    data object None : ModelList

    data object Loading : ModelList

    data class Loaded(val models: List<String>) : ModelList

    data class Failed(val error: AromaError) : ModelList
}

data class AiSettingsUiState(
    val ai: AiSettingsState = AiSettingsState(AiSetup(), on = false, hasKey = false, disclosed = false),
    val test: ConnectionTest = ConnectionTest.None,
    val models: ModelList = ModelList.None,
) {
    val choice: AiChoice get() = AiChoice.of(ai.setup)

    /** The services to choose from: Mealie's AI while Mealie is connected, or where it is the one chosen. */
    val choices: List<AiChoice> get() = AiChoice.All.filter { it != AiChoice.Mealie || ai.server.address != null || choice == it }
}

/**
 * The AI's settings: the service, its address, the key and the model, each kept as it is chosen. A
 * change to the service starts the test of the connection over, as its answer was another's. Mealie's
 * AI is tested by asking Mealie again what it reads, at the [server].
 */
class AiSettingsViewModel(private val settings: AiSettings, private val ai: Ai, private val server: ServerImports) : ViewModel() {
    private val test = MutableStateFlow<ConnectionTest>(ConnectionTest.None)
    private val models = MutableStateFlow<ModelList>(ModelList.None)
    private var testing: Job? = null
    private var loading: Job? = null

    val state: StateFlow<AiSettingsUiState> =
        combine(settings.state, test, models, ::AiSettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsUiState())

    fun setOn(on: Boolean) = viewModelScope.launch { settings.setOn(on) }

    /** Takes the AI from [choice]; a service of the user's own keeps the address it had, as the address sheet asks for it next. */
    fun choose(choice: AiChoice) =
        change { setup ->
            when (choice) {
                AiChoice.Mealie -> {
                    AiSetup(AiProvider.Mealie, address = "", model = "")
                }

                AiChoice.Claude -> {
                    AiSetup()
                }

                is AiChoice.Compatible -> {
                    AiSetup(AiProvider.OpenAiCompatible, choice.service.address, model = "")
                }

                AiChoice.OtherAddress -> {
                    AiSetup(
                        AiProvider.OpenAiCompatible,
                        setup.address
                            .takeIf {
                                AiChoice.of(setup) ==
                                    AiChoice.OtherAddress
                            }.orEmpty(),
                        "",
                    )
                }
            }
        }

    /** Sets the address of a service of the user's own; false where [address] is no web address, which is not kept. */
    fun setAddress(address: String): Boolean {
        val trimmed = address.trim()
        if (!isWebAddress(trimmed)) return false
        change { it.copy(provider = AiProvider.OpenAiCompatible, address = trimmed) }
        return true
    }

    fun setModel(model: String) = change { it.copy(model = model.trim()) }

    /** Keeps [key] for the service's server; a blank one takes the key away. */
    fun setKey(key: String) =
        viewModelScope.launch {
            startOver()
            settings.save(settings.state.first().setup, key)
        }

    fun removeKey() = setKey("")

    /** Asks the service for its models with the key kept for it: the test of address and key, and of the model where one is chosen. */
    fun testConnection() {
        testing?.cancel()
        testing =
            viewModelScope.launch {
                test.value = ConnectionTest.Running
                val setup = settings.state.first().setup
                if (setup.provider == AiProvider.Mealie) {
                    test.value =
                        attempt { server.check() }.fold(
                            { ConnectionTest.Answered(emptyList()) },
                            { ConnectionTest.Failed(it.toAromaError()) },
                        )
                    return@launch
                }
                attempt { ai.models(setup, key = null) }
                    .onSuccess { found ->
                        test.value = ConnectionTest.Answered(found)
                        models.value = ModelList.Loaded(found)
                    }.onFailure { test.value = ConnectionTest.Failed(it.toAromaError()) }
            }
    }

    /** Loads the models the service offers, for the model sheet, unless they are there or on their way. */
    fun loadModels() {
        if (models.value is ModelList.Loaded || models.value == ModelList.Loading) return
        loading?.cancel()
        loading =
            viewModelScope.launch {
                models.value = ModelList.Loading
                val setup = settings.state.first().setup
                models.value =
                    attempt { ai.models(setup, key = null) }.fold({ ModelList.Loaded(it) }, { ModelList.Failed(it.toAromaError()) })
            }
    }

    /**
     * Keeps the setup [transform] makes of the one there is. What the service said holds as long as it
     * is the same service; for another, it goes before the new one shows, so it is never seen beside it.
     */
    private fun change(transform: (AiSetup) -> AiSetup) =
        viewModelScope.launch {
            val current = settings.state.first().setup
            val changed = transform(current)
            if (changed == current) return@launch
            if (changed.provider != current.provider || changed.address != current.address) startOver()
            settings.save(changed)
        }

    /** What the service said no longer holds once it is another, or asked with another key. */
    private fun startOver() {
        testing?.cancel()
        loading?.cancel()
        test.value = ConnectionTest.None
        models.value = ModelList.None
    }

    /** Only a web address, http or https, can be the AI's. */
    private fun isWebAddress(address: String): Boolean = address.toHttpUrlOrNull() != null
}
