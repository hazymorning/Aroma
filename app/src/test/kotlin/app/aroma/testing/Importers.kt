package app.aroma.testing

import app.aroma.core.model.Recipe
import app.aroma.data.ai.RecipeAi
import app.aroma.data.importer.ImportStep
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.ServerSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import java.util.concurrent.CopyOnWriteArrayList

/** The browser a test's requests name themselves after. */
internal const val TEST_BROWSER = "Test browser"

/**
 * The importer of [this] data: it reaches the web through [client], reads with [ai] where a test gives
 * one, and at [server], with its AI where [aiAtServer] says so.
 */
internal fun LocalData.importer(
    client: OkHttpClient = OkHttpClient(),
    ai: RecipeAi? = null,
    server: ServerImports = NoServer,
    aiAtServer: Boolean = false,
): RecipeImporter =
    RecipeImporter(
        recipes,
        organizers,
        photos,
        pages = WebPages(client) { TEST_BROWSER },
        posts = SocialPosts(client) { TEST_BROWSER },
        ai = { ai },
        server = server,
        aiAtServer = { aiAtServer },
        untitled = { "Rezept" },
    )

/** No server to keep in step with: it reads nothing. */
internal object NoServer : ServerImports {
    override val reading: Flow<ServerReading> = flowOf(ServerReading())

    override suspend fun check(): ServerReading = ServerReading()

    override suspend fun setReadLinks(read: Boolean) = Unit

    override suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe =
        throw AssertionError("Nothing is read at a server that is not there")

    override suspend fun ai(): RecipeAi? = null
}

/**
 * A server that reads as [reads] says and keeps what it reads among [data]'s recipes, as [makes] it of
 * what it is asked; what it was asked, in order.
 */
internal class RecordingServer(
    private val data: LocalData,
    private val reads: ServerReading = ServerReading("https://mealie.test", links = true, ai = true, aiPhotos = true),
    private val makes: (ServerSource) -> Recipe = { Recipe(id = "", name = "Vom Server") },
) : ServerImports {
    val asked = CopyOnWriteArrayList<ServerSource>()

    override val reading: Flow<ServerReading> = flowOf(reads)

    override suspend fun check(): ServerReading = reads

    override suspend fun setReadLinks(read: Boolean) = Unit

    override suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe {
        asked += source
        onStep(ImportStep.ToServer)
        data.recipes.add(makes(source), id)
        return data.recipes.get(id)!!
    }

    override suspend fun ai(): RecipeAi? = null
}
