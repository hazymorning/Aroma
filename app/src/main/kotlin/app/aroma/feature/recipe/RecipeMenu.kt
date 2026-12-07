package app.aroma.feature.recipe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import app.aroma.R
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.ItemActions
import app.aroma.ui.components.RecipeMetaLine
import java.time.LocalDate

enum class RecipeMenuSheet { Actions, Plan, Shop, Cookbooks }

/**
 * The sheets of a recipe card's long-press menu, or of a recipe's page; [recipe] is the held card's, and stays set after
 * the sheets close so the outcome message can still use it. [planned] is the day just planned while the sheets offer
 * its ingredients, and [planning] is set while saving.
 */
@Stable
class RecipeMenuState {
    var recipe by mutableStateOf<RecipeSummary?>(null)
        private set
    var sheet by mutableStateOf<RecipeMenuSheet?>(null)
    var planning by mutableStateOf(false)
    var planned by mutableStateOf<LocalDate?>(null)

    /** Where the held card sits in the window, so the actions can stand beside it in a wider window. */
    var anchor by mutableStateOf<IntRect?>(null)
        private set

    fun open(recipe: RecipeSummary, anchor: IntRect?) {
        this.recipe = recipe
        this.anchor = anchor
        planned = null
        sheet = RecipeMenuSheet.Actions
    }

    /** Offers the ingredients of a [recipe] planned outside the menu for [day], e.g. on Home or the meal plan. */
    fun offer(recipe: RecipeSummary, day: LocalDate) {
        this.recipe = recipe
        planned = day
        sheet = RecipeMenuSheet.Shop
    }

    /** A sheet waiting for the plan goes on to offer the ingredients for [day]; true if one does, as it confirms the plan. */
    fun offerPlanned(day: LocalDate): Boolean {
        if (!planning) return false
        planning = false
        planned = day
        return true
    }

    /** A plan that could not be saved closes the sheet waiting for it. */
    fun planFailed() {
        if (planning) close()
    }

    fun close() {
        sheet = null
        planning = false
        planned = null
    }

    companion object {
        /** Keeps the open sheet and the day it offers ingredients for, as a recipe's page does across rotation. */
        val Saver: Saver<RecipeMenuState, Any> =
            listSaver(
                save = { listOf(it.sheet, it.planned?.toEpochDay()) },
                restore = { saved ->
                    RecipeMenuState().apply {
                        sheet = saved[0] as RecipeMenuSheet?
                        planned = (saved[1] as Long?)?.let(LocalDate::ofEpochDay)
                    }
                },
            )
    }
}

/**
 * A held recipe card's actions, ordered by how often they are used: beside the card, at the [anchor] bounds in the
 * window, in a wider window, else on a sheet.
 */
@Composable
fun RecipeActionsMenu(
    open: Boolean,
    recipe: RecipeSummary,
    anchor: IntRect?,
    isFavorite: Boolean,
    onCook: () -> Unit,
    onPlan: () -> Unit,
    onShop: () -> Unit,
    onCookbook: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ItemActions(
        open = open,
        title = recipe.name,
        anchor = anchor,
        actions =
            listOf(
                ItemAction(R.drawable.ic_cooking, stringResource(R.string.recipe_start_cooking), onClick = onCook),
                ItemAction(R.drawable.ic_calendar_add, stringResource(R.string.recipe_add_to_plan), onClick = onPlan),
                ItemAction(R.drawable.ic_basket_add, stringResource(R.string.recipe_add_to_list), onClick = onShop),
                ItemAction(R.drawable.ic_book_add, stringResource(R.string.recipe_add_to_cookbook), onClick = onCookbook),
                ItemAction(
                    if (isFavorite) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                    stringResource(if (isFavorite) R.string.action_unfavorite else R.string.action_favorite),
                    onClick = onToggleFavorite,
                ),
                ItemAction(R.drawable.ic_share, stringResource(R.string.action_share), onClick = onShare),
            ),
        onDismiss = onDismiss,
        modifier = modifier,
        meta = { RecipeMetaLine(recipe) },
    )
}
