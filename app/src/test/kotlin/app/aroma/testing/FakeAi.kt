package app.aroma.testing

import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import java.util.concurrent.CopyOnWriteArrayList

internal class FakeAi(private val answer: suspend (AiRequest) -> Recipe? = { null }) : RecipeAi {
    val requests = CopyOnWriteArrayList<AiRequest>()

    override suspend fun read(request: AiRequest): Recipe? {
        requests += request
        return answer(request)
    }
}
