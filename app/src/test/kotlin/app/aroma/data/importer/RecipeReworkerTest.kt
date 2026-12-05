package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

/** The AI goes over a recipe that is there: its content changes in one go, all that is the recipe's own stays, and it can be put back. */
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

    /** The AI's version of the soup: parsed, in two steps, each with the ingredients it uses. */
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
    fun `the recipe takes the AI's content in one change, keeping its photo, link, rating and name`() =
        runBlocking {
            data.organizers.create(OrganizerKind.Tag, "schnell")
            val before = keep()
            val ai = FakeAi { reworked(name = "Potato soup") }
            val steps = mutableListOf<ImportStep>()

            val returned = RecipeReworker(data.recipes, data.organizers) { ai }.rework(before.id, translateTo = null) { steps += it }

            val after = data.recipes.get(before.id)!!
            assertEquals(before, returned)
            assertEquals("not translated, the name stays", "Kartoffelsuppe", after.name)
            assertEquals("Wie bei Oma.", after.description)
            assertEquals(before.photo, after.photo)
            assertEquals(before.sourceUrl, after.sourceUrl)
            assertEquals(4.0, after.rating)
            assertTrue(after.isFavorite)
            assertEquals(RecipeTime(minutes = 65), after.totalTime)
            assertEquals(listOf("Kartoffeln", "Zwiebel"), after.ingredients.mapNotNull { it.food?.name })
            assertEquals(after.ingredients.map { it.id }, after.steps.first().ingredientIds)
            assertEquals("Pürieren.", after.steps.last().text)
            assertEquals(listOf("Suppe", "Hauptgericht"), after.categories.map { it.name })
            assertEquals(listOf("Winter", "vegetarisch"), after.tags.map { it.name })
            assertEquals(listOf(ImportStep.ReadingRecipe, ImportStep.Saving), steps)
            val asked = ai.requests.single()
            assertEquals(before, asked.recipe)
            assertEquals("the organizers there were", listOf("Suppe"), asked.categories)
            assertEquals(listOf("schnell", "Winter"), asked.tags)
        }

    @Test
    fun `translated, the recipe takes the AI's name too, and the step says so`() =
        runBlocking {
            val before = keep()
            val ai = FakeAi { reworked(name = "Potato soup") }
            val steps = mutableListOf<ImportStep>()

            RecipeReworker(data.recipes, data.organizers) { ai }.rework(before.id, translateTo = "en-GB") { steps += it }

            assertEquals("Potato soup", data.recipes.get(before.id)!!.name)
            assertEquals("en-GB", ai.requests.single().language)
            assertEquals(ImportStep.Translating, steps.first())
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
