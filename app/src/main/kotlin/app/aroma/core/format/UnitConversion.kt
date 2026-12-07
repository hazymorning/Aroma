package app.aroma.core.format

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** A converted amount; [fraction] chooses fraction over decimal display. */
internal data class Conversion(
    val amount: Double,
    val upTo: Double?,
    val unit: String,
    val fraction: Boolean,
)

/**
 * Rounds metric amounts to scale or jug steps and US amounts to the nearest common fraction within [CLOSE_ENOUGH].
 * Amounts without a close fraction stay as written, so the result is never worse than the recipe.
 */
internal object UnitConversion {
    /** A little over 5 %, so that 30 g still reads as 1 oz. */
    private const val CLOSE_ENOUGH = 0.06

    private val Quarters = listOf(0.25, 0.5, 0.75)
    private val CupFractions = listOf(0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75)
    private val SpoonFractions = listOf(0.125, 0.25, 0.5, 0.75)

    /** Largest first. Fluid ounces come last, for amounts like 200 ml that no cup or spoon fits; US jugs show them. */
    private val UsVolumes =
        listOf(
            UsUnit("qt", "qt", 4 * CUP, Quarters, min = 1.0),
            UsUnit("cup", "cups", CUP, CupFractions, min = 0.25),
            UsUnit("tbsp", "tbsp", TABLESPOON, listOf(0.5), min = 1.0, max = 8.0),
            UsUnit("tsp", "tsp", TABLESPOON / 3, SpoonFractions, min = 0.125, max = 6.0),
            UsUnit("fl oz", "fl oz", FLUID_OUNCE, listOf(0.5), min = 1.0),
        )
    private val UsWeights =
        listOf(
            UsUnit("lb", "lb", POUND, Quarters, min = 1.0),
            UsUnit("oz", "oz", OUNCE, Quarters, min = 0.25),
        )

    /**
     * In metric, cups of a known [food] become grams, as metric kitchens weigh solids; other volumes become ml.
     * Weights never become cups: a cup of flour varies by a fifth with how it is filled.
     */
    fun convert(
        amount: Double,
        upTo: Double?,
        measure: Measure,
        food: CupWeight?,
        system: MeasureSystem,
    ): Conversion? =
        when {
            amount <= 0 || measure.system == system -> null
            system == MeasureSystem.Metric -> toMetric(amount, upTo, measure, food)
            system == MeasureSystem.US -> toUs(amount, upTo, measure)
            else -> null
        }

    private fun toMetric(amount: Double, upTo: Double?, measure: Measure, food: CupWeight?): Conversion? {
        val grams = food?.grams?.takeIf { measure.dimension == Dimension.Volume }
        val size = grams?.let { measure.size / CUP * it } ?: measure.size
        val low = roundMetric(amount * size).takeIf { it > 0 } ?: return null
        val high = upTo?.let { roundMetric(it * size) }?.takeIf { it > low }
        val mass = grams != null || measure.dimension == Dimension.Mass
        val large = low >= 1000
        val unit =
            when {
                mass && large -> "kg"
                mass -> "g"
                large -> "l"
                else -> "ml"
            }
        val divisor = if (large) 1000.0 else 1.0
        return Conversion(low / divisor, high?.div(divisor), unit, fraction = false)
    }

    /** Single grams for yeast and salt, then steps of 5, 10, 25 and 50: 1 lb is 450 g, 1 cup 240 ml. */
    private fun roundMetric(value: Double): Double {
        val step =
            when {
                value < 10 -> 1.0
                value < 250 -> 5.0
                value < 500 -> 10.0
                value < 1000 -> 25.0
                else -> 50.0
            }
        return (value / step).roundToLong() * step
    }

    /** Uses the first unit that fits both ends of a range. */
    private fun toUs(amount: Double, upTo: Double?, measure: Measure): Conversion? {
        val units = if (measure.dimension == Dimension.Mass) UsWeights else UsVolumes
        return units.firstNotNullOfOrNull { unit ->
            val low = unit.nearest(amount * measure.size) ?: return@firstNotNullOfOrNull null
            val high = upTo?.let { unit.nearest(it * measure.size) ?: return@firstNotNullOfOrNull null }?.takeIf { it > low }
            Conversion(low, high, if ((high ?: low) > 1) unit.plural else unit.label, fraction = true)
        }
    }

    private class UsUnit(
        val label: String,
        val plural: String,
        val size: Double,
        val fractions: List<Double>,
        val min: Double,
        val max: Double = Double.MAX_VALUE,
    ) {
        /** Null unless a usable fraction lies within [CLOSE_ENOUGH] of [base] grams or ml. */
        fun nearest(base: Double): Double? {
            val amount = base / size
            val whole = floor(amount)
            // Large amounts take only halves, as Quantities shows them.
            val parts = listOf(0.0, 1.0) + if (amount >= Quantities.HALVES_FROM) listOf(0.5) else fractions
            val best = parts.map { whole + it }.filter { it in min..max }.minByOrNull { abs(it - amount) } ?: return null
            return best.takeIf { abs(best - amount) <= amount * CLOSE_ENOUGH }
        }
    }
}
