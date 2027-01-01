package app.aroma.core.format

import app.aroma.core.model.IngredientUnit
import java.util.Locale

internal enum class Dimension { Mass, Volume }

/** [size] is in grams or ml; old units such as the German Pfund (500 g) have no [system] and convert to both. */
internal data class Measure(val dimension: Dimension, val size: Double, val system: MeasureSystem?)

// US nutrition-label sizes: within 1.5 % of the customary ones, and 1 cup shows as 240 ml and 250 ml as 1 cup.
internal const val CUP = 240.0
internal const val TABLESPOON = 15.0
internal const val FLUID_OUNCE = 30.0
internal const val OUNCE = 28.349523125
internal const val POUND = 453.59237

internal object Measures {
    private val Sticks = words("stick sticks")

    private val Gram = Measure(Dimension.Mass, 1.0, MeasureSystem.Metric)
    private val Kilogram = Measure(Dimension.Mass, 1000.0, MeasureSystem.Metric)
    private val Millilitre = Measure(Dimension.Volume, 1.0, MeasureSystem.Metric)
    private val Litre = Measure(Dimension.Volume, 1000.0, MeasureSystem.Metric)
    private val Ounce = Measure(Dimension.Mass, OUNCE, MeasureSystem.US)
    private val Pound = Measure(Dimension.Mass, POUND, MeasureSystem.US)
    private val FluidOunce = Measure(Dimension.Volume, FLUID_OUNCE, MeasureSystem.US)
    private val Cup = Measure(Dimension.Volume, CUP, MeasureSystem.US)

    /** Base units that Mealie 3.13+ describes all other units with. */
    private val Standards =
        mapOf(
            "gram" to Gram,
            "kilogram" to Kilogram,
            "milliliter" to Millilitre,
            "liter" to Litre,
            "ounce" to Ounce,
            "pound" to Pound,
            "fluid_ounce" to FluidOunce,
            "cup" to Cup,
        )

    /** Spoons are left out on purpose: both systems use them, and a scale is too coarse for a teaspoon of baking powder. */
    private val Names: Map<String, Measure> =
        buildMap {
            fun add(measure: Measure, names: Set<String>) = names.forEach { put(it, measure) }
            add(Gram, words("g gr gram grams gramm"))
            add(Kilogram, words("kg kilo kilos kilogram kilograms kilogramm"))
            add(Gram.copy(size = 0.001), words("mg milligram milligrams milligramm"))
            add(Millilitre, words("ml milliliter milliliters millilitre millilitres"))
            add(Millilitre.copy(size = 10.0), words("cl centiliter centiliters zentiliter"))
            add(Millilitre.copy(size = 100.0), words("dl deciliter deciliters deziliter"))
            add(Litre, words("l liter liters litre litres"))
            add(Measure(Dimension.Mass, 500.0, null), words("pfund pfd"))
            add(Ounce, words("oz ounce ounces unze unzen"))
            add(Pound, words("lb lbs pound pounds"))
            add(FluidOunce, setOf("fl oz", "floz", "fluid ounce", "fluid ounces"))
            add(Cup, words("c cup cups tasse tassen"))
            add(Cup.copy(size = 2 * CUP), words("pt pint pints"))
            add(Cup.copy(size = 4 * CUP), words("qt quart quarts"))
            add(Cup.copy(size = 16 * CUP), words("gal gallon gallons"))
            add(Measure(Dimension.Mass, CupWeight.Butter.grams / 2, MeasureSystem.US), Sticks)
        }

    private val Spoons = words("tsp teaspoon teaspoons tbsp tbs tablespoon tablespoons tl teel teelöffel el essl esslöffel")

    /** One of a thing and many of it. */
    private val Many: Map<String, String> =
        words(
            """
            scheibe:scheiben zehe:zehen stange:stangen zweig:zweige prise:prisen dose:dosen glas:gläser packung:packungen
            tasse:tassen flasche:flaschen knolle:knollen kopf:köpfe tüte:tüten netz:netze rolle:rollen tafel:tafeln tube:tubes
            kugel:kugeln slice:slices clove:cloves sprig:sprigs bunch:bunches pinch:pinches can:cans package:packages
            packet:packets cup:cups bottle:bottles bag:bags jar:jars head:heads bar:bars tin:tins stick:sticks
            """,
        ).associate { it.substringBefore(':') to it.substringAfter(':') }
    private val One = Many.entries.associate { (one, many) -> many to one } + ("tuben" to "tube")

    /** They count what is bought or cut, so there is nothing to convert. */
    private val Counted =
        words("stück stk würfel bund handvoll msp cm becher beutel pck päckchen handful pkg") + (Many + One).keys
    private val AmountWithUnit = Regex("""\d(?:\s*-)?\s*(\p{L}+(?:\.?\s*oz)?)""")

    /** Prefers Mealie's standard fields, falling back to the unit's names for servers before 3.13. */
    fun of(unit: IngredientUnit, food: CupWeight?): Measure? {
        val standard = Standards[unit.standardUnit]
        val quantity = unit.standardQuantity
        if (standard != null && quantity != null && quantity > 0) {
            return standard.copy(size = standard.size * quantity).takeUnless { it.isSpoon }
        }
        return listOfNotNull(unit.abbreviation, unit.name, unit.pluralName, unit.pluralAbbreviation)
            .firstNotNullOfOrNull { named(it, food) }
    }

    /** Sticks count only for butter, since cinnamon and celery come in sticks too. */
    fun named(name: String, food: CupWeight?): Measure? {
        val key = key(name)
        return if (key in Sticks && food != CupWeight.Butter) null else Names[key]
    }

    /** A weight, a volume or a spoon, unlike a can or a stick, which may be of any size. */
    fun isMeasure(word: String): Boolean = key(word) in Spoons || named(word, null) != null

    fun isUnit(word: String): Boolean = key(word).let { it in Names || it in Spoons || it in Counted }

    /** The form of a [unit] that goes with the number in front of it: "1½ Prisen", but "½ Prise". */
    fun counted(unit: String, many: Boolean): String {
        // English and German share this word, but not its plural.
        if (many && unit == "Tube") return "Tuben"
        val form = (if (many) Many else One)[unit.lowercase(Locale.ROOT)] ?: return unit
        return if (unit.first().isUpperCase()) form.replaceFirstChar { it.titlecase(Locale.ROOT) } else form
    }

    /** A unit may have two words, as in "fl oz milk". */
    fun leading(text: String): Pair<String, String>? =
        listOf(2, 1).firstNotNullOfOrNull { length ->
            val parts = text.split(AnySpace, limit = length + 1)
            val unit = parts.take(length).joinToString(" ")
            if (parts.size > length && isUnit(unit)) unit to parts.last() else null
        }

    /**
     * Whether [text] has another measure, as in "1 cup (240 ml) milk" or "1 cup plus 2 tbsp flour".
     * Converting just the first one would then show the amount twice or only in part.
     */
    fun mentioned(text: String): Boolean = AmountWithUnit.findAll(text).any { isMeasure(it.groupValues[1]) }

    private fun key(name: String) = name.lowercase(Locale.ROOT).replace(".", "").onOneLine()

    private val Measure.isSpoon get() = system == MeasureSystem.US && dimension == Dimension.Volume && size <= TABLESPOON
}
