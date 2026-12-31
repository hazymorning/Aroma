package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow

@Stable
class MenuAnchor {
    private var coordinates: LayoutCoordinates? = null

    fun bounds(): IntRect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.roundToIntRect()

    internal fun place(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }
}

@Composable
fun rememberMenuAnchor(): MenuAnchor = remember { MenuAnchor() }

fun Modifier.menuAnchor(anchor: MenuAnchor): Modifier = onPlaced(anchor::place)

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

/** A line sets it off from what stands above if it [startsGroup], as everything that deletes does. */
@Immutable
class ItemAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val destructive: Boolean = false,
    val startsGroup: Boolean = destructive,
    val onClick: () -> Unit,
)

@Composable
internal fun ItemActions(
    open: Boolean,
    title: String,
    anchor: IntRect?,
    actions: List<ItemAction>,
    onDismiss: () -> Unit,
    meta: @Composable () -> Unit,
) {
    if (LocalWindowLayout.current.anchoredMenus && anchor != null) {
        AromaDropdownMenu(open, onDismiss, actions, anchor = anchor)
    } else if (open) {
        val fillsWindow = LocalWindowLayout.current.shortHeight
        AromaBottomSheet(onDismiss, title, AromaTheme.type.cardTitle, cross = fillsWindow, meta = meta) { hideThen ->
            Column(Modifier.weight(1f, fill = false).scrollsInSheet().padding(bottom = Space.s16)) {
                actions.forEach { action ->
                    val act = {
                        hideThen {
                            onDismiss()
                            action.onClick()
                        }
                    }
                    if (action.startsGroup) Separator(Modifier.padding(vertical = Space.s4))
                    SheetAction(action.icon, action.label, act, destructive = action.destructive)
                }
            }
        }
    }
}

/** Behind a sign the menu ends where the sign does, which stands [signIn] from the edges of what is tapped. */
@Composable
internal fun AromaDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: List<ItemAction>,
    anchor: IntRect? = null,
    signIn: Dp? = null,
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = expanded
    if (!shown.currentState && !shown.targetState) return
    val shape = AromaTheme.shapes.menu
    val density = LocalDensity.current
    val below = remember { mutableStateOf(true) }
    val position =
        remember(density, anchor, signIn) {
            with(density) {
                MenuPosition(ShadowRoom.roundToPx(), ShadowFall.roundToPx(), anchor, signIn?.roundToPx()) { below.value = it }
            }
        }
    val drift = if (reducedMotion()) 0.dp else Motion.Drift
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val transition = rememberTransition(shown, label = "menu")
        val alpha = transition.animateFloat({ Motion.edge() }, label = "menuAlpha") { if (it) 1f else 0f }
        Column(
            Modifier
                .graphicsLayer {
                    this.alpha = alpha.value
                    translationY = (1f - alpha.value) * drift.toPx() * if (below.value) -1f else 1f
                }.onTap(onDismiss)
                .padding(start = ShadowRoom, end = ShadowRoom, top = ShadowRoom, bottom = ShadowFall)
                .layeredShadow(AromaTheme.shadows.menu, shape)
                .clip(shape)
                .onTap {}
                .background(AromaTheme.colors.menu)
                .litEdge(shape, AromaTheme.colors.glassEdge, AromaTheme.colors.highlight)
                .widthIn(min = MenuWidth)
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Space.s8),
        ) {
            actions.forEach { action ->
                val act = {
                    onDismiss()
                    action.onClick()
                }
                if (action.startsGroup) Separator(Modifier.padding(vertical = Space.s8), start = MenuMargin, end = MenuMargin)
                ActionRow(
                    action.icon,
                    action.label,
                    act,
                    action.destructive,
                    TouchTarget,
                    margin = MenuMargin,
                    gap = 14.dp,
                    maxLines = 2,
                )
            }
        }
    }
}

/** The room for the shadow belongs to the menu's window, so a tap in it has to close the menu here. Between its rows it does nothing. */
private fun Modifier.onTap(act: () -> Unit): Modifier = pointerInput(act) { detectTapGestures { act() } }

@Composable
internal fun ActionRow(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    destructive: Boolean,
    height: Dp,
    margin: Dp,
    gap: Dp,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = margin, vertical = (height - LineRoom) / 2),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(icon, if (destructive) colors.error else colors.ink, Modifier.onStartMargin(icon))
        Text(label, AromaTheme.type.body, Modifier.weight(1f), if (destructive) colors.error else colors.ink, maxLines = maxLines)
    }
}

/** The menu keeps as far away from the edges of the window as its shadow needs, or the system would push it back in. */
private class MenuPosition(
    private val room: Int,
    private val fall: Int,
    private val anchor: IntRect?,
    private val signIn: Int?,
    private val onBelow: (Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val item = (anchor ?: anchorBounds).let { it.copy(left = it.left + (signIn ?: 0), right = it.right - (signIn ?: 0)) }
        val width = popupContentSize.width - room * 2
        val height = popupContentSize.height - room - fall
        val ltr = layoutDirection == LayoutDirection.Ltr
        val fromStart = if (ltr) item.left else item.right - width
        val fromEnd = if (ltr) item.right - width else item.left
        val fits = signIn == null && fromStart >= room && fromStart + width <= windowSize.width - room
        val x = (if (fits) fromStart else fromEnd).coerceIn(room, maxOf(room, windowSize.width - room - width))
        val below = item.bottom + height <= windowSize.height - fall || item.top - height < room
        val y = (if (below) item.bottom else item.top - height).coerceIn(room, maxOf(room, windowSize.height - fall - height))
        onBelow(below)
        return IntOffset(x - room, y - room)
    }
}

/** What the shadow of a menu takes beside it and below it. */
internal val ShadowRoom = Space.s24
internal val ShadowFall = Space.s40

private val MenuWidth = 220.dp
private val MenuMargin = 18.dp

/** Over a dark page a menu has to be lighter than a sheet, since it can lie on one. */
private val AromaColors.menu: Color get() = if (isDark) lerp(sheet, Color.White, 0.05f) else sheet

/** What one line of an entry takes at most, in large letters too. A second one makes the entry higher. */
private val LineRoom = 32.dp
