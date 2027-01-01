package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.ShoppingItem
import java.util.Locale
import kotlin.math.abs

/** Lists show the amount and unit in one column, the food and note in the next. */
data class IngredientLine(
    val amount: String?,
    val upTo: String?,
    val unit: String?,
    val text: String,
    val note: String?,
) {
    val hasMeasure: Boolean get() = measureText().isNotEmpty()

    /** Apart from its amount, "1 can of tomatoes" reads "tomatoes". */
    val name: String get() = if (hasMeasure) text.removePrefix("of ") else text

    fun measureText(): String = listOfNotNull(measured, unit?.takeIf { it.isNotBlank() }).joinToString(" ")

    /** As it is set on screen: "1½ TL" stays on one line, and "1 Dose" for twice as many people is "2 Dosen". */
    val measure: String
        get() =
            if (figures == null || unit.isNullOrBlank()) {
                figures ?: unit.orEmpty().trim()
            } else {
                UnitSpacing.join(figures, Measures.counted(unit, many = (upTo ?: amount).isMany()))
            }

    internal val isPlural: Boolean get() = amount.isMany()

    private val measured: String? get() = if (upTo == null) amount else "${amount ?: 0}–$upTo"

    /** Nothing parts the 1 from the ½. */
    private val figures: String? = measured?.replace(" ", "")

    /** "500 g flour, sifted": the note after a comma. */
    fun readable(): String = readable(listOfNotNull(figures, unit?.takeIf { it.isNotBlank() }).joinToString(" "))

    /** The same for the screen. */
    fun shown(): String = readable(measure)

    private fun readable(measure: String): String {
        val named = listOf(measure, text).filter { it.isNotBlank() }.joinToString(" ")
        return if (note == null) named else "$named, $note"
    }

    /** For a row that begins with the name, as in "Flour … 250 g". */
    fun nameFirst(locale: Locale): IngredientLine = copy(text = name.replaceFirstChar { it.titlecase(locale) })

    fun toPlainText(): String = listOf(measureText(), text, note.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
}

private fun String?.isMany(): Boolean = (LeadingQuantityParser.amount(orEmpty()) ?: 0.0) > 1

/** Headings among the ingredients, such as "Für die Soße:", and lines without words are nothing to buy. */
val Ingredient.canBeBought: Boolean
    get() = isParsed || note.withoutPictographs().trim().let { it.isNotEmpty() && !it.endsWith(':') }

object IngredientFormatter {
    /** Converts to [system] only where the result reads well. */
    fun format(ingredient: Ingredient, scale: Double, locale: Locale, system: MeasureSystem = MeasureSystem.AsWritten): IngredientLine =
        if (ingredient.isParsed) {
            parsed(ingredient.quantity, ingredient.unit, ingredient.food, ingredient.note, scale, locale, system)
        } else {
            freeText(ingredient.note, ingredient.quantity, scale, locale, system)
        }

    /** In Mealie a shopping item typed in one piece has the amount 1, which nobody typed: "1 milk" reads as "milk". */
    fun format(item: ShoppingItem, locale: Locale): IngredientLine =
        if (item.unit != null || item.food != null) {
            parsed(item.quantity, item.unit, item.food, item.note, 1.0, locale, MeasureSystem.AsWritten)
        } else {
            freeText(item.note, item.quantity.takeUnless { it == 1.0 } ?: 0.0, 1.0, locale)
        }

    /** Mirrors Mealie's layout for structured ingredients and shopping items, minus emoji in the note. */
    private fun parsed(
        quantity: Double,
        unit: IngredientUnit?,
        food: IngredientFood?,
        note: String,
        scale: Double,
        locale: Locale,
        system: MeasureSystem,
    ): IngredientLine {
        val scaled = quantity * scale
        val conversion = unit?.let { parsedConversion(scaled, it, food, note, system) }
        val amount =
            Quantities.display(
                conversion?.amount ?: scaled,
                conversion?.fraction ?: unit?.useFraction ?: true,
                locale,
                asWritten = conversion == null && scale == 1.0,
            )
        val unitLabel = conversion?.unit ?: unit?.label(plural = scaled > 1)
        val foodLabel = food?.label(plural = quantity <= 0 || scaled > 1)
        val cleanNote = note.withoutPictographs().trim().ifEmpty { null }
        return if (foodLabel.isNullOrBlank()) {
            IngredientLine(amount, null, unitLabel, cleanNote.orEmpty(), null)
        } else {
            IngredientLine(amount, null, unitLabel, foodLabel, cleanNote)
        }
    }

    /** Drops emoji, which would hide the amount of "🌾 500 g Mehl", so a leading amount can be scaled and converted. */
    fun freeText(
        text: String,
        quantity: Double,
        scale: Double,
        locale: Locale,
        system: MeasureSystem = MeasureSystem.AsWritten,
    ): IngredientLine {
        val trimmed = text.withoutPictographs().trim()
        val leading = LeadingQuantityParser.parse(trimmed)
        if (leading == null || (quantity > 0 && abs(leading.value - quantity) > 0.001)) {
            return IngredientLine(Quantities.display(quantity * scale, true, locale, asWritten = scale == 1.0), null, null, trimmed, null)
        }
        val (unit, rest) = splitUnit(leading.rest)
        val value = leading.value * scale
        val upTo = leading.upTo?.times(scale)
        val conversion = unit?.let { freeTextConversion(value, upTo, it, rest, system) }

        fun shown(amount: Double) =
            Quantities.display(amount, conversion?.fraction ?: true, locale, asWritten = conversion == null && scale == 1.0)
        return IngredientLine(
            amount = shown(conversion?.amount ?: value),
            upTo = (if (conversion == null) upTo else conversion.upTo)?.let(::shown),
            unit = conversion?.unit ?: unit,
            text = if (scale == 1.0 || unit?.let(Measures::isMeasure) != true) rest else rest.withAsideScaled(scale, locale),
            note = null,
        )
    }

    /** The "(188 g)" after "1 ½ cups" is the same amount again, unlike the "(400 g)" after "1 can". */
    private fun String.withAsideScaled(scale: Double, locale: Locale): String =
        Aside.replace(this) { match ->
            val (about, amount, space, unit) = match.destructured
            // Only beside its unit is "1,000" a thousand.
            val scaled = LeadingQuantityParser.parse("$amount $unit")?.takeIf { Measures.isUnit(unit) }?.let { it.value * scale }
            val shown = scaled?.let { Quantities.display(it, preferFraction = false, locale) }
            if (shown == null) match.value else "($about$shown$space${Measures.counted(unit, many = scaled > 1)})"
        }

    private val Aside = Regex("""\(((?:about|approx\.|ca\.|etwa)\s+)?($AMOUNT)(\s*)(\p{L}+\.?)\)""", RegexOption.IGNORE_CASE)

    /** Where the amount and its unit stand in a line someone wrote, such as the first five characters of "250 g Mehl". */
    fun amountIn(line: String): IntRange? {
        val read = line.withoutPictographs().trim()
        val leading = LeadingQuantityParser.parse(read) ?: return null
        val name = splitUnit(leading.rest).second
        val amount = read.removeSuffix(name).trimEnd()
        val end =
            line
                .trimEnd()
                .removeSuffix(name)
                .trimEnd()
                .length
        val start = end - amount.length
        return (start until end).takeIf { start >= 0 && line.startsWith(amount, start) }
    }

    private fun parsedConversion(
        amount: Double,
        unit: IngredientUnit,
        food: IngredientFood?,
        note: String,
        system: MeasureSystem,
    ): Conversion? {
        if (system == MeasureSystem.AsWritten || Measures.mentioned(note)) return null
        val weight = food?.let { CupWeight.of(it.name, note) ?: it.pluralName?.let { plural -> CupWeight.of(plural, note) } }
        val measure = Measures.of(unit, weight) ?: return null
        return UnitConversion.convert(amount, null, measure, weight, system)
    }

    /** "2 cups flour" to "240 g flour", skipped when the text gives another measure, as in "2 cups (250 g) flour". */
    private fun freeTextConversion(
        amount: Double,
        upTo: Double?,
        unit: String,
        food: String,
        system: MeasureSystem,
    ): Conversion? {
        if (system == MeasureSystem.AsWritten || Measures.mentioned(food)) return null
        val weight = CupWeight.of(food)
        val measure = Measures.named(unit, weight) ?: return null
        return UnitConversion.convert(amount, upTo, measure, weight, system)
    }

    internal fun splitUnit(text: String): Pair<String?, String> = Measures.leading(text) ?: (null to text)
}
