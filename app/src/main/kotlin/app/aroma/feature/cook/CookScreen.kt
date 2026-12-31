package app.aroma.feature.cook

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.ShownStep
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.BarTitle
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.HeadSide
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IngredientChecks
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressHeight
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.TitleGap
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.components.softEdges
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DishTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.WindowWidth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor

data class CookUiState(
    val recipe: Recipe? = null,
    val steps: List<ShownStep> = emptyList(),
    val scale: Double = 1.0,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val showNextStep: Boolean = true,
    val keepScreenOn: Boolean = true,
    val checkedIngredients: Set<Int> = emptySet(),
    /** The day it was marked as cooked, once it is, and how often it has been cooked by then. */
    val cookedOn: LocalDate? = null,
    val timesCooked: Int = 0,
    val markError: AromaError? = null,
    val alarmHint: AlarmHint? = null,
    val error: AromaError? = null,
)

data class CookActions(
    val onClose: () -> Unit = {},
    val onStartTimer: (step: Int, seconds: Int, label: String) -> Unit = { _, _, _ -> },
    val onToggleIngredient: (Int) -> Unit = {},
    val onIngredientsInStepsChange: (IngredientsInSteps) -> Unit = {},
    val onToggleTimer: (Long) -> Unit = {},
    val onAddMinute: (Long) -> Unit = {},
    val onDismissTimer: (Long) -> Unit = {},
    val onRate: (Int) -> Unit = {},
    val onMarkCooked: () -> Unit = {},
    val onTurned: (page: Int) -> Unit = {},
    val onAllowAlarms: (AlarmHint) -> Unit = {},
)

private val LargeTypeWidth = 640.dp

/** One step after the other, large enough to read from the stove, and a last page to rate the recipe and mark it as cooked. */
@Composable
fun CookScreen(
    state: CookUiState,
    actions: CookActions,
    modifier: Modifier = Modifier,
    timers: () -> List<CookTimerUi> = { emptyList() },
    initialPage: Int = 0,
) {
    val window = LocalWindowLayout.current
    val twoPanes = window.twoPanes || (window.shortHeight && window.width >= WindowWidth.Medium)
    val ready = state.recipe != null
    val steps = state.steps.size
    val pager = rememberPagerState(initialPage = initialPage) { steps + 1 }
    val atStep = ready && pager.currentPage < steps
    val rows = rememberIngredientRows(state.recipe, state.scale, state.measures)
    val boxes = remember(state.steps, state.ingredientsInSteps, rows, twoPanes) { state.ingredientBoxes(rows, besideList = twoPanes) }
    var showIngredients by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val keys = remember { FocusRequester() }
    val turnTo: (Int) -> Unit = { page -> if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) } }
    StayAtLastStep(pager, steps)
    val onTurned by rememberUpdatedState(actions.onTurned)
    LaunchedEffect(keys) { keys.requestFocus() }
    // Every page reached counts, by swipe or button, but not the one cook mode opens on.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            onTurned(page)
        }
    }
    val fromRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    DishTheme(state.recipe?.photo) {
        DishGround(state.recipe?.photo, Modifier.fillMaxSize())
        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .focusRequester(keys)
                .focusable()
                .turnsSteps(enabled = ready, fromRight) { turn -> turnTo((pager.currentPage + turn).coerceIn(0, steps)) },
        ) {
            val panes = if (twoPanes) Panes.of(maxWidth) else null
            val column = panes?.total ?: if (window.largeSteps) LargeTypeWidth else ReadingWidth
            val marked = state.cookedOn != null
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.pageTop)
                    .wrapContentWidth()
                    .widthIn(max = column),
            ) {
                CookHead(
                    dish = state.recipe?.name.orEmpty(),
                    step = if (steps > 0) stringResource(R.string.cook_step_of, minOf(pager.currentPage + 1, steps), steps) else null,
                    showsWords = atStep || !ready,
                    hasIngredients = !twoPanes && atStep && rows.isNotEmpty(),
                    onClose = actions.onClose,
                    onIngredients = { showIngredients = true },
                    turns = if (ready && window.turnsInHead) ({ TurnsInHead(pager, steps, marked, actions) }) else null,
                )
                if (state.error != null) ErrorState(state.error)
                if (!ready) return@Column
                if (steps > 0) StepProgress(pager, steps, turnTo)
                if (panes != null) {
                    TwoPanes(
                        panes,
                        start = { CookAside(state, actions, rows, boxes.getOrNull(pager.currentPage), timers, turnTo) },
                        end = {
                            Column {
                                StepPager(pager, state, actions, boxes = null, remember(timers) { Clocks(timers) }, Modifier.weight(1f))
                                if (!window.turnsInHead) TurnsBelow(pager, steps, marked, actions, panes.end)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    BoxWithConstraints(Modifier.weight(1f)) {
                        // A low window has no room for a dial on the page.
                        val dials = !window.shortHeight
                        val large = timersInLargeLetters()
                        val clocks = remember(timers, dials, maxHeight, large) { Clocks(timers, dials, maxHeight, large) }
                        val inRows by remember(clocks) { derivedStateOf { clocks.inRows(pager.targetPage) } }
                        Column {
                            StepPager(pager, state, actions, boxes, clocks, Modifier.weight(1f))
                            val rows = Modifier.heightIn(max = clocks.mostRows).verticalScroll(rememberScrollState())
                            TimerRows(inRows, actions, turnTo, rows)
                        }
                    }
                    TurnsBelow(pager, steps, marked, actions, column)
                }
            }
        }
    }
    if (showIngredients && !twoPanes) IngredientsSheet(state, actions, rows, onDismiss = { showIngredients = false })
}

/** A recipe can lose steps while it is cooked. Then the cook stands at the last one that is left, and not at the end. */
@Composable
private fun StayAtLastStep(pager: PagerState, steps: Int) {
    var known by remember { mutableIntStateOf(steps) }
    if (known != steps) {
        SideEffect {
            if (pager.currentPage in steps until known) pager.requestScrollToPage((steps - 1).coerceAtLeast(0))
            known = steps
        }
    }
}

/** What each step lists, by its place in the recipe. Beside the list of all ingredients, a step repeats only what it needs. */
private fun CookUiState.ingredientBoxes(rows: List<IngredientRow>, besideList: Boolean): List<Map<Int, IngredientRow>> =
    steps.map { step ->
        when (ingredientsInSteps) {
            IngredientsInSteps.None -> emptyMap()
            IngredientsInSteps.Used -> step.uses.associateWith { rows[it].copy(section = null) }
            IngredientsInSteps.All -> if (besideList) emptyMap() else rows.indices.associateWith { rows[it] }
        }
    }

/** With a keyboard the arrows, space and the page keys turn the steps. */
private fun Modifier.turnsSteps(enabled: Boolean, fromRight: Boolean, onTurn: (Int) -> Unit): Modifier =
    onKeyEvent { event ->
        val (on, back) = if (fromRight) Key.DirectionLeft to Key.DirectionRight else Key.DirectionRight to Key.DirectionLeft
        val turn =
            when (event.key) {
                on, Key.Spacebar, Key.PageDown -> 1
                back, Key.PageUp -> -1
                else -> 0
            }
        if (turn == 0 || !enabled) return@onKeyEvent false
        if (event.type == KeyEventType.KeyDown) onTurn(turn)
        true
    }

/** Without [boxes] a list beside the pages says what each step takes, and the photo of the last page stands there, too. */
@Composable
private fun StepPager(
    pager: PagerState,
    state: CookUiState,
    actions: CookActions,
    boxes: List<Map<Int, IngredientRow>>?,
    clocks: Clocks,
    modifier: Modifier = Modifier,
) {
    HorizontalPager(state = pager, modifier = modifier.fillMaxWidth()) { page ->
        if (page < state.steps.size) {
            StepPage(page, state, actions, boxes?.getOrNull(page).orEmpty(), clocks)
        } else {
            DonePage(state, actions, photoBeside = boxes == null)
        }
    }
}

/** Beside the steps: the clocks, what this step takes, and below it all the ingredients. After the last one, the dish. */
@Composable
private fun CookAside(
    state: CookUiState,
    actions: CookActions,
    rows: List<IngredientRow>,
    box: Map<Int, IngredientRow>?,
    timers: () -> List<CookTimerUi>,
    onOpen: (step: Int) -> Unit,
) {
    val navigation = navigationInset()
    // The buttons to turn the steps stand below the page beside this. The photo is in the middle above them, like the words there.
    val bar = if (LocalWindowLayout.current.turnsInHead) navigation else actionBarInset(tall = true)
    val low = LocalWindowLayout.current.shortHeight
    BoxWithConstraints {
        val width = maxWidth
        val height = maxHeight
        AnimatedContent(targetState = box == null, transitionSpec = { fadeThrough() }, label = "doneBesideSteps") { done ->
            val end = if (done) bar + Space.s24 else navigation + EndSpace
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxSize()
                    .softEdges(StepPadding, scroll)
                    .verticalScroll(scroll)
                    .padding(top = StepPadding, bottom = end),
            ) {
                if (low) {
                    TimerRows(timers(), actions, onOpen)
                } else {
                    TimerDials(timers(), actions, dialIn(width, height), air = PaddingValues(bottom = Space.s32))
                }
                AlarmHintNote(state.alarmHint, actions.onAllowAlarms)
                if (done) {
                    Spacer(Modifier.weight(1f))
                    ServedDish(state, minOf(width - PageMargin * 2, height * ASIDE_PHOTO), Modifier.fillMaxWidth())
                    Spacer(Modifier.weight(1f))
                } else {
                    StepAndAllIngredients(state, actions, rows, box.orEmpty())
                }
            }
        }
    }
}

private const val ASIDE_PHOTO = 0.6f

@Composable
private fun StepAndAllIngredients(state: CookUiState, actions: CookActions, rows: List<IngredientRow>, box: Map<Int, IngredientRow>) {
    AnimatedContent(targetState = box, transitionSpec = { fadeThrough() }, label = "stepIngredients") { shown ->
        if (shown.isNotEmpty()) StepIngredients(state, actions, shown, Modifier.padding(bottom = SectionGap))
    }
    if (rows.isNotEmpty()) {
        AsideHead(stringResource(R.string.cook_all_ingredients))
        IngredientChecks(rows, state.checkedIngredients, actions.onToggleIngredient)
    }
}

/**
 * The dish and how far it has come, between the way out and the ingredients. The last page names the dish itself, larger, so
 * only the room for the words stays there. A low window has the [turns] of the steps in this row, too.
 */
@Composable
private fun CookHead(
    dish: String,
    step: String?,
    showsWords: Boolean,
    hasIngredients: Boolean,
    onClose: () -> Unit,
    onIngredients: () -> Unit,
    turns: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TopBarHeight)
            .padding(start = HeadSide, end = if (turns != null) PageMargin else HeadSide)
            .padding(vertical = Space.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(R.drawable.ic_close, stringResource(R.string.cook_close), onClose, place = IconButtonPlace.Header)
        val shown by animateFloatAsState(if (showsWords) 1f else 0f, Motion.edge(), label = "headWords")
        val spoken = if (showsWords) Modifier.semantics(mergeDescendants = true) { heading() } else Modifier.clearAndSetSemantics {}
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = TitleGap)
                .graphicsLayer { alpha = shown }
                .then(spoken),
        ) {
            BarTitle(dish)
            if (step != null) Text(step, style = AromaTheme.type.meta, maxLines = 1)
        }
        if (turns != null) {
            turns()
            return@Row
        }
        AnimatedContent(
            targetState = hasIngredients,
            transitionSpec = { fadeIn(Motion.edge()) togetherWith fadeOut(Motion.edge()) },
            label = "headIngredients",
            modifier = Modifier.size(TouchTarget),
        ) { has ->
            if (has) {
                IconButton(
                    R.drawable.ic_measure,
                    stringResource(R.string.recipe_ingredients),
                    onIngredients,
                    place = IconButtonPlace.Header,
                )
            }
        }
    }
}

/** A part for every step, filled as far as the cook has come. A tap leads to its step. */
@Composable
private fun StepProgress(pager: PagerState, steps: Int, onTurn: (Int) -> Unit) {
    val colors = AromaTheme.colors
    val step = minOf(pager.currentPage, steps - 1)
    val words = stringResource(R.string.cook_step_of, step + 1, steps)
    val fromRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    Spacer(
        Modifier
            .zIndex(1f)
            .height(ProgressRoom)
            .wrapContentHeight(unbounded = true)
            .fillMaxWidth()
            .padding(horizontal = PageMargin)
            .height(TouchTarget)
            .graphicsLayer { scaleX = if (fromRight) -1f else 1f }
            .pointerInput(steps) { detectTapGestures { onTurn((it.x / size.width * steps).toInt().coerceIn(0, steps - 1)) } }
            .semantics {
                contentDescription = words
                progressBarRangeInfo = ProgressBarRangeInfo(step + 1f, 1f..steps.toFloat(), (steps - 2).coerceAtLeast(0))
                // TalkBack asks for a part of a step more or less, which means the next step or the one before.
                setProgress { wanted ->
                    val asked = if (wanted > step + 1f) ceil(wanted) else floor(wanted)
                    onTurn((asked.toInt() - 1).coerceIn(0, steps - 1))
                    true
                }
            }.drawBehind {
                val gap = minOf(ProgressGap.toPx(), size.width / steps / 3)
                val height = ProgressHeight.toPx()
                val part = (size.width - gap * (steps - 1)) / steps
                val top = (size.height - height) / 2
                val at = pager.currentPage + pager.currentPageOffsetFraction
                repeat(steps) { index ->
                    val left = (part + gap) * index
                    drawRoundRect(colors.raised, Offset(left, top), Size(part, height), CornerRadius(height / 2))
                    val reached = part * (at - index + 1f).coerceIn(0f, 1f)
                    if (reached > height || reached == part) {
                        drawRoundRect(colors.ink, Offset(left, top), Size(reached, height), CornerRadius(height / 2))
                    }
                }
            },
    )
}

private val ProgressRoom = 28.dp
private val ProgressGap = 5.dp

/** Large enough to hit with wet hands, right below the step. */
@Composable
private fun TurnsBelow(
    pager: PagerState,
    steps: Int,
    marked: Boolean,
    actions: CookActions,
    column: Dp = ReadingWidth,
) = BottomActionBar(
    primary = { width -> TurnOn(pager, steps, marked, actions, width, tall = true) },
    column = column,
    leading = { TurnBack(pager, IconButtonPlace.TallBar) },
)

@Composable
private fun TurnsInHead(pager: PagerState, steps: Int, marked: Boolean, actions: CookActions) =
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        TurnBack(pager, IconButtonPlace.Bar)
        TurnOn(pager, steps, marked, actions)
    }

@Composable
private fun TurnBack(pager: PagerState, place: IconButtonPlace) {
    val scope = rememberCoroutineScope()
    IconButton(
        icon = R.drawable.ic_arrow_back,
        contentDescription = stringResource(R.string.cook_previous),
        onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
        enabled = pager.currentPage > 0,
        place = place,
    )
}

/**
 * On the last page the button marks the dish as cooked, and after that it leads out. A tap right after it has changed was still
 * meant for what it did before.
 */
@Composable
private fun TurnOn(
    pager: PagerState,
    steps: Int,
    marked: Boolean,
    actions: CookActions,
    modifier: Modifier = Modifier,
    tall: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val page = pager.currentPage
    val marks = page >= steps && !marked
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(marks, page >= steps) {
        changed = page >= steps
        delay(CHANGED_MILLIS)
        changed = false
    }
    PrimaryButton(
        text =
            stringResource(
                when {
                    marks -> R.string.cook_marked
                    page >= steps -> R.string.action_close
                    page == steps - 1 -> R.string.action_done
                    else -> R.string.cook_next
                },
            ),
        onClick = {
            if (changed) return@PrimaryButton
            if (marks) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                actions.onMarkCooked()
            } else if (page >= steps) {
                actions.onClose()
            } else {
                scope.launch { pager.animateScrollToPage(page + 1) }
            }
        },
        icon = R.drawable.ic_check.takeIf { marks },
        trailingIcon = R.drawable.ic_arrow_forward.takeIf { page < steps - 1 },
        tall = tall,
        modifier = modifier,
    )
}

private const val CHANGED_MILLIS = 600L

@Composable
private fun IngredientsSheet(state: CookUiState, actions: CookActions, rows: List<IngredientRow>, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.recipe_ingredients)) {
        SheetGroups {
            IngredientChecks(rows, state.checkedIngredients, actions.onToggleIngredient)
            SheetGroup(stringResource(R.string.settings_ingredients_in_steps)) {
                ChoicePills(
                    options = IngredientsInSteps.entries.map { stringResource(it.labelRes()) },
                    selectedIndex = state.ingredientsInSteps.ordinal,
                    onSelect = { actions.onIngredientsInStepsChange(IngredientsInSteps.entries[it]) },
                )
            }
        }
    }
}
