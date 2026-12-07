package app.aroma.data.importer

import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Organizers
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Reads pages from their schema.org data and texts or post captions as plain text, or any source with the AI.
 * The sync [server] imports instead when its AI is chosen ([aiAtServer]) and may retry links that failed here.
 */
class RecipeImporter(
    private val recipes: RecipeRepository,
    private val organizers: OrganizerRepository,
    private val photos: PhotoStore,
    private val pages: WebPages,
    private val posts: SocialPosts,
    private val ai: suspend () -> RecipeAi?,
    private val server: ServerImports,
    private val aiAtServer: suspend () -> Boolean,
    private val untitled: () -> String,
) {
    /** Idempotent per [id]: a rerun after the process was killed returns the recipe already saved. */
    suspend fun import(id: String, request: ImportRequest, onStep: (ImportStep) -> Unit): Recipe {
        recipes.get(id)?.let { return it }
        val wanted = request.useAi || request.photos.isNotEmpty() || request.translateTo != null
        if (wanted && aiAtServer()) return atServer(id, request, withAi = true, onStep)
        val reader = if (wanted) ai()?.let { AiReader(it, request.translateTo, organizers.organizers().first()) } else null
        val found =
            try {
                find(request, reader, onStep)
            } catch (failure: AromaError.ImportFailed) {
                if (!serverReads(request, failure)) throw failure
                return readAtServer(id, request, failure, onStep)
            }
        // A recipe parsed without the AI still needs a separate translation pass.
        val recipe =
            if (reader != null && request.translateTo != null && !found.byAi) {
                onStep(ImportStep.Translating)
                reader.read(AiRequest(recipe = found.recipe)) ?: found.recipe
            } else {
                found.recipe
            }
        val photo =
            found.photoUrl?.let { url ->
                onStep(ImportStep.AddingPhoto)
                // A failed photo download does not fail the import.
                pages.photo(url)?.let { photos.save(it) }
            }
        onStep(ImportStep.Saving)
        recipes.add(tidy(recipe, request.url).copy(photo = photo), id = id)
        return recipes.get(id) ?: throw AromaError.NotFound()
    }

    private suspend fun find(request: ImportRequest, reader: AiReader?, onStep: (ImportStep) -> Unit): Found {
        if (request.photos.isNotEmpty()) {
            reader ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off)
            onStep(ImportStep.ReadingPhotos)
            val pictures = withContext(Dispatchers.IO) { request.photos.mapNotNull { runCatching { it.readBytes() }.getOrNull() } }
            val recipe = reader.read(AiRequest(text = request.text, photos = pictures, source = request.url.ifBlank { null }))
            return Found(recipe ?: throw AromaError.ImportFailed(Reason.NoRecipeInPhotos), byAi = true)
        }
        // The AI reads the source only if asked; a request to translate alone does not imply it.
        val reading = reader?.takeIf { request.useAi }
        // Pasted text wins over the link, which then only serves as the source.
        if (request.text.isNotBlank()) return fromText(request.text, request.url, reading, onStep)
        if (SocialPosts.isPost(request.url)) {
            onStep(ImportStep.ReadingPost)
            val post = posts.read(request.url) ?: throw AromaError.ImportFailed(Reason.PostUnreadable)
            return fromText(post.caption, request.url, reading, onStep).copy(photoUrl = post.image)
        }
        onStep(ImportStep.LoadingPage)
        val page = pages.page(request.url) ?: throw AromaError.ImportFailed(Reason.PageUnreachable)
        onStep(ImportStep.ReadingRecipe)
        if (reading == null) {
            val described = withContext(Dispatchers.Default) { WebRecipes.find(page) } ?: throw AromaError.ImportFailed(Reason.NoRecipe)
            return Found(described.recipe, described.photoUrl)
        }
        // Give the AI the page text plus any schema.org recipe found on it.
        val (described, text) = withContext(Dispatchers.Default) { WebRecipes.findWithText(page) }
        val read = reading.read(AiRequest(text = text, recipe = described?.recipe, source = page.address))
        return when {
            read != null -> Found(read.copy(sourceUrl = described?.recipe?.sourceUrl ?: page.address), described?.photoUrl, byAi = true)
            described != null -> Found(described.recipe, described.photoUrl)
            else -> throw AromaError.ImportFailed(Reason.NoRecipe)
        }
    }

    /** Uses the AI when given, falling back to the plain-text parser. */
    private suspend fun fromText(text: String, source: String, reader: AiReader?, onStep: (ImportStep) -> Unit): Found {
        if (reader != null) {
            onStep(ImportStep.ReadingRecipe)
            reader.read(AiRequest(text = text, source = source.ifBlank { null }))?.let { return Found(it, byAi = true) }
        }
        return Found(recipeFromText(text, untitled()))
    }

    /**
     * Imports via the server. Posts are read on the phone and sent as text, since the server only gets a
     * sign-in page; the post's photo is used if the server found none.
     */
    private suspend fun atServer(id: String, request: ImportRequest, withAi: Boolean, onStep: (ImportStep) -> Unit): Recipe {
        val link = request.url.trim().ifEmpty { null }
        val post =
            if (withAi && request.text.isBlank() && link != null && SocialPosts.isPost(link)) {
                onStep(ImportStep.ReadingPost)
                posts.read(link)?.takeIf { it.caption.isNotBlank() }
            } else {
                null
            }
        val source =
            ServerSource(
                url = link.takeIf { post == null },
                text = post?.caption ?: request.text,
                photos = request.photos,
                ai = withAi,
                translateTo = request.translateTo,
            )
        val made = server.import(id, source, onStep)
        val photo =
            post?.image?.takeIf { made.photo == null }?.let { url ->
                onStep(ImportStep.AddingPhoto)
                pages.photo(url)?.let { photos.save(it) }
            }
        val tidied = tidy(made, request.url).let { if (photo != null) it.copy(photo = photo) else it }
        if (tidied != made) recipes.update(tidied)
        return recipes.get(made.id) ?: throw AromaError.NotFound()
    }

    /** Retries at the server; errors there other than an import failure report the phone's [failure]. */
    private suspend fun readAtServer(
        id: String,
        request: ImportRequest,
        failure: AromaError.ImportFailed,
        onStep: (ImportStep) -> Unit,
    ): Recipe =
        try {
            atServer(id, request, withAi = false, onStep)
        } catch (atServer: AromaError) {
            throw atServer as? AromaError.ImportFailed ?: failure
        }

    /** Only a bare link qualifies, and only if the user lets the server read links. */
    private suspend fun serverReads(request: ImportRequest, failure: AromaError.ImportFailed): Boolean =
        request.serverMayRead &&
            failure.reason in ServerReads &&
            request.text.isBlank() &&
            request.photos.isEmpty() &&
            WebLink.matches(request.url.trim()) &&
            server.reading.first().links

    /** [byAi] means the AI already translated it where asked. */
    private data class Found(val recipe: Recipe, val photoUrl: String? = null, val byAi: Boolean = false)
}

/** Adds the target language and the known categories and tags to every AI request. */
internal class AiReader(private val ai: RecipeAi, private val language: String?, private val known: Organizers) {
    suspend fun read(request: AiRequest): Recipe? =
        ai.read(
            request.copy(
                language = language,
                categories = known.categories.map { it.name },
                tags = known.tags.map { it.name },
            ),
        )
}

/** Strips emoji, which hide amounts from scaling, and stray whitespace; [source] fills a missing link. */
internal fun tidy(recipe: Recipe, source: String): Recipe =
    recipe.copy(
        name = oneLine(recipe.name),
        description = paragraphs(recipe.description),
        yieldText = recipe.yieldText?.let(::oneLine)?.ifEmpty { null },
        sourceUrl = recipe.sourceUrl ?: source.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") },
        ingredients =
            recipe.ingredients
                .map { it.copy(section = it.section?.let(::oneLine)?.ifEmpty { null }, note = oneLine(it.note)) }
                .filter { it.isParsed || it.note.isNotEmpty() },
        steps =
            recipe.steps
                .map { it.copy(title = it.title?.let(::oneLine)?.ifEmpty { null }, text = paragraphs(it.text)) }
                .filter { it.text.isNotEmpty() },
        notes =
            recipe.notes
                .map { it.copy(title = oneLine(it.title), text = paragraphs(it.text)) }
                .filter { it.title.isNotEmpty() || it.text.isNotEmpty() },
        categories = recipe.categories.map { it.copy(name = oneLine(it.name)) }.filter { it.name.isNotEmpty() },
        tags = recipe.tags.map { it.copy(name = oneLine(it.name)) }.filter { it.name.isNotEmpty() },
        tools = recipe.tools.map { it.copy(name = oneLine(it.name)) }.filter { it.name.isNotEmpty() },
    )

/** Single line without emoji, whitespace collapsed. */
internal fun oneLine(text: String): String = text.withoutPictographs().replace(Spaces, " ").trim()

/** Strips emoji, trims each line and keeps at most one blank line in a row. */
internal fun paragraphs(text: String): String =
    text
        .withoutPictographs()
        .replace("\r\n", "\n")
        .lines()
        .map { it.replace(LineSpaces, " ").trim() }
        .joinToString("\n")
        .replace(EmptyLines, "\n\n")
        .trim()

/** Failures the server may succeed on. */
private val ServerReads = setOf(Reason.NoRecipe, Reason.PageUnreachable, Reason.PostUnreadable)

private val WebLink = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

private val Spaces = Regex("""\s+""")
private val LineSpaces = Regex("""[^\S\n]+""")
private val EmptyLines = Regex("""\n{3,}""")
