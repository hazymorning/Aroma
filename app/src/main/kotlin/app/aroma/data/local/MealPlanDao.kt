package app.aroma.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert

@Dao
abstract class MealPlanDao {
    /** The entries of the days from [from] to [to], both ISO dates, by day and in the order they were planned. */
    @Query("SELECT * FROM meal_plan WHERE day BETWEEN :from AND :to ORDER BY day, createdAt")
    abstract suspend fun range(from: String, to: String): List<MealPlanEntity>

    @Query("SELECT * FROM meal_plan WHERE id = :id")
    abstract suspend fun get(id: String): MealPlanEntity?

    @Insert
    abstract suspend fun insert(entry: MealPlanEntity)

    @Upsert
    abstract suspend fun upsert(entry: MealPlanEntity)

    @Query("UPDATE meal_plan SET day = :day, meal = :meal, updatedAt = :at WHERE id = :id")
    abstract suspend fun move(id: String, day: String, meal: String, at: Long): Int

    @Query("DELETE FROM meal_plan WHERE id = :id")
    abstract suspend fun delete(id: String)
}
