package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.Clock

/** The sync against a real Mealie: what one phone makes, changes and removes reaches Mealie and another phone, and the other way. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val phones = mutableListOf<SyncPhone>()
    private val made = mutableListOf<suspend (MealieApi) -> Unit>()

    @Before
    fun setUp() = LiveMealie.assumeConfigured()

    @After
    fun tearDown() {
        val api = phones.firstOrNull()?.api
        if (api != null) runBlocking { made.reversed().forEach { remove -> runCatching { remove(api) } } }
        phones.forEach { it.close() }
        scope.cancel()
    }

    private fun phone(): SyncPhone =
        SyncPhone("phone${phones.size}", folder.root, scope, Clock.systemUTC()).also {
            it.signIn(LiveMealie.host, LiveMealie.user, LiveMealie.password)
            phones += it
        }

    /** Removes the recipe of Mealie's [mealieId] when the test is done. */
    private fun removeRecipe(mealieId: String) {
        made += { api -> api.deleteRecipe(mealieId) }
    }

    private fun mealieIdOf(phone: SyncPhone, localId: String): String =
        runBlocking {
            phone.data.database
                .mealie()
                .recipeLink(localId)!!
                .mealieId
        }

    @Test
    fun `a recipe made on the phone goes to Mealie whole, and comes to another phone`() {
        val phone = phone()
        val name = LiveMealie.unique("Live Zwiebelkuchen")
        val category = LiveMealie.unique("Live Kategorie")
        val tag = LiveMealie.unique("Live Tag")
        val id =
            runBlocking {
                val photo = phone.data.photos.save(LiveMealie.jpeg(PHOTO_COLOR))
                val ingredients = IngredientLines.read(listOf("# Teig", "250 g Mehl", "½ Würfel Hefe", "# Belag", "1 kg Zwiebeln", "Salz"))
                phone.data.recipes.add(
                    Recipe(
                        id = "",
                        name = name,
                        description = "Wie bei Oma.",
                        photo = photo,
                        prepTime = RecipeTime(minutes = 20),
                        totalTime = RecipeTime(text = "über Nacht"),
                        servings = 4.0,
                        categories = listOf(Organizer.new(category)),
                        tags = listOf(Organizer.new(tag)),
                        sourceUrl = "https://example.com/zwiebelkuchen",
                        ingredients = ingredients,
                        steps =
                            listOf(
                                Step(
                                    "s1",
                                    title = "Teig",
                                    text = "Mehl und Hefe verkneten.",
                                    ingredientIds = ingredients.take(2).map { it.id },
                                ),
                                Step("s2", text = "Die Zwiebeln dünsten."),
                            ),
                        notes = listOf(RecipeNote("Tipp", "Lauwarm am besten.")),
                    ),
                )
            }
        runBlocking {
            phone.data.recipes.rate(id, 4)
            phone.data.recipes.setFavorite(id, true)
            phone.data.recipes.cooked(id)
        }

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val mealieId = mealieIdOf(phone, id)
        removeRecipe(mealieId)
        made +=
            { api ->
                api
                    .organizers(
                        "categories",
                    ).items
                    .filter { it.text("name") == category }
                    .forEach { api.deleteOrganizer("categories", it.text("id")!!) }
            }
        made +=
            { api ->
                api
                    .organizers("tags")
                    .items
                    .filter { it.text("name") == tag }
                    .forEach { api.deleteOrganizer("tags", it.text("id")!!) }
            }
        val server = runBlocking { phone.api.recipeJson(mealieId) }
        assertEquals(name, server.text("name"))
        assertEquals("Wie bei Oma.", server.text("description"))
        assertEquals("https://example.com/zwiebelkuchen", server.text("orgURL"))
        assertNotNull(server.text("image"))
        assertEquals(listOf(category), server["recipeCategory"].objects().map { it.text("name") })
        assertEquals(listOf(tag), server["tags"].objects().map { it.text("name") })
        assertEquals(
            listOf("250 g Mehl", "½ Würfel Hefe", "1 kg Zwiebeln", "Salz"),
            server["recipeIngredient"].objects().map { it.text("note") },
        )
        assertEquals(listOf("Teig", null, "Belag", null), server["recipeIngredient"].objects().map { it.text("title") })
        assertEquals(
            listOf("Mehl und Hefe verkneten.", "Die Zwiebeln dünsten."),
            server["recipeInstructions"].objects().map { it.text("text") },
        )
        val rating = runBlocking { phone.api.ratings() }.ratings.single { it.recipeId == mealieId }
        assertEquals(4.0, rating.rating!!, 0.0)
        assertTrue(rating.isFavorite)
        val events = runBlocking { phone.api.timelineEvents(1, PAGE, """recipeId = "$mealieId"""") }.items
        assertTrue(events.any { it.eventType == "comment" })

        val other = phone()
        assertEquals(MealieSync.Outcome.Done, other.run())
        val came =
            runBlocking {
                other.data.recipes.get(
                    other.data.database
                        .mealie()
                        .recipeLinks()
                        .single { it.mealieId == mealieId }
                        .localId,
                )!!
            }
        val sent = runBlocking { phone.data.recipes.get(id)!! }
        val keeps = ServerKeeps.of(server)
        val key = { organizer: Organizer -> organizer.name }
        for (part in RecipePart.entries) assertEquals(part.name, sent.said(part, keeps, key), came.said(part, keeps, key))
        assertEquals(4.0, came.rating!!, 0.0)
        assertTrue(came.isFavorite)
        assertNotNull(came.lastCooked)
        assertNotNull(runBlocking { other.data.photos.load(came.photo!!, PhotoSize.Full) })
    }

    @Test
    fun `changes on both sides meet, and a conflict keeps the other version beside`() {
        val phone = phone()
        val name = LiveMealie.unique("Live Linsensuppe")
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = name, steps = listOf(Step("a", text = "Linsen kochen.")))) }
        phone.run()
        val mealieId = mealieIdOf(phone, id)
        removeRecipe(mealieId)

        // Mealie changes the description, the phone the notes: both stay.
        runBlocking { phone.api.patchRecipe(mealieId, JsonObject(mapOf("description" to JsonPrimitive("Aus Mealie")))) }
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(notes = listOf(RecipeNote("", "Vom Handy"))),
            )
        }
        phone.run(full = false)
        val merged = runBlocking { phone.data.recipes.get(id)!! }
        assertEquals("Aus Mealie", merged.description)
        assertEquals(listOf("Vom Handy"), merged.notes.map { it.text })
        assertEquals(listOf("Vom Handy"), runBlocking { phone.api.recipeJson(mealieId) }["notes"].objects().map { it.text("text") })

        // Both change the steps otherwise: the phone's, newer, stays, and Mealie's is kept beside it.
        runBlocking {
            val steps = """[{"title": "", "text": "Linsen in Brühe kochen.", "ingredientReferences": []}]"""
            phone.api.patchRecipe(mealieId, JsonObject(mapOf("recipeInstructions" to MealieJson.parseToJsonElement(steps))))
        }
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(steps = listOf(Step("b", text = "Linsen in Wasser kochen."))),
            )
        }
        phone.run(full = false)
        assertEquals(
            listOf("Linsen in Wasser kochen."),
            runBlocking {
                phone.api.recipeJson(mealieId)
            }["recipeInstructions"].objects().map { it.text("text") },
        )
        val beside =
            runBlocking {
                phone.data.recipes.read(
                    app.aroma.core.model
                        .RecipeQuery(),
                )
            }.single { it.name.startsWith("$name (other version") }
        assertEquals(
            listOf("Linsen in Brühe kochen."),
            runBlocking {
                phone.data.recipes
                    .get(beside.id)!!
                    .steps
                    .map { it.text }
            },
        )
        phone.run(full = false)
        val besideOnMealie =
            runBlocking {
                phone.data.database
                    .mealie()
                    .recipeLink(beside.id)
            }
        assertNotNull("the version kept beside goes to Mealie too", besideOnMealie)
        removeRecipe(besideOnMealie!!.mealieId)
    }

    @Test
    fun `a recipe removed on one side goes from the other`() {
        val phone = phone()
        val name = LiveMealie.unique("Live Brot")
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = name)) }
        phone.run()
        val mealieId = mealieIdOf(phone, id)
        val other = phone()
        other.run()
        val there =
            runBlocking {
                other.data.database
                    .mealie()
                    .recipeLinks()
                    .single { it.mealieId == mealieId }
                    .localId
            }

        runBlocking { phone.data.recipes.delete(id) }
        phone.run(full = false)
        assertNull(runBlocking { orMissing { phone.api.recipeJson(mealieId) } })

        other.run(full = true)
        assertNull(runBlocking { other.data.recipes.get(there) })
    }

    @Test
    fun `a phone with recipes joins a Mealie with the same ones, without making any twice`() {
        val first = phone()
        val name = LiveMealie.unique("Live Pfannkuchen")
        val slug = runBlocking { first.api.createRecipe(CreateRecipeDto(name)) }
        val mealieId = runBlocking { first.api.recipeJson(slug).text("id")!! }
        removeRecipe(mealieId)
        val own = LiveMealie.unique("Live Nur auf dem Handy")
        val other = phone()
        runBlocking {
            other.data.recipes.add(Recipe(id = "", name = name, description = "Vom Handy"))
            other.data.recipes.add(Recipe(id = "", name = own))
        }

        other.run()

        val links =
            runBlocking {
                other.data.database
                    .mealie()
                    .recipeLinks()
            }
        assertTrue(links.any { it.mealieId == mealieId })
        val names =
            runBlocking {
                other.data.recipes.read(
                    app.aroma.core.model
                        .RecipeQuery(),
                )
            }.map { it.name }
        assertEquals(1, names.count { it == name })
        val ownOnMealie =
            links.single {
                runBlocking {
                    other.data.recipes
                        .get(it.localId)
                        ?.name
                } == own
            }
        removeRecipe(ownOnMealie.mealieId)
        assertEquals("Vom Handy", runBlocking { other.api.recipeJson(mealieId) }.text("description"))
        assertNull("nothing was made twice", runBlocking { orMissing { other.api.recipeJson("${mealieSlug(name)}-1") } })
    }

    private companion object {
        const val PHOTO_COLOR = 0xFFC8A165.toInt()
        const val PAGE = 50
    }
}
