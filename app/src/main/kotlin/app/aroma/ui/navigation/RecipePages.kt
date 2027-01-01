package app.aroma.ui.navigation

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.feature.cook.AlarmHint
import app.aroma.feature.cook.CookActions
import app.aroma.feature.cook.CookScreen
import app.aroma.feature.cook.CookViewModel
import app.aroma.feature.editor.ReworkOutcome
import app.aroma.feature.home.HomeLayoutViewModel
import app.aroma.feature.home.PinSheet
import app.aroma.feature.recipe.CookbookSheet
import app.aroma.feature.recipe.IngredientsToBuy
import app.aroma.feature.recipe.OrganizerSheet
import app.aroma.feature.recipe.RatingSheet
import app.aroma.feature.recipe.RecipeActions
import app.aroma.feature.recipe.RecipeActionsMenu
import app.aroma.feature.recipe.RecipeEvent
import app.aroma.feature.recipe.RecipeMenuSheet
import app.aroma.feature.recipe.RecipeMenuState
import app.aroma.feature.recipe.RecipeScreen
import app.aroma.feature.recipe.RecipeUiState
import app.aroma.feature.recipe.RecipeViewModel
import app.aroma.feature.recipe.ReworkSheet
import app.aroma.feature.recipe.shareText
import app.aroma.ui.appContainer
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.HideThen
import app.aroma.ui.components.PlanSheet
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.plannedText
import app.aroma.ui.theme.DishAccent
import app.aroma.ui.theme.currentLocale

@Composable
private fun recipeViewModel(id: String): RecipeViewModel {
    val locale = currentLocale()
    val vm =
        aromaViewModel {
            RecipeViewModel(id, locale, recipes, organizers, cookbooks, shopping, mealPlans, settings, cooking, reworks, aiSettings, sync)
        }
    LaunchedEffect(vm, id, locale) { vm.show(id, locale) }
    return vm
}

@Composable
internal fun RecipeDestination(id: String, nav: NavController, snackbar: SnackbarHostState, onTop: Boolean) {
    val vm = recipeViewModel(id)
    val page by vm.state.collectAsStateWithLifecycle()
    val rework by vm.rework.collectAsStateWithLifecycle()
    val state = remember(page, rework) { page.copy(rework = rework) }
    val recipe = page.recipe
    LaunchedEffect(rework?.outcome) { rework?.outcome?.let(vm::onReworkShown) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val messages = rememberMessages(snackbar)
    val menu = rememberSaveable(saver = RecipeMenuState.Saver) { RecipeMenuState() }
    RecipeFeedback(vm, messages, menu, onDelete = { nav.popBackStack(RecipeRoute(id), inclusive = true) })
    RecipeScreen(
        state = state,
        actions =
            RecipeActions(
                onBack = { nav.popBackStack() },
                onToggleFavorite = vm::toggleFavorite,
                onScaleChange = vm::setScale,
                onToggleIngredient = vm::toggleIngredient,
                onStartCooking = { nav.cook(id, vm.state.value.scale) },
                onEdit = { nav.navigate(EditorRoute(id)) },
                onShare = { recipe?.let { context.share(shareText(it, resources)) } },
                onOpenUrl = context::openWebPage,
                onOpen = menu::show,
            ),
        onTop = onTop,
    )
    RecipeMenuSheets(menu, vm, state, messages)
}

@Composable
internal fun rememberRecipeMenu(nav: NavController, messages: Messages): RecipeMenuState {
    val menu = remember { RecipeMenuState() }
    RecipeMenu(menu, nav, messages)
    return menu
}

@Composable
private fun RecipeMenu(menu: RecipeMenuState, nav: NavController, messages: Messages) {
    val target = menu.recipe ?: return
    val vm = recipeViewModel(target.id)
    val state by vm.state.collectAsStateWithLifecycle()
    val recipe = state.recipe?.takeIf { it.id == target.id }
    val context = LocalContext.current
    val resources = LocalResources.current
    val cooking = appContainer().cooking
    RecipeFeedback(vm, messages, menu)
    RecipeActionsMenu(
        open = menu.sheet == RecipeMenuSheet.Actions,
        recipe = target,
        anchor = menu.anchor,
        isFavorite = recipe?.isFavorite ?: target.isFavorite,
        actions =
            RecipeActions(
                onToggleFavorite = vm::toggleFavorite,
                onStartCooking = { nav.cook(target.id, cooking.scaleOf(target.id)) },
                onEdit = { nav.navigate(EditorRoute(target.id)) },
                onShare = { recipe?.let { context.share(shareText(it, resources)) } },
                onOpen = menu::show,
            ),
        onDismiss = { if (menu.sheet == RecipeMenuSheet.Actions) menu.close() },
        isCooking = state.isCooking && state.id == target.id,
    )
    if (recipe != null) RecipeMenuSheets(menu, vm, state, messages)
}

@Composable
private fun RecipeMenuSheets(menu: RecipeMenuState, vm: RecipeViewModel, state: RecipeUiState, messages: Messages) {
    val recipe = state.recipe ?: return
    val lists = vm.shoppingLists.collectAsStateWithLifecycle().value ?: return
    val toBuy: @Composable ColumnScope.(HideThen) -> Unit = { hideThen ->
        IngredientsToBuy(
            recipe = recipe,
            scale = state.scale,
            atHand = state.atHand,
            lists = lists,
            onScaleChange = vm::setScale,
            onAdd = { list, ingredients ->
                hideThen {
                    menu.close()
                    vm.addToList(list, ingredients)
                }
            },
        )
    }
    // They are about the dish and have its colour, too.
    DishAccent(recipe.photo) {
        when (menu.sheet) {
            RecipeMenuSheet.Plan -> {
                PlanSheet(
                    dish = recipe.name,
                    today = state.today,
                    onPlan = { day, meal ->
                        menu.awaitPlan()
                        vm.plan(day, meal)
                    },
                    onDismiss = menu::close,
                    planning = menu.planning,
                    offer = toBuy,
                )
            }

            RecipeMenuSheet.Shop -> {
                AromaBottomSheet(menu::close, title = recipe.name, eyebrow = stringResource(R.string.recipe_add_to_list), content = toBuy)
            }

            RecipeMenuSheet.Pins -> {
                val home = aromaViewModel { HomeLayoutViewModel(settings, recipes, cookbooks) }
                val pinned by home.lists.collectAsStateWithLifecycle()
                EventEffect(home.failures, messages::show)
                PinSheet(
                    recipeId = recipe.id,
                    dish = recipe.name,
                    lists = pinned,
                    onToggle = { home.toggleRecipe(it, recipe.id) },
                    onCreate = { home.addListHolding(it, recipe.id) },
                    onDismiss = menu::close,
                )
            }

            RecipeMenuSheet.Cookbooks -> {
                val cookbooks by vm.cookbooksByRecipe.collectAsStateWithLifecycle()
                CookbookSheet(recipe.name, cookbooks[recipe.id], vm::file, onCreate = vm::addToNewCookbook, onDismiss = menu::close)
            }

            RecipeMenuSheet.Organizers -> {
                val organizers by vm.organizers.collectAsStateWithLifecycle()
                OrganizerSheet(recipe.name, recipe.organizers, organizers, onFile = vm::file, onDismiss = menu::close)
            }

            RecipeMenuSheet.Measures -> {
                ChoiceSheet(
                    title = stringResource(R.string.measures_title),
                    options = MeasureSystem.entries,
                    selected = state.measures,
                    optionLabel = { stringResource(it.labelRes()) },
                    onSelect = vm::setMeasures,
                    onDismiss = menu::close,
                )
            }

            RecipeMenuSheet.Rating -> {
                RatingSheet(recipe.name, recipe.rating, onRate = vm::rate, onDismiss = menu::close)
            }

            RecipeMenuSheet.Rework -> {
                ReworkSheet(recipe.name, state.translate, state.sendsTo, onRework = vm::rework, onDismiss = menu::close)
            }

            RecipeMenuSheet.Delete -> {
                DeleteDialog(
                    title = stringResource(R.string.recipe_delete_title),
                    text =
                        stringResource(
                            if (state.isSynced) R.string.recipe_delete_synced else R.string.recipe_delete_message,
                            recipe.name,
                        ),
                    onDelete = vm::delete,
                    onDismiss = menu::close,
                )
            }

            RecipeMenuSheet.Actions, null -> {}
        }
    }
}

@Composable
private fun RecipeFeedback(vm: RecipeViewModel, messages: Messages, menu: RecipeMenuState, onDelete: () -> Unit = {}) {
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    val locale = currentLocale()
    val confirm = { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    EventEffect(vm.failures) { error ->
        menu.planned(null)
        messages.show(error)
    }
    EventEffect(vm.events) { event ->
        when (event) {
            is RecipeEvent.AddedToList -> {
                confirm()
                messages.addedToList(event.listName)
            }

            is RecipeEvent.Planned -> {
                confirm()
                if (!menu.planned(event.day.takeIf { event.offersIngredients })) {
                    messages.show(plannedText(resources, event.day, vm.state.value.today, locale))
                }
            }

            RecipeEvent.Deleted -> {
                onDelete()
            }

            is RecipeEvent.Unsaved -> {
                messages.offerUndo(R.string.recipe_unsaved) { vm.saveAgain(event.recipeId) }
            }

            is RecipeEvent.Unrated -> {
                messages.offerUndo(R.string.rating_removed) { vm.rate(event.stars) }
            }

            is RecipeEvent.Reworked -> {
                when (val outcome = event.outcome) {
                    is ReworkOutcome.Reworked -> {
                        confirm()
                        messages.offerUndo(R.string.recipe_reworked) { vm.undoRework(outcome.rework) }
                    }

                    is ReworkOutcome.Failed -> {
                        val reason = resources.getString(outcome.error.messageRes())
                        messages.show(resources.getString(R.string.recipe_rework_failed) + "\n" + reason, SnackbarDuration.Long)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CookDestination(route: CookRoute, nav: NavController, snackbar: SnackbarHostState) {
    val locale = currentLocale()
    val vm = aromaViewModel { CookViewModel(route.id, route.scale, locale, recipes, cooking, timers, settings, ratingReminder, it) }
    LaunchedEffect(vm, locale) { vm.readIn(locale) }
    val state by vm.state.collectAsStateWithLifecycle()
    val ticking by vm.ticking.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val messages = rememberMessages(snackbar)
    EventEffect(vm.failures, messages::show)
    val askForNotifications = rememberNotificationPermissionRequest()
    LifecycleResumeEffect(vm) {
        vm.followPermissions()
        onPauseOrDispose { }
    }
    CookScreen(
        modifier = if (state.keepScreenOn) Modifier.keepScreenOn() else Modifier,
        state = state,
        timers = { ticking },
        initialPage = vm.firstStep,
        actions =
            CookActions(
                onClose = { nav.popBackStack() },
                onStartTimer = { step, seconds, label ->
                    askForNotifications()
                    vm.startTimer(step, seconds, label)
                },
                onToggleIngredient = vm::toggleIngredient,
                onIngredientsInStepsChange = vm::setIngredientsInSteps,
                onToggleTimer = vm::toggleTimer,
                onAddMinute = vm::addMinute,
                onDismissTimer = { id ->
                    // One that has rung is done with, one that still runs may have been stopped by mistake.
                    vm.dismissTimer(id)?.takeIf { timer -> timer.isRunning || timer.remainingMillis > 0 }?.let { stopped ->
                        messages.offerUndo(R.string.cook_timer_stopped) { vm.restoreTimer(stopped) }
                    }
                },
                onRate = vm::rate,
                onMarkCooked = vm::markCooked,
                onTurned = vm::turnedTo,
                onAllowAlarms = { hint -> messages.opening { context.startActivity(settingsFor(hint, context.packageName)) } },
            ),
    )
}

/** Where Android lets the cook allow what a timer lacks. Before Android 12 nobody has to allow exact alarms. */
private fun settingsFor(hint: AlarmHint, app: String): Intent =
    if (hint == AlarmHint.Late && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$app".toUri())
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app)
    }
