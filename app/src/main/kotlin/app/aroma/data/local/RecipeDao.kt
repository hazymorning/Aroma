package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import app.aroma.core.model.Organizer

data class RecipeRows(
    val recipe: RecipeEntity,
    val ingredients: List<IngredientEntity>,
    val steps: List<StepEntity>,
    val notes: List<NoteEntity>,
    val nutrition: List<NutritionEntity>,
    val organizers: List<OrganizerEntity>,
)

data class FilingRow(
    val recipeId: String,
    val type: OrganizerType,
    @Embedded val organizer: Organizer,
)

data class PhotoRow(val photoId: String?)

data class RecipeVersion(val id: String, val updatedAt: Long)

data class IngredientCount(val recipeId: String, val count: Int)

private const val MAX_IDS = 900

@Dao
abstract class RecipeDao {
    @Query("SELECT * FROM recipe WHERE id = :id")
    abstract suspend fun recipe(id: String): RecipeEntity?

    @Query("SELECT * FROM ingredient WHERE recipeId = :id ORDER BY position")
    abstract suspend fun ingredients(id: String): List<IngredientEntity>

    @Query("SELECT * FROM step WHERE recipeId = :id ORDER BY position")
    abstract suspend fun steps(id: String): List<StepEntity>

    @Query("SELECT * FROM recipe_note WHERE recipeId = :id ORDER BY position")
    abstract suspend fun notes(id: String): List<NoteEntity>

    @Query("SELECT * FROM nutrition WHERE recipeId = :id")
    abstract suspend fun nutrition(id: String): List<NutritionEntity>

    @Query(
        """SELECT o.* FROM recipe_organizer ro JOIN organizer o ON o.id = ro.organizerId
        WHERE ro.recipeId = :id ORDER BY ro.position""",
    )
    abstract suspend fun organizers(id: String): List<OrganizerEntity>

    @Transaction
    open suspend fun rows(id: String): RecipeRows? {
        val recipe = recipe(id) ?: return null
        return RecipeRows(recipe, ingredients(id), steps(id), notes(id), nutrition(id), organizers(id))
    }

    @RawQuery
    abstract suspend fun find(query: SupportSQLiteQuery): List<RecipeEntity>

    @RawQuery
    abstract suspend fun findIds(query: SupportSQLiteQuery): List<String>

    @RawQuery
    abstract suspend fun findPhotos(query: SupportSQLiteQuery): List<PhotoRow>

    @Query(
        """SELECT ro.recipeId, o.type, o.id, o.name FROM recipe_organizer ro JOIN organizer o ON o.id = ro.organizerId
        WHERE o.type != 'Tool' AND ro.recipeId IN (:ids) ORDER BY ro.recipeId, ro.position""",
    )
    protected abstract suspend fun filingsIn(ids: List<String>): List<FilingRow>

    suspend fun filings(ids: List<String>): List<FilingRow> = ids.chunked(MAX_IDS).flatMap { filingsIn(it) }

    @Query("SELECT * FROM recipe_search WHERE recipeId IN (:ids)")
    protected abstract suspend fun searchRowsIn(ids: List<String>): List<RecipeSearchEntity>

    suspend fun searchRows(ids: List<String>): List<RecipeSearchEntity> = ids.chunked(MAX_IDS).flatMap { searchRowsIn(it) }

    @Query("SELECT * FROM recipe WHERE id IN (:ids)")
    protected abstract suspend fun recipesIn(ids: List<String>): List<RecipeEntity>

    suspend fun recipes(ids: Collection<String>): List<RecipeEntity> = ids.distinct().chunked(MAX_IDS).flatMap { recipesIn(it) }

    @Query("SELECT COUNT(*) FROM recipe")
    abstract suspend fun count(): Int

    @Query("SELECT recipeId, COUNT(*) AS count FROM ingredient WHERE recipeId IN (:ids) GROUP BY recipeId")
    protected abstract suspend fun ingredientCountsIn(ids: List<String>): List<IngredientCount>

    suspend fun ingredientCounts(ids: Collection<String>): List<IngredientCount> = ids.chunked(MAX_IDS).flatMap { ingredientCountsIn(it) }

    @Query("SELECT id FROM recipe")
    abstract suspend fun ids(): List<String>

    @Query("SELECT photoId FROM recipe WHERE photoId IS NOT NULL")
    abstract suspend fun photoIds(): List<String>

    @Query("SELECT id FROM recipe WHERE id IN (:ids)")
    protected abstract suspend fun existingIn(ids: List<String>): List<String>

    suspend fun existing(ids: Collection<String>): Set<String> = ids.chunked(MAX_IDS).flatMapTo(mutableSetOf()) { existingIn(it) }

    @Upsert
    protected abstract suspend fun upsert(recipe: RecipeEntity)

    @Query("DELETE FROM recipe WHERE id IN (:ids)")
    protected abstract suspend fun deleteRecipes(ids: List<String>)

    @Transaction
    open suspend fun delete(ids: List<String>) {
        ids.chunked(MAX_IDS).forEach {
            deleteRecipes(it)
            clearSearch(it)
        }
    }

    suspend fun delete(id: String) = delete(listOf(id))

    @Query("DELETE FROM ingredient WHERE recipeId = :id")
    protected abstract suspend fun clearIngredients(id: String)

    @Query("DELETE FROM step WHERE recipeId = :id")
    protected abstract suspend fun clearSteps(id: String)

    @Query("DELETE FROM recipe_note WHERE recipeId = :id")
    protected abstract suspend fun clearNotes(id: String)

    @Query("DELETE FROM nutrition WHERE recipeId = :id")
    protected abstract suspend fun clearNutrition(id: String)

    @Query("DELETE FROM recipe_organizer WHERE recipeId = :id")
    protected abstract suspend fun clearOrganizers(id: String)

    @Query("DELETE FROM recipe_search WHERE recipeId IN (:ids)")
    protected abstract suspend fun clearSearch(ids: List<String>)

    @Insert
    protected abstract suspend fun insertIngredients(rows: List<IngredientEntity>)

    @Insert
    protected abstract suspend fun insertSteps(rows: List<StepEntity>)

    @Insert
    protected abstract suspend fun insertNotes(rows: List<NoteEntity>)

    @Insert
    protected abstract suspend fun insertNutrition(rows: List<NutritionEntity>)

    @Insert
    protected abstract suspend fun insertOrganizers(rows: List<RecipeOrganizerEntity>)

    @Insert
    protected abstract suspend fun insertSearch(row: RecipeSearchEntity)

    @Transaction
    open suspend fun write(rows: RecipeRows) {
        val id = rows.recipe.id
        val known = recipe(id) != null
        upsert(rows.recipe)
        clearIngredients(id)
        clearSteps(id)
        clearNotes(id)
        clearNutrition(id)
        clearOrganizers(id)
        insertIngredients(rows.ingredients)
        insertSteps(rows.steps)
        insertNotes(rows.notes)
        insertNutrition(rows.nutrition)
        insertOrganizers(rows.organizers.mapIndexed { index, organizer -> RecipeOrganizerEntity(id, organizer.id, index) })
        if (known) clearSearch(listOf(id))
        insertSearch(searchRow(rows.toRecipe()))
    }

    /** Recipes are also found by the names of their categories, tags and tools, so a new name is indexed again. */
    @Transaction
    open suspend fun reindex(ids: List<String>) {
        ids.chunked(MAX_IDS).forEach { clearSearch(it) }
        ids.forEach { id -> rows(id)?.let { insertSearch(searchRow(it.toRecipe())) } }
    }

    @Query("UPDATE recipe SET favorite = :favorite, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setFavorite(id: String, favorite: Boolean, at: Long): Int

    @Query("UPDATE recipe SET rating = :rating, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setRating(id: String, rating: Double?, at: Long): Int

    @Query("UPDATE recipe SET lastCooked = :cookedAt, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setLastCooked(id: String, cookedAt: Long?, at: Long): Int

    /** Counts as a change to every recipe filed under the organizer, so the sync sends it. */
    @Query("UPDATE recipe SET updatedAt = :at WHERE id IN (SELECT recipeId FROM recipe_organizer WHERE organizerId = :organizerId)")
    abstract suspend fun touchFiledUnder(organizerId: String, at: Long)

    @Insert
    abstract suspend fun insertCooked(row: CookedEntity)

    @Query("DELETE FROM cooked WHERE id = :id")
    abstract suspend fun deleteCooked(id: String)

    @Query("SELECT * FROM cooked WHERE recipeId = :id ORDER BY cookedAt DESC")
    abstract suspend fun cooked(id: String): List<CookedEntity>

    @Query("SELECT COUNT(*) FROM cooked WHERE recipeId = :id")
    abstract suspend fun timesCooked(id: String): Int

    @Query("SELECT * FROM cooked ORDER BY cookedAt")
    abstract suspend fun allCooked(): List<CookedEntity>

    @Transaction
    open suspend fun cook(row: CookedEntity, at: Long) {
        insertCooked(row)
        val last = recipe(row.recipeId)?.lastCooked
        if (last == null || last < row.cookedAt) setLastCooked(row.recipeId, row.cookedAt, at)
    }

    @Query(
        """SELECT p.* FROM pantry_needs p JOIN recipe r ON r.id = p.recipeId AND r.updatedAt = p.recipeVersion
        WHERE p.format = :format""",
    )
    abstract suspend fun pantryNeeds(format: Int): List<PantryNeedsEntity>

    @Query(
        """SELECT r.id, r.updatedAt FROM recipe r LEFT JOIN pantry_needs p
        ON p.recipeId = r.id AND p.recipeVersion = r.updatedAt AND p.format = :format WHERE p.recipeId IS NULL""",
    )
    abstract suspend fun unreadForPantry(format: Int): List<RecipeVersion>

    @Upsert
    abstract suspend fun upsertPantryNeeds(rows: List<PantryNeedsEntity>)

    @Query("SELECT id, updatedAt FROM recipe")
    abstract suspend fun versions(): List<RecipeVersion>
}
