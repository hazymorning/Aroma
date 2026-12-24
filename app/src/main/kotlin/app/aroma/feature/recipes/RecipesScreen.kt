package app.aroma.feature.recipes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CardCarousel
import app.aroma.ui.components.CardPage
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.CookbookCard
import app.aroma.ui.components.FloatingButton
import app.aroma.ui.components.FloatingButtonRoom
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.Pills
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.ResetAction
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SlotCard
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.cardRows
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.noCards
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeCards
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.shareTip
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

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

    val hasFiltersOrSort: Boolean
        get() = hasFilters || sort != RecipeSort.Newest
}

data class RecipesUiState(
    val filter: RecipeFilter = RecipeFilter(),
    val recipes: List<RecipeSummary> = emptyList(),
    val isLoading: Boolean = true,
    /** No recipe at all, rather than none that matches: there is nothing to search, filter or count yet. */
    val isEmptyLibrary: Boolean = false,
    val organizers: Organizers = Organizers(),
    val cookbooks: List<CookbookCover> = emptyList(),
) {
    /**
     * Meals of the day show even before anything is filed under them, so the filter can be discovered.
     * Other kinds, such as dessert, appear once a recipe is filed under them.
     */
    val meals: List<Meal>
        get() = Meal.CHOICES.filter { it in MealsOfTheDay || it.namesIn(organizers).isNotEmpty() }

    val isMealUnfiled: Boolean
        get() = filter.meal?.namesIn(organizers)?.isEmpty() == true

    /** Hidden while searching or filtering so the matches come first. */
    val showsCookbooks: Boolean
        get() = cookbooks.isNotEmpty() && !filter.narrows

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
    val onResetFilters: () -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onOpenCookbook: (Cookbook) -> Unit = {},
    val onNewCookbook: () -> Unit = {},
    val onOpenCookbooks: () -> Unit = {},
    val onOpenSaved: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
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
    val list = rememberLazyListState()
    FollowTabBar(list)
    val header = rememberHeaderState(list)
    val searchFocus = remember { FocusRequester() }
    val consumeFocusSearch by rememberUpdatedState(onFocusSearchConsume)
    // The search on Home leads here, to type at once. A library without recipes has no field to type in.
    LaunchedEffect(focusSearch, state.isLoading) {
        if (!focusSearch || state.isLoading) return@LaunchedEffect
        list.scrollToItem(0)
        if (!state.isEmptyLibrary) searchFocus.requestWhenAttached()
        consumeFocusSearch()
    }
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
    Box(Modifier.fillMaxSize()) {
        CardPage(list, endSpace = LocalBottomBarInset.current + FloatingButtonRoom) { columns ->
            item(key = "header") { Header(state, actions, header, searchFocus, headActions) }
            if (shelf && state.showsCookbooks) {
                item(key = "cookbooks") {
                    CookbookShelf(state.cookbooks, actions.onOpenCookbook, actions.onNewCookbook, Modifier.animateOpenRow(this))
                }
                item(key = "allRecipes") {
                    SectionTitle(
                        stringResource(R.string.recipes_all),
                        Modifier.animateOpenRow(this).pageColumn(PageMaxWidth).padding(top = SectionGap),
                    )
                }
            }
            when {
                state.isLoading -> recipeGridSkeletons(columns)
                state.recipes.isEmpty() -> nothingToSee(state, actions, columns)
                state.filter.query.isNotBlank() -> recipeRows(state.recipes, actions)
                else -> recipeCards(state.recipes, columns, actions.onOpenRecipe, actions.onRecipeMenu)
            }
        }
        TopBar(
            title = stringResource(R.string.nav_recipes),
            collapsed = header.collapsed,
            columnWidth = PageMaxWidth,
            scrolled = list::scrolledBeneath,
            actions = headActions,
        )
        FloatingButton(stringResource(R.string.action_add), R.drawable.ic_add, actions.onAddRecipe)
    }
    if (filtering) FilterSheet(state = state, actions = actions, onDismiss = { filtering = false })
}

/** A library without recipes shows the place of its first one, and how most come in: shared from another app. */
private fun LazyListScope.nothingToSee(state: RecipesUiState, actions: RecipesActions, columns: Int) {
    val clear = {
        actions.onQueryChange("")
        actions.onClearFilters()
    }
    when {
        state.isEmptyLibrary -> {
            cardRows(listOf("first"), columns, key = { it }) {
                SlotCard(
                    title = stringResource(R.string.first_recipe_title),
                    meta = stringResource(R.string.recipes_first_ways),
                    onClick = actions.onAddRecipe,
                    modifier = Modifier.weight(1f),
                )
            }
            item(key = "shareTip") {
                Text(
                    shareTip(),
                    style = AromaTheme.type.bodySmall,
                    modifier =
                        Modifier
                            .pageColumn(PageMaxWidth)
                            .padding(start = PageMargin, end = PageMargin, top = GridRowGap)
                            .animateRow(this),
                )
            }
        }

        state.isMealUnfiled -> {
            noCards(R.string.recipes_meal_empty_title, R.string.recipes_clear_filters, actions.onClearFilters)
        }

        state.filter.hasFilters -> {
            noCards(R.string.recipes_no_results_title, R.string.recipes_clear_filters, clear)
        }

        state.filter.query.isNotBlank() -> {
            noCards(R.string.recipes_no_results_title, R.string.recipes_clear_search, clear)
        }
    }
}

/** What a search finds is a list of names, which reads faster than cards. */
private fun LazyListScope.recipeRows(recipes: List<RecipeSummary>, actions: RecipesActions) {
    itemsIndexed(recipes, key = { _, recipe -> "row-${recipe.id}" }, contentType = { _, _ -> "row" }) { index, recipe ->
        Box(
            Modifier.pageColumn(PageMaxWidth).padding(top = if (index == 0) 0.dp else Space.s12).animateRow(this),
        ) {
            RecipeRow(
                recipe = recipe,
                onClick = { actions.onOpenRecipe(recipe) },
                onLongClick = { actions.onRecipeMenu(recipe, it) },
                modifier = Modifier.pageColumn().padding(horizontal = PageMargin),
            )
        }
    }
}

@Composable
private fun Header(
    state: RecipesUiState,
    actions: RecipesActions,
    header: HeaderState,
    searchFocus: FocusRequester,
    headActions: @Composable () -> Unit,
) {
    val counted = !state.isLoading && !state.isEmptyLibrary
    val count = if (counted) pluralStringResource(R.plurals.recipe_count, state.recipes.size, state.recipes.size) else null
    val narrowed = narrowedBy(state.filter).joinToString(", ").ifEmpty { null }
    val subtitle = listOfNotNull(count, narrowed).joinToString(SEPARATOR).ifEmpty { null }
    Column(Modifier.pageColumn(PageMaxWidth).padding(bottom = HeaderGap)) {
        LargeHeader(
            title = stringResource(R.string.nav_recipes),
            state = header,
            subtitle = subtitle?.let { { Subtitle(it) } },
            actions = headActions,
        )
        if (!state.isEmptyLibrary) {
            SearchField(
                value = state.filter.query,
                onValueChange = actions.onQueryChange,
                focusRequester = searchFocus,
                modifier = Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s16),
            )
        }
    }
}

@Composable
@ReadOnlyComposable
private fun narrowedBy(filter: RecipeFilter): List<String> =
    listOfNotNull(
        filter.meal?.let { mealLabel(it) },
        stringResource(R.string.recipes_quick).takeIf { filter.quick },
        stringResource(R.string.recipes_saved).takeIf { filter.favoritesOnly },
        stringResource(R.string.recipes_long_ago).takeIf { filter.longAgo },
    ) + (filter.organizers.categories + filter.organizers.tags).map { it.name }

@Composable
private fun CookbookShelf(cookbooks: List<CookbookCover>, onOpen: (Cookbook) -> Unit, onNew: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.pageColumn(PageMaxWidth)) {
        SectionTitle(
            stringResource(R.string.recipes_cookbooks),
            action = HeaderAction(R.drawable.ic_add, stringResource(R.string.cookbook_new), onNew),
        )
        CardCarousel(cookbooks, key = { it.cookbook.id }, name = { it.cookbook.name }, leastLines = 1) { cover, titleLines, card ->
            CookbookCard(cover, onClick = { onOpen(cover.cookbook) }, modifier = card, titleLines = titleLines)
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
        titleAction = { ResetAction(visible = filter.hasFiltersOrSort, onReset = actions.onResetFilters) },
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
        RecipeSort.Random -> R.string.home_kind_random
    }
