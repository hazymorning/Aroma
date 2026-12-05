package app.aroma.core.model

import java.time.LocalDate
import java.time.LocalTime

/**
 * Meal kinds, recognised by category or tag [names] since recipes have no meal field.
 * [hints] only suggest a meal, like cake for the afternoon, for the home tab's time-of-day picks.
 */
enum class Meal(private val names: List<String>, private val hints: Set<String> = emptySet()) {
    Breakfast(listOf("frühstück", "breakfast"), hints = setOf("brunch")),
    Lunch(listOf("mittagessen", "mittag", "lunch")),
    Snack(listOf("snack", "snacks", "zwischendurch", "zwischenmahlzeit"), hints = setOf("kuchen", "gebäck", "cake", "cakes")),
    Dinner(
        listOf("abendessen", "abendbrot", "dinner"),
        hints = setOf("hauptgericht", "hauptgerichte", "hauptspeise", "main", "main course", "mains"),
    ),
    Dessert(listOf("nachtisch", "dessert", "desserts", "nachspeise", "nachspeisen")),
    Side(listOf("beilage", "beilagen", "side", "sides", "side dish", "side dishes")),
    Drink(listOf("getränk", "getränke", "drink", "drinks", "beverage", "beverages")),
    ;

    /** Organizer names for this meal or its hints, as spelled. */
    fun namesIn(organizers: Organizers): List<String> =
        (organizers.categories + organizers.tags)
            .map { it.name }
            .filter { it.key() in names || it.key() in hints }
            .distinct()

    val mealType: MealType
        get() =
            when (this) {
                Breakfast -> MealType.Breakfast
                Lunch -> MealType.Lunch
                Snack -> MealType.Snack
                Dinner -> MealType.Dinner
                Dessert -> MealType.Dessert
                Side -> MealType.Side
                Drink -> MealType.Drink
            }

    /** Only [names] count, not [hints]. */
    fun matches(organizer: Organizer): Boolean = organizer.name.key() in names

    /** Prefers an [available] category called [label], then any matching one, else a new one created on save. */
    fun categoryIn(available: List<Organizer>, label: String): Organizer {
        val own = available.filter(::matches)
        return own.firstOrNull { it.name.key() == label.key() }
            ?: own.minByOrNull { names.indexOf(it.name.key()) }
            ?: Organizer.new(label)
    }

    companion object {
        /** Only breakfast, lunch, snack or dinner, which follow the day. */
        fun at(time: LocalTime): Meal =
            when (time.hour) {
                in 5..10 -> Breakfast
                in 11..13 -> Lunch
                in 14..16 -> Snack
                else -> Dinner
            }
    }
}

private fun String.key() = trim().lowercase()

data class Filing(val categories: List<Organizer>, val tags: List<Organizer>) {
    val meals: Set<Meal> get() = Meal.entries.filterTo(mutableSetOf()) { meal -> (categories + tags).any(meal::matches) }

    /** Adds a [meal] category (see [Meal.categoryIn]), or removes every category and tag named for it. */
    fun toggle(meal: Meal, available: List<Organizer>, label: String): Filing =
        if (meal in meals) {
            Filing(categories.filterNot(meal::matches), tags.filterNot(meal::matches))
        } else {
            copy(categories = categories + meal.categoryIn(available, label))
        }
}

enum class MealType { Breakfast, Lunch, Dinner, Side, Snack, Drink, Dessert }

/** A planned [recipe], or a free dish described by [title] and [note]. */
data class MealPlanEntry(
    val id: String,
    val date: LocalDate,
    val type: MealType,
    val title: String,
    val note: String,
    val recipe: RecipeSummary?,
)
