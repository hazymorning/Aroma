package app.aroma.data.sync

import app.aroma.core.model.Recipe
import app.aroma.data.ai.RecipeAi
import app.aroma.data.importer.ImportStep
import kotlinx.coroutines.flow.Flow
import java.io.File

/** Import options of the server at [address]; [links] covers links the phone finds no recipe in. */
data class ServerReading(
    val address: String? = null,
    val links: Boolean = false,
    val ai: Boolean = false,
    val aiPhotos: Boolean = false,
)

/** Input for a server import; without [ai], only the page at [url] is read. */
data class ServerSource(
    val url: String? = null,
    val text: String = "",
    val photos: List<File> = emptyList(),
    val ai: Boolean = false,
    val translateTo: String? = null,
)

/**
 * Imports done by the server. The server keeps every recipe it imports, so the result is linked rather than copied;
 * leftovers of failed or stopped imports and AI drafts are deleted there.
 */
interface ServerImports {
    /** All options off while no server is connected. */
    val reading: Flow<ServerReading>

    /** Re-reads the options, e.g. after the admin set up an AI. */
    suspend fun check(): ServerReading

    /** Lets the server import links the phone finds no recipe in. */
    suspend fun setReadLinks(read: Boolean)

    /**
     * Imports [source] on the server as the phone's recipe [id]. Repeated for the same [id], e.g. after process death,
     * it sends no new request and takes the recipe the server made or is still making.
     */
    suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe

    /** The server's AI for reworking local recipes; null if none is set up. */
    suspend fun ai(): RecipeAi?
}
