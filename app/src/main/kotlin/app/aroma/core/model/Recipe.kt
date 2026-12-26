package app.aroma.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

enum class PhotoSize { Full, Small }

/** A new picture always gets a new id. */
@Serializable
data class Photo(val id: String)

/** [minutes] for a plain time, else the [text] as it was written, such as "10–15 Min." or "über Nacht". */
@Serializable
data class RecipeTime(val minutes: Int? = null, val text: String? = null) {
    val isEmpty: Boolean get() = (minutes ?: 0) <= 0 && text.isNullOrBlank()
}

data class RecipeSummary(
    val id: String,
    val name: String,
    val description: String = "",
    val photo: Photo? = null,
    val totalTime: RecipeTime? = null,
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val isFavorite: Boolean = false,
    val categories: List<Organizer> = emptyList(),
    val tags: List<Organizer> = emptyList(),
) {
    val organizers: Organizers get() = Organizers(categories, tags)
}

/** [updatedAt] is for the content, not for rating, favorite and cooking. */
data class Recipe(
    val id: String,
    val name: String,
    val description: String = "",
    val photo: Photo? = null,
    val totalTime: RecipeTime? = null,
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val servings: Double = 0.0,
    /** How much the recipe makes, such as "1 Blech" or "ca. 24 Stück". */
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
    val organizers: Organizers get() = Organizers(categories, tags)
}

/** [standardQuantity] of [standardUnit] make one of these, such as 0.5 "fluid_ounce" a tablespoon. */
@Serializable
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

@Serializable
data class IngredientFood(val name: String, val pluralName: String? = null, val aisle: String? = null) {
    fun label(plural: Boolean): String = if (plural && !pluralName.isNullOrBlank()) pluralName else name
}

/**
 * Without [unit] and [food], [note] holds the whole line as it was written. A [section] starts with the first line that
 * names it. [linkedRecipe] is a recipe used as an ingredient.
 */
@Serializable
data class Ingredient(
    val id: String,
    val section: String? = null,
    val quantity: Double = 0.0,
    val unit: IngredientUnit? = null,
    val food: IngredientFood? = null,
    val note: String = "",
    val linkedRecipe: String? = null,
) {
    val isParsed: Boolean get() = unit != null || food != null
}

@Serializable
data class Step(
    val id: String,
    val title: String? = null,
    val text: String,
    @SerialName("ingredients") val ingredientIds: List<String> = emptyList(),
    val durationSeconds: Int? = null,
)

@Serializable
data class RecipeNote(val title: String = "", val text: String = "")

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
