package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
abstract class CookbookDao {
    @Query("SELECT * FROM cookbook ORDER BY position, name")
    abstract suspend fun all(): List<CookbookEntity>

    @Query("SELECT * FROM cookbook WHERE id = :id")
    abstract suspend fun get(id: String): CookbookEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM cookbook")
    abstract suspend fun nextPosition(): Int

    @Upsert
    abstract suspend fun upsert(cookbook: CookbookEntity)

    @Query("DELETE FROM cookbook WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Query("SELECT * FROM cookbook_recipe")
    abstract suspend fun members(): List<CookbookRecipeEntity>

    @Query("SELECT recipeId FROM cookbook_recipe WHERE cookbookId = :id")
    abstract suspend fun members(id: String): List<String>

    @Query("DELETE FROM cookbook_recipe WHERE cookbookId = :id")
    abstract suspend fun clearMembers(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertMembers(rows: List<CookbookRecipeEntity>)

    /** The recipes [ids] as those the cookbook [id] holds, in place of the ones it held. */
    @Transaction
    open suspend fun setMembers(id: String, ids: Collection<String>) {
        clearMembers(id)
        insertMembers(ids.map { CookbookRecipeEntity(id, it) })
    }
}
