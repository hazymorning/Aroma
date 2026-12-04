package app.aroma.core.format

import app.aroma.core.model.Recipe
import java.util.Locale

/**
 * For each of the recipe's steps, the indexes of the ingredients it uses: as the recipe links them,
 * where it has links, otherwise as the step names them.
 */
fun Recipe.ingredientsByStep(locale: Locale): List<List<Int>> {
    linkedIngredients()?.let { return it }
    val lines = ingredients.map { IngredientFormatter.format(it, 1.0, locale).toPlainText() }
    return StepLinks.of(lines, steps.map { it.text })
}

/** For each of the recipe's steps, the indexes of the ingredients linked to it, or null where the recipe links none. */
fun Recipe.linkedIngredients(): List<List<Int>>? {
    if (steps.none { it.ingredientIds.isNotEmpty() }) return null
    val byId = ingredients.withIndex().associate { (index, ingredient) -> ingredient.id to index }
    return steps.map { step ->
        step.ingredientIds
            .mapNotNull { byId[it] }
            .distinct()
            .sorted()
    }
}
