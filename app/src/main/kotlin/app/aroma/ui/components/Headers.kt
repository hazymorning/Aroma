package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.TouchTarget
import kotlin.math.roundToInt

val TopBarHeight: Dp = 64.dp

/** What a page about one thing, such as shopping, has at its top: the way out and whatever is in the [content]. */
@Composable
internal fun ModeHead(closeLabel: String, onClose: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = HeadSide),
        horizontalArrangement = Arrangement.spacedBy(TitleGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(R.drawable.ic_close, closeLabel, onClose, place = IconButtonPlace.Header)
        content()
    }
}

@Composable
internal fun ProgressLine(share: () -> Float, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    Box(
        modifier
            .height(ProgressHeight)
            .clip(CircleShape)
            .background(colors.raised)
            .drawBehind {
                val done = size.width * share()
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - done else 0f
                drawRect(colors.accent, Offset(left, 0f), size.copy(width = done))
            },
    )
}

internal val ProgressHeight = 4.dp

/** Joins the large title of a page, which scrolls away, to the bar over it, which then takes the title. */
@Stable
class HeaderState(private val list: LazyListState?) {
    internal var titleGone by mutableStateOf(false)

    /** The middle of the bar, and where a page below it can hardly be seen any more. */
    internal var barLine = 0f
    internal var barEnd = 0f

    /** Of the title's line. */
    internal var takenByActions by mutableIntStateOf(0)

    val collapsed: Boolean by derivedStateOf { titleGone || (list != null && list.firstVisibleItemIndex > 0) }
}

@Composable
fun rememberHeaderState(list: LazyListState? = null): HeaderState {
    val state = remember(list) { HeaderState(list) }
    val density = LocalDensity.current
    // The place of the title is measured from the top of the window, also where the page begins below the status bar.
    val top = WindowInsets.safeDrawing.getTop(density)
    state.barLine = top + with(density) { (TopBarHeight / 2).toPx() }
    state.barEnd = top + with(density) { (TopBarHeight + HeadFade / 2).toPx() }
    return state
}

/** On the title itself: the bar takes it once it has gone into the bar's line, or [belowBar], where the page fades out. */
internal fun Modifier.collapsesInto(state: HeaderState, belowBar: Boolean = true): Modifier =
    onGloballyPositioned { state.titleGone = it.boundsInRoot().bottom <= if (belowBar) state.barEnd else state.barLine }

/**
 * The large title a page begins with. It stands on the line of the buttons over the page, and keeps clear of them, or
 * [belowBar] where there is a way back. An [eyebrow] above the title says what the page belongs to.
 */
@Composable
fun LargeHeader(
    title: String,
    modifier: Modifier = Modifier,
    state: HeaderState? = null,
    belowBar: Boolean = false,
    titleStyle: TextStyle = AromaTheme.type.display,
    evenly: Boolean = false,
    eyebrow: String? = null,
    choice: TitleChoice? = null,
    titleWidth: Dp = Dp.Unspecified,
    subtitle: (@Composable () -> Unit)? = null,
) {
    val above = if (belowBar) TopBarHeight + Space.s8 else (TopBarHeight - with(LocalDensity.current) { titleStyle.lineHeight.toDp() }) / 2
    Column(
        modifier
            .fillMaxWidth()
            .clearOfBars(foot = 0.dp)
            .windowInsetsPadding(WindowInsets.pageTop)
            .padding(start = PageMargin, end = PageMargin, top = above.coerceAtLeast(0.dp)),
    ) {
        if (eyebrow != null) Text(eyebrow, AromaTheme.type.eyebrow, Modifier.padding(bottom = Space.s4))
        val pageComes = LocalPageComes.current
        AnimatedContent(
            targetState = title,
            transitionSpec = { if (pageComes) atOnce() else fadeThrough() },
            label = "headerTitle",
            modifier =
                Modifier
                    .then(if (state != null && !belowBar) Modifier.besideActions(state) else Modifier)
                    .widthIn(max = titleWidth)
                    .fillMaxWidth()
                    .then(if (state != null) Modifier.collapsesInto(state, belowBar) else Modifier),
        ) { text ->
            BoxWithConstraints {
                val type = AromaTheme.type
                val sizes = listOf(titleStyle, if (titleStyle == type.display) type.displaySmall else type.group)
                val style = wholeWordStyle(text, if (choice != null) maxWidth - ChoiceSignRoom else maxWidth, sizes, lines = 2)
                if (choice != null) {
                    ChoosableTitle(text, style, choice)
                } else {
                    BalancedText(text, style, Modifier.semantics { heading() }, evenly)
                }
            }
        }
        if (subtitle != null) Box(Modifier.padding(top = SubtitleGap)) { subtitle() }
    }
}

private fun Modifier.besideActions(state: HeaderState): Modifier =
    layout { measurable, constraints ->
        val taken = if (state.takenByActions == 0) 0 else state.takenByActions + (HeadSide + Space.s12 - PageMargin).roundToPx()
        val room = (constraints.maxWidth - taken).coerceAtLeast(0)
        val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = room))
        layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(0, 0) }
    }

/** A title that a tap changes for another one, as between two shopping lists. */
class TitleChoice(val label: String, val onClick: () -> Unit)

/** The arrow stands behind the last word, on whichever line that is. */
@Composable
internal fun ChoosableTitle(title: String, style: TextStyle, choice: TitleChoice) {
    val interaction = remember { MutableInteractionSource() }
    var words by remember { mutableStateOf<TextLayoutResult?>(null) }
    Row(
        Modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = choice.label,
                onClick = choice.onClick,
            ).pressTintAround(interaction, AromaTheme.shapes.tile),
    ) {
        BalancedText(title, style, Modifier.weight(1f, fill = false).semantics { heading() }, onTextLayout = { words = it })
        DecorativeIcon(
            R.drawable.ic_expand_more,
            AromaTheme.colors.inkSecondary,
            Modifier.offset {
                val set = words ?: return@offset IntOffset.Zero
                val last = set.lineCount - 1
                val middle = (set.getLineTop(last) + set.getLineBottom(last) - Glyph.nav.toPx()) / 2
                IntOffset((set.getLineRight(last) - set.size.width + ChoiceGap.toPx()).roundToInt(), middle.roundToInt())
            },
            size = Glyph.nav,
        )
        Spacer(Modifier.width(ChoiceGap))
    }
}

private val ChoiceGap = Space.s4
private val ChoiceSignRoom = Glyph.nav + ChoiceGap

fun Modifier.onFirstLine(style: TextStyle): Modifier =
    layout { measurable, constraints ->
        val line = constraints.constrainHeight(style.lineHeight.roundToPx())
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        layout(placeable.width, line) { placeable.place(0, Alignment.CenterVertically.align(placeable.height, line)) }
    }

/** Beside a title: words stand on its baseline, and what is higher than its line does not make it higher. */
internal fun Modifier.onTitleBaseline(): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val baseline = placeable[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: 0
        layout(placeable.width, 0, mapOf(FirstBaseline to 0)) { placeable.place(0, -baseline) }
    }

@Composable
internal fun Subtitle(text: String) {
    Text(text, style = AromaTheme.type.subtitle)
}

/**
 * The round buttons over a page, which stay where they are while it scrolls. Once the large title has gone, the [title] stands
 * on their line, where the text of the page begins or right after the way back.
 */
@Composable
internal fun TopBar(
    title: String,
    titleShown: Boolean,
    modifier: Modifier = Modifier,
    state: HeaderState? = null,
    columnWidth: Dp = ReadingWidth,
    columnAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val shown by animateFloatAsState(if (titleShown) 1f else 0f, Motion.edge(), label = "barTitle")
    Row(
        modifier
            // TalkBack reads the buttons before the page that lies below them.
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            }.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.pageTop)
            .height(TopBarHeight)
            .wrapContentWidth(columnAlignment)
            .widthIn(max = columnWidth)
            .fillMaxWidth()
            .padding(horizontal = HeadSide),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) BackButton(onBack)
        BarTitle(
            title,
            Modifier
                .weight(1f)
                .padding(start = if (onBack == null) PageMargin - HeadSide else TitleGap, end = TitleGap)
                .graphicsLayer {
                    alpha = shown
                    translationY = (1f - shown) * Motion.Drift.toPx()
                }.then(if (titleShown) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {}),
            headGlass().ink,
        )
        Row(Modifier.tells(state), Arrangement.spacedBy(HeadGap), content = actions)
    }
}

/** The large title keeps clear of the actions, so it has to know how wide they are before it is measured itself. */
private fun Modifier.tells(state: HeaderState?): Modifier =
    layout { measurable, constraints ->
        val actions = measurable.measure(constraints)
        state?.takenByActions = actions.width
        layout(actions.width, actions.height) { actions.placeRelative(0, 0) }
    }

/** How far the circle of a head button stands in from the edge of what is tapped. A button with words keeps the same distance. */
internal val HeadCircleIn = (TouchTarget - HeadButton) / 2

/** From the side of the window to what is tapped, whose circle then stands on the margin of the page. */
internal val HeadSide = PageMargin - HeadCircleIn
internal val HeadGap = 6.dp

/** Between the way back and the title after it. */
internal val TitleGap = Space.s12

/** A title that is too long for its line is set smaller, and gets a second line only if that is not enough. */
@Composable
internal fun BarTitle(title: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val type = AromaTheme.type
    BoxWithConstraints(modifier) {
        val style = wholeWordStyle(title, maxWidth, listOf(type.barTitle, type.cardTitle, type.cardTitleSmall), lines = 1)
        Text(title, style, color = color, maxLines = if (style == type.cardTitleSmall) 2 else 1)
    }
}

fun LazyListState.scrolledBeneath(): Float {
    if (firstVisibleItemIndex > 0) return Float.POSITIVE_INFINITY
    return firstVisibleItemScrollOffset.toFloat()
}

/** The lower end of what has this [key], while any of it is in view. */
internal fun LazyListState.bottomOf(key: Any): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let { it.offset + it.size }

/** Whether what has this [key] ends above the [line] by now. Before the list is laid out for the first time, it stands at its top. */
@Composable
internal fun LazyListState.isAbove(line: Dp, key: Any): Boolean {
    val edge = with(LocalDensity.current) { line.roundToPx() }
    val above by remember(this, key, edge) {
        derivedStateOf { bottomOf(key)?.let { it <= edge } ?: (firstVisibleItemIndex > 0) }
    }
    return above
}

/** With its [titleInBar] the page has no large title and begins with something else. */
@Composable
fun DetailPage(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    width: Dp = ReadingWidth,
    columnAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    eyebrow: String? = null,
    titleInBar: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val header = rememberHeaderState()
    val foot = if (bottomBar != null) actionBarInset() else openNavigationInset()
    // What is being written stays above the bar, too: while the keyboard is open, the page ends there.
    val writing = WindowInsets.isImeVisible
    val ends = if (writing) foot else 0.dp
    val end =
        when {
            bottomBar == null -> PageEnd.AtEdge
            writing -> PageEnd.Writing
            else -> PageEnd.BelowBar
        }
    GlassPage(
        bars = {
            TopBar(title, titleInBar || header.collapsed, Modifier, header, width, columnAlignment, onBack, actions)
            if (bottomBar != null) Box(Modifier.align(Alignment.BottomCenter)) { bottomBar() }
        },
        modifier = modifier.imePadding(),
        foot = foot,
        end = end,
        head = { headOf(scroll.value.toFloat()) },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(bottom = ends)
                .verticalScroll(scroll)
                .padding(bottom = foot - ends + EndSpace),
            horizontalAlignment = columnAlignment,
        ) {
            Column(Modifier.pageColumn(width).clearOfBars(foot - ends, end = end)) {
                if (titleInBar) {
                    Spacer(Modifier.height(topBarInset() + Space.s8))
                } else {
                    LargeHeader(title, state = header, belowBar = onBack != null, eyebrow = eyebrow)
                    Spacer(Modifier.height(HeaderGap))
                }
                content()
            }
        }
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, place = IconButtonPlace.Header)
}

class HeaderAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val onClick: () -> Unit,
)

/** What holding something down does. */
class HoldAction(val label: String, val onHold: () -> Unit)

/** Where its [action] leads on, a tap anywhere on the line does. The line then takes every touch, so it has to know what [held] does. */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: HeaderAction? = null,
    gap: Dp = SectionTitleGap,
    held: HoldAction? = null,
) {
    val leadsOn = action?.takeIf { it.icon == R.drawable.ic_chevron_right }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, bottom = gap)
                .then(if (leadsOn != null) Modifier.leadingOn(leadsOn, held) else Modifier)
                .heightIn(min = if (action != null) SectionActionHeight else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = AromaTheme.type.section, modifier = Modifier.weight(1f).semantics { heading() })
        if (leadsOn != null) {
            val place = Modifier.padding(start = Space.s16).onEndMargin(leadsOn.icon)
            DecorativeIcon(leadsOn.icon, AromaTheme.colors.inkSecondary, place, size = Glyph.control)
        } else if (action != null) {
            Box(
                Modifier
                    .padding(start = Space.s16)
                    .height(SectionActionHeight)
                    .wrapContentHeight(unbounded = true)
                    .onEndMargin(action.icon)
                    .offset(x = (TouchTarget - Glyph.control) / 2),
            ) {
                IconButton(action.icon, action.label, action.onClick, tint = AromaTheme.colors.inkSecondary)
            }
        }
    }
}

@Composable
private fun Modifier.leadingOn(action: HeaderAction, held: HoldAction?): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return combinedClickable(
        interactionSource = interaction,
        indication = null,
        role = Role.Button,
        onClickLabel = action.label,
        onLongClickLabel = held?.label,
        onLongClick = held?.onHold,
        onClick = action.onClick,
    ).pressTintAround(interaction, AromaTheme.shapes.tile)
}

private val SectionActionHeight = 28.dp
