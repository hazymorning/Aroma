package app.aroma.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.aroma.R
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * A bottom sheet on the bars' paper, 28 dp corners at its top, a fine handle and its soft shadow,
 * opening at its full height under its [title] and a [meta] line where it needs one. A recipe's
 * name as the title ([titleStyle]) is set as a recipe's name. Controls on it take the bars' tonal
 * fill. The content is already clear of the navigation bar and the keyboard. The back gesture draws
 * the sheet down after the finger, where Material would shrink it, and once let go it slides away.
 * Its shadow goes with it and fades as it leaves, so the page is clear the moment the sheet has gone.
 * A [titleAction], a text action that undoes what the sheet chose, stands at the end of the title.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AromaBottomSheet(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberFullSheetState(),
    titleStyle: TextStyle = AromaTheme.type.labelLarge,
    meta: (@Composable () -> Unit)? = null,
    titleAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AromaTheme.colors
    val back = remember { Animatable(0f) }
    // With the system's animations off, the sheet stays put under the gesture and only goes once it is let go.
    val follow = if (reducedMotion()) 0.dp else Motion.SheetBack
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier =
            modifier
                .graphicsLayer { translationY = back.value * follow.toPx() }
                .sheetShadow(sheetState),
        sheetState = sheetState,
        shape = AromaTheme.shapes.sheet,
        containerColor = colors.bar,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim.copy(alpha = colors.scrimAlpha),
        // Aroma answers the back gesture itself, below, so the sheet never scales.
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
        SheetBackHandler(sheetState, back, onDismissRequest)
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) {
            Row(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s4, bottom = Space.s16)) {
                Column(Modifier.weight(1f)) {
                    // A sheet that goes on to its next step, as planning does to the ingredients, changes its title in place.
                    AnimatedContent(
                        targetState = title,
                        transitionSpec = {
                            fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using
                                SizeTransform(clip = false) { _, _ -> Motion.state() }
                        },
                        label = "sheetTitle",
                    ) { text ->
                        Text(
                            text = text,
                            style = titleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    if (meta != null) Box(Modifier.padding(top = Space.s4)) { meta() }
                }
                if (titleAction != null) {
                    // The action's 48 dp target reaches above and below the title's line without making the head taller.
                    val line = with(LocalDensity.current) { titleStyle.lineHeight.toDp() }
                    Box(
                        Modifier
                            .padding(start = Space.s16)
                            .height(line)
                            .wrapContentHeight(unbounded = true),
                    ) { titleAction() }
                }
            }
            content()
        }
    }
}

private val HandleWidth = 32.dp

/**
 * The sheet's shadow, where the sheet is. Material lays a sheet out at the top of its window and
 * draws it further down, so a shadow set on the sheet itself would darken the top of the page
 * instead, at once as the sheet opened and until its window closed, well after the sheet had gone.
 * This one stands at the sheet's top edge as it moves, and fades over the sheet's last
 * [SheetShadowFade] on screen, so it comes and goes with the sheet and the dimming.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modifier.sheetShadow(state: SheetState): Modifier {
    // Where a hidden sheet's top stands: on the window's bottom edge, the foot of the room Material gives it.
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

/** The bottom edge of the room a sheet is laid out in, kept from layout for drawing. */
private class SheetFloor {
    var y = 0f
}

/** Where the sheet's top stands now, or null before it has been placed. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.topOrNull(): Float? = runCatching { requireOffset() }.getOrNull()

/** How much of a sheet still shows when its shadow has all but faded, as it leaves; about as far as the shadow reaches. */
private val SheetShadowFade = Space.s48

/** How much a sheet or a dialog dims the page under it: the dark needs more to stand apart. */
private val AromaColors.scrimAlpha: Float get() = if (isDark) 0.6f else 0.32f

/**
 * The back gesture on a sheet: [back] follows the finger from 0 to 1 while it moves, the sheet
 * slides away once it is let go, and settles back where it was if the gesture is called off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetBackHandler(sheetState: SheetState, back: Animatable<Float, AnimationVector1D>, onDismissRequest: () -> Unit) {
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    PredictiveBackHandler(enabled = sheetState.targetValue != SheetValue.Hidden) { gesture ->
        try {
            gesture.collect { event -> back.snapTo(event.progress) }
            scope.hideThen(sheetState) { dismiss() }
        } catch (cancelled: CancellationException) {
            scope.launch { back.animateTo(0f, Motion.state()) }
            throw cancelled
        }
    }
}

/** A sheet that opens at its full height, so its footer is never below the screen's edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

/** A sheet's actions, at its foot, one above the other. */
@Composable
fun SheetFooter(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(horizontal = PageMargin, vertical = Space.s16)) { content() }
}

/**
 * Lets the sheet slide away before [then] changes what is underneath, so the change happens in
 * plain sight. A second tap while the sheet is already leaving does nothing, so nothing runs twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
fun CoroutineScope.hideThen(sheet: SheetState, then: () -> Unit) {
    if (sheet.targetValue == SheetValue.Hidden) return
    launch { sheet.hide() }.invokeOnCompletion { then() }
}

/** A 56 dp action of a sheet: a 20 dp glyph in second ink on the edge and its label after it. */
@Composable
fun SheetAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val colors = AromaTheme.colors
    val color = if (destructive) colors.error else colors.ink
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = ChoiceHeight)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (destructive) color else colors.inkSecondary,
            modifier = Modifier.size(Glyph.control),
        )
        Spacer(Modifier.width(Space.s16))
        Text(label, style = AromaTheme.type.body, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** An option of a list to choose from, on a sheet: the chosen one carries a sage check at its end. */
@Composable
fun ChoiceRow(label: String, chosen: Boolean, modifier: Modifier = Modifier, description: String? = null) {
    val check by animateFloatAsState(if (chosen) 1f else 0f, Motion.edge(), label = "check")
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = ChoiceHeight)
                .padding(horizontal = PageMargin, vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, style = AromaTheme.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (description != null) Text(description, style = AromaTheme.type.bodySmall)
        }
        Spacer(Modifier.width(Space.s16))
        Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = null,
            tint = AromaTheme.colors.accent,
            modifier =
                Modifier
                    .size(Glyph.control)
                    .graphicsLayer { alpha = check },
        )
    }
}

private val ChoiceHeight = 56.dp

/** The values to choose one of, on a sheet; choosing one applies it and lets the sheet slide away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: T?,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    AromaBottomSheet(onDismissRequest = onDismiss, title = title, modifier = modifier, sheetState = sheetState) {
        Column(
            Modifier
                .selectableGroup()
                .padding(bottom = Space.s16),
        ) {
            options.forEach { option ->
                ChoiceRow(
                    label = optionLabel(option),
                    chosen = option == selected,
                    modifier =
                        Modifier.selectable(selected = option == selected, role = Role.RadioButton) {
                            onSelect(option)
                            scope.hideThen(sheetState, onDismiss)
                        },
                )
            }
        }
    }
}

/**
 * A menu on the bars' paper with the soft shadow of what floats. It stands under the button that
 * opens it, or over it where there is no room below, and fades in there, drifting the last few dp
 * away from the button; it never grows out of it. The popup is padded by the shadow's reach, and
 * moved back by as much, so the shadow is not cut off at the popup's edge.
 */
@Composable
fun AromaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = expanded
    if (!shown.currentState && !shown.targetState) return
    val colors = AromaTheme.colors
    val shape = AromaTheme.shapes.box
    val density = LocalDensity.current
    val below = remember { mutableStateOf(true) }
    val position =
        remember(density) {
            MenuPosition(with(density) { ShadowRoom.roundToPx() }, with(density) { MenuMargin.roundToPx() }) { below.value = it }
        }
    val drift = if (reducedMotion()) 0.dp else Motion.Drift
    Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        val transition = rememberTransition(shown, label = "menu")
        val alpha = transition.animateFloat({ Motion.edge() }, label = "menuAlpha") { if (it) 1f else 0f }
        Column(
            modifier
                // The layer that fades holds the room for the shadow too, so the shadow is not cut off while it fades.
                .graphicsLayer {
                    this.alpha = alpha.value
                    // From the button's side into place.
                    translationY = (1f - alpha.value) * drift.toPx() * if (below.value) -1f else 1f
                }.padding(ShadowRoom)
                .layeredShadow(AromaTheme.shadows.menu, shape)
                .clip(shape)
                .background(colors.bar)
                .widthIn(min = MenuWidth)
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Space.s8),
            content = content,
        )
    }
}

/**
 * Where a menu stands: under its button, its start on the button's start where it fits and else its
 * end on the button's end, and over the button where there is no room below. [room] is the space
 * around the menu kept for its shadow; [margin] keeps it off the window's edges. [onBelow] learns
 * whether it stands under the button.
 */
private class MenuPosition(private val room: Int, private val margin: Int, private val onBelow: (Boolean) -> Unit) :
    PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width - room * 2
        val height = popupContentSize.height - room * 2
        val ltr = layoutDirection == LayoutDirection.Ltr
        val fromStart = if (ltr) anchorBounds.left else anchorBounds.right - width
        val fromEnd = if (ltr) anchorBounds.right - width else anchorBounds.left
        val fits = fromStart >= margin && fromStart + width <= windowSize.width - margin
        val x = (if (fits) fromStart else fromEnd).coerceIn(margin, maxOf(margin, windowSize.width - margin - width))
        val below = anchorBounds.bottom + height <= windowSize.height - margin || anchorBounds.top - height < margin
        val y = if (below) anchorBounds.bottom else anchorBounds.top - height
        onBelow(below)
        return IntOffset(x - room, y - room)
    }
}

/** How far a menu's shadow reaches beyond it, how wide a menu is at least, and how far it keeps off the window's edges. */
private val ShadowRoom = 24.dp
private val MenuWidth = 200.dp
private val MenuMargin = Space.s8

/**
 * A row of a menu with an optional 20 dp glyph; [destructive] rows read in red. In a menu of
 * choices, the [selected] one carries a sage check at its end.
 */
@Composable
fun AromaMenuItem(
    text: String,
    @DrawableRes icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    selected: Boolean = false,
) {
    val colors = AromaTheme.colors
    val color = if (destructive) colors.error else colors.ink
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = MenuRowHeight)
                .clickable(role = Role.Button, onClick = onClick)
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
                .padding(horizontal = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = if (destructive) color else colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
            Spacer(Modifier.width(Space.s12))
        }
        Text(
            text,
            style = AromaTheme.type.body,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Spacer(Modifier.width(Space.s12))
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

private val MenuRowHeight = 48.dp

/**
 * A dialog on the bars' paper with text actions: confirm in sage, or in red where it destroys
 * something, and a way back out where there is a [dismissLabel]. It dims the page as a sheet does,
 * and fades in rising the last few dp (the theme's dialog window animation), without zooming.
 */
@Composable
fun AromaAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    text: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        properties = DialogProperties(scrimAlpha = colors.scrimAlpha),
        shape = AromaTheme.shapes.box,
        containerColor = colors.bar,
        titleContentColor = colors.ink,
        textContentColor = colors.inkSecondary,
        tonalElevation = 0.dp,
        title = { Text(title, style = AromaTheme.type.labelLarge) },
        text =
            content?.let { body -> { CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) { body() } } }
                ?: text?.let { { Text(it, style = AromaTheme.type.body, color = colors.inkSecondary) } },
        confirmButton = { DialogAction(confirmLabel, onConfirm, if (destructive) colors.error else colors.accent, confirmEnabled) },
        dismissButton = dismissLabel?.let { { DialogAction(it, onDismissRequest, colors.accent, enabled = true) } },
    )
}

/**
 * A dialog that asks for a name, [initial] at first, such as a list's or a cookbook's: what is typed is
 * kept with [confirmLabel], also from the keyboard, as soon as it says anything.
 */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_save),
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val confirm = { if (text.isNotBlank()) onConfirm(text.trim()) }
    AromaAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmLabel = confirmLabel,
        onConfirm = confirm,
        dismissLabel = stringResource(R.string.action_cancel),
        confirmEnabled = text.isNotBlank(),
        content = {
            LabeledTextField(
                value = text,
                onValueChange = { text = it },
                label = null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { confirm() }),
            )
        },
    )
}

@Composable
private fun DialogAction(text: String, onClick: () -> Unit, color: Color, enabled: Boolean) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(AromaTheme.shapes.round)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s12),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AromaTheme.type.label, color = if (enabled) color else color.copy(alpha = 0.38f))
    }
}

/**
 * Pull to refresh with an indicator on the bars' paper and a sage arc, the same on every page. The
 * indicator comes out from under the status bar, not over the clock, and the phone ticks lightly
 * as the pull passes the point where letting go refreshes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AromaPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    val haptics = LocalHapticFeedback.current
    val refreshing by rememberUpdatedState(isRefreshing)
    LaunchedEffect(state, haptics) {
        snapshotFlow { state.distanceFraction >= 1f }
            .drop(1)
            .collect { past -> if (past && !refreshing) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                containerColor = AromaTheme.colors.bar,
                color = AromaTheme.colors.accent,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
            )
        },
        content = content,
    )
}
