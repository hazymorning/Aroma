package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

data class RecipeName(val id: String, val name: String, val mealieId: String?)

@Dao
abstract class BackupDao {
    @Query(
        """SELECT r.id, r.name, m.mealieId FROM recipe r
        LEFT JOIN mealie_recipe m ON m.localId = r.id AND m.complete = 1 ORDER BY r.name""",
    )
    abstract suspend fun recipes(): List<RecipeName>

    @Query(
        """SELECT NOT EXISTS (SELECT 1 FROM recipe) AND NOT EXISTS (SELECT 1 FROM meal_plan)
        AND NOT EXISTS (SELECT 1 FROM shopping_list)""",
    )
    abstract suspend fun isEmpty(): Boolean

    @Query("SELECT * FROM organizer")
    abstract suspend fun organizers(): List<OrganizerEntity>

    @Query("SELECT * FROM meal_plan ORDER BY day, createdAt")
    abstract suspend fun mealPlan(): List<MealPlanEntity>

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
    abstract suspend fun upsertMealPlan(rows: List<MealPlanEntity>)

    @Upsert
    abstract suspend fun upsertShoppingLists(rows: List<ShoppingListEntity>)

    @Upsert
    abstract suspend fun upsertAisleMemory(rows: List<AisleMemoryEntity>)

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
