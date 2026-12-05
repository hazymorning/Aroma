package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.AromaError
import app.aroma.data.ai.AiRequest
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import app.aroma.testing.importer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.util.UUID

/**
 * What Mealie reads for the phone, against a Mealie in memory that answers as Mealie 2.0 or the newest
 * one: links the phone finds no recipe in, and words and recipes read with Mealie's AI. Each recipe
 * Mealie makes is one recipe on both sides, whether its answer comes, is lost, or the import is stopped
 * or run again after Android ended the app; and a draft of Mealie's AI goes again.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealieImportsTest(private val version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mealie = FakeMealie(version)
    private lateinit var phone: SyncPhone

    /** A link the phone cannot open, as a page that shows the phone nothing but Mealie reads. */
    private val link = "http://127.0.0.1:1/linsensuppe"

    /** Mealie's path that makes a recipe of a link: the one telling each step, where Mealie has one. */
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
        aiAtServer: Boolean = false,
    ): Recipe = runBlocking { importing(request, id, steps, aiAtServer) }

    private suspend fun importing(
        request: ImportRequest,
        id: String = UUID.randomUUID().toString(),
        steps: MutableList<ImportStep> = mutableListOf(),
        aiAtServer: Boolean = false,
    ): Recipe = phone.data.importer(server = phone.imports, aiAtServer = aiAtServer).import(id, request) { steps += it }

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

    /** Waits until [done], as for what the phone does in the background. */
    private fun until(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MILLIS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "Waited in vain" }
            Thread.sleep(POLL_MILLIS)
        }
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
    fun `without leave, a link the phone finds no recipe in stays unread, and Mealie is not asked`() {
        runBlocking { phone.imports.setReadLinks(false) }

        val failure = runCatching { import(ImportRequest(url = link)) }.exceptionOrNull()

        assertTrue(failure is AromaError.ImportFailed)
        assertTrue(mealie.requests.none { it.path.startsWith("/api/recipes/create") })
        assertTrue(mealie.recipeNames.isEmpty())
    }

    @Test
    fun `a link Mealie finds no recipe in either fails, and leaves nothing behind`() {
        val failure = runCatching { import(ImportRequest(url = "http://127.0.0.1:1/nothing")) }.exceptionOrNull()

        assertTrue(failure is AromaError.ImportFailed)
        assertTrue(mealie.recipeNames.isEmpty())
        assertTrue(
            runBlocking {
                phone.data.database
                    .mealie()
                    .claims()
            }.isEmpty(),
        )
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
    fun `an import stopped while Mealie works leaves nothing behind in Mealie, once Mealie is done`() {
        val held = mealie.hold(importPath)
        runBlocking {
            val importing = async(Dispatchers.IO) { importing(ImportRequest(url = link)) }
            until { held.waiting == 1 }
            importing.cancelAndJoin()
        }
        held.release()

        until {
            mealie.recipeNames.isEmpty() &&
                runBlocking {
                    phone.data.database
                        .mealie()
                        .claims()
                }.isEmpty()
        }
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertTrue(phoneNames().isEmpty())
    }

    @Test
    fun `run again after Android ended the app, an import takes what Mealie made, without asking again`() {
        val id = UUID.randomUUID().toString()
        // The first run asked, and Android ended the app before Mealie answered.
        runBlocking {
            phone.data.database.mealie().upsertClaim(
                MealieClaim(
                    id,
                    ClaimKind.Import,
                    newest = null,
                    source = link,
                    name = null,
                    askedAt = Clock.systemUTC().millis(),
                    heldUntil = Long.MAX_VALUE,
                ),
            )
        }
        val made = mealie.addRecipe("Linsensuppe", "orgURL" to link)

        assertEquals("the sync leaves the recipe to its import", MealieSync.Outcome.Done, phone.run())
        assertTrue(phoneNames().isEmpty())

        val recipe = import(ImportRequest(url = link), id = id)

        assertEquals(id, recipe.id)
        assertEquals(made, linked(id)!!.mealieId)
        assertTrue(mealie.requests.none { it.path.startsWith("/api/recipes/create") })
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
        assertEquals(listOf("Linsensuppe"), phoneNames())
    }

    @Test
    fun `with Mealie's AI, a text becomes Mealie's recipe, once, translated as asked`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        val sent = mutableListOf<FakeMealie.AiInput>()
        mealie.ai = { input -> FakeMealie.Made("Potato soup", "description" to "Read by Mealie's AI").also { sent += input } }
        assertTrue(runBlocking { phone.imports.check() }.ai)

        val recipe =
            import(
                ImportRequest(url = "", text = "Kartoffelsuppe\n\n500 g Kartoffeln", useAi = true, translateTo = "en-GB"),
                aiAtServer = true,
            )

        assertEquals("Potato soup", recipe.name)
        assertEquals(listOf(FakeMealie.AiInput("Kartoffelsuppe\n\n500 g Kartoffeln", null, "en-GB", 0)), sent)
        assertNotNull(linked(recipe.id))
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(listOf("Potato soup"), mealie.recipeNames)
        assertEquals(listOf("Potato soup"), phoneNames())
    }

    @Test
    fun `Mealie's AI goes over a recipe in a draft, which goes from Mealie again`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        val sent = mutableListOf<FakeMealie.AiInput>()
        mealie.ai = { input -> FakeMealie.Made("Gnocchi alla sorrentina", "description" to "Reworked").also { sent += input } }
        runBlocking { phone.imports.check() }
        val reader = runBlocking { phone.imports.ai() }!!

        val draft = runBlocking { reader.read(AiRequest(recipe = Recipe(id = "r", name = "Gnocchi"), language = "it")) }

        assertEquals("Gnocchi alla sorrentina", draft!!.name)
        assertEquals("Reworked", draft.description)
        assertTrue("the recipe goes as JSON", sent.single().content!!.contains("\"name\":\"Gnocchi\""))
        assertEquals("it", sent.single().translateLanguage)
        assertTrue(mealie.recipeNames.isEmpty())
        assertTrue(
            runBlocking {
                phone.data.database
                    .mealie()
                    .claims()
            }.isEmpty(),
        )
    }

    @Test
    fun `where Mealie's AI finds no recipe, the draft is none and nothing stays behind`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        mealie.ai = { null }
        runBlocking { phone.imports.check() }

        val draft = runBlocking { phone.imports.ai()!!.read(AiRequest(text = "Nur ein Gruß")) }

        assertNull(draft)
        assertTrue(mealie.recipeNames.isEmpty())
        assertTrue(
            runBlocking {
                phone.data.database
                    .mealie()
                    .claims()
            }.isEmpty(),
        )
    }

    @Test
    fun `without an AI in Mealie, or in Mealie 2, there is none to read with`() {
        val reading = runBlocking { phone.imports.check() }

        assertEquals(false, reading.ai)
        assertNull(runBlocking { phone.imports.ai() })
        assertEquals("links are read by Mealie unless the user says otherwise", true, reading.links)
    }

    private companion object {
        const val WAIT_MILLIS = 20_000L
        const val POLL_MILLIS = 50L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
