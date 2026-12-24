package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.importer.ImportRequest
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPhase
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import app.aroma.testing.importer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/** Imports through Mealie; each yields exactly one recipe, even if answers are lost or the app is killed. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealieImportsTest(private val version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mealie = FakeMealie(version)
    private lateinit var phone: SyncPhone

    /** Unreachable from the phone, like a page that shows the phone nothing but Mealie can read. */
    private val link = "http://127.0.0.1:1/linsensuppe"

    /** The URL import path, streamed where the version supports it. */
    private val importPath get() = if (version == FakeMealie.Version.V2) "/api/recipes/create/url" else "/api/recipes/create/url/stream"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        phone = SyncPhone("phone", folder.root, scope, SteppingClock())
        phone.signIn(mealie.url, mealie.email, mealie.password)
        mealie.page(link, FakeMealie.Made("Linsensuppe", "description" to "Aus Mealies Import"))
    }

    @After
    fun tearDown() {
        phone.close()
        mealie.close()
        scope.cancel()
        assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
    }

    private fun import(
        request: ImportRequest,
        id: String = UUID.randomUUID().toString(),
        steps: MutableList<ImportStep> = mutableListOf(),
    ): Recipe = runBlocking { importing(request, id, steps) }

    private suspend fun importing(
        request: ImportRequest,
        id: String = UUID.randomUUID().toString(),
        steps: MutableList<ImportStep> = mutableListOf(),
    ): Recipe = phone.data.importer(server = phone.imports).import(id, request) { steps += it }

    private fun phoneNames(): List<String> =
        runBlocking {
            phone.data.recipes
                .read(RecipeQuery())
                .map { it.name }
        }

    private fun linked(id: String): MealieRecipeLink? =
        runBlocking {
            phone.data.database
                .mealie()
                .recipeLink(id)
        }

    @Test
    fun `a link the phone finds no recipe in is read by Mealie, and is one recipe on both sides`() {
        val steps = mutableListOf<ImportStep>()
        val recipe = import(ImportRequest(url = link), steps = steps)

        assertEquals("Linsensuppe", recipe.name)
        assertEquals("Aus Mealies Import", recipe.description)
        assertEquals(link, recipe.sourceUrl)
        assertEquals(
            "the phone's recipe is Mealie's",
            mealie.recipeNamed("Linsensuppe")!!["id"]!!.jsonPrimitive.content,
            linked(recipe.id)!!.mealieId,
        )
        assertTrue(ImportStep.ToServer in steps)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
        assertEquals(listOf("Linsensuppe"), phoneNames())
    }

    @Test
    fun `a recipe Mealie made though its answer was lost is the import's all the same, once`() {
        mealie.loseAnswers(importPath)

        val recipe = import(ImportRequest(url = link))

        assertNotNull(linked(recipe.id))
        assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(listOf("Linsensuppe"), phoneNames())
    }

    @Test
    fun `a recipe held by an import is shown as deferred after a pause`() = runBlocking {
        val held = mealie.addRecipe("Linsensuppe", "orgURL" to link, id = "00000000-0000-4000-8000-000000000001")
        val next = mealie.addRecipe("Salat", id = "00000000-0000-4000-8000-000000000002")
        phone.data.database.mealie().upsertClaim(MealieClaim("import", ClaimKind.Import, null, link, null, 0, Long.MAX_VALUE))
        val nextPath = "/api/recipes/$next"
        mealie.fail(nextPath, 503, method = "GET")
        val sync: ServerSync = phone.sync

        repeat(2) {
            assertEquals(MealieSync.Outcome.TryAgain, phone.sync.run(full = true))
            val progress = checkNotNull(sync.status.first().progress)
            assertEquals(SyncPhase.Incoming, progress.phase)
            assertEquals(1, progress.deferred)
            assertEquals(0, progress.processed)
        }
        assertTrue(mealie.requests("GET", "/api/recipes/$held").isEmpty())
        assertTrue(phoneNames().isEmpty())
    }

    private companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
