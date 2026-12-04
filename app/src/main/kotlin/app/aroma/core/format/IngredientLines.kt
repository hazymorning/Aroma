package app.aroma.core.format

import app.aroma.core.model.Ingredient
import java.util.Locale
import java.util.UUID

/**
 * A recipe's ingredients as lines of text, as the editor shows them and as recipes are written down:
 * one ingredient to a line, and a line starting with "# " the title of the section the lines below it
 * belong to.
 */
object IngredientLines {
    const val SECTION_PREFIX = "# "

    /** [ingredients] as lines, each section's title before the line that starts it. */
    fun write(ingredients: List<Ingredient>, locale: Locale): List<String> =
        ingredients.flatMap { ingredient -> listOfNotNull(ingredient.section?.let { SECTION_PREFIX + it }, line(ingredient, locale)) }

    /** One ingredient as a line, without its section. */
    fun line(ingredient: Ingredient, locale: Locale): String = IngredientFormatter.format(ingredient, 1.0, locale).toPlainText()

    /**
     * The ingredients [lines] hold, each as written, with a new id; the first below a title starts the
     * section of that title. Blank lines, and a title without lines below it, are left out.
     */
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
