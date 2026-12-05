package app.aroma.ui.navigation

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

/** Shopping mode for one list, over everything else, as cook mode is for a recipe. */
@Serializable
data class ShoppingModeRoute(val listId: String)

/** What can I cook: the recipes that go with what is at hand. */
@Serializable
data object PantryRoute

/** Recipes that belong together, on a page of their own; [id] names the cookbook or the meal. */
@Serializable
data class CollectionRoute(
    val kind: CollectionKind,
    val name: String,
    val id: String = "",
    val description: String = "",
)

/** The add screen; with [sharedUrl] a link shared to Aroma, with [job] an import to show, from its notification. */
@Serializable
data class AddRecipeRoute(val sharedUrl: String? = null, val job: String? = null)

@Serializable
data class EditorRoute(val id: String)

@Serializable
data object SettingsRoute

/** The categories and tags, to name, rename and remove. */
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
