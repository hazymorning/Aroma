package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.slug
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.testing.jpeg
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class LiveSyncTest : LiveMealie() {
    @Test
    fun `Mealie has closed the connection by the time the password is typed, and the phone signs in all the same`() =
        runBlocking<Unit> { assertNotNull(phone(typing = 6.seconds).api.currentUser()) }

    @Test
    fun `a recipe made on the phone goes to Mealie whole, and comes to another phone`() =
        runBlocking<Unit> {
            val phone = phone()
            val name = unique("Live Zwiebelkuchen")
            val category = unique("Live Kategorie")
            val tag = unique("Live Tag")
            val ingredients = IngredientLines.read(listOf("# Teig", "250 g Mehl", "½ Würfel Hefe", "# Belag", "1 kg Zwiebeln", "Salz"))
            val dough = Step("s1", title = "Teig", text = "Mehl und Hefe verkneten.", ingredientIds = ingredients.take(2).map { it.id })
            val id =
                phone.recipes.add(
                    Recipe(
                        id = "",
                        name = name,
                        description = "Wie bei Oma.",
                        photo = phone.data.photos.save(jpeg()),
                        prepTime = RecipeTime(minutes = 20),
                        totalTime = RecipeTime(text = "über Nacht"),
                        servings = 4.0,
                        categories = listOf(Organizer.new(category)),
                        tags = listOf(Organizer.new(tag)),
                        sourceUrl = "https://example.com/zwiebelkuchen",
                        ingredients = ingredients,
                        steps = listOf(dough, Step("s2", text = "Die Zwiebeln dünsten.")),
                        notes = listOf(RecipeNote("Tipp", "Lauwarm am besten.")),
                    ),
                )
            phone.recipes.rate(id, 4)
            phone.recipes.setFavorite(id, true)
            phone.recipes.cooked(id)

            assertEquals(MealieSync.Outcome.Done, phone.run())

            val mealieId = phone.mealieId(id)
            removeRecipe(mealieId)
            removeOrganizer("categories", category)
            removeOrganizer("tags", tag)
            val api = phone.api
            val server = api.recipeJson(mealieId)
            assertEquals(name, server.text("name"))
            assertEquals("Wie bei Oma.", server.text("description"))
            assertEquals("https://example.com/zwiebelkuchen", server.text("orgURL"))
            assertNotNull(server.text("image"))
            assertEquals(listOf(category), server["recipeCategory"].objects().map { it.text("name") })
            assertEquals(listOf(tag), server["tags"].objects().map { it.text("name") })
            val lines = server["recipeIngredient"].objects()
            assertEquals(listOf("250 g Mehl", "½ Würfel Hefe", "1 kg Zwiebeln", "Salz"), lines.map { it.text("note") })
            assertEquals(listOf("Teig", null, "Belag", null), lines.map { it.text("title") })
            val steps = server["recipeInstructions"].objects()
            assertEquals(listOf("Mehl und Hefe verkneten.", "Die Zwiebeln dünsten."), steps.map { it.text("text") })
            val rating = api.ratings().ratings.single { it.recipeId == mealieId }
            assertEquals(4.0, rating.rating!!, 0.0)
            assertTrue(rating.isFavorite)
            assertTrue(api.timelineEvents(1, 50, """recipeId = "$mealieId" AND eventType IN ["comment"]""").items.isNotEmpty())

            val other = phone()
            assertEquals(MealieSync.Outcome.Done, other.run())
            val came = other.recipes.get(other.links.recipeLinkOf(mealieId)!!.localId)!!
            assertEquals(emptyList<RecipePart>(), differing(phone.recipes.get(id)!!, came, StoredFields.of(server)) { it.name })
            assertEquals(4.0, came.rating!!, 0.0)
            assertTrue(came.isFavorite)
            assertNotNull(came.lastCooked)
            assertNotNull(other.data.photos.load(came.photo!!, PhotoSize.Full))
        }

    @Test
    fun `changes on both sides meet, and a conflict keeps the other version beside`() =
        runBlocking<Unit> {
            val phone = phone()
            val api = phone.api
            val name = unique("Live Linsensuppe")
            val id = phone.recipes.add(Recipe(id = "", name = name, steps = listOf(Step("a", text = "Linsen kochen."))))
            phone.run()
            val mealieId = phone.mealieId(id)
            removeRecipe(mealieId)

            api.patchRecipe(mealieId, JsonObject(mapOf("description" to JsonPrimitive("Aus Mealie"))))
            phone.change(id) { it.copy(notes = listOf(RecipeNote("", "Vom Handy"))) }
            phone.run(full = false)
            assertEquals("Aus Mealie", phone.recipe(name).description)
            assertEquals(listOf("Vom Handy"), phone.recipe(name).notes.map { it.text })
            assertEquals(listOf("Vom Handy"), api.recipeJson(mealieId)["notes"].objects().map { it.text("text") })

            val steps = """[{"title": "", "text": "Linsen in Brühe kochen.", "ingredientReferences": []}]"""
            api.patchRecipe(mealieId, JsonObject(mapOf("recipeInstructions" to MealieJson.parseToJsonElement(steps))))
            phone.change(id) { it.copy(steps = listOf(Step("b", text = "Linsen in Wasser kochen."))) }
            phone.run(full = false)
            val stepsInMealie = api.recipeJson(mealieId)["recipeInstructions"].objects()
            assertEquals(listOf("Linsen in Wasser kochen."), stepsInMealie.map { it.text("text") })
            val beside = phone.recipe(phone.names().single { it.startsWith("$name (other version") })
            assertEquals(listOf("Linsen in Brühe kochen."), beside.steps.map { it.text })
            phone.run(full = false)
            removeRecipe(phone.mealieId(beside.id))
        }

    @Test
    fun `a recipe removed on one side goes from the other`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = unique("Live Brot")))
            phone.recipes.setFavorite(id, true)
            phone.recipes.rate(id, 4)
            phone.recipes.cooked(id)
            phone.run()
            val mealieId = phone.mealieId(id)
            removeRecipe(mealieId)
            val other = phone()
            other.run()
            val there = other.links.recipeLinkOf(mealieId)!!.localId

            phone.recipes.delete(id)
            phone.run(full = false)
            assertNull(orMissing { phone.api.recipeJson(mealieId) })

            other.run(full = true)
            assertNull(other.recipes.get(there))
        }

    @Test
    fun `a phone with recipes joins a Mealie with the same ones, without making any twice`() =
        runBlocking<Unit> {
            val first = phone()
            val name = unique("Live Pfannkuchen")
            val mealieId = first.api.recipeJson(first.api.createRecipe(NameDto(name))).id
            removeRecipe(mealieId)
            val other = phone()
            val same = other.recipes.add(Recipe(id = "", name = name, description = "Vom Handy"))
            val own = other.recipes.add(Recipe(id = "", name = unique("Live Nur auf dem Handy")))

            other.run()

            removeRecipe(other.mealieId(own))
            assertEquals(mealieId, other.mealieId(same))
            assertEquals(1, other.names().count { it == name })
            assertEquals("Vom Handy", other.api.recipeJson(mealieId).text("description"))
            assertNull(orMissing { other.api.recipeJson("${slug(name)}-1") })
        }
}
