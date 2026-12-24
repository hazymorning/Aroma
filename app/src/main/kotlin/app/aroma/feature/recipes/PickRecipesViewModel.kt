package app.aroma.feature.recipes

import app.aroma.core.model.CookbookChoice
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.togglingRecipe
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** [title] is null for a list of Home without a name of its own. */
data class PickRecipesUiState(val title: String? = "", val query: String = "", val choices: List<PickChoice>? = null)

/** [toggle] is null where a tap cannot change what the collection holds, as in a cookbook that Mealie fills. */
data class PickChoice(val recipe: RecipeSummary, val held: Boolean, val toggle: (suspend () -> Unit)? = null)

class PickTarget(val title: String?, val choiceOf: (RecipeSummary) -> PickChoice)

fun cookbookTarget(
    id: String,
    cookbooks: CookbookRepository,
    organizers: OrganizerRepository,
    recipes: RecipeRepository,
): Flow<PickTarget?> =
    combine(cookbooks.cookbook(id), organizers.organizers()) { cookbook, known ->
        cookbook?.let {
            PickTarget(cookbook.name) { recipe ->
                val choice = CookbookChoice.of(cookbook, recipe.organizers, known)
                PickChoice(recipe, choice.held, choice.change?.let { change -> { recipes.file(recipe.id, change) } })
            }
        }
    }

fun homeListTarget(id: String, settings: SettingsRepository): Flow<PickTarget?> =
    settings.settings.map { app -> app.home.firstOrNull { it.id == id } }.distinctUntilChanged().map { list ->
        list?.let {
            PickTarget(list.title) { recipe ->
                PickChoice(recipe, recipe.id in list.arranged) { settings.changeHome { it.togglingRecipe(id, recipe.id) } }
            }
        }
    }

class PickRecipesViewModel(recipes: RecipeRepository, target: Flow<PickTarget?>) : AromaViewModel<Nothing>() {
    private val query = MutableStateFlow("")

    val state: StateFlow<PickRecipesUiState> =
        combine(target, recipes.search(query, RecipeQuery(sort = RecipeSort.Name))) { target, found ->
            if (target == null) PickRecipesUiState() else PickRecipesUiState(target.title, choices = found.map(target.choiceOf))
        }.flowOn(Dispatchers.Default)
            .combine(query) { page, text -> page.copy(query = text) }
            .whileShown(PickRecipesUiState())

    fun search(text: String) {
        query.value = text
    }

    fun toggle(choice: PickChoice) = change { choice.toggle?.invoke() }
}
