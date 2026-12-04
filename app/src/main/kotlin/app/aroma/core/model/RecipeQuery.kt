package app.aroma.core.model

import java.time.LocalDate

enum class RecipeSort { Newest, Name, Rating, LastMade, Random }

enum class OrganizerKind { Category, Tag }

/** What counts as quick: on the table in this many minutes or less, all in; the titles that name it say so too. */
const val QUICK_MINUTES = 30

/**
 * Which recipes to list, and in what order. Within [categories] and within [tags] any one will do; a
 * recipe must meet every kind of filter that is set.
 */
data class RecipeQuery(
    val search: String = "",
    val favoritesOnly: Boolean = false,
    /** Ids of categories. */
    val categories: List<String> = emptyList(),
    /** Ids of tags. */
    val tags: List<String> = emptyList(),
    /** The id of the cookbook whose recipes to list. */
    val cookbook: String? = null,
    /** Names of the categories and tags of one meal; a recipe in any of them matches. */
    val mealNames: List<String> = emptyList(),
    /** The most minutes a recipe may take all in. */
    val readyWithin: Int? = null,
    /** Only recipes cooked before, but not since, this day. */
    val cookedBefore: LocalDate? = null,
    val sort: RecipeSort = RecipeSort.Newest,
    /** Orders [RecipeSort.Random] the same way for as long as it stays the same. */
    val seed: String? = null,
)

data class Organizers(val categories: List<Organizer> = emptyList(), val tags: List<Organizer> = emptyList())
