package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import java.time.LocalDate
import java.util.UUID

data class ShoppingListRows(
    val list: ShoppingListEntity,
    val items: List<ShoppingItemEntity>,
    val recipes: List<ItemRecipeEntity>,
    val aisles: List<AisleEntity>,
    val photos: List<DishPhoto>,
)

data class DishPhoto(val recipeId: String, val photoId: String)

data class OpenCount(val listId: String, val open: Int)

data class RecipeOnList(val recipeId: String, val listId: String)

@Dao
abstract class ShoppingDao {
    @Query("SELECT * FROM shopping_list ORDER BY createdAt, name")
    abstract suspend fun lists(): List<ShoppingListEntity>

    @Query("SELECT * FROM shopping_list WHERE id = :id")
    abstract suspend fun list(id: String): ShoppingListEntity?

    @Query("SELECT * FROM shopping_item WHERE listId = :listId ORDER BY position, createdAt")
    abstract suspend fun items(listId: String): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_item WHERE id = :id")
    abstract suspend fun item(id: String): ShoppingItemEntity?

    @Query("SELECT ir.* FROM shopping_item_recipe ir JOIN shopping_item i ON i.id = ir.itemId WHERE i.listId = :listId")
    abstract suspend fun itemRecipes(listId: String): List<ItemRecipeEntity>

    @Query("SELECT * FROM shopping_item_recipe WHERE itemId = :itemId")
    abstract suspend fun recipesOf(itemId: String): List<ItemRecipeEntity>

    @Query(
        """SELECT a.* FROM shopping_list_aisle la JOIN aisle a ON a.id = la.aisleId
        WHERE la.listId = :listId ORDER BY la.position, a.name""",
    )
    abstract suspend fun aislesOf(listId: String): List<AisleEntity>

    @Query(
        """SELECT DISTINCT r.id AS recipeId, r.photoId FROM shopping_item_recipe ir JOIN shopping_item i ON i.id = ir.itemId
        JOIN recipe r ON r.id = ir.recipeId WHERE i.listId = :listId AND r.photoId IS NOT NULL""",
    )
    protected abstract suspend fun photosOf(listId: String): List<DishPhoto>

    @Transaction
    open suspend fun rows(listId: String): ShoppingListRows? {
        val list = list(listId) ?: return null
        return ShoppingListRows(list, items(listId), itemRecipes(listId), aislesOf(listId), photosOf(listId))
    }

    @Query(
        """SELECT EXISTS(SELECT 1 FROM shopping_item_recipe r JOIN shopping_item i ON i.id = r.itemId
        WHERE r.recipeId = :recipeId AND i.checked = 0)""",
    )
    abstract suspend fun isToBuy(recipeId: String): Boolean

    /**
     * Recipes with something on a list that was put there [openSince] then and is open, or was checked off [since] then. If the
     * dish was planned between that day and [weekStart], it was bought for that. A list that still has something open comes last.
     */
    @Query(
        """SELECT r.recipeId, i.listId FROM shopping_item_recipe r JOIN shopping_item i ON i.id = r.itemId
        WHERE (i.checked = 0 AND i.updatedAt >= :openSince) OR (i.checked = 1 AND i.updatedAt >= :since AND NOT EXISTS(
        SELECT 1 FROM meal_plan m WHERE m.recipeId = r.recipeId
        AND m.day >= date(i.updatedAt / 1000, 'unixepoch', 'localtime') AND m.day < :weekStart))
        GROUP BY r.recipeId, i.listId ORDER BY MIN(i.checked) DESC""",
    )
    abstract suspend fun recipesOnLists(since: Long, openSince: Long, weekStart: LocalDate): List<RecipeOnList>

    @Query("SELECT listId, COUNT(*) AS open FROM shopping_item WHERE checked = 0 GROUP BY listId")
    abstract suspend fun openCounts(): List<OpenCount>

    @Insert
    abstract suspend fun insertList(list: ShoppingListEntity)

    @Query("UPDATE shopping_list SET name = :name, updatedAt = :at WHERE id = :id")
    abstract suspend fun renameList(id: String, name: String, at: Long): Int

    @Query("DELETE FROM shopping_list WHERE id = :id")
    abstract suspend fun deleteList(id: String)

    @Query("UPDATE shopping_list SET updatedAt = :at WHERE id = :id")
    abstract suspend fun touchList(id: String, at: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM shopping_item WHERE listId = :listId AND checked = 0")
    abstract suspend fun nextPosition(listId: String): Int

    @Upsert
    abstract suspend fun upsertItems(items: List<ShoppingItemEntity>)

    @Query("DELETE FROM shopping_item WHERE id IN (:ids)")
    abstract suspend fun deleteItems(ids: List<String>)

    @Query("DELETE FROM shopping_item WHERE listId = :listId AND checked = 1")
    abstract suspend fun deleteChecked(listId: String)

    @Upsert
    abstract suspend fun upsertItemRecipes(rows: List<ItemRecipeEntity>)

    @Query("DELETE FROM shopping_item_recipe WHERE itemId = :itemId")
    abstract suspend fun deleteItemRecipes(itemId: String)

    @Query("SELECT * FROM aisle ORDER BY position, name")
    abstract suspend fun aisles(): List<AisleEntity>

    @Query("SELECT * FROM aisle WHERE id = :id")
    abstract suspend fun aisle(id: String): AisleEntity?

    @Query("SELECT * FROM aisle WHERE `key` = :key")
    abstract suspend fun aisleByKey(key: String): AisleEntity?

    @Upsert
    abstract suspend fun upsertAisles(aisles: List<AisleEntity>)

    @Transaction
    open suspend fun addAisle(name: String, at: Long): AisleEntity {
        val last = aisles().maxOfOrNull { it.position } ?: -1
        val aisle = AisleEntity(UUID.randomUUID().toString(), name, nameKey(name), last + 1, at)
        upsertAisles(listOf(aisle))
        completeAisles()
        return aisle
    }

    @Query("DELETE FROM aisle WHERE id = :id")
    abstract suspend fun deleteAisle(id: String)

    @Query("UPDATE shopping_item SET aisleId = :into, updatedAt = :at WHERE aisleId = :from")
    protected abstract suspend fun moveItems(from: String, into: String, at: Long)

    @Query("UPDATE aisle_memory SET aisleId = :into WHERE aisleId = :from")
    protected abstract suspend fun moveMemory(from: String, into: String)

    @Transaction
    open suspend fun moveAisle(from: String, into: String, at: Long) {
        moveItems(from, into, at)
        moveMemory(from, into)
    }

    @Query("SELECT * FROM shopping_list_aisle ORDER BY listId, position")
    abstract suspend fun allListAisleRows(): List<ListAisleEntity>

    /** Aisles that [order] leaves out keep their place, and those new to the list come last. */
    @Transaction
    open suspend fun orderAisles(listId: String, order: List<String> = emptyList()) {
        val before = aislesOf(listId).map { it.id }
        val all = (before + aisles().map { it.id }).distinct()
        val next = order.filter(all::contains).distinct().iterator()
        val after = all.map { if (it in order) next.next() else it }
        if (after != before) upsertListAisles(after.mapIndexed { position, aisleId -> ListAisleEntity(listId, aisleId, position) })
    }

    @Transaction
    open suspend fun completeAisles() = lists().forEach { orderAisles(it.id) }

    @Upsert
    abstract suspend fun upsertListAisles(rows: List<ListAisleEntity>)

    @Query("SELECT aisleId FROM aisle_memory WHERE `key` = :key")
    abstract suspend fun rememberedAisle(key: String): String?

    @Upsert
    abstract suspend fun remember(row: AisleMemoryEntity)

    @Query("DELETE FROM aisle_memory WHERE `key` = :key")
    abstract suspend fun forget(key: String)
}
