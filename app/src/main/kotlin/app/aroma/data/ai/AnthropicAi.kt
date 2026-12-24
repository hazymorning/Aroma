package app.aroma.data.ai

import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import com.anthropic.client.AnthropicClientAsync
import com.anthropic.client.okhttp.AnthropicOkHttpClientAsync
import com.anthropic.core.JsonValue
import com.anthropic.core.RequestOptions
import com.anthropic.core.jsonMapper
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
import com.anthropic.models.models.ModelInfo
import com.anthropic.models.models.ModelListParams
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import java.io.InterruptedIOException
import java.time.Duration
import kotlin.io.encoding.Base64
import kotlin.jvm.optionals.getOrNull

internal class AnthropicAi(private val setup: AiSetup, key: String) : AiService {
    private val client: AnthropicClientAsync =
        AnthropicOkHttpClientAsync
            .builder()
            .apiKey(key)
            .baseUrl(setup.address)
            .timeout(Duration.ofSeconds(AiService.TIMEOUT_SECONDS))
            .maxRetries(1)
            .openTelemetry(false)
            .build()

    /** The key goes only to the server it was entered for. */
    private val noRedirects = RequestOptions.builder().followRedirects(false).build()

    override suspend fun read(request: AiRequest): Recipe? {
        val schema = JsonValue.fromJsonNode(jsonMapper().readTree(AiRecipeSchema.toString()))
        val output =
            OutputConfig
                .builder()
                .effort(OutputConfig.Effort.LOW)
                .format(JsonOutputFormat.builder().schema(schema).build())
                .build()
        val question =
            MessageCreateParams
                .builder()
                .model(setup.model)
                .maxTokens(MAX_TOKENS)
                .system(AiPrompt.System)
                .outputConfig(output)
                .addUserMessageOfContentBlockParams(request.photos.map(::image) + text(AiPrompt.user(request)))
                .build()
        val answer = answer(question)
        val text = answer.content().mapNotNull { it.text().getOrNull()?.text() }.joinToString("")
        return when (answer.stopReason().getOrNull()) {
            StopReason.END_TURN -> AiRecipe.read(text)
            StopReason.REFUSAL -> throw AromaError.AiFailed(Reason.Refused)
            else -> throw AromaError.AiFailed(Reason.Unreadable)
        }
    }

    override suspend fun models(): List<String> =
        call {
            client
                .models()
                .list(ModelListParams.builder().limit(1000).build(), noRedirects)
                .await()
                .data()
                .filter(::readsRecipes)
                .map { it.id() }
        }

    override fun close() = client.close()

    private fun text(text: String) = ContentBlockParam.ofText(TextBlockParam.builder().text(text).build())

    private fun image(photo: ByteArray): ContentBlockParam {
        val source =
            Base64ImageSource
                .builder()
                .data(Base64.encode(photo))
                .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                .build()
        return ContentBlockParam.ofImage(ImageBlockParam.builder().source(source).build())
    }

    /** A model that can't answer the way Aroma asks would fail at every import. */
    private fun readsRecipes(model: ModelInfo): Boolean {
        val able = model.capabilities().getOrNull() ?: return true
        return able.effort().low().supported() && able.structuredOutputs().supported()
    }

    private suspend fun answer(question: MessageCreateParams): Message =
        call {
            val message = MessageAccumulator.create()
            val stream = client.messages().createStreaming(question, noRedirects)
            try {
                stream.subscribe { message.accumulate(it) }.onCompleteFuture().await()
            } finally {
                stream.close()
            }
            message.message()
        }

    private suspend fun <T> call(block: suspend () -> T): T =
        try {
            block()
        } catch (error: RuntimeException) {
            currentCoroutineContext().ensureActive()
            throw when (error) {
                is SseException -> AromaError.AiFailed(Reason.Busy, error)
                is AnthropicServiceException -> AromaError.AiFailed(AiService.failure(error.statusCode()), error)
                is AnthropicIoException if error.cause is InterruptedIOException -> AromaError.AiFailed(Reason.NoAnswer, error)
                is AnthropicIoException -> AromaError.Offline(error)
                is AnthropicException, is IllegalStateException -> AromaError.AiFailed(Reason.Unreadable, error)
                else -> error
            }
        }

    private companion object {
        const val MAX_TOKENS = 16_000L
    }
}
