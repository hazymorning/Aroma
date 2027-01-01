package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.aroma.LaunchRequest
import app.aroma.data.attempt
import app.aroma.feature.cook.CookingBarViewModel
import app.aroma.feature.cook.cookingBarHeight
import app.aroma.feature.cook.turnsInHead
import app.aroma.feature.settings.LicensesScreen
import app.aroma.ui.appContainer
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.BarGap
import app.aroma.ui.components.BelowGlass
import app.aroma.ui.components.LocalBackdrop
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.actionBarLift
import app.aroma.ui.components.barLift
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.components.rememberBackdrop
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import kotlinx.coroutines.flow.Flow

@Composable
internal fun AromaNavHost(launches: Flow<LaunchRequest>) {
    val nav = rememberNavController()
    val top by nav.currentBackStackEntryAsState()
    val snackbar = remember { SnackbarHostState() }
    val home = rememberSaveable(saver = HomeEditing.Saver) { HomeEditing() }
    val requests = remember(nav, home) { PageRequests(nav, home) }
    val cooking = aromaViewModel { CookingBarViewModel(recipes, cooking, timers) }
    val cookingBar = cooking.bar.collectAsStateWithLifecycle()
    val pages = remember(cookingBar) { PagesInView(cookingBar) }

    val ownPageOf = top?.destination?.tab()
    var lastTab by rememberSaveable { mutableStateOf(Tab.Home) }
    LaunchedEffect(ownPageOf) {
        if (ownPageOf == null) return@LaunchedEffect
        lastTab = ownPageOf
        if (ownPageOf != Tab.MealPlan) requests.pastDaysOpen = false
    }
    EventEffect(launches, requests::open)
    LoadPhotosAhead()

    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val quiet = reducedMotion()
        val backdrop = rememberBackdrop()
        BelowGlass(backdrop, Modifier.fillMaxSize()) {
            NavHost(
                nav,
                startDestination = HomeRoute,
                modifier = Modifier.fillMaxSize(),
                enterTransition = Transitions.enter,
                exitTransition = { ExitTransition.KeepUntilTransitionsFinished },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = Transitions.popExit,
                predictivePopEnterTransition = { EnterTransition.None },
                predictivePopExitTransition = if (quiet) Transitions.predictiveFadeOut else Transitions.predictivePopExit,
            ) {
                composable<HomeRoute> { TabPage(it, Tab.Home, pages) { HomeDestination(nav, snackbar, requests) } }
                composable<RecipesRoute> { TabPage(it, Tab.Recipes, pages) { RecipesDestination(nav, snackbar, requests) } }
                composable<MealPlanRoute> { TabPage(it, Tab.MealPlan, pages) { MealPlanDestination(nav, snackbar, requests) } }
                composable<ShoppingRoute> { TabPage(it, Tab.Shopping, pages) { ShoppingDestination(nav, requests) } }

                composable<RecipeRoute> { entry ->
                    Page(entry, pages) { RecipeDestination(entry.toRoute<RecipeRoute>().id, nav, snackbar, onTop = top?.id == entry.id) }
                }
                composable<CookbooksRoute> { Page(it, pages) { CookbooksDestination(nav) } }
                composable<CollectionRoute> { Page(it, pages) { CollectionDestination(it.toRoute(), nav, snackbar, requests) } }
                composable<PantryRoute> { Page(it, pages) { PantryDestination(nav) } }
                composable<SettingsRoute> { Page(it, pages) { SettingsDestination(nav, snackbar, requests) } }
                composable<OrganizersRoute> { Page(it, pages) { OrganizersDestination(nav, snackbar) } }
                composable<LicensesRoute> { Page(it, pages) { LicensesScreen(onBack = { nav.popBackStack() }) } }
                composable<AiSettingsRoute> { Page(it, pages) { AiSettingsDestination(nav, snackbar) } }
                composable<BackupRoute> { Page(it, pages) { BackupDestination(nav, snackbar) } }
                composable<MealieRoute> { Page(it, pages) { MealieDestination(nav, snackbar) } }
                composable<PrivacyRoute> { Page(it, pages) { PrivacyDestination(nav, snackbar) } }

                // Cooking, shopping, editing and adding fill the window, since the tabs would only lead away from them.
                composable<ShoppingModeRoute> { Page(it, pages, besideRail = false) { ShoppingModeDestination(it.toRoute(), nav) } }
                composable<CookRoute> { Page(it, pages, besideRail = false) { CookDestination(it.toRoute(), nav, snackbar) } }
                composable<AddRecipeRoute> {
                    Page(it, pages, besideRail = false) { AddRecipeDestination(it.toRoute(), nav, snackbar, requests) }
                }
                composable<EditorRoute> { Page(it, pages, besideRail = false) { EditorDestination(it.toRoute(), nav, snackbar) } }
            }
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            CookingBarHost(cooking, pages, nav, snackbar)
            Tabs(selected = ownPageOf ?: lastTab, ownPage = ownPageOf != null, pages, nav)
            UpdateMessages(appContainer().updates, snackbar)
            Snackbars(snackbar, top?.destination, pages)
        }
    }
}

/** Again whenever Aroma comes back: in the background it gives up the photos it has in memory. */
@Composable
private fun LoadPhotosAhead() {
    val ahead = appContainer().photosAhead
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(ahead, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // The page that is open comes first.
            withFrameNanos {}
            attempt { ahead.load() }
        }
    }
}

@Composable
private fun BoxScope.Tabs(selected: Tab, ownPage: Boolean, pages: PagesInView, nav: NavController) {
    fun reselect(tab: Tab) {
        if (ownPage) pages.reselected.tryEmit(tab) else nav.popBackStack(tab.route::class, inclusive = false)
    }
    val inView = pages.all.values.toList()
    if (LocalWindowLayout.current.tabsAtSide) {
        val beside = inView.filter { it.besideRail }
        if (beside.isEmpty()) return
        TabRail(
            selected = selected,
            onSelect = nav::navigateToTab,
            onReselect = ::reselect,
            modifier = Modifier.graphicsLayer { alpha = if (beside.size == inView.size) 1f else beside.maxOf { it.shown.value } },
        )
    } else {
        val above = inView.filter { it.tab != null }
        if (above.isEmpty()) return
        AnimatedVisibility(
            visible = !WindowInsets.isImeVisible,
            enter = fadeIn(Motion.edge()),
            exit = fadeOut(Motion.edge()),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            TabBar(
                selected = selected,
                onSelect = nav::navigateToTab,
                onReselect = ::reselect,
                modifier = Modifier.graphicsLayer { alpha = if (above.size == inView.size) 1f else above.first().shown.value },
            )
        }
    }
}

@Composable
private fun BoxScope.Snackbars(snackbar: SnackbarHostState, page: NavDestination?, pages: PagesInView) {
    val window = LocalWindowLayout.current
    val tabs = page?.tab() != null && (!window.tabsAtSide || pages.hasCookingBar) && !WindowInsets.isImeVisible
    val actions = !window.actionsInHead && (page?.hasRoute(RecipeRoute::class) == true || page?.hasRoute(EditorRoute::class) == true)
    val foods = !window.twoPanes && page?.hasRoute(PantryRoute::class) == true
    val turns = !window.turnsInHead && page?.hasRoute(CookRoute::class) == true
    val lift by animateDpAsState(
        when {
            tabs -> barInset(pages.hasCookingBar) + Space.s8
            actions || foods -> actionBarInset() + Space.s8
            turns -> actionBarInset(tall = true) + Space.s8
            else -> actionBarLift()
        },
        Motion.state(),
        label = "snackbarLift",
    )
    val start by animateDpAsState(
        if (pages.all.values.any { it.besideRail }) railInset() else 0.dp,
        Motion.state(),
        label = "snackbarStart",
    )
    AromaSnackbarHost(
        snackbar,
        Modifier
            .align(Alignment.BottomCenter)
            .imePadding()
            .padding(start = start)
            .offset { IntOffset(0, -lift.roundToPx()) },
    )
}

@Composable
@ReadOnlyComposable
internal fun railInset(): Dp = if (LocalWindowLayout.current.tabsAtSide) RailWidth else 0.dp

/** What covers the lower end of a tab's page: the tabs, and above them the bar of the dish being cooked. */
@Composable
internal fun barInset(cooking: Boolean): Dp {
    if (LocalWindowLayout.current.tabsAtSide) return if (cooking) barLift() + cookingBarHeight() else navigationInset()
    return barLift() + TabBarHeight + if (cooking) BarGap + cookingBarHeight() else 0.dp
}

/**
 * A tab's own page starts at the top when it is chosen from another tab; going back leaves it where it was. A page left
 * open in a tab comes back as it was, unless the tab's [ownPage] is asked for: the search, a day of the plan, a list.
 * Even then what is being typed stays open. Cook mode closes, as the bar above the tabs leads back to it.
 */
fun NavController.navigateToTab(tab: Tab, ownPage: Boolean = false) {
    if (currentDestination?.hasRoute<CookRoute>() == true) popBackStack()
    val before = currentBackStackEntry
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    val typing = currentDestination?.let { it.hasRoute<EditorRoute>() || it.hasRoute<AddRecipeRoute>() } == true
    if (ownPage && !typing) popBackStack(tab.route::class, inclusive = false)
    val page = currentBackStackEntry?.takeIf { it != before && it.destination.hasRoute(tab.route::class) } ?: return
    page.savedStateHandle[VISIT] = (page.savedStateHandle.get<Int>(VISIT) ?: 0) + 1
}

internal const val VISIT = "visit"

/** Cook mode is open only once, since one below another page would go on to show an old step. */
internal fun NavController.cook(recipeId: String, scale: Double) {
    if (currentDestination?.hasRoute<CookRoute>() == true) return
    navigate(CookRoute(recipeId, scale)) { popUpTo<CookRoute> { inclusive = true } }
}
