package app.aroma.testing

import app.aroma.core.model.Ingredient
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step

/** A recipe of four servings with only what a test gives it; its id is its name's, lower case, with "id-" before it. */
fun sampleRecipe(
    name: String = "Gnocchi",
    id: String = "id-${name.lowercase()}",
    categories: List<Organizer> = emptyList(),
    ingredients: List<Ingredient> = emptyList(),
    steps: List<Step> = emptyList(),
): Recipe = Recipe(id = id, name = name, servings = 4.0, categories = categories, ingredients = ingredients, steps = steps)
