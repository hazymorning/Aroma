package app.aroma.feature.mealplan

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.DIMMED_PHOTO
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.HeadPicture
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.PictureHead
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.clickableWithMenu
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.menuAnchor
import app.aroma.ui.components.pressTint
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.rememberMenuAnchor
import app.aroma.ui.components.weekday
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate

/** What a tap on a planned dish does, what holding it opens, and the same for TalkBack. */
private class DishTaps(val onClick: () -> Unit, val onHold: (IntRect?) -> Unit, val place: Modifier)

/** A tap opens the recipe, or shows what can be done with a dish that has none. */
@Composable
private fun rememberDishTaps(entry: MealPlanEntry, today: LocalDate, actions: MealPlanActions): DishTaps {
    val anchor = rememberMenuAnchor()
    val spoken =
        entryActions(entry, today, actions).map { action ->
            CustomAccessibilityAction(action.label) {
                action.onClick()
                true
            }
        }
    return DishTaps(
        onClick = { if (entry.recipe != null) actions.onOpenEntry(entry) else actions.onEntryMenu(entry, anchor.bounds()) },
        onHold = { bounds -> actions.onEntryMenu(entry, bounds) },
        place = Modifier.menuAnchor(anchor).semantics { customActions = spoken },
    )
}

@Composable
private fun metaOf(entry: MealPlanEntry): List<String> =
    listOfNotNull(mealLabel(entry.meal), entry.recipe?.let { recipeTime(it) } ?: entry.remark)

/** A planned dish with its photo in front, or in a wide window [standing] below it. */
@Composable
internal fun PlannedDish(
    entry: MealPlanEntry,
    today: LocalDate,
    actions: MealPlanActions,
    modifier: Modifier = Modifier,
    standing: Boolean = false,
) {
    val taps = rememberDishTaps(entry, today, actions)
    val photo = entry.recipe?.photo
    val dimmed = entry.date < today
    if (standing) {
        val interaction = remember { MutableInteractionSource() }
        Column(modifier.then(taps.place).clickableWithMenu(interaction, taps.onClick, taps.onHold, scales = true)) {
            val faded = Modifier.alpha(if (dimmed) DIMMED_PHOTO else 1f)
            val tinted = faded.fillMaxWidth().aspectRatio(STANDING_PHOTO).pressTint(interaction, AromaTheme.shapes.thumbnail)
            DishThumbnail(photo, entry.name, tinted)
            Text(entry.name, AromaTheme.type.cardTitleSmall, Modifier.padding(start = Space.s4, top = Space.s8))
            Text(metaOf(entry).joinToString(SEPARATOR), AromaTheme.type.meta, Modifier.padding(start = Space.s4, top = 1.dp))
        }
    } else {
        RecipeRow(
            title = entry.name,
            onClick = taps.onClick,
            meta = metaOf(entry),
            onLongClick = taps.onHold,
            dimmed = dimmed,
            titleLines = Int.MAX_VALUE,
            metaLines = Int.MAX_VALUE,
            modifier = modifier.then(taps.place),
        ) { DishThumbnail(photo, entry.name, it) }
    }
}

/** A dish for today: its photo as wide as the page, with the words on it. The first one also [adds] another. */
@Composable
internal fun TodayDish(
    entry: MealPlanEntry,
    today: LocalDate,
    actions: MealPlanActions,
    height: Dp,
    modifier: Modifier = Modifier,
    adds: Boolean = false,
) {
    val taps = rememberDishTaps(entry, today, actions)
    val interaction = remember { MutableInteractionSource() }
    Box(modifier) {
        PictureHead(
            pictured = true,
            height = height,
            top = CardPadding,
            bottom = CardPadding,
            modifier =
                taps.place
                    .clickableWithMenu(interaction, taps.onClick, taps.onHold, scales = true)
                    .pressTint(interaction, AromaTheme.shapes.large),
            card = true,
            picture = { HeadPicture(entry.recipe?.photo, entry.name, pictured = true, Modifier.matchParentSize()) },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding)) {
                val words = listOf(stringResource(R.string.home_today)) + metaOf(entry)
                Text(words.joinToString(SEPARATOR), AromaTheme.type.eyebrow)
                Text(entry.name, AromaTheme.type.feature, Modifier.padding(top = 2.dp), color = AromaTheme.colors.ink)
            }
        }
        if (adds) {
            val corner = Modifier.align(Alignment.TopEnd).padding(Space.s12)
            IconButton(R.drawable.ic_add, addLabel(today), { actions.onAdd(today) }, corner, IconButtonPlace.Photo)
        }
    }
}

@Composable
internal fun entryActions(entry: MealPlanEntry, today: LocalDate, actions: MealPlanActions): List<ItemAction> {
    val shop = ItemAction(R.drawable.ic_basket_add, stringResource(R.string.recipe_add_to_list)) { actions.onShopEntry(entry) }
    val move = ItemAction(R.drawable.ic_plan, stringResource(R.string.plan_move)) { actions.onStartMove(entry) }
    val anotherDish = stringResource(R.string.plan_another, weekday(entry.date, currentLocale()))
    val another = ItemAction(R.drawable.ic_add, anotherDish) { actions.onAdd(entry.date) }
    val remove = ItemAction(R.drawable.ic_remove, stringResource(R.string.plan_remove)) { actions.onRemoveEntry(entry) }
    return listOfNotNull(shop.takeIf { entry.recipe != null }, move, another.takeIf { entry.date >= today }, remove)
}

@Composable
@ReadOnlyComposable
internal fun addLabel(date: LocalDate): String = stringResource(R.string.plan_add_for, weekday(date, currentLocale()))
