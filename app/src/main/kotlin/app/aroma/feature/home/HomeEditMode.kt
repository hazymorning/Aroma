package app.aroma.feature.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.ui.components.BalancedText
import app.aroma.ui.components.CompactButtonPadding
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DragHandle
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.ListReorder
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.dragToMove
import app.aroma.ui.components.moved
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberListReorder
import app.aroma.ui.components.rememberMoves
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxGap
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class HomeEditActions(
    val onDone: () -> Unit = {},
    val onOrder: (List<String>) -> Unit = {},
    val onOpen: (HomeBlock) -> Unit = {},
    val onRemove: (HomeBlock) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onReset: () -> Unit = {},
)

@Composable
internal fun HomeEditMode(state: HomeUiState, actions: HomeEditActions, focus: String?) {
    val shown = remember(state.blocks, state.sources) { state.shown }
    var order by remember(shown) { mutableStateOf(shown) }
    val keep = { if (order != shown) actions.onOrder(order.map { it.id }) }
    val list = rememberLazyListState(shown.placeOf(focus).coerceAtLeast(0))
    val header = rememberHeaderState(list)
    FollowTabBar(list)
    BackHandler(onBack = actions.onDone)
    val haptics = LocalHapticFeedback.current
    val pageTop = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    val reorder =
        rememberListReorder(
            list = list,
            onMove = { from, to ->
                order = order.moved(order.placeOf(from), order.placeOf(to))
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            },
            canMove = { from, to -> order.placeOf(from) >= 0 && order.placeOf(to) >= 0 },
            startEdge = pageTop,
            endEdge = LocalBottomBarInset.current,
        )
    val belowBar = with(LocalDensity.current) { (pageTop + TopBarHeight + Space.s12).roundToPx() }
    val marked = rememberMarked(list, shown.map { it.id }, belowBar)
    val scope = rememberCoroutineScope()
    val cardActions =
        actions.copy(
            onOpen = { block ->
                scope.launch { list.scrollCardTo(order.placeOf(block.id), belowBar) }
                actions.onOpen(block)
            },
        )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val page = HomePage(minOf(maxWidth, ReadingWidth), rowInset = PageMargin)
        val parts = remember(state, page) { state.arrange(page.grid.columns).filterIsInstance<BlockPart>().associateBy { it.key } }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "head") { EditHead(actions.onDone, header, Modifier.pageColumn()) }
            if (order.isEmpty()) {
                item(key = "empty") {
                    SmallNote(stringResource(R.string.home_edit_empty), Modifier.animateRow(this).pageColumn().padding(bottom = BoxGap))
                }
            }
            itemsIndexed(order, key = { _, block -> block.id }, contentType = { _, _ -> "card" }) { index, block ->
                val lifted = reorder.isLifted(block.id)
                SectionCard(
                    block = block,
                    part = parts[block.id],
                    state = state,
                    page = page,
                    reorder = reorder,
                    marked = marked == block.id,
                    moves =
                        rememberMoves(index, order.lastIndex) { from, to ->
                            order = order.moved(from, to)
                            keep()
                        },
                    actions = cardActions,
                    onDrop = keep,
                    modifier =
                        Modifier
                            .animateRow(this, glides = !lifted)
                            .zIndex(if (lifted) 1f else 0f)
                            .pageColumn()
                            .padding(start = PageMargin, end = PageMargin, bottom = BoxGap),
                )
            }
            item(key = "add") { AddCard(actions.onAdd, Modifier.animateRow(this).pageColumn().padding(horizontal = PageMargin)) }
            if (state.blocks != HomeLayout.DEFAULT) {
                item(key = "reset") {
                    Box(
                        Modifier.animateRow(this).pageColumn().padding(start = PageMargin, end = PageMargin, top = SectionGap),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextAction(stringResource(R.string.action_reset), actions.onReset, icon = R.drawable.ic_refresh)
                    }
                }
            }
        }
        TopBar(
            title = stringResource(R.string.home_customize),
            collapsed = header.collapsed,
            scrolled = list::scrolledBeneath,
        ) {
            DoneButton(actions.onDone)
        }
    }
}

private fun List<HomeBlock>.placeOf(id: Any?): Int = indexOfFirst { it.id == id }

private suspend fun LazyListState.scrollCardTo(card: Int, top: Int) {
    val index = card + 1
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    animateScrollBy((item.offset - top).toFloat(), Motion.state())
}

/** Setting Home back brings many sections at once and marks none. */
@Composable
private fun rememberMarked(list: LazyListState, sections: List<String>, belowBar: Int): String? {
    var known by remember { mutableStateOf(sections.toSet()) }
    var marked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sections) {
        marked = (sections - known).singleOrNull()
        known = sections.toSet()
        val added = marked ?: return@LaunchedEffect
        launch { list.scrollCardTo(sections.indexOf(added), belowBar) }.join()
        delay(MARK_MILLIS)
        marked = null
    }
    return marked
}

@Composable
private fun EditHead(onDone: () -> Unit, state: HeaderState, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.home_customize)
    val done = stringResource(R.string.action_done)
    val label = AromaTheme.type.label
    val measurer = rememberTextMeasurer()
    val doneWidth = with(LocalDensity.current) { remember(measurer, done, label) { measurer.measure(done, label).size.width }.toDp() }
    BoxWithConstraints(modifier.padding(bottom = HeaderGap)) {
        LargeHeader(
            title = title,
            titleStyle = fittedTitleStyle(title, maxWidth - PageMargin * 2 - DoneGap - doneWidth - CompactButtonPadding * 2),
            state = state,
            subtitle = { BalancedText(stringResource(R.string.home_edit_hint), AromaTheme.type.subtitle) },
            subtitleBeside = true,
        ) {
            DoneButton(onDone, Modifier.padding(start = DoneGap - Space.s8))
        }
    }
}

@Composable
private fun DoneButton(onDone: () -> Unit, modifier: Modifier = Modifier) {
    PrimaryButton(stringResource(R.string.action_done), onDone, modifier.padding(end = IconButtonReach), compact = true)
}

private val DoneGap = Space.s16

@Composable
private fun SectionCard(
    block: HomeBlock,
    part: BlockPart?,
    state: HomeUiState,
    page: HomePage,
    reorder: ListReorder,
    marked: Boolean,
    moves: List<CustomAccessibilityAction>,
    actions: HomeEditActions,
    onDrop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val shape = AromaTheme.shapes.box
    val lift by animateFloatAsState(if (reorder.held == block.id) 1f else 0f, Motion.state(), label = "cardLift")
    val flash by animateFloatAsState(if (marked) 1f else 0f, Motion.state(), label = "cardMark")
    val fill = { lerp(colors.surface, colors.accentSoft, flash) }
    val title = block.shownTitle(state.sources)
    val described = title + SEPARATOR + summaryOf(block, state.sources)
    val removeLabel = stringResource(R.string.home_remove)
    val remove = CustomAccessibilityAction(removeLabel) { actions.onRemove(block).let { true } }
    Row(
        modifier =
            modifier
                .graphicsLayer {
                    translationY = reorder.shift(block.id)
                    scaleX = 1f + LIFT_GROWTH * lift
                    scaleY = 1f + LIFT_GROWTH * lift
                }.layeredShadow(AromaTheme.shadows.menu, shape) { lift }
                .clip(shape)
                .drawBehind { drawRect(fill()) }
                .dragToMove(reorder, block.id, afterHold = true, onDrop)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.action_change)) { actions.onOpen(block) }
                .semantics {
                    contentDescription = described
                    customActions = moves + remove
                }.padding(top = Space.s8, bottom = Space.s12, end = Space.s4),
    ) {
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceInBox) {
            Box(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                Miniature(page.columnWidth, fadeTo = fill, modifier = Modifier.clearAndSetSemantics {}) {
                    if (part != null) HomePartView(part, state, HomeActions(), page) else Waiting(block, title)
                }
                // Tapping what a section shows opens the card, not a recipe.
                Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
            }
            Column {
                DragHandle(reorder, block.id, onDrop)
                IconButton(R.drawable.ic_remove, removeLabel, { actions.onRemove(block) })
            }
        }
    }
}

@Composable
private fun Waiting(block: HomeBlock, title: String) {
    Column {
        SectionTitle(title)
        SmallNote(stringResource(block.kind.waitsRes()))
    }
}

@Composable
private fun AddCard(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val accent = AromaTheme.colors.accent
    TonalBox(modifier, onClick = onAdd) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            DecorativeIcon(R.drawable.ic_add, accent)
            Spacer(Modifier.width(Space.s12))
            Text(stringResource(R.string.home_edit_add), style = AromaTheme.type.label, color = accent)
        }
    }
}

@Composable
private fun Miniature(width: Dp, fadeTo: () -> Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(
        content = {
            Box(propagateMinConstraints = true) { content() }
            Spacer(
                Modifier.drawBehind {
                    val color = fadeTo()
                    drawRect(Brush.verticalGradient(listOf(color.copy(alpha = 0f), color)))
                },
            )
        },
        modifier = modifier.clipToBounds(),
    ) { (section, fade), constraints ->
        val placeable = section.measure(Constraints.fixedWidth(width.roundToPx().coerceAtLeast(1)))
        val scale = constraints.maxWidth / placeable.width.toFloat()
        val natural = (placeable.height * scale).roundToInt()
        val height = minOf(natural, MiniatureMost.roundToPx())
        val end = if (natural > height) fade.measure(Constraints.fixed(constraints.maxWidth, FadeHeight.roundToPx())) else null
        layout(constraints.maxWidth, height) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
            end?.place(0, height - end.height)
        }
    }
}

private val MiniatureMost = 240.dp
private val FadeHeight = 48.dp

@Composable
@ReadOnlyComposable
private fun summaryOf(block: HomeBlock, sources: HomeSources): String {
    val what = if (block.title != null) block.copy(title = null).shownTitle(sources) else null
    val look = block.look.labelRes()?.let { stringResource(it) }
    return listOfNotNull(what, look).joinToString(SEPARATOR).ifEmpty { stringResource(block.kind.label().about) }
}

@StringRes
private fun HomeKind.waitsRes(): Int =
    when (this) {
        HomeKind.Shopping -> R.string.home_waits_shopping
        HomeKind.Pantry -> R.string.home_waits_pantry
        HomeKind.Rating -> R.string.home_waits_rating
        HomeKind.Category, HomeKind.Tag -> R.string.home_waits_filed
        HomeKind.Cookbooks -> R.string.home_waits_cookbooks
        HomeKind.Today, HomeKind.Week, HomeKind.Saved, HomeKind.Cookbook, HomeKind.Pinned -> R.string.home_waits_first
        else -> R.string.home_waits_recipes
    }

private const val LIFT_GROWTH = 0.02f
private const val MARK_MILLIS = 1_200L
