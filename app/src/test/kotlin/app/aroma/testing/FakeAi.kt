package app.aroma.testing

import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import java.util.concurrent.CopyOnWriteArrayList

/** An AI that answers as its test tells it to, and keeps what it was asked. */
internal class FakeAi(var answer: suspend (AiRequest) -> Recipe? = { null }) : RecipeAi {
    val requests = CopyOnWriteArrayList<AiRequest>()

    override suspend fun read(request: AiRequest): Recipe? {
        requests += request
        return answer(request)
    }
}
