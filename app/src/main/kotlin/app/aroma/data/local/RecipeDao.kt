package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery

data class RecipeRows(
    val recipe: RecipeEntity,
    val ingredients: List<IngredientEntity>,
    val steps: List<StepEntity>,
    val notes: List<NoteEntity>,
    val nutrition: List<NutritionEntity>,
    val organizers: List<OrganizerEntity>,
)

/** [id] is the organizer's id. */
data class FilingRow(
    val recipeId: String,
    val id: String,
    val type: OrganizerType,
    val name: String,
)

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

    /** Read in one transaction for a consistent snapshot. */
    @Transaction
    open suspend fun rows(id: String): RecipeRows? {
        val recipe = recipe(id) ?: return null
        return RecipeRows(recipe, ingredients(id), steps(id), notes(id), nutrition(id), organizers(id))
    }

    /** Runs a query built by [RecipeQueries]. */
    @RawQuery
    abstract suspend fun recipes(query: SupportSQLiteQuery): List<RecipeEntity>

    /** Runs an id query built by [RecipeQueries]. */
    @RawQuery
    abstract suspend fun ids(query: SupportSQLiteQuery): List<String>

    /** Categories and tags of all recipes, in filing order. */
    @Query(
        """SELECT ro.recipeId, o.id, o.type, o.name FROM recipe_organizer ro JOIN organizer o ON o.id = ro.organizerId
        WHERE o.type != 'Tool' ORDER BY ro.recipeId, ro.position""",
    )
    abstract suspend fun filings(): List<FilingRow>

    @Query(
        """SELECT ro.recipeId, o.id, o.type, o.name FROM recipe_organizer ro JOIN organizer o ON o.id = ro.organizerId
        WHERE o.type != 'Tool' AND ro.recipeId IN (:ids) ORDER BY ro.recipeId, ro.position""",
    )
    abstract suspend fun filingsOf(ids: List<String>): List<FilingRow>

    @Query("SELECT * FROM recipe WHERE id IN (:ids)")
    abstract suspend fun recipesOf(ids: List<String>): List<RecipeEntity>

    @Query("SELECT COUNT(*) FROM recipe")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM ingredient WHERE recipeId IN (:ids)")
    abstract suspend fun ingredientCount(ids: List<String>): Int

    @Query("SELECT id FROM recipe")
    abstract suspend fun ids(): List<String>

    @Query("SELECT photoId FROM recipe WHERE photoId IS NOT NULL")
    abstract suspend fun photoIds(): List<String>

    @Upsert
    abstract suspend fun upsert(recipe: RecipeEntity)

    @Query("DELETE FROM recipe WHERE id = :id")
    protected abstract suspend fun deleteRecipe(id: String)

    /** Deletes the search row too, which has no foreign key to cascade. */
    @Transaction
    open suspend fun delete(id: String) {
        deleteRecipe(id)
        clearSearch(id)
    }

    @Query("DELETE FROM ingredient WHERE recipeId = :id")
    abstract suspend fun clearIngredients(id: String)

    @Query("DELETE FROM step WHERE recipeId = :id")
    abstract suspend fun clearSteps(id: String)

    @Query("DELETE FROM recipe_note WHERE recipeId = :id")
    abstract suspend fun clearNotes(id: String)

    @Query("DELETE FROM nutrition WHERE recipeId = :id")
    abstract suspend fun clearNutrition(id: String)

    @Query("DELETE FROM recipe_organizer WHERE recipeId = :id")
    abstract suspend fun clearOrganizers(id: String)

    @Query("DELETE FROM recipe_search WHERE recipeId = :id")
    abstract suspend fun clearSearch(id: String)

    @Insert
    abstract suspend fun insertIngredients(rows: List<IngredientEntity>)

    @Insert
    abstract suspend fun insertSteps(rows: List<StepEntity>)

    @Insert
    abstract suspend fun insertNotes(rows: List<NoteEntity>)

    @Insert
    abstract suspend fun insertNutrition(rows: List<NutritionEntity>)

    @Insert
    abstract suspend fun insertOrganizers(rows: List<RecipeOrganizerEntity>)

    @Insert
    abstract suspend fun insertSearch(row: RecipeSearchEntity)

    /** Replaces the recipe and all its child rows atomically. */
    @Transaction
    open suspend fun write(rows: RecipeRows, search: RecipeSearchEntity) {
        val id = rows.recipe.id
        upsert(rows.recipe)
        clearIngredients(id)
        clearSteps(id)
        clearNotes(id)
        clearNutrition(id)
        clearOrganizers(id)
        clearSearch(id)
        insertIngredients(rows.ingredients)
        insertSteps(rows.steps)
        insertNotes(rows.notes)
        insertNutrition(rows.nutrition)
        insertOrganizers(rows.organizers.mapIndexed { index, organizer -> RecipeOrganizerEntity(id, organizer.id, index) })
        insertSearch(search)
    }

    @Query("UPDATE recipe SET favorite = :favorite, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setFavorite(id: String, favorite: Boolean, at: Long): Int

    @Query("UPDATE recipe SET rating = :rating, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setRating(id: String, rating: Double?, at: Long): Int

    @Query("UPDATE recipe SET lastCooked = :cookedAt, userUpdatedAt = :at WHERE id = :id")
    abstract suspend fun setLastCooked(id: String, cookedAt: Long?, at: Long): Int

    /** Bumps updatedAt, e.g. after re-filing, so the sync sends the change. */
    @Query("UPDATE recipe SET updatedAt = :at WHERE id IN (:ids)")
    abstract suspend fun touch(ids: List<String>, at: Long)

    @Insert
    abstract suspend fun insertCooked(row: CookedEntity)

    @Query("DELETE FROM cooked WHERE id = :id")
    abstract suspend fun deleteCooked(id: String)

    @Query("SELECT * FROM cooked WHERE recipeId = :id ORDER BY cookedAt DESC")
    abstract suspend fun cooked(id: String): List<CookedEntity>

    /** Logs [row] and advances lastCooked unless a later time is already set. */
    @Transaction
    open suspend fun cook(row: CookedEntity, at: Long) {
        insertCooked(row)
        val last = recipe(row.recipeId)?.lastCooked
        if (last == null || last < row.cookedAt) setLastCooked(row.recipeId, row.cookedAt, at)
    }

    @Query("SELECT * FROM pantry_needs")
    abstract suspend fun pantryNeeds(): List<PantryNeedsEntity>

    @Upsert
    abstract suspend fun upsertPantryNeeds(rows: List<PantryNeedsEntity>)

    @Query("SELECT id, updatedAt FROM recipe")
    abstract suspend fun versions(): List<RecipeVersion>
}

data class RecipeVersion(val id: String, val updatedAt: Long)
