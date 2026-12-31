package app.aroma.data.repository

import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.changes
import app.aroma.data.local.observe
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class MealPlanRepository(private val database: AromaDatabase, private val recipes: RecipeRepository, private val clock: Clock) {
    private val dao = database.mealPlan()

    fun changes(): Flow<Unit> = database.changes(*TABLES)

    fun range(start: LocalDate, days: Long): Flow<List<MealPlanEntry>> = database.observe(*TABLES) { read(start, days) }

    /** The next day a recipe is planned for, [from] this one on. */
    fun nextDay(recipeId: String, from: LocalDate): Flow<LocalDate?> = database.observe("meal_plan") { dao.nextDay(recipeId, from) }

    /** The dishes of a day stand in the order of its meals, and those of one meal in the order they were planned. */
    suspend fun read(start: LocalDate, days: Long): List<MealPlanEntry> {
        val rows = dao.range(start, start.plusDays(days - 1))
        val planned = recipes.summaries(rows.mapNotNull { it.recipeId })
        return rows
            .mapNotNull { row ->
                MealPlanEntry(
                    id = row.id,
                    date = row.day,
                    meal = row.meal,
                    title = row.title,
                    note = row.note,
                    recipe = row.recipeId?.let { planned[it] ?: return@mapNotNull null },
                    createdAt = Instant.ofEpochMilli(row.createdAt),
                )
            }.sortedWith(compareBy({ it.date }, { it.meal.ordinal }))
    }

    /** A dish without a recipe is planned by its [title] and [note]. */
    suspend fun add(
        date: LocalDate,
        meal: Meal,
        recipeId: String?,
        title: String = "",
        note: String = "",
    ): String {
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        dao.upsert(MealPlanEntity(id, date, meal, recipeId, title.trim(), note.trim(), now, now))
        return id
    }

    suspend fun restore(entry: MealPlanEntry) {
        dao.upsert(
            MealPlanEntity(
                id = entry.id,
                day = entry.date,
                meal = entry.meal,
                recipeId = entry.recipe?.id,
                title = entry.title,
                note = entry.note,
                createdAt = entry.createdAt.toEpochMilli(),
                updatedAt = clock.millis(),
            ),
        )
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun move(id: String, date: LocalDate, meal: Meal) {
        if (dao.move(id, date, meal, clock.millis()) == 0) throw AromaError.NotFound()
    }

    private companion object {
        val TABLES = arrayOf("meal_plan", "recipe", "recipe_organizer", "organizer")
    }
}
