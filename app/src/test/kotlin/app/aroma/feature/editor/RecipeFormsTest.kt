package app.aroma.feature.editor

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RecipeFormsTest {
    private val stored =
        Recipe(
            id = "gnocchi",
            name = "Gnocchi",
            servings = 4.0,
            ingredients =
                listOf(
                    Ingredient("gnocchi", note = "500 g Gnocchi"),
                    Ingredient("butter", "Butter", 50.0, IngredientUnit("g"), IngredientFood("Butter"), note = "kalt"),
                ),
            steps =
                listOf(
                    Step("cook", title = "Kochen", text = "Gnocchi kochen.", ingredientIds = listOf("gnocchi")),
                    Step("fry", title = "Braten", text = "In Butter braten.", ingredientIds = listOf("butter")),
                ),
        )
    private val opened = stored.toForm(Locale.GERMANY)

    @Test
    fun `a corrected step keeps its title and its ingredients, also in another place`() {
        val form =
            opened.copy(
                ingredients = opened.ingredients.map { it.copy(text = it.text.replace("50 g Butter", "80 g Butter")) },
                steps = opened.steps.map { it.copy(text = it.text.replace("braten", "goldbraun braten")) }.reversed(),
            )

        val saved = stored.edited(opened, form, Locale.GERMANY)

        assertEquals(listOf(null to "500 g Gnocchi", "Butter" to "80 g Butter, kalt"), saved.ingredients.map { it.section to it.note })
        assertEquals(listOf("gnocchi", "butter"), saved.ingredients.map { it.id })
        assertEquals(listOf(stored.steps[1].copy(text = "In Butter goldbraun braten."), stored.steps[0]), saved.steps)
    }

    @Test
    fun `a category or tag still in its field is saved too`() {
        val form = opened.copy(newCategory = "Hauptgericht ", newTag = "schnell")

        val saved = stored.copy(tags = listOf(Organizer("1", "Schnell"))).edited(opened, form, Locale.GERMANY)

        assertEquals(listOf("Hauptgericht") to listOf("Schnell"), saved.categories.map { it.name } to saved.tags.map { it.name })
    }

    @Test
    fun `what the cook left alone stays as it came in meanwhile`() {
        val synced = stored.copy(servings = 6.0, ingredients = stored.ingredients + Ingredient("sage", note = "Salbei"))
        val form = opened.copy(name = "Gnocchi mit Salbei", ingredients = opened.ingredients + EditorRow(""))

        val saved = synced.edited(opened, form, Locale.GERMANY)

        assertEquals(synced.copy(name = "Gnocchi mit Salbei"), saved)
    }
}
