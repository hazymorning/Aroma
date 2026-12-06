package app.aroma.core.format

import app.aroma.core.model.Ingredient
import java.util.Locale
import java.util.UUID

/** Ingredients as editor text: one per line, with a "# Title" line starting each section. */
object IngredientLines {
    const val SECTION_PREFIX = "# "

    fun write(ingredients: List<Ingredient>, locale: Locale): List<String> =
        ingredients.flatMap { ingredient -> listOfNotNull(ingredient.section?.let { SECTION_PREFIX + it }, line(ingredient, locale)) }

    /** Leaves out the section title. */
    fun line(ingredient: Ingredient, locale: Locale): String = IngredientFormatter.format(ingredient, 1.0, locale).toPlainText()

    /** Gives each line a new id; only the first ingredient under a title carries its section. */
    fun read(lines: List<String>): List<Ingredient> {
        var section: String? = null
        return lines.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            if (line.startsWith("#")) {
                section = line.trimStart('#').trim().ifEmpty { null }
                return@mapNotNull null
            }
            Ingredient(id = UUID.randomUUID().toString(), section = section, note = line).also { section = null }
        }
    }
}
