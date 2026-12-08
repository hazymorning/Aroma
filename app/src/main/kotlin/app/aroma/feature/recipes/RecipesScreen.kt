package app.aroma.feature.recipes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CarouselCardWidth
import app.aroma.ui.components.CarouselPhotoMiddle
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.CookbookCard
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.FloatingButton
import app.aroma.ui.components.FloatingButtonRoom
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PillField
import app.aroma.ui.components.Pills
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RaiseTabBarOver
import app.aroma.ui.components.RecipeGrid
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.ScrollToTopFromTab
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SideArrows
import app.aroma.ui.components.SlotCard
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberTitleLines
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.shareTip
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import kotlinx.coroutines.flow.first
import java.time.LocalTime

data class RecipeFilter(
    val query: String = "",
    val meal: Meal? = null,
    val quick: Boolean = false,
    val favoritesOnly: Boolean = false,
    /** Cooked before, but not in the last four weeks. */
    val longAgo: Boolean = false,
    val categories: Set<Organizer> = emptySet(),
    val tags: Set<Organizer> = emptySet(),
    val sort: RecipeSort = RecipeSort.Newest,
) {
    val hasFilters: Boolean
        get() = favoritesOnly || quick || longAgo || meal != null || categories.isNotEmpty() || tags.isNotEmpty()

    /** Everything the reset action undoes; the search is not included. */
    val hasFiltersOrSort: Boolean
        get() = hasFilters || sort != RecipeSort.Newest

    fun selected(kind: OrganizerKind): Set<Organizer> =
        when (kind) {
            OrganizerKind.Category -> categories
            OrganizerKind.Tag -> tags
        }
}

data class RecipesUiState(
    val filter: RecipeFilter = RecipeFilter(),
    val recipes: List<RecipeSummary> = emptyList(),
    val isLoading: Boolean = true,
    val categories: List<Organizer> = emptyList(),
    val tags: List<Organizer> = emptyList(),
    val cookbooks: List<CookbookCover> = emptyList(),
) {
    /**
     * Meals of the day show even before anything is filed under them, so the filter can be discovered.
     * Other kinds, such as dessert, appear once a recipe is filed under them.
     */
    val meals: List<Meal>
        get() {
            val organizers = Organizers(categories, tags)
            return Meal.entries.filter { it in MealsOfTheDay || it.namesIn(organizers).isNotEmpty() }
        }

    /** Organizer names that count as the chosen meal; null without a meal filter. */
    fun mealNames(): List<String>? = filter.meal?.namesIn(Organizers(categories, tags))

    fun options(kind: OrganizerKind): List<Organizer> =
        when (kind) {
            OrganizerKind.Category -> categories
            OrganizerKind.Tag -> tags
        }

    /** No recipe at all, rather than none that matches: there is nothing to search, filter or count yet. */
    val isEmptyLibrary: Boolean
        get() = !isLoading && recipes.isEmpty() && filter.query.isBlank() && !filter.hasFilters

    /** Hidden while searching or filtering so the matches come first. */
    val showsCookbooks: Boolean
        get() = cookbooks.isNotEmpty() && filter.query.isBlank() && !filter.hasFilters

    /** Leaves out organizers named for a kind of dish, which has its own filter. */
    fun choices(kind: OrganizerKind): List<Organizer> = options(kind).filterNot { organizer -> Meal.entries.any { it.matches(organizer) } }
}

data class RecipesActions(
    val onQueryChange: (String) -> Unit = {},
    val onToggleMeal: (Meal) -> Unit = {},
    val onToggleQuick: () -> Unit = {},
    val onToggleFavorites: () -> Unit = {},
    val onToggleLongAgo: () -> Unit = {},
    val onToggleOrganizer: (OrganizerKind, Organizer) -> Unit = { _, _ -> },
    val onSortChange: (RecipeSort) -> Unit = {},
    val onClearFilters: () -> Unit = {},
    val onResetFilters: () -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onOpenCookbook: (Cookbook) -> Unit = {},
    val onNewCookbook: () -> Unit = {},
    val onOpenCookbooks: () -> Unit = {},
    val onOpenSaved: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
)

/** Every meal [Meal.at] returns for some hour of the day. */
private val MealsOfTheDay: Set<Meal> = (0..23).mapTo(mutableSetOf()) { Meal.at(LocalTime.of(it, 0)) }

/**
 * [shelf] is false beside the collections, which list the cookbooks and the saved recipes already; otherwise the
 * head leads to them.
 */
@Composable
fun RecipesScreen(
    state: RecipesUiState,
    actions: RecipesActions,
    modifier: Modifier = Modifier,
    focusSearch: Boolean = false,
    onFocusSearchConsume: () -> Unit = {},
    shelf: Boolean = true,
) {
    var filtering by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    ScrollToTopFromTab(list)
    RaiseTabBarOver(list)
    val searchFocus = remember { FocusRequester() }
    val consumeFocusSearch by rememberUpdatedState(onFocusSearchConsume)
    val current by rememberUpdatedState(state)
    // Home's search lands here; the field is in the first item, so scroll up and focus it once laid out.
    // An empty library has no field, so the request simply ends.
    LaunchedEffect(focusSearch) {
        if (!focusSearch) return@LaunchedEffect
        list.scrollToItem(0)
        snapshotFlow { current.isLoading }.first { !it }
        if (!current.isEmptyLibrary) searchFocus.requestWhenAttached()
        consumeFocusSearch()
    }
    val header = rememberHeaderState()
    val barInset = LocalBottomBarInset.current
    val headActions: @Composable () -> Unit = {
        if (!state.isEmptyLibrary) {
            if (shelf) {
                IconButton(
                    R.drawable.ic_book,
                    stringResource(R.string.recipes_cookbooks),
                    actions.onOpenCookbooks,
                    place = IconButtonPlace.Header,
                )
                IconButton(
                    R.drawable.ic_bookmark,
                    stringResource(R.string.recipes_saved_open),
                    actions.onOpenSaved,
                    place = IconButtonPlace.Header,
                )
            }
            IconButton(
                R.drawable.ic_sliders,
                stringResource(R.string.recipes_filter),
                { filtering = true },
                place = IconButtonPlace.Header,
                dot = state.filter.hasFiltersOrSort,
            )
        }
    }
    Box(modifier.fillMaxSize()) {
        RecipeGrid(
            recipes = state.recipes,
            onOpen = actions.onOpenRecipe,
            onLongClick = actions.onRecipeMenu,
            state = list,
            // Search results scan better as a list of names.
            asRows = state.filter.query.isNotBlank(),
            empty = if (state.isEmptyLibrary) ({ cardWidth -> FirstRecipe(cardWidth, actions.onAddRecipe) }) else null,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = barInset + FloatingButtonRoom),
            header = { columns ->
                item(key = "header") { Header(state, actions, header, searchFocus, headActions) }
                if (shelf && state.showsCookbooks) {
                    item(key = "cookbooks") {
                        CookbookShelf(state.cookbooks, actions.onOpenCookbook, actions.onNewCookbook, Modifier.animateOpenRow(this))
                    }
                    item(key = "allRecipes") {
                        SectionTitle(
                            stringResource(R.string.recipes_all),
                            Modifier
                                .animateOpenRow(this)
                                .pageColumn(PageMaxWidth)
                                .padding(top = SectionGap),
                        )
                    }
                }
                body(state, actions, columns)
            },
        )
        TopBar(
            title = stringResource(R.string.nav_recipes),
            collapsed = header.collapsed,
            raised = list.canScrollBackward,
            columnWidth = PageMaxWidth,
            scrolled = list::scrolledBeneath,
            actions = { headActions() },
        )
        FloatingButton(stringResource(R.string.recipes_add_short), R.drawable.ic_add, actions.onAddRecipe)
    }
    if (filtering) FilterSheet(state = state, actions = actions, onDismiss = { filtering = false })
}

private fun LazyListScope.body(state: RecipesUiState, actions: RecipesActions, columns: Int) {
    when {
        state.isLoading -> {
            recipeGridSkeletons(columns)
        }

        state.recipes.isEmpty() && state.mealNames()?.isEmpty() == true -> {
            item(key = "mealUnfiled") {
                EmptyState(
                    text = stringResource(R.string.recipes_meal_empty_title),
                    actionLabel = stringResource(R.string.recipes_clear_filters),
                    onAction = actions.onClearFilters,
                    modifier =
                        Modifier
                            .animateOpenRow(this)
                            .pageColumn(PageMaxWidth),
                )
            }
        }

        state.recipes.isEmpty() && (state.filter.hasFilters || state.filter.query.isNotBlank()) -> {
            item(key = "noResults") {
                EmptyState(
                    text = stringResource(R.string.recipes_no_results_title),
                    // Says what it undoes: a search alone is cleared, filters are reset.
                    actionLabel =
                        stringResource(
                            if (state.filter.hasFilters) R.string.recipes_clear_filters else R.string.recipes_clear_search,
                        ),
                    onAction = {
                        actions.onQueryChange("")
                        actions.onClearFilters()
                    },
                    modifier =
                        Modifier
                            .animateOpenRow(this)
                            .pageColumn(PageMaxWidth),
                )
            }
        }

        // An empty library shows where its first recipe will stand, in the grid's own place.
    }
}

/** The first card's place, and a word on the way most recipes come in: shared from another app. */
@Composable
private fun FirstRecipe(cardWidth: Dp, onAdd: () -> Unit) {
    Column {
        SlotCard(
            title = stringResource(R.string.first_recipe_title),
            meta = stringResource(R.string.recipes_first_ways),
            onClick = onAdd,
            modifier = Modifier.width(cardWidth),
        )
        Text(
            shareTip(),
            style = AromaTheme.type.bodySmall,
            modifier = Modifier.padding(top = GridRowGap),
        )
    }
}

@Composable
private fun Header(
    state: RecipesUiState,
    actions: RecipesActions,
    header: HeaderState,
    searchFocus: FocusRequester?,
    headActions: @Composable () -> Unit,
) {
    val count =
        state.recipes.size.takeUnless { state.isLoading || state.isEmptyLibrary }?.let { total ->
            pluralStringResource(R.plurals.recipe_count, total, total)
        }
    val narrowed = narrowedBy(state.filter).joinToString(", ").takeIf { it.isNotEmpty() }
    val subtitle = listOfNotNull(count, narrowed).joinToString(SEPARATOR).takeIf { it.isNotEmpty() }
    Column(
        Modifier
            .pageColumn(PageMaxWidth)
            .padding(bottom = HeaderGap),
    ) {
        LargeHeader(
            title = stringResource(R.string.nav_recipes),
            state = header,
            subtitle = subtitle?.let { { Subtitle(it) } },
            actions = { headActions() },
        )
        if (!state.isEmptyLibrary) {
            PillField(
                value = state.filter.query,
                onValueChange = actions.onQueryChange,
                placeholder = stringResource(R.string.search_recipes_hint),
                focusRequester = searchFocus,
                modifier =
                    Modifier
                        .pageColumn()
                        .padding(start = PageMargin, end = PageMargin, top = Space.s16),
            )
        }
    }
}

/** Labels as the filter sheet names them, the kind of dish first. */
@Composable
private fun narrowedBy(filter: RecipeFilter): List<String> {
    val quick = stringResource(R.string.recipes_quick)
    val saved = stringResource(R.string.recipes_saved)
    val longAgo = stringResource(R.string.recipes_long_ago)
    val meal = filter.meal?.let { mealLabel(it) }
    return listOfNotNull(meal, quick.takeIf { filter.quick }, saved.takeIf { filter.favoritesOnly }, longAgo.takeIf { filter.longAgo }) +
        filter.categories.map { it.name } +
        filter.tags.map { it.name }
}

@Composable
private fun CookbookShelf(cookbooks: List<CookbookCover>, onOpen: (Cookbook) -> Unit, onNew: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.pageColumn(PageMaxWidth)) {
        SectionTitle(
            stringResource(R.string.recipes_cookbooks),
            actionLabel = stringResource(R.string.cookbook_new),
            onAction = onNew,
        )
        // Names are usually short, so covers take only as many title lines as the longest needs.
        val lines = rememberTitleLines(cookbooks.map { it.cookbook.name }, CarouselCardWidth, least = 1)
        val row = rememberLazyListState()
        SideArrows(row, CarouselPhotoMiddle) {
            LazyRow(
                state = row,
                contentPadding = PaddingValues(horizontal = PageMargin),
                horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
            ) {
                items(cookbooks, key = { it.cookbook.id }) { cover ->
                    CookbookCard(
                        cover = cover,
                        onClick = { onOpen(cover.cookbook) },
                        titleLines = lines,
                        modifier = Modifier.width(CarouselCardWidth),
                    )
                }
            }
        }
    }
}

/** Mirrors the filing sheet's groups; choices apply at once and the footer shows the live count. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(state: RecipesUiState, actions: RecipesActions, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val filter = state.filter
    val meals = state.meals
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.recipes_filter),
        sheetState = sheetState,
        titleAction = {
            AnimatedVisibility(visible = filter.hasFiltersOrSort, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
                TextAction(stringResource(R.string.recipes_reset), onClick = actions.onResetFilters)
            }
        },
    ) {
        SheetGroups(
            button = {
                PrimaryButton(
                    text = pluralStringResource(R.plurals.recipes_show, state.recipes.size, state.recipes.size),
                    onClick = { scope.hideThen(sheetState, onDismiss) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            SheetGroup(stringResource(R.string.organizers_meal)) {
                Pills(Modifier.selectableGroup()) {
                    Segment(
                        text = stringResource(R.string.recipes_all_kinds),
                        selected = filter.meal == null,
                        onClick = { filter.meal?.let(actions.onToggleMeal) },
                        filled = true,
                    )
                    meals.forEach { meal ->
                        Segment(mealLabel(meal), filter.meal == meal, {
                            if (filter.meal !=
                                meal
                            ) {
                                actions.onToggleMeal(meal)
                            }
                        }, filled = true)
                    }
                }
            }
            SheetGroup(stringResource(R.string.recipes_narrow)) {
                Pills {
                    Segment(stringResource(R.string.recipes_quick), filter.quick, actions.onToggleQuick, filled = true)
                    Segment(stringResource(R.string.recipes_saved), filter.favoritesOnly, actions.onToggleFavorites, filled = true)
                    Segment(stringResource(R.string.recipes_long_ago), filter.longAgo, actions.onToggleLongAgo, filled = true)
                }
            }
            listOf(OrganizerKind.Category, OrganizerKind.Tag).forEach { kind ->
                val options = state.choices(kind)
                if (options.isNotEmpty()) {
                    val chosen = filter.selected(kind)
                    SheetGroup(stringResource(kind.labelRes())) {
                        Pills {
                            options.forEach { option ->
                                val isChosen = chosen.any { it.id == option.id }
                                Segment(option.name, isChosen, { actions.onToggleOrganizer(kind, option) }, filled = true)
                            }
                        }
                    }
                }
            }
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

private fun OrganizerKind.labelRes() =
    when (this) {
        OrganizerKind.Category -> R.string.recipes_categories
        OrganizerKind.Tag -> R.string.recipes_tags
    }

private fun RecipeSort.labelRes() =
    when (this) {
        RecipeSort.Newest -> R.string.sort_newest
        RecipeSort.Name -> R.string.sort_name
        RecipeSort.Rating -> R.string.sort_rating
        RecipeSort.LastMade -> R.string.sort_last_made
        RecipeSort.Random -> R.string.sort_random
    }
