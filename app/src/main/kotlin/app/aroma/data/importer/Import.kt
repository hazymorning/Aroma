package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.SocialCaption
import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.Step
import java.io.File
import java.util.UUID

/**
 * What the user asked for on the import screen: a link, a text, photos or several of them. The
 * [photos] are JPEGs in the app's files, which only an AI reads.
 */
data class ImportRequest(
    val url: String,
    val text: String = "",
    val useAi: Boolean = false,
    val translateTo: String? = null,
    val photos: List<File> = emptyList(),
)

/** A step of an import, as its progress tells it. */
enum class ImportStep {
    /** The post is read on the phone. */
    ReadingPost,

    /** The recipe's page is loaded. */
    LoadingPage,

    /** The source is read for its recipe. */
    ReadingRecipe,

    /** The photos are read for their recipe. */
    ReadingPhotos,

    /** A post's video is loaded, to be listened to. */
    DownloadingVideo,

    /** What is said in a post's video is written down. */
    Transcribing,

    /** The recipe is put together from what was read. */
    Composing,

    Translating,

    /** The ingredients are linked to the steps that use them. */
    Linking,

    /** The recipe is filed under categories and tags. */
    Organizing,

    Saving,

    /** The recipe's photo is added. */
    AddingPhoto,

    /** Work goes on elsewhere, and has not said on what yet. */
    Waiting,

    /** The connection dropped while work went on elsewhere; the import waits for the recipe to turn up. */
    StillWorking,
}

/** A recipe a source found, before it is saved: its content, and where its photo can be loaded from. */
data class FoundRecipe(val recipe: Recipe, val photoUrl: String? = null)

/**
 * The recipe [text] holds, as Aroma reads a recipe written down: a title, the ingredients and the
 * steps under their headings, notes, and how many it serves. Text without ingredients or steps is
 * kept whole as the description, which beats no recipe. [untitled] names a recipe that starts
 * straight with its ingredients.
 */
fun recipeFromText(text: String, untitled: String): Recipe {
    val parsed = SocialCaption.parse(text)
    val structured = parsed.ingredients.isNotEmpty() || parsed.steps.isNotEmpty()
    return Recipe(
        id = "",
        name = parsed.name.ifBlank { untitled },
        description = if (structured) parsed.description else text.withoutPictographs().trim(),
        servings = parsed.servings ?: 0.0,
        ingredients = IngredientLines.read(parsed.ingredients),
        steps = parsed.steps.map { Step(id = UUID.randomUUID().toString(), text = it) },
        notes = parsed.notes.map { RecipeNote(title = "", text = it) },
    )
}

/** Whether Aroma finds ingredients or steps in [text]. */
fun holdsRecipe(text: String): Boolean = SocialCaption.parse(text).let { it.ingredients.isNotEmpty() || it.steps.isNotEmpty() }
