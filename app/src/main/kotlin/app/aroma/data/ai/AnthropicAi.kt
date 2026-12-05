package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.RequestOptions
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

/** Claude at [setup]'s address only; structured output holds it to [AiRecipe.Schema]. */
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
            // No request tracing, even if another library installed a tracer.
            .openTelemetry(false)
            .build()
    }

    /** No redirects: the key goes only to the address it was entered for, as [AiService] promises. */
    private val noRedirects = RequestOptions.builder().followRedirects(false).build()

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
                        // Extraction needs accuracy, not deep reasoning.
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
                .list(noRedirects)
                .data()
                .map { it.id() }
        }

    /**
     * Streams, since mobile networks may drop a connection that is idle for minutes. Cancelling the
     * coroutine closes the stream to abort the request.
     */
    private suspend fun create(params: MessageCreateParams): Message =
        coroutineScope {
            val stream = call { client.messages().createStreaming(params, noRedirects) }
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

    /** Runs [block] on IO, mapping SDK errors to [AromaError] but letting cancellation through. */
    private suspend fun <T> call(block: () -> T): T =
        try {
            runInterruptible(Dispatchers.IO, block)
        } catch (error: SseException) {
            // Errors mid-stream come from the service, e.g. when it is overloaded.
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
            // Thrown when the stream ends before the message is complete.
            currentCoroutineContext().ensureActive()
            throw AromaError.AiFailed(Reason.Unreadable, error)
        }

    private fun schema(): JsonOutputFormat.Schema {
        val builder = JsonOutputFormat.Schema.builder()
        AiRecipe.Schema.forEach { (name, value) -> builder.putAdditionalProperty(name, JsonValue.from(value.toPlain())) }
        return builder.build()
    }

    private companion object {
        /** Fits the longest recipe plus any thinking. */
        const val MAX_TOKENS = 16_000L
        const val RETRIES = 1
    }
}

/** Plain maps, lists and primitives, the form the SDK accepts for arbitrary JSON. */
private fun JsonElement.toPlain(): Any? =
    when (this) {
        is JsonObject -> mapValues { it.value.toPlain() }
        is JsonArray -> map { it.toPlain() }
        JsonNull -> null
        is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull
    }
