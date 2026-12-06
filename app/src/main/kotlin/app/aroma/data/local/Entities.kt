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

/*
 * The single source of truth for screens and widgets. Times are epoch millis, days ISO dates that sort as text.
 * Mealie sync state lives in separate tables.
 */

/**
 * [updatedAt] tracks content, [userUpdatedAt] rating, favorite and cooking. [readyMinutes] is derived
 * on save so "ready in 30 minutes" can be queried in SQL.
 */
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
    @Embedded(prefix = "prep_") val prepTime: TimeColumns?,
    @Embedded(prefix = "cook_") val cookTime: TimeColumns?,
    @Embedded(prefix = "total_") val totalTime: TimeColumns?,
    val readyMinutes: Int?,
    val rating: Double?,
    val favorite: Boolean,
    val lastCooked: Long?,
    val sourceUrl: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val userUpdatedAt: Long,
)

/** A recipe time as minutes or as written text. */
data class TimeColumns(val minutes: Int?, val text: String?)

/** All columns are null for a line without a unit. */
data class UnitColumns(
    val name: String?,
    val pluralName: String?,
    val abbreviation: String?,
    val pluralAbbreviation: String?,
    val useAbbreviation: Boolean?,
    val useFraction: Boolean?,
    val standardQuantity: Double?,
    val standardUnit: String?,
)

/** Null for a line without a food; [aisle] is an aisle name, if known. */
data class FoodColumns(val name: String?, val pluralName: String?, val aisle: String?)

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
    @Embedded(prefix = "unit_") val unit: UnitColumns?,
    @Embedded(prefix = "food_") val food: FoodColumns?,
    val note: String,
    val linkedRecipe: String?,
)

/** [ingredientIds] is a space-separated list of ingredient ids. */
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

/** [key] is the [nameKey] of the name, unique per [type]. */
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

/** [rule] is JSON from [CookbookRules]. */
@Entity(tableName = "cookbook")
data class CookbookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val position: Int,
    val rule: String,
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

/** One row per time a recipe was cooked. */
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

/** A planned meal: a recipe, or a free-text [title] and [note]. */
@Entity(
    tableName = "meal_plan",
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["recipeId"], onDelete = CASCADE)],
    indices = [Index("day"), Index("recipeId")],
)
data class MealPlanEntity(
    @PrimaryKey val id: String,
    val day: String,
    val meal: String,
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

/** [position] is the order new lists start from; [key] is unique. */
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

/** An aisle's position in one list; every list has a row for every aisle. */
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
    val checked: Boolean,
    val quantity: Double,
    @Embedded(prefix = "unit_") val unit: UnitColumns?,
    @Embedded(prefix = "food_") val food: FoodColumns?,
    val note: String,
    val aisleId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** The recipe an item was added for; no foreign key, so the name stays after the recipe is deleted. */
@Entity(
    tableName = "shopping_item_recipe",
    primaryKeys = ["itemId", "recipeId"],
    foreignKeys = [ForeignKey(ShoppingItemEntity::class, ["id"], ["itemId"], onDelete = CASCADE)],
)
data class ItemRecipeEntity(val itemId: String, val recipeId: String, val name: String)

/** The aisle last chosen for items with this [key]. */
@Entity(
    tableName = "aisle_memory",
    foreignKeys = [ForeignKey(AisleEntity::class, ["id"], ["aisleId"], onDelete = CASCADE)],
    indices = [Index("aisleId")],
)
data class AisleMemoryEntity(
    @PrimaryKey val key: String,
    val aisleId: String,
)

/**
 * Case- and accent-insensitive FTS4 row. [nameKey] is unindexed and matched with LIKE, so "suppe" finds
 * "Kartoffelsuppe".
 */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=1"], notIndexed = ["recipeId", "nameKey"])
@Entity(tableName = "recipe_search")
data class RecipeSearchEntity(
    val recipeId: String,
    val name: String,
    val body: String,
    val nameKey: String,
)

/** Cached pantry parse; stale when [format] or [recipeVersion] no longer match. */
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
