package app.aroma.testing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.local.AromaDatabase
import app.aroma.data.photo.PhotoStore
import app.aroma.data.photo.RemotePhotos
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.PantryRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import java.io.Closeable
import java.io.File
import java.time.Clock
import java.util.UUID

/** App data on an in-memory database; phones in one test share a [clock] so their edits stay ordered. */
class LocalData(
    val clock: Clock = SteppingClock(),
    /** Source of photos not downloaded yet, like a synced server. */
    remote: () -> RemotePhotos? = { null },
) : Closeable {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    val database: AromaDatabase =
        Room
            .inMemoryDatabaseBuilder(context, AromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    val photoFolder = File(context.filesDir, "photos-${UUID.randomUUID()}")
    val photos = PhotoStore(photoFolder, remote)
    val recipes = RecipeRepository(database, clock)
    val organizers = OrganizerRepository(database, clock)
    val cookbooks = CookbookRepository(database, recipes, clock)
    val mealPlans = MealPlanRepository(database, recipes, clock)
    val shopping = ShoppingRepository(database, defaultListName = { LIST }, defaultAisles = { AISLES }, clock = clock)
    val pantry = PantryRepository(database, recipes)

    override fun close() {
        database.close()
        photoFolder.deleteRecursively()
    }

    companion object {
        const val LIST = "Einkaufsliste"
        val AISLES = listOf("Obst und Gemüse", "Milchprodukte und Eier", "Backen und Gewürze")
    }
}
