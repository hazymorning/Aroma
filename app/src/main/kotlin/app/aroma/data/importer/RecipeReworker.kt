package app.aroma.data.importer

import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.flow.first

/** Has the AI restructure and optionally translate a recipe, applied in one update via [adopt]. */
class RecipeReworker(
    private val recipes: RecipeRepository,
    private val organizers: OrganizerRepository,
    private val ai: suspend () -> RecipeAi?,
) {
    /** Returns the original recipe so [undo] can restore it. */
    suspend fun rework(id: String, translateTo: String?, onStep: (ImportStep) -> Unit): Recipe {
        val recipe = recipes.get(id) ?: throw AromaError.NotFound()
        val reader = ai() ?: throw AromaError.AiFailed(Reason.Off)
        val known = organizers.organizers().first()
        onStep(if (translateTo != null) ImportStep.Translating else ImportStep.ReadingRecipe)
        val request =
            AiRequest(
                recipe = recipe,
                language = translateTo,
                categories = known.categories.map { it.name },
                tags = known.tags.map { it.name },
            )
        val draft = reader.read(request) ?: throw AromaError.AiFailed(Reason.Unreadable)
        onStep(ImportStep.Saving)
        recipes.update(adopt(recipe, tidy(draft, source = ""), translated = translateTo != null))
        return recipe
    }

    suspend fun undo(recipe: Recipe) = recipes.update(recipe)
}

/**
 * Takes the draft's non-empty content and adds its categories and tags; the name only when [translated].
 * Photo, link, nutrition, tools and user data stay.
 */
internal fun adopt(recipe: Recipe, draft: Recipe, translated: Boolean): Recipe =
    recipe.copy(
        name = draft.name.takeIf { translated && it.isNotBlank() } ?: recipe.name,
        description = draft.description.ifBlank { recipe.description },
        servings = draft.servings.takeIf { it > 0 } ?: recipe.servings,
        yieldText = draft.yieldText ?: recipe.yieldText,
        prepTime = draft.prepTime ?: recipe.prepTime,
        cookTime = draft.cookTime ?: recipe.cookTime,
        totalTime = draft.totalTime ?: recipe.totalTime,
        ingredients = draft.ingredients.ifEmpty { recipe.ingredients },
        steps = draft.steps.ifEmpty { recipe.steps },
        notes = draft.notes.ifEmpty { recipe.notes },
        categories = joined(recipe.categories, draft.categories),
        tags = joined(recipe.tags, draft.tags),
    )

/** [own] plus suggestions not already present by name. */
private fun joined(own: List<Organizer>, suggested: List<Organizer>): List<Organizer> =
    own + suggested.filter { new -> own.none { it.sameAs(new) } }.distinctBy { it.name.lowercase() }
