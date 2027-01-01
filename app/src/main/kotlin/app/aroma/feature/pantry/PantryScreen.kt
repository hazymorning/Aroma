package app.aroma.feature.pantry

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Staple
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.ButtonHeight
import app.aroma.ui.components.DishFan
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.NothingFound
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PillHeight
import app.aroma.ui.components.Pills
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ResetAction
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.WaysToAdd
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.breakable
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.goneAtHead
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.onFirstLine
import app.aroma.ui.components.openNavigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.launch

/** The user has a [chosen] food at home. */
data class OfferedFood(val name: String, val chosen: Boolean)

/**
 * [isGathering] until all recipes are [read], since only then the foods they use most are known. What the recipes [onList]
 * lack is on the shopping list.
 */
data class PantryUiState(
    val have: List<String> = emptyList(),
    val query: String = "",
    val foods: List<OfferedFood> = emptyList(),
    val isTypedStaple: Boolean = false,
    val isGathering: Boolean = false,
    val meals: List<Meal> = emptyList(),
    val meal: Meal? = null,
    val matches: List<PantryMatch> = emptyList(),
    val onList: Set<String> = emptySet(),
    val staples: Set<Staple> = Staple.DEFAULT,
    val read: Int = 0,
    val total: Int = 0,
    val isLoaded: Boolean = false,
) {
    val isReading: Boolean get() = read < total
    val hasNoRecipes: Boolean get() = isLoaded && total == 0
    val hasAnswer: Boolean get() = have.isNotEmpty() && (matches.isNotEmpty() || isReading)
    val severalMeals: Boolean get() = meals.size > 1
}

data class PantryActions(
    val onBack: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClear: () -> Unit = {},
    val onChooseMeal: (Meal?) -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onBuy: (RecipeSummary) -> Unit = {},
    val onToggleStaple: (Staple) -> Unit = {},
    val onResetStaples: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
)

/**
 * First the shelf with the foods, then the recipes they are enough for. Large windows show both side by side, and so does
 * a phone held sideways, with the search in the row of the title.
 */
@Composable
internal fun PantryScreen(state: PantryUiState, actions: PantryActions, snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    var choosingStaples by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // Without an answer and while something is typed the shelf is open. Otherwise only a tap opens or closes it.
    LaunchedEffect(state.isLoaded, state.hasAnswer, state.query.isBlank()) {
        when {
            !state.isLoaded -> Unit
            !state.hasAnswer || state.query.isNotBlank() -> opened = true
            opened == null -> opened = false
        }
    }
    val onShelf = opened ?: !state.hasAnswer
    val list = rememberLazyListState()
    val besideList = rememberLazyListState()
    StartAtTop(besideList, state)
    val header = rememberHeaderState(list)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val topBar = topBarInset()
    val chooseStaples = { choosingStaples = true }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val window = LocalWindowLayout.current
        val low = window.shortHeight
        val sideBySide = window.twoPanes || (low && maxWidth >= LowPanesFrom)
        val panes = if (sideBySide && !state.hasNoRecipes) Panes.of(maxWidth) else null
        val barShown = panes == null && onShelf && state.isLoaded && state.have.isNotEmpty() && state.query.isBlank()
        val head: @Composable () -> Unit = {
            Head(state, actions, header, large = !low, onShelf = panes != null || onShelf, answered = panes != null || !onShelf) {
                opened = true
            }
        }
        val top = if (low) topBar + Space.s8 else 0.dp
        val foot = if (barShown) actionBarInset() else openNavigationInset()
        val lift by animateDpAsState(foot + if (barShown) Space.s8 else Space.s16, Motion.state(), label = "messageLift")
        GlassPage(
            bars = {
                TopBar(
                    title = stringResource(R.string.pantry_title),
                    titleShown = low || header.collapsed,
                    state = header,
                    columnWidth = panes?.total ?: ReadingWidth,
                    onBack = actions.onBack,
                ) {
                    if (low && panes != null) {
                        FoodField(state, actions, Modifier.padding(start = Space.s16).width(panes.end - PageMargin * 2))
                    }
                }
                ShelfBar(
                    state = state,
                    visible = barShown,
                    onShow = {
                        focus.clearFocus()
                        opened = false
                        scope.launch { list.animateScrollToItem(0) }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                AromaSnackbarHost(
                    snackbar,
                    Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, -lift.roundToPx()) },
                )
            },
            modifier = Modifier.imePadding(),
            foot = foot,
        ) {
            if (panes == null) {
                val shelf = remember(state.isLoaded) { MutableTransitionState(onShelf) }.apply { targetState = onShelf }
                PantryList(list, top, bottom = foot + EndSpace) {
                    item(key = "head") { Box(Modifier.pageColumn()) { head() } }
                    if (state.hasNoRecipes) {
                        item(key = "none") { NoRecipes(actions.onAddRecipe, Modifier.pageColumn()) }
                    } else if (state.isLoaded) {
                        item(key = "shelf") {
                            AnimatedVisibility(shelf, enter = ShelfOpens, exit = ShelfCloses) {
                                val inView = Modifier.clearOfBars(foot)
                                Shelf(state, actions, searches = true, chooseStaples, Modifier.pageColumn().then(inView))
                            }
                        }
                        if (!onShelf) answer(state, actions, glides = shelf.isIdle)
                    }
                }
            } else {
                TwoPanes(
                    panes,
                    start = {
                        PantryList(list, top, bottom = foot + EndSpace) {
                            item(key = "head") { head() }
                            if (state.isLoaded) {
                                item(key = "shelf") {
                                    val inView = Modifier.clearOfBars(foot)
                                    Shelf(state, actions, searches = !low, chooseStaples, inView)
                                }
                            }
                        }
                    },
                    end = {
                        val titleTop = topBar + Space.s8
                        val firstLine = Modifier.paddingFromBaseline(top = baselineBeside(low))
                        PantryList(besideList, top = if (low) top else titleTop, bottom = foot + EndSpace) {
                            when {
                                !state.isLoaded -> Unit
                                state.have.isEmpty() -> note(R.string.pantry_beside)
                                state.hasAnswer -> answer(state, actions, glides = true, panes, firstLine)
                                else -> note(R.string.pantry_none)
                            }
                        }
                    },
                )
            }
        }
    }
    if (choosingStaples) StaplesSheet(state.staples, actions, onDismiss = { choosingStaples = false })
}

/** From this width on a low window shows both sides too. A button below the shelf would take a fourth of its height. */
private val LowPanesFrom = 600.dp

/**
 * Other foods bring a new answer, which starts at its top. On its own the [list] would stay with the recipe that stood
 * first, and what comes before it now would be out of sight.
 */
@Composable
private fun StartAtTop(list: LazyListState, state: PantryUiState) {
    var have by rememberSaveable { mutableStateOf(state.have) }
    if (state.isLoaded) {
        SideEffect {
            if (have != state.have || list.scrolledBeneath() == 0f) list.requestScrollToItem(0)
            have = state.have
        }
    }
}

private val ShelfOpens = expandVertically(Motion.state(), expandFrom = Alignment.Top) + fadeIn(Motion.after())
private val ShelfCloses = shrinkVertically(Motion.state(), shrinkTowards = Alignment.Top) + fadeOut(Motion.edge())

/** The baseline of the title, or in a low window that of the chosen foods, which stand in the middle of their line. */
@Composable
private fun baselineBeside(low: Boolean): Dp {
    val line = lineOf(if (low) AromaTheme.type.strong else AromaTheme.type.display)
    return with(LocalDensity.current) {
        val above = if (low) (PillHeight - line.size.height.toDp()).coerceAtLeast(0.dp) / 2 else 0.dp
        above + line.firstBaseline.toDp()
    }
}

@Composable
private fun lineOf(style: TextStyle): TextLayoutResult {
    val measurer = rememberTextMeasurer()
    return remember(measurer, style) { measurer.measure("A", style) }
}

@Composable
private fun PantryList(state: LazyListState, top: Dp, bottom: Dp, content: LazyListScope.() -> Unit) {
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().goneAtHead(state::scrolledBeneath),
        contentPadding = PaddingValues(top = top, bottom = bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** The title, and below it one line that says what to do, what happens or what is chosen. */
@Composable
private fun Head(
    state: PantryUiState,
    actions: PantryActions,
    header: HeaderState,
    large: Boolean,
    onShelf: Boolean,
    answered: Boolean,
    onOpenShelf: () -> Unit,
) {
    val line: @Composable () -> Unit = { HeadLine(state, onShelf, answered, actions.onClear, onOpenShelf) }
    if (large) {
        LargeHeader(
            title = stringResource(R.string.pantry_title),
            state = header,
            belowBar = true,
            subtitle = line.takeUnless { state.hasNoRecipes },
        )
    } else if (!state.hasNoRecipes) {
        val beside = onShelf && answered
        // Beside the answer it stands on the line of the kinds of meal.
        Box(
            Modifier.clearOfBars(foot = 0.dp).padding(horizontal = PageMargin).heightIn(min = if (beside) PillHeight else 0.dp),
            contentAlignment = Alignment.CenterStart,
        ) { line() }
    }
}

private enum class Line { None, Reading, Start, Chosen }

/** What it says changes, but not its height, so that nothing below moves while foods are chosen. */
@Composable
private fun HeadLine(
    state: PantryUiState,
    onShelf: Boolean,
    answered: Boolean,
    onClear: () -> Unit,
    onOpenShelf: () -> Unit,
) {
    val lineHeight = with(LocalDensity.current) { lineOf(AromaTheme.type.strong).size.height.toDp() }
    val line =
        when {
            !state.isLoaded -> Line.None
            state.have.isNotEmpty() -> Line.Chosen
            state.isGathering -> Line.Reading
            else -> Line.Start
        }
    Box(Modifier.fillMaxWidth().heightIn(min = lineHeight), contentAlignment = Alignment.CenterStart) {
        AnimatedContent(
            targetState = line to state,
            contentKey = { it.first },
            transitionSpec = { fadeThrough() },
            contentAlignment = Alignment.CenterStart,
            label = "headLine",
        ) { (shown, page) ->
            when (shown) {
                Line.None -> Unit
                Line.Reading -> Text(readingLine(page), AromaTheme.type.subtitle)
                Line.Start -> Text(stringResource(R.string.pantry_start), AromaTheme.type.subtitle)
                Line.Chosen -> ChosenFoods(page, onShelf, answered, onClear, onOpenShelf)
            }
        }
    }
}

/** With the answer in view, a change of the foods or of the kind of meal is read out with the number of recipes. */
@Composable
private fun ChosenFoods(
    state: PantryUiState,
    onShelf: Boolean,
    answered: Boolean,
    onClear: () -> Unit,
    onOpenShelf: () -> Unit,
) {
    val foods = state.have.joinToString(", ")
    val count = pluralStringResource(R.plurals.recipe_count, state.matches.size, state.matches.size)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
        FoodNames(
            foods = state.have,
            lines = if (onShelf) 1 else 2,
            modifier =
                Modifier.weight(1f).clearAndSetSemantics {
                    heading()
                    if (answered && state.matches.isNotEmpty()) {
                        contentDescription = "$foods, $count"
                        liveRegion = LiveRegionMode.Polite
                    } else {
                        contentDescription = foods
                    }
                },
        )
        AnimatedContent(
            onShelf,
            // One dp lower, it stands on the baseline of the names.
            Modifier.onFirstLine(AromaTheme.type.strong).offset(y = 1.dp),
            transitionSpec = { fadeThrough() },
            label = "headAction",
        ) { shelf ->
            if (shelf) {
                TextAction(stringResource(R.string.action_clear), onClear)
            } else {
                TextAction(stringResource(R.string.action_change), onOpenShelf)
            }
        }
    }
}

/** As many of the [foods] as fit into the [lines] and how many more there are, or only their number. */
@Composable
private fun FoodNames(foods: List<String>, lines: Int, modifier: Modifier = Modifier) {
    val style = AromaTheme.type.strong
    val measurer = rememberTextMeasurer()
    val resources = LocalResources.current
    BoxWithConstraints(modifier) {
        val room = Constraints(maxWidth = constraints.maxWidth)
        val names =
            remember(foods, lines, style, room, resources) {
                fun named(count: Int): String {
                    val first = foods.take(count).joinToString(", ")
                    val more = foods.size - count
                    return if (more == 0) first else resources.getQuantityString(R.plurals.pantry_more, more, first, more)
                }

                fun fits(names: String) = measurer.measure(names.breakable(), style, constraints = room).lineCount <= lines
                foods.singleOrNull()
                    ?: (foods.size downTo 1).asSequence().map(::named).firstOrNull(::fits)
                    ?: resources.getQuantityString(R.plurals.pantry_foods, foods.size, foods.size)
            }
        Text(names, style, maxLines = lines)
    }
}

@Composable
@ReadOnlyComposable
internal fun readingLine(state: PantryUiState): String =
    stringResource(R.string.pantry_reading) + SEPARATOR + stringResource(R.string.pantry_read, state.read, state.total)

@Composable
private fun Shelf(
    state: PantryUiState,
    actions: PantryActions,
    searches: Boolean,
    onChooseStaples: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (searches) FoodField(state, actions, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16))
        FoodShelf(state, actions, onChooseStaples, Modifier.padding(top = if (searches) Space.s20 else Space.s8))
    }
}

private fun LazyListScope.note(
    @StringRes text: Int,
) {
    item(key = "note") { NothingFound(stringResource(text), Modifier.pageColumn().padding(top = Space.s64)) }
}

/** What the bar below the shelf says: how many recipes there are, or why it has no button. */
private data class BarWords(val recipes: Int, val reason: String)

@Composable
private fun ShelfBar(state: PantryUiState, visible: Boolean, onShow: () -> Unit, modifier: Modifier = Modifier) {
    val words = BarWords(state.matches.size, if (state.isReading) readingLine(state) else stringResource(R.string.pantry_none))
    AnimatedContent(
        targetState = words.takeIf { visible },
        contentKey = { it != null },
        transitionSpec = { slideInVertically(Motion.state()) { it } togetherWith slideOutVertically(Motion.state()) { it } using null },
        contentAlignment = Alignment.BottomCenter,
        label = "shelfBar",
        modifier = modifier.fillMaxWidth(),
    ) { shown ->
        if (shown != null) BottomActionBar({ BarContent(shown, onShow, it) })
    }
}

@Composable
private fun BarContent(words: BarWords, onShow: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = words,
        contentKey = { it.recipes > 0 },
        transitionSpec = { fadeThrough() },
        contentAlignment = Alignment.Center,
        label = "shelfBarWords",
        modifier = modifier,
    ) { (recipes, reason) ->
        if (recipes > 0) {
            PrimaryButton(
                text = pluralStringResource(R.plurals.recipes_show, recipes, recipes),
                onClick = onShow,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            Box(Modifier.heightIn(min = ButtonHeight), contentAlignment = Alignment.Center) {
                Text(
                    text = reason,
                    style = AromaTheme.type.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Space.s16).announcesChanges(),
                )
            }
        }
    }
}

@Composable
private fun NoRecipes(onAddRecipe: () -> Unit, modifier: Modifier = Modifier) {
    EmptyPage(
        picture = { DishFan(signs = WaysToAdd) },
        title = stringResource(R.string.recipes_empty_title),
        text = stringResource(R.string.pantry_empty),
        actionLabel = stringResource(R.string.recipes_add),
        actionIcon = R.drawable.ic_add,
        onAction = onAddRecipe,
        modifier = modifier,
    )
}

@Composable
private fun StaplesSheet(staples: Set<Staple>, actions: PantryActions, onDismiss: () -> Unit) {
    val locale = currentLocale()
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.pantry_staples_title),
        titleAction = { ResetAction(visible = staples != Staple.DEFAULT, onReset = actions.onResetStaples) },
    ) {
        SheetGroups {
            Pills {
                Staple.entries.forEach { staple ->
                    Segment(
                        text = stringResource(staple.labelRes()).replaceFirstChar { it.titlecase(locale) },
                        selected = staple in staples,
                        onClick = { actions.onToggleStaple(staple) },
                    )
                }
            }
        }
    }
}
