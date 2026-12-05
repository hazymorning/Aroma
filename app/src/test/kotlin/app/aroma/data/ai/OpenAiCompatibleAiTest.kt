package app.aroma.data.ai

import app.aroma.core.model.Ingredient
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.testing.json
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64

/** The AIs that answer as OpenAI's chat completions do, as Aroma asks them and reads their answers. */
class OpenAiCompatibleAiTest {
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val answers = ArrayDeque<MockResponse>()
    private val server =
        testServer { request ->
            requests += request
            synchronized(answers) { answers.removeFirstOrNull() } ?: MockResponse.Builder().code(NOT_FOUND).build()
        }

    /** Where a redirect would send the key; nothing may ever arrive here. */
    private val elsewhere = testServer { MockResponse.Builder().code(OK).build() }

    @After
    fun tearDown() {
        server.close()
        elsewhere.close()
    }

    private fun answer(vararg responses: MockResponse) = synchronized(answers) { answers.addAll(responses) }

    private fun ai(key: String? = KEY, timeoutSeconds: Long = AiService.TIMEOUT_SECONDS) =
        OpenAiCompatibleAi(
            OkHttpClient(),
            AiSetup(AiProvider.OpenAiCompatible, server.url("/v1").toString(), MODEL),
            key,
            AiPrompt.of(Locale.GERMAN),
            timeoutSeconds,
        )

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun completion(content: String, finish: String = "stop") =
        json(
            buildJsonObject {
                put(
                    "choices",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("index", 0)
                                put("finish_reason", finish)
                                put(
                                    "message",
                                    buildJsonObject {
                                        put("role", "assistant")
                                        put("content", content)
                                    },
                                )
                            },
                        )
                    },
                )
            }.toString(),
        )

    private fun failure(block: suspend () -> Unit): AromaError = assertThrows(AromaError::class.java) { runBlocking { block() } }

    private fun reason(block: suspend () -> Unit): Reason = (failure(block) as AromaError.AiFailed).reason

    @Test
    fun `a recipe is asked for in the schema, with the key, the instructions and the photos, and read from the answer`() =
        runBlocking {
            answer(completion(RECIPE))

            val recipe =
                ai().read(
                    AiRequest(text = "Pfannkuchen …", photos = listOf(byteArrayOf(1, 2, 3)), source = "https://example.com"),
                )!!

            assertEquals("Pfannkuchen", recipe.name)
            assertEquals(listOf("Eier"), recipe.ingredients.mapNotNull { it.food?.name })
            val asked = requests.single()
            assertEquals("/v1/chat/completions", asked.url.encodedPath)
            assertEquals("Bearer $KEY", asked.headers["Authorization"])
            val body = asked.json()
            assertEquals(MODEL, body["model"]!!.jsonPrimitive.content)
            val format = body["response_format"]!!.jsonObject
            assertEquals("json_schema", format["type"]!!.jsonPrimitive.content)
            assertTrue(format["json_schema"]!!.jsonObject["strict"]!!.jsonPrimitive.boolean)
            assertEquals(AiRecipe.Schema, format["json_schema"]!!.jsonObject["schema"])
            val (system, user) = body["messages"]!!.jsonArray.map { it.jsonObject }
            assertEquals(AiPrompt.German.system, system["content"]!!.jsonPrimitive.content)
            val parts = user["content"]!!.jsonArray.map { it.jsonObject }
            assertTrue(parts[0]["text"]!!.jsonPrimitive.content.contains("Quelle: https://example.com"))
            assertEquals(
                "data:image/jpeg;base64," + Base64.encode(byteArrayOf(1, 2, 3)),
                parts[1]["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
            )
        }

    @Test
    fun `a service of the home network is asked without a key where it needs none`() =
        runBlocking {
            answer(completion(RECIPE))

            ai(key = null).read(AiRequest(text = "Pfannkuchen"))

            assertNull(requests.single().headers["Authorization"])
        }

    @Test
    fun `a service that knows no schema is asked for JSON, and told its shape in words`() =
        runBlocking {
            answer(MockResponse.Builder().code(BAD_REQUEST).build(), completion("```json\n$RECIPE\n```"))

            val recipe = ai().read(AiRequest(text = "Pfannkuchen"))

            assertEquals("Pfannkuchen", recipe?.name)
            val second = requests[1].json()
            assertEquals("json_object", second["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            val text =
                second["messages"]!!
                    .jsonArray[1]
                    .jsonObject["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            assertTrue(text.contains(AiRecipe.Schema.toString()))
        }

    @Test
    fun `an answer that finds no recipe is none, and one that is no recipe at all says so`() =
        runBlocking {
            answer(completion("""{"found":false,"name":"","ingredients":[],"steps":[]}"""), completion("Ich kann das nicht lesen."))

            assertNull(ai().read(AiRequest(text = "Wetterbericht")))
            assertEquals(Reason.Unreadable, reason { ai().read(AiRequest(text = "Wetterbericht")) })
        }

    @Test
    fun `each answer that is no answer says why`() {
        val cases =
            mapOf(
                UNAUTHORIZED to Reason.KeyRejected,
                FORBIDDEN to Reason.KeyRejected,
                PAYMENT_REQUIRED to Reason.Limit,
                TOO_MANY_REQUESTS to Reason.Limit,
                SERVER_ERROR to Reason.Busy,
                UNAVAILABLE to Reason.Busy,
                NOT_FOUND to Reason.BadRequest,
                UNPROCESSABLE to Reason.BadRequest,
            )
        cases.forEach { (code, expected) ->
            answer(MockResponse.Builder().code(code).build())
            assertEquals("HTTP $code", expected, reason { ai().read(AiRequest(text = "Pfannkuchen")) })
        }
    }

    @Test
    fun `an answer held back by the service's filter is a refusal`() {
        answer(completion("", finish = "content_filter"))

        assertEquals(Reason.Refused, reason { ai().read(AiRequest(text = "Pfannkuchen")) })
    }

    @Test
    fun `an answer longer than any recipe is not read`() {
        answer(completion("x".repeat(3 * 1024 * 1024)))

        assertEquals(Reason.Unreadable, reason { ai().read(AiRequest(text = "Pfannkuchen")) })
    }

    @Test
    fun `a redirect is not followed, so the key goes nowhere else`() {
        answer(
            MockResponse
                .Builder()
                .code(TEMPORARY_REDIRECT)
                .addHeader("Location", elsewhere.url("/v1/chat/completions"))
                .build(),
        )

        assertEquals(Reason.BadRequest, reason { ai().read(AiRequest(text = "Pfannkuchen")) })
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `an AI that takes longer than Aroma waits has not answered, and one that cannot be reached is offline`() {
        answer(
            MockResponse
                .Builder()
                .headersDelay(SLOW_SECONDS, TimeUnit.SECONDS)
                .body("{}")
                .build(),
        )
        assertEquals(Reason.NoAnswer, reason { ai(timeoutSeconds = 1).read(AiRequest(text = "Pfannkuchen")) })

        val closed = ai()
        server.close()
        assertTrue(failure { closed.read(AiRequest(text = "Pfannkuchen")) } is AromaError.Offline)
    }

    @Test
    fun `the models the service offers are listed by name, in order`() =
        runBlocking {
            answer(json("""{"object":"list","data":[{"id":"mistral-large","object":"model"},{"id":"llama3.2:latest","object":"model"}]}"""))

            assertEquals(listOf("llama3.2:latest", "mistral-large"), ai().models())
            assertEquals("/v1/models", requests.single().url.encodedPath)
            assertEquals("Bearer $KEY", requests.single().headers["Authorization"])
        }

    @Test
    fun `a list of models that is none says so`() {
        answer(json("""{"models":"none"}"""))
        assertEquals(Reason.Unreadable, reason { ai().models() })

        answer(MockResponse.Builder().code(UNAUTHORIZED).build())
        assertEquals(Reason.KeyRejected, reason { ai().models() })
    }

    @Test
    fun `a recipe to rework goes to the AI as JSON in the answer's own shape`() =
        runBlocking {
            answer(completion(RECIPE))
            val recipe = Recipe(id = "1", name = "Pfannkuchen", ingredients = listOf(Ingredient("a", note = "2 Eier")))

            ai().read(AiRequest(recipe = recipe, language = "en"))

            val text =
                requests
                    .single()
                    .json()["messages"]!!
                    .jsonArray[1]
                    .jsonObject["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            assertTrue(text.startsWith("Schreibe das Rezept auf Englisch."))
            assertTrue(text.contains(""""name":"Pfannkuchen""""))
            assertTrue(text.contains(""""text":"2 Eier""""))
        }

    private companion object {
        const val KEY = "sk-test-123"
        const val MODEL = "gpt-test"
        const val OK = 200
        const val TEMPORARY_REDIRECT = 307
        const val BAD_REQUEST = 400
        const val UNAUTHORIZED = 401
        const val PAYMENT_REQUIRED = 402
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val UNPROCESSABLE = 422
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
        const val UNAVAILABLE = 503
        const val SLOW_SECONDS = 5L

        val RECIPE =
            """
            {"found":true,"name":"Pfannkuchen","description":"","servings":4,"yieldText":null,"prepMinutes":10,"cookMinutes":20,
            "totalMinutes":null,"ingredients":[{"section":null,"quantity":2,"unit":null,"food":"Eier","note":null,"text":"2 Eier"}],
            "steps":[{"title":null,"text":"Alles verrühren.","ingredients":[0]}],"notes":[],"categories":["Frühstück"],"tags":[]}
            """.trimIndent()
    }
}
