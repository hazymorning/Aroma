package app.aroma.feature.recipe

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.canBeBought
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.pick
import app.aroma.data.ai.AiSetup
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CheckCircle
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.RatingInput
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.aiDisclosure
import app.aroma.ui.components.checks
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.components.styled
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The chosen stars show for a moment before the sheet closes. */
private const val RATED_PAUSE_MILLIS = 600L

private val SheetStarSize = 28.dp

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
    Column(Modifier.weight(1f, fill = false)) {
        if (lists.all.size > 1) {
            ChoicePills(
                options = lists.all.map { it.name },
                selectedIndex = lists.all.indexOf(list),
                onSelect = { listId = lists.all[it].id },
                modifier = Modifier.padding(bottom = Space.s16),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PageMargin),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServingsStepper(recipe, scale, onScaleChange, Modifier.offset(x = -IconButtonReach))
            TextAction(
                text = stringResource(if (allChosen) R.string.deselect_all else R.string.select_all),
                onClick = { chosen = if (allChosen) emptySet() else toBuy.toSet() },
            )
        }
        LazyColumn(Modifier.weight(1f, fill = false).padding(top = Space.s8)) {
            items(toBuy, key = { it }) { index ->
                IngredientChoice(
                    line = IngredientFormatter.format(recipe.ingredients[index], scale, locale),
                    checked = index in chosen,
                    onToggle = { chosen = if (index in chosen) chosen - index else chosen + index },
                )
            }
        }
        SheetFooter {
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
    val text = remember(line, amount, colors) { line.styled(amount, noteColor = colors.inkSecondary) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .checks(checked, onToggle = onToggle)
                .padding(horizontal = PageMargin, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        CheckCircle(checked)
        Text(text, style = AromaTheme.type.body, color = color)
    }
}

/** A tap on the current rating takes it back. */
@Composable
internal fun RatingSheet(rating: Double?, onRate: (Int) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(rating) }
    val below = if (rating == null) Space.s24 else Space.s4
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.recipe_rate)) { hideThen ->
        RatingInput(
            rating = chosen,
            starSize = SheetStarSize,
            clearable = true,
            onRate = { stars ->
                chosen = stars.takeIf { it > 0 }?.toDouble()
                onRate(stars)
                scope.launch {
                    delay(RATED_PAUSE_MILLIS)
                    hideThen(onDismiss)
                }
            },
            modifier = Modifier.padding(start = PageMargin - ratingTouchInset(SheetStarSize), bottom = below),
        )
        if (rating != null) {
            SmallNote(stringResource(R.string.rating_remove_hint), Modifier.padding(bottom = Space.s24))
        }
    }
}

@Composable
internal fun ReworkSheet(translate: Boolean, sendsTo: AiSetup?, onRework: (translate: Boolean) -> Unit, onDismiss: () -> Unit) {
    var translated by rememberSaveable { mutableStateOf(translate) }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.recipe_rework)) { hideThen ->
        Text(
            text = stringResource(R.string.recipe_rework_hint),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(horizontal = PageMargin),
        )
        if (sendsTo != null) {
            SmallNote(aiDisclosure(sendsTo), Modifier.padding(top = Space.s12))
        }
        SwitchRow(
            title = stringResource(R.string.add_ai_translate),
            checked = translated,
            onCheckedChange = { translated = it },
            modifier = Modifier.padding(top = Space.s12),
            onSheet = true,
        )
        SheetFooter {
            SheetButton(stringResource(R.string.recipe_rework_start), onClick = {
                hideThen {
                    onDismiss()
                    onRework(translated)
                }
            })
        }
    }
}
