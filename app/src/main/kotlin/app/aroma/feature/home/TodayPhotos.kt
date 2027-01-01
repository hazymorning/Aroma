package app.aroma.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Photo
import app.aroma.ui.components.BalancedText
import app.aroma.ui.components.ButtonHeight
import app.aroma.ui.components.HERO_LINES
import app.aroma.ui.components.HeadPicture
import app.aroma.ui.components.HeadSkeleton
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.PictureHead
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.TurnedByMouse
import app.aroma.ui.components.clickableWithMenu
import app.aroma.ui.components.heroSizes
import app.aroma.ui.components.menuAnchor
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.components.rememberMenuAnchor
import app.aroma.ui.components.surface
import app.aroma.ui.components.wholeWordStyle
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.DishAccent
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import kotlin.math.abs

/** A dish for today. [eyebrow] says what it is for and how long it takes, and [action] what to do with it. */
internal class TodayDish(
    val id: String,
    val name: String,
    val photo: Photo?,
    val eyebrow: List<String>,
    val note: String? = null,
    val action: TodayAction?,
    val onOpen: () -> Unit,
    val opens: String? = null,
    val onMenu: ((IntRect?) -> Unit)? = null,
)

internal class TodayAction(
    val label: String,
    @param:DrawableRes val icon: Int,
    val short: String? = null,
    val onClick: () -> Unit,
)

/** Whether a photo lies behind today's words. */
internal val List<TodayDish>.pictured: Boolean get() = any { it.photo != null }

/**
 * The dishes of today, one at a time: from edge to edge at the top of the page, or on a [card] where something else comes
 * first.
 */
@Composable
internal fun TodayPhotos(
    dishes: List<TodayDish>,
    first: Int,
    height: Dp,
    modifier: Modifier = Modifier,
    card: Boolean = false,
    top: Dp = Space.s24,
    greetingEnd: (() -> Int)? = null,
    scrolled: () -> Float = { 0f },
) {
    val pager = rememberPagerState(initialPage = first) { dishes.size }
    ShowFirstAgain(pager, dishes, first)
    val stops = remember(dishes.size) { List(dishes.size) { DishStops() } }
    val pictured = dishes.pictured
    val inset = if (card) CardPadding else PageMargin
    TurnedByMouse(pager, { pager.animateScrollToPage(pager.currentPage + it) }, modifier) {
        PictureHead(
            pictured = pictured,
            height = height,
            top = top,
            bottom =
                if (card) {
                    CardPadding
                } else if (pictured && AromaTheme.colors.isDark) {
                    Space.s4
                } else {
                    Space.s20
                },
            card = card,
            greetingEnd = greetingEnd,
            scrolled = scrolled,
            picture = {
                if (card && !pictured) Spacer(Modifier.matchParentSize().surface(AromaTheme.shapes.large))
                HorizontalPager(
                    state = pager,
                    key = { dishes[it].id },
                    beyondViewportPageCount = 1,
                    modifier =
                        Modifier
                            .matchParentSize()
                            .focusProperties { onEnter = { stops.getOrNull(pager.currentPage)?.photo?.requestFocus() } },
                ) { page -> DishPage(dishes[page], pictured, stops[page]) { page - pager.position } }
            },
        ) {
            Box(Modifier.pageColumn(PageMaxWidth).padding(horizontal = inset)) {
                Captions(pager, dishes, stops, card)
                if (dishes.size > 1) {
                    PagerDots(pager, Modifier.align(Alignment.BottomEnd).height(ButtonHeight).padding(end = Space.s4))
                }
            }
        }
    }
}

/** Where the pager stands, also between two pages. */
private val PagerState.position: Float get() = currentPage + currentPageOffsetFraction

/** With a keyboard, Tab leads from the photo of a dish to its button, and not to the next photo. */
private class DishStops {
    val photo = FocusRequester()
    val button = FocusRequester()
}

/** The photo moves more slowly than its page, as if it lay further back. */
@Composable
private fun DishPage(dish: TodayDish, pictured: Boolean, stops: DishStops, away: () -> Float) {
    val still = reducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val towards = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .focusRequester(stops.photo)
            .focusProperties { if (dish.action != null) next = stops.button }
            .clickableWithMenu(interaction, dish.onOpen, dish.onMenu, scales = false, onClickLabel = dish.opens)
            .indication(interaction, PressTint)
            .semantics {
                contentDescription = dish.name
                heading()
            },
    ) {
        val behind = Modifier.fillMaxSize().graphicsLayer { translationX = if (still) 0f else towards * away() * size.width * BEHIND }
        HeadPicture(dish.photo, dish.name, pictured, behind)
    }
}

/** Once the next meal comes, or other dishes than before, such as the next day's, the photos begin with their [first] again. */
@Composable
private fun ShowFirstAgain(pager: PagerState, dishes: List<TodayDish>, first: Int) {
    val begins = dishes.map { it.id } + first.toString()
    var shown by rememberSaveable { mutableStateOf(begins) }
    LaunchedEffect(begins) {
        if (shown == begins) return@LaunchedEffect
        shown = begins
        pager.requestScrollToPage(first)
    }
}

/** All of them take the same room and the same letters, so nothing moves or changes its size while the photos turn. */
@Composable
private fun Captions(pager: PagerState, dishes: List<TodayDish>, stops: List<DishStops>, card: Boolean) {
    BoxWithConstraints {
        val type = AromaTheme.type
        val sizes = if (card || LocalWindowLayout.current.shortHeight) listOf(type.displaySmall, type.feature) else heroSizes()
        val name = dishes.map { wholeWordStyle(it.name, minOf(maxWidth, CaptionWidth), sizes, HERO_LINES) }.minBy { it.fontSize.value }
        val dots = if (dishes.size > 1) dotsWidth(dishes.size) else 0.dp
        Layout({ dishes.forEachIndexed { index, dish -> Caption(dish, name, dots, stops[index]) } }) { captions, constraints ->
            val placed = captions.map { it.measure(constraints.copy(minHeight = 0)) }
            val height = placed.maxOf { it.height }
            layout(constraints.maxWidth, height) {
                val at = pager.position
                val side = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
                placed.forEachIndexed { index, caption ->
                    val away = index - at
                    if (abs(away) >= HALF) return@forEachIndexed
                    caption.placeRelativeWithLayer(0, height - caption.height) {
                        alpha = 1f - abs(away) / HALF
                        translationX = side * away * CaptionDrift.toPx()
                    }
                }
            }
        }
    }
}

@Composable
private fun Caption(dish: TodayDish, name: TextStyle, dots: Dp, stops: DishStops) {
    DishAccent(dish.photo) {
        Column(Modifier.fillMaxWidth()) {
            if (dish.eyebrow.isNotEmpty()) Text(dish.eyebrow.joinToString(SEPARATOR), AromaTheme.type.eyebrow, maxLines = 2)
            // TalkBack reads the name from the photo.
            BalancedText(dish.name, name, Modifier.widthIn(max = CaptionWidth).padding(top = 6.dp).clearAndSetSemantics {})
            if (dish.note != null) {
                Text(dish.note, AromaTheme.type.headnote, Modifier.widthIn(max = CaptionWidth).padding(top = Space.s8))
            }
            if (dish.action != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = Space.s20),
                    horizontalArrangement = Arrangement.spacedBy(Space.s12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryButton(
                        text = dish.action.label,
                        onClick = dish.action.onClick,
                        modifier =
                            Modifier
                                .weight(
                                    1f,
                                    fill = false,
                                ).focusRequester(stops.button)
                                .focusProperties { previous = stops.photo },
                        icon = dish.action.icon,
                        short = dish.action.short,
                    )
                    if (dish.onMenu != null) MenuButton(dish.onMenu)
                    if (dots > 0.dp) Spacer(Modifier.width(dots + Space.s4))
                }
            } else if (dots > 0.dp) {
                Spacer(Modifier.height(ButtonHeight))
            }
        }
    }
}

@Composable
private fun MenuButton(onMenu: (IntRect?) -> Unit) {
    val anchor = rememberMenuAnchor()
    IconButton(
        icon = R.drawable.ic_more_horiz,
        contentDescription = stringResource(R.string.action_more),
        onClick = { onMenu(anchor.bounds()) },
        modifier = Modifier.menuAnchor(anchor),
        place = IconButtonPlace.Bar,
    )
}

/** Which of the photos is shown. Its dot is longer. */
@Composable
private fun PagerDots(pager: PagerState, modifier: Modifier = Modifier) {
    val ink = AromaTheme.colors.ink
    Canvas(modifier.width(dotsWidth(pager.pageCount))) {
        val dot = Dot.toPx()
        val at = pager.position
        var x = 0f
        repeat(pager.pageCount) { page ->
            val near = (1f - abs(page - at)).coerceIn(0f, 1f)
            val width = lerp(dot, LongDot.toPx(), near)
            val start = if (layoutDirection == LayoutDirection.Ltr) x else size.width - x - width
            drawRoundRect(
                color = ink,
                topLeft = Offset(start, (size.height - dot) / 2),
                size = Size(width, dot),
                cornerRadius = CornerRadius(dot / 2),
                alpha = lerp(DOT_FAINT, 1f, near),
            )
            x += width + Dot.toPx()
        }
    }
}

private fun dotsWidth(pages: Int): Dp = LongDot + Dot * 2 * (pages - 1)

/** The top of the page while the plan is still being read. */
@Composable
internal fun TodayLoading(height: Dp, modifier: Modifier = Modifier) {
    PictureHead(
        pictured = false,
        height = height,
        top = Space.s24,
        bottom = Space.s24,
        modifier = modifier,
        picture = { HeadSkeleton(Modifier.matchParentSize()) },
    ) {
        Column(
            Modifier.pageColumn(PageMaxWidth).padding(horizontal = PageMargin),
            verticalArrangement = Arrangement.spacedBy(Space.s16),
        ) {
            SkeletonLine(Modifier.fillMaxWidth(LOADING_NAME))
            SkeletonLine(Modifier.fillMaxWidth(LOADING_META))
        }
    }
}

private const val LOADING_NAME = 0.7f
private const val LOADING_META = 0.3f

private val Dot = 7.dp
private val LongDot = 20.dp
private const val DOT_FAINT = 0.28f
private val CaptionWidth = 520.dp
private val CaptionDrift = 48.dp
private const val BEHIND = 0.22f
private const val HALF = 0.5f
