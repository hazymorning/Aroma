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

/**
 * Lets the AI go over a recipe that is there already: put its ingredients and their sections in
 * order, read them into amounts, units and foods, link each step to the ingredients it uses, file it
 * under categories and tags, and translate it on request. The AI is given the recipe itself, and the
 * recipe takes its version of the content in one change; all that is the recipe's own stays.
 */
class RecipeReworker(
    private val recipes: RecipeRepository,
    private val organizers: OrganizerRepository,
    private val ai: suspend () -> RecipeAi?,
) {
    /** Reworks the recipe [id], translated into [translateTo] where that is set; the recipe as it was, to put it back. */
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

    /** Puts [recipe] back as it was before its rework, in one change. */
    suspend fun undo(recipe: Recipe) = recipes.update(recipe)
}

/**
 * What [recipe] takes from the AI's [draft]: the description, yield, times, ingredients, steps with
 * the ingredients they use, and notes, each where the draft has some, and the categories and tags
 * beside its own; the name only when [translated]. Its photo, link, nutrition, tools and all the
 * user did with it stay its own.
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

/** The recipe's [own] categories or tags, with those of the AI it does not have by name. */
private fun joined(own: List<Organizer>, suggested: List<Organizer>): List<Organizer> =
    own + suggested.filter { new -> own.none { it.sameAs(new) } }.distinctBy { it.name.lowercase() }
