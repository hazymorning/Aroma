package app.aroma.feature.recipe

import android.content.res.Resources
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.Quantities
import app.aroma.core.model.Recipe
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.components.totalTime

/**
 * [recipe] as text to send to anyone, whole: what it makes and how long it takes, its ingredients,
 * steps and notes, and where it comes from. Plain lines without markup read alike in every messenger
 * and mail, and shared to Aroma the text comes back as the recipe: ingredients are the lines starting
 * with "- " under their heading, a line between them without it the title of a section, and steps
 * are numbered.
 */
fun shareText(recipe: Recipe, resources: Resources): String {
    val locale = resources.configuration.locales[0]
    val servings =
        recipe.servings.takeIf { it > 0 }?.let { count ->
            val text = Quantities.display(count, preferFraction = false, locale = locale)?.toPlainText() ?: count.toString()
            resources.getQuantityString(R.plurals.servings, Math.round(count).toInt(), text)
        } ?: recipe.yieldText?.trim()?.takeIf { it.isNotEmpty() }
    val facts =
        listOfNotNull(
            servings,
            resources.recipeTimeText(recipe.prepTime)?.let { "${resources.getString(R.string.recipe_prep_time)} $it" },
            resources.recipeTimeText(recipe.cookTime)?.let { "${resources.getString(R.string.recipe_cook_time)} $it" },
            resources.recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))?.let {
                "${resources.getString(R.string.recipe_total_time)} $it"
            },
        )
    val blocks = mutableListOf(listOf(recipe.name.trim()) + listOfNotNull(facts.joinToString(" · ").takeIf { it.isNotEmpty() }))
    recipe.description
        .trim()
        .takeIf { it.isNotEmpty() }
        ?.let { blocks += listOf(it) }
    if (recipe.ingredients.isNotEmpty()) {
        blocks +=
            listOf(resources.getString(R.string.recipe_ingredients)) +
            recipe.ingredients.flatMap { ingredient ->
                // A blank line before a section's title, so it reads as one without the dash.
                val title =
                    ingredient.section
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { listOf("", it) }
                        .orEmpty()
                title + "- ${IngredientFormatter.format(ingredient, 1.0, locale).toPlainText()}"
            }
    }
    if (recipe.steps.isNotEmpty()) {
        blocks +=
            listOf(resources.getString(R.string.recipe_steps)) +
            recipe.steps.mapIndexed { index, step ->
                val title =
                    step.title
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { "$it: " }
                        .orEmpty()
                "${index + 1}. $title${step.text.trim()}"
            }
    }
    val notes = recipe.notes.filter { it.title.isNotBlank() || it.text.isNotBlank() }
    if (notes.isNotEmpty()) {
        blocks +=
            listOf(resources.getString(R.string.recipe_notes)) +
            notes.map { note -> listOf(note.title.trim(), note.text.trim()).filter { it.isNotEmpty() }.joinToString(": ") }
    }
    recipe.sourceUrl
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { blocks += listOf(resources.getString(R.string.recipe_share_source, it)) }
    return blocks.joinToString("\n\n") { it.joinToString("\n") }
}
