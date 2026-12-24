package app.aroma.feature.mealplan

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import app.aroma.R
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.MealCard
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.glyph
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.menuAnchor
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.rememberMenuAnchor
import app.aroma.ui.components.weekday
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate

/** A tap opens the recipe, or shows what can be done with a dish that has none. */
@Composable
internal fun PlannedMeal(entry: MealPlanEntry, past: Boolean, actions: MealPlanActions, modifier: Modifier = Modifier) {
    val recipe = entry.recipe
    val anchor = rememberMenuAnchor()
    val onClick = { if (recipe != null) actions.onOpenEntry(entry) else actions.onEntryMenu(entry, anchor.bounds()) }
    val onHold = { bounds: IntRect? -> actions.onEntryMenu(entry, bounds) }
    val meta = listOfNotNull(mealLabel(entry.meal), recipe?.let { recipeTime(it) } ?: entry.note.takeIf { it != entry.name })
    val spoken =
        entryActions(entry, actions).map { action ->
            CustomAccessibilityAction(action.label) {
                action.onClick()
                true
            }
        }
    val item = modifier.menuAnchor(anchor).semantics { customActions = spoken }
    if (LocalWindowLayout.current.wide) {
        MealCard(
            title = entry.name,
            image = recipe?.photo,
            meta = meta,
            onClick = onClick,
            onLongClick = onHold,
            dimmed = past,
            fallbackIcon = entry.glyph(),
            modifier = item,
        )
    } else {
        RecipeRow(
            title = entry.name,
            image = recipe?.photo,
            onClick = onClick,
            meta = meta,
            onLongClick = onHold,
            dimmed = past,
            thumbnail = MealPhotoSize,
            fallbackIcon = entry.glyph(),
            modifier = item,
        )
    }
}

internal val MealPhotoSize = Space.s64

@Composable
@ReadOnlyComposable
internal fun entryActions(entry: MealPlanEntry, actions: MealPlanActions): List<ItemAction> {
    val shop = ItemAction(R.drawable.ic_basket_add, stringResource(R.string.recipe_add_to_list)) { actions.onShopEntry(entry) }
    val move = ItemAction(R.drawable.ic_plan, stringResource(R.string.plan_move)) { actions.onStartMove(entry) }
    val remove = ItemAction(R.drawable.ic_delete, stringResource(R.string.plan_remove), destructive = true) { actions.onRemoveEntry(entry) }
    return if (entry.recipe != null) listOf(shop, move, remove) else listOf(move, remove)
}

@Composable
internal fun DayMark(date: LocalDate, today: LocalDate, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val isToday = date == today
    val quiet = if (date < today) colors.inkTertiary else colors.inkSecondary
    val spoken = "${weekday(date, locale)} ${date.dayOfMonth}."
    val meta = AromaTheme.type.meta
    Column(modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(
            if (isToday) stringResource(R.string.home_today) else weekdayShort(date, locale),
            style = if (isToday) meta.copy(fontWeight = FontWeight.Medium) else meta,
            color = if (isToday) colors.accent else quiet,
            maxLines = 1,
        )
        Text(
            date.dayOfMonth.toString(),
            style = AromaTheme.type.numeral,
            color = if (isToday) colors.ink else quiet,
            maxLines = 1,
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}

@Composable
@ReadOnlyComposable
internal fun addLabel(date: LocalDate): String = stringResource(R.string.plan_add_for, weekday(date, currentLocale()))
