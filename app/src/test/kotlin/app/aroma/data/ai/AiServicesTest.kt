package app.aroma.data.ai

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiServicesTest {
    private val elsewhere = testServer { MockResponse() }
    private val server = testServer { MockResponse(code = 307, headers = headersOf("Location", elsewhere.url("/").toString())) }

    @After
    fun tearDown() {
        server.close()
        elsewhere.close()
    }

    @Test
    fun `a redirect is not followed, so the key and the recipe go nowhere else`() {
        val address = server.url("/v1").toString()
        val claude = AnthropicAi(AiSetup(address = address), key = "sk-1")
        val openAi = OpenAiCompatibleAi(OkHttpClient(), AiSetup(AiProvider.OpenAiCompatible, address), key = "sk-1")

        for (ai in listOf(claude, openAi)) {
            val failure = assertThrows(AromaError.AiFailed::class.java) { runBlocking { ai.read(AiRequest(text = "Pfannkuchen")) } }
            assertEquals(Reason.BadRequest, failure.reason)
        }

        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `a line that is left out does not move the ingredients of the steps`() {
        val answer =
            """{"found":true,"name":"Karamell","ingredients":[{"text":" "},{"text":"Zucker"},{"text":"Sahne"}],
                "steps":[{"text":"Zucker schmelzen.","ingredients":[1]}]}"""

        val recipe = AiRecipe.read(answer)!!

        val sugar = recipe.ingredients.single { it.note == "Zucker" }
        assertEquals(listOf(sugar.id), recipe.steps.single().ingredientIds)
    }

    @Test
    fun `a heading named on every line and step stays on the first`() {
        val answer =
            """{"found":true,"name":"Brot","ingredients":[{"section":"Teig","text":"Mehl"},{"section":"Teig","text":"Salz"}],
                "steps":[{"title":"Teig","text":"Mischen."},{"title":"Teig","text":"Kneten."},{"text":"Backen."}]}"""

        val recipe = AiRecipe.read(answer)!!

        assertEquals(listOf("Teig", null), recipe.ingredients.map { it.section })
        assertEquals(listOf("Teig", null, null), recipe.steps.map { it.title })
    }
}
