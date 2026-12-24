package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.pairedWith
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.Step
import app.aroma.core.model.adopt
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.data.ai.AiIngredient
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.ai.inOneText
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.ImportStep
import kotlinx.coroutines.flow.first

/** A recipe right [before] the AI reworked it and right [after]. */
data class Rework(val before: Recipe, val after: Recipe)

/** The AI puts a recipe in order and, if asked, translates it. */
class RecipeReworker(
    private val recipes: RecipeRepository,
    private val organizers: OrganizerRepository,
    private val ai: suspend () -> RecipeAi?,
) {
    suspend fun rework(id: String, translateTo: String?, onStep: (ImportStep) -> Unit): Rework {
        val asked = recipes.get(id) ?: throw AromaError.NotFound()
        val reader = AiReader(ai() ?: throw AromaError.AiFailed(Reason.Off), translateTo, organizers.organizers().first())
        onStep(if (translateTo != null) ImportStep.Translating else ImportStep.ReadingRecipe)
        val answer = reader.read(AiRequest(recipe = asked)) ?: throw AromaError.AiFailed(Reason.Unreadable)
        onStep(ImportStep.Saving)
        val reworked = tidy(answer, source = "").filledUpFrom(asked, translated = translateTo != null)
        lateinit var rework: Rework
        recipes.change(id) { now -> now.adopt(from = asked, to = reworked).also { rework = Rework(now, it) } }
        return rework
    }

    suspend fun undo(rework: Rework) = recipes.change(rework.before.id) { it.adopt(from = rework.after, to = rework.before) }
}

/**
 * What the AI leaves out stays as [asked]. Lines, steps and notes that read as before also keep what it does not tell,
 * such as a food's aisle or a step's time.
 */
private fun Recipe.filledUpFrom(asked: Recipe, translated: Boolean): Recipe {
    val before = tidy(asked, source = "")
    val lines = ingredients.ifEmpty { before.ingredients }.pairedWith(before.ingredients, IngredientLines::line)
    val newIds = lines.associate { (line, same) -> same?.id to line.id }
    val linked = steps.any { it.ingredientIds.isNotEmpty() }
    return copy(
        name = name.takeIf { translated && it.isNotEmpty() } ?: asked.name,
        description = description.ifEmpty { asked.description },
        servings = servings.takeIf { it > 0 } ?: asked.servings,
        yieldText = yieldText ?: asked.yieldText,
        ingredients =
            lines.map { (line, same) ->
                val splitAnew = line.food != null && line.food.name != same?.let(AiIngredient::of)?.food
                if (same == null || splitAnew) line else same.copy(id = line.id, section = line.section)
            },
        steps =
            steps.ifEmpty { before.steps }.pairedWith(before.steps, Step::text).map { (step, same) ->
                if (same == null) return@map step
                val links = if (linked) step.ingredientIds else same.ingredientIds.mapNotNull(newIds::get)
                step.copy(ingredientIds = links, durationSeconds = same.durationSeconds)
            },
        notes = notes.pairedWith(before.notes, RecipeNote::inOneText).map { (note, same) -> same ?: note }.ifEmpty { asked.notes },
        categories = asked.categories + categories,
        tags = asked.tags + tags,
    )
}

/** Takes over what changed [from] one [to] the other. What the cook or a sync has changed here since stays. */
private fun Recipe.adopt(from: Recipe, to: Recipe): Recipe {
    fun <T> pick(part: (Recipe) -> T): T = part(if (part(this) == part(from)) to else this)

    val (ingredients, steps) = pick { it.ingredients to it.steps }
    return copy(
        name = pick(Recipe::name),
        description = pick(Recipe::description),
        servings = pick(Recipe::servings),
        yieldText = pick(Recipe::yieldText),
        prepTime = pick(Recipe::prepTime),
        cookTime = pick(Recipe::cookTime),
        totalTime = pick(Recipe::totalTime),
        ingredients = ingredients,
        steps = steps,
        notes = pick(Recipe::notes),
        categories = categories.adopt(from.categories, to.categories),
        tags = tags.adopt(from.tags, to.tags),
    )
}
