package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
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

@Immutable
class ItemAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val destructive: Boolean = false,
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
        AromaBottomSheet(onDismiss, title, titleStyle = AromaTheme.type.cardTitle, meta = meta) { hideThen ->
            Column(Modifier.padding(bottom = Space.s16)) {
                actions.forEach { action ->
                    val act = {
                        hideThen {
                            onDismiss()
                            action.onClick()
                        }
                    }
                    SheetAction(action.icon, action.label, act, destructive = action.destructive)
                }
            }
        }
    }
}

@Composable
internal fun AromaDropdownMenu(expanded: Boolean, onDismiss: () -> Unit, actions: List<ItemAction>, anchor: IntRect? = null) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = expanded
    if (!shown.currentState && !shown.targetState) return
    val shape = AromaTheme.shapes.box
    val density = LocalDensity.current
    val below = remember { mutableStateOf(true) }
    val position =
        remember(density, anchor) {
            MenuPosition(with(density) { ShadowRoom.roundToPx() }, with(density) { MenuMargin.roundToPx() }, anchor) { below.value = it }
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
                }.padding(ShadowRoom)
                .layeredShadow(AromaTheme.shadows.menu, shape)
                .clip(shape)
                .background(AromaTheme.colors.bar)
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
                ActionRow(
                    action.icon,
                    action.label,
                    act,
                    action.destructive,
                    TouchTarget,
                    margin = Space.s16,
                    gap = Space.s12,
                    maxLines = 1,
                )
            }
        }
    }
}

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
            .padding(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(icon, if (destructive) colors.error else colors.inkSecondary)
        Text(label, AromaTheme.type.body, Modifier.weight(1f), if (destructive) colors.error else colors.ink, maxLines = maxLines)
    }
}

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

internal val ShadowRoom = Space.s24

private val MenuWidth = 200.dp
private val MenuMargin = Space.s8
