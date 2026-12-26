package app.aroma.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.BoxHeader
import app.aroma.ui.components.CompactButtonReach
import app.aroma.ui.components.MetaLine
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.glyph
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.todayMealLabel
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import java.time.LocalDate

@Composable
internal fun TodayBox(part: BlockPart, state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val todays = state.todays
    val next = todays.firstOrNull { it.meal.over >= state.meal.over } ?: todays.lastOrNull()
    AnimatedContent(
        targetState = Today(next, if (next == null) emptyList() else todays - next, part.recipes),
        contentKey = { it.next?.id },
        transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier,
        label = "today",
    ) { today ->
        when {
            today.next == null -> NothingPlanned(state.date, today.suggestions, actions)
            part.block.look == HomeLook.Compact -> PlannedRows(listOf(today.next) + today.others, actions)
            else -> PlannedToday(today.next, today.others, actions)
        }
    }
}

private data class Today(val next: MealPlanEntry?, val others: List<MealPlanEntry>, val suggestions: List<RecipeSummary>)

@Composable
private fun PlannedToday(next: MealPlanEntry, others: List<MealPlanEntry>, actions: HomeActions) {
    val recipe = next.recipe
    TonalBox(contentPadding = PaddingValues()) {
        if (recipe != null) {
            RecipeImage(
                image = recipe.photo,
                size = PhotoSize.Small,
                modifier =
                    Modifier
                        .todayPhoto()
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.home_open_recipe),
                        ) { actions.onOpenRecipe(recipe.id) }
                        .semantics { contentDescription = recipe.name },
            )
        }
        val foot = if (recipe != null) BoxPadding - CompactButtonReach else BoxPadding
        Column(Modifier.padding(start = BoxPadding, end = BoxPadding, top = BoxPadding, bottom = foot)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = LocalResources.current.todayMealLabel(next.meal),
                    style = AromaTheme.type.meta,
                    modifier = Modifier.weight(1f),
                )
                if (recipe != null) recipeTime(recipe)?.let { MetaLine(listOf(it), icon = R.drawable.ic_clock) }
            }
            Text(
                text = next.name,
                style = AromaTheme.type.feature,
                maxLines = 2,
                modifier = Modifier.padding(top = EyebrowGap).semantics { heading() },
            )
            if (recipe == null && next.note.isNotBlank() && next.note != next.name) {
                Text(next.note, style = AromaTheme.type.bodySmall, modifier = Modifier.padding(top = Space.s4))
            }
            if (recipe != null) {
                FlowRow(
                    Modifier.padding(top = Space.s16 - CompactButtonReach),
                    horizontalArrangement = Arrangement.spacedBy(Space.s8),
                    verticalArrangement = Arrangement.spacedBy(Space.s8),
                ) {
                    PrimaryButton(
                        stringResource(R.string.recipe_start_cooking),
                        { actions.onCook(recipe.id) },
                        compact = true,
                        icon = R.drawable.ic_cooking,
                    )
                    SecondaryButton(stringResource(R.string.home_recipe), { actions.onOpenRecipe(recipe.id) }, compact = true)
                }
            }
        }
        if (others.isNotEmpty()) {
            Column(
                Modifier.padding(start = BoxPadding, end = BoxPadding, bottom = BoxPadding),
                verticalArrangement = Arrangement.spacedBy(Space.s12),
            ) {
                others.forEach { entry -> PlannedRow(entry, actions) }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
internal fun Modifier.todayPhoto(): Modifier =
    photoSize(TODAY_PHOTO, LocalWindowInfo.current.containerDpSize.height * TODAY_PHOTO_MAX_SHARE)

private const val TODAY_PHOTO = 2f
private const val TODAY_PHOTO_MAX_SHARE = 0.45f

@Composable
private fun PlannedRows(meals: List<MealPlanEntry>, actions: HomeActions) {
    TonalBox {
        BoxHeader(stringResource(R.string.home_today))
        Column(Modifier.padding(top = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
            meals.forEachIndexed { index, entry ->
                val recipe = entry.recipe
                PlannedRow(
                    entry = entry,
                    actions = actions,
                    trailing =
                        if (index == 0 && recipe != null) {
                            { TextAction(stringResource(R.string.home_cook), { actions.onCook(recipe.id) }) }
                        } else {
                            null
                        },
                )
            }
        }
    }
}

@Composable
private fun PlannedRow(entry: MealPlanEntry, actions: HomeActions, trailing: (@Composable () -> Unit)? = null) {
    val recipe = entry.recipe
    RecipeRow(
        title = entry.name,
        image = recipe?.photo,
        onClick = { if (recipe != null) actions.onOpenRecipe(recipe.id) else actions.onOpenPlan(entry.date) },
        meta = listOfNotNull(mealLabel(entry.meal), recipe?.let { recipeTime(it) }),
        fallbackIcon = entry.glyph(),
        trailing = trailing,
    )
}

@Composable
private fun NothingPlanned(date: LocalDate, suggestions: List<RecipeSummary>, actions: HomeActions) {
    val haptics = LocalHapticFeedback.current
    TonalBox {
        BoxHeader(stringResource(R.string.home_today_empty))
        if (suggestions.isEmpty()) {
            TextAction(stringResource(R.string.home_today_plan), { actions.onOpenPlan(date) }, icon = R.drawable.ic_add)
        } else {
            Column(Modifier.padding(top = Space.s12), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
                suggestions.forEach { recipe ->
                    RecipeRow(
                        recipe = recipe,
                        onClick = { actions.onOpenRecipe(recipe.id) },
                        onLongClick = { actions.onRecipeMenu(recipe, it) },
                        trailing = {
                            TextAction(stringResource(R.string.recipe_action_plan), {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                actions.onPlanToday(recipe)
                            })
                        },
                    )
                }
            }
        }
    }
}
