package app.aroma.core.format

import app.aroma.core.model.Recipe
import java.util.Locale

/** Ingredient indexes per step, from the recipe's links if it has any, else from what each step names. */
fun Recipe.ingredientsByStep(locale: Locale): List<List<Int>> {
    linkedIngredients()?.let { return it }
    val lines = ingredients.map { IngredientFormatter.format(it, 1.0, locale).toPlainText() }
    return StepLinks.of(lines, steps.map { it.text })
}

/** Linked ingredient indexes per step, or null when no step has links. */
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
