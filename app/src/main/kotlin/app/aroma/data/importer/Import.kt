package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.SocialCaption
import app.aroma.core.format.recipeTime
import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.Step
import java.io.File
import java.util.UUID

/**
 * What the user asked for on the import screen: a link, a text, photos or several of them, read with
 * the AI where [useAi] says so, and translated into [translateTo] where that is set. The [photos] are
 * JPEGs in the app's files, without what the camera wrote into them, which only an AI reads.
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

    /** The import goes to the server, which reads the recipe and keeps it. */
    ToServer,

    /** The recipe's page is loaded. */
    LoadingPage,

    /** The source is read for its recipe, on the phone or by the AI. */
    ReadingRecipe,

    /** The AI reads the photos for their recipe. */
    ReadingPhotos,

    /** The AI translates the recipe. */
    Translating,

    Saving,

    /** The recipe's photo is added. */
    AddingPhoto,
}

/** A recipe a source found, before it is saved: its content, and where its photo can be loaded from. */
data class FoundRecipe(val recipe: Recipe, val photoUrl: String? = null)

/**
 * The recipe [text] holds, as Aroma reads a recipe written down: a title, how many it serves and how
 * long it takes, the ingredients and the steps under their headings and the titles of their
 * sections, notes, and the link it names as its source. Text without ingredients or steps is kept
 * whole as the description, which beats no recipe. [untitled] names a recipe that starts straight
 * with its ingredients.
 */
fun recipeFromText(text: String, untitled: String): Recipe {
    val parsed = SocialCaption.parse(text)
    val structured = parsed.ingredients.isNotEmpty() || parsed.steps.isNotEmpty()
    return Recipe(
        id = "",
        name = parsed.name.ifBlank { untitled },
        description = if (structured) parsed.description else text.withoutPictographs().trim(),
        servings = parsed.servings ?: 0.0,
        yieldText = parsed.yieldText,
        prepTime = recipeTime(parsed.prepTime),
        cookTime = recipeTime(parsed.cookTime),
        totalTime = recipeTime(parsed.totalTime),
        sourceUrl = parsed.source,
        ingredients = IngredientLines.read(parsed.ingredients),
        steps = stepsOf(parsed.steps),
        notes = parsed.notes.map { RecipeNote(title = "", text = it) },
    )
}

/** The steps [lines] hold, each with a new id; a line starting with "# " is the title of the step below it. */
private fun stepsOf(lines: List<String>): List<Step> {
    var title: String? = null
    return lines.mapNotNull { line ->
        if (line.startsWith(IngredientLines.SECTION_PREFIX)) {
            title = line.removePrefix(IngredientLines.SECTION_PREFIX).trim().ifEmpty { null }
            null
        } else {
            Step(id = UUID.randomUUID().toString(), title = title, text = line).also { title = null }
        }
    }
}

/** Whether Aroma finds ingredients or steps in [text]. */
fun holdsRecipe(text: String): Boolean = SocialCaption.parse(text).let { it.ingredients.isNotEmpty() || it.steps.isNotEmpty() }
