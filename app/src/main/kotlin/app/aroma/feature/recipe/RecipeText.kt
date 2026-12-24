package app.aroma.feature.recipe

import android.content.res.Resources
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.onOneLine
import app.aroma.core.format.totalTime
import app.aroma.core.model.Recipe
import app.aroma.ui.components.recipeTimeText

/** Plain text that reads the same in any messenger and parses back into the recipe when shared to Aroma. */
fun shareText(recipe: Recipe, resources: Resources): String {
    val locale = resources.configuration.locales[0]
    val ingredients = recipe.ingredients.flatMap { titleLines(it.section) + "- ${IngredientFormatter.format(it, 1.0, locale).readable()}" }
    val steps =
        recipe.steps.flatMapIndexed { index, step ->
            titleLines(step.title).drop(if (index == 0) 1 else 0) + "${index + 1}. ${step.text.onOneLine()}"
        }
    val notes = recipe.notes.map { note -> listOf(note.title.trim(), note.text.onOneLine()).filter { it.isNotEmpty() }.joinToString(": ") }
    val source = recipe.sourceUrl.orEmpty().trim()

    fun section(title: Int, lines: List<String>) = if (lines.isEmpty()) "" else "${resources.getString(title)}\n${lines.joinToString("\n")}"

    val blocks =
        listOf(
            listOfNotNull(recipe.name.trim(), facts(recipe, resources)).joinToString("\n"),
            recipe.description.trim(),
            section(R.string.recipe_ingredients, ingredients),
            section(R.string.recipe_steps, steps),
            section(R.string.recipe_notes, notes.filter { it.isNotEmpty() }),
            if (source.isEmpty()) "" else resources.getString(R.string.recipe_share_source, source),
        )
    return blocks.filter { it.isNotEmpty() }.joinToString("\n\n")
}

private fun facts(recipe: Recipe, resources: Resources): String? {
    val locale = resources.configuration.locales[0]
    val facts =
        listOfNotNull(
            recipe.servings.takeIf { it > 0 }?.let { resources.servingsText(it, locale) },
            recipe.yieldText?.onOneLine()?.takeIf { it.isNotEmpty() },
            resources.recipeTimeText(recipe.prepTime)?.let { "${resources.getString(R.string.recipe_prep_time)} $it" },
            resources.recipeTimeText(recipe.cookTime)?.let { "${resources.getString(R.string.recipe_cook_time)} $it" },
            resources.recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))?.let {
                "${resources.getString(R.string.recipe_total_time)} $it"
            },
        )
    return facts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

/** A blank line sets a title apart from the lines before it. */
private fun titleLines(title: String?): List<String> {
    val name = title.orEmpty().onOneLine().removeSuffix(":")
    return if (name.isEmpty()) emptyList() else listOf("", "$name:")
}
