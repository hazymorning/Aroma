package app.aroma.feature.recipe

import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.place
import app.aroma.feature.editor.ReworkOutcome
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.json
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A recipe reworked by the AI from its page, in the background, told on the page, and put back on request. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class RecipeReworkTest {
    @get:Rule
    val app = ScreenTest()

    /** The AI on this machine, answering as OpenAI's chat completions do, with the soup reworked. */
    private val server = testServer { json(COMPLETION) }

    @Before
    fun setUp() {
        runBlocking {
            val ai = app.container.aiSettings
            ai.save(AiSetup(AiProvider.OpenAiCompatible, "http://127.0.0.1:${server.port}/v1", "llama3.2"))
            ai.setOn(true)
        }
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `the AI's version replaces the recipe's content, the page says so, and undo puts it back`() {
        val soup = app.addRecipe("Kartoffelsuppe", ingredients = listOf("1 kg Kartoffeln", "1 Zwiebel"), steps = listOf("Alles kochen."))
        val page = app.recipe(soup.id)
        val events = app.collect(page.events)
        val rework = app.collect(page.rework)
        app.until { page.state.value.aiAvailable && page.state.value.recipe != null }
        assertEquals(
            "the page tells where the recipe goes, the first time",
            "127.0.0.1",
            page.state.value.sendsTo
                ?.place(),
        )

        page.rework(translate = false)
        app.until { rework.lastOrNull()?.outcome != null }
        val outcome = rework.last()!!.outcome
        assertTrue("$outcome", outcome is ReworkOutcome.Reworked)

        val reworked = runBlocking { app.container.recipes.get(soup.id)!! }
        assertEquals("Kartoffelsuppe", reworked.name)
        assertEquals(listOf("Kartoffeln", "Zwiebel"), reworked.ingredients.mapNotNull { it.food?.name })
        assertEquals(reworked.ingredients.map { it.id }, reworked.steps.single().ingredientIds)
        assertEquals(listOf("Suppe"), reworked.categories.map { it.name })

        page.onReworkShown(outcome!!)
        app.until { events.any { it is RecipeEvent.Reworked } }
        app.until { page.state.value.sendsTo == null }
        page.undoRework((events.last { it is RecipeEvent.Reworked } as RecipeEvent.Reworked).before!!)
        app.until { runBlocking { app.container.recipes.get(soup.id) }!!.ingredients.none { it.food != null } }

        val back = runBlocking { app.container.recipes.get(soup.id)!! }
        assertEquals(soup.ingredients, back.ingredients)
        assertEquals(soup.steps, back.steps)
    }

    private companion object {
        val RECIPE =
            """
            {"found":true,"name":"Kartoffelsuppe","description":"","servings":null,"yieldText":null,"prepMinutes":null,"cookMinutes":null,
            "totalMinutes":40,"ingredients":[{"section":null,"quantity":1,"unit":"kg","food":"Kartoffeln","note":null,"text":"1 kg Kartoffeln"},
            {"section":null,"quantity":1,"unit":null,"food":"Zwiebel","note":null,"text":"1 Zwiebel"}],
            "steps":[{"title":null,"text":"Alles kochen.","ingredients":[0,1]}],"notes":[],"categories":["Suppe"],"tags":[]}
            """.trimIndent()

        val COMPLETION = """{"choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":${JsonPrimitive(
            RECIPE,
        )}}}]}"""
    }
}
