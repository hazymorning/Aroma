package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

/**
 * The phone's own data whole, as a backup reads it and a restore writes it: every table of the
 * content, none of what a sync keeps for itself.
 */
@Dao
abstract class BackupDao {
    @Query("SELECT * FROM recipe ORDER BY name")
    abstract suspend fun recipes(): List<RecipeEntity>

    @Query("SELECT * FROM cooked ORDER BY cookedAt")
    abstract suspend fun cooked(): List<CookedEntity>

    @Query("SELECT * FROM organizer")
    abstract suspend fun organizers(): List<OrganizerEntity>

    @Query("SELECT * FROM cookbook ORDER BY position, name")
    abstract suspend fun cookbooks(): List<CookbookEntity>

    @Query("SELECT * FROM cookbook_recipe")
    abstract suspend fun cookbookRecipes(): List<CookbookRecipeEntity>

    @Query("SELECT * FROM meal_plan ORDER BY day, createdAt")
    abstract suspend fun mealPlan(): List<MealPlanEntity>

    @Query("SELECT * FROM shopping_list ORDER BY createdAt, name")
    abstract suspend fun shoppingLists(): List<ShoppingListEntity>

    @Query("SELECT * FROM aisle ORDER BY position, name")
    abstract suspend fun aisles(): List<AisleEntity>

    @Query("SELECT * FROM shopping_list_aisle ORDER BY listId, position")
    abstract suspend fun listAisles(): List<ListAisleEntity>

    @Query("SELECT * FROM shopping_item ORDER BY listId, position, createdAt")
    abstract suspend fun shoppingItems(): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_item_recipe")
    abstract suspend fun itemRecipes(): List<ItemRecipeEntity>

    @Query("SELECT * FROM aisle_memory")
    abstract suspend fun aisleMemory(): List<AisleMemoryEntity>

    @Upsert
    abstract suspend fun upsertOrganizers(rows: List<OrganizerEntity>)

    @Upsert
    abstract suspend fun upsertCooked(rows: List<CookedEntity>)

    @Upsert
    abstract suspend fun upsertCookbooks(rows: List<CookbookEntity>)

    @Upsert
    abstract suspend fun upsertCookbookRecipes(rows: List<CookbookRecipeEntity>)

    @Upsert
    abstract suspend fun upsertMealPlan(rows: List<MealPlanEntity>)

    @Upsert
    abstract suspend fun upsertShoppingLists(rows: List<ShoppingListEntity>)

    @Upsert
    abstract suspend fun upsertAisles(rows: List<AisleEntity>)

    @Upsert
    abstract suspend fun upsertListAisles(rows: List<ListAisleEntity>)

    @Upsert
    abstract suspend fun upsertShoppingItems(rows: List<ShoppingItemEntity>)

    @Upsert
    abstract suspend fun upsertItemRecipes(rows: List<ItemRecipeEntity>)

    @Upsert
    abstract suspend fun upsertAisleMemory(rows: List<AisleMemoryEntity>)

    /** Empties every table of the content; what hangs on a recipe, a list or an aisle goes with it. */
    @Query("DELETE FROM recipe")
    abstract suspend fun clearRecipes()

    @Query("DELETE FROM recipe_search")
    abstract suspend fun clearSearch()

    @Query("DELETE FROM organizer")
    abstract suspend fun clearOrganizers()

    @Query("DELETE FROM cookbook")
    abstract suspend fun clearCookbooks()

    @Query("DELETE FROM meal_plan")
    abstract suspend fun clearMealPlan()

    @Query("DELETE FROM shopping_list")
    abstract suspend fun clearShoppingLists()

    @Query("DELETE FROM aisle")
    abstract suspend fun clearAisles()

    @Query("DELETE FROM aisle_memory")
    abstract suspend fun clearAisleMemory()

    /** Empties the content, for a restore that replaces it; call within a transaction. */
    open suspend fun clearContent() {
        clearMealPlan()
        clearCookbooks()
        clearShoppingLists()
        clearAisleMemory()
        clearAisles()
        clearRecipes()
        clearSearch()
        clearOrganizers()
    }
}
