package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.testing.FakeAi
import app.aroma.testing.LocalData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

/** AI rework of an existing recipe: content changes at once, own data stays, and it can be undone. */
@RunWith(RobolectricTestRunner::class)
class RecipeReworkerTest {
    private val data = LocalData()

    @After
    fun tearDown() = data.close()

    private fun keep(): Recipe =
        runBlocking {
            val id =
                data.recipes.add(
                    Recipe(
                        id = "",
                        name = "Kartoffelsuppe",
                        description = "Wie bei Oma.",
                        photo = Photo("foto"),
                        servings = 4.0,
                        totalTime = RecipeTime(text = "gut eine Stunde"),
                        sourceUrl = "https://example.com/suppe",
                        ingredients = IngredientLines.read(listOf("1 kg Kartoffeln", "1 Zwiebel")),
                        steps = listOf(Step(UUID.randomUUID().toString(), text = "Alles kochen und pürieren.")),
                        categories = listOf(Organizer.new("Suppe")),
                        tags = listOf(Organizer.new("Winter")),
                    ),
                )
            data.recipes.rate(id, 4)
            data.recipes.setFavorite(id, true)
            data.recipes.get(id)!!
        }

    /** The AI's soup: parsed ingredients and two steps linked to the ingredients they use. */
    private fun reworked(name: String = "Kartoffelsuppe"): Recipe {
        val potatoes = Ingredient("p", quantity = 1000.0, food = IngredientFood("Kartoffeln"))
        val onion = Ingredient("o", quantity = 1.0, food = IngredientFood("Zwiebel"))
        return Recipe(
            id = "",
            name = name,
            totalTime = RecipeTime(minutes = 65),
            ingredients = listOf(potatoes, onion),
            steps =
                listOf(
                    Step("1", text = "Kartoffeln und Zwiebel kochen.", ingredientIds = listOf("p", "o")),
                    Step("2", text = "Pürieren.  "),
                ),
            categories = listOf(Organizer.new("suppe"), Organizer.new("Hauptgericht")),
            tags = listOf(Organizer.new("vegetarisch")),
        )
    }

    @Test
    fun `undoing puts the recipe back as it was, in one change`() =
        runBlocking {
            val before = keep()
            val reworker = RecipeReworker(data.recipes, data.organizers) { FakeAi { reworked() } }
            val kept = reworker.rework(before.id, translateTo = null) {}

            reworker.undo(kept)

            val back = data.recipes.get(before.id)!!
            assertEquals(before.ingredients, back.ingredients)
            assertEquals(before.steps, back.steps)
            assertEquals(before.tags.map { it.name }, back.tags.map { it.name })
            assertEquals(before.totalTime, back.totalTime)
        }

    @Test
    fun `without an AI, or with an answer that is no recipe, the recipe stays as it was`() =
        runBlocking {
            val before = keep()

            fun failure(ai: FakeAi?) =
                assertThrows(AromaError.AiFailed::class.java) {
                    runBlocking { RecipeReworker(data.recipes, data.organizers) { ai }.rework(before.id, null) {} }
                }
            val off = failure(null)
            val none = failure(FakeAi())

            assertEquals(AromaError.AiFailed.Reason.Off, off.reason)
            assertEquals(AromaError.AiFailed.Reason.Unreadable, none.reason)
            assertEquals(before, data.recipes.get(before.id))
        }
}
