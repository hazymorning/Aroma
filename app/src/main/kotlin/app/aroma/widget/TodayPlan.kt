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

    /** A landscape row: the name beside a thumbnail. */
    Line,

    /** Two or three cells in a portrait row: the name over the photo. */
    Banner,

    /** Two or three cells, two rows high: the photo above the name, as Home's Today box. */
    Cover,

    /** Four cells wide: the photo beside the name, and the coming days given the room. */
    Tonight,

    /** Three rows: the coming days, as on the plan. */
    Week,
    ;

    companion object {
        /** Lower is a landscape row. */
        private val PortraitRow = 90.dp

        /** Tall enough at two cells wide for the photo above the name. */
        private val CoverHeight = 170.dp

        /** Tonight's week fits under the photo from here, and beside it from [LongRow]. */
        val WeekBelow = 180.dp
        val LongRow = 440.dp

        /**
         * Each layout's lower corners, for the previews in the widget picker, which Android lays out at the largest
         * of them that fits. Placed widgets are laid out at their own size.
         */
        val sizes: Set<DpSize> =
            setOf(
                DpSize(WidgetSizes.Smallest, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Wide, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, PortraitRow),
                DpSize(WidgetSizes.Wide, PortraitRow),
                DpSize(LongRow, PortraitRow),
                DpSize(WidgetSizes.Narrow, CoverHeight),
                DpSize(WidgetSizes.Wide, WeekBelow),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Tall),
                DpSize(WidgetSizes.Wide, WidgetSizes.Tall),
            )

        fun at(size: DpSize): TodayLayout =
            when {
                size.width < WidgetSizes.Narrow -> Tile
                size.height < PortraitRow -> if (size.width < WidgetSizes.Wide) Tile else Line
                size.height >= WidgetSizes.Tall -> Week
                size.width >= WidgetSizes.Wide -> Tonight
                size.height >= CoverHeight -> Cover
                else -> Banner
            }
    }
}
