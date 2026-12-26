package app.aroma.feature.recipes

import androidx.lifecycle.viewModelScope
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Organizers
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CookbookEditorUiState(val organizers: Organizers? = null, val error: AromaError? = null, val isDone: Boolean = false)

class CookbookEditorViewModel(private val cookbooks: CookbookRepository, organizers: OrganizerRepository, private val id: String?) :
    AromaViewModel<Nothing>() {
    private val mutableState = MutableStateFlow(CookbookEditorUiState())

    val state: StateFlow<CookbookEditorUiState> =
        mutableState.fedBy(organizers.organizers().onEach { all -> mutableState.update { it.copy(organizers = all) } })

    private var isFinishing = false

    fun save(name: String, description: String, choice: FilingChoice?) =
        finish {
            if (id == null) {
                cookbooks.create(name, description, choice ?: FilingChoice())
            } else {
                cookbooks.update(id, name, description, choice)
            }
        }

    fun delete() = finish { if (id != null) cookbooks.delete(id) }

    private fun finish(change: suspend () -> Unit) {
        if (isFinishing) return
        isFinishing = true
        mutableState.update { it.copy(error = null) }
        viewModelScope.launch {
            attempt { change() }
                .onSuccess { mutableState.update { it.copy(isDone = true) } }
                .onError { error ->
                    isFinishing = false
                    mutableState.update { it.copy(error = error) }
                }
        }
    }
}
