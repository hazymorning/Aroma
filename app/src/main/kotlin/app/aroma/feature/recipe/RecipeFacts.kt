package app.aroma.feature.recipe

import app.aroma.core.format.Quantities
import app.aroma.core.format.YieldText
import app.aroma.core.model.Recipe
import app.aroma.ui.components.NARROW_NO_BREAK_SPACE
import java.util.Locale

/**
 * If the yield text restates the servings ("1 Blech", as Mealie 2 stores it), the stepper counts in its unit.
 * Otherwise the stepper counts servings and a distinct yield ("ca. 24 Stück") is shown scaled.
 */
internal class RecipeYield(servings: Double, text: String?) {
    private val yield = YieldText.parse(text)

    private val countsServings =
        servings > 0 && yield != null && yield.quantity == servings && yield.upTo == null && yield.prefix.isEmpty()

    /** Unit the stepper counts in, or null when it counts servings. */
    val stepperUnit: String? = yield?.unit?.takeIf { countsServings && it.isNotEmpty() && !it.isServings() }

    /** The distinct yield scaled, e.g. "ca. 48 Stück"; null if there is none or the stepper counts it. */
    fun line(scale: Double, locale: Locale): String? {
        val counted = yield?.takeUnless { countsServings } ?: return null
        val quantity = counted.quantity ?: return null
        val count = listOfNotNull(quantity, counted.upTo).joinToString("–") { number(it * scale, locale) }
        val amount = if (counted.unit.isEmpty()) count else count + NARROW_NO_BREAK_SPACE + counted.unit
        return if (counted.prefix.isEmpty()) amount else "${counted.prefix} $amount"
    }

    private fun number(value: Double, locale: Locale): String =
        Quantities.display(value, preferFraction = false, locale = locale)?.toPlainText() ?: value.toString()

    private fun String.isServings(): Boolean = lowercase(Locale.ROOT).trimEnd('.') in ServingWords

    private companion object {
        val ServingWords = setOf("portion", "portionen", "serving", "servings", "person", "personen", "persons", "people", "pers")
    }
}

/** Guesses from name, categories and tags whether the cook time should read "Backen". */
internal fun Recipe.bakes(): Boolean {
    val words = (listOf(name) + categories.map { it.name } + tags.map { it.name }).joinToString(" ").lowercase(Locale.ROOT)
    return !NotBaked.containsMatchIn(words) && Baked.containsMatchIn(words)
}

private val Baked =
    Regex(
        """kuchen|plätzchen|gebäck|torte|tarte|muffin|brownie|cookie|keks|gebacken|\bback|\bbrot\b|\bbrote\b|\bbrötchen|""" +
            """\bbak(e|ed|ing)\b|\bcakes?\b|\bbread|\bpies?\b|\btarts?\b|\bpastr""",
    )
private val NotBaked = Regex("""no[- ]bake|ohne backen""")
