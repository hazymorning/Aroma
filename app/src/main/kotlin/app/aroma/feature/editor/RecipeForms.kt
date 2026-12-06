package app.aroma.feature.editor

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.readyMinutes
import app.aroma.core.model.Filing
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.Locale
import java.util.UUID

/** Recipe fields as plain text, which is easier to edit on a phone than structured values. */
@Serializable
data class EditorForm(
    val name: String = "",
    val description: String = "",
    val servings: String = "",
    val prepMinutes: String = "",
    val cookMinutes: String = "",
    val totalMinutes: String = "",
    val ingredients: String = "",
    val steps: List<String> = listOf(""),
    val categories: List<
        @Serializable(OrganizerSerializer::class)
        Organizer,
    > = emptyList(),
    val tags: List<
        @Serializable(OrganizerSerializer::class)
        Organizer,
    > = emptyList(),
)

fun EditorForm.filedAs(filing: Filing): EditorForm = copy(categories = filing.categories, tags = filing.tags)

/** Lets the form survive process death without making [Organizer] itself serializable. */
private object OrganizerSerializer : KSerializer<Organizer> {
    @Serializable
    private data class Saved(val id: String, val name: String)

    override val descriptor: SerialDescriptor = Saved.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Organizer) =
        encoder.encodeSerializableValue(Saved.serializer(), Saved(value.id, value.name))

    override fun deserialize(decoder: Decoder): Organizer =
        decoder.decodeSerializableValue(Saved.serializer()).let {
            Organizer(it.id, it.name)
        }
}

/**
 * Saving applies only what changed, so unchanged ingredients and steps keep data the form hides,
 * such as separate amounts and units or the ingredients linked to a step.
 */
object RecipeForms {
    fun formFrom(recipe: Recipe, locale: Locale): EditorForm =
        EditorForm(
            name = recipe.name,
            description = recipe.description,
            servings =
                recipe.servings
                    .takeIf { it > 0 }
                    ?.let(::formatNumber)
                    .orEmpty(),
            prepMinutes = minutes(recipe.prepTime),
            cookMinutes = minutes(recipe.cookTime),
            totalMinutes = minutes(recipe.totalTime),
            ingredients = IngredientLines.write(recipe.ingredients, locale).joinToString("\n"),
            steps = recipe.steps.map { it.text }.ifEmpty { listOf("") },
            categories = recipe.categories,
            tags = recipe.tags,
        )

    fun applied(recipe: Recipe, form: EditorForm, locale: Locale): Recipe {
        val before = formFrom(recipe, locale)
        val steps = form.steps.map { it.trim() }.filter { it.isNotEmpty() }
        return recipe.copy(
            name = form.name.trim(),
            description = form.description.trim(),
            servings =
                if (form.servings.trim() == before.servings) {
                    recipe.servings
                } else {
                    form.servings
                        .trim()
                        .replace(',', '.')
                        .toDoubleOrNull()
                        ?.takeIf { it > 0 } ?: 0.0
                },
            prepTime = time(recipe.prepTime, form.prepMinutes, before.prepMinutes),
            cookTime = time(recipe.cookTime, form.cookMinutes, before.cookMinutes),
            totalTime = time(recipe.totalTime, form.totalMinutes, before.totalMinutes),
            ingredients =
                if (form.ingredients.trim() ==
                    before.ingredients.trim()
                ) {
                    recipe.ingredients
                } else {
                    ingredients(recipe, form.ingredients, locale)
                },
            steps = if (steps == before.steps.map { it.trim() }.filter { it.isNotEmpty() }) recipe.steps else steps(recipe, steps),
            categories = form.categories,
            tags = form.tags,
        )
    }

    /** Keeps the original [time], which may be free text, unless [written] changed. */
    private fun time(time: RecipeTime?, written: String, before: String): RecipeTime? {
        if (written.trim() == before) return time
        return written
            .trim()
            .toIntOrNull()
            ?.takeIf { it > 0 }
            ?.let { RecipeTime(minutes = it) }
    }

    /** Parses [text], reusing the existing ingredient, with its parsed parts, for each unchanged line. */
    private fun ingredients(recipe: Recipe, text: String, locale: Locale): List<Ingredient> {
        val unused =
            recipe.ingredients
                .groupBy { IngredientLines.line(it, locale) }
                .mapValues { it.value.toMutableList() }
        return IngredientLines.read(text.lines()).map { line ->
            unused[line.note]?.removeFirstOrNull()?.copy(section = line.section) ?: line
        }
    }

    /** Reuses the existing step, with its linked ingredients, for each unchanged text. */
    private fun steps(recipe: Recipe, texts: List<String>): List<Step> {
        val unused = recipe.steps.groupBy { it.text.trim() }.mapValues { it.value.toMutableList() }
        return texts.map { text -> unused[text]?.removeFirstOrNull() ?: Step(id = UUID.randomUUID().toString(), text = text) }
    }

    /** Minutes of [time]; text is read as on the recipe page, taking a range's upper end. */
    private fun minutes(time: RecipeTime?): String =
        (time?.minutes ?: time?.text?.let(::readyMinutes))?.takeIf { it > 0 }?.toString().orEmpty()

    internal fun formatNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}
