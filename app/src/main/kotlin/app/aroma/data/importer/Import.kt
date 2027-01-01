package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.recipeTime
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** The [photos] come without what the camera wrote into them, such as where they were taken. */
data class ImportRequest(
    val url: String,
    val text: String = "",
    val useAi: Boolean = false,
    val translateTo: String? = null,
    val photos: List<File> = emptyList(),
    /** False for a shared link queued without a tap: then only the phone reads it, never the server. */
    val serverMayRead: Boolean = true,
)

/** A recipe read but not saved yet. The AI translates while it reads, so one read [byAi] is in the wanted language already. */
data class FoundRecipe(val recipe: Recipe, val photoUrl: String? = null, val byAi: Boolean = false)

/** All pictures or none: a recipe must not come out without one of its photographed pages. */
internal suspend fun List<File>.readPictures(): List<ByteArray> =
    withContext(Dispatchers.IO) {
        try {
            map(File::readBytes)
        } catch (error: IOException) {
            throw AromaError.FileFailed(error)
        }
    }

/**
 * Text without ingredients or steps becomes the description instead of failing.
 * [untitled] names a recipe that starts with its ingredients.
 */
internal fun recipeFromText(text: String, untitled: String): Recipe {
    val parsed = SocialCaption.parse(text)
    val hasParts = parsed.ingredients.isNotEmpty() || parsed.steps.isNotEmpty()
    return Recipe(
        id = "",
        name = parsed.name.ifBlank { untitled },
        description = if (hasParts) parsed.description else text,
        servings = parsed.servings ?: 0.0,
        yieldText = parsed.facts?.yieldText,
        prepTime = recipeTime(parsed.facts?.prepTime),
        cookTime = recipeTime(parsed.facts?.cookTime),
        totalTime = recipeTime(parsed.facts?.totalTime),
        sourceUrl = parsed.source,
        ingredients = IngredientLines.read(parsed.ingredients),
        steps = stepsOf(parsed.steps),
        notes = parsed.notes.map { RecipeNote(text = it) },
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
