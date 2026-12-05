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
import app.aroma.feature.settings.SettingsActions
import app.aroma.feature.settings.SettingsScreen
import app.aroma.feature.settings.SettingsViewModel
import app.aroma.feature.shopping.ShoppingActions
import app.aroma.feature.shopping.ShoppingEvent
import app.aroma.feature.shopping.ShoppingModeScreen
import app.aroma.feature.shopping.ShoppingScreen
import app.aroma.feature.shopping.ShoppingViewModel
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.KeepScreenOn
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.titleRes
import kotlinx.coroutines.CoroutineScope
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
                onRateCooked = vm::rateCooked,
                onDismissReminder = vm::dismissReminder,
            ),
    )
    RecipeMenu(menu, nav, snackbar)
}

/** The recipe tab: the library with its cookbooks; [focusSearch] asks once for the search field. */
@Composable
fun RecipesDestination(nav: NavController, snackbar: SnackbarHostState, focusSearch: Boolean, onFocusSearchConsume: () -> Unit) {
    val menu = remember { RecipeMenuState() }
    val vm = aromaViewModel { RecipesViewModel(recipes, organizers, cookbooks) }
    val state by vm.state.collectAsStateWithLifecycle()
    var newCookbook by rememberSaveable { mutableStateOf(false) }
    RecipesScreen(
        state = state,
        focusSearch = focusSearch,
        onFocusSearchConsume = onFocusSearchConsume,
        actions =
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
                onOpenCookbook = { nav.navigate(CollectionRoute(CollectionKind.Cookbook, it.name, it.id, it.description)) },
                onNewCookbook = { newCookbook = true },
                onAddRecipe = { nav.navigate(AddRecipeRoute()) },
            ),
    )
    RecipeMenu(menu, nav, snackbar)
    if (newCookbook) CookbookEditor(null, nav, snackbar, onClose = { newCookbook = false })
}

/**
 * The sheet that makes a cookbook, or changes [cookbook] and offers to delete it; once it is deleted,
 * the page of it is left.
 */
@Composable
private fun CookbookEditor(cookbook: Cookbook?, nav: NavController, snackbar: SnackbarHostState, onClose: () -> Unit) {
    val vm = aromaViewModel(key = "cookbookEditor") { CookbookEditorViewModel(cookbooks, organizers) }
    val organizers by vm.organizers.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                CookbookEvent.Deleted -> nav.popBackStack()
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
    // A cookbook shows as it is now, also once it is changed here.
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
    if (editing && book != null) CookbookEditor(book, nav, snackbar, onClose = { editing = false })
}

/** What can I cook: the recipes that go with what is at hand, each opening its page. */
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

/** A long press on a recipe card: its actions, and the sheets to plan it or put it on a list. */
@Composable
fun RecipeMenu(menu: RecipeMenuState, nav: NavController, snackbar: SnackbarHostState) {
    val target = menu.recipe ?: return
    // One view model shows whichever recipe was pressed last, rather than one staying behind for every recipe pressed.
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
        // Planned from the sheet that goes on to offer the ingredients, the sheet says so itself.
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
    when (menu.sheet) {
        RecipeMenuSheet.Actions -> {
            RecipeActionsSheet(
                recipe = target,
                isFavorite = state.isFavorite,
                onCook = { nav.navigate(CookRoute(target.id, 1.0)) },
                onPlan = { menu.sheet = RecipeMenuSheet.Plan },
                onShop = { menu.sheet = RecipeMenuSheet.Shop },
                onCookbook = { menu.sheet = RecipeMenuSheet.Cookbooks },
                onToggleFavorite = vm::toggleFavorite,
                onShare = { state.recipe?.takeIf { it.id == target.id }?.let { share(context, shareText(it, resources)) } },
                onDismiss = { if (menu.sheet == RecipeMenuSheet.Actions) menu.sheet = null },
            )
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
            // Offered for a recipe just planned elsewhere, the one shown before may still be there for a moment.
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

/**
 * Says what became of an action on a recipe; [onDelete] leaves the recipe once it is gone. A plan
 * [onPlan] takes in, as a sheet that goes on to offer the ingredients says it, has no snackbar;
 * [onFail] hears of any action that failed.
 */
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
    // How the rework ended shows once, in a snackbar, and the rework is done with.
    LaunchedEffect(rework?.outcome) { rework?.outcome?.let(vm::onReworkShown) }
    val lists by vm.shoppingLists.collectAsStateWithLifecycle()
    val preferredList by vm.preferredListId.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sheet by rememberSaveable { mutableStateOf<RecipeMenuSheet?>(null) }
    // Planned from the sheet, the day it is planned for while the sheet offers the ingredients; planning while on its way.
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
    // A timer that runs out rings in a notification.
    val askForNotifications = rememberNotificationPermissionRequest()
    // Back from the settings that allow exact alarms, the timers running meanwhile ring on time too.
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
    // A day asked for from elsewhere: its week first, then the day in view.
    val focusDay = focus.day
    LaunchedEffect(focusDay) { focusDay?.let(vm::showWeekOf) }
    val search by vm.search.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    var addFor by rememberSaveable { mutableStateOf<Long?>(null) }
    // A dish planned here goes on to offer its ingredients, in the sheet a long press on a recipe has.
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
    )
    addFor?.let { day ->
        AddMealSheet(
            date = LocalDate.ofEpochDay(day),
            search = search,
            onSearch = vm::onSearchChange,
            onAdd = { type, recipe, title, note ->
                vm.add(LocalDate.ofEpochDay(day), type, recipe, title, note)
                addFor = null
            },
            onDismiss = { addFor = null },
        )
    }
    RecipeMenu(menu, nav, snackbar)
}

/** The shopping tab; [request] asks once for a widget's list, and with its "+" for the field that adds to it. */
@Composable
fun ShoppingDestination(nav: NavController, request: LaunchRequest.Shopping?, onRequestConsume: () -> Unit) {
    val vm = aromaViewModel { ShoppingViewModel(shopping, settings, mealPlans, recipes) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    // Kept here, not saved: rotation, a restored process or coming back to the tab never asks again.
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
                // A second tap while shopping mode opens does not open it twice.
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

/** Shopping mode for list [listId], over everything else, until it is closed. */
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

/** The add screen; [shared] is a recipe's text or photos another app shared, taken once, as [onSharedConsume] tells. */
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
    // The screen that was made with the share took it; another one must not take it again.
    val sharedConsume by rememberUpdatedState(onSharedConsume)
    LaunchedEffect(vm) { if (shared != null) sharedConsume() }
    val state by vm.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    WatchClipboard(vm::onClipboardChange)
    // Back from what another app shared returns to that app, which Aroma opened over; the arrow stays in Aroma.
    val activity = LocalActivity.current
    val fromShare = rememberSaveable { route.sharedUrl != null || shared != null }
    BackHandler(enabled = fromShare && activity?.isTaskRoot == false) { activity?.finish() }
    LaunchedEffect(vm) {
        vm.created.collect { id -> nav.navigate(EditorRoute(id)) { popUpTo<AddRecipeRoute> { inclusive = true } } }
    }
    val outcome = state.import?.outcome
    LaunchedEffect(outcome) {
        if (outcome != null) vm.onOutcomeShown()
        if (outcome is ImportOutcome.Added) nav.navigate(RecipeRoute(outcome.recipeId)) { popUpTo<AddRecipeRoute> { inclusive = true } }
    }
    // An import may outlast the screen; a notification then says how it ended. The screen asks once.
    val askForNotifications = rememberNotificationPermissionRequest()
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.isImporting) {
        if (state.isImporting && !askedForNotifications) askedForNotifications = askForNotifications()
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
fun EditorDestination(id: String, nav: NavController) {
    val locale = currentLocale()
    val vm = aromaViewModel { EditorViewModel(id, recipes, organizers, photos, locale, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch { readPickedPhoto(context, uri)?.let { vm.setImage(uri, it.bytes) } }
            }
        }
    LaunchedEffect(vm) {
        vm.saved.collect {
            // Made from the add screen, the recipe's page is not underneath yet.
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
                onCheckForUpdates = vm::checkForUpdates,
                onInstallUpdate = vm::installUpdate,
                onCheckUpdatesAtStartChange = { vm.setCheckUpdatesAtStart(it) },
                onOpenLicenses = { nav.navigate(LicensesRoute) },
                onOpenUrl = { openUrl(context, it) },
                onDeleteAll = vm::deleteAll,
            ),
    )
}

/** The categories and tags, to name, rename and remove. */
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

/** The AI Aroma reads with: the service, its key and the model. */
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

/** The connection to the user's Mealie, and how keeping in step with it goes. */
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

/** Backups by hand and by themselves, and restoring one; files and the folder are picked through Android's pickers. */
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
                // Some file managers name a ZIP by another type, or by none.
                onPickBackup = { open.launch(arrayOf(BACKUP_TYPE, "application/x-zip-compressed", "application/octet-stream")) },
                onRestore = vm::restore,
                onDismissPreview = vm::dismissPreview,
                onPickFolder = { folder.launch(null) },
                onIntervalChange = { vm.setInterval(it) },
            ),
    )
}

@Composable
fun LicensesDestination(nav: NavController) {
    LicensesScreen(onBack = { nav.popBackStack() })
}

/**
 * Whether to ask for the permission to post notifications, which Android 13 brought. The version
 * check stays in sight here, so lint knows the permission's name exists where it is asked for.
 */
private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.checkNotificationPermission()

/**
 * Shows [message] with an undo, which runs [undo] once tapped. Launched, so the events go on being
 * collected and the next message never waits behind this one.
 */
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

/**
 * Asks for leave to post notifications where Android wants it asked and it is not given yet; the
 * request it returns says whether it asked. Whatever the answer, the work goes on.
 */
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
