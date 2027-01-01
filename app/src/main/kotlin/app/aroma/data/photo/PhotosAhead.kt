package app.aroma.data.photo

import android.content.Context
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.pick
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/** Has the photos that the tabs begin with in memory before they are opened, so that none of them comes in after its page. */
class PhotosAhead(
    private val context: Context,
    private val store: PhotoStore,
    private val recipes: RecipeRepository,
    private val cookbooks: CookbookRepository,
    private val mealPlans: MealPlanRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    suspend fun load() {
        val loader = SingletonImageLoader.get(context)
        withContext(Dispatchers.IO) {
            // One that is still at the server would keep the others waiting.
            for (photo in first().filter { store.has(it, PhotoSize.Small) }) {
                // In a full memory each would push out another one that is needed sooner.
                if (loader.memoryCache?.let { it.size > it.maxSize * FULL } == true) break
                // As large as it is, a photo in memory does for every place it is shown in.
                val request =
                    ImageRequest
                        .Builder(context)
                        .data(PhotoRequest(photo, PhotoSize.Small))
                        .size(Size.ORIGINAL)
                        .build()
                loader.execute(request)
            }
        }
    }

    private suspend fun first(): Set<Photo> {
        val newest = recipes.recipes(RecipeQuery(), limit = NEWEST).first().mapNotNull { it.photo }
        val monday = LocalDate.now(clock).with(DayOfWeek.MONDAY)
        val planned = mealPlans.range(monday, DAYS).first().mapNotNull { it.recipe?.photo }
        val covers =
            cookbooks.savedCover().first().photos +
                cookbooks
                    .covers()
                    .first()
                    .take(BOOKS)
                    .flatMap { it.photos }
        return (newest.take(IN_VIEW) + planned + covers + toBuy() + newest).toSet()
    }

    /** Beside each thing on the list stands the dish it is for. */
    private suspend fun toBuy(): List<Photo> {
        val list = shopping.lists().first().pick(settings.settings.first().lastShoppingList) ?: return emptyList()
        val items =
            shopping
                .list(list.id)
                .first()
                ?.items
                .orEmpty()
        return items.filter { !it.checked }.mapNotNull { it.photo }
    }

    private companion object {
        const val NEWEST = 12
        const val IN_VIEW = 6
        const val DAYS = 7L
        const val BOOKS = 3
        const val FULL = 0.6
    }
}
