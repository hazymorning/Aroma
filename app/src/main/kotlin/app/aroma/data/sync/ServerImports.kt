package app.aroma.data.sync

import app.aroma.core.model.Recipe
import app.aroma.data.ai.RecipeAi
import app.aroma.data.importer.ImportStep
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * What the server the phone keeps in step with, at [address], reads for it: links the phone finds no
 * recipe in, with the server's own importer, where the user lets it ([links]); and words, links and
 * photos with the AI the server's admin set up ([ai]), photos only where that AI reads them ([aiPhotos]).
 */
data class ServerReading(
    val address: String? = null,
    val links: Boolean = false,
    val ai: Boolean = false,
    val aiPhotos: Boolean = false,
)

/**
 * What the server is asked to read for an import: the page at [url], [text] and [photos], with its AI
 * where [ai] says so, translated into [translateTo] where that is set. Without its AI, it reads the
 * page alone.
 */
data class ServerSource(
    val url: String? = null,
    val text: String = "",
    val photos: List<File> = emptyList(),
    val ai: Boolean = false,
    val translateTo: String? = null,
)

/**
 * Recipes the server reads for the phone. The server keeps every recipe it reads, so its recipe
 * becomes the phone's as it is, linked to it: one recipe on both sides. Whatever the server makes of
 * an import that fails, or is stopped, goes from the server again, as does a draft of its AI.
 */
interface ServerImports {
    /** What the server reads now; nothing while none is connected. */
    val reading: Flow<ServerReading>

    /** Asks the server again what it reads, as after its admin set up an AI. */
    suspend fun check(): ServerReading

    /** Whether the server may read links the phone finds no recipe in. */
    suspend fun setReadLinks(read: Boolean)

    /**
     * Has the server read [source] and keeps its recipe as the phone's recipe [id], told [onStep] by
     * step. Run again for the same [id], as after Android ended the app in the middle, it asks
     * nothing again: it takes the recipe the server made meanwhile, or is still making.
     */
    suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe

    /** The server's AI, to go over recipes the phone has; null while it has none. */
    suspend fun ai(): RecipeAi?
}
