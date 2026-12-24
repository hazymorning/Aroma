package app.aroma.feature.editor

import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.LeadingQuantityParser
import app.aroma.core.format.minutes
import app.aroma.core.format.onOneLine
import app.aroma.core.format.plain
import app.aroma.core.format.recipeTime
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.Organizers
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.core.model.adopt
import app.aroma.core.model.with
import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

/** [storedId] is the ingredient or step that the row was when the editor opened. */
@Serializable
data class EditorRow(val text: String, val storedId: String? = null, val id: String = UUID.randomUUID().toString())

@Serializable
data class EditorNote(val title: String, val text: String)

@Serializable
data class EditorForm(
    val notes: List<EditorNote>? = null,
    val name: String = "",
    val description: String = "",
    val servings: String = "",
    val prepMinutes: String = "",
    val cookMinutes: String = "",
    val totalMinutes: String = "",
    val ingredients: List<EditorRow> = listOf(EditorRow("")),
    val steps: List<EditorRow> = listOf(EditorRow("")),
    val categories: List<Organizer> = emptyList(),
    val tags: List<Organizer> = emptyList(),
    /** Typed, but not added yet. Saving adds it. */
    val newCategory: String = "",
    val newTag: String = "",
    val photo: Photo? = null,
) {
    val organizers: Organizers get() = Organizers(categories, tags)

    fun toggle(meal: Meal, available: List<Organizer>, label: String): EditorForm {
        val filed = organizers.toggle(meal, available, label)
        return copy(categories = filed.categories, tags = filed.tags)
    }
}

fun Recipe.toForm(locale: Locale): EditorForm =
    EditorForm(
        name = name,
        description = description,
        servings = if (servings > 0) servings.plain() else "",
        prepMinutes = prepTime.written(),
        cookMinutes = cookTime.written(),
        totalMinutes = totalTime.written(),
        ingredients =
            ingredients
                .flatMap { ingredient ->
                    val title = ingredient.section?.let { EditorRow(IngredientLines.SECTION_PREFIX + it) }
                    listOfNotNull(title, EditorRow(ingredient.written(locale), ingredient.id))
                }.ifEmpty { listOf(EditorRow("")) },
        notes = notes.map { EditorNote(it.title, it.text) },
        steps = steps.map { EditorRow(it.text, it.id) }.ifEmpty { listOf(EditorRow("")) },
        categories = categories,
        tags = tags,
        photo = photo,
    )

private fun RecipeTime?.written(): String = minutes()?.toString().orEmpty()

/** As on the recipe page, so a line that the cook corrects keeps the comma before its note. */
private fun Ingredient.written(locale: Locale): String = IngredientFormatter.format(this, 1.0, locale).readable()

/** Takes over only what the cook has changed since the form was [opened], as a sync, the menu or the AI may have changed the rest. */
fun Recipe.edited(opened: EditorForm, form: EditorForm, locale: Locale): Recipe {
    fun <T, S> changed(field: (EditorForm) -> T, stored: S, read: (T) -> S): S =
        field(form).let { if (it == field(opened)) stored else read(it) }

    return copy(
        name = changed(EditorForm::name, name, String::onOneLine),
        description = changed(EditorForm::description, description, String::trim),
        servings = changed(EditorForm::servings, servings) { LeadingQuantityParser.read(it)?.value ?: 0.0 },
        prepTime = changed(EditorForm::prepMinutes, prepTime, ::recipeTime),
        cookTime = changed(EditorForm::cookMinutes, cookTime, ::recipeTime),
        totalTime = changed(EditorForm::totalMinutes, totalTime, ::recipeTime),
        ingredients =
            changed({ it.ingredients.filled() }, ingredients) { it.ingredients(ingredients, opened.ingredients.filled(), locale) },
        notes = changed(EditorForm::notes, notes) { list -> list?.map { RecipeNote(it.title, it.text) } ?: notes },
        steps = changed({ it.steps.filled() }, steps) { it.steps(steps, opened.steps.filled()) },
        categories = categories.adopt(from = opened.categories, to = form.categories.with(form.newCategory)),
        tags = tags.adopt(from = opened.tags, to = form.tags.with(form.newTag)),
        photo = changed(EditorForm::photo, photo) { it },
    )
}

/** Empty rows mean nothing. */
private fun List<EditorRow>.filled(): List<EditorRow> = map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }

/** A changed line stays the ingredient of its step. */
private fun List<EditorRow>.ingredients(stored: List<Ingredient>, opened: List<EditorRow>, locale: Locale): List<Ingredient> =
    filterNot { IngredientLines.isHeading(it.text) }
        .merged(stored, opened, Ingredient::id, { it.written(locale) }) { row, before ->
            Ingredient(id = before?.id ?: row.id, note = row.text)
        }.zip(IngredientLines.read(map { it.text })) { ingredient, line -> ingredient.copy(section = line.section) }

/** A changed step keeps its title and its ingredients, but not the time that came with it, which may no longer fit. */
private fun List<EditorRow>.steps(stored: List<Step>, opened: List<EditorRow>): List<Step> =
    merged(stored, opened, Step::id, Step::text) { row, before ->
        before?.copy(text = row.text, durationSeconds = null) ?: Step(id = row.id, text = row.text)
    }

/** A line that reads as before stays as it is stored, wherever the cook has moved it. */
private fun <T> List<EditorRow>.merged(
    stored: List<T>,
    opened: List<EditorRow>,
    id: (T) -> String,
    text: (T) -> String,
    written: (EditorRow, T?) -> T,
): List<T> {
    val left = stored.mapTo(mutableListOf()) { it to text(it).trim() }

    fun take(fits: (id: String, text: String) -> Boolean): T? =
        left.firstOrNull { (line, text) -> fits(id(line), text) }?.also(left::remove)?.first

    val untouched = map { row -> take { id, text -> id == row.storedId && text == row.text } }
    val asBefore = zip(untouched) { row, line -> line ?: take { _, text -> text == row.text } }
    return zip(asBefore) { row, line ->
        if (line != null) return@zip line
        val before = take { id, _ -> id == row.storedId }
        if (before != null && row in opened) before else written(row, before)
    }
}
