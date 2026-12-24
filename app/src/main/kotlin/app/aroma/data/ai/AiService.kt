package app.aroma.data.ai

import app.aroma.data.AromaError.AiFailed.Reason
import java.io.Closeable

internal interface AiService :
    RecipeAi,
    Closeable {
    suspend fun models(): List<String>

    companion object {
        /** Reading a recipe from photos can take minutes. */
        const val TIMEOUT_SECONDS = 180L

        fun failure(status: Int): Reason =
            when (status) {
                401, 403 -> Reason.KeyRejected
                402, 429 -> Reason.Limit
                in 300..499 -> Reason.BadRequest
                in 500..599 -> Reason.Busy
                else -> Reason.Unreadable
            }
    }
}
