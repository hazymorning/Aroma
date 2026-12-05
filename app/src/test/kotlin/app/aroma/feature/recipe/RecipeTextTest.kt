package app.aroma.feature.recipe

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.importer.recipeFromText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * A recipe shared as text reads the same in any app, and shared back to Aroma it is the recipe again:
 * its name, what it makes and how long it takes, its ingredients under the titles of their sections,
 * with fractions and spans as written, its steps and their titles, its notes and its source.
 */
@RunWith(RobolectricTestRunner::class)
class RecipeTextTest {
    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    private fun ingredient(
        section: String? = null,
        quantity: Double = 0.0,
        unit: String? = null,
        food: String? = null,
        note: String = "",
    ) = Ingredient(
        id = "i${section.orEmpty()}$quantity$unit$food$note",
        section = section,
        quantity = quantity,
        unit = unit?.let { IngredientUnit(it) },
        food = food?.let { IngredientFood(it) },
        note = note,
    )

    private val zwiebelkuchen =
        Recipe(
            id = "1",
            name = "Zwiebelkuchen",
            description = "Wie bei Oma.\nAm besten lauwarm.",
            servings = 4.0,
            yieldText = "1 Blech",
            prepTime = RecipeTime(minutes = 30),
            cookTime = RecipeTime(minutes = 45),
            totalTime = RecipeTime(minutes = 80),
            ingredients =
                listOf(
                    ingredient(section = "Für den Teig", quantity = 250.0, unit = "g", food = "Mehl"),
                    ingredient(quantity = 0.5, unit = "Würfel", food = "Hefe"),
                    ingredient(section = "Für den Belag:", note = "2–3 EL Öl"),
                    ingredient(quantity = 1.0, unit = "kg", food = "Zwiebeln", note = "in Ringen"),
                    ingredient(note = "Salz"),
                ),
            steps =
                listOf(
                    Step("a", title = "Teig", text = "Mehl und Hefe verkneten.\nZugedeckt gehen lassen."),
                    Step("b", text = "Den Teig ausrollen."),
                    Step("c", title = "Belag", text = "Die Zwiebeln im Öl weich dünsten."),
                ),
            notes = listOf(RecipeNote("Lagerung", "Hält sich zwei Tage."), RecipeNote("", "Mit Speck noch besser.")),
            sourceUrl = "https://example.com/zwiebelkuchen",
        )

    private val onionTart =
        zwiebelkuchen.copy(
            name = "Onion tart",
            description = "Like grandma's.\nBest served warm.",
            yieldText = "1 tray",
            ingredients =
                listOf(
                    ingredient(section = "For the dough", quantity = 2.0, unit = "cups", food = "flour"),
                    ingredient(quantity = 0.25, unit = "tsp", food = "salt"),
                    ingredient(section = "For the topping", note = "2–3 tbsp oil"),
                    ingredient(quantity = 1.5, unit = "lb", food = "onions", note = "sliced"),
                ),
            steps =
                listOf(
                    Step("a", title = "Dough", text = "Knead flour and salt.\nLet it rest."),
                    Step("b", text = "Roll the dough out."),
                    Step("c", title = "Topping", text = "Soften the onions in the oil."),
                ),
            notes = listOf(RecipeNote("Storage", "Keeps for two days.")),
            sourceUrl = "https://example.com/onion-tart",
        )

    /** Each ingredient as a list shows it: its section, then amount, unit and food, the note after a comma. */
    private fun lines(recipe: Recipe, locale: Locale): List<String> =
        recipe.ingredients.flatMap { ingredient ->
            val line = IngredientFormatter.format(ingredient, 1.0, locale)
            val named = listOf(line.measureText(), line.text).filter { it.isNotBlank() }.joinToString(" ")
            listOfNotNull(ingredient.section?.trimEnd(':')?.let { "# $it" }, listOfNotNull(named, line.note).joinToString(", "))
        }

    private fun roundTrip(recipe: Recipe, locale: Locale) {
        val shared = shareText(recipe, resources(locale))
        val back = recipeFromText(shared, untitled = "?")

        assertEquals(shared, recipe.name, back.name)
        assertEquals(shared, recipe.description, back.description)
        assertEquals(shared, recipe.servings, back.servings, 0.0)
        assertEquals(shared, recipe.yieldText, back.yieldText)
        assertEquals(shared, recipe.prepTime, back.prepTime)
        assertEquals(shared, recipe.cookTime, back.cookTime)
        assertEquals(shared, recipe.totalTime, back.totalTime)
        assertEquals(shared, lines(recipe, locale), lines(back, locale))
        assertEquals(shared, recipe.steps.map { it.title }, back.steps.map { it.title })
        assertEquals(shared, recipe.steps.map { it.text.replace("\n", " ") }, back.steps.map { it.text })
        assertEquals(
            shared,
            recipe.notes.map { listOf(it.title, it.text).filter(String::isNotEmpty).joinToString(": ") },
            back.notes.map { it.text },
        )
        assertEquals(shared, recipe.sourceUrl, back.sourceUrl)
    }

    @Test
    fun `a German recipe shared as text is read back whole`() = roundTrip(zwiebelkuchen, Locale.GERMANY)

    @Test
    fun `an English recipe shared as text is read back whole`() = roundTrip(onionTart, Locale.UK)

    @Test
    fun `the text is plain, without markup and without a word of advertising`() {
        val shared = shareText(zwiebelkuchen, resources(Locale.GERMANY))

        assertEquals(
            """
            Zwiebelkuchen
            4 Portionen · 1 Blech · Vorbereitung 30 Min. · Kochzeit 45 Min. · Gesamt 1 Std. 20 Min.

            Wie bei Oma.
            Am besten lauwarm.

            Zutaten

            Für den Teig:
            - 250 g Mehl
            - ½ Würfel Hefe

            Für den Belag:
            - 2–3 EL Öl
            - 1 kg Zwiebeln, in Ringen
            - Salz

            Zubereitung
            Teig:
            1. Mehl und Hefe verkneten. Zugedeckt gehen lassen.
            2. Den Teig ausrollen.

            Belag:
            3. Die Zwiebeln im Öl weich dünsten.

            Notizen
            Lagerung: Hält sich zwei Tage.
            Mit Speck noch besser.

            Quelle: https://example.com/zwiebelkuchen
            """.trimIndent(),
            shared.replace(' ', ' '),
        )
        listOf("*", "_", "#", "Aroma").forEach { assertFalse(it, shared.contains(it)) }
    }

    @Test
    fun `a recipe of only a name and steps is read back as well`() {
        val plain = Recipe(id = "2", name = "Tee", steps = listOf(Step("a", text = "Wasser kochen."), Step("b", text = "Aufgießen.")))

        val back = recipeFromText(shareText(plain, resources(Locale.GERMANY)), untitled = "?")

        assertEquals("Tee", back.name)
        assertEquals(listOf("Wasser kochen.", "Aufgießen."), back.steps.map { it.text })
        assertEquals("", back.description)
    }
}
