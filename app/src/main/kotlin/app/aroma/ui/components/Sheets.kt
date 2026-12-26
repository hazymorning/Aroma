package app.aroma.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a choice changes happens once the sheet has slid away, so that the cook sees it. */
typealias HideThen = (then: () -> Unit) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AromaBottomSheet(
    onDismiss: () -> Unit,
    title: String,
    titleStyle: TextStyle = AromaTheme.type.feature,
    meta: (@Composable () -> Unit)? = null,
    titleAction: (@Composable (hideThen: HideThen) -> Unit)? = null,
    content: @Composable ColumnScope.(hideThen: HideThen) -> Unit,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val hideThen: HideThen =
        remember(sheetState, scope) {
            { then ->
                if (sheetState.targetValue != SheetValue.Hidden) scope.launch { sheetState.hide() }.invokeOnCompletion { then() }
            }
        }
    val colors = AromaTheme.colors
    val back = remember { Animatable(0f) }
    val follow = if (reducedMotion()) 0.dp else Motion.SheetBack
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.graphicsLayer { translationY = back.value * follow.toPx() }.sheetShadow(sheetState),
        sheetState = sheetState,
        shape = AromaTheme.shapes.sheet,
        containerColor = colors.bar,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim.copy(alpha = colors.scrimAlpha),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
        dragHandle = {
            val handle = stringResource(R.string.sheet_handle)
            Box(
                Modifier
                    .padding(vertical = Space.s12)
                    .size(width = HandleWidth, height = Space.s4)
                    .background(colors.surfacePressed, AromaTheme.shapes.round)
                    .semantics { contentDescription = handle },
            )
        },
    ) {
        SheetBackHandler(sheetState, back, onBack = { hideThen(onDismiss) })
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) {
            Row(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s4, bottom = SheetHeadGap)) {
                Column(Modifier.weight(1f)) {
                    AnimatedContent(targetState = title, transitionSpec = { fadeThrough() }, label = "sheetTitle") { text ->
                        Text(
                            text = text,
                            style = titleStyle,
                            maxLines = 2,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    if (meta != null) Box(Modifier.padding(top = Space.s4)) { meta() }
                }
                if (titleAction != null) Box(Modifier.padding(start = Space.s16).onFirstLine(titleStyle)) { titleAction(hideThen) }
            }
            content(hideThen)
        }
    }
}

private val HandleWidth = 32.dp

private val SheetHeadGap = Space.s16

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modifier.sheetShadow(state: SheetState): Modifier {
    val floor = remember { SheetFloor() }
    val fade = with(LocalDensity.current) { SheetShadowFade.toPx() }
    return layout { measurable, constraints ->
        floor.y = constraints.maxHeight.toFloat()
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }.layeredShadow(
        AromaTheme.shadows.sheet,
        AromaTheme.shapes.sheet,
        top = { state.topOrNull() ?: floor.y },
        alpha = { ((floor.y - (state.topOrNull() ?: floor.y)) / fade).coerceIn(0f, 1f) },
    )
}

private class SheetFloor {
    var y = 0f
}

@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.topOrNull(): Float? = runCatching { requireOffset() }.getOrNull()

private val SheetShadowFade = Space.s48

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetBackHandler(state: SheetState, back: Animatable<Float, AnimationVector1D>, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled = state.targetValue != SheetValue.Hidden) { gesture ->
        try {
            gesture.collect { event -> back.snapTo(event.progress) }
            close()
        } catch (cancelled: CancellationException) {
            scope.launch { back.animateTo(0f, Motion.state()) }
            throw cancelled
        }
    }
}

@Composable
internal fun SheetFooter(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(PageMargin)) { content() }
}

@Composable
internal fun SheetButton(text: String, onClick: () -> Unit, enabled: Boolean = true, loading: Boolean = false) =
    PrimaryButton(text, onClick, Modifier.fillMaxWidth(), enabled, loading)

@Composable
internal fun ColumnScope.SheetGroups(button: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(top = HeaderGap - SheetHeadGap, bottom = if (button == null) PageMargin else 0.dp),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        content = content,
    )
    if (button != null) SheetFooter(content = button)
}

@Composable
internal fun SheetGroup(
    title: String,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val type = AromaTheme.type
    Column {
        Row(Modifier.padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                GroupHead(title)
                if (description != null) Text(description, style = type.bodySmall, modifier = Modifier.padding(top = SubtitleGap))
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(Space.s16))
                Box(Modifier.onFirstLine(type.label)) { TextAction(actionLabel, onAction) }
            }
        }
        content()
    }
}

private val GroupGap = Space.s24

@Composable
internal fun ResetAction(visible: Boolean, onReset: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        TextAction(stringResource(R.string.action_reset), onReset)
    }
}

@Composable
fun SheetAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    destructive: Boolean,
    modifier: Modifier = Modifier,
) = ActionRow(icon, label, onClick, destructive, RowHeight.oneLine, margin = PageMargin, gap = Space.s16, maxLines = 2, modifier)

@Composable
internal fun SelectRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    ChoiceRow(label, selected, description = null, Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect))
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onToggle: (() -> Unit)?, description: String?) {
    ChoiceRow(label, checked, description, if (onToggle != null) Modifier.checks(checked, onToggle = onToggle) else Modifier)
}

@Composable
private fun ChoiceRow(label: String, chosen: Boolean, description: String?, modifier: Modifier = Modifier) {
    val check by animateFloatAsState(if (chosen) 1f else 0f, Motion.edge(), label = "check")
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .padding(horizontal = PageMargin, vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, style = AromaTheme.type.body, maxLines = 2)
            if (description != null) Text(description, style = AromaTheme.type.bodySmall)
        }
        Spacer(Modifier.width(Space.s16))
        DecorativeIcon(
            R.drawable.ic_check,
            AromaTheme.colors.accent,
            Modifier.graphicsLayer { alpha = check },
        )
    }
}

@Composable
internal fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: T?,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AromaBottomSheet(onDismiss = onDismiss, title = title) { hideThen ->
        Column(Modifier.selectableGroup().padding(bottom = Space.s16)) {
            options.forEach { option ->
                SelectRow(optionLabel(option), selected = option == selected, onSelect = {
                    onSelect(option)
                    hideThen(onDismiss)
                })
            }
        }
    }
}
