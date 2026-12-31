package app.aroma.feature.recipe

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Recipe
import app.aroma.ui.components.BarAction
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.cookLabelRes
import app.aroma.ui.components.plannedText
import app.aroma.ui.theme.currentLocale

/** What is offered beside the button to cook. Once it is [done], its [label] says what came of it. */
private class SideAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val done: Boolean,
    val onClick: () -> Unit,
)

/** To plan the dish and to put it on the shopping list. What is done names the day, or that it is on the list. */
@Composable
private fun sideActions(recipe: Recipe, state: RecipeUiState, actions: RecipeActions): List<SideAction> {
    val planned = state.planned
    val open = stringResource(R.string.recipe_action_plan)
    val plan =
        SideAction(
            icon = R.drawable.ic_calendar_add,
            label = if (planned != null) plannedText(LocalResources.current, planned, state.today, currentLocale()) else open,
            done = planned != null,
            onClick = { actions.onOpen(RecipeMenuSheet.Plan) },
        )
    if (recipe.ingredients.isEmpty()) return listOf(plan)
    val shop =
        SideAction(
            icon = R.drawable.ic_basket_add,
            label = stringResource(if (state.toBuy) R.string.recipe_on_list else R.string.recipe_action_shop),
            done = state.toBuy,
            onClick = { actions.onOpen(RecipeMenuSheet.Shop) },
        )
    return listOf(plan, shop)
}

@Composable
internal fun RecipeActionBar(recipe: Recipe, state: RecipeUiState, actions: RecipeActions, modifier: Modifier = Modifier) =
    BottomActionBar(
        primary = { width -> CookButton(recipe, state.isCooking, actions.onStartCooking, width) },
        modifier = modifier,
        leading = { sideActions(recipe, state, actions).forEach { BarAction(it.icon, it.label, it.onClick, it.done) } },
    )

/** The same in the head row. */
@Composable
internal fun HeadActions(recipe: Recipe, state: RecipeUiState, actions: RecipeActions) =
    sideActions(recipe, state, actions).forEach { action ->
        IconButton(action.icon, action.label, action.onClick, place = IconButtonPlace.Header, confirmed = action.done)
    }

@Composable
internal fun CookButton(
    recipe: Recipe,
    isCooking: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) = PrimaryButton(
    text = stringResource(cookLabelRes(isCooking)),
    short = stringResource(if (isCooking) R.string.home_keep_cooking else R.string.home_cook),
    onClick = onClick,
    icon = R.drawable.ic_cooking,
    enabled = recipe.steps.isNotEmpty(),
    compact = compact,
    modifier = modifier,
)
