package app.aroma.data.ai

import app.aroma.data.AromaError.AiFailed.Reason
import java.io.Closeable

/** Closed after use, as a service may hold its own connections. */
internal interface AiService :
    RecipeAi,
    Closeable {
    /** Model ids as the API expects them. */
    suspend fun models(): List<String>

    companion object {
        /** Long enough to read a recipe from photos. */
        const val TIMEOUT_SECONDS = 180L

        /**
         * Maps an error status. Some services send 402 for exhausted credit, Anthropic 529 when overloaded,
         * and a redirect (never followed with a key) means a wrong address.
         */
        fun failure(status: Int): Reason =
            when (status) {
                UNAUTHORIZED, FORBIDDEN -> Reason.KeyRejected
                PAYMENT_REQUIRED, TOO_MANY_REQUESTS -> Reason.Limit
                in ServerErrors -> Reason.Busy
                in ClientErrors, in Redirects -> Reason.BadRequest
                else -> Reason.Unreadable
            }

        private const val UNAUTHORIZED = 401
        private const val PAYMENT_REQUIRED = 402
        private const val FORBIDDEN = 403
        private const val TOO_MANY_REQUESTS = 429
        private val Redirects = 300..399
        private val ClientErrors = 400..499
        private val ServerErrors = 500..599
    }
}
