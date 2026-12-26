package app.aroma.testing

import app.aroma.core.model.Recipe
import app.aroma.data.ai.RecipeAi
import app.aroma.data.ai.ServerReading
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerSource
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient

internal fun LocalData.importer(
    client: OkHttpClient = OkHttpClient(),
    ai: RecipeAi? = null,
    server: ServerImports = UnaskedServer(),
): RecipeImporter =
    RecipeImporter(
        recipes,
        organizers,
        photos,
        pages = WebPages(client) { "Browser" },
        posts = SocialPosts(client, "Aroma") { "Browser" },
        ai = { ai },
        server = server,
        aiAtServer = { false },
        untitled = { "Rezept" },
    )

internal class UnaskedServer(private val options: ServerReading = ServerReading()) : ServerImports {
    override val reading = flowOf(options)

    override suspend fun check() = options

    override suspend fun setReadLinks(read: Boolean) = Unit

    override suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe =
        throw AssertionError("The server was asked for $source")

    override suspend fun ai(): RecipeAi? = null
}
