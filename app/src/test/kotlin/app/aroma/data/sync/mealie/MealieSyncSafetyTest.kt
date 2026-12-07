package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.MealType
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.Step
import app.aroma.data.sync.AfterDisconnect
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate

/** Interrupted runs, conflicts and reconnects lose and duplicate nothing, and idle runs write nothing. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealieSyncSafetyTest(private val version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mealie = FakeMealie(version)
    private lateinit var phone: SyncPhone

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        phone = SyncPhone("phone", folder.root, scope, SteppingClock())
        phone.signIn(mealie.url, mealie.email, mealie.password)
    }

    @After
    fun tearDown() {
        phone.close()
        mealie.close()
        scope.cancel()
        assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
    }

    private fun names(): List<String> =
        runBlocking {
            phone.data.recipes
                .read(RecipeQuery())
                .map { it.name }
                .sorted()
        }

    private fun mealieId(localId: String): String =
        runBlocking {
            phone.data.database
                .mealie()
                .recipeLink(localId)!!
                .mealieId
        }

    private fun mealieList(localId: String): String =
        runBlocking {
            phone.data.database
                .mealie()
                .link(MealieKind.List, localId)!!
                .mealieId
        }

    private fun items(list: String): List<String> =
        runBlocking {
            phone.data.shopping
                .list(list)
                .first()!!
                .items
                .map { it.note }
                .sorted()
        }

    private fun until(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MILLIS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "Waited in vain" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(PHOTO_SIDE, PHOTO_SIDE, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    @Test
    fun `a new item a run could not send is made by the next one, not lost`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        phone.run()
        runBlocking { phone.data.shopping.add(list, "Eier") }
        mealie.fail(ITEMS, SERVICE_UNAVAILABLE)

        assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
        mealie.recover(ITEMS)
        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(listOf("Eier"), items(list))
        assertEquals(listOf("Eier"), mealie.items(mealieList(list)).map { it.text("note") })
    }

    @Test
    fun `the version that loses a conflict is kept, also where the run is cut short on the way`() {
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot", steps = listOf(Step("a", text = "Kneten.")))) }
        phone.run()
        val mealieId = mealieId(id)
        mealie.setPhoto(mealieId, jpeg())
        phone.run()
        mealie.change(
            mealieId,
            "recipeInstructions" to
                MealieJson.parseToJsonElement("""[{"title": "", "text": "In Mealie gebacken.", "ingredientReferences": []}]"""),
        )
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(steps = listOf(Step("b", text = "Auf dem Handy gebacken."))),
            )
        }
        val photo = "/api/media/recipes/$mealieId/images/original.webp"
        mealie.fail(photo, SERVICE_UNAVAILABLE)

        assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
        mealie.recover(photo)
        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        val beside = names().single { it.startsWith("Brot (other version") }
        val kept =
            runBlocking {
                phone.data.recipes.get(
                    phone.data.recipes
                        .read(RecipeQuery())
                        .single { it.name == beside }
                        .id,
                )!!
            }
        assertEquals(listOf("In Mealie gebacken."), kept.steps.map { it.text })
        assertEquals(listOf("Auf dem Handy gebacken."), mealie.recipe(mealieId)!!["recipeInstructions"].objects().map { it.text("text") })
    }

    @Test
    fun `recipes of one name from different sources stay two at the first connection`() {
        mealie.addRecipe("Pizza", "orgURL" to "https://example.com/pizza")
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Pizza", sourceUrl = "https://example.org/pizza")) }

        phone.run()

        assertEquals(listOf("Pizza", "Pizza (1)"), names())
        assertEquals(2, mealie.recipeNames.size)
    }

    @Test
    fun `removing Mealie's data from the phone keeps what the phone changed and did not send`() {
        mealie.addRecipe("Brot")
        mealie.addRecipe("Kuchen")
        phone.run()
        val cake =
            runBlocking {
                phone.data.recipes
                    .read(RecipeQuery())
                    .single { it.name == "Kuchen" }
                    .id
            }
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(cake)!!
                    .copy(description = "Noch nicht in Mealie"),
            )
        }

        runBlocking { phone.sync.disconnect(AfterDisconnect.RemoveData) }

        assertEquals(listOf("Kuchen"), names())
    }

    @Test
    fun `a recipe the phone removed and Mealie changed comes back with when it was cooked and planned`() {
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot")) }
        val day = LocalDate.now(phone.data.clock).plusDays(1).toString()
        runBlocking {
            phone.data.recipes.cooked(id, Instant.parse("2026-11-20T18:00:00Z"))
            phone.data.mealPlans.add(LocalDate.parse(day), MealType.Dinner, id)
        }
        phone.run()
        val mealieId = mealieId(id)

        runBlocking { phone.data.recipes.delete(id) }
        mealie.change(mealieId, "description" to "In Mealie geändert")
        phone.run()
        phone.run()

        assertEquals(1, mealie.timeline.count { it.text("recipeId") == mealieId })
        assertEquals(1, mealie.planned.count { it.text("recipeId") == mealieId })
        val back =
            runBlocking {
                phone.data.recipes
                    .read(RecipeQuery())
                    .single()
                    .id
            }
        assertEquals(
            1,
            runBlocking {
                phone.data.database
                    .recipes()
                    .cooked(back)
            }.size,
        )
    }

    @Test
    fun `a run that finds nothing new writes nothing, so no run follows it`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        runBlocking {
            phone.data.shopping.add(list, "Milch")
            phone.data.shopping.add(list, "Brot")
        }
        phone.run()
        val before =
            runBlocking {
                phone.data.database
                    .shopping()
                    .items(list)
            }

        phone.run(full = false)

        assertEquals(
            before,
            runBlocking {
                phone.data.database
                    .shopping()
                    .items(list)
            },
        )
    }

    @Test
    fun `connecting anew joins what was cooked, the list's items and the photos, and makes none twice`() {
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot", photo = phone.data.photos.save(jpeg()))) }
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        runBlocking {
            phone.data.recipes.cooked(id, Instant.parse("2026-11-20T18:00:00Z"))
            phone.data.shopping.add(list, "Milch")
            phone.data.shopping.add(list, "Brot")
            phone.data.shopping.setChecked(
                list,
                phone.data.database
                    .shopping()
                    .items(list)
                    .filter { it.note == "Brot" }
                    .map { it.id },
                true,
            )
        }
        phone.run()
        val mealieId = mealieId(id)
        val uploads = mealie.requests.count { it.method == "PUT" && it.path.endsWith("/image") }

        runBlocking { phone.sync.disconnect(AfterDisconnect.KeepData) }
        phone.signIn(mealie.url, mealie.email, mealie.password)
        phone.run()
        phone.run()

        assertEquals(1, mealie.timeline.count { it.text("recipeId") == mealieId })
        assertEquals(
            1,
            runBlocking {
                phone.data.database
                    .recipes()
                    .cooked(id)
            }.size,
        )
        assertEquals(listOf("Brot", "Milch"), mealie.items(mealieList(list)).mapNotNull { it.text("note") }.sorted())
        assertEquals(listOf("Brot", "Milch"), items(list))
        assertEquals("no photo goes to Mealie again", uploads, mealie.requests.count { it.method == "PUT" && it.path.endsWith("/image") })
    }

    @Test
    fun `an organizer whose name comes to a slug Mealie has is that one`() {
        mealie.addOrganizer("tags", "One-Pot")
        mealie.addRecipe("Eintopf")
        phone.run()
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Chili", tags = listOf(Organizer.new("One Pot")))) }

        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(listOf("One-Pot"), mealie.organizerNames("tags"))
    }

    @Test
    fun `labels that come to one aisle, by name or by a rename, do not stop the sync`() {
        val fruit = mealie.addLabel("Obst")
        mealie.addLabel("obst")
        val bakery = mealie.addLabel("Bäckerei")
        assertEquals(MealieSync.Outcome.Done, phone.run())

        mealie.renameLabel(bakery, "Obst und Gemüse")
        mealie.renameLabel(fruit, "Obst und Gemüse")

        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(MealieSync.Outcome.Done, phone.run())
    }

    @Test
    fun `an item ticked on the phone keeps the words Mealie gave it meanwhile`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        runBlocking { phone.data.shopping.add(list, "Milch") }
        phone.run()
        val mealieList = mealieList(list)

        mealie.changeItem(mealieList, "Milch", "2 l Milch")
        runBlocking {
            val milk =
                phone.data.database
                    .shopping()
                    .items(list)
                    .single()
            phone.data.shopping.toggle(list, milk.id)
        }
        phone.run(full = false)

        val item = mealie.items(mealieList).single()
        assertEquals("2 l Milch", item.text("note"))
        assertEquals("true", item.text("checked"))
    }

    @Test
    fun `an item changed on the phone and removed in Mealie meanwhile goes to Mealie again`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        runBlocking { phone.data.shopping.add(list, "Milch") }
        phone.run()
        val mealieList = mealieList(list)

        mealie.removeItem(mealieList, "Milch")
        runBlocking {
            val milk =
                phone.data.database
                    .shopping()
                    .items(list)
                    .single()
            phone.data.shopping.toggle(list, milk.id)
        }
        phone.run(full = false)
        phone.run(full = false)

        assertEquals(listOf("Milch"), items(list))
        val item = mealie.items(mealieList).single()
        assertEquals("Milch", item.text("note"))
        assertEquals("true", item.text("checked"))
    }

    @Test
    fun `a change on the phone is sent by a run of the part it changed, which asks Mealie nothing else`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        phone.run()
        phone.sync.start()
        val before = mealie.requests.size
        runBlocking { phone.data.shopping.add(list, "Eier") }
        val eggs =
            runBlocking {
                phone.data.database
                    .shopping()
                    .items(list)
                    .single()
            }

        until {
            runBlocking {
                // The same row again, so the change is seen even if the sync began watching after it.
                phone.data.database
                    .shopping()
                    .upsertItems(listOf(eggs))
                phone.sync.run(full = false, local = true)
            }
            mealie.items(mealieList(list)).isNotEmpty()
        }

        val asked = mealie.requests.drop(before).map { it.path }
        assertTrue(asked.joinToString(), asked.all { it.startsWith("/api/households/shopping/") || it == "/api/groups/labels" })
    }

    @Test
    fun `a token Mealie could not take back at disconnect is taken back when the app starts again`() {
        val token =
            phone.connection.session.value!!
                .token
        val api = MealieClientFactory("Aroma-Test") { null }.create(MealieConnection.baseUrl(mealie.url))
        mealie.refusing = true
        runBlocking { phone.sync.disconnect(AfterDisconnect.KeepData) }
        mealie.refusing = false
        assertTrue(runCatching { runBlocking { api.currentUser("Bearer $token") } }.isSuccess)

        phone.sync.start()

        until { runCatching { runBlocking { api.currentUser("Bearer $token") } }.isFailure }
    }

    private companion object {
        const val ITEMS = "/api/households/shopping/items"
        const val SERVICE_UNAVAILABLE = 503
        const val PHOTO_SIDE = 32
        const val QUALITY = 90
        const val WAIT_MILLIS = 20_000L
        const val POLL_MILLIS = 50L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
