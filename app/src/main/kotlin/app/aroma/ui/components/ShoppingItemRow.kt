package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.model.ShoppingItem
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

/** Large is for the shop, where the phone is held in one hand. */
internal enum class ItemSize(val check: Dp, val minHeight: Dp, val gap: Dp) {
    Regular(CheckSize, 58.dp, 15.dp),
    Large(36.dp, 76.dp, 18.dp),
    ;

    /** Where the words begin, and with them the line above a row. */
    val words: Dp get() = PageMargin + check + gap
}

/** A thing to tick off: its circle, and beside it what it is. */
@Composable
internal fun CheckedRow(checked: Boolean, size: ItemSize, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(modifier)
                .heightIn(min = size.minHeight)
                .padding(horizontal = PageMargin, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckCircle(checked, size = size.check)
        Spacer(Modifier.width(size.gap))
        content()
    }
}

/** Beside the amount stands the dish it is for, as a small photo. */
@Composable
internal fun ItemRow(
    item: ShoppingItem,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: ItemSize = ItemSize.Regular,
    talkBack: List<CustomAccessibilityAction> = emptyList(),
) {
    val colors = AromaTheme.colors
    val checked = item.checked
    val locale = currentLocale()
    val line = remember(item, locale) { IngredientFormatter.format(item, locale) }
    val amount by animateColorAsState(if (checked) colors.inkTertiary else colors.inkSecondary, Motion.state(), label = "itemAmount")
    val ink by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "itemInk")
    val strike by animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "itemStrike")
    val haptics = LocalHapticFeedback.current
    val stateLabel = stringResource(if (checked) R.string.shopping_checked else R.string.shopping_unchecked)
    val dish = item.recipeNames.firstOrNull()
    val forDishes = if (dish != null) stringResource(R.string.shopping_for_recipe, item.recipeNames.joinToString(", ")) else null
    CheckedRow(
        checked,
        size,
        Modifier
            .clickable(role = Role.Checkbox) {
                haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                onToggle()
            }.then(modifier)
            .semantics(mergeDescendants = true) {
                toggleableState = ToggleableState(checked)
                stateDescription = stateLabel
                if (forDishes != null) contentDescription = forDishes
                if (talkBack.isNotEmpty()) customActions = talkBack
            },
    ) {
        NameAndAmount(
            line = line,
            ink = ink,
            amountInk = amount,
            modifier = Modifier.weight(1f),
            style = if (size == ItemSize.Large) AromaTheme.type.bodyLarge else AromaTheme.type.item,
            done = checked,
            strike = { strike },
        ) {
            if (dish != null) {
                DishThumbnail(
                    item.photo,
                    dish,
                    Modifier.size(DishSize).graphicsLayer { alpha = 1f - strike * (1f - DIMMED_PHOTO) },
                    AromaTheme.shapes.mini,
                )
            }
        }
    }
}

private val DishSize = 28.dp

/** The name of an aisle over its items. */
@Composable
internal fun AisleHead(name: String, modifier: Modifier = Modifier) =
    Text(
        text = name,
        style = AromaTheme.type.label.copy(fontWeight = FontWeight.SemiBold),
        color = AromaTheme.colors.inkSecondary,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = Space.s4)
                .semantics { heading() },
    )
