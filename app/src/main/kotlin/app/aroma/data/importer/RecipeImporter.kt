package app.aroma.data.importer

import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository

/**
 * Imports recipes into the phone's own collection. Each source finds a recipe in what it was given;
 * then every recipe is tidied the same way, gets its photo and is saved, once, in one go.
 *
 * A text is read as a recipe written down. A social media post shows its recipe only in its caption,
 * which the phone reads from the post and then reads as a text. [untitled] names a recipe whose text
 * starts straight with its ingredients.
 */
class RecipeImporter(
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val posts: SocialPosts,
    private val untitled: () -> String,
) {
    /**
     * Imports [request] as the recipe [id], told [onStep] by step, and returns it. Run again for the
     * same [id], as after Android ended the app in the middle, it finds the recipe a run before it
     * saved rather than saving it twice.
     */
    suspend fun import(id: String, request: ImportRequest, onStep: (ImportStep) -> Unit): Recipe {
        recipes.get(id)?.let { return it }
        val found = find(request, onStep)
        val photo =
            found.photoUrl?.let { url ->
                onStep(ImportStep.AddingPhoto)
                // The recipe is complete without its photo, should it not come.
                posts.photo(url)?.let { photos.save(it.bytes) }
            }
        onStep(ImportStep.Saving)
        recipes.add(tidy(found.recipe, request.url).copy(photo = photo), id = id)
        return recipes.get(id) ?: throw AromaError.NotFound()
    }

    private suspend fun find(request: ImportRequest, onStep: (ImportStep) -> Unit): FoundRecipe {
        if (request.photos.isNotEmpty()) throw AromaError.ImportFailed(Reason.AiOff)
        // Text pasted with a link is the recipe; the link is only where it is from.
        if (request.text.isNotBlank()) return FoundRecipe(recipeFromText(request.text, untitled()))
        if (SocialPosts.isPost(request.url)) {
            onStep(ImportStep.ReadingPost)
            val post = posts.read(request.url) ?: throw AromaError.ImportFailed(Reason.PostUnreadable)
            return FoundRecipe(recipeFromText(post.caption, untitled()), post.image)
        }
        throw AromaError.ImportFailed(Reason.NoRecipe)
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

private val Spaces = Regex("""\s+""")
private val LineSpaces = Regex("""[^\S\n]+""")
private val EmptyLines = Regex("""\n{3,}""")
