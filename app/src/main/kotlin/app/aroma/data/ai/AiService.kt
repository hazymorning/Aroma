package app.aroma.data.ai

import app.aroma.data.AromaError.AiFailed.Reason

/** One AI's service, as the settings set it up: it reads recipes, and names the models it offers. */
internal interface AiService : RecipeAi {
    /** The models the service offers, by the names it is asked for them with. */
    suspend fun models(): List<String>

    companion object {
        /** How long a recipe may take to read, photos and all, before the AI counts as not answering. */
        const val TIMEOUT_SECONDS = 180L

        /**
         * What a service's HTTP [status] means where it is no answer. A limit is a rate limit, or credit
         * used up, which some services answer with 402; Anthropic's "overloaded" is its 529. A redirect,
         * which Aroma does not follow with a key, says the address is not quite the service's.
         */
        fun failure(status: Int): Reason =
            when (status) {
                UNAUTHORIZED, FORBIDDEN -> Reason.KeyRejected
                PAYMENT_REQUIRED, TOO_MANY_REQUESTS -> Reason.Limit
                in SERVER_ERRORS -> Reason.Busy
                in CLIENT_ERRORS, in REDIRECTS -> Reason.BadRequest
                else -> Reason.Unreadable
            }

        private const val UNAUTHORIZED = 401
        private const val PAYMENT_REQUIRED = 402
        private const val FORBIDDEN = 403
        private const val TOO_MANY_REQUESTS = 429
        private val REDIRECTS = 300..399
        private val CLIENT_ERRORS = 400..499
        private val SERVER_ERRORS = 500..599
    }
}
