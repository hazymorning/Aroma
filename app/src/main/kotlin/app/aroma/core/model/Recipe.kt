package app.aroma.core.model

import java.time.Instant

/** [Full] for a recipe's page, [Small] for cards, rows and widgets. */
enum class PhotoSize { Full, Small }

/** A locally stored photo; a new picture always gets a new id. */
data class Photo(val id: String)

/** Whole [minutes] for a plain time, else the written [text], such as "10–15 Min." or "über Nacht". */
data class RecipeTime(val minutes: Int? = null, val text: String? = null) {
    val isEmpty: Boolean get() = (minutes ?: 0) <= 0 && text.isNullOrBlank()
}

/** A category, tag or tool; new ones have an empty id until saving creates them or matches an existing name. */
data class Organizer(val id: String, val name: String) {
    val isNew: Boolean get() = id.isEmpty()

    /** Compares by id, or by name while either one is new. */
    fun sameAs(other: Organizer): Boolean =
        if (isNew || other.isNew) name.trim().equals(other.name.trim(), ignoreCase = true) else id == other.id

    companion object {
        fun new(name: String) = Organizer(id = "", name = name.trim())
    }
}

/** A recipe without ingredients and steps, for lists; [rating] is the user's own. */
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

/** [rating], [isFavorite] and [lastCooked] are the user's own; [updatedAt] tracks content changes only. */
data class Recipe(
    val id: String,
    val name: String,
    val description: String = "",
    val photo: Photo? = null,
    val totalTime: RecipeTime? = null,
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val servings: Double = 0.0,
    /** Display-only yield, such as "1 Blech" or "ca. 24 Stück". */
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

/** [standardQuantity] times [standardUnit] defines the unit, such as 0.5 "fluid_ounce" for a tablespoon. */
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

/** [aisle] is the shop aisle's name, where known. */
data class IngredientFood(val name: String, val pluralName: String? = null, val aisle: String? = null) {
    fun label(plural: Boolean): String = if (plural && !pluralName.isNullOrBlank()) pluralName else name
}

/** A sub-recipe used as an ingredient, by name. */
data class LinkedRecipe(val name: String)

/**
 * Without [unit] and [food], [note] holds the whole line as written. [id] is stable so steps can link it,
 * and a [section] marks the first line of that section.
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

/** [ingredientIds] are the ingredients the recipe links to this step, if it links any. */
data class Step(
    val id: String,
    val title: String? = null,
    val text: String,
    val ingredientIds: List<String> = emptyList(),
    val durationSeconds: Int? = null,
)

data class RecipeNote(val title: String, val text: String)

/** [schemaName] is the property in schema.org's NutritionInformation, which Mealie uses too. */
enum class NutritionKind(val defaultUnit: String, val schemaName: String) {
    Calories("kcal", "calories"),
    Protein("g", "proteinContent"),
    Fat("g", "fatContent"),
    SaturatedFat("g", "saturatedFatContent"),
    Carbohydrates("g", "carbohydrateContent"),
    Sugar("g", "sugarContent"),
    Fiber("g", "fiberContent"),
    Sodium("mg", "sodiumContent"),
    Cholesterol("mg", "cholesterolContent"),
}

data class NutritionValue(val kind: NutritionKind, val value: String)
