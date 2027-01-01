package app.aroma.feature.recipe

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.canBeBought
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.pick
import app.aroma.data.ai.AiSetup
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CheckedRow
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.NameAndAmount
import app.aroma.ui.components.RatingChoice
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SheetTop
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.aiDisclosure
import app.aroma.ui.components.checks
import app.aroma.ui.components.goneBelowHead
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.delay

/** The chosen stars show for a moment before the sheet closes. */
private const val RATED_PAUSE_MILLIS = 900L

/** What is [atHand] need not be bought and starts unticked. Without any list, [onAdd] gets null and a list is created. */
@Composable
internal fun ColumnScope.IngredientsToBuy(
    recipe: Recipe,
    scale: Double,
    atHand: Set<Int>,
    lists: ShoppingLists,
    onScaleChange: (Double) -> Unit,
    onAdd: (ShoppingListInfo?, Set<Int>) -> Unit,
) {
    val locale = currentLocale()
    val toBuy = remember(recipe.ingredients) { recipe.ingredients.indices.filter { recipe.ingredients[it].canBeBought } }
    var chosen by rememberSaveable(recipe.ingredients, atHand) { mutableStateOf(toBuy.toSet() - atHand) }
    var listId by rememberSaveable { mutableStateOf<String?>(null) }
    val list = lists.all.pick(listId, lists.lastUsed)
    val allChosen = chosen.size == toBuy.size
    val ingredients = rememberLazyListState()
    val choices = @Composable {
        Column(Modifier.padding(bottom = Space.s16)) {
            if (lists.all.size > 1) {
                ChoicePills(
                    options = lists.all.map { it.name },
                    selectedIndex = lists.all.indexOf(list),
                    onSelect = { listId = lists.all[it].id },
                    modifier = Modifier.padding(bottom = Space.s16),
                )
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = PageMargin),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(Space.s8),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ServingsStepper(recipe, scale, onScaleChange, Modifier.padding(end = Space.s16))
                TextAction(
                    text = stringResource(if (allChosen) R.string.deselect_all else R.string.select_all),
                    onClick = { chosen = if (allChosen) emptySet() else toBuy.toSet() },
                )
            }
        }
    }
    // In a low window they scroll with the ingredients, which would have no room below them. The rows have no keys, or the
    // list would stay with the first ingredient when the phone is turned, and the choices would be out of sight above it.
    val low = LocalWindowLayout.current.shortHeight
    Column(Modifier.weight(1f, fill = false).padding(top = SheetTop)) {
        if (!low) choices()
        LazyColumn(Modifier.weight(1f, fill = false).goneBelowHead(ingredients::scrolledBeneath), ingredients) {
            if (low) item { choices() }
            itemsIndexed(toBuy) { place, index ->
                if (place > 0) Separator(start = ItemSize.Regular.words)
                IngredientChoice(
                    line = IngredientFormatter.format(recipe.ingredients[index], scale, locale),
                    checked = index in chosen,
                    onToggle = { chosen = if (index in chosen) chosen - index else chosen + index },
                )
            }
        }
        SheetFooter(more = ingredients::canScrollForward) {
            SheetButton(
                pluralStringResource(R.plurals.add_ingredients, chosen.size, chosen.size),
                onClick = { onAdd(list, chosen) },
                enabled = chosen.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun IngredientChoice(line: IngredientLine, checked: Boolean, onToggle: () -> Unit) {
    val colors = AromaTheme.colors
    val color by animateColorAsState(if (checked) colors.ink else colors.inkSecondary, Motion.state(), label = "ingredientChoice")
    val amount by animateColorAsState(if (checked) colors.accent else colors.inkSecondary, Motion.state(), label = "ingredientAmount")
    CheckedRow(checked, ItemSize.Regular, Modifier.checks(checked, onToggle = onToggle)) {
        NameAndAmount(line, color, amount, Modifier.weight(1f))
    }
}

@Composable
internal fun RatingSheet(dish: String, rating: Double?, onRate: (Int) -> Unit, onDismiss: () -> Unit) {
    var given by remember { mutableStateOf<Int?>(null) }
    // The first stars must not move the sheet while it still shows them.
    val wasRated = remember { rating != null }
    val rate by rememberUpdatedState(onRate)
    val dismiss by rememberUpdatedState(onDismiss)
    AromaBottomSheet(onDismiss = onDismiss, title = dish, eyebrow = stringResource(R.string.recipe_rate)) { hideThen ->
        LaunchedEffect(given) {
            val stars = given ?: return@LaunchedEffect
            rate(stars)
            delay(RATED_PAUSE_MILLIS)
            hideThen(dismiss)
        }
        Column(
            Modifier.fillMaxWidth().padding(top = SheetTop, bottom = if (wasRated) Space.s12 else Space.s32),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RatingChoice(given?.toDouble() ?: rating, onRate = { given = it })
            if (wasRated) {
                val clear = {
                    hideThen {
                        onDismiss()
                        onRate(0)
                    }
                }
                TextAction(stringResource(R.string.rating_clear), clear, Modifier.padding(top = Space.s12))
            }
        }
    }
}

@Composable
internal fun ReworkSheet(
    dish: String,
    translate: Boolean,
    sendsTo: AiSetup?,
    onRework: (translate: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var translated by rememberSaveable { mutableStateOf(translate) }
    AromaBottomSheet(onDismiss = onDismiss, title = dish, eyebrow = stringResource(R.string.recipe_rework)) { hideThen ->
        SheetGroups(
            button = {
                SheetButton(stringResource(R.string.recipe_rework_start), onClick = {
                    hideThen {
                        onDismiss()
                        onRework(translated)
                    }
                })
            },
        ) {
            Column {
                Text(
                    text = stringResource(R.string.recipe_rework_hint),
                    style = AromaTheme.type.body,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = PageMargin),
                )
                if (sendsTo != null) SmallNote(aiDisclosure(sendsTo), Modifier.padding(top = Space.s12))
                SwitchRow(
                    title = stringResource(R.string.add_ai_translate),
                    checked = translated,
                    onCheckedChange = { translated = it },
                    modifier = Modifier.padding(top = Space.s12),
                )
            }
        }
    }
}
