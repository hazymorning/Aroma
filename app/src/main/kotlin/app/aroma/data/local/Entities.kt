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
 * The phone's own data, the one copy every screen and widget reads and writes. Times are milliseconds
 * since 1970, days ISO dates ("2026-11-24"), which sort as they are written. What a sync with Mealie
 * keeps for itself lives in tables of its own, apart from these.
 */

/**
 * A recipe without its lists. [updatedAt] is when its content last changed, [userUpdatedAt] when the
 * user last rated, saved or cooked it. [readyMinutes] is how long it takes all in, worked out as it is
 * saved, so "ready in 30 minutes" is a question the database answers.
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

/** A time of a recipe: its minutes, or the words it is written in. */
data class TimeColumns(val minutes: Int?, val text: String?)

/** A unit of measure, all of it null for a line without one. */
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

/** A food, null for a line without one, with the aisle it is found in, by name, where that is known. */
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

/** A step; [ingredientIds] are the ids of the ingredients it uses, one after another, apart by a space. */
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

/** What an organizer is. */
enum class OrganizerType { Category, Tag, Tool }

/** A category, tag or tool; [key] is its name as names are compared, one of each per [type]. */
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

/** A cookbook; its [rule] is kept as [CookbookRules] writes it. */
@Entity(tableName = "cookbook")
data class CookbookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val position: Int,
    val rule: String,
    val updatedAt: Long,
)

/** A recipe a cookbook of a rule Aroma cannot read holds, as Mealie last said. */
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

/** A time a recipe was cooked. */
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

/** A meal planned for a [day], of a recipe or of its own [title] and [note]. */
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

/** An aisle of the shop, [position] its place in the order new lists start from; one of each [key]. */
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

/** The place of an aisle in a list's order: every list has every aisle, in an order of its own. */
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

/** A recipe an item is on its list for, by name, which stays when the recipe goes. */
@Entity(
    tableName = "shopping_item_recipe",
    primaryKeys = ["itemId", "recipeId"],
    foreignKeys = [ForeignKey(ShoppingItemEntity::class, ["id"], ["itemId"], onDelete = CASCADE)],
)
data class ItemRecipeEntity(val itemId: String, val recipeId: String, val name: String)

/** The aisle something typed onto a list was filed under last, by what it is ([key]). */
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
 * A recipe's words for the full-text search: its [name], and in [body] its description, ingredients,
 * steps, notes, categories and tags. Accents and case do not count. [nameKey] is the name as
 * [nameKey] compares names, for a word found inside it, as "suppe" in "Kartoffelsuppe".
 */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=1"], notIndexed = ["recipeId", "nameKey"])
@Entity(tableName = "recipe_search")
data class RecipeSearchEntity(
    val recipeId: String,
    val name: String,
    val body: String,
    val nameKey: String,
)

/** What a recipe's lines ask for, as the pantry reads them in [format], for the recipe as it was at [recipeVersion]. */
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
