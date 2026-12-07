package app.aroma.feature.shopping

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.ui.components.BoxPart
import app.aroma.ui.components.CheckCircle
import app.aroma.ui.components.CheckSize
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.ListReorder
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SwipeToRemove
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBoxPart
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.liftedShape
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.styledMeasure
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow
import java.util.Locale
import kotlin.math.abs

/** One aisle's open items; a null [aisle] holds the items without one. */
data class ShoppingSection(val aisle: Aisle?, val items: List<ShoppingItem>)

data class ShoppingGroups(val sections: List<ShoppingSection>, val checked: List<ShoppingItem>)

fun ShoppingList.grouped(): ShoppingGroups {
    val checked = items.filter { it.checked }.sortedBy { it.position }
    return ShoppingGroups(aisles(items.filterNot { it.checked }), checked)
}

/** Keeps the [session] items even once checked, plus open items added since. */
fun ShoppingList.shoppingAisles(session: Set<String>): List<ShoppingSection> = aisles(items.filter { it.id in session || !it.checked })

/** Groups [shown] in the list's aisle order, with items in no aisle last. */
private fun ShoppingList.aisles(shown: List<ShoppingItem>): List<ShoppingSection> {
    val order = aisles.withIndex().associate { (index, aisle) -> aisle.id to index }
    return shown
        .groupBy { it.aisle?.id }
        .map { (_, groupItems) -> ShoppingSection(groupItems.first().aisle, groupItems.sortedBy { it.position }) }
        .sortedWith(
            compareBy<ShoppingSection> { it.aisle == null }
                .thenBy { section -> section.aisle?.let { order[it.id] } ?: Int.MAX_VALUE }
                .thenBy { it.aisle?.name?.lowercase() },
        )
}

// Instrument Sans's strikeout metrics in ems: top 0.3 above the baseline, 0.04 thick.
private const val STRIKE_CENTER = 0.28f
private const val STRIKE_THICKNESS = 0.04f

/**
 * Holding an open item drags it within its aisle through [reorder]; let go unmoved, it opens [onEdit].
 * [onDrop] runs after every release.
 */
internal fun LazyListScope.shoppingSections(
    groups: ShoppingGroups,
    state: ShoppingUiState,
    actions: ShoppingActions,
    showDone: Boolean,
    onShowDone: (Boolean) -> Unit,
    onEdit: (ShoppingItem) -> Unit,
    reorder: ListReorder? = null,
    onDrop: () -> Unit = {},
) {
    if (groups.sections.isEmpty()) {
        item(key = "empty") {
            if (groups.checked.isEmpty()) {
                EmptyList(state.plannedRecipes, actions.onAddFromPlan, Modifier.animateRow(this).paperGround())
            } else {
                EmptyState(text = stringResource(R.string.shopping_done_title), modifier = Modifier.animateRow(this).paperGround())
            }
        }
    }
    groups.sections.forEachIndexed { index, section ->
        item(key = "label-${section.aisle?.id ?: "none"}", contentType = "label") {
            GroupHead(
                text = section.aisle?.name ?: stringResource(R.string.shopping_other),
                modifier =
                    Modifier
                        .animateRow(this)
                        .paperGround()
                        .padding(start = PageMargin, end = PageMargin, top = if (index == 0) 0.dp else Space.s24, bottom = Space.s12),
            )
        }
        itemRows(section.items, state, actions, onEdit, reorder, onDrop)
    }
    if (groups.checked.isNotEmpty()) {
        item(key = "done", contentType = "done") {
            DoneHead(
                count = groups.checked.size,
                open = showDone,
                onToggle = { onShowDone(!showDone) },
                onClear = actions.onClearChecked,
                modifier = Modifier.animateRow(this).paperGround(),
            )
        }
        if (showDone) itemRows(groups.checked, state, actions, onEdit, reorder = null, onDrop = onDrop)
    }
}

/**
 * Under an empty list's open field: the way to the ingredients of the [planned] recipes of the coming days while
 * there are any, else a word on how the list fills.
 */
@Composable
internal fun EmptyList(planned: Int, onAddFromPlan: () -> Unit, modifier: Modifier = Modifier) {
    if (planned > 0) {
        EmptyState(
            text = stringResource(R.string.shopping_planned),
            actionLabel = stringResource(R.string.shopping_add_from_plan),
            onAction = onAddFromPlan,
            modifier = modifier,
        )
    } else {
        EmptyState(text = stringResource(R.string.shopping_empty_hint), modifier = modifier)
    }
}

/** Includes the checked state, so a toggled row fades between groups instead of sliding. */
internal fun rowKey(item: ShoppingItem): String = (if (item.checked) "done-" else "open-") + item.id

/** Opaque background across the page's column, so heads cover the rows that animate out beneath them. */
@Composable
private fun Modifier.paperGround(): Modifier = pageColumn().background(AromaTheme.colors.background)

/** A lifted row floats with a shadow and rounding corners, and the separators beside its gap hide. */
private fun LazyListScope.itemRows(
    items: List<ShoppingItem>,
    state: ShoppingUiState,
    actions: ShoppingActions,
    onEdit: (ShoppingItem) -> Unit,
    reorder: ListReorder?,
    onDrop: () -> Unit,
) {
    itemsIndexed(items, key = { _, item -> rowKey(item) }, contentType = { _, _ -> "item" }) { index, item ->
        val key = rowKey(item)
        val edit = stringResource(R.string.shopping_edit_item)
        val delete = stringResource(R.string.action_delete)
        val moves = if (reorder != null) rememberMoves(items, index, actions.onReorder) else emptyList()
        val lifted = reorder?.isLifted(key) == true
        val lift by animateFloatAsState(if (reorder?.held == key) 1f else 0f, Motion.state(), label = "rowLift")
        val part = BoxPart.of(index, items.size)
        val besideHeld = reorder?.held?.let { held -> held == key || (index > 0 && held == rowKey(items[index - 1])) } == true
        TonalBoxPart(
            part = part,
            clip = !lifted,
            modifier =
                Modifier
                    .animateRow(this, glides = !lifted)
                    .zIndex(if (lifted) 1f else 0f)
                    .pageColumn()
                    .padding(horizontal = PageMargin),
        ) {
            if (index > 0) {
                Separator(start = ItemSize.Regular.textEdge, modifier = Modifier.graphicsLayer { alpha = if (besideHeld) 0f else 1f })
            }
            val shape = part.liftedShape(lift)
            Box(
                Modifier
                    .graphicsLayer { translationY = reorder?.shift(key) ?: 0f }
                    .then(if (lifted) Modifier.layeredShadow(AromaTheme.shadows.menu, shape) { lift }.clip(shape) else Modifier),
            ) {
                SwipeToRemove(onRemove = { actions.onDelete(item) }) {
                    ItemRow(
                        item = item,
                        checked = state.isChecked(item),
                        onToggle = { actions.onToggle(item) },
                        talkBack =
                            listOf(CustomAccessibilityAction(edit) { onEdit(item).let { true } }) +
                                moves +
                                CustomAccessibilityAction(delete) { actions.onDelete(item).let { true } },
                        modifier =
                            Modifier
                                // Opaque, so the swipe background shows only where the row has moved away. Lifted rows
                                // turn a step lighter than the box, in both themes.
                                .background(lerp(AromaTheme.colors.surface, AromaTheme.colors.surfaceInBox, lift))
                                .holdToMove(key, reorder, onEdit = { onEdit(item) }, onDrop = onDrop),
                    )
                }
            }
        }
    }
}

/** Accessibility actions that move an item one place within its aisle, as a drag would. */
@Composable
private fun rememberMoves(items: List<ShoppingItem>, index: Int, onReorder: (List<String>) -> Unit): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.shopping_move_up)
    val down = stringResource(R.string.shopping_move_down)
    return remember(items, index, up, down, onReorder) {
        val ids = items.map { it.id }
        buildList {
            if (index > 0) add(CustomAccessibilityAction(up) { onReorder(ids.moved(index, index - 1)).let { true } })
            if (index < ids.lastIndex) add(CustomAccessibilityAction(down) { onReorder(ids.moved(index, index + 1)).let { true } })
        }
    }
}

internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

/** Long press drags through [reorder]; let go within touch slop, it calls [onEdit] instead. */
@Composable
private fun Modifier.holdToMove(key: Any, reorder: ListReorder?, onEdit: () -> Unit, onDrop: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    val edit by rememberUpdatedState(onEdit)
    val drop by rememberUpdatedState(onDrop)
    val mover by rememberUpdatedState(reorder)
    return pointerInput(key) {
        var moved = 0f
        detectDragGesturesAfterLongPress(
            onDragStart = {
                moved = 0f
                mover?.lift(key)
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onDrag = { change, amount ->
                change.consume()
                moved += abs(amount.x) + abs(amount.y)
                mover?.drag(amount.y)
            },
            onDragEnd = {
                mover?.drop()
                drop()
                if (moved < slop) edit()
            },
            onDragCancel = {
                mover?.drop()
                drop()
            },
        )
    }
}

/** "Done (3)" toggles the checked items; the clear action shows only while they are open. */
@Composable
private fun DoneHead(
    count: Int,
    open: Boolean,
    onToggle: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val turn by animateFloatAsState(if (open) HALF_TURN else 0f, Motion.state(), label = "doneChevron")
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = if (open) Space.s12 else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = TouchTarget)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RollingText(
                stringResource(R.string.shopping_done_group, count),
                style = AromaTheme.type.label,
                color = AromaTheme.colors.inkSecondary,
            )
            Spacer(Modifier.width(Space.s4))
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = AromaTheme.colors.inkSecondary,
                modifier =
                    Modifier
                        .size(Glyph.control)
                        .rotate(turn),
            )
        }
        AnimatedVisibility(visible = open, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            TextAction(stringResource(R.string.shopping_clear_checked), onClear)
        }
    }
}

private const val HALF_TURN = 180f

/** The list's rows, and shopping mode's larger ones in cook mode's type. */
internal enum class ItemSize(val check: Dp, val minHeight: Dp, val inset: Dp) {
    Regular(CheckSize, 56.dp, Space.s12),

    /** The check is large enough to find at a glance. */
    Large(32.dp, 64.dp, Space.s16),
    ;

    /** Where the text starts, and the separators with it. */
    val textEdge: Dp get() = BoxPadding + check + Space.s12
}

/**
 * An item with its check, struck through in place once checked. [modifier] carries the list's hold gesture, and
 * TalkBack offers [talkBack] as custom actions.
 */
@Composable
internal fun ItemRow(
    item: ShoppingItem,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: ItemSize = ItemSize.Regular,
    talkBack: List<CustomAccessibilityAction> = emptyList(),
) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val line = remember(item, locale) { itemLine(item, locale) }
    val amount by animateColorAsState(if (checked) colors.inkTertiary else colors.accent, Motion.state(), label = "itemAmount")
    val ink by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "itemInk")
    val text = remember(line, amount) { itemText(line, amount) }
    val strike = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { strike.animateTo(if (checked) 1f else 0f, Motion.state()) }
    val haptics = LocalHapticFeedback.current
    val stateLabel = stringResource(if (checked) R.string.shopping_checked else R.string.shopping_unchecked)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // The hold modifier comes later, so it sees the pointer first and a released hold is no tap.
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
            StruckText(text = text, style = style, color = ink, progress = { strike.value })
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

/** Draws its own strikethrough across all lines up to [progress], so the strike can animate. */
@Composable
internal fun StruckText(text: AnnotatedString, style: TextStyle, color: Color, progress: () -> Float) {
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
    val em =
        layout.layoutInput.style.fontSize
            .toPx()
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

internal fun itemLine(item: ShoppingItem, locale: Locale): IngredientLine =
    if (item.unit != null || item.food != null) {
        IngredientFormatter.parsed(item.quantity, item.unit, item.food, item.note, 1.0, locale)
    } else {
        IngredientFormatter.freeText(item.note, if (item.quantity > 1) item.quantity else 0.0, 1.0, locale)
    }

/** "300 ml milk", the amount in [amountColor] with tabular figures. */
internal fun itemText(line: IngredientLine, amountColor: Color): AnnotatedString =
    buildAnnotatedString {
        if (line.hasMeasure) {
            withStyle(SpanStyle(color = amountColor, fontFeatureSettings = "tnum")) { append(styledMeasure(line)) }
            append(' ')
        }
        append(line.text)
        line.note?.let { append(", $it") }
    }
