package app.aroma.data.sync.mealie

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.importer.ImportRequest
import app.aroma.data.local.ClaimKind
import app.aroma.data.local.MealieClaim
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.ServerSource
import app.aroma.testing.FakeMealie
import app.aroma.testing.importer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class MealieImportsTest(private val version: FakeMealie.Version) : MealieTest(version) {
    private val link = "http://127.0.0.1:1/linsensuppe"
    private val id = UUID.randomUUID().toString()

    private val asking = if (version == FakeMealie.Version.V2) "/api/recipes/create/url" else "/api/recipes/create/url/stream"

    private suspend fun SyncPhone.import(onStep: (ImportStep) -> Unit = {}): Recipe =
        data.importer(server = imports).import(id, ImportRequest(url = link), onStep)

    @Test
    fun `a link the phone finds no recipe in is read by Mealie, and is one recipe on both sides`() =
        runBlocking<Unit> {
            mealie.addPage(link, "Linsensuppe", "description" to "Aus Mealies Import")
            val phone = phone()
            val steps = mutableListOf<ImportStep>()

            val recipe = phone.import(steps::add)

            assertEquals("Linsensuppe", recipe.name)
            assertEquals("Aus Mealies Import", recipe.description)
            assertEquals(link, recipe.sourceUrl)
            assertTrue(ImportStep.ToServer in steps)
            assertEquals("Linsensuppe", mealie.recipe(phone.mealieId(recipe.id)).text("name"))
            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
            assertEquals(listOf("Linsensuppe"), phone.names())
        }

    @Test
    fun `a recipe Mealie made though its answer was lost is the import's all the same, once`() =
        runBlocking<Unit> {
            mealie.addPage(link, "Linsensuppe")
            mealie.loseAnswer("POST", asking)
            val phone = phone()

            val recipe = phone.import()

            assertEquals("Linsensuppe", mealie.recipe(phone.mealieId(recipe.id)).text("name"))
            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
            assertEquals(listOf("Linsensuppe"), phone.names())
        }

    @Test
    fun `an import stopped while Mealie works leaves nothing behind in Mealie, once Mealie is done`() =
        runBlocking<Unit> {
            mealie.addPage(link, "Linsensuppe")
            val held = mealie.hold(asking)
            val phone = phone()
            val import = async(Dispatchers.IO) { phone.import() }
            until { held.waiting == 1 }

            val asked = mealie.requests.size
            import.cancelAndJoin()
            until { mealie.requests.drop(asked).any { it.path == "/api/recipes" } }
            held.release()

            until { mealie.requests.any { it.method == "DELETE" } && phone.links.claims().isEmpty() }
            assertEquals(emptyList<String>(), mealie.recipeNames)
            phone.run()
            assertEquals(emptyList<String>(), phone.names())
        }

    @Test
    fun `an import that waits for Mealie's recipe ends as soon as the phone is signed out`() =
        runBlocking<Unit> {
            mealie.fail(asking, 503)
            val asked = mealie.hold(asking)
            val phone = phone()
            val source = ServerSource(url = link, text = "", photos = emptyList(), ai = false, translateTo = null)
            val import = async(Dispatchers.IO) { runCatching { phone.imports.import(id, source) {} } }
            until { asked.waiting == 1 }
            val looking = mealie.hold("/api/recipes")
            asked.release()
            until { looking.waiting == 1 }

            phone.connection.end()
            looking.release()

            assertTrue(import.await().exceptionOrNull() is AromaError.Unauthorized)
        }

    @Test
    fun `run again after Android ended the app, an import takes what Mealie made, without asking again`() =
        runBlocking<Unit> {
            val phone = phone()
            val asked =
                MealieClaim(id, ClaimKind.Import, newest = null, source = link, name = null, askedAt = 0, heldUntil = Long.MAX_VALUE)
            phone.links.upsertClaim(asked)
            val made = mealie.addRecipe("Linsensuppe", "orgURL" to link)
            phone.run()
            assertEquals("the sync leaves it to the import", emptyList<String>(), phone.names())

            assertEquals(id, phone.import().id)

            assertEquals(made, phone.mealieId(id))
            assertTrue(mealie.requests.none { it.path.startsWith("/api/recipes/create") })
            phone.run()
            assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
            assertEquals(listOf("Linsensuppe"), phone.names())
        }
}
