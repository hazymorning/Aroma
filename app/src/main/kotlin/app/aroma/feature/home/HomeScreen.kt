package app.aroma.feature.home

import androidx.annotation.ArrayRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.Photo
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.throughTheDay
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.CardGrid
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.Panes
import app.aroma.ui.components.ProfileButton
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.breakable
import app.aroma.ui.components.longDate
import app.aroma.ui.components.longestWord
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxGap
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import java.time.DayOfWeek
import java.time.LocalDate

/** Time of day for the greeting; [asks] is the meal a greeting may ask about unless today's plan has it. */
enum class Greeting(
    val asks: Meal?,
    @param:ArrayRes val plain: Int,
    @param:ArrayRes val asking: Int?,
) {
    Morning(Meal.Breakfast, R.array.greeting_morning, R.array.greeting_morning_ask),
    Midday(Meal.Lunch, R.array.greeting_midday, R.array.greeting_midday_ask),
    Afternoon(Meal.Dinner, R.array.greeting_afternoon, R.array.greeting_afternoon_ask),
    Evening(Meal.Dinner, R.array.greeting_evening, R.array.greeting_evening_ask),
    Night(null, R.array.greeting_night, null),
    ;

    companion object {
        fun at(hour: Int): Greeting =
            when (hour) {
                in 5..10 -> Morning
                in 11..13 -> Midday
                in 14..16 -> Afternoon
                in 17..21 -> Evening
                else -> Night
            }
    }
}

data class RateReminder(
    val recipeId: String,
    val name: String,
    val photo: Photo?,
    val stars: Int? = null,
)

/**
 * [week] is the plan from this week's Monday for two weeks. [suggestions] match [meal], or are any recipes when no
 * organizer names it, and stay the same all day.
 */
data class HomeUiState(
    val greeting: Greeting,
    val date: LocalDate,
    /** Home greets with it, and its initial marks the settings button. */
    val name: String? = null,
    val week: List<MealPlanEntry> = emptyList(),
    val meal: Meal = Meal.Dinner,
    val suggestions: List<RecipeSummary> = emptyList(),
    val suggestionsForMeal: Boolean = false,
    val blocks: List<HomeBlock> = HomeLayout.DEFAULT,
    val feeds: Map<String, List<RecipeSummary>> = emptyMap(),
    /** How often another pick was asked for. */
    val rolls: Map<String, Int> = emptyMap(),
    val sources: HomeSources = HomeSources(),
    val covers: List<CookbookCover> = emptyList(),
    /** The list last used, for a shopping section that names none; the oldest while it is gone. */
    val currentList: String? = null,
    val openItems: Map<String, Int> = emptyMap(),
    /** Of the lists a section shows one by one. */
    val items: Map<String, List<ShoppingItem>> = emptyMap(),
    /** What is marked as at hand today. */
    val pantry: List<String> = emptyList(),
    val toRate: RateReminder? = null,
    val recipeCount: Int = 0,
    val isLoading: Boolean = true,
) {
    val weekStart: LocalDate get() = date.with(DayOfWeek.MONDAY)

    /** Assumed while loading, so Home never welcomes someone who has recipes. */
    val hasRecipes: Boolean get() = isLoading || recipeCount > 0

    val todays: List<MealPlanEntry> get() = week.filter { it.date == date }.throughTheDay()

    /** The greeting may ask about a meal only once the plan has loaded and lacks it, and there are recipes to answer with. */
    val mayAsk: Boolean
        get() = !isLoading && hasRecipes && greeting.asks?.let { meal -> todays.none { it.meal == meal } } == true

    val shown: List<HomeBlock> get() = blocks.filter(sources::has)
}

data class HomeActions(
    val onSearch: () -> Unit = {},
    val onOpenRecipe: (id: String) -> Unit = {},
    val onCook: (id: String) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onOpenSettings: () -> Unit = {},
    val onShowAll: (HomeBlock, title: String) -> Unit = { _, _ -> },
    val onOpenRecipes: () -> Unit = {},
    val onOpenPlan: (LocalDate) -> Unit = {},
    val onPlanToday: (RecipeSummary) -> Unit = {},
    val onOpenShopping: (listId: String) -> Unit = {},
    val onToggleItem: (listId: String, ShoppingItem) -> Unit = { _, _ -> },
    val onOpenPantry: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
    val onRestoreBackup: () -> Unit = {},
    val onConnectMealie: () -> Unit = {},
    val onRateCooked: (stars: Int) -> Unit = {},
    val onDismissReminder: () -> Unit = {},
    val onAnother: (sectionId: String) -> Unit = {},
    val onOpenCookbook: (Cookbook) -> Unit = {},
    val onOpenCookbooks: () -> Unit = {},
    val onAddRecipes: (Cookbook) -> Unit = {},
    val onPickRecipes: (HomeBlock) -> Unit = {},
    val onCustomize: (sectionId: String?) -> Unit = {},
)

@Composable
internal fun HomeScreen(
    state: HomeUiState,
    actions: HomeActions,
    editing: Boolean,
    focus: String? = null,
    editActions: HomeEditActions = HomeEditActions(),
) {
    val listState = rememberLazyListState()
    Crossfade(editing && !state.isLoading, Modifier.fillMaxSize(), animationSpec = Motion.state(), label = "homeEditing") { edit ->
        if (edit) HomeEditMode(state, editActions, focus) else HomeContent(state, actions, listState)
    }
}

@Composable
private fun HomeContent(state: HomeUiState, actions: HomeActions, listState: LazyListState) {
    FollowTabBar(listState)
    val haptics = LocalHapticFeedback.current
    val customize = actions.onCustomize
    val hold = { section: String? ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        customize(section)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = if (LocalWindowLayout.current.twoPanes) Panes.even(maxWidth) else null
        val columnWidth = minOf(maxWidth, panes?.total ?: ReadingWidth)
        val page = HomePage(columnWidth, rowInset = (maxWidth - columnWidth) / 2 + PageMargin)
        val parts = remember(state, page) { state.arrange(page.grid.columns) }
        val runs = remember(parts, panes != null) { if (panes != null) runsOf(parts) else parts.map(::listOf) }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") {
                val held = if (state.hasRecipes) Modifier.holdToCustomize(null, hold) else Modifier
                HomeHeader(state, actions, held.pageColumn(columnWidth))
            }
            if (state.isLoading) {
                item(key = "loading") { HomeLoading(panes, Modifier.skeletonRow(this).pageColumn(columnWidth)) }
            }
            runs.forEachIndexed { index, run ->
                val first = run.first()
                val gap = gapBetween(runs.getOrNull(index - 1)?.last(), first)
                if (panes != null && run.size > 1) {
                    item(key = "band-${first.key}", contentType = "band") {
                        Band(run, panes, Modifier.animateRow(this).padding(top = gap)) { part ->
                            HomePartView(part, state, actions, page, Modifier.holdToCustomize(part, hold))
                        }
                    }
                } else {
                    item(key = first.key, contentType = first.type) {
                        HomePartView(
                            part = first,
                            state = state,
                            actions = actions,
                            page = page,
                            modifier =
                                Modifier
                                    .animateRow(this)
                                    .holdToCustomize(first, hold)
                                    .padding(top = gap)
                                    .then(if (first.runsToEdges) Modifier.fillMaxWidth() else Modifier.pageColumn(columnWidth)),
                        )
                    }
                }
            }
        }
        StatusBarEdge(scrolled = listState::scrolledBeneath)
    }
}

private fun Modifier.holdToCustomize(part: HomePart, onHold: (String?) -> Unit): Modifier =
    if (part is BlockPart) holdToCustomize(part.key, onHold) else this

private fun Modifier.holdToCustomize(section: String?, onHold: (String?) -> Unit): Modifier =
    pointerInput(section, onHold) { detectTapGestures(onLongPress = { onHold(section) }) }

internal data class HomePage(val columnWidth: Dp, val rowInset: Dp) {
    val grid = CardGrid(columnWidth)
}

private fun runsOf(parts: List<HomePart>): List<List<HomePart>> {
    val runs = mutableListOf<MutableList<HomePart>>()
    for (part in parts) {
        val last = runs.lastOrNull()
        if (part.wide || last == null || last.first().wide) runs += mutableListOf(part) else last += part
    }
    return runs
}

private fun gapBetween(above: HomePart?, part: HomePart): Dp =
    when {
        above == null -> 0.dp
        above.box && part.box -> BoxGap
        else -> SectionGap
    }

private val HomePart.runsToEdges: Boolean get() = this is BlockPart && wide && block.look != HomeLook.Grid

private val HomePart.type: String get() = if (this is BlockPart) "${block.kind}-${block.look}" else key

@Composable
private fun Band(parts: List<HomePart>, panes: Panes, modifier: Modifier = Modifier, content: @Composable (HomePart) -> Unit) {
    Layout(
        content = { parts.forEach { part -> Box { content(part) } } },
        modifier = modifier.width(panes.total),
    ) { sections, _ ->
        val widths = listOf(panes.start.roundToPx(), panes.end.roundToPx())
        val heights = IntArray(2)
        val above = arrayOfNulls<HomePart>(2)
        val places =
            sections.mapIndexed { index, section ->
                val column = if (heights[0] <= heights[1]) 0 else 1
                val placeable = section.measure(Constraints.fixedWidth(widths[column]))
                val y = heights[column] + gapBetween(above[column], parts[index]).roundToPx()
                heights[column] = y + placeable.height
                above[column] = parts[index]
                Triple(placeable, widths[0] * column, y)
            }
        layout(widths.sum(), heights.max()) { places.forEach { (placeable, x, y) -> placeable.place(x, y) } }
    }
}

@Composable
private fun HomeHeader(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val greeting = greeting(state)
    val locale = currentLocale()
    val date = remember(state.date, locale) { longDate(state.date, locale) }
    BoxWithConstraints(modifier.padding(bottom = HeaderGap)) {
        val buttons = if (state.hasRecipes) 2 else 1
        val beside = maxWidth - PageMargin - (PageMargin - IconButtonReach) - Space.s8 - TouchTarget * buttons
        LargeHeader(title = greeting, titleStyle = fittedTitleStyle(greeting, beside), subtitle = { Subtitle(date) }) {
            // Search comes with the first recipe to find.
            if (state.hasRecipes) {
                IconButton(
                    R.drawable.ic_search,
                    stringResource(R.string.search_recipes_hint),
                    actions.onSearch,
                    place = IconButtonPlace.Header,
                )
            }
            ProfileButton(state.name, stringResource(R.string.settings_title), actions.onOpenSettings)
        }
    }
}

/** Before the first recipe Home welcomes; its usual greetings would ask about meals it cannot help with yet. */
@Composable
@ReadOnlyComposable
private fun greeting(state: HomeUiState): String {
    if (!state.hasRecipes) return addressed(stringResource(R.string.home_welcome), state.name)
    val asking =
        state.greeting.asking
            ?.let { stringArrayResource(it) }
            .orEmpty()
    return addressed(greetingOf(stringArrayResource(state.greeting.plain), asking, state.date, state.mayAsk), state.name)
}

/**
 * Picks by date, so the greeting changes daily but stays the same within a day.
 * A question the plan already answers falls back to a plain greeting.
 */
private fun greetingOf(plain: Array<String>, asking: Array<out String>, date: LocalDate, mayAsk: Boolean): String {
    val all = plain + asking
    val pick = date.toEpochDay().mod(all.size)
    return if (mayAsk || pick < plain.size) all[pick] else plain[date.toEpochDay().mod(plain.size)]
}

/** Puts [name] before the closing punctuation: "Was gibt's heute Abend, Lena?". */
private fun addressed(greeting: String, name: String?): String {
    if (name == null) return greeting
    val end = greeting.takeLastWhile { it in "?!.…" }
    return "${greeting.removeSuffix(end)}, $name$end"
}

@Composable
internal fun fittedTitleStyle(title: String, width: Dp): TextStyle {
    val sizes = AromaTheme.type.let { listOf(it.display, it.recipeTitle) }
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { width.roundToPx() }
    return remember(title, sizes, measurer, room) {
        sizes
            .map { it.copy(hyphens = Hyphens.None) }
            .filter { measurer.longestWord(title, it) <= room }
            .minByOrNull { measurer.measure(title.breakable(), it, constraints = Constraints(maxWidth = room)).lineCount }
            ?: sizes.last()
    }
}

@Composable
private fun HomeLoading(panes: Panes?, modifier: Modifier = Modifier) {
    if (panes == null) {
        Column(modifier.padding(horizontal = PageMargin)) {
            TodaySkeleton()
            WeekSkeleton(Modifier.padding(top = BoxGap))
        }
    } else {
        Row(modifier) {
            TodaySkeleton(Modifier.width(panes.start).padding(horizontal = PageMargin))
            WeekSkeleton(Modifier.width(panes.end).padding(horizontal = PageMargin))
        }
    }
}

@Composable
private fun TodaySkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        Skeleton(Modifier.todayPhoto(), shape = AromaTheme.shapes.box)
        SkeletonLine(Modifier.padding(top = Space.s16).fillMaxWidth(TITLE_SHARE))
    }
}

@Composable
private fun WeekSkeleton(modifier: Modifier = Modifier) {
    Skeleton(modifier.fillMaxWidth().height(WeekSkeletonHeight), shape = AromaTheme.shapes.box)
}

private const val TITLE_SHARE = 0.6f
private val WeekSkeletonHeight = 120.dp
