package app.aroma.core.format

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong

object Quantities {
    private const val FRACTIONS = "⅛¼⅓⅜½⅝⅔¾⅞"
    private const val HALF = "½"
    private const val TOLERANCE = 0.03
    private const val TOLERANCE_AS_WRITTEN = 0.01

    /** From this amount on, fractions are only halves and decimals have one place. */
    internal const val HALVES_FROM = 10.0
    private const val WHOLE_FROM = 100.0

    private const val SMALLEST = 0.01

    /**
     * An amount [asWritten] in the recipe keeps its value: 0.33 reads as ⅓, but 0.1 stays 0.1 instead of becoming ⅛. One that was
     * worked out is rounded, since nobody measures "133 1/3 g". Tiny ones show as at least 0.01, never 0.
     */
    fun display(value: Double, preferFraction: Boolean, locale: Locale, asWritten: Boolean = false): String? {
        if (value <= 0.0 || value.isNaN() || value.isInfinite()) return null
        if (preferFraction && value < WHOLE_FROM) {
            val glyphs = if (value >= HALVES_FROM) HALF else FRACTIONS
            fraction(value, glyphs, if (asWritten) TOLERANCE_AS_WRITTEN else TOLERANCE)?.let { return it }
        }
        val places = if (value < HALVES_FROM) 3 else 2
        return when {
            asWritten && hasPlaces(value, places) -> decimal(value, places, locale)
            value < HALVES_FROM -> decimal(value.coerceAtLeast(SMALLEST), 2, locale)
            value >= WHOLE_FROM || preferFraction -> decimal(value.roundToLong().toDouble(), 0, locale)
            else -> decimal(value, 1, locale)
        }
    }

    /** People write few decimal places. What was worked out, such as a third of an amount, often has more. */
    private fun hasPlaces(value: Double, most: Int): Boolean {
        val moved = value * 10.0.pow(most)
        return abs(moved - moved.roundToLong()) < 1e-6
    }

    private fun fraction(value: Double, glyphs: String, tolerance: Double): String? {
        val whole = floor(value).toLong()
        val rest = value - whole
        if (rest < tolerance) return if (whole > 0) whole.toString() else null
        if (rest > 1 - tolerance) return (whole + 1).toString()
        val glyph = glyphs.minBy { abs(rest - GlyphValues.getValue(it)) }
        if (abs(rest - GlyphValues.getValue(glyph)) > tolerance) return null
        return if (whole > 0) "$whole $glyph" else "$glyph"
    }

    private fun decimal(value: Double, places: Int, locale: Locale): String {
        val format = NumberFormat.getNumberInstance(locale)
        format.maximumFractionDigits = places
        format.isGroupingUsed = false
        return format.format(value)
    }
}

internal val GlyphValues: Map<Char, Double> =
    mapOf(
        '½' to 0.5,
        '⅓' to 1.0 / 3,
        '⅔' to 2.0 / 3,
        '¼' to 0.25,
        '¾' to 0.75,
        '⅛' to 0.125,
        '⅜' to 0.375,
        '⅝' to 0.625,
        '⅞' to 0.875,
        '⅕' to 0.2,
        '⅖' to 0.4,
        '⅗' to 0.6,
        '⅘' to 0.8,
        '⅙' to 1.0 / 6,
        '⅚' to 5.0 / 6,
    )
