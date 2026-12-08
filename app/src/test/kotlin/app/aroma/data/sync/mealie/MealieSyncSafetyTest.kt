package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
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
