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
 * Imports recipes into the phone's own collection. Each source finds a recipe in what it was given;
 * then every recipe is tidied the same way, gets its photo and is saved, once, in one go.
 *
 * A web page describes its recipe for search engines, which is read as it is. A text is read as a
 * recipe written down, and a social media post shows its recipe only in its caption, which is read as
 * a text. With AI, as the request asks for it, the AI reads the text, the page or photos instead, and
 * translates in the same go; photos only an AI can read. The AI files the recipe under the categories
 * and tags of [organizers] where they fit. [untitled] names a recipe whose text starts straight with
 * its ingredients.
 *
 * The [server] the phone keeps in step with reads at the server: with its AI, where that is the AI the
 * user chose ([aiAtServer]), and links the phone finds no recipe in, where the user lets it. Its recipe
 * is the server's too, as the server made it.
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
    /**
     * Imports [request] as the recipe [id], told [onStep] by step, and returns it. Run again for the
     * same [id], as after Android ended the app in the middle, it finds the recipe a run before it
     * saved rather than saving it twice.
     */
    suspend fun import(id: String, request: ImportRequest, onStep: (ImportStep) -> Unit): Recipe {
        recipes.get(id)?.let { return it }
        val wanted = request.useAi || request.photos.isNotEmpty() || request.translateTo != null
        if (wanted && aiAtServer()) return atServer(id, request, withAi = true, onStep)
        val reader = if (wanted) ai()?.let { Reader(it, request.translateTo, organizers.organizers().first()) } else null
        val found =
            try {
                find(request, reader, onStep)
            } catch (failure: AromaError.ImportFailed) {
                if (!serverReads(request, failure)) throw failure
                return readAtServer(id, request, failure, onStep)
            }
        // A recipe read without the AI is translated by it on its own.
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
                // The recipe is complete without its photo, should it not come.
                pages.photo(url)?.let { photos.save(it) }
            }
        onStep(ImportStep.Saving)
        recipes.add(tidy(recipe, request.url).copy(photo = photo), id = id)
        return recipes.get(id) ?: throw AromaError.NotFound()
    }

    private suspend fun find(request: ImportRequest, reader: Reader?, onStep: (ImportStep) -> Unit): Found {
        if (request.photos.isNotEmpty()) {
            reader ?: throw AromaError.AiFailed(AromaError.AiFailed.Reason.Off)
            onStep(ImportStep.ReadingPhotos)
            val pictures = withContext(Dispatchers.IO) { request.photos.mapNotNull { runCatching { it.readBytes() }.getOrNull() } }
            val recipe = reader.read(AiRequest(text = request.text, photos = pictures, source = request.url.ifBlank { null }))
            return Found(recipe ?: throw AromaError.ImportFailed(Reason.NoRecipeInPhotos), byAi = true)
        }
        // A link or a text is read by the AI only where the user asked for it, not just for translating.
        val reading = reader?.takeIf { request.useAi }
        // Text pasted with a link is the recipe; the link is only where it is from.
        if (request.text.isNotBlank()) return fromText(request.text, request.url, reading, onStep)
        if (SocialPosts.isPost(request.url)) {
            onStep(ImportStep.ReadingPost)
            val post = posts.read(request.url) ?: throw AromaError.ImportFailed(Reason.PostUnreadable)
            return fromText(post.caption, request.url, reading, onStep).copy(photoUrl = post.image)
        }
        onStep(ImportStep.LoadingPage)
        val page = pages.page(request.url) ?: throw AromaError.ImportFailed(Reason.PageUnreachable)
        onStep(ImportStep.ReadingRecipe)
        val described = withContext(Dispatchers.Default) { WebRecipes.find(page) }
        if (reading == null) return described?.let { Found(it.recipe, it.photoUrl) } ?: throw AromaError.ImportFailed(Reason.NoRecipe)
        // The AI reads the page's words, along with what the page describes where it does.
        val text = withContext(Dispatchers.Default) { WebRecipes.text(page) }
        val read = reading.read(AiRequest(text = text, recipe = described?.recipe, source = page.address))
        return when {
            read != null -> Found(read.copy(sourceUrl = described?.recipe?.sourceUrl ?: page.address), described?.photoUrl, byAi = true)
            described != null -> Found(described.recipe, described.photoUrl)
            else -> throw AromaError.ImportFailed(Reason.NoRecipe)
        }
    }

    /** The recipe [text] holds: read by the AI where there is one to ask, else as Aroma reads a recipe written down. */
    private suspend fun fromText(text: String, source: String, reader: Reader?, onStep: (ImportStep) -> Unit): Found {
        if (reader != null) {
            onStep(ImportStep.ReadingRecipe)
            reader.read(AiRequest(text = text, source = source.ifBlank { null }))?.let { return Found(it, byAi = true) }
        }
        return Found(recipeFromText(text, untitled()))
    }

    /**
     * Has the server read [request], with its AI where [withAi] says so, as the recipe [id]: a post's
     * caption, read on the phone, as a post shows the server just its sign-in page. The recipe is kept
     * tidy, with the post's photo where the server found none.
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

    /**
     * The server's recipe of the link in [request], which the phone found no recipe at, as [failure]
     * says. Where the server cannot say why it found none either, as when it is out of reach, what the
     * phone found is what the user is told.
     */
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

    /** Whether the server reads [request] where the phone found [failure]: a link alone, which it may read. */
    private suspend fun serverReads(request: ImportRequest, failure: AromaError.ImportFailed): Boolean =
        failure.reason in ServerReads &&
            request.text.isBlank() &&
            request.photos.isEmpty() &&
            WebLink.matches(request.url.trim()) &&
            server.reading.first().links

    /** A recipe as a source gave it: where its photo is, and whether the AI read it, translated where asked. */
    private data class Found(val recipe: Recipe, val photoUrl: String? = null, val byAi: Boolean = false)

    /** The AI as an import asks it: in the language to translate into, filing under the categories and tags there are. */
    private class Reader(private val ai: RecipeAi, private val language: String?, private val known: Organizers) {
        suspend fun read(request: AiRequest): Recipe? =
            ai.read(
                request.copy(
                    language = language,
                    categories = known.categories.map { it.name },
                    tags = known.tags.map { it.name },
                ),
            )
    }
}

/**
 * [recipe] as Aroma keeps every recipe that comes from elsewhere: without emoji, which hide an amount
 * from scaling, and without stray spaces, with [source] as its link where it has none of its own.
 */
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

/** [text] on one line, without emoji, its spaces one at a time. */
internal fun oneLine(text: String): String = text.withoutPictographs().replace(Spaces, " ").trim()

/** [text] without emoji, each line without stray spaces, and never more than one empty line in a row. */
internal fun paragraphs(text: String): String =
    text
        .withoutPictographs()
        .replace("\r\n", "\n")
        .lines()
        .map { it.replace(LineSpaces, " ").trim() }
        .joinToString("\n")
        .replace(EmptyLines, "\n\n")
        .trim()

/** What the phone finds of a link that the server may read better: no recipe, a page it could not load, or a post it could not read. */
private val ServerReads = setOf(Reason.NoRecipe, Reason.PageUnreachable, Reason.PostUnreadable)

private val WebLink = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

private val Spaces = Regex("""\s+""")
private val LineSpaces = Regex("""[^\S\n]+""")
private val EmptyLines = Regex("""\n{3,}""")
