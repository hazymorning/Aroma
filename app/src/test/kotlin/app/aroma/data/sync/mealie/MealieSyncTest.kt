package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.Step
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.SyncFailure
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** Sync with Mealie 2.0 and latest: first connect, conflicts, removals, outages and interrupted runs. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealieSyncTest(private val version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mealie = FakeMealie(version)
    private val phones = mutableListOf<SyncPhone>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    @After
    fun tearDown() {
        phones.forEach { it.close() }
        mealie.close()
        scope.cancel()
        assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
    }

    private fun phone(): SyncPhone =
        SyncPhone("phone${phones.size}", folder.root, scope, SteppingClock()).also {
            it.signIn(mealie.url, mealie.email, mealie.password)
            phones += it
        }

    private fun SyncPhone.names(): List<String> =
        runBlocking {
            data.recipes
                .read(RecipeQuery())
                .map { it.name }
                .sorted()
        }

    private fun SyncPhone.recipeNamed(name: String): Recipe =
        runBlocking {
            data.recipes.get(
                data.recipes
                    .read(RecipeQuery())
                    .single { it.name == name }
                    .id,
            )!!
        }

    private fun SyncPhone.mealieId(localId: String): String =
        runBlocking {
            data.database
                .mealie()
                .recipeLink(localId)!!
                .mealieId
        }

    @Test
    fun `an unparsed line hides the default one and a linked recipe keeps its name`() {
        val line = IngredientDto(quantity = 1.0, disableAmount = true, display = "Salt to taste")
        assertEquals(0.0, line.toIngredient().quantity, 0.0)
        assertEquals("Salt to taste", line.toIngredient().note)
        assertEquals(1.0, line.copy(disableAmount = false).toIngredient().quantity, 0.0)
        val stock = IngredientDto(referencedRecipe = LinkedRecipeDto("Stock")).toIngredient()
        assertEquals("Stock", stock.food?.name)
        assertEquals("Stock", stock.linkedRecipe)
    }

    @Test
    fun `the first connection joins both sides and makes nothing twice`() {
        val soups = mealie.addOrganizer("categories", "Suppen")
        mealie.addRecipe(
            "Linsensuppe",
            "orgURL" to "https://example.com/linsen",
            "description" to "Aus Mealie",
            "recipeCategory" to
                kotlinx.serialization.json.JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive(soups),
                                "name" to JsonPrimitive("Suppen"),
                                "slug" to JsonPrimitive("suppen"),
                            ),
                        ),
                    ),
                ),
        )
        mealie.addRecipe("Brot")
        mealie.addLabel("Kühlregal")
        mealie.addList("Wocheneinkauf", "Milch")
        val phone = phone()
        runBlocking {
            phone.data.recipes.add(
                Recipe(
                    id = "",
                    name = "Rote Linsensuppe",
                    sourceUrl = "https://www.example.com/linsen/",
                    categories = listOf(Organizer.new("suppen")),
                ),
            )
            phone.data.recipes.add(Recipe(id = "", name = "Kuchen"))
            val list = phone.data.shopping.createList("Wocheneinkauf")
            phone.data.shopping.add(list, listOf("Brot"))
        }

        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(listOf("Brot", "Kuchen", "Rote Linsensuppe"), mealie.recipeNames.sorted())
        assertEquals(listOf("Brot", "Kuchen", "Rote Linsensuppe"), phone.names())
        assertEquals(
            "one source, one recipe: the phone's of the newer name",
            "Aus Mealie",
            phone.recipeNamed("Rote Linsensuppe").description,
        )
        assertEquals(listOf("Suppen"), mealie.organizerNames("categories"))
        assertEquals(
            listOf("Suppen"),
            runBlocking {
                phone.data.organizers
                    .organizers()
                    .first()
                    .categories
                    .map { it.name }
            },
        )
        assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
        val items = mealie.items(mealie.listNamed("Wocheneinkauf")!!).map { it["note"].toString().trim('"') }.sorted()
        assertEquals(listOf("Brot", "Milch"), items)
        assertEquals(1, mealie.labelNames.count { it == "Kühlregal" })
        assertTrue("the phone's aisles go to Mealie as labels", mealie.labelNames.containsAll(app.aroma.testing.LocalData.AISLES))
    }

    @Test
    fun `changes on both sides come over, and a conflict keeps the other version beside`() {
        val phone = phone()
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Linsensuppe", steps = listOf(Step("a", text = "Kochen.")))) }
        phone.run()
        val mealieId = phone.mealieId(id)

        mealie.change(mealieId, "description" to "Aus Mealie")
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(notes = listOf(RecipeNote("", "Vom Handy"))),
            )
        }
        phone.run(full = false)
        assertEquals(
            "Aus Mealie",
            runBlocking {
                phone.data.recipes
                    .get(id)!!
                    .description
            },
        )
        assertEquals(listOf("Vom Handy"), mealie.recipe(mealieId)!!["notes"].objects().map { it.text("text") })

        // Conflicting step edits, Mealie's newer: Mealie's win, and the phone's are kept alongside.
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(steps = listOf(Step("b", text = "In Wasser kochen."))),
            )
        }
        mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
        mealie.change(
            mealieId,
            "recipeInstructions" to
                MealieJson.parseToJsonElement("""[{"title": "", "text": "In Brühe kochen.", "ingredientReferences": []}]"""),
        )
        phone.run(full = false)
        assertEquals(
            listOf("In Brühe kochen."),
            runBlocking {
                phone.data.recipes
                    .get(id)!!
                    .steps
                    .map { it.text }
            },
        )
        val beside = phone.names().single { it.startsWith("Linsensuppe (other version") }
        assertEquals(listOf("In Wasser kochen."), phone.recipeNamed(beside).steps.map { it.text })
        phone.run(full = false)
        assertTrue("the version kept beside goes to Mealie too", beside in mealie.recipeNames)
    }

    @Test
    fun `a recipe gone from Mealie goes from the phone only after a whole listing`() {
        val phone = phone()
        val kept = mealie.addRecipe("Brot")
        val gone = mealie.addRecipe("Kuchen")
        phone.run()

        mealie.removeRecipe(gone)
        phone.run(full = false)
        assertEquals("a run that lists only what changed takes nothing for removed", listOf("Brot", "Kuchen"), phone.names())
        phone.run(full = true)
        assertEquals(listOf("Brot"), phone.names())

        // Phone deletions reach Mealie, but a recipe changed in Mealie since comes back.
        val local =
            runBlocking {
                phone.data.recipes
                    .read(RecipeQuery())
                    .single()
                    .id
            }
        runBlocking { phone.data.recipes.delete(local) }
        mealie.change(kept, "description" to "Frisch gebacken")
        phone.run(full = false)
        assertEquals(listOf("Brot"), mealie.recipeNames)
        assertEquals("Frisch gebacken", phone.recipeNamed("Brot").description)
        runBlocking { phone.data.recipes.delete(phone.recipeNamed("Brot").id) }
        phone.run(full = false)
        assertTrue(mealie.recipeNames.isEmpty())
    }

    @Test
    fun `a run without Mealie in reach changes nothing, and the next sends what waited`() {
        val phone = phone()
        phone.run()
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot")) }
        mealie.refusing = true

        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        assertEquals(
            SyncFailure.Unreachable,
            runBlocking {
                phone.sync.status
                    .first()
                    .failure
            },
        )
        assertEquals(listOf("Brot"), phone.names())

        mealie.refusing = false
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(listOf("Brot"), mealie.recipeNames)
        assertNull(
            runBlocking {
                phone.sync.status
                    .first()
                    .failure
            },
        )
    }

    @Test
    fun `a run stopped in the middle loses nothing, and the next makes nothing twice`() {
        val phone = phone()
        runBlocking {
            phone.data.recipes.add(Recipe(id = "", name = "Brot"))
            phone.data.recipes.add(Recipe(id = "", name = "Kuchen"))
        }
        val held = mealie.hold("/api/recipes", method = "POST")
        runBlocking {
            val run = scope.async { phone.sync.run(full = true) }
            while (held.waiting == 0) Thread.sleep(WAIT_MILLIS)
            run.cancelAndJoin()
        }
        held.release()
        // Let Mealie finish the recipe it was creating when the run stopped.
        Thread.sleep(SETTLE_MILLIS)

        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(listOf("Brot", "Kuchen"), mealie.recipeNames.sorted())
        assertEquals(listOf("Brot", "Kuchen"), phone.names())
    }

    @Test
    fun `disconnecting keeps or removes what is Mealie's, and revokes the token`() {
        val phone = phone()
        mealie.addRecipe("Brot")
        phone.run()
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Nur hier")) }

        runBlocking { phone.sync.disconnect(AfterDisconnect.RemoveData) }

        assertEquals(listOf("Nur hier"), phone.names())
        assertEquals(listOf("Brot"), mealie.recipeNames)
        assertTrue(mealie.requests.any { it.method == "DELETE" && it.path.startsWith("/api/users/api-tokens/") })
        assertNull(phone.connection.session.value)
        assertTrue(
            runBlocking {
                phone.data.database
                    .mealie()
                    .recipeLinks()
            }.isEmpty(),
        )
        assertFalse(runBlocking { phone.sync.status.first() }.running)
    }

    private companion object {
        const val WAIT_MILLIS = 10L
        const val SETTLE_MILLIS = 200L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
