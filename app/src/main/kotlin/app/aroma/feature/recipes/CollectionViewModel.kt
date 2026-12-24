package app.aroma.feature.recipes

import app.aroma.core.model.Cookbook
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.time.LocalDate

data class CollectionUiState(
    val recipes: List<RecipeSummary>? = null,
    /** A deleted one keeps its name until its page has closed. */
    val cookbook: Cookbook? = null,
    val isDeleted: Boolean = false,
    val missing: OrganizerKind? = null,
) {
    /** Some of Mealie's rules can only be changed there. */
    val canRefill: Boolean get() = cookbook != null && FilingChoice.of(cookbook.rule) != null
}

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionViewModel(
    recipes: (today: LocalDate) -> Flow<List<RecipeSummary>>,
    cookbook: Flow<Cookbook?> = emptyFlow(),
    organizers: Flow<Organizers> = emptyFlow(),
) : AromaViewModel<Nothing>() {
    private val mutableState = MutableStateFlow(CollectionUiState())

    val state: StateFlow<CollectionUiState> =
        mutableState.fedBy(
            days().flatMapLatest(recipes).onEach { found -> mutableState.update { it.copy(recipes = found) } },
            combine(cookbook, organizers) { book, known ->
                mutableState.update {
                    it.copy(
                        cookbook = book ?: it.cookbook,
                        isDeleted = book == null,
                        missing = book?.missing(known),
                    )
                }
            },
        )
}
