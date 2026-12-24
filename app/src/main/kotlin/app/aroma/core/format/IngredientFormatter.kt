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

    /** On screens a narrow no-break space keeps "250 g" on one line. */
    fun measureText(separator: Char = ' '): String {
        val measured = if (upTo == null) amount else "${amount ?: 0}–$upTo"
        return listOfNotNull(measured?.replace(' ', separator), unit?.takeIf { it.isNotBlank() }).joinToString("$separator")
    }

    /** "500 g flour, sifted": the note after a comma. */
    fun readable(separator: Char = ' '): String {
        val named = listOf(measureText(separator), text).filter { it.isNotBlank() }.joinToString(" ")
        return if (note == null) named else "$named, $note"
    }

    fun toPlainText(): String = listOf(measureText(), text, note.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
}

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
            text = rest,
            note = null,
        )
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
