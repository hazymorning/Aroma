package app.aroma.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.Card
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.LocalPageComes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.atOnce
import app.aroma.ui.components.cookLabelRes
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.todayMealLabel
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize

/** What there is to eat today: the planned dishes from the [first] that is still to come, or ideas while nothing is planned. */
internal class Today(val dishes: List<TodayDish>, val first: Int = 0, val meals: List<MealPlanEntry> = emptyList()) {
    val planned: Boolean get() = meals.isNotEmpty()
    val key: String get() = if (planned) "planned" else dishes.firstOrNull()?.id.orEmpty()
}

@Composable
internal fun today(part: BlockPart, state: HomeUiState, actions: HomeActions): Today {
    val meals = state.todays
    if (meals.isEmpty()) return Today(part.recipes.map { idea(it, state, actions) })
    val next = meals.indexOfFirst { it.meal.over >= state.meal.over }
    return Today(meals.map { planned(it, state.cooking, actions) }, if (next < 0) meals.lastIndex else next, meals)
}

@Composable
private fun planned(entry: MealPlanEntry, cooking: String?, actions: HomeActions): TodayDish {
    val resources = LocalResources.current
    val recipe = entry.recipe
    val opens = stringResource(R.string.home_open_recipe)
    // In a low window the bar below leads back to the dish, and would lie over its button here.
    val cooks = recipe != null && !(LocalWindowLayout.current.shortHeight && recipe.id == cooking)
    val cook =
        if (!cooks) {
            null
        } else {
            TodayAction(stringResource(cookLabelRes(recipe.id == cooking)), R.drawable.ic_cooking, stringResource(R.string.home_cook)) {
                actions.onCook(recipe.id)
            }
        }
    return TodayDish(
        id = entry.id,
        name = entry.name,
        photo = recipe?.photo,
        eyebrow = listOfNotNull(resources.todayMealLabel(entry.meal), recipe?.let { resources.recipeTime(it) }),
        note = entry.remark.takeIf { recipe == null },
        action = cook,
        onOpen = { if (recipe != null) actions.onOpenRecipe(recipe.id) else actions.onOpenPlan(entry.date) },
        opens = opens.takeIf { recipe != null },
        onMenu = recipe?.let { { place -> actions.onRecipeMenu(it, place) } },
    )
}

@Composable
private fun idea(recipe: RecipeSummary, state: HomeUiState, actions: HomeActions): TodayDish {
    val haptics = LocalHapticFeedback.current
    return TodayDish(
        id = recipe.id,
        name = recipe.name,
        photo = recipe.photo,
        eyebrow = listOfNotNull(ideaFor(state), LocalResources.current.recipeTime(recipe)),
        action =
            TodayAction(stringResource(R.string.plan_for_today), R.drawable.ic_calendar_add, stringResource(R.string.recipe_action_plan)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                actions.onPlanToday(recipe)
            },
        onOpen = { actions.onOpenRecipe(recipe.id) },
        opens = stringResource(R.string.home_open_recipe),
        onMenu = { actions.onRecipeMenu(recipe, it) },
    )
}

/** It names the next meal if the ideas were chosen for it. */
@Composable
@ReadOnlyComposable
private fun ideaFor(state: HomeUiState): String =
    stringResource(
        when {
            !state.suggestionsForMeal -> R.string.home_today_idea
            state.meal == Meal.Breakfast -> R.string.home_idea_breakfast
            state.meal == Meal.Lunch -> R.string.home_idea_lunch
            state.meal == Meal.Dinner -> R.string.home_idea_dinner
            else -> R.string.home_today_idea
        },
    )

/** Today where it does not stand at the top of a phone's page: a photo as a card, or rows. */
@Composable
internal fun TodaySection(part: BlockPart, state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val today = today(part, state, actions)
    val pageComes = LocalPageComes.current
    val inRows = { shown: Today -> shown.planned && part.block.look == HomeLook.Compact }
    AnimatedContent(
        targetState = today,
        contentKey = { it.key },
        transitionSpec = { if (pageComes) atOnce() else newDishes(overPhoto = targetState.dishes.pictured && !inRows(targetState)) },
        modifier = modifier,
        label = "today",
    ) { shown ->
        when {
            shown.dishes.isEmpty() -> NothingPlanned { actions.onOpenPlan(state.date) }
            inRows(shown) -> PlannedRows(shown.meals, shown.first, state.cooking, actions)
            else -> TodayPhotos(shown.dishes, shown.first, cardHeight(), Modifier.padding(horizontal = BarMargin), card = true)
        }
    }
}

/**
 * A photo comes in over the one before it. If both of them faded, the ground would show between them, and the photo of an idea
 * would flicker as soon as it is planned.
 */
internal fun AnimatedContentTransitionScope<*>.newDishes(overPhoto: Boolean): ContentTransform =
    if (overPhoto) {
        fadeIn(Motion.state()) togetherWith ExitTransition.KeepUntilTransitionsFinished using roomAtOnce()
    } else {
        fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using roomAtOnce()
    }

@Composable
@ReadOnlyComposable
private fun cardHeight(): Dp = headHeight(CARD_SHARE).coerceIn(LeastCard, MostCard)

private const val CARD_SHARE = 0.5f
private val LeastCard = 240.dp
private val MostCard = 420.dp

@Composable
private fun NothingPlanned(onPlan: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = BarMargin)) {
        Text(stringResource(R.string.home_today_empty), AromaTheme.type.section)
        SecondaryButton(
            text = stringResource(R.string.home_today_plan),
            onClick = onPlan,
            modifier = Modifier.padding(top = Space.s16),
            icon = R.drawable.ic_calendar_add,
            compact = true,
        )
    }
}

@Composable
private fun PlannedRows(meals: List<MealPlanEntry>, first: Int, cooking: String?, actions: HomeActions) {
    Card(Modifier.fillMaxWidth().padding(horizontal = BarMargin), contentPadding = PaddingValues(vertical = Space.s8)) {
        meals.forEachIndexed { index, entry ->
            if (index > 0) Separator(start = CardPadding + ThumbnailSize + Space.s16)
            PlannedRow(entry, cooks = index == first, isCooking = entry.recipe?.id == cooking, actions)
        }
    }
}

@Composable
private fun PlannedRow(entry: MealPlanEntry, cooks: Boolean, isCooking: Boolean, actions: HomeActions) {
    val recipe = entry.recipe
    val button: (@Composable () -> Unit)? =
        if (!cooks || recipe == null) {
            null
        } else {
            {
                val label = if (isCooking) R.string.home_keep_cooking else R.string.home_cook
                PrimaryButton(stringResource(label), { actions.onCook(recipe.id) }, compact = true)
            }
        }
    RecipeRow(
        title = entry.name,
        onClick = { if (recipe != null) actions.onOpenRecipe(recipe.id) else actions.onOpenPlan(entry.date) },
        meta = listOfNotNull(mealLabel(entry.meal), recipe?.let { recipeTime(it) }),
        modifier = Modifier.padding(horizontal = CardPadding, vertical = Space.s12),
        trailing = button,
    ) { DishThumbnail(recipe?.photo, entry.name, it) }
}
