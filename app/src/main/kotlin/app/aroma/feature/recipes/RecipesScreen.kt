package app.aroma.feature.recipes

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.FoundLine
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.SavedCover
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CardPage
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.ChosenPill
import app.aroma.ui.components.CookbookRow
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishFan
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.NothingFound
import app.aroma.ui.components.Pills
import app.aroma.ui.components.ROW_COLLAGE
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.ResetAction
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.WaysToAdd
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.cookbookPlaces
import app.aroma.ui.components.headOf
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressTintAround
import app.aroma.ui.components.recipeCards
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.shareTip
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import kotlinx.coroutines.launch

data class RecipeFilter(
    val query: String = "",
    val meal: Meal? = null,
    val quick: Boolean = false,
    val favoritesOnly: Boolean = false,
    /** Cooked before, but not in the last four weeks. */
    val longAgo: Boolean = false,
    /** One of these categories and one of these tags is enough. */
    val organizers: Organizers = Organizers(),
    val sort: RecipeSort = RecipeSort.Newest,
) {
    val hasFilters: Boolean
        get() = favoritesOnly || quick || longAgo || meal != null || organizers != Organizers()

    val narrows: Boolean
        get() = hasFilters || query.isNotBlank()
}

data class RecipesUiState(
    val filter: RecipeFilter = RecipeFilter(),
    val recipes: List<RecipeSummary> = emptyList(),
    /** By the id of a recipe, the line that a search found it by. Those found by their name are left out. */
    val foundBy: Map<String, FoundLine> = emptyMap(),
    val isLoading: Boolean = true,
    /** No recipe at all, rather than none that matches. */
    val isEmptyLibrary: Boolean = false,
    /** The only recipe there is, rather than the only one that matches. */
    val isSingleRecipe: Boolean = false,
    val organizers: Organizers = Organizers(),
    val cookbooks: List<CookbookCover> = emptyList(),
    val saved: SavedCover? = null,
) {
    /**
     * Meals of the day show even before anything is filed under them, so the filter can be discovered.
     * Other kinds, such as dessert, appear once a recipe is filed under them.
     */
    val meals: List<Meal>
        get() = Meal.CHOICES.filter { it in MealsOfTheDay || it == filter.meal || it.namesIn(organizers).isNotEmpty() }

    val isMealUnfiled: Boolean
        get() = filter.meal?.namesIn(organizers)?.isEmpty() == true

    /** With one recipe at most there is nothing to search, filter, count or put in order yet. */
    val hasChoice: Boolean
        get() = !isEmptyLibrary && !isSingleRecipe

    /** Hidden while searching or filtering so the matches come first. */
    val showsCookbooks: Boolean
        get() = !isLoading && (!isEmptyLibrary || cookbooks.isNotEmpty()) && !filter.narrows

    /** Leaves out organizers named for a kind of dish, which has its own filter. */
    fun choices(kind: OrganizerKind): List<Organizer> =
        organizers.of(kind).filterNot { organizer -> Meal.entries.any { it.matches(organizer) } }
}

data class RecipesActions(
    val onQueryChange: (String) -> Unit = {},
    val onChooseMeal: (Meal?) -> Unit = {},
    val onToggleQuick: () -> Unit = {},
    val onFavoritesOnly: (Boolean) -> Unit = {},
    val onToggleLongAgo: () -> Unit = {},
    val onToggleOrganizer: (OrganizerKind, Organizer) -> Unit = { _, _ -> },
    val onSortChange: (RecipeSort) -> Unit = {},
    val onClearFilters: () -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onOpenCookbook: (CookbookCover) -> Unit = {},
    val onNewCookbook: () -> Unit = {},
    val onOpenCookbooks: () -> Unit = {},
    val onOpenSaved: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
    /** With the name that was searched for in vain. */
    val onWriteRecipe: (String) -> Unit = {},
)

private val MealsOfTheDay = setOf(Meal.Breakfast, Meal.Lunch, Meal.Snack, Meal.Dinner)

/** Without a [shelf] the collections stand beside the page, and list the cookbooks and the saved recipes. */
@Composable
internal fun RecipesScreen(
    state: RecipesUiState,
    actions: RecipesActions,
    focusSearch: Boolean = false,
    onFocusSearchConsume: () -> Unit = {},
    shelf: Boolean = true,
) {
    var filtering by rememberSaveable { mutableStateOf(false) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    FollowTabBar(list)
    val header = rememberHeaderState(list)
    val searchFocus = remember { FocusRequester() }
    val consumeFocusSearch by rememberUpdatedState(onFocusSearchConsume)
    val scope = rememberCoroutineScope()
    val window = LocalWindowLayout.current
    val title = stringResource(if (shelf) R.string.nav_recipes else R.string.recipes_all)
    // Settled as the page opens. Otherwise the shelf would jump to the top, out of sight, once the first book stands on it.
    val hasCookbooks = remember(state.isLoading) { state.cookbooks.isNotEmpty() }

    suspend fun search() {
        list.scrollToItem(0)
        searchFocus.requestWhenAttached()
    }
    // The search on Home leads here, to type at once, unless there is no field to type in yet.
    LaunchedEffect(focusSearch, state.isLoading) {
        if (!focusSearch || state.isLoading) return@LaunchedEffect
        if (state.hasChoice) search() else list.scrollToItem(0)
        consumeFocusSearch()
    }
    // The tabs are gone while the keyboard is open.
    val foot = if (WindowInsets.isImeVisible) 0.dp else LocalBottomBarInset.current
    GlassPage(
        bars = {
            TopBar(title, header.collapsed, state = header, columnWidth = PageMaxWidth) {
                BarActions(state, actions, header.collapsed, onSearch = { scope.launch { search() } }, onFilter = { filtering = true })
            }
        },
        modifier = Modifier.imePadding(),
        foot = foot,
        head = { headOf(list.scrolledBeneath()) },
    ) {
        CardPage(list, endSpace = foot + EndSpace) { columns ->
            val searching = state.filter.query.isNotBlank()
            val shelved = shelf && state.showsCookbooks
            // Until there is a cookbook of one's own, and in a low window, the first recipes come before the shelf.
            val shelfFirst = state.isEmptyLibrary || (hasCookbooks && !window.shortHeight)
            item(key = "header") { Header(title, state, actions, header, searchFocus, onFilter = { filtering = true }) }
            if (shelved && shelfFirst) cookbookShelf(state, actions, top = 0.dp, bottom = SectionGap)
            if (state.hasChoice && !searching && (state.isLoading || state.recipes.isNotEmpty())) {
                item(key = "order") {
                    Order(
                        sort = state.filter.sort,
                        count = state.recipes.size.takeIf { state.filter.narrows },
                        onChange = { sorting = true },
                        modifier = Modifier.animateOpenRow(this).clearOfBars().pageColumn(PageMaxWidth),
                    )
                }
            }
            when {
                state.isLoading -> recipeGridSkeletons(columns)
                state.recipes.isEmpty() -> nothingToSee(state, actions)
                searching -> hits(state, columns = if (window.twoPanes) 2 else 1, actions)
                shelved && !shelfFirst -> recipesAroundShelf(state, columns, actions)
                else -> recipeCards(state.recipes, columns, actions.onOpenRecipe, actions.onRecipeMenu)
            }
        }
    }
    if (filtering) FilterSheet(state = state, actions = actions, onDismiss = { filtering = false })
    if (sorting) {
        ChoiceSheet(
            title = stringResource(R.string.sort_title),
            options = RecipeSort.entries,
            selected = state.filter.sort,
            optionLabel = { stringResource(it.labelRes()) },
            onSelect = actions.onSortChange,
            onDismiss = { sorting = false },
        )
    }
}

/** Once the field for the search has scrolled away, it has a button in the bar. */
@Composable
private fun BarActions(
    state: RecipesUiState,
    actions: RecipesActions,
    scrolled: Boolean,
    onSearch: () -> Unit,
    onFilter: () -> Unit,
) {
    val place = IconButtonPlace.Header
    AnimatedVisibility(
        visible = scrolled && state.hasChoice,
        enter = fadeIn(Motion.edge()) + expandHorizontally(Motion.edge(), clip = false),
        exit = fadeOut(Motion.edge()) + shrinkHorizontally(Motion.edge(), clip = false),
    ) {
        Row {
            IconButton(R.drawable.ic_search, stringResource(R.string.action_search), onSearch, place = place)
            if (state.filter.hasFilters) FilterButton(state.filter, onFilter, place)
        }
    }
    IconButton(R.drawable.ic_add, stringResource(R.string.recipes_add), actions.onAddRecipe, place = place)
}

private fun LazyListScope.cookbookShelf(state: RecipesUiState, actions: RecipesActions, top: Dp, bottom: Dp) {
    item(key = "cookbooks") {
        CookbookShelf(state, actions, Modifier.animateOpenRow(this).clearOfBars().padding(top = top, bottom = bottom))
    }
}

private fun LazyListScope.recipesAroundShelf(state: RecipesUiState, columns: Int, actions: RecipesActions) {
    val above = state.recipes.take(columns * ROWS_ABOVE_SHELF)
    val below = state.recipes.drop(above.size)
    recipeCards(above, columns, actions.onOpenRecipe, actions.onRecipeMenu)
    cookbookShelf(state, actions, top = SectionGap, bottom = if (below.isEmpty()) 0.dp else SectionGap)
    recipeCards(below, columns, actions.onOpenRecipe, actions.onRecipeMenu)
}

private const val ROWS_ABOVE_SHELF = 2

@Composable
private fun FilterButton(filter: RecipeFilter, onClick: () -> Unit, place: IconButtonPlace = IconButtonPlace.Content) =
    IconButton(R.drawable.ic_sliders, stringResource(R.string.recipes_filter), onClick, place = place, dot = filter.hasFilters)

/** A library without recipes says how most of them come in: shared from another app. */
private fun LazyListScope.nothingToSee(state: RecipesUiState, actions: RecipesActions) {
    if (state.isEmptyLibrary) {
        item(key = "first") {
            EmptyPage(
                picture = { DishFan(signs = WaysToAdd) },
                title = stringResource(R.string.recipes_first_title),
                text = stringResource(R.string.recipes_first_ways),
                actionLabel = stringResource(R.string.recipes_add),
                actionIcon = R.drawable.ic_add,
                onAction = actions.onAddRecipe,
                modifier = Modifier.animateRow(this).clearOfBars().pageColumn(),
            ) {
                Text(
                    text = shareTip(),
                    style = AromaTheme.type.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = TipWidth).padding(top = Space.s32),
                )
            }
        }
        return
    }
    item(key = "nothing") {
        val query = state.filter.query.trim()
        val filtered = state.filter.hasFilters
        NothingFound(
            text =
                when {
                    query.isNotEmpty() -> stringResource(R.string.recipes_no_results_for, query)
                    state.isMealUnfiled -> stringResource(R.string.recipes_meal_empty_title)
                    else -> stringResource(R.string.recipes_no_results_title)
                },
            actionLabel = stringResource(if (filtered) R.string.recipes_clear_filters else R.string.add_manual),
            onAction = { if (filtered) actions.onClearFilters() else actions.onWriteRecipe(query) },
            modifier = Modifier.animateRow(this).clearOfBars().pageColumn(),
        )
    }
}

private val TipWidth = 320.dp

/**
 * What a search finds is a list, which reads faster than cards. First come the recipes with the words in their name. The
 * others follow below, or beside them where there are two [columns].
 */
private fun LazyListScope.hits(state: RecipesUiState, columns: Int, actions: RecipesActions) {
    val (others, named) = state.recipes.partition { it.id in state.foundBy }
    val kinds = listOf(R.string.recipes_found_in_name to named, R.string.recipes_found_in_recipe to others)

    fun part(key: String, rows: List<List<RecipeSummary?>>, title: @Composable (column: Int) -> Unit) {
        item(key, contentType = "title") { HitColumns(columns, Modifier.animateRow(this), title) }
        itemsIndexed(
            rows,
            key = { _, row -> "row-" + row.joinToString(",") { it?.id.orEmpty() } },
            contentType = { _, _ -> "row" },
        ) { index, row ->
            HitColumns(columns, Modifier.animateRow(this).clearOfBars()) { column ->
                row.getOrNull(column)?.let { Hit(it, state.foundBy[it.id], first = index == 0, actions) }
            }
        }
    }
    when {
        named.isEmpty() || others.isEmpty() -> {
            part("all", state.recipes.chunked(columns)) { column ->
                val count = state.recipes.size
                if (column == 0) HitsTitle(pluralStringResource(R.plurals.recipe_count, count, count))
            }
        }

        columns == 1 -> {
            kinds.forEachIndexed { index, (name, found) ->
                val gap = if (index > 0) Modifier.padding(top = SectionGap - HitPadding) else Modifier
                part("part-$index", found.chunked(1)) { HitsTitle(stringResource(name), gap, found.size) }
            }
        }

        else -> {
            part("both", List(kinds.maxOf { it.second.size }) { row -> kinds.map { it.second.getOrNull(row) } }) { column ->
                val (name, found) = kinds[column]
                HitsTitle(stringResource(name), count = found.size)
            }
        }
    }
}

/** A single column is as wide as text reads well. */
@Composable
private fun HitColumns(columns: Int, modifier: Modifier = Modifier, cell: @Composable (column: Int) -> Unit) {
    Column(modifier.pageColumn(PageMaxWidth)) {
        Row(if (columns == 1) Modifier.pageColumn() else Modifier) {
            repeat(columns) { Box(Modifier.weight(1f)) { cell(it) } }
        }
    }
}

@Composable
private fun HitsTitle(title: String, modifier: Modifier = Modifier, count: Int? = null) =
    CountedTitle(count, modifier) { Text(title, AromaTheme.type.section, Modifier.semantics { heading() }) }

@Composable
private fun Hit(recipe: RecipeSummary, foundBy: FoundLine?, first: Boolean, actions: RecipesActions) {
    RecipeRow(
        recipe = recipe,
        onClick = { actions.onOpenRecipe(recipe) },
        onLongClick = { actions.onRecipeMenu(recipe, it) },
        foundBy = foundBy,
        modifier =
            Modifier
                .padding(horizontal = PageMargin)
                .padding(top = if (first) 0.dp else HitPadding, bottom = HitPadding),
    )
}

private val HitPadding = Space.s8

@Composable
private fun Header(
    title: String,
    state: RecipesUiState,
    actions: RecipesActions,
    header: HeaderState,
    searchFocus: FocusRequester,
    onFilter: () -> Unit,
) {
    val gap =
        when {
            state.hasChoice -> Space.s32
            state.isSingleRecipe -> HeaderGap
            else -> Space.s12
        }
    Column(Modifier.clearOfBars().pageColumn(PageMaxWidth).padding(bottom = gap)) {
        LargeHeader(title, state = header)
        if (state.hasChoice) {
            SearchField(
                value = state.filter.query,
                onValueChange = actions.onQueryChange,
                focusRequester = searchFocus,
                placeholder = searchHint(state),
                modifier = Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s16),
            ) { FilterButton(state.filter, onFilter) }
            val chosen = chosenFilters(state.filter, actions)
            AnimatedVisibility(
                visible = chosen.isNotEmpty(),
                enter = fadeIn(Motion.state()) + expandVertically(Motion.state()),
                exit = fadeOut(Motion.edge()) + shrinkVertically(Motion.state()),
            ) {
                val shown = remember { mutableStateOf(chosen) }
                if (chosen.isNotEmpty()) shown.value = chosen
                Pills(Modifier.padding(top = Space.s16)) {
                    shown.value.forEach { ChosenPill(it.name, it.onRemove, stringResource(R.string.recipes_filter_remove)) }
                }
            }
        }
    }
}

/** How many recipes there are to search, as long as nothing narrows them down. */
@Composable
@ReadOnlyComposable
private fun searchHint(state: RecipesUiState): String {
    val count = state.recipes.size
    val whole = !state.isLoading && !state.filter.narrows
    return if (whole) pluralStringResource(R.plurals.recipes_search_all, count, count) else stringResource(R.string.search_recipes_hint)
}

private class ChosenFilter(val name: String, val onRemove: () -> Unit)

@Composable
private fun chosenFilters(filter: RecipeFilter, actions: RecipesActions): List<ChosenFilter> {
    val meal = filter.meal?.let { mealLabel(it) }
    val quick = stringResource(R.string.recipes_quick)
    val saved = stringResource(R.string.recipes_saved)
    val longAgo = stringResource(R.string.recipes_long_ago)
    return buildList {
        if (meal != null) add(ChosenFilter(meal) { actions.onChooseMeal(null) })
        if (filter.quick) add(ChosenFilter(quick, actions.onToggleQuick))
        if (filter.favoritesOnly) add(ChosenFilter(saved) { actions.onFavoritesOnly(false) })
        if (filter.longAgo) add(ChosenFilter(longAgo, actions.onToggleLongAgo))
        OrganizerKind.entries.forEach { kind ->
            filter.organizers.of(kind).forEach { add(ChosenFilter(it.name) { actions.onToggleOrganizer(kind, it) }) }
        }
    }
}

@Composable
private fun CookbookShelf(state: RecipesUiState, actions: RecipesActions, modifier: Modifier = Modifier) {
    Column(modifier.pageColumn(PageMaxWidth)) {
        SectionTitle(
            stringResource(R.string.recipes_cookbooks),
            action = HeaderAction(R.drawable.ic_chevron_right, stringResource(R.string.action_show_all), actions.onOpenCookbooks),
        )
        CookbookRow(
            cookbookPlaces(
                covers = state.cookbooks,
                ratio = ROW_COLLAGE,
                onOpen = actions.onOpenCookbook,
                saved = state.saved?.takeIf { it.recipeCount > 0 },
                onOpenSaved = actions.onOpenSaved,
                onNew = actions.onNewCookbook,
            ),
        )
    }
}

/** All recipes, or [count] of them, and at the end of the line the order they stand in, which a tap changes. */
@Composable
private fun Order(sort: RecipeSort, count: Int?, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val title = if (count != null) pluralStringResource(R.plurals.recipe_count, count, count) else stringResource(R.string.recipes_all)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap),
        horizontalArrangement = Arrangement.spacedBy(Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, AromaTheme.type.section, Modifier.weight(1f).semantics { heading() })
        Row(
            Modifier
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = stringResource(R.string.sort_title),
                    role = Role.Button,
                    onClick = onChange,
                ).pressTintAround(interaction, AromaTheme.shapes.tile),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(sort.labelRes()), AromaTheme.type.label, color = AromaTheme.colors.inkSecondary)
            val sign = Modifier.padding(start = 2.dp).onEndMargin(R.drawable.ic_expand_more, Glyph.meta)
            DecorativeIcon(R.drawable.ic_expand_more, AromaTheme.colors.inkSecondary, sign, Glyph.meta)
        }
    }
}

@Composable
private fun CountedTitle(count: Int?, modifier: Modifier = Modifier, title: @Composable () -> Unit) {
    Row(modifier.padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap - HitPadding / 2)) {
        Box(Modifier.weight(1f).alignByBaseline()) { title() }
        if (count != null) {
            Text(
                pluralStringResource(R.plurals.recipe_count, count, count),
                AromaTheme.type.meta,
                Modifier.alignByBaseline().padding(start = Space.s16),
            )
        }
    }
}

@Composable
private fun FilterSheet(state: RecipesUiState, actions: RecipesActions, onDismiss: () -> Unit) {
    val filter = state.filter
    val kinds = listOf<Meal?>(null) + state.meals
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.recipes_filter),
        titleAction = { ResetAction(visible = filter.hasFilters, onReset = actions.onClearFilters) },
    ) { hideThen ->
        SheetGroups(
            button = {
                SheetButton(
                    pluralStringResource(R.plurals.recipes_show, state.recipes.size, state.recipes.size),
                    onClick = { hideThen(onDismiss) },
                )
            },
        ) {
            SheetGroup(stringResource(R.string.organizers_meal)) {
                ChoicePills(
                    options = kinds.map { meal -> meal?.let { mealLabel(it) } ?: stringResource(R.string.recipes_all_kinds) },
                    selectedIndex = kinds.indexOf(filter.meal),
                    onSelect = { actions.onChooseMeal(kinds[it]) },
                )
            }
            SheetGroup(stringResource(R.string.recipes_narrow)) {
                Pills {
                    Segment(stringResource(R.string.recipes_quick), filter.quick, actions.onToggleQuick)
                    Segment(
                        stringResource(R.string.recipes_saved),
                        filter.favoritesOnly,
                        { actions.onFavoritesOnly(!filter.favoritesOnly) },
                    )
                    Segment(stringResource(R.string.recipes_long_ago), filter.longAgo, actions.onToggleLongAgo)
                }
            }
            OrganizerKind.entries.forEach { kind ->
                OrganizerChoices(
                    title = stringResource(kind.labelRes()),
                    options = state.choices(kind),
                    isChosen = { option -> filter.organizers.of(kind).any(option::sameAs) },
                    onToggle = { actions.onToggleOrganizer(kind, it) },
                )
            }
            // Without a search the title above the recipes says the order and changes it.
            if (filter.query.isNotBlank()) {
                SheetGroup(stringResource(R.string.sort_title)) {
                    ChoicePills(
                        options = RecipeSort.entries.map { stringResource(it.labelRes()) },
                        selectedIndex = filter.sort.ordinal,
                        onSelect = { actions.onSortChange(RecipeSort.entries[it]) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun OrganizerChoices(title: String, options: List<Organizer>, isChosen: (Organizer) -> Boolean, onToggle: (Organizer) -> Unit) {
    if (options.isEmpty()) return
    SheetGroup(title) {
        Pills { options.forEach { option -> Segment(option.name, isChosen(option), { onToggle(option) }) } }
    }
}

@StringRes
private fun OrganizerKind.labelRes(): Int =
    when (this) {
        OrganizerKind.Category -> R.string.recipes_categories
        OrganizerKind.Tag -> R.string.recipes_tags
    }

@StringRes
private fun RecipeSort.labelRes(): Int =
    when (this) {
        RecipeSort.Newest -> R.string.sort_newest
        RecipeSort.Name -> R.string.sort_name
        RecipeSort.Rating -> R.string.sort_rating
        RecipeSort.LastMade -> R.string.sort_last_made
        RecipeSort.MostMade -> R.string.sort_most_made
        RecipeSort.Random -> R.string.sort_random
    }
