package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.SseException
import com.anthropic.helpers.MessageAccumulator
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.InterruptedIOException
import java.time.Duration
import kotlin.io.encoding.Base64

/**
 * Claude, through Anthropic's own SDK, with the user's [key], at [setup]'s address alone. The answer
 * comes as JSON in [AiRecipe.Schema], which the API holds Claude to.
 */
internal class AnthropicAi(
    private val setup: AiSetup,
    private val key: String,
    private val prompt: AiPrompt,
    private val timeoutSeconds: Long = AiService.TIMEOUT_SECONDS,
) : AiService {
    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient
            .builder()
            .apiKey(key)
            .baseUrl(setup.address)
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .maxRetries(RETRIES)
            // No traces of the requests, also where another library set up a tracer.
            .openTelemetry(false)
            .build()
    }

    override suspend fun read(request: AiRequest): Recipe? {
        val photos =
            request.photos.map { photo ->
                val source =
                    Base64ImageSource
                        .builder()
                        .data(
                            Base64.encode(photo),
                        ).mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                        .build()
                ContentBlockParam.ofImage(ImageBlockParam.builder().source(source).build())
            }
        val text = ContentBlockParam.ofText(TextBlockParam.builder().text(prompt.user(request)).build())
        val params =
            MessageCreateParams
                .builder()
                .model(setup.model)
                .maxTokens(MAX_TOKENS)
                .system(prompt.system)
                .outputConfig(
                    OutputConfig
                        .builder()
                        // Reading a recipe asks for care rather than long thought.
                        .effort(OutputConfig.Effort.LOW)
                        .format(JsonOutputFormat.builder().schema(schema()).build())
                        .build(),
                ).addUserMessageOfContentBlockParams(photos + text)
                .build()
        val message = create(params)
        if (message.stopReason().orElse(null) == StopReason.REFUSAL) throw AromaError.AiFailed(Reason.Refused)
        val answer = message.content().mapNotNull { block -> block.text().orElse(null)?.text() }.joinToString("")
        return AiRecipe.read(answer)
    }

    override suspend fun models(): List<String> =
        call {
            client
                .models()
                .list()
                .data()
                .map { it.id() }
        }

    /**
     * The message Claude writes for [params], streamed, as a long answer is best received: a connection
     * that stays quiet for minutes is one a mobile network may drop. Closing the stream ends the
     * request at once when the coroutine is cancelled.
     */
    private suspend fun create(params: MessageCreateParams): Message =
        coroutineScope {
            val stream = call { client.messages().createStreaming(params) }
            val watch = launch { awaitCancellation() }
            watch.invokeOnCompletion { stream.close() }
            try {
                val accumulator = MessageAccumulator.create()
                call {
                    stream.stream().forEach { accumulator.accumulate(it) }
                    accumulator.message()
                }
            } finally {
                watch.cancel()
            }
        }

    /** [block] on a thread that may wait, its failure in Aroma's terms; a cancelled one is only that. */
    private suspend fun <T> call(block: () -> T): T =
        try {
            runInterruptible(Dispatchers.IO, block)
        } catch (error: SseException) {
            // An error in the middle of the answer is the service's trouble, as when it is overloaded.
            throw AromaError.AiFailed(Reason.Busy, error)
        } catch (error: AnthropicServiceException) {
            throw AromaError.AiFailed(AiService.failure(error.statusCode()), error)
        } catch (error: AnthropicIoException) {
            currentCoroutineContext().ensureActive()
            throw if (error.cause is InterruptedIOException) AromaError.AiFailed(Reason.NoAnswer, error) else AromaError.Offline(error)
        } catch (error: AnthropicException) {
            currentCoroutineContext().ensureActive()
            throw AromaError.AiFailed(Reason.Unreadable, error)
        } catch (error: IllegalStateException) {
            // The stream ended before the message did.
            currentCoroutineContext().ensureActive()
            throw AromaError.AiFailed(Reason.Unreadable, error)
        }

    private fun schema(): JsonOutputFormat.Schema {
        val builder = JsonOutputFormat.Schema.builder()
        AiRecipe.Schema.forEach { (name, value) -> builder.putAdditionalProperty(name, JsonValue.from(value.toPlain())) }
        return builder.build()
    }

    private companion object {
        /** Room for the longest recipe, with what thinking it takes. */
        const val MAX_TOKENS = 16_000L
        const val RETRIES = 1
    }
}

/** [this] as plain values, maps, lists and primitives, as the SDK takes JSON it does not know. */
private fun JsonElement.toPlain(): Any? =
    when (this) {
        is JsonObject -> mapValues { it.value.toPlain() }
        is JsonArray -> map { it.toPlain() }
        JsonNull -> null
        is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull
    }
