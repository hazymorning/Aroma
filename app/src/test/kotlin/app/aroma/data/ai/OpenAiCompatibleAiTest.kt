package app.aroma.data.ai

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.testing.json
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Requests to OpenAI-compatible chat completion APIs and parsing of their answers. */
class OpenAiCompatibleAiTest {
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val answers = ArrayDeque<MockResponse>()
    private val server =
        testServer { request ->
            requests += request
            synchronized(answers) { answers.removeFirstOrNull() } ?: MockResponse.Builder().code(NOT_FOUND).build()
        }

    /** A redirect target; nothing may ever reach it, or the key would leak. */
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

    private companion object {
        const val KEY = "sk-test-123"
        const val MODEL = "gpt-test"
        const val OK = 200
        const val TEMPORARY_REDIRECT = 307
        const val NOT_FOUND = 404

        val RECIPE =
            """
            {"found":true,"name":"Pfannkuchen","description":"","servings":4,"yieldText":null,"prepMinutes":10,"cookMinutes":20,
            "totalMinutes":null,"ingredients":[{"section":null,"quantity":2,"unit":null,"food":"Eier","note":null,"text":"2 Eier"}],
            "steps":[{"title":null,"text":"Alles verrühren.","ingredients":[0]}],"notes":[],"categories":["Frühstück"],"tags":[]}
            """.trimIndent()
    }
}
