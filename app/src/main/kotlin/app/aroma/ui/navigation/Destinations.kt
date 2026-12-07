package app.aroma.ui.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import app.aroma.R
import app.aroma.checkNotificationPermission
import app.aroma.core.model.Cookbook
import app.aroma.core.model.Filing
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.data.backup.BACKUP_TYPE
import app.aroma.data.backup.backupName
import app.aroma.data.sync.ServerReading
import app.aroma.feature.cook.CookActions
import app.aroma.feature.cook.CookScreen
import app.aroma.feature.cook.CookViewModel
import app.aroma.feature.editor.AddRecipeActions
import app.aroma.feature.editor.AddRecipeScreen
import app.aroma.feature.editor.AddRecipeViewModel
import app.aroma.feature.editor.EditorActions
import app.aroma.feature.editor.EditorScreen
import app.aroma.feature.editor.EditorViewModel
import app.aroma.feature.editor.ImportOutcome
import app.aroma.feature.editor.WatchClipboard
import app.aroma.feature.editor.copiedText
import app.aroma.feature.editor.readPickedPhoto
import app.aroma.feature.home.HomeActions
import app.aroma.feature.home.HomeEvent
import app.aroma.feature.home.HomeScreen
import app.aroma.feature.home.HomeViewModel
import app.aroma.feature.mealplan.AddMealSheet
import app.aroma.feature.mealplan.MealPlanActions
import app.aroma.feature.mealplan.MealPlanEvent
import app.aroma.feature.mealplan.MealPlanScreen
import app.aroma.feature.mealplan.MealPlanViewModel
import app.aroma.feature.pantry.PantryActions
import app.aroma.feature.pantry.PantryEvent
import app.aroma.feature.pantry.PantryScreen
import app.aroma.feature.pantry.PantryViewModel
import app.aroma.feature.recipe.AddToListSheet
import app.aroma.feature.recipe.CookbookSheet
import app.aroma.feature.recipe.IngredientsToBuy
import app.aroma.feature.recipe.OrganizerSheet
import app.aroma.feature.recipe.PlanSheet
import app.aroma.feature.recipe.RecipeActions
import app.aroma.feature.recipe.RecipeActionsMenu
import app.aroma.feature.recipe.RecipeActionsSheet
import app.aroma.feature.recipe.RecipeEvent
import app.aroma.feature.recipe.RecipeMenuSheet
import app.aroma.feature.recipe.RecipeMenuState
import app.aroma.feature.recipe.RecipeScreen
import app.aroma.feature.recipe.RecipeViewModel
import app.aroma.feature.recipe.plannedText
import app.aroma.feature.recipe.shareText
import app.aroma.feature.recipes.CollectionActions
import app.aroma.feature.recipes.CollectionKind
import app.aroma.feature.recipes.CollectionScreen
import app.aroma.feature.recipes.CollectionsPane
import app.aroma.feature.recipes.CollectionsWidth
import app.aroma.feature.recipes.CookbookEditorSheet
import app.aroma.feature.recipes.CookbookEditorViewModel
import app.aroma.feature.recipes.CookbookEvent
import app.aroma.feature.recipes.RecipeFilter
import app.aroma.feature.recipes.RecipesActions
import app.aroma.feature.recipes.RecipesScreen
import app.aroma.feature.recipes.RecipesViewModel
import app.aroma.feature.settings.AiSettingsActions
import app.aroma.feature.settings.AiSettingsScreen
import app.aroma.feature.settings.AiSettingsViewModel
import app.aroma.feature.settings.BackupActions
import app.aroma.feature.settings.BackupEvent
import app.aroma.feature.settings.BackupScreen
import app.aroma.feature.settings.BackupViewModel
import app.aroma.feature.settings.LicensesScreen
import app.aroma.feature.settings.MealieActions
import app.aroma.feature.settings.MealieScreen
import app.aroma.feature.settings.MealieViewModel
import app.aroma.feature.settings.OrganizersActions
import app.aroma.feature.settings.OrganizersScreen
import app.aroma.feature.settings.OrganizersViewModel
import app.aroma.feature.settings.PrivacyActions
import app.aroma.feature.settings.PrivacyScreen
import app.aroma.feature.settings.SettingsActions
import app.aroma.feature.settings.SettingsScreen
import app.aroma.feature.settings.SettingsViewModel
import app.aroma.feature.shopping.ShoppingActions
import app.aroma.feature.shopping.ShoppingEvent
import app.aroma.feature.shopping.ShoppingModeScreen
import app.aroma.feature.shopping.ShoppingScreen
import app.aroma.feature.shopping.ShoppingViewModel
import app.aroma.ui.appContainer
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.KeepScreenOn
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.titleRes
import app.aroma.ui.theme.LocalWindowLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun HomeDestination(nav: NavController, snackbar: SnackbarHostState, planFocus: PlanFocus, onSearch: () -> Unit) {
    val vm = aromaViewModel { HomeViewModel(recipes, organizers, mealPlans, shopping, settings, ratingReminder) }
    val state by vm.state.collectAsStateWithLifecycle()
    val menu = remember { RecipeMenuState() }
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is HomeEvent.Planned -> {
                    if (event.offerShopping) {
                        menu.offer(event.recipe, event.date)
                    } else {
                        launch { snackbar.showSnackbar(resources.getString(R.string.home_planned_today)) }
                    }
                }

                is HomeEvent.Failed -> {
                    launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
                }
            }
        }
    }
    HomeScreen(
        state = state,
        actions =
            HomeActions(
                onSearch = onSearch,
                onOpenRecipe = { nav.navigate(RecipeRoute(it)) },
                onCook = { nav.navigate(CookRoute(it, 1.0)) },
                onRecipeMenu = menu::open,
                onOpenSettings = { nav.navigate(SettingsRoute) },
                onShowAllRecipes = { nav.navigateToTab(Tab.Recipes) },
                onShowMeal = { meal, title -> nav.navigate(CollectionRoute(CollectionKind.Meal, title, meal.name)) },
                onOpenPlan = { day ->
                    planFocus.day = day ?: LocalDate.now()
                    nav.navigateToTab(Tab.MealPlan)
                },
                onPlanToday = vm::planToday,
                onOpenShopping = { nav.navigateToTab(Tab.Shopping) },
                onOpenPantry = { nav.navigate(PantryRoute) },
                onAddRecipe = { nav.navigate(AddRecipeRoute()) },
                onRestoreBackup = { nav.navigate(BackupRoute) },
                onConnectMealie = { nav.navigate(MealieRoute) },
                onRateCooked = vm::rateCooked,
                onDismissReminder = vm::dismissReminder,
            ),
    )
    RecipeMenu(menu, nav, snackbar)
}

/** [focusSearch] is a one-shot request to focus the search field. */
@Composable
fun RecipesDestination(
    nav: NavController,
    snackbar: SnackbarHostState,
    focusSearch: Boolean,
    onFocusSearchConsume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menu = remember { RecipeMenuState() }
    val vm = aromaViewModel { RecipesViewModel(recipes, organizers, cookbooks) }
    val state by vm.state.collectAsStateWithLifecycle()
    var newCookbook by rememberSaveable { mutableStateOf(false) }
    // From 1200 dp a cookbook opens beside the collections, narrower as a page of its own.
    val wide = LocalWindowLayout.current.wide
    var besideId by rememberSaveable { mutableStateOf<String?>(null) }
    // A deleted cookbook gives way to the whole library.
    val beside = besideId?.let { id -> state.cookbooks.firstOrNull { it.cookbook.id == id }?.cookbook }
    val openPage: (Cookbook) -> Unit = { nav.navigate(CollectionRoute(CollectionKind.Cookbook, it.name, it.id, it.description)) }
    LaunchedEffect(wide) {
        if (!wide) {
            beside?.let(openPage)
            besideId = null
        }
    }
    // Home's search needs the library's field in view.
    LaunchedEffect(focusSearch) { if (focusSearch) besideId = null }
    val actions =
        RecipesActions(
            onQueryChange = vm::onQueryChange,
            onToggleMeal = vm::toggleMeal,
            onToggleQuick = vm::toggleQuick,
            onToggleFavorites = vm::toggleFavorites,
            onToggleLongAgo = vm::toggleLongAgo,
            onToggleOrganizer = vm::toggleOrganizer,
            onSortChange = vm::setSort,
            onClearFilters = vm::clearFilters,
            onResetFilters = vm::resetFilters,
            onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
            onRecipeMenu = menu::open,
            onOpenCookbook = { if (wide) besideId = it.id else openPage(it) },
            onNewCookbook = { newCookbook = true },
            onAddRecipe = { nav.navigate(AddRecipeRoute()) },
        )
    if (wide) {
        BackHandler(enabled = beside != null) { besideId = null }
        Row(modifier.fillMaxSize()) {
            CollectionsPane(
                cookbooks = state.cookbooks,
                cookbook = beside?.id,
                saved = state.filter.favoritesOnly,
                onShowAll = {
                    besideId = null
                    if (state.filter.favoritesOnly) vm.toggleFavorites()
                },
                onShowFavorites = {
                    besideId = null
                    if (!state.filter.favoritesOnly) vm.toggleFavorites()
                },
                onShowCookbook = { besideId = it.id },
                onNewCookbook = { newCookbook = true },
                modifier = Modifier.width(CollectionsWidth),
            )
            Box(Modifier.weight(1f)) {
                if (beside == null) {
                    RecipesScreen(state, actions, focusSearch = focusSearch, onFocusSearchConsume = onFocusSearchConsume, shelf = false)
                } else {
                    CookbookBeside(beside, nav, snackbar, menu)
                }
            }
        }
    } else {
        RecipesScreen(state, actions, modifier, focusSearch = focusSearch, onFocusSearchConsume = onFocusSearchConsume)
    }
    RecipeMenu(menu, nav, snackbar)
    if (newCookbook) CookbookEditor(null, nav, snackbar, onClose = { newCookbook = false })
}

/** A cookbook beside the collections, as its own page shows it but without the way back, since they stay in view. */
@Composable
private fun CookbookBeside(cookbook: Cookbook, nav: NavController, snackbar: SnackbarHostState, menu: RecipeMenuState) {
    // One for whichever cookbook is shown, so going through them keeps no others loaded.
    val vm = aromaViewModel(key = "cookbookBeside") { RecipesViewModel(recipes, organizers, cookbook = cookbook.id) }
    LaunchedEffect(vm, cookbook.id) { vm.showCookbook(cookbook.id) }
    val state by vm.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    CollectionScreen(
        kind = CollectionKind.Cookbook,
        name = cookbook.name,
        description = cookbook.description,
        state = state,
        actions =
            CollectionActions(
                onBack = null,
                onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
                onRecipeMenu = menu::open,
                onEdit = { editing = true },
            ),
    )
    if (editing) CookbookEditor(cookbook, nav, snackbar, onClose = { editing = false })
}

/**
 * Creates a cookbook, or edits [cookbook]. Deleting it runs [onDelete], which leaves its page; beside the
 * collections there is no page to leave.
 */
@Composable
private fun CookbookEditor(
    cookbook: Cookbook?,
    nav: NavController,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
    onDelete: () -> Unit = {},
) {
    val vm = aromaViewModel(key = "cookbookEditor") { CookbookEditorViewModel(cookbooks, organizers) }
    val organizers by vm.organizers.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val leave by rememberUpdatedState(onDelete)
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                CookbookEvent.Deleted -> leave()
                is CookbookEvent.Failed -> launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
            }
        }
    }
    CookbookEditorSheet(
        cookbook = cookbook,
        organizers = organizers,
        onSave = { name, description, choice ->
            if (cookbook == null) {
                vm.create(name, description, choice ?: FilingChoice())
            } else {
                vm.update(cookbook.id, name, description, choice)
            }
            onClose()
        },
        onDismiss = onClose,
        onDelete =
            cookbook?.let { book ->
                {
                    vm.delete(book.id)
                    onClose()
                }
            },
    )
}

@Composable
fun CollectionDestination(route: CollectionRoute, nav: NavController, snackbar: SnackbarHostState) {
    val vm =
        aromaViewModel {
            when (route.kind) {
                CollectionKind.Cookbook -> {
                    RecipesViewModel(recipes, organizers, cookbook = route.id)
                }

                CollectionKind.Meal -> {
                    RecipesViewModel(recipes, organizers, initial = RecipeFilter(meal = Meal.entries.firstOrNull { it.name == route.id }))
                }
            }
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val menu = remember { RecipeMenuState() }
    // Observed, so edits made here show at once.
    val editor = aromaViewModel(key = "cookbookEditor") { CookbookEditorViewModel(cookbooks, organizers) }
    val cookbook by remember(route.id) {
        if (route.kind == CollectionKind.Cookbook) editor.cookbook(route.id) else flowOf(null)
    }.collectAsStateWithLifecycle(null)
    var editing by rememberSaveable { mutableStateOf(false) }
    CollectionScreen(
        kind = route.kind,
        name = cookbook?.name ?: route.name,
        description = cookbook?.description ?: route.description,
        state = state,
        actions =
            CollectionActions(
                onBack = { nav.popBackStack() },
                onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
                onRecipeMenu = menu::open,
                onEdit = if (route.kind == CollectionKind.Cookbook) ({ editing = true }) else null,
            ),
    )
    RecipeMenu(menu, nav, snackbar)
    val book = cookbook
    if (editing && book != null) CookbookEditor(book, nav, snackbar, onClose = { editing = false }, onDelete = { nav.popBackStack() })
}

@Composable
fun PantryDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { PantryViewModel(pantry, organizers, settings, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val menu = remember { RecipeMenuState() }
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is PantryEvent.Cleared -> showUndo(snackbar, resources, R.string.pantry_cleared) { vm.restore(event.before) }
            }
        }
    }
    PantryScreen(
        state = state,
        actions =
            PantryActions(
                onBack = { nav.popBackStack() },
                onQueryChange = vm::onQueryChange,
                onAdd = vm::add,
                onToggle = vm::toggle,
                onClear = vm::clear,
                onChooseMeal = vm::chooseMeal,
                onOpenRecipe = { nav.navigate(RecipeRoute(it.id)) },
                onRecipeMenu = menu::open,
                onToggleStaple = vm::toggleStaple,
                onResetStaples = vm::resetStaples,
            ),
    )
    RecipeMenu(menu, nav, snackbar)
}

/** Long-press menu of a recipe card, with its plan and shopping sheets. */
@Composable
fun RecipeMenu(menu: RecipeMenuState, nav: NavController, snackbar: SnackbarHostState) {
    val target = menu.recipe ?: return
    // One shared view model, retargeted per recipe, instead of one kept per recipe pressed.
    val vm =
        aromaViewModel(key = "menu") {
            RecipeViewModel(target.id, recipes, organizers, cookbooks, shopping, mealPlans, settings, reworks, aiSettings, it)
        }
    LaunchedEffect(vm, target.id) { vm.show(target.id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lists by vm.shoppingLists.collectAsStateWithLifecycle()
    val preferredList by vm.preferredListId.collectAsStateWithLifecycle()
    val atHand by vm.atHand.collectAsStateWithLifecycle()
    val offers by vm.offersShopping.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    RecipeFeedback(
        vm,
        snackbar,
        // A sheet that goes on to offer ingredients confirms the plan itself, so no snackbar.
        onPlan = { day ->
            val offering = menu.planning
            if (offering) {
                menu.planning = false
                menu.planned = day
            }
            offering
        },
        onFail = { if (menu.planning) menu.close() },
    )
    // In a wider window the actions stand beside the held card; the menu stays composed so it can fade out.
    val anchored = LocalWindowLayout.current.anchoredMenus && menu.anchor != null
    val onShare = { state.recipe?.takeIf { it.id == target.id }?.let { share(context, shareText(it, resources)) } }
    val onDismissActions = { if (menu.sheet == RecipeMenuSheet.Actions) menu.sheet = null }
    if (anchored) {
        RecipeActionsMenu(
            expanded = menu.sheet == RecipeMenuSheet.Actions,
            anchor = menu.anchor,
            isFavorite = state.isFavorite,
            onCook = { nav.navigate(CookRoute(target.id, 1.0)) },
            onPlan = { menu.sheet = RecipeMenuSheet.Plan },
            onShop = { menu.sheet = RecipeMenuSheet.Shop },
            onCookbook = { menu.sheet = RecipeMenuSheet.Cookbooks },
            onToggleFavorite = vm::toggleFavorite,
            onShare = { onShare() },
            onDismiss = onDismissActions,
        )
    }
    when (menu.sheet) {
        RecipeMenuSheet.Actions -> {
            if (!anchored) {
                RecipeActionsSheet(
                    recipe = target,
                    isFavorite = state.isFavorite,
                    onCook = { nav.navigate(CookRoute(target.id, 1.0)) },
                    onPlan = { menu.sheet = RecipeMenuSheet.Plan },
                    onShop = { menu.sheet = RecipeMenuSheet.Shop },
                    onCookbook = { menu.sheet = RecipeMenuSheet.Cookbooks },
                    onToggleFavorite = vm::toggleFavorite,
                    onShare = { onShare() },
                    onDismiss = onDismissActions,
                )
            }
        }

        RecipeMenuSheet.Plan -> {
            PlanSheet(
                today = LocalDate.now(),
                onPlan = { date, type ->
                    vm.plan(date, type)
                    if (offers) menu.planning = true else menu.sheet = null
                },
                onDismiss = menu::close,
                planning = menu.planning,
                planned = menu.planned,
                offer = {
                    state.recipe?.let { recipe ->
                        IngredientsToBuy(
                            recipe = recipe,
                            scale = state.scale,
                            lists = lists,
                            onAdd = { list, indexes ->
                                vm.addToList(list, indexes)
                                menu.close()
                            },
                            preferredListId = preferredList,
                            onScaleChange = vm::setScale,
                            atHand = atHand,
                        )
                    }
                },
            )
        }

        RecipeMenuSheet.Shop -> {
            // The view model may still hold the previous recipe for a moment.
            val recipe = state.recipe?.takeIf { it.id == target.id }
            if (recipe != null) {
                AddToListSheet(
                    recipe = recipe,
                    scale = state.scale,
                    lists = lists,
                    preferredListId = preferredList,
                    onScaleChange = vm::setScale,
                    onAdd = { list, indexes ->
                        vm.addToList(list, indexes)
                        menu.close()
                    },
                    onDismiss = menu::close,
                    atHand = atHand,
                    planned = menu.planned,
                )
            } else if (state.error != null) {
                // A recipe that could not be loaded has nothing to add.
                LaunchedEffect(state.error) { menu.close() }
            }
        }

        RecipeMenuSheet.Cookbooks -> {
            val cookbooks by vm.cookbooks.collectAsStateWithLifecycle()
            CookbookSheet(choices = cookbooks, onToggle = vm::toggleCookbook, onCreate = vm::addToNewCookbook, onDismiss = {
                menu.sheet =
                    null
            })
        }

        null -> {}
    }
}

/** Snackbars and haptics for recipe events; [onPlan] returns true when a sheet confirms the plan itself. */
@Composable
private fun RecipeFeedback(
    vm: RecipeViewModel,
    snackbar: SnackbarHostState,
    onDelete: () -> Unit = {},
    onPlan: (LocalDate) -> Boolean = { false },
    onFail: () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    val locale = currentLocale()
    val leave by rememberUpdatedState(onDelete)
    val planned by rememberUpdatedState(onPlan)
    val failed by rememberUpdatedState(onFail)
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is RecipeEvent.AddedToList -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    launch { snackbar.showSnackbar(resources.getString(R.string.recipe_added_to_list, event.listName)) }
                }

                is RecipeEvent.Planned -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (!planned(event.date)) {
                        launch { snackbar.showSnackbar(plannedText(resources, event.date, LocalDate.now(), locale)) }
                    }
                }

                RecipeEvent.Deleted -> {
                    leave()
                }

                is RecipeEvent.Unsaved -> {
                    showUndo(snackbar, resources, R.string.recipe_unsaved) { vm.resave(event.recipe) }
                }

                is RecipeEvent.Failed -> {
                    failed()
                    launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
                }

                is RecipeEvent.Unrated -> {
                    showUndo(snackbar, resources, R.string.rating_removed) { vm.rate(event.stars) }
                }

                is RecipeEvent.Reworked -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    val before = event.before
                    if (before != null) {
                        showUndo(snackbar, resources, R.string.recipe_reworked) { vm.undoRework(before) }
                    } else {
                        launch { snackbar.showSnackbar(resources.getString(R.string.recipe_reworked)) }
                    }
                }

                is RecipeEvent.ReworkFailed -> {
                    val message = resources.getString(R.string.recipe_rework_failed) + "\n" + resources.getString(event.error.messageRes())
                    launch { snackbar.showSnackbar(message, duration = SnackbarDuration.Long) }
                }
            }
        }
    }
}

@Composable
fun RecipeDestination(id: String, nav: NavController, snackbar: SnackbarHostState, onTop: Boolean = true) {
    val vm = aromaViewModel { RecipeViewModel(id, recipes, organizers, cookbooks, shopping, mealPlans, settings, reworks, aiSettings, it) }
    val page by vm.state.collectAsStateWithLifecycle()
    val rework by vm.rework.collectAsStateWithLifecycle()
    val state = page.copy(rework = rework)
    // Shows the outcome once, then clears the rework.
    LaunchedEffect(rework?.outcome) { rework?.outcome?.let(vm::onReworkShown) }
    val lists by vm.shoppingLists.collectAsStateWithLifecycle()
    val preferredList by vm.preferredListId.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sheet by rememberSaveable { mutableStateOf<RecipeMenuSheet?>(null) }
    // The day the sheet offers ingredients for, and whether that plan is still being saved.
    var planned by rememberSaveable { mutableStateOf<Long?>(null) }
    var planning by remember { mutableStateOf(false) }
    val atHand by vm.atHand.collectAsStateWithLifecycle()
    val offers by vm.offersShopping.collectAsStateWithLifecycle()
    var organizing by rememberSaveable { mutableStateOf(false) }
    val organizers by vm.organizers.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val closeSheet = {
        sheet = null
        planned = null
        planning = false
    }
    RecipeFeedback(
        vm,
        snackbar,
        onDelete = { nav.popBackStack() },
        onPlan = { day ->
            val offering = planning
            if (offering) {
                planning = false
                planned = day.toEpochDay()
            }
            offering
        },
        onFail = { if (planning) closeSheet() },
    )
    RecipeScreen(
        state = state,
        actions =
            RecipeActions(
                onBack = { nav.popBackStack() },
                onToggleFavorite = vm::toggleFavorite,
                onRate = vm::rate,
                onScaleChange = vm::setScale,
                onMeasuresChange = vm::setMeasures,
                onToggleIngredient = vm::toggleIngredient,
                onAddToShoppingList = { sheet = RecipeMenuSheet.Shop },
                onAddToMealPlan = { sheet = RecipeMenuSheet.Plan },
                onStartCooking = { nav.navigate(CookRoute(id, state.scale)) },
                onEdit = { nav.navigate(EditorRoute(id)) },
                onShare = { state.recipe?.let { share(context, shareText(it, resources)) } },
                onOpenUrl = { openUrl(context, it) },
                onDelete = vm::delete,
                onOrganize = { organizing = true },
                onAddToCookbook = { sheet = RecipeMenuSheet.Cookbooks },
                onRework = vm::rework,
            ),
        onTop = onTop,
    )
    val recipe = state.recipe
    when {
        recipe == null -> {}

        organizing -> {
            OrganizerSheet(
                filing = Filing(recipe.categories, recipe.tags),
                organizers = organizers,
                onFile = vm::file,
                onDismiss = { organizing = false },
            )
        }

        sheet == RecipeMenuSheet.Shop -> {
            AddToListSheet(
                recipe = recipe,
                scale = state.scale,
                lists = lists,
                preferredListId = preferredList,
                onScaleChange = vm::setScale,
                onAdd = { list, indexes ->
                    vm.addToList(list, indexes)
                    sheet = null
                },
                onDismiss = { sheet = null },
                atHand = atHand,
            )
        }

        sheet == RecipeMenuSheet.Plan -> {
            PlanSheet(
                today = LocalDate.now(),
                onPlan = { date, type ->
                    vm.plan(date, type)
                    if (offers) planning = true else sheet = null
                },
                onDismiss = closeSheet,
                planning = planning,
                planned = planned?.let(LocalDate::ofEpochDay),
                offer = {
                    IngredientsToBuy(
                        recipe = recipe,
                        scale = state.scale,
                        lists = lists,
                        onAdd = { list, indexes ->
                            vm.addToList(list, indexes)
                            closeSheet()
                        },
                        preferredListId = preferredList,
                        onScaleChange = vm::setScale,
                        atHand = atHand,
                    )
                },
            )
        }

        sheet == RecipeMenuSheet.Cookbooks -> {
            val cookbooks by vm.cookbooks.collectAsStateWithLifecycle()
            CookbookSheet(choices = cookbooks, onToggle = vm::toggleCookbook, onCreate = vm::addToNewCookbook, onDismiss = { sheet = null })
        }
    }
}

@Composable
fun CookDestination(id: String, scale: Double, nav: NavController) {
    val vm = aromaViewModel { CookViewModel(id, scale, recipes, timers, settings, ratingReminder, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val keepScreenOn by vm.keepScreenOn.collectAsStateWithLifecycle()
    val context = LocalContext.current
    KeepScreenOn(keepScreenOn)
    // Timers ring through a notification.
    val askForNotifications = rememberNotificationPermissionRequest()
    // On return from the exact-alarm settings, running timers are rescheduled as exact.
    LifecycleResumeEffect(vm) {
        vm.useExactAlarms()
        onPauseOrDispose { }
    }
    CookScreen(
        state = state,
        actions =
            CookActions(
                onClose = { nav.popBackStack() },
                onStartTimer = { seconds, label ->
                    askForNotifications()
                    vm.startTimer(seconds, label)
                },
                onToggleIngredient = vm::toggleIngredient,
                onIngredientsInStepsChange = { vm.setIngredientsInSteps(it) },
                onToggleTimer = vm::toggleTimer,
                onDismissTimer = vm::dismissTimer,
                onRate = vm::rate,
                onMarkCooked = vm::markCooked,
                onFinished = vm::finished,
                onAllowExactAlarms = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val request = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                        context.startActivity(request)
                    }
                },
            ),
    )
}

@Composable
fun MealPlanDestination(nav: NavController, snackbar: SnackbarHostState, focus: PlanFocus) {
    val vm = aromaViewModel { MealPlanViewModel(mealPlans, recipes, shopping, settings) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Loads the focused day's week first; the screen then scrolls to the day.
    val focusDay = focus.day
    LaunchedEffect(focusDay) { focusDay?.let(vm::showWeekOf) }
    val search by vm.search.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    var addFor by rememberSaveable { mutableStateOf<Long?>(null) }
    // Reuses the recipe long-press menu to offer a planned dish's ingredients.
    val menu = remember { RecipeMenuState() }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is MealPlanEvent.Planned -> {
                    menu.offer(event.recipe, event.date)
                }

                is MealPlanEvent.AddedToList -> {
                    launch { snackbar.showSnackbar(resources.getString(R.string.recipe_added_to_list, event.listName)) }
                }

                is MealPlanEvent.WeekAddedToList -> {
                    launch {
                        snackbar.showSnackbar(
                            resources.getQuantityString(R.plurals.plan_week_added, event.count, event.count, event.listName),
                        )
                    }
                }

                is MealPlanEvent.Removed -> {
                    // A second removal replaces this snackbar instead of queueing behind it.
                    snackbar.currentSnackbarData?.dismiss()
                    showUndo(snackbar, resources, R.string.plan_removed, SnackbarDuration.Short) { vm.restore(event.entry) }
                }

                is MealPlanEvent.Failed -> {
                    launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
                }
            }
        }
    }
    MealPlanScreen(
        state = state,
        actions =
            MealPlanActions(
                onPreviousWeek = vm::previousWeek,
                onNextWeek = vm::nextWeek,
                onToday = vm::thisWeek,
                onAdd = { date ->
                    vm.onSearchChange("")
                    addFor = date.toEpochDay()
                },
                onOpenEntry = { entry -> entry.recipe?.let { nav.navigate(RecipeRoute(it.id)) } },
                onDeleteEntry = vm::delete,
                onShopEntry = vm::shop,
                onShopWeek = vm::shopWeek,
                onMoveEntry = vm::move,
            ),
        focus = focusDay,
        onFocusConsume = { focus.day = null },
        pastOpen = focus.pastOpen,
        onOpenPast = { focus.pastOpen = true },
    )
    addFor?.let { day ->
        AddMealSheet(
            date = LocalDate.ofEpochDay(day),
            today = state.today,
            search = search,
            onSearch = vm::onSearchChange,
            onAdd = { type, recipe, title, note ->
                vm.add(LocalDate.ofEpochDay(day), type, recipe, title, note)
                addFor = null
            },
            onAddRecipe = {
                addFor = null
                nav.navigate(AddRecipeRoute())
            },
            onDismiss = { addFor = null },
        )
    }
    RecipeMenu(menu, nav, snackbar)
}

/** [request] is a one-shot from a widget: select its list, and with "+" focus the add field. */
@Composable
fun ShoppingDestination(nav: NavController, request: LaunchRequest.Shopping?, onRequestConsume: () -> Unit) {
    val vm = aromaViewModel { ShoppingViewModel(shopping, settings, mealPlans, recipes) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    // Not saved, so rotation, process restore or returning to the tab never refocuses.
    var focusAdd by remember { mutableStateOf(false) }
    val consumeRequest by rememberUpdatedState(onRequestConsume)
    LaunchedEffect(request) {
        if (request != null) {
            consumeRequest()
            request.listId?.let(vm::select)
            focusAdd = request.add
        }
    }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is ShoppingEvent.Deleted -> {
                    // A second deletion replaces this snackbar instead of queueing behind it.
                    snackbar.currentSnackbarData?.dismiss()
                    showUndo(snackbar, resources, R.string.shopping_item_deleted, SnackbarDuration.Short) { vm.undoRemove(event.removed) }
                }

                is ShoppingEvent.Cleared -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val count = event.removed.count
                    showUndo(
                        snackbar,
                        resources,
                        resources.getQuantityString(R.plurals.shopping_cleared, count, count),
                    ) { vm.undoRemove(event.removed) }
                }

                is ShoppingEvent.CheckedAll -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val words = if (event.checked) R.plurals.shopping_checked_all else R.plurals.shopping_put_back
                    showUndo(
                        snackbar,
                        resources,
                        resources.getQuantityString(words, event.ids.size, event.ids.size),
                    ) { vm.undoChecks(event) }
                }

                is ShoppingEvent.Failed -> {
                    launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
                }

                is ShoppingEvent.AddedFromPlan -> {
                    launch {
                        snackbar.showSnackbar(
                            resources.getQuantityString(R.plurals.plan_week_added, event.count, event.count, event.listName),
                        )
                    }
                }
            }
        }
    }
    ShoppingScreen(
        state = state,
        snackbar = snackbar,
        actions =
            ShoppingActions(
                onNewItemChange = vm::onNewItemChange,
                onAddItem = vm::addItem,
                onToggle = vm::toggle,
                onDelete = vm::delete,
                onEditItem = vm::editItem,
                onReorder = vm::reorder,
                onOrderAisles = vm::orderAisles,
                onCreateAisle = vm::createAisle,
                onRenameAisle = vm::renameAisle,
                onDeleteAisle = vm::deleteAisle,
                onCheckAll = vm::checkAll,
                onPutAllBack = vm::putAllBack,
                onClearChecked = vm::clearChecked,
                onShare = { share(context, it) },
                // launchSingleTop stops a double tap from opening it twice.
                onShop = { state.list?.id?.let { nav.navigate(ShoppingModeRoute(it)) { launchSingleTop = true } } },
                onSelectList = vm::select,
                onCreateList = { vm.createList(it) },
                onRenameList = vm::renameList,
                onDeleteList = vm::deleteList,
                onAddFromPlan = vm::addFromPlan,
            ),
        focusAdd = focusAdd,
        onFocusAddConsume = { focusAdd = false },
    )
}

@Composable
fun ShoppingModeDestination(listId: String, nav: NavController) {
    val vm = aromaViewModel { ShoppingViewModel(shopping, settings, initialList = listId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            if (event is ShoppingEvent.Failed) launch { snackbar.showSnackbar(resources.getString(event.error.titleRes())) }
        }
    }
    ShoppingModeScreen(state = state, onToggle = vm::toggle, onClose = { nav.popBackStack() }, snackbar = snackbar)
}

/** [shared] is taken once; [onSharedConsume] clears it. */
@Composable
fun AddRecipeDestination(
    route: AddRecipeRoute,
    nav: NavController,
    shared: LaunchRequest.Shared? = null,
    onSharedConsume: () -> Unit = {},
) {
    val vm =
        aromaViewModel {
            AddRecipeViewModel(
                recipes,
                imports,
                settings,
                aiSettings,
                route.sharedUrl,
                route.job,
                it,
                shared?.text,
                shared?.photos.orEmpty(),
            )
        }
    // Only the view model created with the share takes it.
    val sharedConsume by rememberUpdatedState(onSharedConsume)
    LaunchedEffect(vm) { if (shared != null) sharedConsume() }
    val state by vm.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    WatchClipboard(vm::onClipboardChange)
    // System back after a share returns to the sharing app; the toolbar arrow stays in Aroma.
    val activity = LocalActivity.current
    val fromShare = rememberSaveable { route.sharedUrl != null || shared != null }
    BackHandler(enabled = fromShare && activity?.isTaskRoot == false) { activity?.finish() }
    LaunchedEffect(vm) {
        vm.created.collect { id -> nav.navigate(EditorRoute(id, fresh = true)) { popUpTo<AddRecipeRoute> { inclusive = true } } }
    }
    val outcome = state.import?.outcome
    LaunchedEffect(outcome) {
        if (outcome != null) vm.onOutcomeShown()
        if (outcome is ImportOutcome.Added) nav.navigate(RecipeRoute(outcome.recipeId)) { popUpTo<AddRecipeRoute> { inclusive = true } }
    }
    // Imports can outlive the screen and report by notification. Most finish while the user watches, so permission
    // is asked for once, and only when an import runs long enough that leaving would make sense.
    val askForNotifications = rememberNotificationPermissionRequest()
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.isImporting) {
        if (state.isImporting && !askedForNotifications) {
            delay(NOTIFY_IMPORT_AFTER_MILLIS)
            askedForNotifications = askForNotifications()
        }
    }
    AddRecipeScreen(
        state = state,
        actions =
            AddRecipeActions(
                onBack = { nav.popBackStack() },
                onInputChange = vm::onInputChange,
                onPaste = { scope.launch { clipboard.copiedText(context)?.let(vm::paste) } },
                onAddPhotos = vm::addPhotos,
                onRemovePhoto = vm::removePhoto,
                onUseAiChange = vm::onUseAiChange,
                onTranslateChange = vm::onTranslateChange,
                onImport = vm::import,
                onCancelImport = vm::cancelImport,
                onAiDisclosed = vm::onAiDisclosed,
                onAiDeclined = vm::onAiDeclined,
                onSetUpAi = { nav.navigate(AiSettingsRoute) },
                onNameChange = vm::onNameChange,
                onCreate = vm::create,
            ),
    )
}

@Composable
fun EditorDestination(route: EditorRoute, nav: NavController) {
    val id = route.id
    val locale = currentLocale()
    // A fresh recipe left unsaved is deleted in the app's own scope, as that outlives the editor.
    val vm = aromaViewModel { EditorViewModel(id, recipes, organizers, photos, locale, it, discardUnsaved = scope.takeIf { route.fresh }) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reading = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                reading.launch { readPickedPhoto(context, uri)?.let { vm.setImage(uri, it.bytes) } }
            }
        }
    LaunchedEffect(vm) {
        vm.saved.collect {
            // A recipe created from the add screen has no page underneath yet.
            val cameFromRecipe = nav.previousBackStackEntry?.destination?.hasRoute(RecipeRoute::class) == true
            nav.popBackStack()
            if (!cameFromRecipe) nav.navigate(RecipeRoute(id))
        }
    }
    EditorScreen(
        state = state,
        actions =
            EditorActions(
                onBack = { nav.popBackStack() },
                onSave = vm::save,
                onChange = vm::update,
                onPickImage = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onRetry = vm::load,
            ),
    )
}

@Composable
fun SettingsDestination(nav: NavController) {
    val context = LocalContext.current
    val vm = aromaViewModel { SettingsViewModel(settings, updates, aiSettings, autoBackups, sync, recipes, ::deleteAllData) }
    val state by vm.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        actions =
            SettingsActions(
                onBack = { nav.popBackStack() },
                onNameChange = { vm.setName(it) },
                onThemeModeChange = { vm.setThemeMode(it) },
                onDynamicColorChange = { vm.setDynamicColor(it) },
                onHomeSectionChange = { section, shown -> vm.setHomeSection(section, shown) },
                onLanguageChange = vm::setLanguage,
                onKeepScreenOnChange = { vm.setKeepScreenOn(it) },
                onShowNextStepChange = { vm.setShowNextStep(it) },
                onIngredientsInStepsChange = { vm.setIngredientsInSteps(it) },
                onAmountsInStepsChange = { vm.setAmountsInSteps(it) },
                onMeasuresChange = { vm.setMeasures(it) },
                onOfferShoppingChange = { vm.setOfferShopping(it) },
                onOpenOrganizers = { nav.navigate(OrganizersRoute) },
                onOpenAi = { nav.navigate(AiSettingsRoute) },
                onOpenBackup = { nav.navigate(BackupRoute) },
                onOpenMealie = { nav.navigate(MealieRoute) },
                onOpenPrivacy = { nav.navigate(PrivacyRoute) },
                onCheckForUpdates = vm::checkForUpdates,
                onInstallUpdate = vm::installUpdate,
                onCheckUpdatesAtStartChange = { vm.setCheckUpdatesAtStart(it) },
                onOpenLicenses = { nav.navigate(LicensesRoute) },
                onOpenUrl = { openUrl(context, it) },
                onDeleteAll = vm::deleteAll,
            ),
    )
}

@Composable
fun OrganizersDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { OrganizersViewModel(organizers) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.failures.collect { error -> launch { snackbar.showSnackbar(resources.getString(error.titleRes())) } }
    }
    OrganizersScreen(
        state = state,
        actions =
            OrganizersActions(
                onBack = { nav.popBackStack() },
                onCreate = vm::create,
                onRename = vm::rename,
                onDelete = vm::delete,
            ),
    )
}

@Composable
fun AiSettingsDestination(nav: NavController) {
    val vm = aromaViewModel { AiSettingsViewModel(aiSettings, ai, serverImports) }
    val state by vm.state.collectAsStateWithLifecycle()
    AiSettingsScreen(
        state = state,
        actions =
            AiSettingsActions(
                onBack = { nav.popBackStack() },
                onOnChange = { vm.setOn(it) },
                onChoose = { vm.choose(it) },
                onAddressChange = vm::setAddress,
                onKeyChange = { vm.setKey(it) },
                onRemoveKey = { vm.removeKey() },
                onModelChange = { vm.setModel(it) },
                onLoadModels = vm::loadModels,
                onTest = vm::testConnection,
            ),
    )
}

/** Mealie connection and sync settings. */
@Composable
fun MealieDestination(nav: NavController) {
    val vm = aromaViewModel { MealieViewModel(sync, serverImports) }
    val state by vm.state.collectAsStateWithLifecycle()
    MealieScreen(
        state = state,
        actions =
            MealieActions(
                onBack = { nav.popBackStack() },
                onAddressChange = vm::setAddress,
                onFind = { vm.find() },
                onChangeServer = vm::changeServer,
                onUsernameChange = vm::setUsername,
                onToggleToken = vm::toggleToken,
                onConnect = { vm.connect(it) },
                onConnectWithToken = { vm.connectWithToken(it) },
                onSyncNow = vm::syncNow,
                onStop = vm::stop,
                onPhotosOfflineChange = { vm.setPhotosOffline(it) },
                onReadLinksChange = { vm.setReadLinks(it) },
                onDisconnect = { vm.disconnect(it) },
            ),
    )
}

/** Manual and automatic backups and restore, through the system file pickers. */
@Composable
fun BackupDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { BackupViewModel(backups, autoBackups, documents, settings) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri -> uri?.let(vm::export) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pick) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setFolder) }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            val message =
                when (event) {
                    is BackupEvent.Exported -> resources.getQuantityString(R.plurals.backup_exported, event.recipes, event.recipes)
                    BackupEvent.Restored -> resources.getString(R.string.backup_restored)
                    is BackupEvent.Failed -> resources.getString(event.error.messageRes())
                }
            launch { snackbar.showSnackbar(message) }
        }
    }
    BackupScreen(
        state = state,
        actions =
            BackupActions(
                onBack = { nav.popBackStack() },
                onExport = { save.launch(backupName(LocalDate.now())) },
                // Some file managers report a ZIP under another MIME type, or none.
                onPickBackup = { open.launch(arrayOf(BACKUP_TYPE, "application/x-zip-compressed", "application/octet-stream")) },
                onRestore = vm::restore,
                onDismissPreview = vm::dismissPreview,
                onPickFolder = { folder.launch(null) },
                onIntervalChange = { vm.setInterval(it) },
            ),
    )
}

/** What leaves the phone and what stays, with the ways to change it. */
@Composable
fun PrivacyDestination(nav: NavController) {
    val vm = aromaViewModel { SettingsViewModel(settings, updates, aiSettings, autoBackups, sync, recipes, ::deleteAllData) }
    val state by vm.state.collectAsStateWithLifecycle()
    val imports = appContainer().serverImports
    val reading by remember(imports) { imports.reading }.collectAsStateWithLifecycle(ServerReading())
    PrivacyScreen(
        state = state,
        mealieReadsLinks = reading.links,
        actions =
            PrivacyActions(
                onBack = { nav.popBackStack() },
                onOpenAi = { nav.navigate(AiSettingsRoute) },
                onOpenMealie = { nav.navigate(MealieRoute) },
                onOpenBackup = { nav.navigate(BackupRoute) },
                onCheckUpdatesAtStartChange = { vm.setCheckUpdatesAtStart(it) },
            ),
    )
}

@Composable
fun LicensesDestination(nav: NavController) {
    LicensesScreen(onBack = { nav.popBackStack() })
}

/** The SDK check stays inline so lint sees POST_NOTIFICATIONS is only asked for on Android 13+. */
private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.checkNotificationPermission()

/** Launched, so event collection goes on and later messages never wait behind this one. */
private fun CoroutineScope.showUndo(
    snackbar: SnackbarHostState,
    resources: Resources,
    @StringRes message: Int,
    duration: SnackbarDuration = SnackbarDuration.Long,
    undo: () -> Unit,
) = showUndo(snackbar, resources, resources.getString(message), duration, undo)

private fun CoroutineScope.showUndo(
    snackbar: SnackbarHostState,
    resources: Resources,
    message: String,
    duration: SnackbarDuration = SnackbarDuration.Long,
    undo: () -> Unit,
) {
    launch {
        val result =
            snackbar.showSnackbar(
                message = message,
                actionLabel = resources.getString(R.string.action_undo),
                duration = duration,
            )
        if (result == SnackbarResult.ActionPerformed) undo()
    }
}

/** The returned request says whether it asked; callers go on whatever the answer. */
@Composable
private fun rememberNotificationPermissionRequest(): () -> Boolean {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(context, launcher) {
        {
            val needsPermission = needsNotificationPermission(context)
            if (needsPermission) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            needsPermission
        }
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        CustomTabsIntent
            .Builder()
            .setShowTitle(true)
            .build()
            .launchUrl(context, url.toUri())
    }.onFailure { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

/** How long an import runs before it is worth a notification when it ends. */
private const val NOTIFY_IMPORT_AFTER_MILLIS = 4_000L
