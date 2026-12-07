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

/** What the user submitted for import; [photos] are JPEGs in app storage, stripped of camera metadata. */
data class ImportRequest(
    val url: String,
    val text: String = "",
    val useAi: Boolean = false,
    val translateTo: String? = null,
    val photos: List<File> = emptyList(),
    /** False for a shared link queued without a tap: then only the phone reads it, never the server. */
    val serverMayRead: Boolean = true,
)

/** Progress steps shown during an import. */
enum class ImportStep {
    ReadingPost,

    /** The server reads and stores the recipe. */
    ToServer,

    LoadingPage,

    /** Parsing the source, locally or with the AI. */
    ReadingRecipe,

    ReadingPhotos,

    Translating,

    Saving,

    AddingPhoto,
}

/** A parsed recipe before saving; [photoUrl] is downloaded separately. */
data class FoundRecipe(val recipe: Recipe, val photoUrl: String? = null)

/**
 * Parses a plain-text recipe. Text without ingredients or steps becomes the description instead of failing;
 * [untitled] names a recipe that starts with its ingredients.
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

/** A "# " line titles the step after it. */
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
