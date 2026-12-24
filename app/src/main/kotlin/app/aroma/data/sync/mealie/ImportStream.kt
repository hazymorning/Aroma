package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.abortOnCancel
import app.aroma.data.sync.ImportStep
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody

/** Follows what Mealie says while it works on an import, until it names the recipe it made. */
internal suspend fun slugFrom(answer: ResponseBody, cancel: () -> Unit, onStep: (ImportStep) -> Unit): String =
    abortOnCancel(cancel) {
        answer.use {
            var event = ""
            var slug: String? = null
            while (slug == null) {
                val line = answer.source().readUtf8LineStrict()
                ensureActive()
                val value = line.substringAfter(':').trim()
                when (line.substringBefore(':')) {
                    "event" -> event = value
                    "data" -> slug = slugIn(event, value.json(), onStep)
                }
            }
            slug
        }
    }

private fun slugIn(event: String, data: JsonObject, onStep: (ImportStep) -> Unit): String? {
    when (event) {
        "progress" -> data.text("message")?.let(MealieWords::step)?.let(onStep)
        "done" -> return data.text("slug").trimmedOrNull() ?: throw AromaError.ImportFailed()
        "error" -> throw MealieWords.error(data.text("message"))
    }
    return null
}
