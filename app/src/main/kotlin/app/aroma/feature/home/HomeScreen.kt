package app.aroma.feature.home

import androidx.annotation.ArrayRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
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
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.CardGrid
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalPageComes
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PhotoLeaves
import app.aroma.ui.components.ProfileButton
import app.aroma.ui.components.SignsOverPhoto
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.atOnce
import app.aroma.ui.components.bottomOf
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.goneAbove
import app.aroma.ui.components.headBelow
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.headOf
import app.aroma.ui.components.isAbove
import app.aroma.ui.components.longDate
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTopInset
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.OnPhoto
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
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
    /** Of the lists that have a section. */
    val items: Map<String, List<ShoppingItem>> = emptyMap(),
    /** What is marked as at hand today. */
    val pantry: List<String> = emptyList(),
    val toRate: RateReminder? = null,
    /** The id of the recipe that is being cooked. */
    val cooking: String? = null,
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
    val onAddToPlan: (LocalDate) -> Unit = {},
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
    val onOpenCookbook: (CookbookCover) -> Unit = {},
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
    val window = LocalWindowLayout.current
    val header = rememberHeaderState(listState)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columnWidth = minOf(maxWidth, PageMaxWidth)
        val panes = if (window.twoPanes) Panes(columnWidth / 2, columnWidth / 2) else null
        val page = HomePage(columnWidth, rowInset = (maxWidth - columnWidth) / 2 + PageMargin)
        val parts = remember(state, page) { state.arrange(page.grid.columns) }
        // On a phone the dish of today takes the top of the page, if today comes first on Home.
        val atTop = if (window.tabsAtSide || window.shortHeight) null else parts.firstOrNull()?.let { it as? BlockPart }
        val today = atTop?.takeIf { it.block.kind == HomeKind.Today }?.let { today(it, state, actions) }
        val photos = today?.takeUnless { it.dishes.isEmpty() || (it.planned && atTop.block.look == HomeLook.Compact) }
        val rows = remember(parts, photos != null) { rowsOf(if (photos != null) parts.drop(1) else parts) }
        val bands = remember(rows, panes != null) { if (panes != null) bandsOf(rows) else rows.map(::listOf) }
        val bar = topBarInset()
        val leftPhoto = photos == null || listState.isAbove(bar + PhotoLeaves, HEADER_KEY)
        val pictured = !leftPhoto && photos.dishes.pictured
        SignsOverPhoto(shown = pictured)
        GlassPage(
            bars = { HomeBar(state, actions, header, titleShown = header.collapsed && leftPhoto, columnWidth) },
            foot = LocalBottomBarInset.current,
            head = { if (photos != null) headBelow(listState.bottomOf(HEADER_KEY), bar) else headOf(listState.scrolledBeneath()) },
            overPhoto = pictured,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = HEADER_KEY) {
                    val held = if (state.hasRecipes) Modifier.holdToCustomize(photos?.let { atTop.key }, hold) else Modifier
                    val scrolled = { if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 0f }
                    HomeHead(state, photos, header, columnWidth, scrolled, held)
                }
                bands.forEachIndexed { index, band ->
                    val gap = if (index == 0 && photos == null) HeaderGap else SectionGap
                    if (panes != null && band.size > 1) {
                        item(key = "band-${band.first().key}", contentType = "band") {
                            Band(band, panes, Modifier.animateRow(this).clearOfBars().padding(top = gap)) { row ->
                                HomeRowView(row, state, actions, page) { Modifier.holdToCustomize(it, hold) }
                            }
                        }
                    } else {
                        val row = band.first()
                        item(key = row.key, contentType = row.type) {
                            val place = Modifier.animateRow(this).clearOfBars().padding(top = gap)
                            HomeRowView(
                                row = row,
                                state = state,
                                actions = actions,
                                page = page,
                                modifier = place.then(if (row.runsToEdges) Modifier.fillMaxWidth() else Modifier.pageColumn(columnWidth)),
                            ) { Modifier.holdToCustomize(it, hold) }
                        }
                    }
                }
            }
        }
    }
}

private const val HEADER_KEY = "header"

/** Search comes with the second recipe. With one, the page of recipes has no field for it. */
@Composable
private fun HomeBar(
    state: HomeUiState,
    actions: HomeActions,
    header: HeaderState,
    titleShown: Boolean,
    columnWidth: Dp,
) {
    TopBar(title = dateLine(state), titleShown = titleShown, state = header, columnWidth = columnWidth) {
        if (state.isLoading || state.recipeCount > 1) {
            IconButton(R.drawable.ic_search, stringResource(R.string.search_recipes_hint), actions.onSearch, place = IconButtonPlace.Header)
        }
        ProfileButton(state.name, stringResource(R.string.settings_title), actions.onOpenSettings)
    }
}

@Composable
private fun dateLine(state: HomeUiState): String {
    val locale = currentLocale()
    return remember(state.date, locale) { longDate(state.date, locale) }
}

/** The greeting, small on the photo of today's dish, and otherwise as large as the title of any page. */
@Composable
private fun HomeHead(
    state: HomeUiState,
    photos: Today?,
    header: HeaderState,
    columnWidth: Dp,
    scrolled: () -> Float,
    modifier: Modifier = Modifier,
) {
    val greeting: @Composable (TextStyle) -> Unit = { style ->
        LargeHeader(
            title = greeting(state),
            modifier = Modifier.pageColumn(columnWidth),
            state = header,
            titleStyle = style,
            evenly = true,
            subtitle = { Subtitle(dateLine(state)) },
        )
    }
    val window = LocalWindowLayout.current
    val photosFirst = state.blocks.firstOrNull()?.kind == HomeKind.Today && !window.tabsAtSide && !window.shortHeight
    if (photos == null && !(state.isLoading && photosFirst)) {
        Box(modifier) { greeting(AromaTheme.type.display) }
        return
    }
    var greetingEnd by remember { mutableIntStateOf(0) }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        val height = headHeight(HEAD_SHARE)
        val pageComes = LocalPageComes.current
        AnimatedContent(
            targetState = photos,
            contentKey = { it?.key },
            transitionSpec = { if (pageComes) atOnce() else newDishes(overPhoto = targetState?.dishes?.pictured == true) },
            label = "today",
        ) { shown ->
            if (shown == null) {
                TodayLoading(height)
            } else {
                // The words of the dish stay below the greeting, however little room there is.
                val top = with(LocalDensity.current) { greetingEnd.toDp() } + Space.s12
                TodayPhotos(shown.dishes, shown.first, height, top = top, greetingEnd = { greetingEnd }, scrolled = scrolled)
            }
        }
        val small = AromaTheme.type.section
        Box(Modifier.onSizeChanged { greetingEnd = it.height }.goneAbove(pageTopInset() + Space.s16, Space.s16, scrolled)) {
            if (photos?.dishes?.pictured == true) OnPhoto { greeting(small) } else greeting(small)
        }
    }
}

/** The part of a phone that the dish of today takes. */
private const val HEAD_SHARE = 0.61f

private fun Modifier.holdToCustomize(part: HomePart, onHold: (String?) -> Unit): Modifier =
    if (part is BlockPart) holdToCustomize(part.key, onHold) else this

private fun Modifier.holdToCustomize(section: String?, onHold: (String?) -> Unit): Modifier =
    pointerInput(section, onHold) { detectTapGestures(onLongPress = { onHold(section) }) }

internal data class HomePage(val columnWidth: Dp, val rowInset: Dp) {
    val grid = CardGrid(columnWidth)
}

private val HomeRow.runsToEdges: Boolean
    get() = parts.first().let { it is BlockPart && it.wide && it.block.look != HomeLook.Grid && it.block.kind != HomeKind.Today }

private val HomeRow.type: String
    get() = parts.first().let { if (it is BlockPart && parts.size == 1) "${it.block.kind}-${it.block.look}" else "tiles" }

/** Every row goes to the column that is shorter so far. */
@Composable
private fun Band(rows: List<HomeRow>, panes: Panes, modifier: Modifier = Modifier, content: @Composable (HomeRow) -> Unit) {
    Layout(
        content = { rows.forEach { row -> Box { content(row) } } },
        modifier = modifier.width(panes.total),
    ) { sections, _ ->
        val widths = listOf(panes.start.roundToPx(), panes.end.roundToPx())
        val heights = IntArray(2)
        val places =
            sections.map { section ->
                val column = if (heights[0] <= heights[1]) 0 else 1
                val placeable = section.measure(Constraints.fixedWidth(widths[column]))
                val y = if (heights[column] == 0) 0 else heights[column] + SectionGap.roundToPx()
                heights[column] = y + placeable.height
                Triple(placeable, widths[0] * column, y)
            }
        layout(widths.sum(), heights.max()) { places.forEach { (placeable, x, y) -> placeable.placeRelative(x, y) } }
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
