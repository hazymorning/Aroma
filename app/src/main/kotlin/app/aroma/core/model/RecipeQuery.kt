package app.aroma.core.model

import java.time.LocalDate

enum class RecipeSort { Newest, Name, Rating, LastMade, Random }

enum class OrganizerKind { Category, Tag }

/** Total minutes for a recipe to count as quick; titles state this number too, so change them together. */
const val QUICK_MINUTES = 30

/** Any one of [categories] or of [tags] matches, but every filter that is set must hold. */
data class RecipeQuery(
    val search: String = "",
    val favoritesOnly: Boolean = false,
    /** Ids of categories. */
    val categories: List<String> = emptyList(),
    /** Ids of tags. */
    val tags: List<String> = emptyList(),
    /** Cookbook id. */
    val cookbook: String? = null,
    /** Category and tag names of one meal; any of them matches. */
    val mealNames: List<String> = emptyList(),
    /** Maximum total minutes. */
    val readyWithin: Int? = null,
    /** Only recipes last cooked before this day. */
    val cookedBefore: LocalDate? = null,
    val sort: RecipeSort = RecipeSort.Newest,
    /** The same seed gives the same [RecipeSort.Random] order. */
    val seed: String? = null,
)

data class Organizers(val categories: List<Organizer> = emptyList(), val tags: List<Organizer> = emptyList())
