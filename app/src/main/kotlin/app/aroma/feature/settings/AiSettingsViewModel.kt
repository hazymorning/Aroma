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

/** AI services offered in the picker; [OtherAddress] is a custom OpenAI-compatible endpoint. */
sealed interface AiChoice {
    data object Mealie : AiChoice

    data object Claude : AiChoice

    data class Compatible(val service: CompatibleService) : AiChoice

    data object OtherAddress : AiChoice

    companion object {
        val All: List<AiChoice> = listOf(Mealie, Claude) + AiSetup.Compatible.map(::Compatible) + OtherAddress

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

sealed interface ConnectionTest {
    data object None : ConnectionTest

    data object Running : ConnectionTest

    data class Answered(val models: List<String>) : ConnectionTest

    data class Failed(val error: AromaError) : ConnectionTest
}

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

    /** Offers Mealie only while connected, or while it is still the current choice. */
    val choices: List<AiChoice> get() = AiChoice.All.filter { it != AiChoice.Mealie || ai.server.address != null || choice == it }
}

/** Saves each change immediately; Mealie's AI is tested by asking [server] what it can read. */
class AiSettingsViewModel(private val settings: AiSettings, private val ai: Ai, private val server: ServerImports) : ViewModel() {
    private val test = MutableStateFlow<ConnectionTest>(ConnectionTest.None)
    private val models = MutableStateFlow<ModelList>(ModelList.None)
    private var testing: Job? = null
    private var loading: Job? = null

    val state: StateFlow<AiSettingsUiState> =
        combine(settings.state, test, models, ::AiSettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsUiState())

    fun setOn(on: Boolean) = viewModelScope.launch { settings.setOn(on) }

    /** Re-choosing a custom address keeps it, since the address sheet opens next to edit it. */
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

    /** Returns false, saving nothing, if [address] is not an http(s) URL. */
    fun setAddress(address: String): Boolean {
        val trimmed = address.trim()
        if (!isWebAddress(trimmed)) return false
        change { it.copy(provider = AiProvider.OpenAiCompatible, address = trimmed) }
        return true
    }

    fun setModel(model: String) = change { it.copy(model = model.trim()) }

    /** Binds [key] to the current server; a blank key removes it. */
    fun setKey(key: String) =
        viewModelScope.launch {
            startOver()
            settings.save(settings.state.first().setup, key)
        }

    fun removeKey() = setKey("")

    /** Lists the service's models with the saved key, which tests address, key and chosen model at once. */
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

    /** No-op while the models are loaded or loading. */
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

    /** Clears test results before saving another service so stale results never show beside it. */
    private fun change(transform: (AiSetup) -> AiSetup) =
        viewModelScope.launch {
            val current = settings.state.first().setup
            val changed = transform(current)
            if (changed == current) return@launch
            if (changed.provider != current.provider || changed.address != current.address) startOver()
            settings.save(changed)
        }

    /** Results are stale once the service or key changes. */
    private fun startOver() {
        testing?.cancel()
        loading?.cancel()
        test.value = ConnectionTest.None
        models.value = ModelList.None
    }

    private fun isWebAddress(address: String): Boolean = address.toHttpUrlOrNull() != null
}
