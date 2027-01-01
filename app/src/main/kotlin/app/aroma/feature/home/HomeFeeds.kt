package app.aroma.feature.home

import app.aroma.core.model.LONG_AGO_WEEKS
import app.aroma.core.model.QUICK_MINUTES
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeOrder
import java.time.LocalDate

/** Suggestions change daily but stay the same within a day, and two sections of them differ. */
internal fun HomeBlock.recipeQuery(today: LocalDate): RecipeQuery? {
    fun daily(query: RecipeQuery) = query.copy(sort = RecipeSort.Random, seed = "$today-$id")

    fun ordered(query: RecipeQuery) =
        when (order) {
            HomeOrder.Own -> query.copy(first = arranged)
            HomeOrder.Daily -> daily(query)
            HomeOrder.Newest -> query.copy(sort = RecipeSort.Newest)
            HomeOrder.Rating -> query.copy(sort = RecipeSort.Rating)
            HomeOrder.Name -> query.copy(sort = RecipeSort.Name)
        }
    val source = source.orEmpty()
    return when (kind) {
        HomeKind.Quick -> daily(RecipeQuery(readyWithin = QUICK_MINUTES))
        HomeKind.Newest -> RecipeQuery(sort = RecipeSort.Newest)
        HomeKind.Random -> daily(RecipeQuery())
        HomeKind.NotCooked -> daily(RecipeQuery(neverCooked = true))
        HomeKind.LongAgo -> daily(RecipeQuery(cookedBefore = today.minusWeeks(LONG_AGO_WEEKS)))
        HomeKind.CookedLately -> RecipeQuery(cookedAtLeast = 1, sort = RecipeSort.LastMade)
        HomeKind.CookedOften -> RecipeQuery(cookedAtLeast = COOKED_OFTEN_TIMES, sort = RecipeSort.MostMade)
        HomeKind.TopRated -> RecipeQuery(minRating = TOP_RATED_STARS, sort = RecipeSort.Rating)
        HomeKind.Pinned -> ordered(RecipeQuery(ids = arranged))
        HomeKind.Saved -> ordered(RecipeQuery(favoritesOnly = true))
        HomeKind.Cookbook -> ordered(RecipeQuery(cookbook = source))
        HomeKind.Category -> ordered(RecipeQuery(categories = listOf(source)))
        HomeKind.Tag -> ordered(RecipeQuery(tags = listOf(source)))
        HomeKind.Today, HomeKind.Week, HomeKind.Shopping, HomeKind.Pantry, HomeKind.Rating, HomeKind.Ideas, HomeKind.Cookbooks -> null
    }
}

private const val COOKED_OFTEN_TIMES = 2
private const val TOP_RATED_STARS = 4
