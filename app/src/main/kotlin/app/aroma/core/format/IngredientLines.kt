package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.ShoppingItem
import java.util.Locale
import java.util.UUID

/** Ingredients as editor text: one per line, with a "# Title" line starting each section. */
object IngredientLines {
    const val SECTION_PREFIX = "# "

    fun line(ingredient: Ingredient): String = IngredientFormatter.format(ingredient, 1.0, Locale.ROOT).toPlainText()

    fun line(item: ShoppingItem): String = IngredientFormatter.format(item, Locale.ROOT).toPlainText()

    fun isHeading(line: String): Boolean = line.trimStart().startsWith("#")

    /** Only the first ingredient under a title carries its section. */
    fun read(lines: List<String>): List<Ingredient> {
        var section: String? = null
        return lines.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            if (isHeading(line)) {
                section = line.trimStart('#').trim().ifEmpty { null }
                return@mapNotNull null
            }
            Ingredient(id = UUID.randomUUID().toString(), section = section, note = line).also { section = null }
        }
    }
}
