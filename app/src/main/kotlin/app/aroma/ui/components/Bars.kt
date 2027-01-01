package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space

/**
 * A page with [bars] of glass over it. It fades out at the ones at its [end], which take [foot], and as much as [head] says at the
 * ones at its top. Those are dark for as long as they lie [overPhoto], and once the page is gone there, they stand on its ground.
 */
@Composable
internal fun GlassPage(
    bars: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    foot: Dp = 0.dp,
    end: PageEnd = endAt(foot),
    head: Density.() -> Float = { 0f },
    overPhoto: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = rememberBackdrop()
    SideEffect { backdrop.photoAtTop = overPhoto }
    val ground = AromaTheme.colors.background
    // TalkBack reads a page as a whole, also where two of them stand side by side.
    Box(modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        // First, so that a title knows how much of its line the buttons over it take.
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize().zIndex(1f), content = bars)
        }
        BelowGlass(backdrop, Modifier.fillMaxSize().goneAtFoot(ground, foot, end)) {
            // The glass has to see the ground as well, or it would show its own shadow where the page is empty.
            Box(Modifier.fillMaxSize().background(ground).goneAtHead(ground, topBarInset(), head), content = content)
        }
    }
}

/** A page fades out at its end: it begins to so far [above] what covers it there, and is gone so far [below] the edge of that. */
internal enum class PageEnd(val above: Dp, val below: Dp) {
    BelowBar(56.dp, 0.dp),
    AtEdge(Space.s12, 22.dp),

    /** The line above the bar is being written. */
    Writing(Space.s16, 0.dp),
}

@Composable
private fun endAt(foot: Dp): PageEnd = if (foot > navigationInset()) PageEnd.BelowBar else PageEnd.AtEdge

/** The top of one of two columns side by side, each of which has [scrolled] on its own. */
@Composable
internal fun Modifier.goneAtHead(scrolled: () -> Float): Modifier =
    goneAtHead(AromaTheme.colors.background, topBarInset()) { headOf(scrolled()) }

private fun Modifier.goneAtHead(ground: Color, bar: Dp, head: Density.() -> Float): Modifier =
    drawWithCache {
        val end = (bar + HeadFade).toPx()
        val over = Brush.verticalGradient(*ground.fading(), startY = bar.toPx(), endY = end)
        onDrawWithContent {
            drawContent()
            val scrolled = head()
            if (scrolled > 0f) drawRect(over, size = Size(size.width, end), alpha = scrolled)
        }
    }

private fun Modifier.goneAtFoot(ground: Color, foot: Dp, end: PageEnd): Modifier =
    drawWithCache {
        val from = size.height - (foot + end.above).toPx()
        val under = Brush.verticalGradient(*ground.fading(), startY = size.height - (foot - end.below).toPx(), endY = from)
        onDrawWithContent {
            drawContent()
            if (foot > 0.dp) drawRect(under, Offset(0f, from), Size(size.width, size.height - from))
        }
    }

/** The [ground] of a head that stays while a list scrolls below it. The rows fade out there instead of being cut at its edge. */
internal fun Modifier.headGround(ground: Color): Modifier =
    drawWithCache {
        val reach = BelowHead.toPx()
        val below = Brush.verticalGradient(*ground.fading(), startY = size.height, endY = size.height + reach)
        onDrawBehind {
            drawRect(ground)
            drawRect(below, Offset(0f, size.height), Size(size.width, reach))
        }
    }

/** The same for a list that begins below such a head, as in a sheet, once it has [scrolled]. */
@Composable
internal fun Modifier.goneBelowHead(scrolled: () -> Float): Modifier {
    val ground = AromaTheme.ground
    return drawWithCache {
        val reach = BelowHead.toPx()
        val over = Brush.verticalGradient(*ground.fading(), endY = reach)
        onDrawWithContent {
            drawContent()
            val gone = headOf(scrolled())
            if (gone > 0f) drawRect(over, size = Size(size.width, reach), alpha = gone)
        }
    }
}

private val BelowHead = Space.s20

/**
 * What [scroll]s in here fades out at both ends instead of being cut there. At rest nothing of it stands in the [edge]. At the
 * foot it fades out as above a bar, for as long as there is more to come.
 */
internal fun Modifier.softEdges(edge: Dp, scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val rest = edge.toPx()
            val whole = PageEnd.BelowBar.above.toPx()
            val stops = Fade.map { (at, shown) -> at to Color.Black.copy(alpha = shown) }.toTypedArray()
            val head = Brush.verticalGradient(*stops, endY = rest)
            val foot = Brush.verticalGradient(*stops, startY = size.height, endY = size.height - whole)
            onDrawWithContent {
                drawContent()
                drawRect(head, size = Size(size.width, rest), blendMode = BlendMode.DstIn)
                val more = (scroll.maxValue - scroll.value).toFloat().coerceIn(0f, whole - rest)
                scale(1f, (rest + more) / whole, Offset(0f, size.height)) {
                    drawRect(foot, Offset(0f, size.height - whole), Size(size.width, whole), blendMode = BlendMode.DstIn)
                }
            }
        }

/** From nothing of the page to all of it. */
internal fun Color.fading(): Array<Pair<Float, Color>> = Fade.map { (at, shown) -> at to copy(alpha = 1f - shown) }.toTypedArray()

/**
 * Words on a photo go below the bar as everything on a page does, while the photo goes on there: once their page has [scrolled],
 * they are all there from [edge] down and gone so far [above] it. Unscrolled, they stand [at] so many pixels below the top.
 */
internal fun Modifier.goneAbove(edge: Dp, above: Dp, scrolled: () -> Float, at: () -> Float = { 0f }): Modifier {
    val reaches: Density.() -> Float = { scrolled().let { if (it > 0f) edge.toPx() + it - at() else 0f } }
    return graphicsLayer {
        compositingStrategy = if (reaches() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithCache {
        val stops = Fade.map { (place, share) -> place to Color.Black.copy(alpha = share) }.toTypedArray()
        val shown = Brush.verticalGradient(*stops, startY = -above.toPx(), endY = 0f)
        onDrawWithContent {
            drawContent()
            val end = reaches()
            if (end > 0f) translate(top = end) { drawRect(shown, Offset(0f, -end), size, blendMode = BlendMode.DstIn) }
        }
    }
}

/** How far a page has gone below the bar at its top, after it has [scrolled] so many pixels. */
internal fun Density.headOf(scrolled: Float): Float = (scrolled / Motion.ScrollEdge.toPx()).coerceIn(0f, 1f)

/** How much of a page shows, from where it is gone to where it is all there. */
private val Fade = listOf(0f to 0f, 0.15f to 0.02f, 0.3f to 0.12f, 0.45f to 0.34f, 0.6f to 0.62f, 0.75f to 0.85f, 0.9f to 0.97f, 1f to 1f)

/** Nothing of a page shows down to the lower edge of the bar at its top, and so far below that all of it. */
internal val HeadFade = Space.s40

/** From the lower edge of the window to a bar that floats over the page. */
@Composable
internal fun barLift(): Dp = navigationInset().let { if (it > 0.dp) it + Space.s8 else Space.s16 }

/** The same for a bar with a page's actions. That one goes up with the keyboard, which lies over the strip for the gestures. */
@Composable
internal fun actionBarLift(): Dp = barLift() - navigationInset() + openNavigationInset()

/** What a bar with a page's actions covers. */
@Composable
fun actionBarInset(tall: Boolean = false): Dp = actionBarLift() + if (tall) TallButtonHeight else ButtonHeight

/** The one thing to do on a page, and round buttons beside it. They keep to the [column] of that page, from [start] on. */
@Composable
fun BottomActionBar(
    primary: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    column: Dp = ReadingWidth,
    start: Dp = PageMargin,
    leading: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .wrapContentWidth()
            .widthIn(max = column)
            .padding(start = start, end = PageMargin, bottom = actionBarLift()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BarGap),
    ) {
        leading()
        primary(Modifier.weight(1f))
    }
}

internal val BarGap = 10.dp

/** What a bar at the bottom offers beside its button. Once it is [done], its sign has a tick. */
@Composable
internal fun BarAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    done: Boolean = false,
) = IconButton(icon, label, onClick, place = IconButtonPlace.Bar, confirmed = done)

/** Whether an action fits beside a title, at the size of the letters that is set. */
@Composable
@ReadOnlyComposable
internal fun fitsBesideTitle(): Boolean {
    val window = LocalWindowInfo.current.containerDpSize.width
    return window / LocalDensity.current.fontScale >= BesideFrom
}

private val BesideFrom = 276.dp

/** What gets the focus scrolls to a place where the page is all there. It takes the same [foot] and [end] as its [GlassPage]. */
@Composable
internal fun Modifier.clearOfBars(
    foot: Dp = LocalBottomBarInset.current,
    head: Dp = topBarInset() + HeadFade,
    end: PageEnd = endAt(foot),
): Modifier = this then ClearOfBarsElement(head, foot + end.above)

private data class ClearOfBarsElement(val head: Dp, val foot: Dp) : ModifierNodeElement<ClearOfBarsNode>() {
    override fun create(): ClearOfBarsNode = ClearOfBarsNode(head, foot)

    override fun update(node: ClearOfBarsNode) {
        node.head = head
        node.foot = foot
    }
}

private class ClearOfBarsNode(var head: Dp, var foot: Dp) :
    Modifier.Node(),
    BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val own = requireLayoutCoordinates()
        val (above, below) = with(requireDensity()) { head.toPx() to foot.toPx() }
        bringIntoView {
            if (!own.isAttached || !childCoordinates.isAttached) return@bringIntoView null
            val bounds = boundsProvider() ?: Rect(Offset.Zero, childCoordinates.size.toSize())
            val area = bounds.translate(own.localPositionOf(childCoordinates, Offset.Zero))
            area.copy(top = area.top - above, bottom = area.bottom + below)
        }
    }
}
