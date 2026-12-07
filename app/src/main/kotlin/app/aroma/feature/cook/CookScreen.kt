package app.aroma.feature.cook

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.DurationDetector
import app.aroma.core.format.Markdown
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.StepAmount
import app.aroma.core.format.StepMention
import app.aroma.core.format.StyledText
import app.aroma.core.format.ingredientsByStep
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.BoxHeader
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.INGREDIENT_TAG
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RatingStars
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.StepTexts
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.breakable
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.figuresCentredInLine
import app.aroma.ui.components.formatClock
import app.aroma.ui.components.formatDuration
import app.aroma.ui.components.inViewAboveBar
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.components.rememberStepTexts
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxGap
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.WindowWidth
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** [totalSeconds] is the original duration. */
data class CookTimerUi(
    val id: Long,
    val label: String,
    val remainingSeconds: Long,
    val isRunning: Boolean,
    val totalSeconds: Long = remainingSeconds,
) {
    val isFinished: Boolean get() = remainingSeconds <= 0

    /** Fraction remaining, from 1 at start to 0. */
    val left: Float get() = if (totalSeconds > 0) (remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f) else 0f
}

data class CookUiState(
    val recipe: Recipe? = null,
    val scale: Double = 1.0,
    val timers: List<CookTimerUi> = emptyList(),
    /** The user's own rating, not the recipe's average. */
    val userRating: Double? = null,
    val ratedHere: Boolean = false,
    val markedCooked: Boolean = false,
    val markFailed: Boolean = false,
    val exactAlarmHint: Boolean = false,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val amountsInSteps: Boolean = false,
    val showNextStep: Boolean = true,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val checkedIngredients: Set<Int> = emptySet(),
    val isLoading: Boolean = true,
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

/** Step bar segment height, and a duration link's underline. */
private val ProgressHeight = 3.dp
private val LinkUnderline = 1.dp

/** Large enough to hit with a thumb. */
private val DoneStarSize = 32.dp

private val DonePhotoSize = 112.dp

private const val NEXT_LINES = 2

/** With the larger type, a line still holds about as many words as at the reading width. */
private val LargeTypeWidth = 640.dp

/** One step per page in large type, readable at arm's length, followed by a done page. */
@Composable
fun CookScreen(state: CookUiState, actions: CookActions, modifier: Modifier = Modifier, initialPage: Int = 0) {
    val steps = state.recipe?.steps.orEmpty()
    val pager = rememberPagerState(initialPage = initialPage) { steps.size + 1 }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pager.settledPage, steps.size) {
        if (steps.isNotEmpty() && pager.settledPage == steps.size) actions.onFinished()
    }
    // Haptic tick on every page change, swiped or tapped; drop(1) skips the initial page.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }
    val startTimer: (Int, String) -> Unit = { seconds, label ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.onStartTimer(seconds, label)
    }
    var showIngredients by rememberSaveable { mutableStateOf(false) }
    val locale = currentLocale()
    val rows = rememberIngredientRows(state.recipe, state.scale, state.measures)
    // Checked state is keyed by recipe position so it matches wherever an ingredient shows.
    val byStep = remember(state.recipe, locale) { state.recipe?.ingredientsByStep(locale).orEmpty() }
    val texts = rememberStepTexts(state.recipe, state.scale, state.measures, state.amountsInSteps)
    // Skip the boxes when no step names an ingredient, since each would be empty.
    val showsIngredients =
        rows.isNotEmpty() &&
            when (state.ingredientsInSteps) {
                IngredientsInSteps.None -> false
                IngredientsInSteps.Used -> byStep.any { it.isNotEmpty() }
                IngredientsInSteps.All -> true
            }
    val window = LocalWindowLayout.current
    // Timers and ingredients stand beside the step from 840 dp, and on any window held sideways, where under the
    // step they would leave it no room.
    val twoPanes = window.twoPanes || (window.shortHeight && window.width >= WindowWidth.Medium)
    // A tablet stands further off than a phone in the hand, so it sets the step larger.
    val largeType = window.width >= WindowWidth.Medium && !window.shortHeight
    // A short window keeps its height for the step: the head names the step instead of its large number.
    val short = window.shortHeight
    val ready = state.error == null && !state.isLoading
    // With a keyboard the arrows, space and the page keys turn the steps; Esc leaves, as Back does.
    val keys = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(keys) { keys.requestFocus() }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(AromaTheme.colors.background)
            .focusRequester(keys)
            .focusable()
            .onKeyEvent { event ->
                val turn =
                    when (event.key) {
                        Key.DirectionRight, Key.Spacebar, Key.PageDown -> 1
                        Key.DirectionLeft, Key.PageUp -> -1
                        else -> 0
                    }
                if (turn == 0 || !ready) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    val page = (pager.currentPage + turn).coerceIn(0, steps.size)
                    if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) }
                }
                true
            },
    ) {
        val panes = if (twoPanes) Panes.of(maxWidth) else null
        val columnWidth = panes?.total ?: if (largeType) LargeTypeWidth else ReadingWidth
        val stepName = stringResource(R.string.cook_step_of, pager.currentPage + 1, steps.size)
        // The page ends above a docked bar. A floating one stands in a corner, so the step runs on beneath it.
        val bar = actionBarInset(tall = true)
        val floating = window.floatingActions
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.pageTop)
                .padding(bottom = if (ready && !floating) bar else 0.dp)
                .wrapContentWidth()
                .widthIn(max = columnWidth),
        ) {
            TopBar(
                // Beside the step the ingredients are in view, and the finished page has nothing left to look up.
                hasIngredients = panes == null && rows.isNotEmpty() && pager.currentPage < steps.size,
                onClose = actions.onClose,
                onIngredients = { showIngredients = true },
                step = stepName.takeIf { short && ready && pager.currentPage < steps.size },
            )
            when {
                state.error != null -> {
                    ErrorState(state.error)
                }

                state.isLoading -> {
                    Spacer(Modifier.weight(1f))
                }

                panes != null -> {
                    StepProgress(pager, steps.size)
                    TwoPanes(
                        panes,
                        start = {
                            // What the step in view uses; with all of them in the steps, the list below shows them.
                            val page = pager.currentPage
                            val used =
                                if (showsIngredients && state.ingredientsInSteps == IngredientsInSteps.Used && page < steps.size) {
                                    stepIngredients(rows, byStep.getOrNull(page).orEmpty(), state.ingredientsInSteps)
                                } else {
                                    null
                                }
                            CookAside(state, actions, rows, used)
                        },
                        end = {
                            StepPager(
                                pager,
                                state,
                                actions,
                                texts,
                                StepBoxes(rows, byStep, shown = false),
                                largeType = largeType,
                                tall = !short,
                                onStartTimer = startTimer,
                                barRoom = bar,
                                modifier = Modifier.fillMaxHeight(),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                else -> {
                    // Running timers stand above a floating bar, and the step ends above them.
                    val timed = state.timers.isNotEmpty()
                    val barRoom by animateDpAsState(if (floating && !timed) bar else 0.dp, Motion.state(), label = "stepBarRoom")
                    StepProgress(pager, steps.size)
                    StepPager(
                        pager,
                        state,
                        actions,
                        texts,
                        StepBoxes(rows, byStep, shown = showsIngredients),
                        largeType = largeType,
                        tall = !short,
                        onStartTimer = startTimer,
                        barRoom = barRoom,
                        modifier = Modifier.weight(1f),
                    )
                    Timers(state.timers, actions, Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s24))
                    AnimatedVisibility(visible = state.exactAlarmHint, enter = RoomOpens, exit = RoomCloses) {
                        ExactAlarmHint(actions.onAllowExactAlarms)
                    }
                    AnimatedVisibility(visible = floating && timed, enter = RoomOpens, exit = RoomCloses) {
                        Spacer(Modifier.height(bar))
                    }
                }
            }
        }
        if (ready) BottomActions(pager, steps.size, actions.onClose, Modifier.align(Alignment.BottomCenter))
    }
    // Beside the step the list is on the page; the sheet comes back if the window narrows again.
    if (showIngredients && !twoPanes) {
        IngredientsSheet(
            rows = rows,
            checked = state.checkedIngredients,
            onToggle = actions.onToggleIngredient,
            inSteps = state.ingredientsInSteps,
            onInStepsChange = actions.onIngredientsInStepsChange,
            onDismiss = { showIngredients = false },
        )
    }
}

/** The ingredient [rows] and which of them each step uses, [shown] in a box under each step. */
private class StepBoxes(val rows: List<IngredientRow>, val byStep: List<List<Int>>, val shown: Boolean)

/**
 * The steps, one per page, then the done page; only a [tall] window has room for the step's number and the photo.
 * Each page keeps [barRoom] free at its foot for a floating bar it runs on beneath.
 */
@Composable
private fun StepPager(
    pager: PagerState,
    state: CookUiState,
    actions: CookActions,
    texts: StepTexts,
    boxes: StepBoxes,
    largeType: Boolean,
    tall: Boolean,
    onStartTimer: (Int, String) -> Unit,
    barRoom: Dp,
    modifier: Modifier = Modifier,
) {
    val steps = state.recipe?.steps.orEmpty()
    HorizontalPager(state = pager, modifier = modifier.fillMaxWidth()) { page ->
        if (page < steps.size) {
            StepPage(
                index = page,
                count = steps.size,
                step = steps[page],
                text = texts.textOf(page, steps[page]),
                amounts = texts.amountsOf(page),
                mentions = texts.mentionsOf(page),
                next = if (state.showNextStep) steps.getOrNull(page + 1) else null,
                onStartTimer = onStartTimer,
                ingredients =
                    if (boxes.shown) {
                        remember(boxes.rows, boxes.byStep, page, state.ingredientsInSteps) {
                            stepIngredients(boxes.rows, boxes.byStep.getOrNull(page).orEmpty(), state.ingredientsInSteps)
                        }
                    } else {
                        null
                    },
                checked = state.checkedIngredients,
                onToggle = actions.onToggleIngredient,
                largeType = largeType,
                numbered = tall,
                barRoom = barRoom,
            )
        } else {
            DonePage(state, actions, photo = tall, barRoom = barRoom)
        }
    }
}

/**
 * Beside the step: the running timers, what the step in view uses ([used]), and every ingredient to tick off.
 * They stay in view while the steps change.
 */
@Composable
private fun CookAside(
    state: CookUiState,
    actions: CookActions,
    rows: List<IngredientRow>,
    used: StepIngredients?,
    modifier: Modifier = Modifier,
) {
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val step = used?.takeIf { it.rows.isNotEmpty() }
    // Boxes stand 12 apart, and the list a section's distance below the last of them.
    val boxes = state.timers.isNotEmpty() || state.exactAlarmHint || step != null
    val listGap by animateDpAsState(if (boxes) SectionGap - BoxGap else 0.dp, Motion.state(), label = "ingredientsGap")
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = Space.s24, bottom = navigation + EndSpace),
    ) {
        Timers(state.timers, actions, Modifier.padding(start = PageMargin, end = PageMargin, bottom = BoxGap))
        AnimatedVisibility(visible = state.exactAlarmHint, enter = RoomOpens, exit = RoomCloses) {
            ExactAlarmHint(actions.onAllowExactAlarms)
        }
        // The box changes with the step, fading over to the next step's ingredients.
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) { _, _ -> Motion.state() }
            },
            label = "stepIngredients",
        ) { shown ->
            if (shown != null) {
                StepIngredientsBox(
                    shown,
                    state.checkedIngredients,
                    actions.onToggleIngredient,
                    Modifier.padding(start = PageMargin, end = PageMargin, bottom = BoxGap),
                )
            }
        }
        if (rows.isNotEmpty()) {
            SectionTitle(stringResource(R.string.recipe_ingredients), Modifier.padding(top = listGap, bottom = SectionTitleGap))
            IngredientList(
                rows,
                Modifier.padding(horizontal = PageMargin),
                state.checkedIngredients,
                actions.onToggleIngredient,
                checks = true,
            )
        }
    }
}

/** Deliberately bare, so the step stays the focus; it names the [step] where the page has no room for its number. */
@Composable
private fun TopBar(hasIngredients: Boolean, onClose: () -> Unit, onIngredients: () -> Unit, step: String? = null) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TopBarHeight)
                .padding(start = PageMargin - IconButtonReach, end = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(R.drawable.ic_close, stringResource(R.string.cook_close), onClose)
        // As the steps change, the old name fades out before the new one fades in.
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) },
            label = "headStep",
            modifier =
                Modifier
                    .weight(1f)
                    .padding(start = Space.s4),
        ) { name ->
            if (name != null) Text(name, style = AromaTheme.type.barTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(visible = hasIngredients, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            TextAction(stringResource(R.string.recipe_ingredients), onIngredients)
        }
    }
}

/** One segment per step; the next segment fills continuously as the pager moves toward it. */
@Composable
private fun StepProgress(pager: PagerState, steps: Int) {
    val colors = AromaTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, top = Space.s8)
                .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        repeat(steps) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(ProgressHeight)
                    .clip(CircleShape)
                    .background(colors.surfacePressed)
                    .drawBehind {
                        // Read the pager position in the draw phase to avoid recomposing on every scroll frame.
                        val position = pager.currentPage + pager.currentPageOffsetFraction
                        val fill = (position - index + 1f).coerceIn(0f, 1f)
                        if (fill > 0f) drawRect(colors.accent, size = size.copy(width = size.width * fill))
                    },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepPage(
    index: Int,
    count: Int,
    step: Step,
    text: StyledText,
    amounts: List<StepAmount>,
    mentions: List<StepMention>,
    next: Step?,
    onStartTimer: (Int, String) -> Unit,
    ingredients: StepIngredients?,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    largeType: Boolean,
    numbered: Boolean,
    barRoom: Dp,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val stepLabel = stringResource(R.string.cook_step_of, index + 1, count)
    val durations =
        remember(step) {
            (DurationDetector.detect(step.text).map { it.seconds } + listOfNotNull(step.durationSeconds?.takeIf { it > 0 })).distinct()
        }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .inViewAboveBar(barRoom)
            .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = barRoom + EndSpace),
    ) {
        if (numbered) {
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = stepLabel }) {
                Text((index + 1).toString(), style = AromaTheme.type.numeralLarge, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(Space.s8))
                Text(stringResource(R.string.cook_of_count, count), style = AromaTheme.type.meta, modifier = Modifier.alignByBaseline())
            }
            Spacer(Modifier.height(Space.s16))
        }
        if (!step.title.isNullOrBlank()) {
            Text(step.title, style = AromaTheme.type.label, modifier = Modifier.padding(bottom = EyebrowGap))
        }
        StepText(
            rememberStepText(
                text,
                amounts,
                onDuration = { onStartTimer(it.seconds, stepLabel) },
                mentions = mentions,
                checked = checked,
                onIngredient = onToggle,
            ),
            style = if (largeType) AromaTheme.type.cookStepLarge else AromaTheme.type.cookStep,
        )
        if (durations.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = Space.s16),
                horizontalArrangement = Arrangement.spacedBy(Space.s8),
            ) {
                durations.forEach { seconds ->
                    SecondaryButton(
                        text = stringResource(R.string.cook_start_timer, resources.formatDuration(seconds)),
                        onClick = { onStartTimer(seconds, stepLabel) },
                        icon = R.drawable.ic_timer,
                        compact = true,
                    )
                }
            }
        }
        if (ingredients != null && ingredients.rows.isNotEmpty()) {
            StepIngredientsBox(ingredients, checked, onToggle, Modifier.padding(top = Space.s24))
        }
        if (next != null) NextStep(next, Modifier.padding(top = Space.s24))
    }
}

@Composable
private fun StepIngredientsBox(ingredients: StepIngredients, checked: Set<Int>, onToggle: (Int) -> Unit, modifier: Modifier = Modifier) {
    val count = ingredients.rows.size
    val used = ingredients.indexes.count { it in checked }
    TonalBox(modifier) {
        BoxHeader(
            title = stringResource(if (ingredients.all) R.string.cook_all_ingredients else R.string.cook_for_this_step),
            meta = stringResource(R.string.cook_ticked_of, used, count),
        )
        IngredientList(
            rows = ingredients.rows,
            checked = ingredients.indexes.indices.filterTo(mutableSetOf()) { ingredients.indexes[it] in checked },
            onToggle = { onToggle(ingredients.indexes[it]) },
            checks = true,
            modifier = Modifier.padding(top = Space.s4),
        )
    }
}

@Composable
private fun NextStep(next: Step, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(stringResource(R.string.cook_next_step), style = AromaTheme.type.label, color = AromaTheme.colors.inkSecondary)
        Spacer(Modifier.height(EyebrowGap))
        Text(
            text = remember(next) { Markdown.parse(next.title?.let { "$it. ${next.text}" } ?: next.text).text },
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            maxLines = NEXT_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Link underlines are drawn by hand, since a text decoration would be as heavy as the large type. */
@Composable
private fun StepText(text: AnnotatedString, style: TextStyle) {
    val linkColor = AromaTheme.colors.accent
    val styled =
        remember(text, linkColor) {
            val quiet = TextLinkStyles(SpanStyle(color = linkColor))
            text
                .mapAnnotations { range ->
                    when (val link = range.item) {
                        // Ingredient links keep their own style, which fades once ticked off.
                        is LinkAnnotation.Clickable if link.tag == INGREDIENT_TAG -> range

                        is LinkAnnotation.Clickable -> AnnotatedString.Range(link.copy(styles = quiet), range.start, range.end)

                        is LinkAnnotation.Url -> AnnotatedString.Range(link.copy(styles = quiet), range.start, range.end)

                        else -> range
                    }
                }.breakable()
        }
    val links =
        remember(styled) {
            styled.getLinkAnnotations(0, styled.length).filterNot { (it.item as? LinkAnnotation.Clickable)?.tag == INGREDIENT_TAG }
        }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = styled,
        style = style,
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind { layout?.let { drawUnderlines(it, links, linkColor.copy(alpha = 0.5f)) } },
    )
}

private fun DrawScope.drawUnderlines(layout: TextLayoutResult, links: List<AnnotatedString.Range<LinkAnnotation>>, color: Color) {
    val below = Space.s4.toPx()
    val stroke = LinkUnderline.toPx()
    links.forEach { link ->
        for (line in layout.getLineForOffset(link.start)..layout.getLineForOffset(link.end - 1)) {
            val start = maxOf(link.start, layout.getLineStart(line))
            val end = minOf(link.end, layout.getLineEnd(line, visibleEnd = true))
            if (end <= start) continue
            val y = layout.getLineBaseline(line) + below
            drawLine(color, Offset(layout.getBoundingBox(start).left, y), Offset(layout.getBoundingBox(end - 1).right, y), stroke)
        }
    }
}

/** The app's only centred page, set slightly above the middle where the eye rests; a short window leaves out the [photo]. */
@Composable
private fun DonePage(state: CookUiState, actions: CookActions, photo: Boolean, barRoom: Dp) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .inViewAboveBar(barRoom)
            .padding(start = PageMargin, end = PageMargin, top = Space.s32, bottom = Space.s32 + barRoom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        if (photo) {
            RecipeImage(
                image = state.recipe?.photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier = Modifier.size(DonePhotoSize),
            )
            Spacer(Modifier.height(Space.s32))
        }
        Text(text = stringResource(R.string.cook_finished_title), style = AromaTheme.type.display, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.s12))
        Text(
            text = stringResource(R.string.cook_rate_question),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            textAlign = TextAlign.Center,
        )
        // Gaps are measured to the star glyphs, not their larger touch targets.
        Spacer(Modifier.height(Space.s16 - ratingTouchInset(DoneStarSize)))
        RatingStars(state.userRating, starSize = DoneStarSize, onRate = actions.onRate, clearable = true)
        Spacer(Modifier.height(Space.s32 - ratingTouchInset(DoneStarSize)))
        MarkCooked(state.markedCooked, state.markFailed, actions.onMarkCooked)
        Spacer(Modifier.weight(2f))
    }
}

@Composable
private fun MarkCooked(marked: Boolean, failed: Boolean, onMark: () -> Unit) {
    AnimatedContent(
        targetState = marked,
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.state()) },
        contentAlignment = Alignment.Center,
        label = "markCooked",
    ) { done ->
        if (done) {
            Row(
                modifier =
                    Modifier
                        .heightIn(min = TouchTarget)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = AromaTheme.colors.accent,
                    modifier = Modifier.size(Glyph.control),
                )
                Spacer(Modifier.width(Space.s8))
                Text(stringResource(R.string.cook_marked), style = AromaTheme.type.label)
            }
        } else {
            SecondaryButton(stringResource(R.string.cook_mark_cooked), onMark, icon = R.drawable.ic_check)
        }
    }
    if (failed && !marked) {
        Text(
            text = stringResource(R.string.cook_mark_failed),
            style = AromaTheme.type.bodySmall,
            color = AromaTheme.colors.error,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .padding(top = Space.s8)
                    .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Lives outside the pager so timers stay visible while the steps change; [modifier] sets the box's place. */
@Composable
private fun Timers(timers: List<CookTimerUi>, actions: CookActions, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = timers.isNotEmpty(), enter = RoomOpens, exit = RoomCloses) {
        TonalBox(modifier, contentPadding = PaddingValues()) {
            // Indexes travel with the rows, so a row animating out keeps its separator.
            RowsInMotion(timers.withIndex().toList(), key = { it.value.id }) { (index, timer) ->
                Column {
                    if (index > 0) Separator(start = BoxPadding + Glyph.control + Space.s12)
                    TimerRow(timer, onToggle = { actions.onToggleTimer(timer.id) }, onDismiss = { actions.onDismissTimer(timer.id) })
                }
            }
        }
    }
}

@Composable
private fun TimerRow(timer: CookTimerUi, onToggle: () -> Unit, onDismiss: () -> Unit) {
    val colors = AromaTheme.colors
    val finished = timer.isFinished
    val pulse = if (finished) finishedPulse() else null
    val timeColor by animateColorAsState(
        when {
            finished -> colors.accent
            timer.isRunning -> colors.ink
            else -> colors.inkSecondary
        },
        Motion.state(),
        label = "timerTime",
    )
    // The buttons' circles keep the box's padding to its edges, as the dial does.
    val buttonEdge = BoxPadding - IconButtonReach
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = BoxPadding, end = buttonEdge, top = buttonEdge, bottom = buttonEdge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimerDial(timer, breath = { pulse?.value ?: 1f })
        Spacer(Modifier.width(Space.s12))
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = pulse?.value ?: 1f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = timer.label,
                style = AromaTheme.type.meta,
                color = if (finished) colors.accent else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Keyed on finished, so the seconds update in place and only "Fertig" fades in.
            AnimatedContent(
                targetState = finished,
                transitionSpec = {
                    fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) { _, _ -> Motion.state() }
                },
                contentAlignment = Alignment.CenterEnd,
                label = "timerTime",
            ) { done ->
                Text(
                    text = if (done) stringResource(R.string.cook_timer_done) else formatClock(timer.remainingSeconds),
                    style = AromaTheme.type.numeral,
                    color = timeColor,
                    maxLines = 1,
                    // On the middle of the buttons beside it, by its digits rather than its line.
                    modifier = Modifier.figuresCentredInLine(AromaTheme.type.numeral.fontSize),
                )
            }
        }
        // 20 from the button's circle, more than the buttons stand apart, so the time does not read as one of them.
        Spacer(Modifier.width(Space.s20 - IconButtonReach))
        // A finished timer has nothing to pause, so the button collapses.
        AnimatedVisibility(
            visible = !finished,
            enter = fadeIn(Motion.state()) + expandHorizontally(Motion.state()),
            exit = fadeOut(Motion.edge()) + shrinkHorizontally(Motion.state()),
        ) {
            IconButton(
                icon = if (timer.isRunning) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                contentDescription = stringResource(if (timer.isRunning) R.string.cook_timer_pause else R.string.cook_timer_resume),
                onClick = onToggle,
            )
        }
        IconButton(R.drawable.ic_close, stringResource(R.string.cook_timer_stop), onDismiss)
    }
}

/** Remaining-time ring that sweeps smoothly between seconds; a finished timer shows a full, pulsing ring. */
@Composable
private fun TimerDial(timer: CookTimerUi, breath: () -> Float, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    // Linear one-second tweens keep the sweep steady instead of easing into each second.
    val left by animateFloatAsState(
        if (timer.isFinished) 1f else timer.left,
        if (timer.isRunning) tween(SECOND, easing = LinearEasing) else Motion.state(),
        label = "timerLeft",
    )
    val arc by animateColorAsState(
        if (timer.isRunning ||
            timer.isFinished
        ) {
            colors.accent
        } else {
            colors.inkSecondary
        },
        Motion.state(),
        label = "timerArc",
    )
    Spacer(
        modifier
            .size(Glyph.control)
            .graphicsLayer { alpha = breath() }
            .drawBehind {
                val stroke = DialStroke.toPx()
                val inset = stroke / 2
                val ring = Size(size.width - stroke, size.height - stroke)
                drawArc(colors.surfacePressed, 0f, FULL_TURN, useCenter = false, Offset(inset, inset), ring, style = Stroke(stroke))
                if (left > 0f) {
                    drawArc(
                        arc,
                        startAngle = -QUARTER_TURN,
                        sweepAngle = FULL_TURN * left,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = ring,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            },
    )
}

private val DialStroke = 2.dp
private const val FULL_TURN = 360f
private const val QUARTER_TURN = 90f

private const val SECOND = 1000

/** Slow pulse so a finished timer catches the eye from across the kitchen. */
@Composable
private fun finishedPulse(): State<Float> =
    rememberInfiniteTransition(label = "timerDone").animateFloat(
        initialValue = 1f,
        targetValue = PULSE_LOW,
        animationSpec = infiniteRepeatable(tween(Motion.PULSE / 2), RepeatMode.Reverse),
        label = "timerPulse",
    )

private const val PULSE_LOW = 0.55f

@Composable
private fun ExactAlarmHint(onAllow: () -> Unit) {
    EmptyState(
        text = stringResource(R.string.cook_exact_alarm_hint),
        actionLabel = stringResource(R.string.cook_exact_alarm_allow),
        onAction = onAllow,
        modifier = Modifier.padding(bottom = Space.s8),
    )
}

/** Tall 56 dp targets for kitchen use; the main button reads "Done" on the last step and "Close" after. */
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

/** Shares checked state with the steps, and sets how ingredients show under each step. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IngredientsSheet(
    rows: List<IngredientRow>,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    inSteps: IngredientsInSteps,
    onInStepsChange: (IngredientsInSteps) -> Unit,
    onDismiss: () -> Unit,
) {
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.recipe_ingredients)) {
        SheetGroups {
            IngredientList(rows, Modifier.padding(horizontal = PageMargin), checked, onToggle, checks = true)
            SheetGroup(stringResource(R.string.settings_ingredients_in_steps)) {
                ChoicePills(
                    options = IngredientsInSteps.entries.map { stringResource(it.labelRes()) },
                    selectedIndex = inSteps.ordinal,
                    onSelect = { onInStepsChange(IngredientsInSteps.entries[it]) },
                )
            }
        }
    }
}
