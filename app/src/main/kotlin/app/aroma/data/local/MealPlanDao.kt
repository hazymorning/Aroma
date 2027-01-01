package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.aroma.core.model.Meal
import java.time.LocalDate

@Dao
abstract class MealPlanDao {
    @Query("SELECT * FROM meal_plan WHERE day BETWEEN :from AND :to ORDER BY day, createdAt")
    abstract suspend fun range(from: LocalDate, to: LocalDate): List<MealPlanEntity>

    @Query("SELECT * FROM meal_plan WHERE id = :id")
    abstract suspend fun get(id: String): MealPlanEntity?

    @Query("SELECT MIN(day) FROM meal_plan WHERE recipeId = :recipeId AND day >= :from")
    abstract suspend fun nextDay(recipeId: String, from: LocalDate): LocalDate?

    @Upsert
    abstract suspend fun upsert(entry: MealPlanEntity)

    @Query("UPDATE meal_plan SET day = :day, meal = :meal, updatedAt = :at WHERE id = :id")
    abstract suspend fun move(id: String, day: LocalDate, meal: Meal, at: Long): Int

    @Query("DELETE FROM meal_plan WHERE id = :id")
    abstract suspend fun delete(id: String)
}
