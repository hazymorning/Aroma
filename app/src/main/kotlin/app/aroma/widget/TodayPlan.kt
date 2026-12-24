package app.aroma.widget

import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.Photo
import app.aroma.core.model.throughTheDay
import java.time.LocalDate
import java.time.LocalDateTime

internal data class PlanDay(val date: LocalDate, val meals: List<MealPlanEntry>)

internal data class TodayPlan(val today: LocalDate, val days: List<PlanDay>, val next: MealPlanEntry?) {
    val day: PlanDay get() = days.first()
    val showsToday: Boolean get() = day.date == today
    val photos: Set<Photo> get() = days.flatMap { it.meals }.mapNotNull { it.recipe?.photo }.toSet()
}

/** Shows today until dinner is over, then tomorrow, led by the first meal not yet over, else the last. */
internal fun todayPlan(entries: List<MealPlanEntry>, now: LocalDateTime): TodayPlan {
    val today = now.toLocalDate()
    val first = if (now.toLocalTime() < Meal.Dinner.over) today else today.plusDays(1)
    val byDay = entries.groupBy { it.date }
    val days = (0 until SHOWN_DAYS).map { first.plusDays(it) }.map { PlanDay(it, byDay[it].orEmpty().throughTheDay()) }
    val meals = days.first().meals
    return TodayPlan(today, days, next = meals.firstOrNull { it.date.atTime(it.meal.over) > now } ?: meals.lastOrNull())
}

internal fun nextChange(now: LocalDateTime): LocalDateTime {
    val today = now.toLocalDate()
    return (Meal.entries.map { today.atTime(it.over) } + today.plusDays(1).atStartOfDay()).filter { it > now }.min()
}

internal const val SHOWN_DAYS = 7L
