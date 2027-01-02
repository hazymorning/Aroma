package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.MapColumn
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RewriteQueriesToDropUnusedColumns
import androidx.room.Transaction
import androidx.room.Upsert
import java.time.LocalDate

/*
 * What the phone's items are in Mealie, and how both sides last agreed on them. A link stays when its item is deleted on
 * the phone, so that the deletion still reaches Mealie.
 */

/**
 * [base] is the recipe as both sides last agreed on it, so it shows which side changed what since. If it is not [complete],
 * it is loaded again, and until then the phone sends no changes: it is only the short version Aroma 1.1 kept, has become
 * too long for the phone, or is filed under something that is gone in Mealie.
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

data class RecipeLinkState(
    val localId: String,
    val mealieId: String,
    val serverVersion: String?,
    val complete: Boolean,
    val photoVersion: String?,
    val photoId: String?,
)

/** What a recipe can be recognized by where it has another id. */
data class RecipeHead(val id: String, val name: String, val sourceUrl: String?)

/** What the cook thinks of a recipe, on the phone and as both sides last agreed. */
data class RecipeRating(
    val localId: String,
    val mealieId: String,
    val rating: Double?,
    val favorite: Boolean,
    val agreedRating: Double?,
    val agreedFavorite: Boolean,
)

enum class MealieKind { Category, Tag, Tool, Cookbook, Plan, List, Aisle, Cooked, RecipeHint }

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

/** A change to a shopping list that Aroma 1.1 had not sent yet. They are sent in the order they were made. */
@Entity(tableName = "mealie_queue")
data class MealieQueuedChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: String,
    val itemId: String,
    val kind: String,
    val payload: String,
    val createdAt: Long,
)

enum class ClaimKind {
    /** One of the phone's recipes that the sync is adding to Mealie. */
    Added,

    /** An import under way, or one to go on with after Android ended the app. */
    Import,

    /** An import or a draft that failed or was stopped. Its recipe is deleted in Mealie as soon as it is there. */
    Stopped,

    /** A draft Mealie's AI is working on. The phone reads it and deletes it in Mealie. */
    Draft,
}

/**
 * A recipe Mealie was asked to make, noted before asking, as Mealie makes it even if the phone stops waiting. It is the
 * first one this user gets after [newest] that has this [source] and [name]. The sync leaves it alone until [heldUntil].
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
    /** Whether it can be told from a recipe the user made, so that it may be deleted in Mealie. */
    val known: Boolean get() = source != null || name != null
}

@Dao
abstract class MealieDao {
    @Upsert
    abstract suspend fun upsertRecipeLink(link: MealieRecipeLink)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addHint(hint: MealieLink)

    @Query("DELETE FROM mealie_link WHERE kind = 'RecipeHint'")
    abstract suspend fun clearRecipeHints()

    @Upsert
    abstract suspend fun upsertLink(link: MealieLink)

    @Upsert
    abstract suspend fun upsertItemLink(link: MealieItemLink)

    @Insert
    abstract suspend fun queue(changes: List<MealieQueuedChange>)

    @Upsert
    abstract suspend fun upsertClaim(claim: MealieClaim)

    @RewriteQueriesToDropUnusedColumns
    @Query("SELECT * FROM mealie_recipe")
    abstract suspend fun recipeLinks(): List<RecipeLinkState>

    @Query("SELECT * FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun recipeLink(localId: String): MealieRecipeLink?

    @Query("SELECT * FROM mealie_recipe WHERE mealieId = :mealieId")
    abstract suspend fun recipeLinkOf(mealieId: String): MealieRecipeLink?

    @RewriteQueriesToDropUnusedColumns
    @Query("SELECT * FROM mealie_recipe WHERE photoId = :photoId LIMIT 1")
    abstract suspend fun recipeLinkOfPhoto(photoId: String): RecipeLinkState?

    @Query("SELECT l.mealieId, l.localId FROM mealie_recipe l JOIN recipe r ON r.id = l.localId")
    abstract suspend fun sharedRecipes(): Map<
        @MapColumn("mealieId")
        String,
        @MapColumn("localId")
        String,
    >

    @Query("SELECT id, name, sourceUrl FROM recipe WHERE id NOT IN (SELECT localId FROM mealie_recipe) ORDER BY createdAt")
    abstract suspend fun unlinkedRecipes(): List<RecipeHead>

    /** Recipes the phone changed since both sides agreed. */
    @Query(
        """SELECT r.id FROM recipe r JOIN mealie_recipe l ON l.localId = r.id
        WHERE r.updatedAt != l.localVersion OR r.photoId IS NOT l.photoId""",
    )
    abstract suspend fun changedRecipes(): List<String>

    /** Recipes with something that Mealie does not have yet, be it only stars, a time cooked or a meal planned from [today] on. */
    @Query(
        """SELECT r.id FROM mealie_recipe l JOIN recipe r ON r.id = l.localId
        WHERE r.updatedAt != l.localVersion OR r.photoId IS NOT l.photoId OR r.rating IS NOT l.rating OR r.favorite != l.favorite
        OR r.id IN (SELECT recipeId FROM cooked WHERE id NOT IN (SELECT localId FROM mealie_link WHERE kind = 'Cooked'))
        OR r.id IN (
            SELECT p.recipeId FROM meal_plan p LEFT JOIN mealie_link m ON m.kind = 'Plan' AND m.localId = p.id
            WHERE p.day >= :today AND p.updatedAt IS NOT m.localVersion
        )""",
    )
    abstract suspend fun unsentRecipes(today: LocalDate): List<String>

    /** Mealie 2.0 has the amount 1 for each line typed in one piece, and does not show it. Aroma 1.6 took it for real. */
    @Query(
        """UPDATE ingredient SET quantity = 0
        WHERE quantity = 1 AND unit_name IS NULL AND food_name IS NULL
        AND EXISTS (SELECT 1 FROM mealie_recipe WHERE localId = recipeId AND base LIKE '%"disableAmount":true%')""",
    )
    abstract suspend fun dropHiddenAmounts()

    /** Aroma 1.6 did not take over the name of a recipe used as an ingredient, and had its amount a second time as the note. */
    @Query("SELECT DISTINCT recipeId FROM ingredient WHERE linkedRecipe IS NOT NULL AND food_name IS NULL")
    abstract suspend fun recipesWithNamelessLines(): List<String>

    @Query(
        """UPDATE ingredient SET food_name = linkedRecipe,
        note = CASE trim(note, ' /0123456789¹²³⁴⁵⁶⁷⁸⁹⁰₁₂₃₄₅₆₇₈₉₀') WHEN '' THEN '' ELSE note END
        WHERE linkedRecipe IS NOT NULL AND food_name IS NULL""",
    )
    abstract suspend fun nameLinkedRecipes()

    /** Recipes the phone deleted since both sides agreed. */
    @Query("SELECT localId FROM mealie_recipe WHERE localId NOT IN (SELECT id FROM recipe)")
    abstract suspend fun deletedRecipes(): List<String>

    /** Lets the recipes filed under [organizerId] count as changed on the phone, so that Mealie gets to know of it. */
    @Query(
        """UPDATE mealie_recipe SET localVersion = $NOT_AGREED
        WHERE localId IN (SELECT recipeId FROM recipe_organizer WHERE organizerId = :organizerId)""",
    )
    abstract suspend fun sendFiledUnder(organizerId: String)

    /** Files under [organizerId] again what is filed under [mealieId] in Mealie, except recipes the phone changed. */
    @Query(
        """INSERT OR IGNORE INTO recipe_organizer (recipeId, organizerId, position)
        SELECT r.id, :organizerId, (SELECT COUNT(*) FROM recipe_organizer WHERE recipeId = r.id)
        FROM recipe r JOIN mealie_recipe l ON l.localId = r.id
        WHERE r.updatedAt = l.localVersion AND l.base LIKE '%' || :mealieId || '%'""",
    )
    abstract suspend fun fileAsInMealie(organizerId: String, mealieId: String)

    @Query("UPDATE mealie_recipe SET complete = 0 WHERE mealieId = :mealieId")
    abstract suspend fun setIncomplete(mealieId: String)

    /** Lets the recipes filed under [organizerId] be loaded again. */
    @Query(
        "UPDATE mealie_recipe SET complete = 0 WHERE localId IN (SELECT recipeId FROM recipe_organizer WHERE organizerId = :organizerId)",
    )
    abstract suspend fun loadFiledUnder(organizerId: String)

    /** Leaves a recipe without its photo, which counts as no change on the phone. */
    @Transaction
    open suspend fun dropPhoto(photoId: String) {
        dropPhotoOfRecipe(photoId)
        dropPhotoOfLink(photoId)
    }

    @Query("UPDATE recipe SET photoId = NULL WHERE photoId = :photoId")
    protected abstract suspend fun dropPhotoOfRecipe(photoId: String)

    @Query("UPDATE mealie_recipe SET photoId = NULL WHERE photoId = :photoId")
    protected abstract suspend fun dropPhotoOfLink(photoId: String)

    @Query("DELETE FROM mealie_recipe WHERE localId = :localId")
    abstract suspend fun deleteRecipeLink(localId: String)

    @Query(
        """SELECT l.localId, l.mealieId, r.rating, r.favorite, l.rating AS agreedRating, l.favorite AS agreedFavorite
        FROM mealie_recipe l JOIN recipe r ON r.id = l.localId""",
    )
    abstract suspend fun ratings(): List<RecipeRating>

    @Query("UPDATE mealie_recipe SET rating = :rating, favorite = :favorite WHERE localId = :localId")
    abstract suspend fun setAgreedRating(localId: String, rating: Double?, favorite: Boolean)

    @Query("SELECT * FROM mealie_link WHERE kind = :kind")
    abstract suspend fun links(kind: MealieKind): List<MealieLink>

    @Query("SELECT * FROM mealie_link WHERE kind = :kind AND localId = :localId")
    abstract suspend fun link(kind: MealieKind, localId: String): MealieLink?

    @Query("SELECT * FROM mealie_link WHERE kind = :kind AND mealieId = :mealieId")
    abstract suspend fun linkOf(kind: MealieKind, mealieId: String): MealieLink?

    /** A shopping list's link goes with those of its items. */
    @Transaction
    open suspend fun deleteLink(kind: MealieKind, localId: String) {
        deleteLinkOnly(kind, localId)
        deleteItemLinks(localId)
    }

    @Query("DELETE FROM mealie_link WHERE kind = :kind AND localId = :localId")
    protected abstract suspend fun deleteLinkOnly(kind: MealieKind, localId: String)

    /** Lets the times a recipe was cooked and its planned meals count as new, so that they come back together with it. */
    @Query("DELETE FROM mealie_link WHERE kind IN ('Cooked', 'Plan') AND base LIKE '%' || :mealieId || '%'")
    abstract suspend fun forgetUses(mealieId: String)

    @Query("SELECT * FROM cooked WHERE id = :id")
    abstract suspend fun cooked(id: String): CookedEntity?

    /** Whether Mealie does not know yet that a recipe was cooked. */
    @Query(
        """SELECT EXISTS (
            SELECT 1 FROM cooked WHERE recipeId IN (SELECT localId FROM mealie_recipe)
            AND id NOT IN (SELECT localId FROM mealie_link WHERE kind = 'Cooked')
        )""",
    )
    abstract suspend fun cookingToSend(): Boolean

    @Query("SELECT * FROM mealie_item WHERE listId = :listId")
    abstract suspend fun itemLinks(listId: String): List<MealieItemLink>

    /** Whether no item of the list changed on the phone since both sides agreed. */
    @Query(
        """SELECT NOT EXISTS (
            SELECT 1 FROM shopping_item i LEFT JOIN mealie_item l ON l.localId = i.id
            WHERE i.listId = :listId AND i.updatedAt IS NOT l.localVersion
        )""",
    )
    abstract suspend fun itemsAgreed(listId: String): Boolean

    @Query("DELETE FROM mealie_item WHERE localId = :localId")
    abstract suspend fun deleteItemLink(localId: String)

    @Query("DELETE FROM mealie_item WHERE listId = :listId")
    protected abstract suspend fun deleteItemLinks(listId: String)

    @Query("SELECT * FROM mealie_queue ORDER BY id")
    abstract suspend fun queued(): List<MealieQueuedChange>

    @Query("DELETE FROM mealie_queue WHERE id = :id")
    abstract suspend fun dequeue(id: Long)

    /** Those whose recipe the phone did not find in Mealie yet. */
    @Query("SELECT * FROM mealie_claim WHERE id NOT IN (SELECT localId FROM mealie_recipe) ORDER BY askedAt")
    abstract suspend fun claims(): List<MealieClaim>

    /** Whether Mealie made a recipe of the phone, but took neither its content nor its deletion. */
    @Query("SELECT EXISTS (SELECT 1 FROM mealie_claim WHERE kind = 'Added' AND id IN (SELECT localId FROM mealie_recipe))")
    abstract suspend fun hasEmptyAddition(): Boolean

    @Query("SELECT * FROM mealie_claim WHERE id = :id")
    abstract suspend fun claim(id: String): MealieClaim?

    @Query("DELETE FROM mealie_claim WHERE id = :id")
    abstract suspend fun deleteClaim(id: String)

    @Query("DELETE FROM mealie_claim WHERE heldUntil <= :now")
    abstract suspend fun forgetOldClaims(now: Long)

    /** Those of recipes the phone has deleted, once the sync has looked for them in Mealie. */
    @Query("DELETE FROM mealie_claim WHERE kind = 'Added' AND id NOT IN (SELECT id FROM recipe)")
    abstract suspend fun forgetClaimsOfDeleted()

    /**
     * For when the phone's data is replaced or no longer Mealie's: nothing is sent as deleted, and a new sync starts over.
     * It still has to know which recipes Mealie made for the phone but has no content of.
     */
    @Transaction
    open suspend fun forgetAll() {
        clearRecipeLinks()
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

    @Query("DELETE FROM mealie_claim WHERE kind != 'Added'")
    protected abstract suspend fun clearClaims()
}

/** The version of an item that the phone still has to send. */
internal const val NOT_AGREED = -1L
