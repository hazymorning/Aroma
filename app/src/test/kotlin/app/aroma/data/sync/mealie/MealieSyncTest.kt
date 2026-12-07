package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.PhotoSize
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
import org.junit.Assert.assertNotNull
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
            it.signIn(mealie.url.removePrefix("http://"), mealie.email, mealie.password)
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
            phone.data.shopping.add(list, "Brot")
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
    fun `a tag Mealie renames to a name only the phone has takes that one in, and cookbooks and search follow`() {
        val quick = mealie.addOrganizer("tags", "Schnell")
        val phone = phone()
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Eintopf", tags = listOf(Organizer.new("Schnell")))) }
        phone.run()
        val book =
            runBlocking {
                val fast = checkNotNull(phone.data.organizers.create(OrganizerKind.Tag, "Fix"))
                phone.data.recipes.add(Recipe(id = "", name = "Chili", tags = listOf(fast)))
                phone.data.cookbooks.create("Fix gemacht", "", FilingChoice(tagIds = listOf(fast.id)))
            }

        mealie.renameOrganizer("tags", quick, "Fix")
        assertEquals(MealieSync.Outcome.Done, phone.run())

        fun names(query: RecipeQuery) =
            runBlocking {
                phone.data.recipes
                    .read(query)
                    .map { it.name }
                    .sorted()
            }
        assertEquals(
            listOf("Fix"),
            runBlocking {
                phone.data.organizers
                    .organizers()
                    .first()
                    .tags
                    .map { it.name }
            },
        )
        assertEquals(listOf("Chili", "Eintopf"), names(RecipeQuery(search = "Fix")))
        assertEquals(listOf("Chili", "Eintopf"), names(RecipeQuery(cookbook = book)))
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
    fun `ratings, favorites and the times cooked go both ways`() {
        val phone = phone()
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot")) }
        runBlocking {
            phone.data.recipes.rate(id, 4)
            phone.data.recipes.cooked(id, Instant.parse("2026-11-20T18:00:00Z"))
        }
        phone.run()
        val mealieId = phone.mealieId(id)
        assertEquals(4.0 to false, mealie.ratingOf(mealieId))
        assertEquals(1, mealie.timeline.count { it.text("recipeId") == mealieId })
        assertNotNull(mealie.lastMadeOf(mealieId))

        mealie.rate(mealieId, 5.0, favorite = true)
        mealie.made(mealieId, "2026-11-22T19:00:00Z")
        phone.run()
        val recipe = runBlocking { phone.data.recipes.get(id)!! }
        assertEquals(5.0, recipe.rating!!, 0.0)
        assertTrue(recipe.isFavorite)
        assertEquals(Instant.parse("2026-11-22T19:00:00Z"), recipe.lastCooked)
        assertEquals(
            2,
            runBlocking {
                phone.data.database
                    .recipes()
                    .cooked(id)
            }.size,
        )
    }

    @Test
    fun `a photo goes both ways, and one taken away on the phone goes where Mealie can`() {
        val phone = phone()
        val id =
            runBlocking {
                phone.data.recipes.add(
                    Recipe(id = "", name = "Brot", photo = phone.data.photos.save(LiveMealie.jpeg(PHOTO_COLOR))),
                )
            }
        phone.run()
        val mealieId = phone.mealieId(id)
        assertNotNull(mealie.photo(mealieId))

        val other = phone()
        other.run()
        val there =
            runBlocking {
                other.data.recipes.get(
                    other.data.database
                        .mealie()
                        .recipeLinks()
                        .single()
                        .localId,
                )!!
            }
        assertNotNull(
            "a photo of Mealie's comes when it is first shown",
            runBlocking { other.data.photos.load(there.photo!!, PhotoSize.Full) },
        )

        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(photo = null),
            )
        }
        phone.run(full = false)
        if (version == FakeMealie.Version.V2) {
            assertNotNull("Mealie 2.0 cannot take a photo away, and keeps its own", mealie.photo(mealieId))
            phone.run(full = false)
            assertNull(
                "the phone keeps none all the same",
                runBlocking {
                    phone.data.recipes
                        .get(id)!!
                        .photo
                },
            )
        } else {
            assertNull(mealie.photo(mealieId))
        }
    }

    @Test
    fun `a rename gets its slug, and a name Mealie has already gets a number`() {
        val phone = phone()
        mealie.addRecipe("Kuchen")
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Torte")) }
        phone.run()
        val mealieId = phone.mealieId(id)

        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(name = "Obsttorte"),
            )
        }
        phone.run(full = false)
        assertEquals("obsttorte", mealie.recipe(mealieId)!!.text("slug"))
        // Still editable afterwards, since Mealie 2.0 finds its slug again.
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(description = "Mit Sahne"),
            )
        }
        phone.run(full = false)
        assertEquals("Mit Sahne", mealie.recipe(mealieId)!!.text("description"))

        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(name = "Kuchen"),
            )
        }
        phone.run(full = false)
        assertEquals("Kuchen (1)", mealie.recipe(mealieId)!!.text("name"))
        assertEquals(
            "the phone takes the name Mealie gave",
            "Kuchen (1)",
            runBlocking {
                phone.data.recipes
                    .get(id)!!
                    .name
            },
        )
    }

    @Test
    fun `the shopping list's changes go in order, and the phone takes Mealie's list`() {
        val phone = phone()
        val list =
            runBlocking {
                val list = phone.data.shopping.createList("Wocheneinkauf")
                phone.data.shopping.add(list, "Milch")
                list
            }
        phone.run()
        val mealieList =
            runBlocking {
                phone.data.database
                    .mealie()
                    .link(MealieKind.List, list)!!
                    .mealieId
            }

        runBlocking {
            // Mealie merges duplicate items into one.
            phone.data.shopping.add(list, "Butter")
            phone.data.shopping.add(list, "Butter")
            val milk =
                phone.data.shopping
                    .list(list)
                    .first()!!
                    .items
                    .single { it.note == "Milch" }
            phone.data.shopping.delete(list, milk.id)
        }
        mealie.checkItem(mealieList, "Milch")
        phone.run(full = false)

        assertEquals(listOf("Butter"), mealie.items(mealieList).map { it.text("note") })
        assertEquals(
            listOf("Butter"),
            runBlocking {
                phone.data.shopping
                    .list(list)
                    .first()!!
                    .items
                    .map { it.note }
            },
        )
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
        const val PHOTO_COLOR = 0xFFC8A165.toInt()
        const val WAIT_MILLIS = 10L
        const val SETTLE_MILLIS = 200L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
