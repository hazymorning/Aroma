package app.aroma.data.sync.mealie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class AboutDto(val version: String = "", val allowPasswordLogin: Boolean = true)

@Serializable
data class TokenDto(
    @SerialName("access_token") val accessToken: String,
)

@Serializable
data class UserDto(
    val id: String,
    val username: String = "",
    val fullName: String? = null,
    val groupId: String? = null,
)

@Serializable
data class ApiTokenDto(val id: Int, val token: String)

@Serializable
data class NameDto(val name: String)

@Serializable
data class PageDto<T>(
    @SerialName("total_pages") val totalPages: Int = 0,
    val items: List<T> = emptyList(),
)

@Serializable
data class OrganizerDto(val id: String, val name: String = "", val slug: String = "")

/** Mealie's list of recipes leaves out ingredients, steps, notes and nutrition. */
@Serializable
data class RecipeDto(
    val id: String,
    val slug: String,
    val userId: String? = null,
    val name: String = "",
    val description: String? = null,
    val image: String? = null,
    val recipeServings: Double? = null,
    val recipeYieldQuantity: Double? = null,
    val recipeYield: String? = null,
    val totalTime: String? = null,
    val prepTime: String? = null,
    val performTime: String? = null,
    val cookTime: String? = null,
    val totalTimeSeconds: Int? = null,
    val prepTimeSeconds: Int? = null,
    val performTimeSeconds: Int? = null,
    val recipeCategory: List<OrganizerDto> = emptyList(),
    val tags: List<OrganizerDto> = emptyList(),
    val tools: List<OrganizerDto> = emptyList(),
    val orgURL: String? = null,
    val dateAdded: String? = null,
    val createdAt: String? = null,
    val lastMade: String? = null,
    val updatedAt: String? = null,
    val recipeIngredient: List<IngredientDto> = emptyList(),
    val recipeInstructions: List<StepDto>? = null,
    val notes: List<NoteDto>? = null,
    val nutrition: JsonObject? = null,
)

@Serializable
data class IngredientDto(
    val quantity: Double? = null,
    val unit: UnitDto? = null,
    val food: FoodDto? = null,
    val note: String? = null,
    val display: String? = null,
    val disableAmount: Boolean = false,
    val title: String? = null,
    val originalText: String? = null,
    val referenceId: String? = null,
    val referencedRecipe: RecipeNameDto? = null,
)

@Serializable
data class UnitDto(
    val name: String = "",
    val pluralName: String? = null,
    val abbreviation: String? = null,
    val pluralAbbreviation: String? = null,
    val useAbbreviation: Boolean = false,
    val fraction: Boolean = true,
    val standardQuantity: Double? = null,
    val standardUnit: String? = null,
)

@Serializable
data class FoodDto(val name: String = "", val pluralName: String? = null, val label: LabelDto? = null)

@Serializable
data class RecipeNameDto(val name: String? = null)

@Serializable
data class StepDto(
    val id: String? = null,
    val title: String? = null,
    val text: String? = null,
    val ingredientReferences: List<IngredientReferenceDto> = emptyList(),
    val durationSeconds: Int? = null,
)

@Serializable
data class IngredientReferenceDto(val referenceId: String? = null)

@Serializable
data class NoteDto(val title: String? = null, val text: String? = null)

@Serializable
data class RatingsDto(val ratings: List<RatingDto> = emptyList())

@Serializable
data class RatingDto(val recipeId: String, val rating: Double? = null, val isFavorite: Boolean = false)

@Serializable
data class RatingUpdateDto(val rating: Double, val isFavorite: Boolean)

@Serializable
data class GroupDto(val aiProviderSettings: AiProviderSettingsDto? = null)

@Serializable
data class AiProviderSettingsDto(val aiEnabled: Boolean = false, val imageProviderEnabled: Boolean = false)

@Serializable
data class LastMadeDto(val timestamp: String)

@Serializable
data class CreateTimelineEventDto(
    val recipeId: String,
    val subject: String,
    val eventType: String,
    val timestamp: String,
)

@Serializable
data class CookbookDto(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val position: Int = 0,
    val queryFilterString: String = "",
    val queryFilter: QueryFilterDto? = null,
)

/** What a cookbook's filter asks for. Without parts, although there is a filter, Mealie could not read it either. */
@Serializable
data class QueryFilterDto(val parts: List<QueryFilterPartDto> = emptyList())

/** [logicalOperator] says how this part goes with the one before. */
@Serializable
data class QueryFilterPartDto(
    val logicalOperator: String? = null,
    val attributeName: String? = null,
    val relationalOperator: String? = null,
    val value: JsonElement? = null,
)

@Serializable
data class LabelDto(val id: String, val name: String = "")

@Serializable
data class LabelSettingDto(val labelId: String? = null, val position: Int = 0, val label: LabelDto? = null)

@Serializable
data class ShoppingListDto(
    val id: String,
    val name: String? = null,
    val listItems: List<ShoppingItemDto> = emptyList(),
    val labelSettings: List<LabelSettingDto> = emptyList(),
    val recipeReferences: List<ListRecipeReferenceDto> = emptyList(),
)

@Serializable
data class ShoppingItemDto(
    val id: String,
    val quantity: Double = 0.0,
    val unit: UnitDto? = null,
    val food: FoodDto? = null,
    val note: String? = null,
    val checked: Boolean = false,
    val position: Int = 0,
    val label: LabelDto? = null,
    val recipeReferences: List<ItemRecipeReferenceDto> = emptyList(),
)

@Serializable
data class ItemRecipeReferenceDto(val recipeId: String? = null)

@Serializable
data class ListRecipeReferenceDto(val recipeId: String, val recipe: RecipeNameDto? = null)
