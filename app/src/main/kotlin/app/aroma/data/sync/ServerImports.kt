package app.aroma.data.sync

import app.aroma.core.model.Recipe
import app.aroma.data.ai.RecipeAi
import app.aroma.data.ai.ServerReading
import kotlinx.coroutines.flow.Flow
import java.io.File

/** Without [ai], the server only looks for a recipe on the page at [url]. */
class ServerSource(
    val url: String?,
    val text: String,
    val photos: List<File>,
    val ai: Boolean,
    val translateTo: String?,
)

/**
 * Imports the server reads for the phone. It keeps each recipe it reads, so both have it from then on. What a stopped
 * import or a draft of its AI leaves there is deleted.
 */
interface ServerImports {
    /** Nothing while no server is connected. */
    val reading: Flow<ServerReading>

    /** Asks the server again, as it may have an AI by now. */
    suspend fun check(): ServerReading

    /** Whether the server may read links the phone finds no recipe in. */
    suspend fun setReadLinks(read: Boolean)

    /**
     * Makes [source] the phone's recipe [id]. If Android ended the app meanwhile, a second import of the same [id] takes
     * the recipe the server already made or is still making.
     */
    suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe

    /** The server's AI, if it has one. It also reworks the phone's recipes. */
    suspend fun ai(): RecipeAi?
}

enum class ImportStep {
    ReadingPost,

    /** The server reads and stores the recipe. */
    ToServer,
    LoadingPage,
    ReadingRecipe,
    ReadingPhotos,
    Translating,
    Saving,
    AddingPhoto,
}
