package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.data.JsonMediaType
import app.aroma.data.TolerantJson
import app.aroma.data.await
import app.aroma.data.bytesUpTo
import app.aroma.data.toAromaError
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64

/** Servers at home, such as Ollama, often need no [key]. */
internal class OpenAiCompatibleAi(client: OkHttpClient, private val setup: AiSetup, private val key: String?) : AiService {
    /** The key goes only to the server it was entered for, so no redirect is followed. */
    private val http =
        client
            .newBuilder()
            .followRedirects(false)
            .callTimeout(AiService.TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(AiService.TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

    private val base = setup.address.trimEnd('/').toHttpUrl()

    override suspend fun read(request: AiRequest): Recipe? {
        val strict = send("chat/completions", question(request, withSchema = true))
        val reply = if (strict.code == 400) send("chat/completions", question(request, withSchema = false)) else strict
        val choice = reply.read(Completion.serializer()).choices.firstOrNull()
        if (choice?.finishReason == "content_filter") throw AromaError.AiFailed(Reason.Refused)
        return AiRecipe.read(choice?.message?.content.orEmpty())
    }

    override suspend fun models(): List<String> =
        send("models")
            .read(Models.serializer())
            .data
            .mapNotNull { it.id }
            .sorted()

    override fun close() = Unit

    private fun question(request: AiRequest, withSchema: Boolean): JsonObject =
        buildJsonObject {
            put("model", setup.model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", AiPrompt.System)
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", AiPrompt.user(request) + if (withSchema) "" else "\n\n" + AiPrompt.Shape)
                        }
                        for (photo in request.photos) {
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.encode(photo)) }
                            }
                        }
                    }
                }
            }
            putJsonObject("response_format") {
                put("type", if (withSchema) "json_schema" else "json_object")
                if (withSchema) {
                    putJsonObject("json_schema") {
                        put("name", "recipe")
                        put("strict", true)
                        put("schema", AiRecipeSchema)
                    }
                }
            }
        }

    private suspend fun send(path: String, question: JsonObject? = null): Reply {
        val request = Request.Builder().url(base.newBuilder().addPathSegments(path).build())
        if (key != null) request.header("Authorization", "Bearer $key")
        if (question != null) request.post(question.toString().toRequestBody(JsonMediaType))
        return try {
            http.newCall(request.build()).await { response ->
                Reply(response.code, response.bytesUpTo(MAX_ANSWER_BYTES)?.decodeToString().orEmpty())
            }
        } catch (error: InterruptedIOException) {
            throw AromaError.AiFailed(Reason.NoAnswer, error)
        } catch (error: IOException) {
            throw error.toAromaError() as? AromaError.Certificate ?: AromaError.Offline(error)
        }
    }

    private class Reply(val code: Int, private val text: String) {
        fun <T> read(serializer: KSerializer<T>): T {
            if (code !in 200..299) throw AromaError.AiFailed(AiService.failure(code))
            return try {
                TolerantJson.decodeFromString(serializer, text)
            } catch (error: SerializationException) {
                // Something else answers at a wrong address, such as a web page.
                throw AromaError.AiFailed(Reason.BadRequest, error)
            }
        }
    }

    @Serializable
    private class Completion(val choices: List<Choice>)

    @Serializable
    private class Choice(
        val message: Message? = null,
        @SerialName("finish_reason") val finishReason: String? = null,
    )

    @Serializable
    private class Message(val content: String? = null)

    @Serializable
    private class Models(val data: List<Model>)

    @Serializable
    private class Model(val id: String? = null)

    private companion object {
        const val MAX_ANSWER_BYTES = 2L * 1024 * 1024
    }
}
