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
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.core.model.adopt
import app.aroma.core.model.with
import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

/** [storedId] is the ingredient or step that the row was when the editor opened. A [heading] stands over the ingredients of a part. */
@Serializable
data class EditorRow(
    val text: String,
    val storedId: String? = null,
    val id: String = UUID.randomUUID().toString(),
    val heading: Boolean = false,
) {
    /**
     * With a new [line]. A # typed before the words makes them a heading, and without it they are an ingredient again. A line
     * that came with a # of its own stays an ingredient.
     */
    fun corrected(line: String): EditorRow {
        val read = of(line)
        return when {
            heading && !text.startsWith('#') -> copy(text = read.text)
            text.all { it == '#' || it == ' ' } -> copy(text = read.text, heading = heading || read.heading)
            else -> copy(text = line, heading = read.heading && (heading || !text.startsWith('#')))
        }
    }

    companion object {
        /** A line that begins with # is a heading as soon as a word follows. */
        fun of(line: String): EditorRow {
            val title = line.trim().trimStart('#').trim()
            return if (IngredientLines.isHeading(line) && title.isNotEmpty()) EditorRow(title, heading = true) else EditorRow(line)
        }
    }
}

@Serializable
data class EditorForm(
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
                    val title = ingredient.section?.let { EditorRow(it, heading = true) }
                    listOfNotNull(title, EditorRow(ingredient.written(locale), ingredient.id))
                }.ifEmpty { listOf(EditorRow("")) },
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
        steps = changed({ it.steps.filled() }, steps) { it.steps(steps, opened.steps.filled()) },
        categories = categories.adopt(from = opened.categories, to = form.categories.with(form.newCategory)),
        tags = tags.adopt(from = opened.tags, to = form.tags.with(form.newTag)),
        photo = changed(EditorForm::photo, photo) { it },
    )
}

/** What saving would keep of it. A row that was added and left empty is no change. */
internal fun EditorForm.written(): EditorForm = copy(ingredients = ingredients.filled(), steps = steps.filled())

/** Empty rows mean nothing, and neither does one with only a #. */
private fun List<EditorRow>.filled(): List<EditorRow> = map { it.copy(text = it.text.trim()) }.filter { row -> row.text.any { it != '#' } }

/** A changed line stays the ingredient of its step. */
private fun List<EditorRow>.ingredients(stored: List<Ingredient>, opened: List<EditorRow>, locale: Locale): List<Ingredient> =
    filterNot { it.heading }
        .merged(stored, opened, Ingredient::id, { it.written(locale) }) { row, before ->
            Ingredient(id = before?.id ?: row.id, note = row.text)
        }.zip(sections()) { ingredient, section -> ingredient.copy(section = section) }

/** For every ingredient the heading right above it. The ones that follow belong to the same part and carry none. */
private fun List<EditorRow>.sections(): List<String?> =
    indices.filterNot { this[it].heading }.map { row ->
        getOrNull(row - 1)?.takeIf { it.heading }?.let { it.text.trimStart('#').trim() }
    }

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
