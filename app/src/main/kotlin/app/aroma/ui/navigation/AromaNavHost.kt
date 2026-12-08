package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.aroma.feature.settings.LicensesScreen
import app.aroma.ui.appContainer
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalScrollToTop
import app.aroma.ui.components.LocalTabBarLift
import app.aroma.ui.components.ScrollToTop
import app.aroma.ui.components.TabBarLift
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

@Composable
fun AromaNavHost(launch: LaunchRequest?, onLaunchConsume: () -> Unit, modifier: Modifier = Modifier) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val tab = destination?.tab()
    // Lifts snackbars above the tab bar, which hides while typing.
    val showBar = tab != null && !WindowInsets.isImeVisible
    val reselected = remember { MutableSharedFlow<Tab>(extraBufferCapacity = 1) }
    val snackbar = remember { SnackbarHostState() }

    // One-shot: Home's search opens the recipe tab with the field focused.
    val focusSearch = remember { mutableStateOf(false) }
    val openSearch = {
        focusSearch.value = true
        nav.navigateToTab(Tab.Recipes)
    }

    // One-shot from a shopping widget: its list, with "+" also focusing the add field.
    val shoppingRequest = remember { mutableStateOf<LaunchRequest.Shopping?>(null) }

    val planFocus = remember { PlanFocus() }
    // The tab whose pages are on top: a tab page names it, and a pushed page keeps the tab it was opened from.
    var lastTab by rememberSaveable { mutableStateOf(Tab.Home) }
    val stackTab = tab ?: lastTab
    LaunchedEffect(tab) {
        if (tab == null) return@LaunchedEffect
        lastTab = tab
        // Past days opened in the plan fold again once another tab is chosen; a page opened from the plan keeps them open.
        if (tab != Tab.MealPlan) planFocus.pastOpen = false
    }

    // One-shot: shared text or photos for the add screen to take.
    val sharedRecipe = remember { mutableStateOf<LaunchRequest.Shared?>(null) }
    val launchConsume by rememberUpdatedState(onLaunchConsume)
    LaunchedEffect(launch) {
        val request = launch ?: return@LaunchedEffect
        when (request) {
            is LaunchRequest.Import -> {
                nav.navigate(AddRecipeRoute(request.url))
            }

            is LaunchRequest.Shared -> {
                sharedRecipe.value = request
                nav.navigate(AddRecipeRoute())
            }

            LaunchRequest.AddRecipe -> {
                nav.navigate(AddRecipeRoute())
            }

            // Replaces an open add screen, which would otherwise show the same import twice.
            is LaunchRequest.ShowImport -> {
                nav.navigate(AddRecipeRoute(job = request.job.toString())) { popUpTo<AddRecipeRoute> { inclusive = true } }
            }

            is LaunchRequest.Recipe -> {
                nav.navigate(RecipeRoute(request.id)) { popUpTo<AddRecipeRoute> { inclusive = true } }
            }

            LaunchRequest.Backup -> {
                nav.navigate(BackupRoute) { launchSingleTop = true }
            }

            LaunchRequest.Search -> {
                openSearch()
            }

            is LaunchRequest.ShowTab -> {
                nav.navigateToTab(request.tab)
            }

            is LaunchRequest.MealPlan -> {
                request.day?.let { planFocus.day = it }
                nav.navigateToTab(Tab.MealPlan)
            }

            is LaunchRequest.Shopping -> {
                shoppingRequest.value = request
                nav.navigateToTab(Tab.Shopping)
            }
        }
        launchConsume()
    }

    // The bar overlays the page, so showing or hiding it never resizes the content.
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barInset = TabBarHeight + navigationInset
    // From 600 dp the tabs stand at the side, and the pages beside them keep its width clear.
    val atSide = LocalWindowLayout.current.tabsAtSide
    val railInset = if (atSide) RailWidth else 0.dp
    // In landscape the navigation bar or cutout sits at a side; padding once here covers every page.
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // Pages the navigation draws, including transitions and back-gesture previews, report whether they are in view
        // and how far, so the bar and the rail can follow them.
        val presence = remember { mutableStateMapOf<String, PageInView>() }
        val tabRoot: @Composable AnimatedVisibilityScope.(NavBackStackEntry, Tab, @Composable () -> Unit) -> Unit = { entry, root, page ->
            TabPage(entry, root, presence, reselected, bottom = if (atSide) navigationInset else barInset, start = railInset, page)
        }
        val pushed: @Composable AnimatedVisibilityScope.(NavBackStackEntry, @Composable () -> Unit) -> Unit = { entry, page ->
            PushedPage(entry, presence, start = railInset, page)
        }
        // Cooking, shopping, editing and adding fill the window: the tabs would only lead away from them.
        val task: @Composable AnimatedVisibilityScope.(NavBackStackEntry, @Composable () -> Unit) -> Unit = { entry, page ->
            PushedPage(entry, presence, start = null, page)
        }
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
            composable<HomeRoute> { entry -> tabRoot(entry, Tab.Home) { HomeDestination(nav, snackbar, planFocus, openSearch) } }
            composable<RecipesRoute> { entry ->
                tabRoot(entry, Tab.Recipes) {
                    RecipesDestination(nav, snackbar, focusSearch.value, onFocusSearchConsume = { focusSearch.value = false })
                }
            }
            composable<MealPlanRoute> { entry -> tabRoot(entry, Tab.MealPlan) { MealPlanDestination(nav, snackbar, planFocus) } }
            composable<ShoppingRoute> { entry ->
                tabRoot(entry, Tab.Shopping) {
                    ShoppingDestination(nav, shoppingRequest.value, onRequestConsume = { shoppingRequest.value = null })
                }
            }
            composable<ShoppingModeRoute> { entry ->
                task(entry) { ShoppingModeDestination(entry.toRoute<ShoppingModeRoute>().listId, nav) }
            }
            composable<RecipeRoute> { entry ->
                pushed(entry) {
                    // The recipe styles the status bar only while it is on top.
                    RecipeDestination(entry.toRoute<RecipeRoute>().id, nav, snackbar, onTop = backStack?.id == entry.id)
                }
            }
            composable<CookRoute> { entry ->
                val route = entry.toRoute<CookRoute>()
                task(entry) { CookDestination(route.id, route.scale, nav) }
            }
            composable<CookbooksRoute> { entry -> pushed(entry) { CookbooksDestination(nav, snackbar) } }
            composable<CollectionRoute> { entry -> pushed(entry) { CollectionDestination(entry.toRoute(), nav, snackbar) } }
            composable<PantryRoute> { entry -> pushed(entry) { PantryDestination(nav, snackbar) } }
            composable<AddRecipeRoute> { entry ->
                task(entry) { AddRecipeDestination(entry.toRoute(), nav, sharedRecipe.value) { sharedRecipe.value = null } }
            }
            composable<EditorRoute> { entry -> task(entry) { EditorDestination(entry.toRoute(), nav) } }
            composable<SettingsRoute> { entry -> pushed(entry) { SettingsDestination(nav) } }
            composable<OrganizersRoute> { entry -> pushed(entry) { OrganizersDestination(nav, snackbar) } }
            composable<LicensesRoute> { entry -> pushed(entry) { LicensesScreen(onBack = { nav.popBackStack() }) } }
            composable<AiSettingsRoute> { entry -> pushed(entry) { AiSettingsDestination(nav) } }
            composable<BackupRoute> { entry -> pushed(entry) { BackupDestination(nav, snackbar) } }
            composable<MealieRoute> { entry -> pushed(entry) { MealieDestination(nav) } }
            composable<PrivacyRoute> { entry -> pushed(entry) { PrivacyDestination(nav) } }
        }
        val inView = presence.values
        // Between pages that keep it, the rail or the bar stays; to and from a page without it, it fades with the page
        // that keeps it, also while the back gesture brings that page back.
        if (atSide) {
            val railPages = inView.filter { it.keepsRail }
            if (railPages.isNotEmpty()) {
                val alone = railPages.size == inView.size
                TabRail(
                    selected = stackTab,
                    onSelect = nav::navigateToTab,
                    onReselect = { chosen ->
                        // On the tab's own page this scrolls it to the top; above it, it goes back to the tab.
                        if (chosen == tab) reselected.tryEmit(chosen) else nav.popBackStack(chosen.route::class, inclusive = false)
                    },
                    modifier = Modifier.graphicsLayer { alpha = if (alone) 1f else railPages.maxOf { it.shown.value } },
                )
            }
        } else {
            val tabPage = inView.firstOrNull { it.tab != null }
            if (tabPage != null) {
                val betweenTabs = inView.all { it.tab != null }
                // Hidden while typing, so it never rides on the keyboard.
                AnimatedVisibility(
                    visible = !WindowInsets.isImeVisible,
                    enter = fadeIn(Motion.edge()),
                    exit = fadeOut(Motion.edge()),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    // Over the page of the tab it shows, which may still be fading in.
                    val lift = (inView.firstOrNull { it.tab == stackTab } ?: tabPage).lift
                    TabBar(
                        selected = stackTab,
                        onSelect = nav::navigateToTab,
                        navigationInset = navigationInset,
                        raised = { lift?.raised == true },
                        onReselect = { reselected.tryEmit(it) },
                        modifier = Modifier.graphicsLayer { alpha = if (betweenTabs) 1f else tabPage.shown.value },
                    )
                }
            }
        }
        UpdateMessages(appContainer().updates, snackbar)
        // Animated, so a snackbar still showing glides to its place on the new page.
        val actionBar = actionBarInset()
        val snackbarLift by animateDpAsState(
            when {
                showBar && !atSide -> barInset + Space.s8

                // Above the recipe's action bar.
                destination?.hasRoute(RecipeRoute::class) == true -> actionBar + Space.s8

                else -> navigationInset + Space.s16
            },
            Motion.state(),
            label = "snackbarLift",
        )
        // Centred over the page, beside the rail where it stands.
        val snackbarStart by animateDpAsState(
            if (inView.any { it.keepsRail }) railInset else 0.dp,
            Motion.state(),
            label = "snackbarStart",
        )
        AromaSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = snackbarStart)
                .offset { IntOffset(0, -snackbarLift.roundToPx()) },
        )
    }
}

/**
 * Reserves the bar's space at the [bottom], or the rail's width at the [start], scrolls to top on reselect and when
 * [navigateToTab] opens the tab anew, and reports its visibility and its list to [presence].
 */
@Composable
private fun AnimatedVisibilityScope.TabPage(
    entry: NavBackStackEntry,
    tab: Tab,
    presence: SnapshotStateMap<String, PageInView>,
    reselected: Flow<Tab>,
    bottom: Dp,
    start: Dp,
    page: @Composable () -> Unit,
) {
    val shown = pageShown()
    val lift = remember { TabBarLift() }
    DisposableEffect(presence, entry.id, tab, shown, lift) {
        presence[entry.id] = PageInView(tab, keepsRail = true, shown, lift)
        onDispose { presence.remove(entry.id) }
    }
    val reselectedHere = remember(tab, reselected) { reselected.filter { it == tab }.map { } }
    val visit by remember(entry) { entry.savedStateHandle.getStateFlow(VISIT, 0) }.collectAsState()
    val scrollToTop = remember(reselectedHere, visit) { ScrollToTop(reselectedHere, visit) }
    CompositionLocalProvider(
        LocalBottomBarInset provides bottom,
        LocalScrollToTop provides scrollToTop,
        LocalTabBarLift provides lift,
    ) {
        Box(Modifier.padding(start = start)) { page() }
    }
}

/**
 * Reports to [presence] while in view. [start] is the rail's width for a page that keeps the rail beside it, and null
 * for one that fills the window.
 */
@Composable
private fun AnimatedVisibilityScope.PushedPage(
    entry: NavBackStackEntry,
    presence: SnapshotStateMap<String, PageInView>,
    start: Dp?,
    page: @Composable () -> Unit,
) {
    val shown = pageShown()
    DisposableEffect(presence, entry.id, shown, start) {
        presence[entry.id] = PageInView(tab = null, keepsRail = start != null, shown, lift = null)
        onDispose { presence.remove(entry.id) }
    }
    Box(Modifier.padding(start = start ?: 0.dp)) { page() }
}

/** Runs from 0 to 1 as the page fades in and back as it fades out, under the back gesture too. */
@Composable
private fun AnimatedVisibilityScope.pageShown(): State<Float> =
    transition.animateFloat(transitionSpec = { Transitions.pageFade(this) }, label = "pageShown") { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }

/**
 * A page in view: the [tab] a tab page shows, whether the page [keepsRail] beside it, and how far it is [shown].
 * [lift] says whether a tab page runs on beneath the bar.
 */
@Immutable
private class PageInView(
    val tab: Tab?,
    val keepsRail: Boolean,
    val shown: State<Float>,
    val lift: TabBarLift?,
)

/**
 * One entry per tab, with its pages and their state kept across switches. The tab's own page, opened from elsewhere,
 * starts at the top again, as on Android, while going back still returns to where one was. A page opened from the
 * tab, which only the rail beside it can leave, comes back as it was.
 */
fun NavController.navigateToTab(tab: Tab) {
    val before = currentBackStackEntry
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    val page = currentBackStackEntry?.takeIf { it != before && it.destination.hasRoute(tab.route::class) } ?: return
    page.savedStateHandle[VISIT] = (page.savedStateHandle.get<Int>(VISIT) ?: 0) + 1
}

/** How often a tab's own page was opened from elsewhere, for [ScrollToTop.visit]. */
private const val VISIT = "visit"
