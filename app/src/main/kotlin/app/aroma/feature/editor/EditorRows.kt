package app.aroma.feature.editor

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.Markdown
import app.aroma.ui.components.Card
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.ReorderSheet
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.leftByKeys
import app.aroma.ui.components.leftByTab
import app.aroma.ui.components.named
import app.aroma.ui.components.rememberSyncedText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

private enum class EditedKind(
    @param:StringRes val title: Int,
    @param:StringRes val row: Int,
    @param:StringRes val hint: Int,
    @param:StringRes val add: Int,
    @param:StringRes val remove: Int,
    @param:StringRes val order: Int,
) {
    Ingredient(
        R.string.recipe_ingredients,
        R.string.editor_ingredient,
        R.string.editor_ingredient_hint,
        R.string.editor_add_ingredient,
        R.string.editor_remove_ingredient,
        R.string.editor_order_ingredients,
    ),
    Step(
        R.string.recipe_steps,
        R.string.editor_step,
        R.string.editor_step_hint,
        R.string.editor_add_step,
        R.string.editor_remove_step,
        R.string.editor_order_steps,
    ),
}

private typealias ChangeRows = ((List<EditorRow>) -> List<EditorRow>) -> Unit

@Composable
internal fun IngredientRows(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit, first: Boolean = false) =
    EditableRows(EditedKind.Ingredient, form.ingredients, first) { edit -> change { it.copy(ingredients = edit(it.ingredients)) } }

@Composable
internal fun StepRows(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit, first: Boolean = false) =
    EditableRows(EditedKind.Step, form.steps, first) { edit -> change { it.copy(steps = edit(it.steps)) } }

/** Next on the keyboard goes on to the ingredient below, and to a new one after the last. */
@Composable
private fun EditableRows(kind: EditedKind, rows: List<EditorRow>, first: Boolean, change: ChangeRows) {
    var focusOn by remember { mutableStateOf<String?>(null) }
    // The row written on last. Its cross has to stay when a mouse or the keyboard goes there and takes the focus from the field.
    var current by remember { mutableStateOf<String?>(null) }
    var ordering by rememberSaveable { mutableStateOf(false) }
    val add = { new: EditorRow ->
        change { it + new }
        focusOn = new.id
    }
    val filled = rows.filter { it.text.isNotBlank() }
    Column(Modifier.padding(top = if (first) 0.dp else SectionGap)) {
        SectionTitle(
            stringResource(kind.title),
            action = HeaderAction(R.drawable.ic_reorder, stringResource(kind.order)) { ordering = true }.takeIf { filled.size > 1 },
        )
        val steps = kind == EditedKind.Step
        Card(Modifier.fillMaxWidth().padding(horizontal = BarMargin), contentPadding = PaddingValues(vertical = Space.s4)) {
            RowsInMotion(rows.withIndex().toList(), key = { it.value.id }) { (index, row) ->
                val focus = remember { FocusRequester() }
                if (focusOn == row.id) {
                    LaunchedEffect(Unit) {
                        focus.requestFocus()
                        focusOn = null
                    }
                }
                Column {
                    if (index > 0) Separator(start = if (steps) CardPadding + NumberColumn else CardPadding)
                    EditableRow(
                        kind,
                        index + 1,
                        row,
                        onTextChange = { text -> change { it.with(row, text, kind) } },
                        onNext = { rows.getOrNull(index + 1)?.let { focusOn = it.id } ?: add(EditorRow("")) },
                        onRemove =
                            {
                                focusOn = (rows.getOrNull(index + 1) ?: rows.getOrNull(index - 1))?.id
                                change { now -> now.filterNot { it.id == row.id } }
                            }.takeIf { rows.size > 1 },
                        focus,
                        isCurrent = current == row.id,
                        onFocus = { current = row.id },
                    )
                }
            }
        }
        FlowRow(
            Modifier.padding(horizontal = BarMargin + CardPadding).padding(top = Space.s4),
            horizontalArrangement = Arrangement.spacedBy(Space.s24),
        ) {
            TextAction(stringResource(kind.add), { add(EditorRow("")) }, icon = R.drawable.ic_add)
            if (kind == EditedKind.Ingredient) {
                TextAction(stringResource(R.string.editor_add_heading), { add(EditorRow("", heading = true)) }, icon = R.drawable.ic_add)
            }
        }
    }
    if (ordering) OrderSheet(kind, filled, change, onDismiss = { ordering = false })
}

/** Several ingredients pasted at once get a row each. */
private fun List<EditorRow>.with(row: EditorRow, text: String, kind: EditedKind): List<EditorRow> {
    if (kind == EditedKind.Step) return map { if (it.id == row.id) it.copy(text = text) else it }
    val lines = text.lines()
    return flatMap { old ->
        if (old.id == row.id) listOf(old.corrected(lines.first())) + lines.drop(1).map(EditorRow::of) else listOf(old)
    }
}

@Composable
private fun EditableRow(
    kind: EditedKind,
    number: Int,
    row: EditorRow,
    onTextChange: (String) -> Unit,
    onNext: () -> Unit,
    onRemove: (() -> Unit)?,
    focus: FocusRequester,
    isCurrent: Boolean,
    onFocus: () -> Unit,
) {
    val type = AromaTheme.type
    val colors = AromaTheme.colors
    val isStep = kind == EditedKind.Step
    val field = rememberSyncedText(row.text, onTextChange, oneLine = !isStep)
    val style = (if (row.heading) type.group else type.body).copy(color = colors.ink)
    val name = if (row.heading) stringResource(R.string.editor_heading) else stringResource(kind.row, number)
    val removeLabel = if (row.heading) stringResource(R.string.editor_remove_heading) else stringResource(kind.remove, number)
    Row(
        Modifier.fillMaxWidth().semantics {
            if (onRemove != null) customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove().let { true } })
        },
    ) {
        if (isStep) StepNumber(number, Modifier.alignByBaseline())
        BasicTextField(
            state = field.field,
            modifier =
                Modifier
                    .weight(1f)
                    .alignByBaseline()
                    .padding(start = if (isStep) 0.dp else CardPadding)
                    .focusRequester(focus)
                    .onFocusChanged { if (it.isFocused) onFocus() }
                    .then(if (isStep) Modifier.leftByTab() else Modifier.leftByKeys(field, onNext))
                    .named(name),
            textStyle = style,
            outputTransformation = shownAs(isStep, row.heading),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (isStep) ImeAction.Default else ImeAction.Next,
                ),
            onKeyboardAction = field.onKeyboardAction(onNext.takeUnless { isStep }),
            cursorBrush = SolidColor(colors.ink),
            decorator = { input ->
                Box(Modifier.heightIn(min = RowHeight.oneLine).padding(vertical = Space.s16)) {
                    if (field.field.text.isEmpty()) {
                        val hint = stringResource(if (row.heading) R.string.editor_heading_hint else kind.hint)
                        Text(hint, style, color = colors.inkTertiary)
                    }
                    input()
                }
            },
        )
        RemoveRow(removeLabel, onRemove.takeIf { isCurrent })
    }
}

/** Written words look as they will in the recipe. What is stored stays as it was typed. */
@Composable
private fun shownAs(isStep: Boolean, isHeading: Boolean): OutputTransformation? {
    val amount = AromaTheme.type.amount
    val signs = AromaTheme.colors.inkSecondary
    return remember(isStep, isHeading, amount, signs) {
        when {
            isStep -> StepWords(signs)
            isHeading -> null
            else -> AmountWords(amount.toSpanStyle())
        }
    }
}

/** Bold words are bold between their asterisks. The words stay as they are, because copying takes them from here. */
private class StepWords(private val signs: Color) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        Markdown.emphasisIn(toString()).forEach { words ->
            val style = if (words.isBold) SpanStyle(fontWeight = FontWeight.SemiBold) else SpanStyle(fontStyle = FontStyle.Italic)
            addStyle(style, words.start, words.end)
            addStyle(SpanStyle(signs), words.start, words.start + words.signs)
            addStyle(SpanStyle(signs), words.end - words.signs, words.end)
        }
    }
}

/** What Aroma reads as the amount stands out as it does in the recipe. */
private class AmountWords(private val style: SpanStyle) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        IngredientFormatter.amountIn(toString())?.let { addStyle(style, it.first, it.last + 1) }
    }
}

/** Only the row written on last shows the cross, but every row keeps its room. */
@Composable
private fun RemoveRow(label: String, onRemove: (() -> Unit)?) {
    Box(
        Modifier
            .padding(end = Space.s4)
            .size(TouchTarget, RowHeight.oneLine),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(onRemove != null, transitionSpec = { fadeThrough() }, label = "removeRow") { shown ->
            if (shown) IconButton(R.drawable.ic_close, label, onClick = { onRemove?.invoke() }, tint = AromaTheme.colors.inkSecondary)
        }
    }
}

@Composable
private fun StepNumber(number: Int, modifier: Modifier = Modifier) {
    Text(
        text = number.toString(),
        style = AromaTheme.type.numeral,
        color = AromaTheme.colors.accent,
        modifier = modifier.padding(start = CardPadding).width(NumberColumn).clearAndSetSemantics {},
    )
}

/** With the gap behind it. Two figures have room, too. */
private val NumberColumn = 40.dp

@Composable
private fun OrderSheet(kind: EditedKind, rows: List<EditorRow>, change: ChangeRows, onDismiss: () -> Unit) {
    val type = AromaTheme.type
    ReorderSheet(
        title = stringResource(kind.order),
        hint = stringResource(R.string.editor_order_hint),
        items = rows,
        key = EditorRow::id,
        onOrder = { order -> change { now -> now.sortedBy { row -> order.indexOf(row.id).takeIf { it >= 0 } ?: Int.MAX_VALUE } } },
        onDismiss = onDismiss,
    ) { row, modifier, handle ->
        Row(
            modifier.fillMaxWidth().heightIn(min = RowHeight.oneLine).padding(start = Space.s20),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(row.text, if (row.heading) type.group else type.body, Modifier.weight(1f).padding(vertical = Space.s12), maxLines = 2)
            Spacer(Modifier.width(Space.s16))
            handle()
        }
    }
}
