package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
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

@RunWith(RobolectricTestRunner::class)
class RecipeReworkerTest {
    private val data = LocalData()

    private val soup =
        Recipe(
            id = "",
            name = "Kartoffelsuppe",
            description = "Wie bei Oma.",
            photo = Photo("foto"),
            servings = 4.0,
            totalTime = RecipeTime(text = "gut eine Stunde"),
            sourceUrl = "https://example.com/suppe",
            ingredients = IngredientLines.read(listOf("1 kg Kartoffeln", "1 Zwiebel")),
            steps = listOf(Step("1", text = "Alles kochen und pürieren.")),
            categories = listOf(Organizer.new("Suppe")),
            tags = listOf(Organizer.new("Winter")),
        )

    private val reworked =
        Recipe(
            id = "",
            name = "Kartoffelsuppe",
            totalTime = RecipeTime(minutes = 65),
            ingredients =
                listOf(
                    Ingredient("p", quantity = 1000.0, food = IngredientFood("Kartoffeln")),
                    Ingredient("o", quantity = 1.0, food = IngredientFood("Zwiebel")),
                ),
            steps =
                listOf(
                    Step("1", text = "Kartoffeln und Zwiebel kochen.", ingredientIds = listOf("p", "o")),
                    Step("2", text = "Pürieren.  "),
                ),
            categories = listOf(Organizer.new("suppe"), Organizer.new("Hauptgericht")),
            tags = listOf(Organizer.new("vegetarisch")),
        )

    @After
    fun tearDown() = data.close()

    private suspend fun keep(recipe: Recipe): Recipe {
        val id = data.recipes.add(recipe)
        data.recipes.rate(id, 4)
        data.recipes.setFavorite(id, true)
        return data.recipes.get(id)!!
    }

    private fun reworker(ai: FakeAi?) = RecipeReworker(data.recipes, data.organizers) { ai }

    private suspend fun rework(recipe: Recipe, ai: FakeAi?): Rework = reworker(ai).rework(recipe.id, translateTo = null) {}

    private suspend fun undo(rework: Rework) = reworker(ai = null).undo(rework)

    @Test
    fun `undoing puts the recipe back as it was`() =
        runBlocking {
            val before = keep(soup)

            undo(rework(before, FakeAi { reworked }))

            val back = data.recipes.get(before.id)!!
            assertEquals(before.ingredients, back.ingredients)
            assertEquals(before.steps, back.steps)
            assertEquals(before.tags.map { it.name }, back.tags.map { it.name })
            assertEquals(before.totalTime, back.totalTime)
        }

    @Test
    fun `without an AI, or with an answer that is no recipe, the recipe stays as it was`() =
        runBlocking {
            val before = keep(soup)

            fun failure(ai: FakeAi?) = assertThrows(AromaError.AiFailed::class.java) { runBlocking { rework(before, ai) } }.reason

            assertEquals(AromaError.AiFailed.Reason.Off, failure(null))
            assertEquals(AromaError.AiFailed.Reason.Unreadable, failure(FakeAi()))
            assertEquals(before, data.recipes.get(before.id))
        }

    @Test
    fun `what is changed while the AI works or after it stays, also once the rework is undone`() =
        runBlocking {
            val asked = keep(soup)
            val note = listOf(RecipeNote(text = "Mit Majoran."))
            val ai =
                FakeAi {
                    data.recipes.change(asked.id) { it.copy(photo = Photo("neu"), notes = note, categories = emptyList()) }
                    reworked.copy(notes = listOf(RecipeNote(text = "Schmeckt auch kalt.")))
                }

            val rework = rework(asked, ai)

            val now = data.recipes.get(asked.id)!!
            assertEquals(Photo("neu"), now.photo)
            assertEquals(note, now.notes)
            assertEquals(listOf("Hauptgericht"), now.categories.map { it.name })
            assertEquals(listOf("Kartoffeln", "Zwiebel"), now.ingredients.map { it.food?.name })

            data.recipes.change(asked.id) { it.copy(description = "Wie bei Opa.", tags = it.tags + Organizer.new("Herbst")) }
            undo(rework)
            val back = data.recipes.get(asked.id)!!
            assertEquals(
                asked.copy(photo = Photo("neu"), description = "Wie bei Opa.", notes = note, updatedAt = back.updatedAt),
                back.copy(categories = asked.categories, tags = asked.tags),
            )
            assertEquals(emptyList<Organizer>() to listOf("Winter", "Herbst"), back.categories to back.tags.map { it.name })
        }

    @Test
    fun `lines and steps that come back as they were keep their aisle, time and links`() =
        runBlocking {
            val flour = Ingredient("m", quantity = 500.0, unit = IngredientUnit("g"), food = IngredientFood("Mehl", aisle = "Backen"))
            val rest = Step("1", text = "Teig ruhen lassen.", ingredientIds = listOf("m"), durationSeconds = 3600)
            val asked = keep(Recipe(id = "", name = "Brot", ingredients = listOf(flour), steps = listOf(rest)))
            val answer = asked.copy(ingredients = IngredientLines.read(listOf("500 g Mehl")), steps = listOf(Step("2", text = rest.text)))

            rework(asked, FakeAi { answer })

            val now = data.recipes.get(asked.id)!!
            val line = now.ingredients.single()
            assertEquals(flour.copy(id = line.id), line)
            assertEquals(rest.copy(id = "2", ingredientIds = listOf(line.id)), now.steps.single())
        }
}
