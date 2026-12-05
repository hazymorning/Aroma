package app.aroma.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** [meals] are in time-of-day order. */
internal data class PlanDay(val date: LocalDate, val meals: List<MealPlanEntry>)

/** [days] start at the day shown; [next] is the meal the widget leads with, if that day has any. */
internal data class TodayPlan(val today: LocalDate, val days: List<PlanDay>, val next: MealPlanEntry?) {
    val day: PlanDay get() = days.first()
}

/** Shows today until dinner is over, then tomorrow, led by the first meal not yet over, else the last. */
internal fun todayPlan(entries: List<MealPlanEntry>, now: LocalDateTime, dayCount: Int = SHOWN_DAYS): TodayPlan {
    val time = now.toLocalTime()
    val today = now.toLocalDate()
    val first = if (time < DINNER_OVER) today else today.plusDays(1)
    val byDay = entries.groupBy { it.date }
    val days = (0 until dayCount).map { first.plusDays(it.toLong()) }.map { PlanDay(it, byDay[it].orEmpty().sortedWith(ByTimeOfDay)) }
    val meals = days.first().meals
    val next = if (first == today) meals.firstOrNull { time < it.type.over } ?: meals.lastOrNull() else meals.firstOrNull()
    return TodayPlan(today, days, next)
}

/** The next meal end or midnight, whichever comes first. */
internal fun nextChange(now: LocalDateTime): LocalDateTime {
    val later =
        MealType.entries
            .map { it.over }
            .filter { it > now.toLocalTime() }
            .minOrNull()
    return later?.let { now.toLocalDate().atTime(it) } ?: now.toLocalDate().plusDays(1).atStartOfDay()
}

/** Measured on zoned times, so a DST night still ends at local midnight. */
internal fun untilNextChange(now: LocalDateTime, zone: ZoneId): Duration = Duration.between(now.atZone(zone), nextChange(now).atZone(zone))

/** When the widget moves on from a meal of this type. */
internal val MealType.over: LocalTime
    get() =
        when (this) {
            MealType.Breakfast -> LocalTime.of(11, 0)
            MealType.Lunch -> LocalTime.of(14, 0)
            MealType.Snack -> LocalTime.of(17, 0)
            MealType.Dinner, MealType.Side, MealType.Drink, MealType.Dessert -> DINNER_OVER
        }

private val DINNER_OVER: LocalTime = LocalTime.of(21, 0)

/** Sides, drinks and desserts end with dinner, so the type's order breaks the tie. */
private val ByTimeOfDay = compareBy<MealPlanEntry>({ it.type.over }, { it.type.ordinal })

/** A week, which the cached plan always covers. */
internal const val SHOWN_DAYS = 7

/**
 * Breakpoints fall between cell counts in both orientations. A phone cell is about 57-100 x 100-120 dp in
 * portrait and 127-200 x 51-70 dp in landscape, minimums per Android's widget size guide.
 */
internal enum class TodayLayout {
    /** One cell: the lead meal's photo only. */
    Tile,

    /** About 2x1: the name over the darkened photo. */
    Banner,

    /** Four cells in a landscape row: the name beside a thumbnail. */
    Line,

    /** About 2x2: a full-bleed photo with the name at the bottom. */
    Cover,

    /** Wide: the photo beside the day's meals. */
    PhotoAndDay,

    /** Tall: a header over the coming days. */
    Week,
    ;

    companion object {
        /** Lower is a landscape row; from here a portrait row fits the meal type over three name lines. */
        val PortraitRow = 90.dp

        /** Four landscape cells: too long and thin for words over a photo. */
        private val LongRow = 440.dp

        /** Tall enough at two cells wide for the photo above the name. */
        private val CoverHeight = 170.dp

        /**
         * Each layout's lower corners, forming a grid at every boundary, so the size the launcher picks (largest fit
         * on Android 12+, closest fit before) maps through [at] to the layout of the real size.
         */
        val sizes: Set<DpSize> =
            setOf(
                DpSize(WidgetSizes.Smallest, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Wide, WidgetSizes.Smallest),
                DpSize(LongRow, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, PortraitRow),
                DpSize(WidgetSizes.Wide, PortraitRow),
                DpSize(LongRow, PortraitRow),
                DpSize(WidgetSizes.Narrow, CoverHeight),
                DpSize(WidgetSizes.Wide, CoverHeight),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Tall),
                DpSize(WidgetSizes.Wide, WidgetSizes.Tall),
                DpSize(LongRow, WidgetSizes.Tall),
            )

        fun at(size: DpSize): TodayLayout =
            when {
                size.width < WidgetSizes.Narrow -> Tile
                size.height < PortraitRow && size.width < WidgetSizes.Wide -> Tile
                size.height < PortraitRow && size.width < LongRow -> Banner
                size.height < PortraitRow -> Line
                size.height >= WidgetSizes.Tall -> Week
                size.width >= WidgetSizes.Wide -> PhotoAndDay
                size.height >= CoverHeight -> Cover
                else -> Banner
            }
    }
}
