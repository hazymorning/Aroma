package app.aroma.ui.components

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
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
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.capitalsAboveMiddle
import app.aroma.ui.theme.layeredShadow

val TopBarHeight: Dp = 64.dp

@Composable
internal fun ModeHead(closeLabel: String, onClose: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(TopBarHeight).padding(start = PageMargin - IconButtonReach, end = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(R.drawable.ic_close, closeLabel, onClose)
        Spacer(Modifier.width(Space.s4))
        content()
    }
}

@Composable
internal fun ProgressLine(share: () -> Float, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    Box(
        modifier
            .height(3.dp)
            .clip(CircleShape)
            .background(colors.surfacePressed)
            .drawBehind { drawRect(colors.accent, size = size.copy(width = size.width * share())) },
    )
}

@Stable
class HeaderState(private val list: LazyListState?) {
    internal var titleGone by mutableStateOf(false)
    internal var statusBarBottom = 0f

    val collapsed: Boolean by derivedStateOf { titleGone || (list != null && list.firstVisibleItemIndex > 0) }
}

@Composable
fun rememberHeaderState(list: LazyListState? = null): HeaderState {
    val state = remember(list) { HeaderState(list) }
    val density = LocalDensity.current
    state.statusBarBottom = WindowInsets.pageTop.getTop(density).toFloat()
    return state
}

private fun Modifier.collapsesInto(state: HeaderState): Modifier =
    onGloballyPositioned { state.titleGone = it.boundsInRoot().bottom <= state.statusBarBottom }

@Composable
fun LargeHeader(
    title: String,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle = AromaTheme.type.display,
    state: HeaderState? = null,
    subtitle: (@Composable () -> Unit)? = null,
    subtitleBeside: Boolean = false,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.pageTop)) {
        if (navigation != null) {
            Box(
                Modifier.height(TopBarHeight).padding(start = PageMargin - IconButtonReach),
                contentAlignment = Alignment.CenterStart,
            ) { navigation() }
            Spacer(Modifier.height(NavigationGap))
        } else {
            Spacer(Modifier.height(HeaderTop))
        }
        Row(Modifier.padding(start = PageMargin, end = PageMargin - IconButtonReach)) {
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = title,
                    transitionSpec = { fadeThrough() },
                    label = "headerTitle",
                    modifier = Modifier.fillMaxWidth().then(if (state != null) Modifier.collapsesInto(state) else Modifier),
                ) { text ->
                    BalancedText(text, titleStyle, Modifier.semantics { heading() })
                }
                if (subtitle != null && subtitleBeside) {
                    Box(Modifier.padding(top = SubtitleGap)) { subtitle() }
                }
            }
            Row(
                Modifier.padding(start = Space.s8).onFirstLine(titleStyle),
                verticalAlignment = Alignment.CenterVertically,
            ) { actions() }
        }
        if (subtitle != null && !subtitleBeside) {
            Box(Modifier.padding(start = PageMargin, end = PageMargin, top = SubtitleGap)) { subtitle() }
        }
    }
}

fun Modifier.onFirstLine(style: TextStyle): Modifier =
    layout { measurable, constraints ->
        val line = constraints.constrainHeight(style.lineHeight.roundToPx())
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        layout(placeable.width, line) { placeable.place(0, Alignment.CenterVertically.align(placeable.height, line)) }
    }

@Composable
internal fun Subtitle(text: String) {
    Text(text, style = AromaTheme.type.subtitle)
}

@Composable
internal fun TopBar(
    title: String,
    collapsed: Boolean,
    raised: Boolean = true,
    columnWidth: Dp = ReadingWidth,
    titleShown: Boolean = true,
    scrolled: () -> Float = { 0f },
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val colors = AromaTheme.colors
    val shown = animateFloatAsState(if (collapsed) 1f else 0f, Motion.edge(), label = "topBar")
    val lifted = animateFloatAsState(if (collapsed && raised) 1f else 0f, Motion.edge(), label = "topBarShadow")
    val titleAlpha = animateFloatAsState(if (titleShown) 1f else 0f, Motion.edge(), label = "topBarTitle")
    val statusBar = WindowInsets.pageTop.getTop(LocalDensity.current).toFloat()
    Column(
        Modifier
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
                        modifier =
                            Modifier
                                .weight(1f)
                                .graphicsLayer { alpha = titleAlpha.value }
                                .then(if (titleShown) Modifier else Modifier.clearAndSetSemantics {}),
                    )
                    actions()
                }
            }
        }
    }
}

@Composable
internal fun StatusBarEdge(scrolled: () -> Float) {
    val paper = AromaTheme.colors.background
    val statusBar = WindowInsets.pageTop.getTop(LocalDensity.current).toFloat()
    Spacer(
        Modifier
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

fun LazyListState.scrolledBeneath(): Float {
    if (firstVisibleItemIndex > 0) return Float.POSITIVE_INFINITY
    return firstVisibleItemScrollOffset.toFloat()
}

private fun CacheDrawScope.scrollEdge(paper: Color, top: Float): ScrollEdgeFade {
    val height = Motion.ScrollEdge.toPx()
    val stops =
        Array(EDGE_STOPS + 1) { index ->
            val at = index / EDGE_STOPS.toFloat()
            at to paper.copy(alpha = 1f - at * at * (3f - 2f * at))
        }
    return ScrollEdgeFade(Brush.verticalGradient(*stops, startY = top, endY = top + height), top, height)
}

private const val EDGE_STOPS = 8

private class ScrollEdgeFade(private val brush: Brush, private val top: Float, private val height: Float) {
    fun share(scrolled: Float): Float = (scrolled / height).coerceIn(0f, 1f)

    fun draw(scope: DrawScope, alpha: Float) {
        if (alpha > 0f) scope.drawRect(brush, topLeft = Offset(0f, top), size = Size(scope.size.width, height), alpha = alpha)
    }
}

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
                LargeHeader(title = title, state = header, navigation = { BackButton(onBack) })
                Spacer(Modifier.height(HeaderGap))
                content()
            }
        }
        TopBar(
            title = title,
            collapsed = header.collapsed,
            scrolled = { scroll.value.toFloat() },
            navigation = { BackButton(onBack) },
        )
        if (bottomBar != null) Box(Modifier.align(Alignment.BottomCenter).imePadding()) { bottomBar() }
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

@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier, action: HeaderAction? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = AromaTheme.type.section, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) {
            Spacer(Modifier.width(Space.s16))
            Box(
                Modifier
                    .height(SectionActionHeight)
                    .wrapContentHeight(unbounded = true)
                    .offset(x = (TouchTarget - Glyph.nav) / 2 + GlyphMargin, y = -capitalsAboveMiddle(AromaTheme.type.section)),
            ) {
                IconButton(action.icon, action.label, action.onClick, place = IconButtonPlace.Header)
            }
        }
    }
}

private val SectionActionHeight = 28.dp
private val GlyphMargin = 4.5.dp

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
