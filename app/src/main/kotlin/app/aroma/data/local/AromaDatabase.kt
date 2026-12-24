package app.aroma.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/** In bytes. Android would store a longer row, but could never read it again. */
const val MAX_ROW = 3 * 1024 * 1024 / 2

@Database(
    entities = [
        RecipeEntity::class,
        IngredientEntity::class,
        StepEntity::class,
        NoteEntity::class,
        NutritionEntity::class,
        OrganizerEntity::class,
        RecipeOrganizerEntity::class,
        CookbookEntity::class,
        CookbookRecipeEntity::class,
        CookedEntity::class,
        MealPlanEntity::class,
        ShoppingListEntity::class,
        AisleEntity::class,
        ListAisleEntity::class,
        ShoppingItemEntity::class,
        ItemRecipeEntity::class,
        AisleMemoryEntity::class,
        RecipeSearchEntity::class,
        PantryNeedsEntity::class,
        MealieRecipeLink::class,
        MealieLink::class,
        MealieItemLink::class,
        MealieQueuedChange::class,
        MealieClaim::class,
    ],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AromaDatabase : RoomDatabase() {
    abstract fun recipes(): RecipeDao

    abstract fun organizers(): OrganizerDao

    abstract fun cookbooks(): CookbookDao

    abstract fun mealPlan(): MealPlanDao

    abstract fun shopping(): ShoppingDao

    abstract fun mealie(): MealieDao

    abstract fun backup(): BackupDao

    companion object {
        const val NAME = "aroma.db"

        fun open(context: Context): AromaDatabase =
            Room.databaseBuilder(context, AromaDatabase::class.java, NAME).addMigrations(*Migrations.All).build()
    }
}
