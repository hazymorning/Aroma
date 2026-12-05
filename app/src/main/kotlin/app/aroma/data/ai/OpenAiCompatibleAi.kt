package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import app.aroma.data.await
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64

/**
 * Any AI that answers as OpenAI's chat completions do, at [setup]'s address alone: OpenAI itself,
 * Mistral, OpenRouter, or Ollama and LM Studio on the home network, where [key] may be none. The
 * answer is asked for in [AiRecipe.Schema]; a service that cannot keep to a schema is asked for JSON
 * and told the shape in words. Redirects are not followed, so the key reaches no other address.
 */
internal class OpenAiCompatibleAi(
    client: OkHttpClient,
    private val setup: AiSetup,
    private val key: String?,
    private val prompt: AiPrompt,
    timeoutSeconds: Long = AiService.TIMEOUT_SECONDS,
) : AiService {
    private val http =
        client
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()

    private val base: HttpUrl = setup.address.trimEnd('/').toHttpUrl()

    override suspend fun read(request: AiRequest): Recipe? {
        val strict = completion(request, schema = true)
        // Asked for a schema it does not know, the service is asked for JSON instead.
        val reply = if (strict.code == BAD_REQUEST) completion(request, schema = false) else strict
        if (!reply.isSuccessful) throw reply.failure()
        return AiRecipe.read(reply.answer())
    }

    override suspend fun models(): List<String> {
        val reply = send(Request.Builder().url(base.newBuilder().addPathSegment("models").build()).get())
        if (!reply.isSuccessful) throw reply.failure()
        return runCatching {
            AiRecipe.Reader
                .parseToJsonElement(reply.body)
                .jsonObject["data"]!!
                .jsonArray
                .mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
                .sorted()
        }.getOrElse { throw AromaError.AiFailed(Reason.Unreadable, it) }
    }

    private suspend fun completion(request: AiRequest, schema: Boolean): Reply {
        val content =
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", prompt.user(request) + if (schema) "" else "\n\n" + prompt.shape())
                    },
                )
                request.photos.forEach { photo ->
                    add(
                        buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64," + Base64.encode(photo)) })
                        },
                    )
                }
            }
        val body =
            buildJsonObject {
                put("model", setup.model)
                put(
                    "messages",
                    JsonArray(
                        listOf(
                            buildJsonObject {
                                put("role", "system")
                                put("content", prompt.system)
                            },
                            buildJsonObject {
                                put("role", "user")
                                put("content", content)
                            },
                        ),
                    ),
                )
                put("response_format", if (schema) jsonSchema() else buildJsonObject { put("type", "json_object") })
            }
        val url =
            base
                .newBuilder()
                .addPathSegment("chat")
                .addPathSegment("completions")
                .build()
        return send(Request.Builder().url(url).post(body.toString().toRequestBody(JSON)))
    }

    private fun jsonSchema(): JsonObject =
        buildJsonObject {
            put("type", "json_schema")
            put(
                "json_schema",
                buildJsonObject {
                    put("name", "recipe")
                    put("strict", true)
                    put("schema", AiRecipe.Schema)
                },
            )
        }

    private suspend fun send(request: Request.Builder): Reply {
        key?.takeIf { it.isNotBlank() }?.let { request.header("Authorization", "Bearer $it") }
        return try {
            http.newCall(request.build()).await { response -> Reply(response.code, response.text()) }
        } catch (error: InterruptedIOException) {
            throw AromaError.AiFailed(Reason.NoAnswer, error)
        } catch (error: IOException) {
            throw AromaError.Offline(error)
        }
    }

    /** The body, at most so much of it: an answer longer than any recipe is none. */
    private fun Response.text(): String {
        val source = body.source()
        if (source.request(MAX_ANSWER_BYTES + 1)) throw AromaError.AiFailed(Reason.Unreadable)
        return source.buffer.readUtf8()
    }

    private class Reply(val code: Int, val body: String) {
        val isSuccessful: Boolean get() = code in SUCCESS

        /** What a reply that is no answer means. */
        fun failure(): AromaError = AromaError.AiFailed(AiService.failure(code))

        /** What the AI wrote, the first choice's message. */
        fun answer(): String =
            runCatching {
                val choice =
                    AiRecipe.Reader
                        .parseToJsonElement(body)
                        .jsonObject["choices"]!!
                        .jsonArray
                        .first()
                        .jsonObject
                if ((choice["finish_reason"] as? JsonPrimitive)?.contentOrNull ==
                    "content_filter"
                ) {
                    throw AromaError.AiFailed(Reason.Refused)
                }
                choice["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
            }.getOrElse { if (it is AromaError) throw it else throw AromaError.AiFailed(Reason.Unreadable, it) }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val MAX_ANSWER_BYTES = 2L * 1024 * 1024
        const val BAD_REQUEST = 400
        val SUCCESS = 200..299
    }
}
