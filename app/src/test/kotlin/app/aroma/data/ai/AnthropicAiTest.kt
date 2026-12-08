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
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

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

    private companion object {
        const val KEY = "sk-ant-test"
        const val MODEL = "claude-test"
        const val TEMPORARY_REDIRECT = 307
        const val NOT_FOUND = 404

        val RECIPE =
            """{"found":true,"name":"Pancakes","description":"","servings":4,"yieldText":null,"prepMinutes":null,"cookMinutes":null,""" +
                """"totalMinutes":null,""" +
                """"ingredients":[{"section":null,"quantity":2,"unit":null,"food":"eggs","note":null,"text":"2 eggs"}],""" +
                """"steps":[{"title":null,"text":"Mix everything.","ingredients":[0]}],"notes":[],"categories":[],"tags":[]}"""
    }
}
