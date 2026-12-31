package app.aroma.feature.recipe

import app.aroma.core.format.GlyphValues
import app.aroma.core.format.LeadingQuantityParser
import app.aroma.core.format.Quantities
import app.aroma.core.format.SERVINGS
import app.aroma.core.format.UnitSpacing
import app.aroma.core.model.Recipe
import java.util.Locale

/**
 * If the yield text restates the servings ("1 Blech", as Mealie 2 stores it), the stepper counts in its unit.
 * Otherwise the stepper counts servings and a distinct yield ("ca. 24 Stück") is shown scaled. The size of a tin stays.
 */
internal class RecipeYield(servings: Double, text: String?) {
    private val written = text.orEmpty().trim()

    /** What stands before the count, such as "ca." or "Serves". */
    private val prefix = written.takeWhile { !it.isDigit() && it !in GlyphValues }
    private val count = LeadingQuantityParser.read(written.removePrefix(prefix))?.takeIf { it.value > 0 }
    private val inFractions = written.any { it in "/⁄" || it in GlyphValues }
    private val countsServings = servings > 0 && prefix.isEmpty() && count?.value == servings && count.upTo == null

    val stepperUnit: String? = count?.rest?.takeIf { countsServings && it.isNotEmpty() && !ServingsOnly.matches(it) }

    fun line(scale: Double, locale: Locale): String? {
        if (count == null || countsServings) return null
        if (Size.matchesAt(count.rest, 0) || (count.value > MOST_PIECES && Across.matchesAt(count.rest, 0))) return written
        val amount =
            listOfNotNull(count.value, count.upTo).joinToString("–") { Quantities.display(it * scale, inFractions, locale).orEmpty() }
        return "$prefix${UnitSpacing.join(amount.replace(" ", ""), count.rest)}".trim()
    }

    private companion object {
        /** Chefkoch writes "4 Portion(en)". */
        val ServingsOnly = Regex("""(?:$SERVINGS)(?:\(\p{L}+\))?\.?""", RegexOption.IGNORE_CASE)
        val Size = Regex("""-?(?:cm|mm|inch(?:es)?|zoll)\b|["″]""", RegexOption.IGNORE_CASE)

        /** The rest of "30 x 40 cm" or "9x13 pan", but not of "12 x 50 g". Few are pieces, as in "2 x 20 cm". */
        val Across = Regex("""[x×] ?[\d.,]++(?! ?(?:k?g|m?l|oz|lbs?)\b)""", RegexOption.IGNORE_CASE)
        const val MOST_PIECES = 5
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
