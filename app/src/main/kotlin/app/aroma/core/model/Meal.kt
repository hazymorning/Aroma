package app.aroma.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * In the order of the plan. A recipe belongs to a meal through a category or tag with one of the meal's [names]. [hints]
 * only suggest a meal, as cake does for the afternoon.
 */
enum class Meal(overAt: Int, private val names: List<String>, private val hints: Set<String> = emptySet()) {
    Breakfast(overAt = 11, listOf("frühstück", "breakfast"), hints = setOf("brunch")),
    Lunch(overAt = 14, listOf("mittagessen", "mittag", "lunch")),
    Dinner(
        overAt = 21,
        listOf("abendessen", "abendbrot", "dinner"),
        hints = setOf("hauptgericht", "hauptgerichte", "hauptspeise", "main", "main course", "mains"),
    ),
    Side(overAt = 21, listOf("beilage", "beilagen", "side", "sides", "side dish", "side dishes")),
    Snack(
        overAt = 17,
        listOf("snack", "snacks", "zwischendurch", "zwischenmahlzeit"),
        hints = setOf("kuchen", "gebäck", "cake", "cakes"),
    ),
    Drink(overAt = 21, listOf("getränk", "getränke", "drink", "drinks", "beverage", "beverages")),
    Dessert(overAt = 21, listOf("nachtisch", "dessert", "desserts", "nachspeise", "nachspeisen")),
    ;

    /** From then on the next meal leads. Sides, drinks and desserts go with dinner. */
    val over: LocalTime = LocalTime.of(overAt, 0)

    fun namesIn(organizers: Organizers): List<String> = (organizers.categories + organizers.tags).filter(::suits).map { it.name }.distinct()

    fun suits(recipe: RecipeSummary): Boolean = (recipe.categories + recipe.tags).any(::suits)

    private fun suits(organizer: Organizer): Boolean = organizer.name.key() in names || organizer.name.key() in hints

    fun matches(organizer: Organizer): Boolean = organizer.name.key() in names

    /** A category called [label] comes first, then any that names the meal, else a new one. */
    fun categoryIn(available: List<Organizer>, label: String): Organizer {
        val own = available.filter(::matches)
        return own.firstOrNull { it.name.key() == label.key() }
            ?: own.minByOrNull { names.indexOf(it.name.key()) }
            ?: Organizer.new(label)
    }

    companion object {
        val CHOICES = listOf(Breakfast, Lunch, Snack, Dinner, Dessert, Side, Drink)

        fun at(time: LocalTime): Meal =
            if (time.hour < 5) Dinner else listOf(Breakfast, Lunch, Snack).firstOrNull { time < it.over } ?: Dinner
    }
}

private fun String.key() = trim().lowercase()

data class MealPlanEntry(
    val id: String,
    val date: LocalDate,
    val meal: Meal,
    val title: String,
    val note: String,
    val recipe: RecipeSummary?,
    val createdAt: Instant = Instant.EPOCH,
) {
    val name: String get() = recipe?.name ?: title.ifBlank { note }

    /** The note, unless there is none or it is the name already. */
    val remark: String? get() = note.takeIf { it.isNotBlank() && it != name }
}

/** One day's dishes as the day goes, so the afternoon's cake stands before dinner. */
fun List<MealPlanEntry>.throughTheDay(): List<MealPlanEntry> = sortedWith(compareBy({ it.meal.over }, { it.meal }))
