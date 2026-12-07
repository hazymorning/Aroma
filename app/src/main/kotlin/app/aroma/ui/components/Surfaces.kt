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
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireLayoutCoordinates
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
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.aroma.R
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Sheet whose content is already clear of the navigation bar and keyboard.
 * The back gesture slides it down instead of shrinking it as Material does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AromaBottomSheet(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberFullSheetState(),
    titleStyle: TextStyle = AromaTheme.type.section,
    meta: (@Composable () -> Unit)? = null,
    titleAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AromaTheme.colors
    val back = remember { Animatable(0f) }
    // With animations off, the sheet ignores the gesture's progress and only hides on release.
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
        // SheetBackHandler handles back, so the sheet slides instead of scaling.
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
            Row(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s4, bottom = SheetHeadGap)) {
                Column(Modifier.weight(1f)) {
                    // Multi-step sheets, e.g. planning moving on to ingredients, change the title in place.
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
                    // The action's 48 dp target overhangs the title line without making the header taller.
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

/** Below the head, where a list of rows starts: their own padding sets their words apart. */
private val SheetHeadGap = Space.s16

/**
 * Material lays the sheet out at the window top, so a plain shadow would darken the page there.
 * This one follows the sheet's top edge and fades over its last [SheetShadowFade] on screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modifier.sheetShadow(state: SheetState): Modifier {
    // A hidden sheet's top: the bottom of the space Material lays it out in.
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

/** Bottom of the sheet's layout space, captured in layout for use while drawing. */
private class SheetFloor {
    var y = 0f
}

/** Null until the sheet is first placed, while requireOffset throws. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.topOrNull(): Float? = runCatching { requireOffset() }.getOrNull()

/** Visible sheet height over which the shadow fades out, about the shadow's reach. */
private val SheetShadowFade = Space.s48

/** Scrim alpha for sheets and dialogs; dark mode needs more to set them apart. */
private val AromaColors.scrimAlpha: Float get() = if (isDark) 0.6f else 0.32f

/** Predictive back: [back] tracks progress 0 to 1; release hides the sheet, cancel restores it. */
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

/** Skips the partially expanded state, so the footer is never below the screen edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

/** A sheet's buttons, 24 from what is above them, from its sides and from its bottom edge. */
@Composable
fun SheetFooter(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(SheetEdge)) { content() }
}

/**
 * A sheet's groups, such as a day and a meal: 24 below its title and 24 apart, then its [button], if any.
 * The groups scroll once the sheet runs out of room, so the button stays in sight.
 */
@Composable
fun ColumnScope.SheetGroups(
    modifier: Modifier = Modifier,
    button: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(top = HeaderGap - SheetHeadGap, bottom = if (button == null) SheetEdge else 0.dp),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        content = content,
    )
    if (button != null) SheetFooter(content = button)
}

/**
 * [title] 12 above its [content], such as pills to choose from; [description] says more about them under the title.
 * [actionLabel] ends the title's line with a way to change what the group holds, such as a note instead of a recipe.
 */
@Composable
fun SheetGroup(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val type = AromaTheme.type
    Column(modifier) {
        Row(Modifier.padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap)) {
            Column(
                Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                GroupHead(title)
                if (description != null) {
                    Text(
                        description,
                        style = type.bodySmall,
                        color = AromaTheme.colors.inkSecondary,
                        modifier = Modifier.padding(top = SubtitleGap),
                    )
                }
            }
            if (actionLabel != null && onAction != null) {
                val line = with(LocalDensity.current) { type.label.lineHeight.toDp() }
                Spacer(Modifier.width(Space.s16))
                // The action's 48 dp target overhangs the title's line without pushing the content down.
                Box(Modifier.height(line).wrapContentHeight(unbounded = true)) { TextAction(actionLabel, onAction) }
            }
        }
        content()
    }
}

/** A sheet's margin on every side, the page's: its title, groups and buttons keep this far from its edges. */
private val SheetEdge = PageMargin

/** Between a sheet's groups: closer than a page's sections, as a sheet holds the parts of one choice. */
private val GroupGap = Space.s24

/**
 * Runs [then] after the sheet hides, so the change underneath is visible.
 * Does nothing while the sheet is already hiding, so nothing runs twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
fun CoroutineScope.hideThen(sheet: SheetState, then: () -> Unit) {
    if (sheet.targetValue == SheetValue.Hidden) return
    launch { sheet.hide() }.invokeOnCompletion { then() }
}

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

/** Option row on a sheet; the caller makes it selectable, as [ChoiceSheet] does. */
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

/** Single-choice sheet; selecting applies at once and hides the sheet. */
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
 * Where an item sits in the window, so a menu it opens can stand beside it. Kept out of the composition, so
 * scrolling the item costs nothing; the bounds are read only when the menu opens.
 */
@Stable
class MenuAnchor {
    private var coordinates: LayoutCoordinates? = null

    /** The item's bounds in the window, or null while it is not laid out. */
    fun bounds(): IntRect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.roundToIntRect()

    internal fun place(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }
}

@Composable
fun rememberMenuAnchor(): MenuAnchor = remember { MenuAnchor() }

/** Lets [anchor] know where this item sits. */
fun Modifier.menuAnchor(anchor: MenuAnchor): Modifier = onPlaced(anchor::place)

/**
 * A right click opens the item's menu, as holding it does, but at the pointer: [onOpen] gets that point in the
 * window. The click is taken before the item sees it, so it never also opens the item.
 */
fun Modifier.onRightClick(onOpen: (IntRect) -> Unit): Modifier = this then RightClickElement(onOpen)

private data class RightClickElement(val onOpen: (IntRect) -> Unit) : ModifierNodeElement<RightClickNode>() {
    override fun create() = RightClickNode(onOpen)

    override fun update(node: RightClickNode) {
        node.onOpen = onOpen
    }
}

private class RightClickNode(var onOpen: (IntRect) -> Unit) :
    Modifier.Node(),
    PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val rightPress = pointerEvent.type == PointerEventType.Press && pointerEvent.buttons.isSecondaryPressed
        if (pass != PointerEventPass.Initial || !rightPress) return
        val change = pointerEvent.changes.firstOrNull() ?: return
        change.consume()
        val point = requireLayoutCoordinates().localToWindow(change.position).round()
        onOpen(IntRect(point, IntSize.Zero))
    }

    override fun onCancelPointerInput() = Unit
}

/**
 * Dropdown that fades in below its button, or above when there is no room, without growing. With an [anchor], the
 * bounds of an item in the window, it stands at that item instead, as a menu opened by holding the item.
 * The popup is padded by the shadow's reach and offset back, so the shadow is not clipped.
 */
@Composable
fun AromaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: IntRect? = null,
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
        remember(density, anchor) {
            MenuPosition(with(density) { ShadowRoom.roundToPx() }, with(density) { MenuMargin.roundToPx() }, anchor) { below.value = it }
        }
    val drift = if (reducedMotion()) 0.dp else Motion.Drift
    Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        val transition = rememberTransition(shown, label = "menu")
        val alpha = transition.animateFloat({ Motion.edge() }, label = "menuAlpha") { if (it) 1f else 0f }
        Column(
            modifier
                // The fading layer includes the shadow padding, so the shadow is not clipped mid-fade.
                .graphicsLayer {
                    this.alpha = alpha.value
                    // Drifts in from the button's side.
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
 * Below the button, start-aligned if it fits, else end-aligned; above when there is no room below. [anchor] stands
 * in for the button where the menu belongs to another item. [room] is the shadow padding around the menu; [margin]
 * keeps it off the window edges.
 */
private class MenuPosition(
    private val room: Int,
    private val margin: Int,
    private val anchor: IntRect?,
    private val onBelow: (Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val item = anchor ?: anchorBounds
        val width = popupContentSize.width - room * 2
        val height = popupContentSize.height - room * 2
        val ltr = layoutDirection == LayoutDirection.Ltr
        val fromStart = if (ltr) item.left else item.right - width
        val fromEnd = if (ltr) item.right - width else item.left
        val fits = fromStart >= margin && fromStart + width <= windowSize.width - margin
        val x = (if (fits) fromStart else fromEnd).coerceIn(margin, maxOf(margin, windowSize.width - margin - width))
        val below = item.bottom + height <= windowSize.height - margin || item.top - height < margin
        val y = if (below) item.bottom else item.top - height
        onBelow(below)
        return IntOffset(x - room, y - room)
    }
}

/** Shadow reach around a menu, its min width, and its distance from the window edges. */
private val ShadowRoom = 24.dp
private val MenuWidth = 200.dp
private val MenuMargin = Space.s8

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

/** Its fade-and-rise entrance comes from the theme's dialog window animation, not from Compose. */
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

/** Name prompt, e.g. for a list or cookbook; Done on the keyboard also confirms. */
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
