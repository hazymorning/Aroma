package app.aroma.testing

import app.aroma.core.model.Ingredient
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step

/** A four-serving recipe with only the given fields. */
fun sampleRecipe(
    name: String = "Gnocchi",
    id: String = "id-${name.lowercase()}",
    categories: List<Organizer> = emptyList(),
    ingredients: List<Ingredient> = emptyList(),
    steps: List<Step> = emptyList(),
): Recipe = Recipe(id = id, name = name, servings = 4.0, categories = categories, ingredients = ingredients, steps = steps)
