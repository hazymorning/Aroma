package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.aroma.ui.appContainer
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalScrollToTop
import app.aroma.ui.components.LocalTabBarLift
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
    // Lifts snackbars above the tab bar, which hides while typing.
    val showBar = destination?.isTab() == true && !WindowInsets.isImeVisible
    val reselected = remember { MutableSharedFlow<Tab>(extraBufferCapacity = 1) }
    val snackbar = remember { SnackbarHostState() }

    // One-shot: Home's search opens the recipe tab with the field focused.
    val focusSearch = remember { mutableStateOf(false) }

    // One-shot from a shopping widget: its list, with "+" also focusing the add field.
    val shoppingRequest = remember { mutableStateOf<LaunchRequest.Shopping?>(null) }

    // From Home's week or a widget, the day for the plan to show; and whether its past days are open.
    val planFocus = remember { PlanFocus() }
    // Past days opened in the plan fold again once another tab is chosen; a page opened from the plan keeps them open.
    val tab = destination?.tab()
    LaunchedEffect(tab) { if (tab != null && tab != Tab.MealPlan) planFocus.pastOpen = false }

    // One-shot: shared text or photos for the add screen to take.
    val sharedRecipe = remember { mutableStateOf<LaunchRequest.Shared?>(null) }
    val launchConsume by rememberUpdatedState(onLaunchConsume)
    LaunchedEffect(launch) {
        when (launch) {
            is LaunchRequest.Import -> {
                nav.navigate(AddRecipeRoute(launch.url))
            }

            is LaunchRequest.Shared -> {
                sharedRecipe.value = launch
                nav.navigate(AddRecipeRoute())
            }

            LaunchRequest.AddRecipe -> {
                nav.navigate(AddRecipeRoute())
            }

            // Replaces an open add screen, which would otherwise show the same import twice.
            is LaunchRequest.ShowImport -> {
                nav.navigate(AddRecipeRoute(job = launch.job.toString())) { popUpTo<AddRecipeRoute> { inclusive = true } }
            }

            is LaunchRequest.Recipe -> {
                nav.navigate(RecipeRoute(launch.id)) { popUpTo<AddRecipeRoute> { inclusive = true } }
            }

            LaunchRequest.Backup -> {
                nav.navigate(BackupRoute) { launchSingleTop = true }
            }

            LaunchRequest.Search -> {
                focusSearch.value = true
                nav.navigateToTab(Tab.Recipes)
            }

            is LaunchRequest.ShowTab -> {
                nav.navigateToTab(launch.tab)
            }

            is LaunchRequest.MealPlan -> {
                launch.day?.let { planFocus.day = it }
                nav.navigateToTab(Tab.MealPlan)
            }

            is LaunchRequest.Shopping -> {
                shoppingRequest.value = launch
                nav.navigateToTab(Tab.Shopping)
            }

            null -> {
                return@LaunchedEffect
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
    // The tab whose pages are on top: a tab page names it, and a pushed page keeps the tab it was opened from.
    var lastTab by rememberSaveable { mutableStateOf(Tab.Home) }
    SideEffect { if (tab != null) lastTab = tab }
    val stackTab = tab ?: lastTab
    // In landscape the navigation bar or cutout sits at a side; padding once here covers every page.
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // Pages report whether they are in view, and how far, so the bar and the rail can follow them.
        val presence = remember { PagesInView() }
        val underBar: @Composable AnimatedVisibilityScope.(NavBackStackEntry, Tab, @Composable () -> Unit) -> Unit = { entry, tab, page ->
            TabPage(entry, tab, presence, reselected, bottom = if (atSide) navigationInset else barInset, beside = railInset, page)
        }
        val pushed: @Composable AnimatedVisibilityScope.(NavBackStackEntry, @Composable () -> Unit) -> Unit = { entry, page ->
            PushedPage(entry, presence, beside = railInset, page)
        }
        // Cooking, shopping, editing and adding fill the window: the tabs would only lead away from them.
        val task: @Composable AnimatedVisibilityScope.(NavBackStackEntry, @Composable () -> Unit) -> Unit = { entry, page ->
            PushedPage(entry, presence, beside = null, page)
        }
        val quiet = reducedMotion()
        NavHost(
            nav,
            startDestination = HomeRoute,
            modifier = Modifier.fillMaxSize(),
            enterTransition = if (quiet) Transitions.fadeIn else Transitions.enter,
            exitTransition = if (quiet) Transitions.fadeOut else Transitions.exit,
            popEnterTransition = if (quiet) Transitions.fadeIn else Transitions.popEnter,
            popExitTransition = if (quiet) Transitions.fadeOut else Transitions.popExit,
            predictivePopEnterTransition = if (quiet) Transitions.predictiveFadeIn else Transitions.predictivePopEnter,
            predictivePopExitTransition = if (quiet) Transitions.predictiveFadeOut else Transitions.predictivePopExit,
        ) {
            composable<HomeRoute> { entry ->
                underBar(entry, Tab.Home) {
                    HomeDestination(nav, snackbar, planFocus) {
                        focusSearch.value = true
                        nav.navigateToTab(Tab.Recipes)
                    }
                }
            }
            composable<RecipesRoute> { entry ->
                underBar(entry, Tab.Recipes) {
                    RecipesDestination(nav, snackbar, focusSearch.value, onFocusSearchConsume = { focusSearch.value = false })
                }
            }
            composable<MealPlanRoute> { entry -> underBar(entry, Tab.MealPlan) { MealPlanDestination(nav, snackbar, planFocus) } }
            composable<ShoppingRoute> { entry ->
                underBar(entry, Tab.Shopping) {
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
            composable<CollectionRoute> { entry -> pushed(entry) { CollectionDestination(entry.toRoute(), nav, snackbar) } }
            composable<PantryRoute> { entry -> pushed(entry) { PantryDestination(nav, snackbar) } }
            composable<AddRecipeRoute> { entry ->
                task(entry) { AddRecipeDestination(entry.toRoute(), nav, sharedRecipe.value) { sharedRecipe.value = null } }
            }
            composable<EditorRoute> { entry -> task(entry) { EditorDestination(entry.toRoute(), nav) } }
            composable<SettingsRoute> { entry -> pushed(entry) { SettingsDestination(nav) } }
            composable<OrganizersRoute> { entry -> pushed(entry) { OrganizersDestination(nav, snackbar) } }
            composable<LicensesRoute> { entry -> pushed(entry) { LicensesDestination(nav) } }
            composable<AiSettingsRoute> { entry -> pushed(entry) { AiSettingsDestination(nav) } }
            composable<BackupRoute> { entry -> pushed(entry) { BackupDestination(nav, snackbar) } }
            composable<MealieRoute> { entry -> pushed(entry) { MealieDestination(nav) } }
            composable<PrivacyRoute> { entry -> pushed(entry) { PrivacyDestination(nav) } }
        }
        val inView = presence.pages.values
        if (atSide) {
            // Between pages beside it the rail stays; to and from a page that fills the window it follows the page beside it.
            val beside = inView.filter { it.beside }
            if (beside.isNotEmpty()) {
                val alone = beside.size == inView.size
                TabRail(
                    selected = stackTab,
                    onSelect = nav::navigateToTab,
                    onReselect = { tab ->
                        // On the tab's own page this scrolls it to the top; above it, it goes back to the tab.
                        if (destination?.tab() == tab) reselected.tryEmit(tab) else nav.popBackStack(tab.route::class, inclusive = false)
                    },
                    modifier = Modifier.graphicsLayer { alpha = if (alone) 1f else beside.maxOf { it.shown.value } },
                )
            }
        } else {
            // The bar fades with its tab page, also while the back gesture brings that page back.
            val tabPage = inView.firstOrNull { it.tab != null }
            if (tabPage != null) {
                // Between tabs the bar stays; to and from a pushed page it follows the tab page.
                val betweenTabs = inView.all { it.tab != null }
                val follow = if (betweenTabs) null else tabPage.shown
                val barTab = if (betweenTabs) destination?.tab() else tabPage.tab
                // Hidden while typing, so it never rides on the keyboard.
                AnimatedVisibility(
                    visible = !WindowInsets.isImeVisible,
                    enter = fadeIn(Motion.edge()),
                    exit = fadeOut(Motion.edge()),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    // Over the page of the tab it shows, which may still be fading in.
                    val lift = (inView.firstOrNull { it.tab == barTab } ?: tabPage).lift
                    TabBar(
                        selected = barTab,
                        onSelect = nav::navigateToTab,
                        navigationInset = navigationInset,
                        raised = { lift?.raised == true },
                        onReselect = { reselected.tryEmit(it) },
                        modifier = Modifier.graphicsLayer { alpha = if (betweenTabs) 1f else follow?.value ?: 0f },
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
            tween(Motion.STATE, easing = Motion.Decelerate),
            label = "snackbarLift",
        )
        // Centred over the page, beside the rail where it stands.
        val snackbarStart by animateDpAsState(
            if (inView.any { it.beside }) railInset else 0.dp,
            tween(Motion.STATE, easing = Motion.Decelerate),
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

private fun NavDestination.isTab(tab: Tab): Boolean = hasRoute(tab.route::class)

private fun NavDestination.tab(): Tab? = Tab.entries.firstOrNull { isTab(it) }

/**
 * Reserves the bar's space at the [bottom], or the rail's width at the start ([beside]), scrolls to top on reselect,
 * and reports its visibility and its list to [presence].
 */
@Composable
private fun AnimatedVisibilityScope.TabPage(
    entry: NavBackStackEntry,
    tab: Tab,
    presence: PagesInView,
    reselected: Flow<Tab>,
    bottom: Dp,
    beside: Dp,
    page: @Composable () -> Unit,
) {
    val shown = pageShown()
    val lift = remember { TabBarLift() }
    DisposableEffect(presence, entry.id, tab, shown, lift) {
        presence.pages[entry.id] = PageInView(tab, beside = true, shown, lift)
        onDispose { presence.pages.remove(entry.id) }
    }
    val scrollToTop = remember(tab, reselected) { reselected.filter { it == tab }.map { } }
    CompositionLocalProvider(
        LocalBottomBarInset provides bottom,
        LocalScrollToTop provides scrollToTop,
        LocalTabBarLift provides lift,
    ) {
        Box(Modifier.padding(start = beside)) { page() }
    }
}

/**
 * Reports to [presence] while in view. [beside] is the rail's width for a page that keeps the rail beside it, and
 * null for one that fills the window.
 */
@Composable
private fun AnimatedVisibilityScope.PushedPage(entry: NavBackStackEntry, presence: PagesInView, beside: Dp?, page: @Composable () -> Unit) {
    val shown = pageShown()
    DisposableEffect(presence, entry.id, shown, beside) {
        presence.pages[entry.id] = PageInView(tab = null, beside = beside != null, shown, lift = null)
        onDispose { presence.pages.remove(entry.id) }
    }
    Box(Modifier.padding(start = beside ?: 0.dp)) { page() }
}

/** Runs from 0 to 1 as the page fades in and back as it fades out, under the back gesture too. */
@Composable
private fun AnimatedVisibilityScope.pageShown(): State<Float> =
    transition.animateFloat(transitionSpec = { Transitions.barFade(this) }, label = "pageShown") { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }

/** Pages the navigation draws, including transitions and back-gesture previews; the bar and the rail follow them. */
@Stable
private class PagesInView {
    val pages = mutableStateMapOf<String, PageInView>()
}

/**
 * A page in view: the [tab] a tab page shows, whether the page keeps the rail [beside] it, and how far it is [shown].
 * [lift] says whether a tab page runs on beneath the bar.
 */
@Immutable
private class PageInView(
    val tab: Tab?,
    val beside: Boolean,
    val shown: State<Float>,
    val lift: TabBarLift?,
)

/** One entry per tab, with state saved and restored across switches. */
fun NavController.navigateToTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
