package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.model.ShoppingItem
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

internal enum class ItemSize(val check: Dp, val minHeight: Dp, val inset: Dp) {
    Regular(CheckSize, RowHeight.oneLine, Space.s12),
    Large(32.dp, 64.dp, Space.s16),
    ;

    val textEdge: Dp get() = BoxPadding + check + Space.s12
}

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
    val amount by animateColorAsState(if (checked) colors.inkTertiary else colors.accent, Motion.state(), label = "itemAmount")
    val ink by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "itemInk")
    val text = remember(line, amount) { line.styled(amountColor = amount) }
    val strike by animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "itemStrike")
    val haptics = LocalHapticFeedback.current
    val stateLabel = stringResource(if (checked) R.string.shopping_checked else R.string.shopping_unchecked)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Checkbox) {
                    haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                    onToggle()
                }.then(modifier)
                .semantics(mergeDescendants = true) {
                    toggleableState = ToggleableState(checked)
                    stateDescription = stateLabel
                    if (talkBack.isNotEmpty()) customActions = talkBack
                }.heightIn(min = size.minHeight)
                .padding(horizontal = BoxPadding, vertical = size.inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckCircle(checked, size = size.check)
        Spacer(Modifier.width(Space.s12))
        Column(Modifier.weight(1f)) {
            val style = if (size == ItemSize.Large) AromaTheme.type.cookStep else AromaTheme.type.body
            StruckText(text = text, style = style, color = ink, progress = { strike })
            if (item.recipeNames.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.shopping_for_recipe, item.recipeNames.joinToString(", ")),
                    style = AromaTheme.type.bodySmall,
                    color = if (checked) colors.inkTertiary else colors.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun StruckText(text: AnnotatedString, style: TextStyle, color: Color, progress: () -> Float) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        style = style,
        color = color,
        onTextLayout = { layout = it },
        modifier =
            Modifier.drawWithContent {
                drawContent()
                layout?.let { drawStrike(it, progress(), color) }
            },
    )
}

private fun DrawScope.drawStrike(layout: TextLayoutResult, progress: Float, color: Color) {
    if (progress <= 0f) return
    val style = layout.layoutInput.style
    val em = style.fontSize.toPx()
    val lines = 0 until layout.lineCount
    var remaining = progress * lines.sumOf { (layout.getLineRight(it) - layout.getLineLeft(it)).toDouble() }.toFloat()
    for (line in lines) {
        if (remaining <= 0f) return
        val left = layout.getLineLeft(line)
        val right = layout.getLineRight(line)
        val length = minOf(remaining, right - left)
        val y = layout.getLineBaseline(line) - em * STRIKE_CENTER
        val rtl = layout.getParagraphDirection(layout.getLineStart(line)) == ResolvedTextDirection.Rtl
        val start = if (rtl) right else left
        val end = if (rtl) right - length else left + length
        drawLine(color, Offset(start, y), Offset(end, y), strokeWidth = em * STRIKE_THICKNESS)
        remaining -= length
    }
}

private const val STRIKE_CENTER = 0.28f
private const val STRIKE_THICKNESS = 0.04f
