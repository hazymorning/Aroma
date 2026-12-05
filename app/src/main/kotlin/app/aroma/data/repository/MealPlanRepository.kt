package app.aroma.data.repository

import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.observe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

/** Meal plan entries per day and meal, each a recipe or a free-text dish. */
class MealPlanRepository(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.mealPlan()

    /** Emits on each later change to the plan or its recipes, not on collection. */
    fun changes(): Flow<Unit> = database.invalidationTracker.createFlow(*TABLES, emitInitialState = false).map { }

    /** Entries of [days] days from [start], sorted by day and meal. */
    fun range(start: LocalDate, days: Long): Flow<List<MealPlanEntry>> = database.observe(*TABLES) { read(start, days) }

    suspend fun read(start: LocalDate, days: Long): List<MealPlanEntry> {
        val rows = dao.range(start.toString(), start.plusDays(days - 1).toString())
        val planned = recipes.summaries(rows.mapNotNull { it.recipeId })
        return rows
            .mapNotNull { row ->
                MealPlanEntry(
                    id = row.id,
                    date = LocalDate.parse(row.day),
                    type = MealType.entries.firstOrNull { it.name == row.meal } ?: MealType.Dinner,
                    title = row.title,
                    note = row.note,
                    recipe = row.recipeId?.let { planned[it] ?: return@mapNotNull null },
                )
            }.sortedWith(compareBy({ it.date }, { it.type.ordinal }))
    }

    /** Plans [recipeId] or, if null, a dish described by [title] and [note]; returns the entry id. */
    suspend fun add(
        date: LocalDate,
        type: MealType,
        recipeId: String?,
        title: String = "",
        note: String = "",
    ): String {
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        dao.insert(MealPlanEntity(id, date.toString(), type.name, recipeId, title.trim(), note.trim(), now, now))
        return id
    }

    /** Re-adds a deleted [entry] under its old id, for undo. */
    suspend fun restore(entry: MealPlanEntry) {
        val now = clock.millis()
        dao.upsert(MealPlanEntity(entry.id, entry.date.toString(), entry.type.name, entry.recipe?.id, entry.title, entry.note, now, now))
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun move(id: String, date: LocalDate, type: MealType) {
        if (dao.move(id, date.toString(), type.name, clock.millis()) == 0) throw AromaError.NotFound()
    }

    private companion object {
        val TABLES = arrayOf("meal_plan", "recipe", "recipe_organizer", "organizer")
    }
}
