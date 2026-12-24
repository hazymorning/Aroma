package app.aroma.data.sync.mealie

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomWarnings
import androidx.room.Transaction
import androidx.room.Upsert
import app.aroma.data.local.RecipeEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/*
 * Sync bookkeeping: links between local and Mealie ids, the last agreed state and pending changes.
 * A link outlives its local row; a link without one is a deletion still to send.
 */

/**
 * Links a local recipe to Mealie's, with both sides' state at the last agreement. [base] is Mealie's JSON then, the
 * merge reference. A compact restore leaves [base] empty until the next read. [complete] distinguishes
 * full local recipes from listing summaries without ingredients and steps.
 */
@Serializable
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
    val base: String = "",
    val complete: Boolean,
    val photoVersion: String?,
    val photoId: String?,
    val rating: Double?,
    val favorite: Boolean,
)

/** A backup can be restored before sign-in. Only a matching full catalog may activate these links. */
@Serializable
@Entity(tableName = "mealie_restored_recipe", primaryKeys = ["localId"])
@Suppress(RoomWarnings.PRIMARY_KEY_FROM_EMBEDDED_IS_DROPPED, RoomWarnings.INDEX_FROM_EMBEDDED_ENTITY_IS_DROPPED)
data class RestoredRecipeLink(val scope: String, @Embedded val link: MealieRecipeLink)

/** Restoring a row is not an instruction to publish it. A later edit changes its version. */
@Entity(
    tableName = "mealie_restored_local",
    foreignKeys = [ForeignKey(RecipeEntity::class, ["id"], ["localId"], onDelete = ForeignKey.CASCADE)],
)
data class RestoredLocal(@PrimaryKey val localId: String, val version: Long)

/** A [MealieRecipeLink] without its base, which is large: enough to tell what changed, or to map ids. */
data class RecipeLinkState(
    val localId: String,
    val mealieId: String,
    val serverVersion: String?,
    val localVersion: Long,
    val complete: Boolean,
    val photoVersion: String?,
    val photoId: String?,
    val rating: Double?,
    val favorite: Boolean,
)

/** What a [MealieLink] links. */
enum class MealieKind { Category, Tag, Tool, Cookbook, Plan, List, Aisle, Cooked }

/** Links a local row of [kind] to Mealie's; [localVersion] and [base] are as of the last agreement. */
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

/** Like [MealieLink], for shopping list items. */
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

/** A shopping list change Aroma 1.1 had not sent yet, replayed in [id] order with Mealie's ids. */
@Entity(tableName = "mealie_queue")
data class MealieQueuedChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: String,
    val itemId: String,
    val kind: String,
    val payload: String,
    val createdAt: Long,
)

/** What to do with a claimed recipe once Mealie has made it. */
enum class ClaimKind {
    /** An import under way, or to resume after process death. */
    Import,

    /** A failed or cancelled import; its recipe is deleted from Mealie once it appears. */
    Stopped,

    /** An AI draft, deleted from Mealie once read. */
    Draft,
}

/**
 * A recipe Mealie was asked to create, noted before asking since Mealie keeps it even if the phone stops waiting.
 * It is the user's first recipe after [newest] with matching [source] and [name]; the sync skips it until [heldUntil].
 */
@Entity(tableName = "mealie_claim")
data class MealieClaim(
    @PrimaryKey val id: String,
    val kind: ClaimKind,
    val newest: String?,
    val source: String?,
    val name: String?,
    val askedAt: Long,
    val heldUntil: Long,
) {
    /** Whether its recipe can be distinguished from one the user made, so deleting it from Mealie is safe. */
    val known: Boolean get() = source != null || name != null
}

@Entity(tableName = "mealie_sync_pass")
data class MealieSyncPass(
    @PrimaryKey val slot: Int = 0,
    val id: String,
    val connectionId: String,
    val full: Boolean,
    val localOnly: Boolean = false,
    val phase: String = "Organizers",
    val portion: Int = 0,
    val page: Int = 1,
    val position: String? = null,
    val boundary: String? = null,
    val listed: Int = 0,
    val processed: Int = 0,
    val saved: Int = 0,
    val estimated: Int? = null,
    val pause: String? = null,
    val retryAt: Long? = null,
    val pendingFull: Boolean = false,
    val pendingLocal: Boolean = false,
    val completedAt: Long? = null,
    val lastSuccessfulAt: Long? = null,
    val lastFullAt: Long? = null,
    val ratingsJson: String? = null,
    val createLocalId: String? = null,
    val createName: String? = null,
    val createSince: Long? = null,
    val deferred: Int = 0,
    @ColumnInfo(defaultValue = "0") val added: Int = 0,
    @ColumnInfo(defaultValue = "0") val updated: Int = 0,
    @ColumnInfo(defaultValue = "0") val unchanged: Int = 0,
)

@Entity(tableName = "mealie_catalog", primaryKeys = ["passId", "id"])
data class MealieCatalogEntry(
    val passId: String,
    val id: String,
    val summary: String,
    val missing: Boolean = false,
)

data class MissingCatalogLink(val localId: String?, val mealieId: String)

@Dao
abstract class MealieDao {
    @Query("SELECT * FROM mealie_sync_pass WHERE slot = 0")
    abstract suspend fun syncPass(): MealieSyncPass?

    @Query("SELECT * FROM mealie_sync_pass WHERE slot = 0")
    abstract fun observeSyncPass(): Flow<MealieSyncPass?>

    @Upsert
    abstract suspend fun saveSyncPass(pass: MealieSyncPass)

    @Query("DELETE FROM mealie_sync_pass")
    abstract suspend fun clearSyncPass()

    @Upsert
    abstract suspend fun upsertCatalog(entries: List<MealieCatalogEntry>)

    @Query("SELECT * FROM mealie_catalog WHERE passId = :passId AND (:after IS NULL OR id > :after) ORDER BY id LIMIT :limit")
    abstract suspend fun catalogAfter(passId: String, after: String?, limit: Int): List<MealieCatalogEntry>

    @Query("SELECT * FROM mealie_catalog WHERE passId = :passId ORDER BY id")
    abstract suspend fun catalogEntries(passId: String): List<MealieCatalogEntry>

    @Query("SELECT COUNT(*) FROM mealie_catalog WHERE passId = :passId")
    abstract suspend fun catalogCount(passId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM mealie_catalog WHERE passId = :passId AND id = :id)")
    abstract suspend fun catalogContains(passId: String, id: String): Boolean

    @Query("DELETE FROM mealie_catalog")
    abstract suspend fun clearCatalog()

    @Query(
        "SELECT link.localId, link.mealieId FROM mealie_recipe AS link " +
            "LEFT JOIN mealie_catalog AS entry ON entry.passId = :passId AND entry.id = link.mealieId " +
            "WHERE (:after IS NULL OR link.mealieId > :after) AND (entry.id IS NULL OR entry.missing = 1) " +
            "AND (:full OR link.complete = 0) " +
            "UNION ALL SELECT NULL AS localId, entry.id AS mealieId FROM mealie_catalog AS entry " +
            "WHERE entry.passId = :passId AND (:after IS NULL OR entry.id > :after) AND entry.missing = 1 " +
            "AND NOT EXISTS (SELECT 1 FROM mealie_recipe AS link WHERE link.mealieId = entry.id) " +
            "ORDER BY mealieId LIMIT :limit",
    )
    abstract suspend fun missingCatalogLinks(passId: String, after: String?, limit: Int, full: Boolean): List<MissingCatalogLink>

    @Query(
        "SELECT recipe.id AS id FROM recipe LEFT JOIN mealie_recipe AS link ON link.localId = recipe.id " +
            "WHERE (:after IS NULL OR recipe.id > :after) " +
            "AND NOT EXISTS (SELECT 1 FROM mealie_restored_local h WHERE h.localId = recipe.id AND h.version = recipe.updatedAt) " +
            "AND (link.localId IS NULL OR recipe.updatedAt != link.localVersion OR recipe.photoId IS NOT link.photoId) " +
            "UNION ALL SELECT link.localId AS id FROM mealie_recipe AS link " +
            "WHERE (:after IS NULL OR link.localId > :after) AND NOT EXISTS (SELECT 1 FROM recipe WHERE recipe.id = link.localId) " +
            "ORDER BY id LIMIT :limit",
    )
    abstract suspend fun outgoingRecipesAfter(after: String?, limit: Int): List<String>

    @Query(
        "SELECT localId, mealieId, serverVersion, localVersion, complete, photoVersion, photoId, rating, favorite FROM mealie_recipe " +
            "WHERE (:after IS NULL OR localId > :after) ORDER BY localId LIMIT :limit",
    )
    abstract suspend fun recipeLinksAfter(after: String?, limit: Int): List<RecipeLinkState>

    @Upsert
    abstract suspend fun upsertRecipeLinks(links: List<MealieRecipeLink>)

    @Upsert
    abstract suspend fun stageRecipeLink(restored: RestoredRecipeLink)

    @Query("INSERT OR REPLACE INTO mealie_restored_local (localId, version) SELECT id, updatedAt FROM recipe WHERE id = :id")
    abstract suspend fun protectRestored(id: String)

    @Query("SELECT EXISTS (SELECT 1 FROM mealie_restored_local WHERE localId = :id AND version = :version)")
    abstract suspend fun restored(id: String, version: Long): Boolean

    @Query(
        "DELETE FROM mealie_recipe WHERE localVersion = -1 AND localId IN " +
            "(SELECT h.localId FROM mealie_restored_local h JOIN recipe r ON h.localId = r.id WHERE h.version = r.updatedAt)",
    )
    abstract suspend fun unbindUnconfirmed()

    @Query("SELECT * FROM mealie_restored_recipe WHERE localId = :localId")
    abstract suspend fun stagedRecipeLink(localId: String): RestoredRecipeLink?

    @Query(
        "INSERT OR IGNORE INTO mealie_recipe " +
            "(localId, mealieId, slug, serverVersion, localVersion, base, complete, photoVersion, photoId, rating, favorite) " +
            "SELECT r.localId, r.mealieId, r.slug, r.serverVersion, r.localVersion, r.base, r.complete, " +
            "r.photoVersion, r.photoId, r.rating, r.favorite FROM mealie_restored_recipe r " +
            "JOIN recipe ON recipe.id = r.localId JOIN mealie_catalog c ON c.id = r.mealieId " +
            "WHERE c.passId = :passId AND r.scope = :scope AND r.localVersion != -1",
    )
    abstract suspend fun activateRecipeLinks(passId: String, scope: String)

    @Query("DELETE FROM mealie_restored_recipe")
    abstract suspend fun clearStagedRecipeLinks()

    @Upsert
    abstract suspend fun upsertLinks(links: List<MealieLink>)

    @Upsert
    abstract suspend fun upsertItemLinks(links: List<MealieItemLink>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun queue(changes: List<MealieQueuedChange>)

    @Upsert
    abstract suspend fun upsertClaim(claim: MealieClaim)

    /** Without their bases, which are large; [recipeLink] reads one with its base. */
    @Query("SELECT localId, mealieId, serverVersion, localVersion, complete, photoVersion, photoId, rating, favorite FROM mealie_recipe")
    abstract suspend fun recipeLinks(): List<RecipeLinkState>

    @Query(
        "SELECT localId, mealieId, serverVersion, localVersion, complete, photoVersion, photoId, rating, favorite " +
            "FROM mealie_recipe WHERE mealieId IN (:ids)",
    )
    abstract suspend fun recipeLinksFor(ids: List<String>): List<RecipeLinkState>

    @Query("SELECT * FROM mealie_link WHERE kind = :kind")
    abstract suspend fun links(kind: MealieKind): List<MealieLink>

    @Query("SELECT * FROM mealie_queue ORDER BY id")
    abstract suspend fun queued(): List<MealieQueuedChange>

    @Query("SELECT * FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun recipeLink(localId: String): MealieRecipeLink?

    @Query(
        "SELECT localId, mealieId, slug, serverVersion, localVersion, '' AS base, complete, photoVersion, photoId, rating, favorite " +
            "FROM mealie_recipe WHERE localId = :localId",
    )
    abstract suspend fun backupLink(localId: String): MealieRecipeLink?

    @Query("SELECT * FROM mealie_recipe WHERE mealieId = :mealieId")
    abstract suspend fun recipeLinkOf(mealieId: String): MealieRecipeLink?

    @Query("SELECT * FROM mealie_claim ORDER BY askedAt")
    abstract suspend fun claims(): List<MealieClaim>

    @Query("SELECT * FROM mealie_claim WHERE id = :id")
    abstract suspend fun claim(id: String): MealieClaim?

    @Query("DELETE FROM mealie_claim WHERE id = :id")
    abstract suspend fun deleteClaim(id: String)

    @Query("SELECT * FROM mealie_recipe WHERE photoId = :photoId LIMIT 1")
    abstract suspend fun recipeLinkOfPhoto(photoId: String): MealieRecipeLink?

    @Query("DELETE FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun deleteRecipeLink(localId: String)

    @Query("UPDATE mealie_recipe SET rating = :rating, favorite = :favorite WHERE localId = :localId")
    abstract suspend fun setAgreedRating(localId: String, rating: Double?, favorite: Boolean)

    @Query(
        "SELECT EXISTS(SELECT 1 FROM cooked WHERE recipeId = :recipeId AND NOT EXISTS (" +
            "SELECT 1 FROM mealie_link WHERE kind = 'Cooked' AND localId = cooked.id AND localVersion = cooked.cookedAt))",
    )
    abstract suspend fun hasUnsentCooking(recipeId: String): Boolean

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

    /** Clears all sync state, e.g. after a restore, so replaced data isn't sent as deletions and the next sync re-matches. */
    @Transaction
    open suspend fun forgetAll() {
        clearSyncPass()
        clearCatalog()
        clearRecipeLinks()
        clearStagedRecipeLinks()
        clearLinks()
        clearItemLinks()
        clearQueue()
        clearClaims()
    }

    @Query("DELETE FROM mealie_recipe")
    protected abstract suspend fun clearRecipeLinks()

    @Query("DELETE FROM mealie_link")
    protected abstract suspend fun clearLinks()

    @Query("DELETE FROM mealie_item")
    protected abstract suspend fun clearItemLinks()

    @Query("DELETE FROM mealie_queue")
    protected abstract suspend fun clearQueue()

    @Query("DELETE FROM mealie_claim")
    protected abstract suspend fun clearClaims()
}
