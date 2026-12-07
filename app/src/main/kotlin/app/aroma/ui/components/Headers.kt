package app.aroma.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.layeredShadow

/** Below the status bar; leaves 12 dp around the 40 dp buttons so they stay clear of the shadow. */
val TopBarHeight: Dp = 64.dp

/** Collapsed once the [LargeHeader] title scrolls under the status bar, so [TopBar] shows it. */
@Stable
class HeaderState {
    var collapsed by mutableStateOf(false)
        internal set

    /** In pixels from the top of the window. */
    internal var statusBarBottom = 0f
}

@Composable
fun rememberHeaderState(): HeaderState {
    val state = remember { HeaderState() }
    val density = LocalDensity.current
    state.statusBarBottom = WindowInsets.pageTop.getTop(density).toFloat()
    return state
}

/** Marks [state] collapsed once this title scrolls under the status bar. */
fun Modifier.collapsesInto(state: HeaderState): Modifier =
    onGloballyPositioned { coordinates ->
        val gone = coordinates.boundsInRoot().bottom <= state.statusBarBottom
        if (gone != state.collapsed) state.collapsed = gone
    }

/**
 * Up to two [IconButtonPlace.Header] actions; [navigation] sits where the [TopBar] puts it. The title's lines
 * are balanced, and [titleStyle] lets a long title be set smaller.
 */
@Composable
fun LargeHeader(
    title: String,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle = AromaTheme.type.display,
    state: HeaderState? = null,
    subtitle: (@Composable () -> Unit)? = null,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.pageTop),
    ) {
        if (navigation != null) {
            Box(
                Modifier
                    .height(TopBarHeight)
                    .padding(start = PageMargin - IconButtonReach),
                contentAlignment = Alignment.CenterStart,
            ) { navigation() }
            Spacer(Modifier.height(NavigationGap))
        } else {
            Spacer(Modifier.height(HeaderTop))
        }
        Row(Modifier.padding(start = PageMargin, end = PageMargin - IconButtonReach)) {
            // Fades out before fading in, e.g. when Home's greeting changes once today's plan loads.
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) { _, _ -> Motion.state() }
                },
                label = "headerTitle",
                modifier =
                    Modifier
                        .weight(1f)
                        .then(if (state != null) Modifier.collapsesInto(state) else Modifier),
            ) { text ->
                BalancedText(text, titleStyle, Modifier.semantics { heading() })
            }
            // Centred on the title's first line, however many lines it wraps to.
            Row(
                Modifier
                    .padding(start = Space.s8)
                    .onFirstLine(titleStyle),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        if (subtitle != null) {
            Box(Modifier.padding(start = PageMargin, end = PageMargin, top = SubtitleGap)) { subtitle() }
        }
    }
}

/**
 * As tall as a line of [style], with what it holds centred on that line: an action beside a title stands on the
 * title's first line, and its 48 dp target overhangs the line without making the row taller.
 */
fun Modifier.onFirstLine(style: TextStyle): Modifier =
    layout { measurable, constraints ->
        val line = constraints.constrainHeight(style.lineHeight.roundToPx())
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        layout(placeable.width, line) { placeable.place(0, Alignment.CenterVertically.align(placeable.height, line)) }
    }

@Composable
fun Subtitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = AromaTheme.type.subtitle, modifier = modifier)
}

/**
 * Shown once the [LargeHeader] scrolls away ([collapsed]), with a shadow when [raised].
 * Until then it draws only the status bar background and the [StatusBarEdge] fade. Its paper spans the window,
 * while its buttons and title keep to the page's column, [columnWidth] wide, so they line up with the page.
 * A head that always shows, as over a recipe's two panes, lies flat on the page until [raised], and shows the
 * title only once the page's own has scrolled away ([titleShown]).
 */
@Composable
fun TopBar(
    title: String,
    collapsed: Boolean,
    raised: Boolean,
    modifier: Modifier = Modifier,
    columnWidth: Dp = ReadingWidth,
    titleShown: Boolean = true,
    scrolled: () -> Float = { if (raised) Float.POSITIVE_INFINITY else 0f },
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = AromaTheme.colors
    // Read only while drawing, so the fade causes no recomposition per frame.
    val shown = animateFloatAsState(if (collapsed) 1f else 0f, Motion.edge(), label = "topBar")
    val lifted = animateFloatAsState(if (collapsed && raised) 1f else 0f, Motion.edge(), label = "topBarShadow")
    val titleAlpha = animateFloatAsState(if (titleShown) 1f else 0f, Motion.edge(), label = "topBarTitle")
    val statusBar = WindowInsets.pageTop.getTop(LocalDensity.current).toFloat()
    Column(
        modifier
            .fillMaxWidth()
            .layeredShadow(AromaTheme.shadows.topBar) { lifted.value }
            .drawWithCache {
                val edge = scrollEdge(colors.background, statusBar)
                onDrawBehind {
                    drawRect(lerp(colors.background, colors.bar, lifted.value), size = Size(size.width, statusBar))
                    edge.draw(this, (1f - shown.value) * edge.share(scrolled()))
                }
            },
    ) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.pageTop))
        AnimatedVisibility(collapsed, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(TopBarHeight)
                        .drawBehind { drawRect(lerp(colors.background, colors.bar, lifted.value)) }
                        .wrapContentWidth()
                        .widthIn(max = columnWidth)
                        .padding(start = if (navigation != null) PageMargin - IconButtonReach else PageMargin)
                        .padding(end = PageMargin - IconButtonReach),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (navigation != null) {
                        navigation()
                        Spacer(Modifier.width(Space.s4))
                    }
                    Text(
                        text = title,
                        style = AromaTheme.type.barTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .weight(1f)
                                .graphicsLayer { alpha = titleAlpha.value }
                                // Out of TalkBack's way while hidden, as the page reads its own.
                                .then(if (titleShown) Modifier else Modifier.clearAndSetSemantics {}),
                    )
                    actions()
                }
            }
        }
    }
}

/**
 * For pages without a [TopBar]: content fades out under the status bar instead of being cut.
 * The fade grows with [scrolled] pixels, so at rest it never covers the page's header.
 */
@Composable
fun StatusBarEdge(scrolled: () -> Float, modifier: Modifier = Modifier) {
    val paper = AromaTheme.colors.background
    val statusBar = WindowInsets.pageTop.getTop(LocalDensity.current).toFloat()
    Spacer(
        modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.pageTop)
            .drawWithCache {
                val edge = scrollEdge(paper, statusBar)
                onDrawBehind {
                    drawRect(paper)
                    edge.draw(this, edge.share(scrolled()))
                }
            },
    )
}

/** Scroll offset in pixels, or infinity once past the first item. */
fun LazyListState.scrolledBeneath(): Float {
    if (firstVisibleItemIndex > 0) return Float.POSITIVE_INFINITY
    return firstVisibleItemScrollOffset.toFloat()
}

/** Fade from [paper] at [top] to transparent over [Motion.ScrollEdge]. */
private fun CacheDrawScope.scrollEdge(paper: Color, top: Float): ScrollEdgeFade {
    val height = Motion.ScrollEdge.toPx()
    // Smoothstep alpha, so neither end of the fade shows as a line.
    val stops =
        Array(EDGE_STOPS + 1) { index ->
            val at = index / EDGE_STOPS.toFloat()
            at to paper.copy(alpha = 1f - at * at * (3f - 2f * at))
        }
    return ScrollEdgeFade(Brush.verticalGradient(*stops, startY = top, endY = top + height), top, height)
}

private const val EDGE_STOPS = 8

private class ScrollEdgeFade(private val brush: Brush, private val top: Float, private val height: Float) {
    /** Fade strength after [scrolled] pixels, full once content has moved the fade's height. */
    fun share(scrolled: Float): Float = (scrolled / height).coerceIn(0f, 1f)

    fun draw(scope: DrawScope, alpha: Float) {
        if (alpha > 0f) scope.drawRect(brush, topLeft = Offset(0f, top), size = Size(scope.size.width, height), alpha = alpha)
    }
}

/** Pushed page with a back button and a large title that collapses into the [TopBar] on scroll. */
@Composable
fun DetailPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val header = rememberHeaderState()
    // Nothing may stay hidden beneath the bar, not even a field taking focus. The page ends above a docked bar. A
    // floating one stands in a corner, so the page runs on beneath it and keeps the bar's room free at its foot.
    val bar = if (bottomBar != null) actionBarInset() else 0.dp
    val floating = if (LocalWindowLayout.current.floatingActions) bar else 0.dp
    val docked = bar - floating
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(bottom = docked)
                .verticalScroll(scroll)
                .inViewAboveBar(floating)
                .then(if (bottomBar != null) Modifier else Modifier.navigationBarsPadding())
                .padding(bottom = floating + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.pageColumn()) {
                LargeHeader(
                    title = title,
                    state = header,
                    navigation = { BackButton(onBack) },
                )
                Spacer(Modifier.height(HeaderGap))
                content()
            }
        }
        TopBar(
            title = title,
            collapsed = header.collapsed,
            raised = scroll.canScrollBackward,
            scrolled = { scroll.value.toFloat() },
            navigation = { BackButton(onBack) },
        )
        if (bottomBar != null) Box(Modifier.align(Alignment.BottomCenter).imePadding()) { bottomBar() }
    }
}

@Composable
fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, modifier, place = IconButtonPlace.Header)
}

/** Section heading with an optional trailing action such as "Alle", [SectionTitleGap] above the section's content. */
@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = AromaTheme.type.section,
            modifier =
                Modifier
                    .weight(1f)
                    .semantics { heading() },
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(Space.s16))
            // The action's 48 dp target overhangs the title line without making the row taller.
            Box(Modifier.height(SectionActionHeight).wrapContentHeight(unbounded = true)) { TextAction(actionLabel, onAction) }
        }
    }
}

private val SectionActionHeight = 28.dp

/** Light status bar icons over a photo's shaded top; the theme's icons return afterwards. */
@Composable
fun StatusBarOverPhoto(overPhoto: Boolean) {
    val view = LocalView.current
    val activity = LocalActivity.current
    val dark = AromaTheme.colors.isDark
    DisposableEffect(view, activity, overPhoto, dark) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !overPhoto && !dark
        onDispose { controller?.isAppearanceLightStatusBars = !dark }
    }
}
