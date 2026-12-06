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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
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
import app.aroma.ui.components.ActionBarHeight
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalScrollToTop
import app.aroma.ui.components.LocalTabBarLift
import app.aroma.ui.components.TabBarLift
import app.aroma.ui.components.reducedMotion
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
    // In landscape the navigation bar or cutout sits at a side; padding once here covers every page.
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // Pages report whether they are in view, and tab pages how far, so the bar can follow them.
        val presence = remember { PagesInView() }
        val underBar: @Composable AnimatedVisibilityScope.(NavBackStackEntry, Tab, @Composable () -> Unit) -> Unit = { entry, tab, page ->
            TabPage(entry, tab, presence, reselected, barInset, page)
        }
        val pushed: @Composable (NavBackStackEntry, @Composable () -> Unit) -> Unit = { entry, page -> PushedPage(entry, presence, page) }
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
                pushed(entry) { ShoppingModeDestination(entry.toRoute<ShoppingModeRoute>().listId, nav) }
            }
            composable<RecipeRoute> { entry ->
                pushed(entry) {
                    // The recipe styles the status bar only while it is on top.
                    RecipeDestination(entry.toRoute<RecipeRoute>().id, nav, snackbar, onTop = backStack?.id == entry.id)
                }
            }
            composable<CookRoute> { entry ->
                val route = entry.toRoute<CookRoute>()
                pushed(entry) { CookDestination(route.id, route.scale, nav) }
            }
            composable<CollectionRoute> { entry -> pushed(entry) { CollectionDestination(entry.toRoute(), nav, snackbar) } }
            composable<PantryRoute> { entry -> pushed(entry) { PantryDestination(nav, snackbar) } }
            composable<AddRecipeRoute> { entry ->
                pushed(entry) { AddRecipeDestination(entry.toRoute(), nav, sharedRecipe.value) { sharedRecipe.value = null } }
            }
            composable<EditorRoute> { entry -> pushed(entry) { EditorDestination(entry.toRoute<EditorRoute>().id, nav) } }
            composable<SettingsRoute> { entry -> pushed(entry) { SettingsDestination(nav) } }
            composable<OrganizersRoute> { entry -> pushed(entry) { OrganizersDestination(nav, snackbar) } }
            composable<LicensesRoute> { entry -> pushed(entry) { LicensesDestination(nav) } }
            composable<AiSettingsRoute> { entry -> pushed(entry) { AiSettingsDestination(nav) } }
            composable<BackupRoute> { entry -> pushed(entry) { BackupDestination(nav, snackbar) } }
            composable<MealieRoute> { entry -> pushed(entry) { MealieDestination(nav) } }
            composable<PrivacyRoute> { entry -> pushed(entry) { PrivacyDestination(nav) } }
        }
        // The bar fades with its tab page, also while the back gesture brings that page back.
        val tabPage = presence.tabPages.values.firstOrNull()
        if (tabPage != null) {
            // Between tabs the bar stays; to and from a pushed page it follows the tab page.
            val betweenTabs = presence.pushedPages.isEmpty()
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
                val lift = (presence.tabPages.values.firstOrNull { it.tab == barTab } ?: tabPage).lift
                TabBar(
                    selected = barTab,
                    onSelect = nav::navigateToTab,
                    navigationInset = navigationInset,
                    raised = { lift.raised },
                    onReselect = { reselected.tryEmit(it) },
                    modifier = Modifier.graphicsLayer { alpha = if (betweenTabs) 1f else follow?.value ?: 0f },
                )
            }
        }
        UpdateMessages(appContainer().updates, snackbar)
        // Animated, so a snackbar still showing glides to its place on the new page.
        val snackbarLift by animateDpAsState(
            when {
                showBar -> barInset + Space.s8

                // Above the recipe's action bar.
                destination?.hasRoute(RecipeRoute::class) == true -> navigationInset + ActionBarHeight + Space.s8

                else -> navigationInset + Space.s16
            },
            tween(Motion.STATE, easing = Motion.Decelerate),
            label = "snackbarLift",
        )
        AromaSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .offset { IntOffset(0, -snackbarLift.roundToPx()) },
        )
    }
}

private fun NavDestination.isTab(tab: Tab): Boolean = hasRoute(tab.route::class)

private fun NavDestination.tab(): Tab? = Tab.entries.firstOrNull { isTab(it) }

/** Reserves the bar's space, scrolls to top on reselect and reports its visibility and its list to [presence]. */
@Composable
private fun AnimatedVisibilityScope.TabPage(
    entry: NavBackStackEntry,
    tab: Tab,
    presence: PagesInView,
    reselected: Flow<Tab>,
    barInset: Dp,
    page: @Composable () -> Unit,
) {
    val shown =
        transition.animateFloat(transitionSpec = { Transitions.barFade(this) }, label = "tabBar") { state ->
            if (state == EnterExitState.Visible) 1f else 0f
        }
    val lift = remember { TabBarLift() }
    DisposableEffect(presence, entry.id, tab, shown, lift) {
        presence.tabPages[entry.id] = TabPageShown(tab, shown, lift)
        onDispose { presence.tabPages.remove(entry.id) }
    }
    val scrollToTop = remember(tab, reselected) { reselected.filter { it == tab }.map { } }
    CompositionLocalProvider(
        LocalBottomBarInset provides barInset,
        LocalScrollToTop provides scrollToTop,
        LocalTabBarLift provides lift,
        content = page,
    )
}

/** Reports to [presence] while in view. */
@Composable
private fun PushedPage(entry: NavBackStackEntry, presence: PagesInView, page: @Composable () -> Unit) {
    DisposableEffect(presence, entry.id) {
        presence.pushedPages += entry.id
        onDispose { presence.pushedPages -= entry.id }
    }
    page()
}

/** Pages the navigation draws, including transitions and back-gesture previews; the tab bar follows them. */
@Stable
private class PagesInView {
    val tabPages = mutableStateMapOf<String, TabPageShown>()
    val pushedPages = mutableStateSetOf<String>()
}

/** [shown] runs from 0 to 1 as the page fades in; [lift] says whether it runs on beneath the bar. */
@Immutable
private class TabPageShown(val tab: Tab, val shown: State<Float>, val lift: TabBarLift)

/** One entry per tab, with state saved and restored across switches. */
fun NavController.navigateToTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
