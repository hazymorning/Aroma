package app.aroma.feature.cook

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.ShownStep
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.ModeHead
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressLine
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxGap
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.WindowWidth
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

data class CookUiState(
    val recipe: Recipe? = null,
    val steps: List<ShownStep> = emptyList(),
    val scale: Double = 1.0,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val showNextStep: Boolean = true,
    val keepScreenOn: Boolean = true,
    val checkedIngredients: Set<Int> = emptySet(),
    val markedCooked: Boolean = false,
    val markError: AromaError? = null,
    val exactAlarmHint: Boolean = false,
    val error: AromaError? = null,
)

data class CookActions(
    val onClose: () -> Unit = {},
    val onStartTimer: (seconds: Int, label: String) -> Unit = { _, _ -> },
    val onToggleIngredient: (Int) -> Unit = {},
    val onIngredientsInStepsChange: (IngredientsInSteps) -> Unit = {},
    val onToggleTimer: (Long) -> Unit = {},
    val onDismissTimer: (Long) -> Unit = {},
    val onRate: (Int) -> Unit = {},
    val onMarkCooked: () -> Unit = {},
    val onFinished: () -> Unit = {},
    val onAllowExactAlarms: () -> Unit = {},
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
    val timed by remember { derivedStateOf { timers().isNotEmpty() } }
    var showIngredients by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val keys = remember { FocusRequester() }
    LaunchedEffect(keys) { keys.requestFocus() }
    LaunchedEffect(pager.settledPage, steps) {
        if (steps > 0 && pager.settledPage == steps) actions.onFinished()
    }
    // A tap for every step reached, by swipe or button, but none for the step cook mode opens on.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(AromaTheme.colors.background)
            .focusRequester(keys)
            .focusable()
            .turnsSteps(enabled = ready) { turn ->
                val page = (pager.currentPage + turn).coerceIn(0, steps)
                if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) }
            },
    ) {
        val panes = if (twoPanes) Panes.of(maxWidth) else null
        val bar = actionBarInset(tall = true)
        val floating = window.floatingActions
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.pageTop)
                .padding(bottom = if (ready && !floating) bar else 0.dp)
                .wrapContentWidth()
                .widthIn(max = panes?.total ?: if (window.largeSteps) LargeTypeWidth else ReadingWidth),
        ) {
            CookHead(
                hasIngredients = !twoPanes && atStep && rows.isNotEmpty(),
                onClose = actions.onClose,
                onIngredients = { showIngredients = true },
                step = if (window.shortHeight && atStep) stringResource(R.string.cook_step_of, pager.currentPage + 1, steps) else null,
            )
            if (state.error != null) ErrorState(state.error)
            if (ready) {
                StepProgress(pager, steps)
                if (panes != null) {
                    TwoPanes(
                        panes,
                        start = { CookAside(state, actions, rows, boxes.getOrNull(pager.currentPage).orEmpty(), timers, timed) },
                        end = { StepPager(pager, state, actions, boxes = emptyList(), barRoom = bar, Modifier.fillMaxHeight()) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    val barRoom by animateDpAsState(if (floating && !timed) bar else 0.dp, Motion.state(), label = "stepBarRoom")
                    StepPager(pager, state, actions, boxes, barRoom, Modifier.weight(1f))
                    Timers(timers, actions, Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s24))
                    ExactAlarmHint(state.exactAlarmHint, actions.onAllowExactAlarms)
                    AnimatedVisibility(visible = floating && timed, enter = RoomOpens, exit = RoomCloses) {
                        Spacer(Modifier.height(bar))
                    }
                }
            }
        }
        if (ready) BottomActions(pager, steps, actions.onClose, Modifier.align(Alignment.BottomCenter))
    }
    if (showIngredients && !twoPanes) IngredientsSheet(state, actions, rows, onDismiss = { showIngredients = false })
}

/** What each step's box lists, by its place in the recipe. Beside the list of all ingredients, a box repeats only what its step needs. */
private fun CookUiState.ingredientBoxes(rows: List<IngredientRow>, besideList: Boolean): List<Map<Int, IngredientRow>> =
    steps.map { step ->
        when (ingredientsInSteps) {
            IngredientsInSteps.None -> emptyMap()
            IngredientsInSteps.Used -> step.uses.associateWith { rows[it].copy(section = null) }
            IngredientsInSteps.All -> if (besideList) emptyMap() else rows.indices.associateWith { rows[it] }
        }
    }

/** With a keyboard the arrows, space and the page keys turn the steps. */
private fun Modifier.turnsSteps(enabled: Boolean, onTurn: (Int) -> Unit): Modifier =
    onKeyEvent { event ->
        val turn =
            when (event.key) {
                Key.DirectionRight, Key.Spacebar, Key.PageDown -> 1
                Key.DirectionLeft, Key.PageUp -> -1
                else -> 0
            }
        if (turn == 0 || !enabled) return@onKeyEvent false
        if (event.type == KeyEventType.KeyDown) onTurn(turn)
        true
    }

@Composable
private fun StepPager(
    pager: PagerState,
    state: CookUiState,
    actions: CookActions,
    boxes: List<Map<Int, IngredientRow>>,
    barRoom: Dp,
    modifier: Modifier = Modifier,
) {
    HorizontalPager(state = pager, modifier = modifier.fillMaxWidth()) { page ->
        if (page < state.steps.size) {
            StepPage(page, state, actions, boxes.getOrNull(page).orEmpty(), barRoom)
        } else {
            DonePage(state, actions, barRoom)
        }
    }
}

@Composable
private fun CookAside(
    state: CookUiState,
    actions: CookActions,
    rows: List<IngredientRow>,
    box: Map<Int, IngredientRow>,
    timers: () -> List<CookTimerUi>,
    timed: Boolean,
) {
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val underBoxes = timed || state.exactAlarmHint || box.isNotEmpty()
    val listGap by animateDpAsState(if (underBoxes) SectionGap - BoxGap else 0.dp, Motion.state(), label = "ingredientsGap")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = Space.s24, bottom = navigation + EndSpace)) {
        val boxPlace = Modifier.padding(start = PageMargin, end = PageMargin, bottom = BoxGap)
        Timers(timers, actions, boxPlace)
        ExactAlarmHint(state.exactAlarmHint, actions.onAllowExactAlarms)
        AnimatedContent(targetState = box, transitionSpec = { fadeThrough() }, label = "stepIngredients") { shown ->
            if (shown.isNotEmpty()) StepIngredients(state, actions, shown, boxPlace)
        }
        if (rows.isNotEmpty()) {
            SectionTitle(stringResource(R.string.recipe_ingredients), Modifier.padding(top = listGap))
            AllIngredients(state, actions, rows)
        }
    }
}

@Composable
private fun AllIngredients(state: CookUiState, actions: CookActions, rows: List<IngredientRow>) {
    IngredientList(
        rows = rows,
        checked = state.checkedIngredients,
        onToggle = actions.onToggleIngredient,
        modifier = Modifier.padding(horizontal = PageMargin),
        checks = true,
    )
}

@Composable
private fun CookHead(hasIngredients: Boolean, onClose: () -> Unit, onIngredients: () -> Unit, step: String?) {
    ModeHead(stringResource(R.string.cook_close), onClose) {
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) },
            label = "headStep",
            modifier = Modifier.weight(1f),
        ) { name ->
            if (name != null) Text(name, style = AromaTheme.type.barTitle, maxLines = 1)
        }
        AnimatedVisibility(visible = hasIngredients, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            TextAction(stringResource(R.string.recipe_ingredients), onIngredients)
        }
    }
}

@Composable
private fun StepProgress(pager: PagerState, steps: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = Space.s8),
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        repeat(steps) { index ->
            ProgressLine(
                share = { (pager.currentPage + pager.currentPageOffsetFraction - index + 1f).coerceIn(0f, 1f) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BottomActions(pager: PagerState, steps: Int, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val page = pager.currentPage
    BottomActionBar(
        primary = { width ->
            PrimaryButton(
                text =
                    stringResource(
                        when {
                            page >= steps -> R.string.action_close
                            page == steps - 1 -> R.string.action_done
                            else -> R.string.cook_next
                        },
                    ),
                onClick = { if (page >= steps) onClose() else scope.launch { pager.animateScrollToPage(page + 1) } },
                trailingIcon = R.drawable.ic_arrow_forward.takeIf { page < steps - 1 },
                tall = true,
                modifier = width,
            )
        },
        modifier = modifier,
        leading = {
            IconButton(
                icon = R.drawable.ic_arrow_back,
                contentDescription = stringResource(R.string.cook_previous),
                onClick = { scope.launch { pager.animateScrollToPage(page - 1) } },
                enabled = page > 0,
                place = IconButtonPlace.TallBar,
            )
        },
    )
}

@Composable
private fun IngredientsSheet(state: CookUiState, actions: CookActions, rows: List<IngredientRow>, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.recipe_ingredients)) {
        SheetGroups {
            AllIngredients(state, actions, rows)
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
