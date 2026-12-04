package app.aroma.core.model

import java.time.Instant

/** The sizes the phone keeps a photo in: whole, for a recipe's page, and small, for cards, rows and widgets. */
enum class PhotoSize { Full, Small }

/** A photo the phone keeps, by its id; a new picture comes with a new id. The photo store finds its file in the size asked for. */
data class Photo(val id: String)

/**
 * A time as a recipe gives it: whole [minutes] where it is one plain time, or else the [text] it is
 * written in, such as "10–15 Min." or "über Nacht", which pages read as well as they can.
 */
data class RecipeTime(val minutes: Int? = null, val text: String? = null) {
    val isEmpty: Boolean get() = (minutes ?: 0) <= 0 && text.isNullOrBlank()
}

/** A category, tag or tool. One the user just named has no id yet: saving makes it, or takes the one of that name. */
data class Organizer(val id: String, val name: String) {
    val isNew: Boolean get() = id.isEmpty()

    /** The same organizer: by id, or by name while one of them is not made yet. */
    fun sameAs(other: Organizer): Boolean =
        if (isNew || other.isNew) name.trim().equals(other.name.trim(), ignoreCase = true) else id == other.id

    companion object {
        fun new(name: String) = Organizer(id = "", name = name.trim())
    }
}

/** A recipe as lists show it: without its ingredients and steps. [rating] is the user's own. */
data class RecipeSummary(
    val id: String,
    val name: String,
    val description: String = "",
    val photo: Photo? = null,
    val totalTime: RecipeTime? = null,
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val servings: Double = 0.0,
    val rating: Double? = null,
    val isFavorite: Boolean = false,
    val categories: List<Organizer> = emptyList(),
    val tags: List<Organizer> = emptyList(),
)

/** A whole recipe. [rating], [isFavorite] and [lastCooked] are the user's own; [updatedAt] is when its content last changed. */
data class Recipe(
    val id: String,
    val name: String,
    val description: String = "",
    val photo: Photo? = null,
    val totalTime: RecipeTime? = null,
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val servings: Double = 0.0,
    /** The yield as the recipe writes it ("1 Blech", "ca. 24 Stück"), only for showing it. */
    val yieldText: String? = null,
    val rating: Double? = null,
    val isFavorite: Boolean = false,
    val lastCooked: Instant? = null,
    val categories: List<Organizer> = emptyList(),
    val tags: List<Organizer> = emptyList(),
    val tools: List<Organizer> = emptyList(),
    val sourceUrl: String? = null,
    val ingredients: List<Ingredient> = emptyList(),
    val steps: List<Step> = emptyList(),
    val notes: List<RecipeNote> = emptyList(),
    val nutrition: List<NutritionValue> = emptyList(),
    val createdAt: Instant = Instant.EPOCH,
    val updatedAt: Instant = Instant.EPOCH,
) {
    val summary: RecipeSummary
        get() =
            RecipeSummary(
                id = id,
                name = name,
                description = description,
                photo = photo,
                totalTime = totalTime,
                prepTime = prepTime,
                cookTime = cookTime,
                servings = servings,
                rating = rating,
                isFavorite = isFavorite,
                categories = categories,
                tags = tags,
            )
}

/**
 * A unit of measure. A unit may say what it is in standard terms: [standardQuantity] times
 * [standardUnit], such as 0.5 "fluid_ounce" for a tablespoon.
 */
data class IngredientUnit(
    val name: String,
    val pluralName: String? = null,
    val abbreviation: String = "",
    val pluralAbbreviation: String? = null,
    val useAbbreviation: Boolean = false,
    val useFraction: Boolean = true,
    val standardQuantity: Double? = null,
    val standardUnit: String? = null,
) {
    fun label(plural: Boolean): String {
        if (useAbbreviation && abbreviation.isNotBlank()) {
            return if (plural && !pluralAbbreviation.isNullOrBlank()) pluralAbbreviation else abbreviation
        }
        return if (plural && !pluralName.isNullOrBlank()) pluralName else name
    }
}

/** A food, with the [aisle] of the shop it is found in, by name, where that is known. */
data class IngredientFood(val name: String, val pluralName: String? = null, val aisle: String? = null) {
    fun label(plural: Boolean): String = if (plural && !pluralName.isNullOrBlank()) pluralName else name
}

/** Another recipe an ingredient is made of, by its name. */
data class LinkedRecipe(val name: String)

/**
 * One line of a recipe's ingredients: a [quantity] of a [food] in a [unit] with a [note], or, without
 * unit and food, the line as written in [note]. [id] stays with the line, so steps can name it. A line
 * with a [section] starts the section of that title.
 */
data class Ingredient(
    val id: String,
    val section: String? = null,
    val quantity: Double = 0.0,
    val unit: IngredientUnit? = null,
    val food: IngredientFood? = null,
    val note: String = "",
    val linkedRecipe: LinkedRecipe? = null,
) {
    val isParsed: Boolean get() = unit != null || food != null
}

/** A step of a recipe, with the [ingredientIds] it uses where the recipe says so, and its own time where it has one. */
data class Step(
    val id: String,
    val title: String? = null,
    val text: String,
    val ingredientIds: List<String> = emptyList(),
    val durationSeconds: Int? = null,
)

data class RecipeNote(val title: String, val text: String)

enum class NutritionKind(val defaultUnit: String) {
    Calories("kcal"),
    Protein("g"),
    Fat("g"),
    SaturatedFat("g"),
    Carbohydrates("g"),
    Sugar("g"),
    Fiber("g"),
    Sodium("mg"),
    Cholesterol("mg"),
}

data class NutritionValue(val kind: NutritionKind, val value: String)
