package app.aroma.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The categories and tags, each with how many recipes are filed under it, to make, rename and remove. */
class OrganizersViewModel(private val organizers: OrganizerRepository) : ViewModel() {
    val state: StateFlow<OrganizersUiState> =
        combine(organizers.uses(OrganizerKind.Category), organizers.uses(OrganizerKind.Tag), ::OrganizersUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrganizersUiState())

    private val outbox = Channel<AromaError>(Channel.BUFFERED)

    /** A change that could not be kept. */
    val failures: Flow<AromaError> = outbox.receiveAsFlow()

    fun create(kind: OrganizerKind, name: String) = change { organizers.create(kind, name) }

    /** Another name; where one of its kind has that name already, the two become one. */
    fun rename(organizer: Organizer, name: String) = change { organizers.rename(organizer.id, name) }

    fun delete(organizer: Organizer) = change { organizers.delete(organizer.id) }

    private fun change(block: suspend () -> Unit) =
        viewModelScope.launch {
            attempt { block() }.onFailure { outbox.send(it.toAromaError()) }
        }
}
