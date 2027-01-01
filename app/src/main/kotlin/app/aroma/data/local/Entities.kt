package app.aroma.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Meal
import app.aroma.core.model.RecipeTime
import java.time.LocalDate

/** [updatedAt] is for the content, [userUpdatedAt] for rating, favorite and cooking. */
@Entity(
    tableName = "recipe",
    indices = [Index("createdAt"), Index("readyMinutes"), Index("lastCooked")],
)
data class RecipeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val photoId: String?,
    val servings: Double,
    val yieldText: String?,
    @Embedded(prefix = "prep_") val prepTime: RecipeTime?,
    @Embedded(prefix = "cook_") val cookTime: RecipeTime?,
    @Embedded(prefix = "total_") val totalTime: RecipeTime?,
    val readyMinutes: Int?,
    val rating: Double?,
    val favorite: Boolean,
    val lastCooked: Long?,
    val sourceUrl: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val userUpdatedAt: Long,
)

@Entity(
    tableName = "ingredient",
    primaryKeys = ["recipeId", "position"],
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
)
data class IngredientEntity(
    val recipeId: String,
    val position: Int,
    val id: String,
    val section: String?,
    val quantity: Double,
    @Embedded(prefix = "unit_") val unit: IngredientUnit?,
    @Embedded(prefix = "food_") val food: IngredientFood?,
    val note: String,
    val linkedRecipe: String?,
)

@Entity(
    tableName = "step",
    primaryKeys = ["recipeId", "position"],
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
)
data class StepEntity(
    val recipeId: String,
    val position: Int,
    val id: String,
    val title: String?,
    val text: String,
    val ingredientIds: String,
    val durationSeconds: Int?,
)

@Entity(
    tableName = "recipe_note",
    primaryKeys = ["recipeId", "position"],
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
)
data class NoteEntity(
    val recipeId: String,
    val position: Int,
    val title: String,
    val text: String,
)

@Entity(
    tableName = "nutrition",
    primaryKeys = ["recipeId", "kind"],
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
)
data class NutritionEntity(val recipeId: String, val kind: String, val value: String)

enum class OrganizerType { Category, Tag, Tool }

@Entity(
    tableName = "organizer",
    indices = [Index(value = ["type", "key"], unique = true)],
)
data class OrganizerEntity(
    @PrimaryKey val id: String,
    val type: OrganizerType,
    val name: String,
    val key: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "recipe_organizer",
    primaryKeys = ["recipeId", "organizerId"],
    foreignKeys = [
        ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE),
        ForeignKey(OrganizerEntity::class, ["id"], ["organizerId"], onDelete = CASCADE),
    ],
    indices = [Index("organizerId")],
)
data class RecipeOrganizerEntity(val recipeId: String, val organizerId: String, val position: Int)

@Entity(tableName = "cookbook")
data class CookbookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val position: Int,
    val rule: CookbookRule,
    val updatedAt: Long,
)

/** Membership in a cookbook whose Mealie rule Aroma cannot read, as Mealie last reported it. */
@Entity(
    tableName = "cookbook_recipe",
    primaryKeys = ["cookbookId", "recipeId"],
    foreignKeys = [
        ForeignKey(CookbookEntity::class, ["id"], ["cookbookId"], onDelete = CASCADE),
        ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE),
    ],
    indices = [Index("recipeId")],
)
data class CookbookRecipeEntity(val cookbookId: String, val recipeId: String)

@Entity(
    tableName = "cooked",
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
    indices = [Index("recipeId")],
)
data class CookedEntity(
    @PrimaryKey val id: String,
    val recipeId: String,
    val cookedAt: Long,
)

@Entity(
    tableName = "meal_plan",
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
    indices = [Index("day"), Index("recipeId")],
)
data class MealPlanEntity(
    @PrimaryKey val id: String,
    val day: LocalDate,
    val meal: Meal,
    val recipeId: String?,
    val title: String,
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "shopping_list")
data class ShoppingListEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** [position] is the order new lists start from. */
@Entity(
    tableName = "aisle",
    indices = [Index(value = ["key"], unique = true)],
)
data class AisleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val key: String,
    val position: Int,
    val updatedAt: Long,
)

@Entity(
    tableName = "shopping_list_aisle",
    primaryKeys = ["listId", "aisleId"],
    foreignKeys = [
        ForeignKey(ShoppingListEntity::class, ["id"], ["listId"], onDelete = CASCADE),
        ForeignKey(AisleEntity::class, ["id"], ["aisleId"], onDelete = CASCADE),
    ],
    indices = [Index("aisleId")],
)
data class ListAisleEntity(val listId: String, val aisleId: String, val position: Int)

@Entity(
    tableName = "shopping_item",
    foreignKeys = [
        ForeignKey(ShoppingListEntity::class, ["id"], ["listId"], onDelete = CASCADE),
        ForeignKey(AisleEntity::class, ["id"], ["aisleId"], onDelete = SET_NULL),
    ],
    indices = [Index("listId"), Index("aisleId")],
)
data class ShoppingItemEntity(
    @PrimaryKey val id: String,
    val listId: String,
    val position: Int,
    val checked: Boolean = false,
    val quantity: Double = 0.0,
    @Embedded(prefix = "unit_") val unit: IngredientUnit? = null,
    @Embedded(prefix = "food_") val food: IngredientFood? = null,
    val note: String,
    val aisleId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** The name stays when the recipe is deleted. */
@Entity(
    tableName = "shopping_item_recipe",
    primaryKeys = ["itemId", "recipeId"],
    foreignKeys = [ForeignKey(ShoppingItemEntity::class, ["id"], ["itemId"], onDelete = CASCADE)],
)
data class ItemRecipeEntity(val itemId: String, val recipeId: String, val name: String)

@Entity(
    tableName = "aisle_memory",
    foreignKeys = [ForeignKey(AisleEntity::class, ["id"], ["aisleId"], onDelete = CASCADE)],
    indices = [Index("aisleId")],
)
data class AisleMemoryEntity(
    @PrimaryKey val key: String,
    val aisleId: String,
)

/** A part of the name is found as well, so "suppe" finds "Kartoffelsuppe". */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=1"], notIndexed = ["recipeId", "nameKey"])
@Entity(tableName = "recipe_search")
data class RecipeSearchEntity(
    val recipeId: String,
    val name: String,
    val body: String,
    val nameKey: String,
)

@Entity(
    tableName = "pantry_needs",
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
)
data class PantryNeedsEntity(
    @PrimaryKey val recipeId: String,
    val format: Int,
    val recipeVersion: Long,
    val needs: String,
)
