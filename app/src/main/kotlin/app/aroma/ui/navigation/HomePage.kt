package app.aroma.ui.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.data.settings.HomeKind
import app.aroma.feature.home.HomeActions
import app.aroma.feature.home.HomeAddSheet
import app.aroma.feature.home.HomeArrangeSheet
import app.aroma.feature.home.HomeBlockSheet
import app.aroma.feature.home.HomeEditActions
import app.aroma.feature.home.HomeEvent
import app.aroma.feature.home.HomeLayoutEvent
import app.aroma.feature.home.HomeLayoutViewModel
import app.aroma.feature.home.HomeScreen
import app.aroma.feature.home.HomeUiState
import app.aroma.feature.home.HomeViewModel
import app.aroma.feature.home.shownTitle
import app.aroma.feature.home.titleIn
import app.aroma.feature.recipes.CollectionKind
import app.aroma.feature.recipes.cookbookTarget
import app.aroma.feature.recipes.homeListTarget
import app.aroma.ui.appContainer
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.mealLabel

enum class HomeSheet { Add, Change, Arrange, PickRecipes, FillCookbook }

/** Home while its sections are arranged, and the sheet open over it. Opening another page ends the arranging. */
@Stable
class HomeEditing {
    var arranging by mutableStateOf(false)
        private set
    var focus by mutableStateOf<String?>(null)
        private set
    var sheet by mutableStateOf<HomeSheet?>(null)
        private set
    var target by mutableStateOf<String?>(null)
        private set

    fun start(section: String? = null) {
        focus = section
        arranging = true
    }

    fun open(sheet: HomeSheet, target: String? = null) {
        this.target = target
        this.sheet = sheet
    }

    fun close() {
        sheet = null
    }

    fun end() {
        if (arranging) close()
        arranging = false
    }

    companion object {
        val Saver: Saver<HomeEditing, Any> =
            listSaver(
                save = { listOf(it.arranging, it.sheet, it.target) },
                restore = { saved ->
                    HomeEditing().apply {
                        arranging = saved[0] as Boolean
                        sheet = saved[1] as HomeSheet?
                        target = saved[2] as String?
                    }
                },
            )
    }
}

@Composable
internal fun HomeDestination(nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val vm =
        aromaViewModel {
            HomeViewModel(recipes, organizers, cookbooks, mealPlans, shopping, settings, ratingReminder, cooking, appSettings.value)
        }
    val layout = aromaViewModel { HomeLayoutViewModel(settings, recipes, cookbooks) }
    val state by vm.state.collectAsStateWithLifecycle()
    val editing = requests.home
    val messages = rememberMessages(snackbar)
    val menu = rememberRecipeMenu(nav, messages)
    val cooking = appContainer().cooking
    val resources = LocalResources.current
    val mealName = mealLabel(state.meal)
    DisposableEffect(vm, editing) {
        onDispose {
            vm.forgetTicked()
            editing.end()
        }
    }
    EventEffect(vm.failures, messages::show)
    EventEffect(vm.events) { event ->
        when (event) {
            HomeEvent.Planned -> messages.show(R.string.home_planned_today)
            is HomeEvent.OfferIngredients -> menu.offer(event.recipe, event.date)
        }
    }
    EventEffect(layout.failures, messages::show)
    EventEffect(layout.events) { event ->
        when (event) {
            is HomeLayoutEvent.Removed -> {
                val name = event.block.titleIn(state.sources, resources)
                messages.offerUndo(resources.getString(R.string.home_removed, name)) { layout.restore(event) }
            }

            is HomeLayoutEvent.Reset -> {
                messages.offerUndo(R.string.home_edit_was_reset) { layout.undoReset(event.before) }
            }

            HomeLayoutEvent.Pinned -> {}
        }
    }
    HomeScreen(
        state = state,
        actions =
            HomeActions(
                onSearch = { requests.open(LaunchRequest.Search) },
                onOpenRecipe = { nav.navigate(RecipeRoute(it)) },
                onCook = { nav.cook(it, cooking.scaleOf(it)) },
                onRecipeMenu = menu::open,
                onOpenSettings = { nav.navigate(SettingsRoute) },
                onShowAll = { block, title ->
                    when {
                        block.kind != HomeKind.Ideas -> nav.navigate(CollectionRoute(CollectionKind.Section, title, block.id))
                        state.suggestionsForMeal -> nav.navigate(CollectionRoute(CollectionKind.Meal, mealName, state.meal.name))
                        else -> requests.open(LaunchRequest.AllRecipes)
                    }
                },
                onOpenRecipes = { requests.open(LaunchRequest.AllRecipes) },
                onOpenPlan = { day -> requests.open(LaunchRequest.MealPlan(day)) },
                onAddToPlan = requests::addToPlan,
                onPlanToday = vm::planToday,
                onOpenShopping = { list -> requests.open(LaunchRequest.Shopping(list)) },
                onToggleItem = vm::toggleItem,
                onOpenPantry = { nav.navigate(PantryRoute) },
                onAddRecipe = { nav.navigate(AddRecipeRoute()) },
                onRestoreBackup = { nav.navigate(BackupRoute) },
                onConnectMealie = { nav.navigate(MealieRoute) },
                onRateCooked = vm::rateCooked,
                onDismissReminder = vm::dismissReminder,
                onAnother = vm::showAnotherRandom,
                onOpenCookbook = nav::openCookbook,
                onOpenCookbooks = { nav.navigate(CookbooksRoute) },
                onAddRecipes = { editing.open(HomeSheet.FillCookbook, it.id) },
                onPickRecipes = { editing.open(HomeSheet.PickRecipes, it.id) },
                onCustomize = editing::start,
            ),
        editing = editing.arranging,
        focus = editing.focus,
        editActions =
            HomeEditActions(
                onDone = editing::end,
                onOrder = layout::order,
                onOpen = { editing.open(HomeSheet.Change, it.id) },
                onRemove = { layout.remove(it.id) },
                onAdd = { editing.open(HomeSheet.Add) },
                onReset = layout::reset,
            ),
    )
    HomeEditSheets(editing, state, layout, messages)
}

@Composable
private fun HomeEditSheets(editing: HomeEditing, state: HomeUiState, layout: HomeLayoutViewModel, messages: Messages) {
    val target = editing.target.orEmpty()
    val block = state.shown.firstOrNull { it.id == target }
    when (editing.sheet) {
        HomeSheet.Add -> {
            HomeAddSheet(
                blocks = state.shown,
                sources = state.sources,
                onAdd = layout::add,
                onNewCookbook = layout::addCookbook,
                onNewList = layout::addList,
                onDismiss = editing::close,
            )
        }

        HomeSheet.Change -> {
            if (block == null) return
            val lists by layout.lists.collectAsStateWithLifecycle()
            HomeBlockSheet(
                block = block,
                blocks = state.shown,
                sources = state.sources,
                recipeCount = lists?.firstOrNull { it.block.id == block.id }?.count ?: block.arranged.size,
                onChange = { layout.change(block.id, it) },
                onArrange = { editing.open(HomeSheet.Arrange, block.id) },
                onPick = { editing.open(HomeSheet.PickRecipes, block.id) },
                onRemove = { layout.remove(block.id) },
                onDismiss = editing::close,
            )
        }

        HomeSheet.Arrange -> {
            if (block == null) return
            val recipes by remember(block.id, block.arranged) { layout.members(block) }.collectAsStateWithLifecycle(null)
            recipes?.let {
                HomeArrangeSheet(
                    title = block.shownTitle(state.sources),
                    recipes = it,
                    onOrder = { ids -> layout.arrange(block.id, ids) },
                    onDismiss = editing::close,
                )
            }
        }

        HomeSheet.PickRecipes -> {
            PickRecipes(target, messages, onClose = editing::close) { homeListTarget(target, settings) }
        }

        HomeSheet.FillCookbook -> {
            PickRecipes(target, messages, onClose = editing::close) { cookbookTarget(target, cookbooks, organizers, recipes) }
        }

        null -> {}
    }
}
