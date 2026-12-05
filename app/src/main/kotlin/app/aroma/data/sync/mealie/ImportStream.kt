package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody
import okio.BufferedSource
import java.io.EOFException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Parses Mealie's import event stream: `progress` events, then `done` with the slug or `error`. */
internal object ImportStream {
    private val ErrorCodes = setOf("BAD_RECIPE_DATA", "NO_RECIPE_DATA", "Recipe creation failed")
    private const val UNREACHABLE = "CONNECTION_ERROR"

    /** A blocking socket read ignores coroutine cancellation, so [cancel] aborts the call to end it. */
    suspend fun slugFrom(body: ResponseBody, onProgress: (String) -> Unit, cancel: () -> Unit): String =
        withContext(Dispatchers.IO) {
            body.use { response ->
                coroutineScope {
                    val reading =
                        async {
                            try {
                                read(response.source(), onProgress)
                            } catch (failure: IOException) {
                                // Aborting the call fails the read; rethrow the cancellation instead.
                                ensureActive()
                                throw failure
                            }
                        }
                    try {
                        reading.await()
                    } catch (cancelled: CancellationException) {
                        cancel()
                        throw cancelled
                    }
                }
            }
        }

    private fun CoroutineScope.read(source: BufferedSource, onProgress: (String) -> Unit): String {
        var event = ""
        val data = StringBuilder()
        while (true) {
            val line = source.readUtf8Line() ?: break
            // No progress after cancellation.
            ensureActive()
            when {
                line.isEmpty() -> {
                    handle(event, data.toString(), onProgress)?.let { return it }
                    event = ""
                    data.clear()
                }

                line.startsWith("event:") -> {
                    event = line.substringAfter(':').trim()
                }

                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.substringAfter(':').removePrefix(" "))
                }
            }
        }
        // Mealie always ends with done or error, so an earlier end means the connection dropped.
        return handle(event, data.toString(), onProgress) ?: throw AromaError.Offline(EOFException("Import stream ended early"))
    }

    /** Returns the slug once the import is done, throws on an error event and returns null otherwise. */
    private fun handle(event: String, data: String, onProgress: (String) -> Unit): String? {
        if (data.isEmpty()) return null
        val payload = MealieJson.parseToJsonElement(data).jsonObject
        return when (event) {
            "progress" -> {
                payload.text("message")?.let(onProgress)
                null
            }

            "done" -> {
                payload.text("slug") ?: throw AromaError.ImportFailed()
            }

            "error" -> {
                val message = payload.text("message")
                throw when (message) {
                    UNREACHABLE -> AromaError.ImportFailed(AromaError.ImportFailed.Reason.PageUnreachable)

                    null, in ErrorCodes -> AromaError.ImportFailed()

                    // Known messages get Aroma's own text; others show Mealie's.
                    else -> MealieWords.error(message) ?: AromaError.ImportFailed(detail = message)
                }
            }

            else -> {
                null
            }
        }
    }

    private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}
