package app.aroma.feature.recipe

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import app.aroma.R
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.ItemActions
import app.aroma.ui.components.Planning
import app.aroma.ui.components.RecipeMetaLine
import app.aroma.ui.components.cookLabelRes
import java.time.LocalDate

enum class RecipeMenuSheet { Actions, Plan, Shop, Pins, Cookbooks, Organizers, Measures, Rating, Rework, Delete }

@Stable
class RecipeMenuState(sheet: RecipeMenuSheet? = null, planning: Planning? = null) {
    var recipe by mutableStateOf<RecipeSummary?>(null)
        private set
    var anchor by mutableStateOf<IntRect?>(null)
        private set
    var sheet by mutableStateOf(sheet)
        private set
    var planning by mutableStateOf(planning)
        private set

    fun open(recipe: RecipeSummary, anchor: IntRect?) {
        this.recipe = recipe
        this.anchor = anchor
        show(RecipeMenuSheet.Actions)
    }

    fun offer(recipe: RecipeSummary, day: LocalDate) {
        this.recipe = recipe
        show(RecipeMenuSheet.Plan)
        planning = Planning.Offering(day)
    }

    fun show(sheet: RecipeMenuSheet) {
        this.sheet = sheet
        planning = null
    }

    /** What was started for the recipe may still have something to say, so [recipe] stays. */
    fun close() {
        sheet = null
        planning = null
    }

    fun awaitPlan() {
        planning = Planning.Saving
    }

    /** True if the sheet goes on to the ingredients. It says itself then that the recipe is planned. */
    fun planned(day: LocalDate?): Boolean {
        if (planning != Planning.Saving) return false
        planning = if (day == null) Planning.Over else Planning.Offering(day)
        return day != null
    }

    companion object {
        val Saver: Saver<RecipeMenuState, Any> =
            listSaver(
                save = { listOf(it.sheet, (it.planning as? Planning.Offering)?.day) },
                restore = { (sheet, day) -> RecipeMenuState(sheet as RecipeMenuSheet?, (day as LocalDate?)?.let(Planning::Offering)) },
            )
    }
}

/** What can be done with a held recipe card. What the recipe's own page offers too stands in the same order there. */
@Composable
internal fun RecipeActionsMenu(
    open: Boolean,
    recipe: RecipeSummary,
    anchor: IntRect?,
    isFavorite: Boolean,
    actions: RecipeActions,
    onDismiss: () -> Unit,
    isCooking: Boolean = false,
) {
    ItemActions(
        open = open,
        title = recipe.name,
        anchor = anchor,
        actions =
            listOf(
                ItemAction(R.drawable.ic_cooking, stringResource(cookLabelRes(isCooking)), onClick = actions.onStartCooking),
                actions.entry(R.drawable.ic_calendar_add, R.string.recipe_add_to_plan, RecipeMenuSheet.Plan),
                actions.entry(R.drawable.ic_basket_add, R.string.recipe_add_to_list, RecipeMenuSheet.Shop),
                ItemAction(
                    if (isFavorite) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                    stringResource(if (isFavorite) R.string.action_unfavorite else R.string.action_favorite),
                    onClick = actions.onToggleFavorite,
                ),
                actions.entry(R.drawable.ic_book_add, R.string.recipe_add_to_cookbook, RecipeMenuSheet.Cookbooks, startsGroup = true),
                actions.entry(R.drawable.ic_pin, R.string.recipe_pin, RecipeMenuSheet.Pins),
                ItemAction(R.drawable.ic_edit, stringResource(R.string.action_edit), startsGroup = true, onClick = actions.onEdit),
                ItemAction(R.drawable.ic_share, stringResource(R.string.action_share), onClick = actions.onShare),
            ),
        onDismiss = onDismiss,
        meta = { RecipeMetaLine(recipe) },
    )
}

@Composable
internal fun RecipeActions.entry(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    sheet: RecipeMenuSheet,
    destructive: Boolean = false,
    startsGroup: Boolean = destructive,
): ItemAction = ItemAction(icon, stringResource(label), destructive, startsGroup) { onOpen(sheet) }
