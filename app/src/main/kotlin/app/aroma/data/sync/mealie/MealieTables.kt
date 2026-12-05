package app.aroma.data.sync.mealie

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/*
 * What the sync with Mealie keeps for itself, apart from the phone's own data: which of the phone's
 * things is which of Mealie's, how each looked when the two last agreed, and changes still to send.
 * A link outlives what it links on the phone: a link whose thing is gone is a removal still to send.
 */

/**
 * A recipe of the phone's and the one of Mealie's it is: Mealie's [mealieId] and [slug], Mealie's
 * [serverVersion] of it and the phone's [localVersion] when the two last agreed, and Mealie's JSON of
 * it then, [base], which tells what each side changed since. [complete] is false while [base] holds
 * only what Mealie lists of a recipe, without its ingredients and steps. [photoVersion] is Mealie's
 * version of the photo the phone's photo [photoId] is a copy of; [rating] and [favorite], the user's
 * own, as the two last agreed.
 */
@Entity(
    tableName = "mealie_recipe",
    indices = [Index(value = ["mealieId"], unique = true), Index("photoId")],
)
data class MealieRecipeLink(
    @PrimaryKey val localId: String,
    val mealieId: String,
    val slug: String,
    val serverVersion: String?,
    val localVersion: Long,
    val base: String,
    val complete: Boolean,
    val photoVersion: String?,
    val photoId: String?,
    val rating: Double?,
    val favorite: Boolean,
)

/** What a [MealieLink] links. */
enum class MealieKind { Category, Tag, Tool, Cookbook, Plan, List, Aisle, Cooked }

/**
 * One of the phone's things of [kind] and the one of Mealie's it is, with the phone's [localVersion]
 * and Mealie's JSON, [base], when the two last agreed.
 */
@Entity(
    tableName = "mealie_link",
    primaryKeys = ["kind", "localId"],
    indices = [Index(value = ["kind", "mealieId"], unique = true)],
)
data class MealieLink(
    val kind: MealieKind,
    val localId: String,
    val mealieId: String,
    val localVersion: Long,
    val base: String?,
)

/** An item of a shopping list and the one of Mealie's it is, as [MealieLink] keeps other things. */
@Entity(
    tableName = "mealie_item",
    indices = [Index(value = ["mealieId"], unique = true), Index("listId")],
)
data class MealieItemLink(
    @PrimaryKey val localId: String,
    val listId: String,
    val mealieId: String,
    val localVersion: Long,
    val base: String,
)

/**
 * A change to a shopping list still to send to Mealie, as Mealie takes it: in the order they were
 * made, by Mealie's ids of the list and the item, with the [payload] Mealie is sent.
 */
@Entity(tableName = "mealie_queue")
data class MealieQueuedChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: String,
    val itemId: String,
    val kind: String,
    val payload: String,
    val createdAt: Long,
)

@Dao
abstract class MealieDao {
    @Upsert
    abstract suspend fun upsertRecipeLinks(links: List<MealieRecipeLink>)

    @Upsert
    abstract suspend fun upsertLinks(links: List<MealieLink>)

    @Upsert
    abstract suspend fun upsertItemLinks(links: List<MealieItemLink>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun queue(changes: List<MealieQueuedChange>)

    @Query("SELECT * FROM mealie_recipe")
    abstract suspend fun recipeLinks(): List<MealieRecipeLink>

    @Query("SELECT * FROM mealie_link WHERE kind = :kind")
    abstract suspend fun links(kind: MealieKind): List<MealieLink>

    @Query("SELECT * FROM mealie_item")
    abstract suspend fun itemLinks(): List<MealieItemLink>

    @Query("SELECT * FROM mealie_queue ORDER BY id")
    abstract suspend fun queued(): List<MealieQueuedChange>

    @Query("SELECT * FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun recipeLink(localId: String): MealieRecipeLink?

    /** The recipe whose photo [photoId] is the copy of one of Mealie's. */
    @Query("SELECT * FROM mealie_recipe WHERE photoId = :photoId LIMIT 1")
    abstract suspend fun recipeLinkOfPhoto(photoId: String): MealieRecipeLink?

    @Query("DELETE FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun deleteRecipeLink(localId: String)

    /** The phone's recipes Mealie does not have yet. */
    @Query("SELECT id FROM recipe WHERE id NOT IN (SELECT localId FROM mealie_recipe) ORDER BY createdAt")
    abstract suspend fun unlinkedRecipes(): List<String>

    @Query("SELECT * FROM mealie_link WHERE kind = :kind AND localId = :localId")
    abstract suspend fun link(kind: MealieKind, localId: String): MealieLink?

    @Query("SELECT * FROM mealie_link WHERE kind = :kind AND mealieId = :mealieId")
    abstract suspend fun linkOf(kind: MealieKind, mealieId: String): MealieLink?

    @Query("DELETE FROM mealie_link WHERE kind = :kind AND localId = :localId")
    abstract suspend fun deleteLink(kind: MealieKind, localId: String)

    @Query("SELECT * FROM mealie_item WHERE listId = :listId")
    abstract suspend fun itemLinks(listId: String): List<MealieItemLink>

    @Query("DELETE FROM mealie_item WHERE localId = :localId")
    abstract suspend fun deleteItemLink(localId: String)

    @Query("DELETE FROM mealie_item WHERE listId = :listId")
    abstract suspend fun deleteItemLinks(listId: String)

    @Query("DELETE FROM mealie_queue WHERE id = :id")
    abstract suspend fun dequeue(id: Long)

    /**
     * Forgets which of the phone's things are which of Mealie's, and the changes still to send, as after
     * the phone's data was replaced: nothing of the data that went counts as removed, and the next sync
     * matches what there is anew.
     */
    @Transaction
    open suspend fun forgetAll() {
        clearRecipeLinks()
        clearLinks()
        clearItemLinks()
        clearQueue()
    }

    @Query("DELETE FROM mealie_recipe")
    protected abstract suspend fun clearRecipeLinks()

    @Query("DELETE FROM mealie_link")
    protected abstract suspend fun clearLinks()

    @Query("DELETE FROM mealie_item")
    protected abstract suspend fun clearItemLinks()

    @Query("DELETE FROM mealie_queue")
    protected abstract suspend fun clearQueue()
}
