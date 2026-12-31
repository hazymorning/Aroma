package app.aroma.ui.components

import android.view.KeyEvent
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalGround
import app.aroma.ui.theme.LocalSystemBars
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a choice changes happens once the sheet has slid away, so that the cook sees it. */
typealias HideThen = (then: () -> Unit) -> Unit

/**
 * What a sheet about a dish asks stands as an [eyebrow] above its name, which is the [title]. Such a sheet can fill the
 * window, so it has a [cross] to close it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AromaBottomSheet(
    onDismiss: () -> Unit,
    title: String,
    titleStyle: TextStyle = AromaTheme.type.feature,
    eyebrow: String? = null,
    cross: Boolean = eyebrow != null,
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
        containerColor = colors.sheet,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim.copy(alpha = colors.scrimAlpha),
        properties =
            ModalBottomSheetProperties(
                isAppearanceLightStatusBars = !(LocalSystemBars.current?.pageStatus ?: colors.isDark),
                isAppearanceLightNavigationBars = !colors.isDark,
                shouldDismissOnBackPress = false,
            ),
        dragHandle = {
            val handle = stringResource(R.string.sheet_handle)
            Box(
                Modifier
                    .padding(top = Space.s12, bottom = Space.s8)
                    .size(width = HandleWidth, height = HandleHeight)
                    .background(colors.raised, AromaTheme.shapes.round)
                    .semantics { contentDescription = handle },
            )
        },
    ) {
        SheetBackHandler(sheetState, back, onBack = { hideThen(onDismiss) })
        ClosesWithEsc { hideThen(onDismiss) }
        CompositionLocalProvider(LocalGround provides colors.sheet) {
            Row(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12, bottom = Space.s12)) {
                val actionBeside = fitsBesideTitle()
                Column(Modifier.weight(1f).alignByBaseline()) {
                    if (eyebrow != null) SheetEyebrow(eyebrow)
                    val style = if (LocalWindowLayout.current.shortHeight) AromaTheme.type.cardTitle else titleStyle
                    AnimatedContent(title, transitionSpec = { fadeThrough() }, label = "sheetTitle") { SheetTitle(it, style) }
                    if (titleAction != null && !actionBeside) titleAction(hideThen)
                    if (meta != null) Box(Modifier.padding(top = Space.s4)) { meta() }
                }
                if (titleAction != null && actionBeside) {
                    Box(Modifier.alignByBaseline().padding(start = Space.s16).onTitleBaseline()) { titleAction(hideThen) }
                }
                if (cross) SheetCross(onClose = { hideThen(onDismiss) })
            }
            content(hideThen)
        }
    }
}

/** Beside an action a long word gets smaller letters before it is split. */
@Composable
private fun SheetTitle(text: String, style: TextStyle) {
    val smaller = AromaTheme.type.let { listOf(it.section, it.cardTitle) }.filter { it.fontSize < style.fontSize }
    BoxWithConstraints {
        BalancedText(text, wholeWordStyle(text, maxWidth, listOf(style) + smaller), Modifier.semantics { heading() })
    }
}

@Composable
private fun SheetEyebrow(text: String) =
    AnimatedContent(text, Modifier.padding(bottom = EyebrowGap), transitionSpec = { fadeThrough() }, label = "sheetEyebrow") {
        Text(it, AromaTheme.type.eyebrow, color = AromaTheme.colors.inkSecondary)
    }

@Composable
private fun SheetCross(onClose: () -> Unit) =
    IconButton(
        R.drawable.ic_close,
        stringResource(R.string.action_close),
        onClose,
        Modifier.padding(start = Space.s8).offset(x = CrossReach, y = -CrossReach),
        place = IconButtonPlace.Surface,
        tint = AromaTheme.colors.inkSecondary,
    )

private val CrossReach = (TouchTarget - IconButtonPlace.Surface.circle) / 2
private val EyebrowGap = 2.dp
private val HandleWidth = 36.dp
private val HandleHeight = 5.dp

/** The room between the title of a sheet and what comes first, unless that is a row with room of its own. */
internal val SheetTop = Space.s12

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

/** A sheet is a window of its own, and that window does nothing with Esc. What is being typed in may use the key first. */
@Composable
private fun ClosesWithEsc(onClose: () -> Unit) {
    val view = LocalView.current
    val close by rememberUpdatedState(onClose)
    DisposableEffect(view) {
        val keys =
            ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
                val esc = event.keyCode == KeyEvent.KEYCODE_ESCAPE
                if (esc && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) close()
                esc
            }
        ViewCompat.addOnUnhandledKeyEventListener(view, keys)
        onDispose { ViewCompat.removeOnUnhandledKeyEventListener(view, keys) }
    }
}

/** Stays in place while the rest of the sheet scrolls. As long as there is [more] below its upper edge, a line marks that edge. */
@Composable
internal fun SheetFooter(top: Dp = Space.s16, more: () -> Boolean = { false }, content: @Composable ColumnScope.() -> Unit) {
    val shown by animateFloatAsState(if (more()) 1f else 0f, Motion.edge(), label = "sheetFooter")
    val line = AromaTheme.colors.line
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(line, size = Size(size.width, HairLine.toPx()), alpha = shown) }
            .padding(start = PageMargin, top = top, end = PageMargin, bottom = PageMargin),
        content = content,
    )
}

/** As long as it can't be used, [missing] says what comes first. */
@Composable
internal fun SheetButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    missing: String? = null,
) {
    if (missing != null) {
        AnimatedVisibility(
            visible = !enabled,
            enter = expandVertically(Motion.state()) + fadeIn(Motion.state()),
            exit = shrinkVertically(Motion.state()) + fadeOut(Motion.edge()),
        ) {
            Text(
                missing,
                style = AromaTheme.type.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = Space.s12),
            )
        }
    }
    PrimaryButton(text, onClick, Modifier.fillMaxWidth(), enabled, loading)
}

/** The part of a sheet that scrolls below its title. */
@Composable
internal fun Modifier.scrollsInSheet(state: ScrollState = rememberScrollState()): Modifier =
    goneBelowHead { state.value.toFloat() }.verticalScroll(state)

/** Where the window is low, the [button] makes room for what is being typed until the keyboard is closed. */
@Composable
internal fun ColumnScope.SheetGroups(button: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.weight(1f, fill = false).scrollsInSheet(scroll)) {
        Column(
            Modifier.padding(top = SheetTop, bottom = if (button == null) PageMargin else PageMargin - FooterTop),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
            content = content,
        )
    }
    if (button != null && !keyboardCrowds()) {
        SheetFooter(top = FooterTop, more = scroll::canScrollForward, content = button)
    }
}

private val FooterTop = Space.s16

/** Whether the open keyboard leaves a sheet little more room than for what is being typed. */
@Composable
internal fun keyboardCrowds(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val window = LocalWindowInfo.current
    val crowds by remember(keyboard, density, window) {
        derivedStateOf {
            val covered = with(density) { keyboard.getBottom(this).toDp() }
            covered > 0.dp && window.containerDpSize.height - covered < RoomBesideKeyboard
        }
    }
    return crowds
}

private val RoomBesideKeyboard = 300.dp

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
            Column(Modifier.weight(1f).alignByBaseline().semantics(mergeDescendants = true) {}) {
                GroupHead(title)
                if (description != null) Text(description, style = type.bodySmall, modifier = Modifier.padding(top = SubtitleGap))
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(Space.s16))
                Box(Modifier.alignByBaseline().onTitleBaseline()) { TextAction(actionLabel, onAction) }
            }
        }
        content()
    }
}

private val GroupGap = 28.dp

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
) = ActionRow(icon, label, onClick, destructive, RowHeight.oneLine, margin = LocalRowInset.current, gap = Space.s16, maxLines = 2, modifier)

/** What takes the whole thing away, by itself at the end of its sheet. */
@Composable
internal fun SheetEnd(
    @DrawableRes icon: Int,
    label: String,
    destructive: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Separator()
        SheetAction(icon, label, onClick, destructive)
    }
}

/** One of several. Only the chosen one has a tick. */
@Composable
internal fun SelectRow(label: String, selected: Boolean, onSelect: () -> Unit, description: String? = null) {
    val check by animateFloatAsState(if (selected) 1f else 0f, Motion.edge(), label = "check")
    ChoiceLine(label, description, Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect), chosen = selected) {
        DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.ink, Modifier.graphicsLayer { alpha = check })
    }
}

/** Any number of them. Each has its circle to tick. */
@Composable
internal fun CheckRow(label: String, checked: Boolean, onToggle: (() -> Unit)?, description: String?) {
    ChoiceLine(label, description, if (onToggle != null) Modifier.checks(checked, onToggle = onToggle) else Modifier) {
        if (onToggle != null || checked) CheckCircle(checked)
    }
}

@Composable
private fun ChoiceLine(
    label: String,
    description: String?,
    modifier: Modifier = Modifier,
    chosen: Boolean = false,
    mark: @Composable () -> Unit,
) {
    val body = AromaTheme.type.body
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .padding(horizontal = LocalRowInset.current, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, if (chosen) body.copy(fontWeight = FontWeight.SemiBold) else body, maxLines = 2)
            if (description != null) Text(description, style = AromaTheme.type.bodySmall)
        }
        Spacer(Modifier.width(Space.s16))
        mark()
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
    newLabel: String? = null,
    onNew: () -> Unit = {},
) {
    AromaBottomSheet(onDismiss = onDismiss, title = title) { hideThen ->
        Column(Modifier.weight(1f, fill = false).scrollsInSheet().padding(bottom = Space.s16)) {
            Column(Modifier.selectableGroup()) {
                options.forEachIndexed { index, option ->
                    if (index > 0) Separator()
                    SelectRow(optionLabel(option), selected = option == selected, onSelect = {
                        onSelect(option)
                        hideThen(onDismiss)
                    })
                }
            }
            if (newLabel != null) {
                Separator()
                AddRow(newLabel, onClick = { hideThen(onNew) })
            }
        }
    }
}
