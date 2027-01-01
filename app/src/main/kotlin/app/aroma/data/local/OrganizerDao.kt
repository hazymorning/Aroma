package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.aroma.core.model.OrganizerUse

@Dao
abstract class OrganizerDao {
    @Query("SELECT * FROM organizer WHERE type = :type")
    abstract suspend fun all(type: OrganizerType): List<OrganizerEntity>

    @Query(
        """SELECT o.id, o.name, COUNT(ro.recipeId) AS recipes FROM organizer o
        LEFT JOIN recipe_organizer ro ON ro.organizerId = o.id WHERE o.type = :type GROUP BY o.id""",
    )
    abstract suspend fun uses(type: OrganizerType): List<OrganizerUse>

    @Query("SELECT * FROM organizer WHERE id = :id")
    abstract suspend fun get(id: String): OrganizerEntity?

    @Query("SELECT recipeId FROM recipe_organizer WHERE organizerId = :id")
    abstract suspend fun recipeIds(id: String): List<String>

    @Query("SELECT * FROM organizer WHERE type = :type AND `key` = :key")
    abstract suspend fun byKey(type: OrganizerType, key: String): OrganizerEntity?

    @Insert
    abstract suspend fun insert(organizer: OrganizerEntity)

    @Update
    abstract suspend fun update(organizer: OrganizerEntity)

    @Query("DELETE FROM organizer WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Query("UPDATE OR IGNORE recipe_organizer SET organizerId = :into WHERE organizerId = :from")
    abstract suspend fun moveLinks(from: String, into: String)
}
