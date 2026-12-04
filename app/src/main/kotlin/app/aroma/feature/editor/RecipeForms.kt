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

/** What the editor shows: plain text that is easy to change on a phone. */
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

/** The form filed under [filing]'s categories and tags. */
fun EditorForm.filedAs(filing: Filing): EditorForm = copy(categories = filing.categories, tags = filing.tags)

/** Keeps a form's categories and tags with the form while Android ends the app, so the model itself stays plain. */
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
 * Between a recipe and the editor's form. Saving takes from the form only what changed: ingredients
 * and steps whose text stays as it was keep what the form does not show, such as an ingredient's
 * amount and unit apart, or the ingredients linked to a step.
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

    /** [recipe] with what [form] changed. */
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

    /** The time [written] in minutes, where it changed from [before]; the recipe's own time, which may be words, where it did not. */
    private fun time(time: RecipeTime?, written: String, before: String): RecipeTime? {
        if (written.trim() == before) return time
        return written
            .trim()
            .toIntOrNull()
            ?.takeIf { it > 0 }
            ?.let { RecipeTime(minutes = it) }
    }

    /** The lines of [text] as ingredients: a line that reads as one of the recipe's did keeps that one, with its parts. */
    private fun ingredients(recipe: Recipe, text: String, locale: Locale): List<Ingredient> {
        val unused =
            recipe.ingredients
                .groupBy { IngredientLines.line(it, locale) }
                .mapValues { it.value.toMutableList() }
        return IngredientLines.read(text.lines()).map { line ->
            unused[line.note]?.removeFirstOrNull()?.copy(section = line.section) ?: line
        }
    }

    /** The [texts] as steps: a text that is one of the recipe's steps keeps that step, with the ingredients linked to it. */
    private fun steps(recipe: Recipe, texts: List<String>): List<Step> {
        val unused = recipe.steps.groupBy { it.text.trim() }.mapValues { it.value.toMutableList() }
        return texts.map { text -> unused[text]?.removeFirstOrNull() ?: Step(id = UUID.randomUUID().toString(), text = text) }
    }

    /** The minutes of [time], read from its words as the recipe's page reads them, a span by its end; it stays as it is unless changed. */
    private fun minutes(time: RecipeTime?): String =
        (time?.minutes ?: time?.text?.let(::readyMinutes))?.takeIf { it > 0 }?.toString().orEmpty()

    internal fun formatNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}
