package app.aroma.data.ai

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.testing.eventStream
import app.aroma.testing.json
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.encoding.Base64

/** Requests to Claude via Anthropic's SDK and parsing of its streamed answers. */
class AnthropicAiTest {
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val answers = ArrayDeque<MockResponse>()
    private val server =
        testServer { request ->
            requests += request
            synchronized(answers) { answers.removeFirstOrNull() } ?: MockResponse.Builder().code(NOT_FOUND).build()
        }

    /** A redirect target; nothing may ever reach it, or the key would leak. */
    private val elsewhere = testServer { MockResponse.Builder().code(NOT_FOUND).build() }

    @After
    fun tearDown() {
        server.close()
        elsewhere.close()
    }

    private fun answer(vararg responses: MockResponse) = synchronized(answers) { answers.addAll(responses) }

    private fun ai() =
        AnthropicAi(AiSetup(AiProvider.Anthropic, server.url("/").toString().trimEnd('/'), MODEL), KEY, AiPrompt.of(Locale.ENGLISH))

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun reason(block: suspend () -> Unit): Reason =
        (assertThrows(AromaError::class.java) { runBlocking { block() } } as AromaError.AiFailed).reason

    /** A streamed answer with [text] split into two deltas and the [stop] reason. */
    private fun streamed(text: String, stop: String = "end_turn"): MockResponse {
        val half = text.length / 2

        fun delta(piece: String) =
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":${JsonPrimitive(piece)}}}"""
        return eventStream(
            listOf(
                "message_start" to
                    """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"$MODEL",""" +
                    """"content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":12,"output_tokens":1}}}""",
                "content_block_start" to """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                "content_block_delta" to delta(text.take(half)),
                "content_block_delta" to delta(text.drop(half)),
                "content_block_stop" to """{"type":"content_block_stop","index":0}""",
                "message_delta" to
                    """{"type":"message_delta","delta":{"stop_reason":"$stop","stop_sequence":null},"usage":{"output_tokens":40}}""",
                "message_stop" to """{"type":"message_stop"}""",
            ).joinToString("") { (event, data) -> "event: $event\ndata: $data\n\n" },
        )
    }

    private fun error(code: Int, type: String) =
        MockResponse
            .Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body("""{"type":"error","error":{"type":"$type","message":"$type"}}""")
            .build()

    @Test
    fun `a recipe is asked for in the schema, streamed, with the key and the photos, and read from the answer`() =
        runBlocking {
            answer(streamed(RECIPE))

            val recipe = ai().read(AiRequest(text = "Pancakes …", photos = listOf(byteArrayOf(1, 2, 3))))!!

            assertEquals("Pancakes", recipe.name)
            assertEquals(listOf("Mix everything."), recipe.steps.map { it.text })
            val asked = requests.single()
            assertEquals("/v1/messages", asked.url.encodedPath)
            assertEquals("Bearer $KEY", asked.headers["Authorization"])
            assertTrue(asked.headers["anthropic-version"]!!.isNotBlank())
            val body = asked.json()
            assertEquals(MODEL, body["model"]!!.jsonPrimitive.content)
            assertTrue(body["stream"]!!.jsonPrimitive.boolean)
            assertEquals(AiPrompt.English.system, body["system"]!!.jsonPrimitive.content)
            val output = body["output_config"]!!.jsonObject
            assertEquals("low", output["effort"]!!.jsonPrimitive.content)
            assertEquals("json_schema", output["format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(AiRecipe.Schema, output["format"]!!.jsonObject["schema"])
            val content =
                body["messages"]!!
                    .jsonArray
                    .single()
                    .jsonObject["content"]!!
                    .jsonArray
                    .map { it.jsonObject }
            val image = content[0]["source"]!!.jsonObject
            assertEquals("image/jpeg", image["media_type"]!!.jsonPrimitive.content)
            assertEquals(Base64.encode(byteArrayOf(1, 2, 3)), image["data"]!!.jsonPrimitive.content)
            assertTrue(content[1]["text"]!!.jsonPrimitive.content.startsWith("Pancakes"))
        }

    @Test
    fun `an answer that finds no recipe is none, and a refusal says so`() =
        runBlocking {
            answer(streamed("""{"found":false,"name":"","ingredients":[],"steps":[]}"""), streamed("", stop = "refusal"))

            assertNull(ai().read(AiRequest(text = "Weather report")))
            assertEquals(Reason.Refused, reason { ai().read(AiRequest(text = "Weather report")) })
        }

    @Test
    fun `each error of the API says why`() {
        val cases =
            listOf(
                error(UNAUTHORIZED, "authentication_error") to Reason.KeyRejected,
                error(FORBIDDEN, "permission_error") to Reason.KeyRejected,
                error(NOT_FOUND, "not_found_error") to Reason.BadRequest,
                error(BAD_REQUEST, "invalid_request_error") to Reason.BadRequest,
            )
        cases.forEach { (response, expected) ->
            answer(response)
            assertEquals(expected, reason { ai().read(AiRequest(text = "Pancakes")) })
        }
    }

    @Test
    fun `a limit and a service too busy are told apart, each after the one retry the SDK makes`() {
        answer(error(TOO_MANY_REQUESTS, "rate_limit_error"), error(TOO_MANY_REQUESTS, "rate_limit_error"))
        assertEquals(Reason.Limit, reason { ai().read(AiRequest(text = "Pancakes")) })

        answer(error(OVERLOADED, "overloaded_error"), error(OVERLOADED, "overloaded_error"))
        assertEquals(Reason.Busy, reason { ai().read(AiRequest(text = "Pancakes")) })
    }

    @Test
    fun `a redirect is not followed, so the key and the request go nowhere else`() {
        val away =
            MockResponse
                .Builder()
                .code(TEMPORARY_REDIRECT)
                .addHeader("Location", elsewhere.url("/v1/messages"))
                .build()
        answer(away, away)

        assertThrows(AromaError::class.java) { runBlocking { ai().read(AiRequest(text = "Pancakes")) } }
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `an error in the middle of the stream is the service's trouble`() {
        answer(
            eventStream(
                "event: message_start\ndata: " +
                    """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"$MODEL",""" +
                    """"content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":12,"output_tokens":1}}}""" +
                    "\n\nevent: error\ndata: " + """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""" + "\n\n",
            ),
        )

        assertEquals(Reason.Busy, reason { ai().read(AiRequest(text = "Pancakes")) })
    }

    @Test
    fun `the models Anthropic offers are listed by name`() =
        runBlocking {
            answer(
                json(
                    """{"data":[{"type":"model","id":"$MODEL","display_name":"Claude","created_at":"2026-05-01T00:00:00Z"}],""" +
                        """"has_more":false,"first_id":"$MODEL","last_id":"$MODEL"}""",
                ),
            )

            assertEquals(listOf(MODEL), ai().models())
            assertEquals("/v1/models", requests.single().url.encodedPath)
            assertEquals("Bearer $KEY", requests.single().headers["Authorization"])
        }

    private companion object {
        const val KEY = "sk-ant-test"
        const val MODEL = "claude-test"
        const val TEMPORARY_REDIRECT = 307
        const val BAD_REQUEST = 400
        const val UNAUTHORIZED = 401
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val TOO_MANY_REQUESTS = 429
        const val OVERLOADED = 529

        val RECIPE =
            """{"found":true,"name":"Pancakes","description":"","servings":4,"yieldText":null,"prepMinutes":null,"cookMinutes":null,""" +
                """"totalMinutes":null,""" +
                """"ingredients":[{"section":null,"quantity":2,"unit":null,"food":"eggs","note":null,"text":"2 eggs"}],""" +
                """"steps":[{"title":null,"text":"Mix everything.","ingredients":[0]}],"notes":[],"categories":[],"tags":[]}"""
    }
}
