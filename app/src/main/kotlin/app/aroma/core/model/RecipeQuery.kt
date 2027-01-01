package app.aroma.core.model

import java.time.LocalDate

/** [MostMade] goes by the times cooked, then by the last time. */
enum class RecipeSort { Newest, Name, Rating, LastMade, MostMade, Random }

const val QUICK_MINUTES = 30
const val LONG_AGO_WEEKS = 4L

/** Everything that is set must hold. Of several categories, tags or meals one is enough. */
data class RecipeQuery(
    val search: String = "",
    val favoritesOnly: Boolean = false,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val cookbook: String? = null,
    val mealNames: List<String> = emptyList(),
    val readyWithin: Int? = null,
    val cookedBefore: LocalDate? = null,
    val neverCooked: Boolean = false,
    /** Once also counts a recipe of which only the last time is known, as Mealie keeps it. */
    val cookedAtLeast: Int? = null,
    val minRating: Int? = null,
    /** Null for all recipes, empty for none. */
    val ids: List<String>? = null,
    val sort: RecipeSort = RecipeSort.Newest,
    /** These come first, in this order; the others follow, the newest first. */
    val first: List<String> = emptyList(),
    val seed: String? = null,
)

/** The [text] a search found a recipe by, and where in it the [words] stand. */
data class FoundLine(val text: String, val words: List<IntRange>)
