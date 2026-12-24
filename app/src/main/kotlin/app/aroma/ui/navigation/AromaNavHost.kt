package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
import app.aroma.feature.settings.LicensesScreen
import app.aroma.ui.appContainer
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.reducedMotion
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
    val pages = remember { PagesInView() }

    val ownPageOf = top?.destination?.tab()
    var lastTab by rememberSaveable { mutableStateOf(Tab.Home) }
    LaunchedEffect(ownPageOf) {
        if (ownPageOf == null) return@LaunchedEffect
        lastTab = ownPageOf
        if (ownPageOf != Tab.MealPlan) requests.pastDaysOpen = false
    }
    EventEffect(launches, requests::open)

    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val quiet = reducedMotion()
        NavHost(
            nav,
            startDestination = HomeRoute,
            modifier = Modifier.fillMaxSize(),
            enterTransition = Transitions.enter,
            exitTransition = Transitions.exit,
            popEnterTransition = Transitions.popEnter,
            popExitTransition = Transitions.popExit,
            predictivePopEnterTransition = if (quiet) Transitions.predictiveFadeIn else Transitions.predictivePopEnter,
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
            composable<CollectionRoute> { Page(it, pages) { CollectionDestination(it.toRoute(), nav, snackbar) } }
            composable<PantryRoute> { Page(it, pages) { PantryDestination(nav, snackbar) } }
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
        Tabs(selected = ownPageOf ?: lastTab, ownPage = ownPageOf != null, pages, nav)
        UpdateMessages(appContainer().updates, snackbar)
        Snackbars(snackbar, top?.destination, pages)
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
            val page = above.firstOrNull { it.tab == selected } ?: above.first()
            TabBar(
                selected = selected,
                onSelect = nav::navigateToTab,
                navigationInset = navigationInset(),
                raised = { page.lift?.raised == true },
                onReselect = ::reselect,
                modifier = Modifier.graphicsLayer { alpha = if (above.size == inView.size) 1f else above.first().shown.value },
            )
        }
    }
}

@Composable
private fun BoxScope.Snackbars(snackbar: SnackbarHostState, page: NavDestination?, pages: PagesInView) {
    val barShown = page?.tab() != null && !LocalWindowLayout.current.tabsAtSide && !WindowInsets.isImeVisible
    val lift by animateDpAsState(
        when {
            barShown -> barInset() + Space.s8
            page?.hasRoute(RecipeRoute::class) == true || page?.hasRoute(EditorRoute::class) == true -> actionBarInset() + Space.s8
            page?.hasRoute(CookRoute::class) == true -> actionBarInset(tall = true) + Space.s8
            else -> navigationInset() + Space.s16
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
        Modifier.align(Alignment.BottomCenter).padding(start = start).offset { IntOffset(0, -lift.roundToPx()) },
    )
}

@Composable
private fun navigationInset(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
@ReadOnlyComposable
internal fun railInset(): Dp = if (LocalWindowLayout.current.tabsAtSide) RailWidth else 0.dp

@Composable
internal fun barInset(): Dp = navigationInset() + if (LocalWindowLayout.current.tabsAtSide) 0.dp else TabBarHeight

/**
 * A tab's own page starts at the top when it is chosen from another tab; going back leaves it where it was. A page left
 * open in a tab comes back as it was, unless the tab's [ownPage] is asked for: the search, a day of the plan, a list.
 * Even then cooking stays open, and so does what is being typed.
 */
fun NavController.navigateToTab(tab: Tab, ownPage: Boolean = false) {
    val before = currentBackStackEntry
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    val underWay =
        currentDestination?.let { it.hasRoute<CookRoute>() || it.hasRoute<EditorRoute>() || it.hasRoute<AddRecipeRoute>() } == true
    if (ownPage && !underWay) popBackStack(tab.route::class, inclusive = false)
    val page = currentBackStackEntry?.takeIf { it != before && it.destination.hasRoute(tab.route::class) } ?: return
    page.savedStateHandle[VISIT] = (page.savedStateHandle.get<Int>(VISIT) ?: 0) + 1
}

internal const val VISIT = "visit"
