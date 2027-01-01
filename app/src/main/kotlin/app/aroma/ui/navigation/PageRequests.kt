package app.aroma.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import app.aroma.LaunchRequest
import java.time.LocalDate

@Stable
class PageRequests(private val nav: NavController, val home: HomeEditing) {
    var search by mutableStateOf(false)
    var allRecipes by mutableStateOf(false)
    var planDay by mutableStateOf<LocalDate?>(null)

    /** The plan asks what there will be on this day. */
    var addTo by mutableStateOf<LocalDate?>(null)
    var shopping by mutableStateOf<LaunchRequest.Shopping?>(null)
    var shared by mutableStateOf<LaunchRequest.Shared?>(null)

    /** Whether the plan shows the days of this week that are over, until another tab is opened. */
    var pastDaysOpen by mutableStateOf(false)

    fun addToPlan(day: LocalDate) {
        addTo = day
        open(LaunchRequest.MealPlan(day))
    }

    fun open(request: LaunchRequest) {
        when (request) {
            is LaunchRequest.Import -> {
                nav.navigate(AddRecipeRoute(request.url))
            }

            is LaunchRequest.Shared -> {
                shared = request
                nav.navigate(AddRecipeRoute())
            }

            LaunchRequest.AddRecipe -> {
                nav.navigate(AddRecipeRoute())
            }

            is LaunchRequest.ShowImport -> {
                nav.replaceAddPage(AddRecipeRoute(job = request.job.toString()))
            }

            is LaunchRequest.Recipe -> {
                nav.replaceAddPage(RecipeRoute(request.id))
            }

            LaunchRequest.Backup -> {
                nav.navigate(BackupRoute) { launchSingleTop = true }
            }

            LaunchRequest.Search -> {
                search = true
                nav.navigateToTab(Tab.Recipes, ownPage = true)
            }

            LaunchRequest.AllRecipes -> {
                allRecipes = true
                nav.navigateToTab(Tab.Recipes, ownPage = true)
            }

            is LaunchRequest.ShowTab -> {
                nav.navigateToTab(request.tab)
            }

            is LaunchRequest.MealPlan -> {
                planDay = request.day
                nav.navigateToTab(Tab.MealPlan, ownPage = true)
            }

            is LaunchRequest.Shopping -> {
                shopping = request
                nav.navigateToTab(Tab.Shopping, ownPage = true)
            }
        }
    }
}

/** An add page still open would show the same import again. */
internal fun NavController.replaceAddPage(route: Any) = navigate(route) { popUpTo<AddRecipeRoute> { inclusive = true } }
