package app.aroma.feature.recipe

import android.content.res.Resources
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.Quantities
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Recipe
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.components.totalTime
import java.util.Locale

/**
 * [recipe] as text to send to anyone, whole: what it makes and how long it takes, its ingredients,
 * steps and notes, and where it comes from. Plain lines without markup read alike in every messenger
 * and mail, and shared to Aroma the text comes back as the recipe: the facts are the line under the
 * name, ingredients are the lines starting with "- " under their heading, a line ending in a colon
 * between them the title of a section, steps are numbered, each title of theirs on a line of its own
 * after an empty one, and the source is the last line.
 */
fun shareText(recipe: Recipe, resources: Resources): String {
    val blocks = mutableListOf(listOf(recipe.name.trim()) + listOfNotNull(facts(recipe, resources)))
    recipe.description
        .trim()
        .takeIf { it.isNotEmpty() }
        ?.let { blocks += listOf(it) }
    if (recipe.ingredients.isNotEmpty()) {
        val locale = resources.configuration.locales[0]
        blocks +=
            listOf(resources.getString(R.string.recipe_ingredients)) +
            recipe.ingredients.flatMap { ingredient ->
                // An empty line before a section's title, so it reads as one without the dash.
                val title =
                    ingredient.section
                        ?.let(::titleLine)
                        ?.let { listOf("", it) }
                        .orEmpty()
                title + "- ${line(ingredient, locale)}"
            }
    }
    if (recipe.steps.isNotEmpty()) {
        blocks +=
            listOf(resources.getString(R.string.recipe_steps)) +
            recipe.steps.flatMapIndexed { index, step ->
                val title =
                    step.title
                        ?.let(::titleLine)
                        ?.let { if (index == 0) listOf(it) else listOf("", it) }
                        .orEmpty()
                title + "${index + 1}. ${oneLine(step.text)}"
            }
    }
    val notes = recipe.notes.filter { it.title.isNotBlank() || it.text.isNotBlank() }
    if (notes.isNotEmpty()) {
        blocks +=
            listOf(resources.getString(R.string.recipe_notes)) +
            notes.map { note -> listOf(note.title.trim(), oneLine(note.text)).filter { it.isNotEmpty() }.joinToString(": ") }
    }
    recipe.sourceUrl
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { blocks += listOf(resources.getString(R.string.recipe_share_source, it)) }
    return blocks.joinToString("\n\n") { it.joinToString("\n") }
}

/** How many it serves, what else it makes and how long it takes, on one line; null where the recipe says none of it. */
private fun facts(recipe: Recipe, resources: Resources): String? {
    val locale = resources.configuration.locales[0]
    val servings =
        recipe.servings.takeIf { it > 0 }?.let { count ->
            val text = Quantities.display(count, preferFraction = false, locale = locale)?.toPlainText() ?: count.toString()
            resources.getQuantityString(R.plurals.servings, Math.round(count).toInt(), text)
        }
    val facts =
        listOfNotNull(
            servings,
            recipe.yieldText?.let(::oneLine)?.takeIf { it.isNotEmpty() },
            resources.recipeTimeText(recipe.prepTime)?.let { "${resources.getString(R.string.recipe_prep_time)} $it" },
            resources.recipeTimeText(recipe.cookTime)?.let { "${resources.getString(R.string.recipe_cook_time)} $it" },
            resources.recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))?.let {
                "${resources.getString(R.string.recipe_total_time)} $it"
            },
        )
    return facts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

/** An ingredient as the recipe page lists it: amount, unit and food, then the note after a comma. */
private fun line(ingredient: Ingredient, locale: Locale): String {
    val line = IngredientFormatter.format(ingredient, 1.0, locale)
    val named = listOf(line.measureText(), line.text).filter { it.isNotBlank() }.joinToString(" ")
    return listOfNotNull(named.ifEmpty { null }, line.note).joinToString(", ")
}

/** [title] as the line that titles a section, ending in a colon; null where it says nothing. */
private fun titleLine(title: String): String? = oneLine(title).takeIf { it.isNotEmpty() }?.let { if (it.endsWith(":")) it else "$it:" }

/** [text] on one line, as a numbered step or a note is read back only from one. */
private fun oneLine(text: String): String =
    text
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
