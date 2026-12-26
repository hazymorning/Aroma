package app.aroma.data.importer

import app.aroma.core.format.SharedLink
import app.aroma.core.format.onOneLine
import app.aroma.core.format.onTidyLines
import app.aroma.core.format.webLinkOrNull
import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Organizer
import app.aroma.core.model.Organizers
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.attempt
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.ImportStep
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
    /** Asked again for the same [id], after Android ended the app, it returns the recipe already saved. */
    suspend fun import(id: String, request: ImportRequest, onStep: (ImportStep) -> Unit): Recipe {
        recipes.get(id)?.let { return it }
        val wantsAi = request.useAi || request.photos.isNotEmpty() || request.translateTo != null
        if (wantsAi && aiAtServer()) return atServer(id, request, withAi = true, onStep)
        val reader = if (wantsAi) ai()?.let { AiReader(it, request.translateTo, organizers.organizers().first()) } else null
        val found =
            try {
                find(request, reader, onStep)
            } catch (failure: AromaError.ImportFailed) {
                if (!serverReads(request, failure)) throw failure
                return readAtServer(id, request, failure, onStep)
            }
        if (found.recipe.isTooLong) throw AromaError.ImportFailed(Reason.NoRecipe)
        val recipe =
            if (reader == null || request.translateTo == null || found.byAi) {
                found.recipe
            } else {
                onStep(ImportStep.Translating)
                reader.read(AiRequest(recipe = found.recipe)) ?: found.recipe
            }
        val photo = found.photoUrl?.let { photo(it, onStep) }
        onStep(ImportStep.Saving)
        recipes.add(tidy(recipe, request.url).copy(photo = photo), id = id)
        return recipes.get(id) ?: throw AromaError.NotFound()
    }

    private suspend fun find(request: ImportRequest, reader: AiReader?, onStep: (ImportStep) -> Unit): FoundRecipe {
        if (request.photos.isNotEmpty()) {
            reader ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off)
            onStep(ImportStep.ReadingPhotos)
            val pictures = request.photos.readPictures()
            val recipe = reader.read(AiRequest(text = request.text, photos = pictures, source = request.url.ifBlank { null }))
            return FoundRecipe(recipe ?: throw AromaError.ImportFailed(Reason.NoRecipeInPhotos), byAi = true)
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
        return fromPage(page, reading) ?: throw AromaError.ImportFailed(Reason.NoRecipe)
    }

    /** A text that the AI finds no recipe in is read line by line, as without AI. */
    private suspend fun fromText(text: String, source: String, reader: AiReader?, onStep: (ImportStep) -> Unit): FoundRecipe {
        if (reader != null) {
            onStep(ImportStep.ReadingRecipe)
            reader.read(AiRequest(text = text, source = source.ifBlank { null }))?.let { return FoundRecipe(it, byAi = true) }
        }
        return FoundRecipe(recipeFromText(text, untitled()))
    }

    /** The AI gets the page's text and the recipe that the page describes. */
    private suspend fun fromPage(page: WebPage, reader: AiReader?): FoundRecipe? {
        if (reader == null) return withContext(Dispatchers.Default) { WebRecipes.find(page) }
        val (described, text) = withContext(Dispatchers.Default) { WebRecipes.findWithText(page) }
        val recipe = described?.recipe?.takeUnless { it.isTooLong }
        val read = reader.read(AiRequest(text = text, recipe = recipe, source = page.address)) ?: return described
        return FoundRecipe(read, described?.photoUrl, byAi = true)
    }

    /** A photo that can't be loaded or saved does not stop the import. */
    private suspend fun photo(url: String, onStep: (ImportStep) -> Unit): Photo? {
        onStep(ImportStep.AddingPhoto)
        return pages.photo(url)?.let { attempt { photos.save(it) }.getOrNull() }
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
                posts.read(link)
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
        val photo = made.photo ?: post?.image?.let { photo(it, onStep) }
        val tidied = tidy(made, request.url).copy(photo = photo)
        if (tidied != made) recipes.update(tidied)
        return recipes.get(made.id) ?: throw AromaError.NotFound()
    }

    /** Where the server fails for a reason of its own, the cook learns why the phone could not read the link. */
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
            request.url.isNotBlank() &&
            request.text.isBlank() &&
            request.photos.isEmpty() &&
            server.reading.first().links
}

/**
 * Names the wanted language and the user's categories and tags in every request to the AI.
 * The answer has neither link nor nutrition, and times only in minutes, so what it lacks stays as the source has it.
 */
internal class AiReader(private val ai: RecipeAi, private val language: String?, private val known: Organizers) {
    suspend fun read(request: AiRequest): Recipe? {
        val complete = request.copy(language = language, categories = known.categories.names(), tags = known.tags.names())
        val answer = ai.read(complete) ?: return null
        val source = request.recipe
        return answer.copy(
            sourceUrl = source?.sourceUrl ?: request.source,
            prepTime = answer.prepTime ?: source?.prepTime,
            cookTime = answer.cookTime ?: source?.cookTime,
            totalTime = answer.totalTime ?: source?.totalTime,
            nutrition = source?.nutrition.orEmpty(),
        )
    }

    private fun List<Organizer>.names() = map { it.name }
}

/** Strips emoji, which hide amounts from scaling, and stray whitespace; [source] fills a missing link. */
internal fun tidy(recipe: Recipe, source: String): Recipe =
    recipe.copy(
        name = oneLine(recipe.name),
        description = paragraphs(recipe.description),
        yieldText = recipe.yieldText?.let(::oneLineOrNull),
        sourceUrl = (recipe.sourceUrl ?: source.webLinkOrNull())?.let(SharedLink::clean),
        ingredients =
            recipe.ingredients
                .map { it.copy(section = it.section?.let(::oneLineOrNull), note = oneLine(it.note)) }
                .filter { it.isParsed || it.note.isNotEmpty() },
        steps =
            recipe.steps
                .map { it.copy(title = it.title?.let(::oneLineOrNull), text = paragraphs(it.text)) }
                .filter { it.text.isNotEmpty() },
        notes =
            recipe.notes
                .map { it.copy(title = oneLine(it.title), text = paragraphs(it.text)) }
                .filter { it.title.isNotEmpty() || it.text.isNotEmpty() },
        categories = tidy(recipe.categories),
        tags = tidy(recipe.tags),
        tools = tidy(recipe.tools),
    )

private fun tidy(organizers: List<Organizer>): List<Organizer> =
    organizers.map { it.copy(name = oneLine(it.name)) }.filter { it.name.isNotEmpty() }

private fun oneLine(text: String): String = text.withoutPictographs().onOneLine()

private fun oneLineOrNull(text: String): String? = oneLine(text).ifEmpty { null }

private fun paragraphs(text: String): String = text.withoutPictographs().onTidyLines()

private val Recipe.isTooLong: Boolean get() = toString().length > MAX_RECIPE

/** Far more letters than any recipe has. A page that claims a longer one has none, and the AI never gets it, as the cook pays for that. */
internal const val MAX_RECIPE = 100_000

/** Failures the server may succeed on. */
private val ServerReads = setOf(Reason.NoRecipe, Reason.PageUnreachable, Reason.PostUnreadable)
