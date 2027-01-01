package app.aroma.ui.navigation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.feature.mealplan.AddMealSheet
import app.aroma.feature.mealplan.MealPlanActions
import app.aroma.feature.mealplan.MealPlanEvent
import app.aroma.feature.mealplan.MealPlanScreen
import app.aroma.feature.mealplan.MealPlanViewModel
import app.aroma.feature.shopping.ShoppingActions
import app.aroma.feature.shopping.ShoppingEvent
import app.aroma.feature.shopping.ShoppingModeScreen
import app.aroma.feature.shopping.ShoppingScreen
import app.aroma.feature.shopping.ShoppingViewModel
import app.aroma.feature.shopping.rememberNewItemState
import app.aroma.ui.aromaViewModel
import java.time.LocalDate

@Composable
internal fun MealPlanDestination(nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val vm = aromaViewModel { MealPlanViewModel(mealPlans, recipes, shopping, settings) }
    val week by vm.state.collectAsStateWithLifecycle()
    val hasRecipes by vm.hasRecipes.collectAsStateWithLifecycle()
    LaunchedEffect(requests.planDay) { requests.planDay?.let(vm::showWeekOf) }
    val resources = LocalResources.current
    val messages = rememberMessages(snackbar)
    val menu = rememberRecipeMenu(nav, messages)
    var addFor by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(requests.addTo) {
        addFor = requests.addTo ?: return@LaunchedEffect
        requests.addTo = null
    }
    EventEffect(vm.failures, messages::show)
    EventEffect(vm.events) { event ->
        when (event) {
            is MealPlanEvent.OfferIngredients -> {
                menu.offer(event.recipe, event.date)
            }

            is MealPlanEvent.RecipeAddedToList -> {
                messages.addedToList(event.listName)
            }

            is MealPlanEvent.WeekAddedToList -> {
                messages.weekAdded(event.recipes, event.listName)
            }

            is MealPlanEvent.Removed -> {
                messages.offerUndo(resources.getString(R.string.plan_removed), SnackbarDuration.Short, replacing = true) {
                    vm.restore(event.entry)
                }
            }
        }
    }
    val focus = requests.planDay
    val pastOpen = requests.pastDaysOpen
    MealPlanScreen(
        state = remember(week, focus, pastOpen) { week.copy(focus = focus, pastOpen = pastOpen) },
        actions =
            MealPlanActions(
                onPreviousWeek = vm::previousWeek,
                onNextWeek = vm::nextWeek,
                onThisWeek = vm::thisWeek,
                onFocusConsume = { requests.planDay = null },
                onOpenPast = { requests.pastDaysOpen = true },
                onAdd = { addFor = it },
                onOpenEntry = { entry -> entry.recipe?.let { nav.navigate(RecipeRoute(it.id)) } },
                onMoveEntry = vm::move,
                onRemoveEntry = vm::remove,
                onShopEntry = vm::shop,
                onShopWeek = vm::shopWeek,
                onOpenList = { requests.open(LaunchRequest.Shopping(week.recipesAhead.firstNotNullOfOrNull(week.onLists::get))) },
            ),
    )
    addFor?.let { date ->
        val search by vm.search.collectAsStateWithLifecycle()
        val close = {
            addFor = null
            vm.onSearchChange("")
        }
        AddMealSheet(
            date = date,
            today = week.today,
            hasRecipes = hasRecipes,
            search = search,
            onSearch = vm::onSearchChange,
            onAdd = { day, meal, recipe, title, note ->
                vm.add(day, meal, recipe, title, note)
                close()
            },
            onAddRecipe = {
                close()
                nav.navigate(AddRecipeRoute())
            },
            onDismiss = close,
        )
    }
}

@Composable
internal fun ShoppingDestination(nav: NavController, requests: PageRequests) {
    val vm = aromaViewModel { ShoppingViewModel(shopping, settings, mealPlans, recipes) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val messages = rememberMessages(snackbar)
    val newItem = rememberNewItemState()
    LaunchedEffect(requests.shopping) {
        requests.shopping?.let { request ->
            requests.shopping = null
            request.listId?.let(vm::select)
            if (request.add) newItem.ask()
        }
    }
    EventEffect(vm.failures, messages::show)
    EventEffect(vm.events) { event ->
        fun counted(plural: Int, count: Int) = resources.getQuantityString(plural, count, count)
        when (event) {
            is ShoppingEvent.ItemDeleted -> {
                messages.offerUndo(resources.getString(R.string.shopping_item_deleted), SnackbarDuration.Short, replacing = true) {
                    vm.undoRemove(event.removed)
                }
            }

            is ShoppingEvent.CheckedCleared -> {
                val cleared = counted(R.plurals.shopping_cleared, event.removed.count)
                messages.offerUndo(cleared, replacing = true) { vm.undoRemove(event.removed) }
            }

            is ShoppingEvent.AllChecked -> {
                val done = if (event.checked) R.plurals.shopping_checked_all else R.plurals.shopping_put_back
                messages.offerUndo(counted(done, event.itemIds.size), replacing = true) { vm.undoChecks(event) }
            }

            is ShoppingEvent.PlanAdded -> {
                messages.weekAdded(event.recipes, event.listName)
            }
        }
    }
    ShoppingScreen(
        state = state,
        snackbar = snackbar,
        actions =
            ShoppingActions(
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
                onShare = context::share,
                onGoShopping = { state.list?.id?.let { nav.navigate(ShoppingModeRoute(it)) } },
                onSelectList = vm::select,
                onCreateList = vm::createList,
                onRenameList = vm::renameList,
                onDeleteList = vm::deleteList,
                onAddFromPlan = vm::addFromPlan,
            ),
        newItem = newItem,
    )
}

@Composable
internal fun ShoppingModeDestination(route: ShoppingModeRoute, nav: NavController) {
    val vm = aromaViewModel { ShoppingViewModel(shopping, settings, mealPlans, recipes, initialList = route.listId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    ShoppingModeScreen(state = state, onToggle = vm::toggle, onClose = { nav.popBackStack() }, snackbar = snackbar)
}
