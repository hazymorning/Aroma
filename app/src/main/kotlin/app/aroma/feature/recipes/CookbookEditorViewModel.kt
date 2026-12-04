package app.aroma.feature.recipes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Cookbook
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Organizers
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What became of a change to a cookbook. */
sealed interface CookbookEvent {
    data object Deleted : CookbookEvent

    data class Failed(val error: AromaError) : CookbookEvent
}

/** Makes, changes and deletes cookbooks, wherever a page offers it. */
class CookbookEditorViewModel(private val cookbooks: CookbookRepository, organizers: OrganizerRepository) : ViewModel() {
    /** The categories and tags a cookbook can gather its recipes by; null until known. */
    val organizers: StateFlow<Organizers?> = organizers.organizers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val outbox = Channel<CookbookEvent>(Channel.BUFFERED)
    val events: Flow<CookbookEvent> = outbox.receiveAsFlow()

    /** The cookbook [id] as it changes; null once there is none. */
    fun cookbook(id: String): Flow<Cookbook?> = cookbooks.cookbook(id)

    fun create(name: String, description: String, choice: FilingChoice) = change { cookbooks.create(name, description, choice) }

    fun update(id: String, name: String, description: String, choice: FilingChoice?) =
        change {
            cookbooks.update(id, name, description, choice)
        }

    fun delete(id: String) =
        change {
            cookbooks.delete(id)
            outbox.send(CookbookEvent.Deleted)
        }

    private fun change(block: suspend () -> Unit) =
        viewModelScope.launch {
            attempt { block() }.onFailure { outbox.send(CookbookEvent.Failed(it.toAromaError())) }
        }
}
