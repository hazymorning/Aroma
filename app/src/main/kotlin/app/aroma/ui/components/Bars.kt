package app.aroma.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

private val BarPadding = Space.s16

/** Between a floating bar's edge and its buttons. */
private val FloatingPadding = Space.s8

/** A floating bar's main button is at least this wide, so a short word still makes a broad target. */
private val FloatingButtonMinWidth = 160.dp

/**
 * Space a [BottomActionBar] covers at the bottom of the window, navigation bar included; content scrolls on to
 * end above it. [tall] for cook mode's taller buttons.
 */
@Composable
fun actionBarInset(tall: Boolean = false): Dp {
    val navigation = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val button = if (tall) TallButtonHeight else ButtonHeight
    return if (LocalWindowLayout.current.floatingActions) {
        navigation + PageMargin + FloatingPadding * 2 + button
    } else {
        navigation + BarPadding * 2 + button
    }
}

/**
 * A page's main action: [leading] icon buttons, then the [primary] button, which gets the modifier for its width.
 * In a window under 600 dp a bar across the bottom, the button filling the rest. From 600 dp the bar floats in the
 * page's bottom end corner, only as wide as its buttons, so it never stretches across a tablet and the page stays
 * in view beside it. Its icon buttons then stand bare on it.
 */
@Composable
fun BottomActionBar(
    primary: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
) {
    val colors = AromaTheme.colors
    // One layout for both forms, so turning the device keeps the buttons' state.
    val floating = LocalWindowLayout.current.floatingActions
    Box(
        modifier =
            if (floating) {
                modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(end = PageMargin, bottom = PageMargin)
            } else {
                modifier.fillMaxWidth()
            },
        contentAlignment = Alignment.BottomEnd,
    ) {
        Row(
            modifier =
                if (floating) {
                    Modifier
                        .layeredShadow(AromaTheme.shadows.menu, CircleShape)
                        .background(colors.bar, CircleShape)
                        .padding(FloatingPadding)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .layeredShadow(AromaTheme.shadows.bottomBar)
                        .background(colors.bar)
                        .navigationBarsPadding()
                        .heightIn(min = ActionBarHeight)
                        .padding(BarPadding)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            CompositionLocalProvider(LocalTonalFill provides if (floating) Color.Transparent else colors.surfaceOnBar) {
                leading()
                primary(if (floating) Modifier.widthIn(min = FloatingButtonMinWidth) else Modifier.weight(1f))
            }
        }
    }
}

/** A docked [BottomActionBar]'s height without the navigation bar inset. */
private val ActionBarHeight: Dp = BarPadding + ButtonHeight + BarPadding

/**
 * For a page that runs on beneath a floating [BottomActionBar], set after its `verticalScroll`: what is brought into
 * view, such as a field taking focus, stops [room] above the page's foot instead of beneath the bar.
 */
fun Modifier.inViewAboveBar(room: Dp): Modifier = this then InViewAboveBarElement(room)

private data class InViewAboveBarElement(val room: Dp) : ModifierNodeElement<InViewAboveBarNode>() {
    override fun create(): InViewAboveBarNode = InViewAboveBarNode(room)

    override fun update(node: InViewAboveBarNode) {
        node.room = room
    }
}

private class InViewAboveBarNode(var room: Dp) :
    Modifier.Node(),
    BringIntoViewModifierNode {
    // Passes the area on with the room added beneath it, so the scrolling stops with the room still in view.
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val own = requireLayoutCoordinates()
        val below = with(requireDensity()) { room.toPx() }
        bringIntoView {
            if (!own.isAttached || !childCoordinates.isAttached) return@bringIntoView null
            val bounds = boundsProvider() ?: Rect(Offset.Zero, childCoordinates.size.toSize())
            val area = bounds.translate(own.localPositionOf(childCoordinates, Offset.Zero))
            area.copy(bottom = area.bottom + below)
        }
    }
}
