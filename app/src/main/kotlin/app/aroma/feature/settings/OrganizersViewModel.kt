package app.aroma.feature.settings

import app.aroma.core.model.OrganizerKind
import app.aroma.data.repository.OrganizerRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

class OrganizersViewModel(private val organizers: OrganizerRepository) : AromaViewModel<Nothing>() {
    val state: StateFlow<OrganizersUiState> =
        combine(organizers.uses(OrganizerKind.Category), organizers.uses(OrganizerKind.Tag), ::OrganizersUiState)
            .whileShown(OrganizersUiState())

    fun create(kind: OrganizerKind, name: String) = change { organizers.create(kind, name) }

    /** Two of the same kind become one when they get the same name. */
    fun rename(id: String, name: String) = change { organizers.rename(id, name) }

    fun delete(id: String) = change { organizers.delete(id) }
}
