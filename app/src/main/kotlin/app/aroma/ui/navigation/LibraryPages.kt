package app.aroma.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.AppContainer
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Meal
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.SavedCover
import app.aroma.core.model.enumOrNull
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.has
import app.aroma.feature.home.HomeLayoutEvent
import app.aroma.feature.home.HomeLayoutViewModel
import app.aroma.feature.home.recipeQuery
import app.aroma.feature.pantry.PantryActions
import app.aroma.feature.pantry.PantryEvent
import app.aroma.feature.pantry.PantryScreen
import app.aroma.feature.pantry.PantryViewModel
import app.aroma.feature.recipe.RecipeMenuState
import app.aroma.feature.recipes.CollectionActions
import app.aroma.feature.recipes.CollectionKind
import app.aroma.feature.recipes.CollectionScreen
import app.aroma.feature.recipes.CollectionViewModel
import app.aroma.feature.recipes.CollectionsPane
import app.aroma.feature.recipes.CookbookEditorSheet
import app.aroma.feature.recipes.CookbookEditorViewModel
import app.aroma.feature.recipes.CookbooksActions
import app.aroma.feature.recipes.CookbooksScreen
import app.aroma.feature.recipes.CookbooksViewModel
import app.aroma.feature.recipes.PickRecipesSheet
import app.aroma.feature.recipes.PickRecipesViewModel
import app.aroma.feature.recipes.PickTarget
import app.aroma.feature.recipes.RecipesActions
import app.aroma.feature.recipes.RecipesScreen
import app.aroma.feature.recipes.RecipesViewModel
import app.aroma.feature.recipes.cookbookTarget
import app.aroma.feature.recipes.recipesIn
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.SidePaneWidth
import app.aroma.ui.theme.LocalWindowLayout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

private fun routeOf(cover: CookbookCover) =
    cover.cookbook.let { CollectionRoute(CollectionKind.Cookbook, it.name, it.id, it.description, cover.photos.isNotEmpty()) }

private fun routeOf(saved: SavedCover?, name: String) =
    CollectionRoute(CollectionKind.Saved, name, pictured = saved?.photos?.isNotEmpty() == true)

fun NavController.openCookbook(cover: CookbookCover) = navigate(routeOf(cover))

@Composable
internal fun RecipesDestination(nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val vm = aromaViewModel { RecipesViewModel(recipes, organizers, cookbooks) }
    val state by vm.state.collectAsStateWithLifecycle()
    val messages = rememberMessages(snackbar)
    val menu = rememberRecipeMenu(nav, messages)
    var newCookbook by rememberSaveable { mutableStateOf(false) }
    val wide = LocalWindowLayout.current.wide
    var beside by rememberSerializable { mutableStateOf<CollectionRoute?>(null) }
    // When the window gets narrower, a cookbook open beside the library goes on as a page of its own.
    LaunchedEffect(wide) {
        if (!wide) {
            beside?.let { nav.navigate(it) }
            beside = null
        }
    }
    // Home leads to the library itself, so a cookbook open beside it closes.
    LaunchedEffect(requests.search, requests.allRecipes) {
        if (requests.search || requests.allRecipes) beside = null
        requests.allRecipes = false
    }
    val savedName = stringResource(R.string.recipes_saved)
    val actions =
        RecipesActions(
            onQueryChange = vm::onQueryChange,
            onChooseMeal = vm::chooseMeal,
            onToggleQuick = vm::toggleQuick,
            onFavoritesOnly = vm::setFavoritesOnly,
            onToggleLongAgo = vm::toggleLongAgo,
            onToggleOrganizer = vm::toggleOrganizer,
            onSortChange = vm::setSort,
            onClearFilters = vm::clearFilters,
            onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
            onRecipeMenu = menu::open,
            onOpenCookbook = nav::openCookbook,
            onNewCookbook = { newCookbook = true },
            onOpenCookbooks = { nav.navigate(CookbooksRoute) },
            onOpenSaved = { nav.navigate(routeOf(state.saved, savedName)) },
            onAddRecipe = { nav.navigate(AddRecipeRoute()) },
            onWriteRecipe = { name -> nav.navigate(EditorRoute(UUID.randomUUID().toString(), newName = name)) },
        )
    BackHandler(enabled = beside != null) { beside = null }
    Row(Modifier.fillMaxSize()) {
        if (wide) {
            CollectionsPane(
                cookbooks = state.cookbooks,
                saved = state.saved,
                cookbook = beside?.id?.takeIf { beside?.kind == CollectionKind.Cookbook },
                favoritesShown = beside?.kind == CollectionKind.Saved,
                onShowAll = { beside = null },
                onShowFavorites = { beside = routeOf(state.saved, savedName) },
                onShowCookbook = { beside = routeOf(it) },
                onNewCookbook = { newCookbook = true },
                modifier = Modifier.width(SidePaneWidth),
            )
        }
        Box(Modifier.weight(1f)) {
            val route = beside
            if (route == null) {
                RecipesScreen(
                    state = state,
                    actions = actions,
                    focusSearch = requests.search,
                    onFocusSearchConsume = { requests.search = false },
                    shelf = !wide,
                )
            } else {
                val close = { beside = null }
                key(route.id) { CollectionPage(route, nav, messages, menu, onClose = close, beside = true, onBrowse = close) }
            }
        }
    }
    if (newCookbook) CookbookEditor(cookbook = null, onClose = { newCookbook = false })
}

@Composable
internal fun CollectionDestination(route: CollectionRoute, nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val messages = rememberMessages(snackbar)
    val menu = rememberRecipeMenu(nav, messages)
    CollectionPage(
        route = route,
        nav = nav,
        messages = messages,
        menu = menu,
        onClose = { nav.popBackStack() },
        onBrowse = { requests.open(LaunchRequest.AllRecipes) },
    )
}

@Composable
private fun CollectionPage(
    route: CollectionRoute,
    nav: NavController,
    messages: Messages,
    menu: RecipeMenuState,
    onClose: () -> Unit,
    beside: Boolean = false,
    onBrowse: (() -> Unit)? = null,
) {
    val vm = aromaViewModel(key = route.id) { collection(route) }
    val state by vm.state.collectAsStateWithLifecycle()
    val cookbook = state.cookbook
    val name = cookbook?.name ?: route.name
    var editing by rememberSaveable { mutableStateOf(false) }
    var filling by rememberSaveable { mutableStateOf(false) }
    val home = aromaViewModel { HomeLayoutViewModel(settings, recipes, cookbooks) }
    val blocks by home.home.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    EventEffect(home.failures, messages::show)
    EventEffect(home.events) { event ->
        if (event is HomeLayoutEvent.Pinned) messages.show(R.string.home_pinned)
        if (event is HomeLayoutEvent.Removed) {
            messages.offerUndo(resources.getString(R.string.home_removed, event.block.title ?: name)) { home.restore(event) }
        }
    }
    val close by rememberUpdatedState(onClose)
    LifecycleResumeEffect(state.isDeleted, editing) {
        if (state.isDeleted && !editing) close()
        onPauseOrDispose {}
    }
    // A meal is on Home as the day's ideas, and a section of Home is there already.
    val (section, source) =
        when (route.kind) {
            CollectionKind.Cookbook -> HomeKind.Cookbook to route.id
            CollectionKind.Saved -> HomeKind.Saved to null
            CollectionKind.Meal, CollectionKind.Section -> null to null
        }
    CollectionScreen(
        kind = route.kind,
        name = name,
        description = cookbook?.description ?: route.description,
        state = state,
        onHome = section?.let { blocks?.has(it, source) },
        photosCome = route.pictured,
        actions =
            CollectionActions(
                onBack = onClose.takeUnless { beside },
                onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
                onRecipeMenu = menu::open,
                onEdit = if (route.kind == CollectionKind.Cookbook) ({ editing = true }) else null,
                onToggleHome = { section?.let { home.togglePin(it, source) } },
                onAddRecipes = if (cookbook?.rule is CookbookRule.Filed) ({ filling = true }) else null,
                onBrowse = onBrowse,
            ),
    )
    if (editing && cookbook != null) CookbookEditor(cookbook, onClose = { editing = false })
    if (filling && cookbook != null) {
        PickRecipes(cookbook.id, messages, onClose = { filling = false }) { cookbookTarget(cookbook.id, cookbooks, organizers, recipes) }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun AppContainer.collection(route: CollectionRoute): CollectionViewModel {
    fun following(query: Flow<RecipeQuery?>) =
        query.distinctUntilChanged().flatMapLatest { if (it == null) flowOf(emptyList()) else recipes.recipes(it) }

    return when (route.kind) {
        // A deleted cookbook keeps its recipes in view until its page has closed.
        CollectionKind.Cookbook -> {
            val held = recipes.recipes(RecipeQuery(cookbook = route.id)).filter { it.isNotEmpty() || cookbooks.get(route.id) != null }
            CollectionViewModel({ held }, cookbooks.cookbook(route.id), organizers.organizers())
        }

        CollectionKind.Saved -> {
            CollectionViewModel({ recipes.recipes(RecipeQuery(favoritesOnly = true)) })
        }

        CollectionKind.Meal -> {
            CollectionViewModel({ following(organizers.organizers().map { known -> enumOrNull<Meal>(route.id)?.recipesIn(known) }) })
        }

        CollectionKind.Section -> {
            CollectionViewModel({ today ->
                following(settings.settings.map { app -> app.home.firstOrNull { it.id == route.id }?.recipeQuery(today) })
            })
        }
    }
}

@Composable
internal fun CookbooksDestination(nav: NavController) {
    val vm = aromaViewModel { CookbooksViewModel(cookbooks) }
    val covers by vm.covers.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val savedName = stringResource(R.string.recipes_saved)
    var newCookbook by rememberSaveable { mutableStateOf(false) }
    CookbooksScreen(
        cookbooks = covers,
        saved = saved,
        actions =
            CookbooksActions(
                onBack = { nav.popBackStack() },
                onOpen = nav::openCookbook,
                onOpenSaved = { nav.navigate(routeOf(saved, savedName)) },
                onNew = { newCookbook = true },
            ),
    )
    if (newCookbook) CookbookEditor(cookbook = null, onClose = { newCookbook = false })
}

@Composable
private fun CookbookEditor(cookbook: Cookbook?, onClose: () -> Unit) {
    val opening = rememberSaveable { UUID.randomUUID().toString() }
    val vm = aromaViewModel(key = opening) { CookbookEditorViewModel(cookbooks, organizers, cookbook?.id) }
    val state by vm.state.collectAsStateWithLifecycle()
    CookbookEditorSheet(cookbook, state, onSave = vm::save, onDelete = vm::delete, onDismiss = onClose)
}

@Composable
fun PickRecipes(id: String, messages: Messages, onClose: () -> Unit, target: AppContainer.() -> Flow<PickTarget?>) {
    val vm = aromaViewModel(key = "pick-$id") { PickRecipesViewModel(recipes, target()) }
    val state by vm.state.collectAsStateWithLifecycle()
    // What was typed the last time is gone when the sheet opens again.
    LaunchedEffect(vm) { vm.search("") }
    EventEffect(vm.failures, messages::show)
    PickRecipesSheet(state, onSearch = vm::search, onToggle = vm::toggle, onDismiss = onClose)
}

@Composable
internal fun PantryDestination(nav: NavController) {
    val vm = aromaViewModel { PantryViewModel(pantry, recipes, shopping, settings, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val messages = rememberMessages(snackbar)
    val menu = rememberRecipeMenu(nav, messages)
    val haptics = LocalHapticFeedback.current
    EventEffect(vm.failures, messages::show)
    EventEffect(vm.events) { event ->
        when (event) {
            is PantryEvent.Cleared -> {
                messages.offerUndo(R.string.pantry_cleared) { vm.restore(event.before) }
            }

            is PantryEvent.AddedToList -> {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                messages.addedToList(event.listName)
            }
        }
    }
    PantryScreen(
        state = state,
        snackbar = snackbar,
        actions =
            PantryActions(
                onBack = { nav.popBackStack() },
                onQueryChange = vm::onQueryChange,
                onAdd = vm::add,
                onToggle = vm::toggle,
                onClear = vm::clearFoods,
                onChooseMeal = vm::chooseMeal,
                onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
                onRecipeMenu = menu::open,
                onBuy = vm::buy,
                onToggleStaple = vm::toggleStaple,
                onResetStaples = vm::resetStaples,
                onAddRecipe = { nav.navigate(AddRecipeRoute()) },
            ),
    )
}
