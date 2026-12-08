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

/** Full-screen shopping mode for one list, like cook mode for a recipe. */
@Serializable
data class ShoppingModeRoute(val listId: String)

/** The pantry page: recipes that match what is at hand. */
@Serializable
data object PantryRoute

/** Every cookbook, by its cover. */
@Serializable
data object CookbooksRoute

/** A cookbook, meal or the saved recipes; [id] is the cookbook id or the meal's name. */
@Serializable
data class CollectionRoute(
    val kind: CollectionKind,
    val name: String,
    val id: String = "",
    val description: String = "",
)

/** [sharedUrl] comes from a share, [job] from an import notification. */
@Serializable
data class AddRecipeRoute(val sharedUrl: String? = null, val job: String? = null)

/** [fresh] marks a recipe just started by name on the add page. */
@Serializable
data class EditorRoute(val id: String, val fresh: Boolean = false)

@Serializable
data object SettingsRoute

/** Managing categories and tags. */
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

/** The tab whose own page this is, or null for a page above one. */
internal fun NavDestination.tab(): Tab? = Tab.entries.firstOrNull { hasRoute(it.route::class) }
