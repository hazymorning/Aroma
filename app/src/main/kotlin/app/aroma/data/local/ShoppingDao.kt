package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert

data class ShoppingListRows(
    val list: ShoppingListEntity,
    val items: List<ShoppingItemEntity>,
    val recipes: List<ItemRecipeEntity>,
    val aisles: List<AisleEntity>,
)

/** Unchecked items on the list [listId]. */
data class OpenCount(val listId: String, val open: Int)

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

    /** In the list's own order. */
    @Query("SELECT a.* FROM shopping_list_aisle la JOIN aisle a ON a.id = la.aisleId WHERE la.listId = :listId ORDER BY la.position")
    abstract suspend fun listAisles(listId: String): List<AisleEntity>

    @Transaction
    open suspend fun rows(listId: String): ShoppingListRows? {
        val list = list(listId) ?: return null
        return ShoppingListRows(list, items(listId), itemRecipes(listId), listAisles(listId))
    }

    @Query("SELECT COUNT(*) FROM shopping_item WHERE listId = :listId AND checked = 0")
    abstract suspend fun openCount(listId: String): Int

    /** Lists without unchecked items are left out. */
    @Query("SELECT listId, COUNT(*) AS open FROM shopping_item WHERE checked = 0 GROUP BY listId")
    abstract suspend fun openCounts(): List<OpenCount>

    @Insert
    abstract suspend fun insertList(list: ShoppingListEntity)

    @Query("UPDATE shopping_list SET name = :name, updatedAt = :at WHERE id = :id")
    abstract suspend fun renameList(id: String, name: String, at: Long): Int

    @Query("DELETE FROM shopping_list WHERE id = :id")
    abstract suspend fun deleteList(id: String)

    /** Bumps updatedAt for list-level changes such as aisle order. */
    @Query("UPDATE shopping_list SET updatedAt = :at WHERE id = :id")
    abstract suspend fun touchList(id: String, at: Long)

    @Insert
    abstract suspend fun insertItems(items: List<ShoppingItemEntity>)

    @Upsert
    abstract suspend fun upsertItems(items: List<ShoppingItemEntity>)

    @Update
    abstract suspend fun updateItems(items: List<ShoppingItemEntity>)

    @Query("DELETE FROM shopping_item WHERE id IN (:ids)")
    abstract suspend fun deleteItems(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertItemRecipes(rows: List<ItemRecipeEntity>)

    @Query("DELETE FROM shopping_item_recipe WHERE itemId = :itemId")
    abstract suspend fun clearItemRecipes(itemId: String)

    @Query("SELECT * FROM aisle ORDER BY position, name")
    abstract suspend fun aisles(): List<AisleEntity>

    @Query("SELECT * FROM aisle WHERE id = :id")
    abstract suspend fun aisle(id: String): AisleEntity?

    @Query("SELECT * FROM aisle WHERE `key` = :key")
    abstract suspend fun aisleByKey(key: String): AisleEntity?

    @Insert
    abstract suspend fun insertAisles(aisles: List<AisleEntity>)

    @Upsert
    abstract suspend fun upsertAisle(aisle: AisleEntity)

    @Update
    abstract suspend fun updateAisles(aisles: List<AisleEntity>)

    @Query("DELETE FROM aisle WHERE id = :id")
    abstract suspend fun deleteAisle(id: String)

    @Query("UPDATE shopping_item SET aisleId = :into, updatedAt = :at WHERE aisleId = :from")
    protected abstract suspend fun moveItems(from: String, into: String, at: Long)

    @Query("UPDATE aisle_memory SET aisleId = :into WHERE aisleId = :from")
    protected abstract suspend fun moveMemory(from: String, into: String)

    /** Moves items and remembered aisles from [from] to [into]. */
    @Transaction
    open suspend fun moveAisle(from: String, into: String, at: Long) {
        moveItems(from, into, at)
        moveMemory(from, into)
    }

    @Query("SELECT * FROM shopping_list_aisle WHERE listId = :listId ORDER BY position")
    abstract suspend fun listAisleRows(listId: String): List<ListAisleEntity>

    @Query("SELECT * FROM shopping_list_aisle")
    abstract suspend fun allListAisleRows(): List<ListAisleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertListAisles(rows: List<ListAisleEntity>)

    @Upsert
    abstract suspend fun upsertListAisles(rows: List<ListAisleEntity>)

    @Query("SELECT aisleId FROM aisle_memory WHERE `key` = :key")
    abstract suspend fun rememberedAisle(key: String): String?

    @Upsert
    abstract suspend fun remember(row: AisleMemoryEntity)

    @Query("DELETE FROM aisle_memory WHERE `key` = :key")
    abstract suspend fun forget(key: String)

    @Query("SELECT * FROM aisle_memory")
    abstract suspend fun memory(): List<AisleMemoryEntity>
}
