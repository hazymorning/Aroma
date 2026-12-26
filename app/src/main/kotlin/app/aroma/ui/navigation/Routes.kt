package app.aroma.ui.navigation

import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import app.aroma.R
import app.aroma.feature.recipes.CollectionKind
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object RecipesRoute

@Serializable
data object MealPlanRoute

@Serializable
data object ShoppingRoute

@Serializable
data class RecipeRoute(val id: String)

@Serializable
data class CookRoute(val id: String, val scale: Double)

@Serializable
data class ShoppingModeRoute(val listId: String)

@Serializable
data object PantryRoute

@Serializable
data object CookbooksRoute

@Serializable
data class CollectionRoute(
    val kind: CollectionKind,
    val name: String,
    val id: String = "",
    val description: String = "",
)

@Serializable
data class AddRecipeRoute(val sharedUrl: String? = null, val job: String? = null)

@Serializable
data class EditorRoute(val id: String, val newName: String = "")

@Serializable
data object SettingsRoute

@Serializable
data object OrganizersRoute

@Serializable
data object LicensesRoute

@Serializable
data object AiSettingsRoute

@Serializable
data object BackupRoute

@Serializable
data object MealieRoute

@Serializable
data object PrivacyRoute

enum class Tab(
    val route: Any,
    val label: Int,
    val icon: Int,
    val selectedIcon: Int,
) {
    Home(HomeRoute, R.string.nav_home, R.drawable.ic_home, R.drawable.ic_home_selected),
    Recipes(RecipesRoute, R.string.nav_recipes, R.drawable.ic_recipes, R.drawable.ic_recipes_selected),
    MealPlan(MealPlanRoute, R.string.nav_meal_plan, R.drawable.ic_plan, R.drawable.ic_plan_selected),
    Shopping(ShoppingRoute, R.string.nav_shopping, R.drawable.ic_basket, R.drawable.ic_basket_selected),
}

internal fun NavDestination.tab(): Tab? = Tab.entries.firstOrNull { hasRoute(it.route::class) }
