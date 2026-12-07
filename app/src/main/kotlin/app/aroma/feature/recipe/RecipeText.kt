package app.aroma.feature.recipe

import android.content.res.Resources
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.Quantities
import app.aroma.core.model.Recipe
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.components.totalTime

/**
 * Plain text that reads the same in any messenger and parses back into the recipe when shared to Aroma.
 * Layout: facts under the name, "- " ingredients, "Title:" sections, numbered steps, source last.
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
                // A blank line sets the section title apart from the dashed ingredients.
                val title =
                    ingredient.section
                        ?.let(::titleLine)
                        ?.let { listOf("", it) }
                        .orEmpty()
                title + "- ${ingredientText(IngredientFormatter.format(ingredient, 1.0, locale))}"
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

/** Servings, yield and times on one line, or null when the recipe has none. */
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

/** As the recipe page lists it: amount, unit and food, then the note after a comma; [separator] joins amount and unit. */
internal fun ingredientText(line: IngredientLine, separator: String = " "): String {
    val named = listOf(line.measureText(separator), line.text).filter { it.isNotBlank() }.joinToString(" ")
    return listOfNotNull(named.ifEmpty { null }, line.note).joinToString(", ")
}

/** [title] ending in a colon, or null when blank. */
private fun titleLine(title: String): String? = oneLine(title).takeIf { it.isNotEmpty() }?.let { if (it.endsWith(":")) it else "$it:" }

/** Joins [text] into one line, since a step or note is only parsed back from a single line. */
private fun oneLine(text: String): String =
    text
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
