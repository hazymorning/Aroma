package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert

/** An organizer and how many recipes are filed under it. */
data class OrganizerCount(
    val id: String,
    val type: OrganizerType,
    val name: String,
    val recipes: Int,
)

@Dao
abstract class OrganizerDao {
    @Query("SELECT * FROM organizer WHERE type = :type")
    abstract suspend fun all(type: OrganizerType): List<OrganizerEntity>

    @Query("SELECT * FROM organizer")
    abstract suspend fun all(): List<OrganizerEntity>

    @Query(
        """SELECT o.id, o.type, o.name, COUNT(ro.recipeId) AS recipes FROM organizer o
        LEFT JOIN recipe_organizer ro ON ro.organizerId = o.id WHERE o.type = :type GROUP BY o.id""",
    )
    abstract suspend fun uses(type: OrganizerType): List<OrganizerCount>

    @Query("SELECT * FROM organizer WHERE id = :id")
    abstract suspend fun get(id: String): OrganizerEntity?

    /** The recipes filed under the organizer [id]. */
    @Query("SELECT recipeId FROM recipe_organizer WHERE organizerId = :id")
    abstract suspend fun recipesOf(id: String): List<String>

    @Query("SELECT * FROM organizer WHERE type = :type AND `key` = :key")
    abstract suspend fun byKey(type: OrganizerType, key: String): OrganizerEntity?

    @Insert
    abstract suspend fun insert(organizer: OrganizerEntity)

    @Upsert
    abstract suspend fun upsert(organizer: OrganizerEntity)

    @Update
    abstract suspend fun update(organizer: OrganizerEntity)

    @Query("DELETE FROM organizer WHERE id = :id")
    abstract suspend fun delete(id: String)

    /** Moves every recipe filed under [from] to [into], which takes [from]'s place, and removes [from]. */
    @Transaction
    open suspend fun merge(from: String, into: String) {
        moveLinks(from, into)
        delete(from)
    }

    @Query(
        """UPDATE OR IGNORE recipe_organizer SET organizerId = :into WHERE organizerId = :from""",
    )
    protected abstract suspend fun moveLinks(from: String, into: String)
}
