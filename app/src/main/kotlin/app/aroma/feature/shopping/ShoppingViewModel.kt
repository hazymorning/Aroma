package app.aroma.feature.shopping

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.RemovedItems
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/** Delay before a check is saved, so the row shows its check before it moves. */
private const val SETTLE_MILLIS = 450L

/** How far ahead "add from plan" looks. */
private const val PLAN_DAYS = 7L

sealed interface ShoppingEvent {
    /** An item was deleted; undo with [ShoppingViewModel.undoRemove]. */
    data class Deleted(val removed: RemovedItems) : ShoppingEvent

    /** Checked items were cleared; undo with [ShoppingViewModel.undoRemove]. */
    data class Cleared(val removed: RemovedItems) : ShoppingEvent

    /** [ids] were all checked, or unchecked if [checked] is false; undo with [ShoppingViewModel.undoChecks]. */
    data class CheckedAll(val listId: String, val ids: List<String>, val checked: Boolean) : ShoppingEvent

    /** [count] planned recipes' ingredients went onto [listName]. */
    data class AddedFromPlan(val count: Int, val listName: String) : ShoppingEvent

    data class Failed(val error: AromaError) : ShoppingEvent
}

/** Shows the requested list, else the last used, else the first. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingViewModel(
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val mealPlans: MealPlanRepository? = null,
    private val recipes: RecipeRepository? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    /** Lets shopping mode show the list it was opened for. */
    initialList: String? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ShoppingUiState())
    val state: StateFlow<ShoppingUiState> = mutableState.asStateFlow()

    private val outbox = Channel<ShoppingEvent>(Channel.BUFFERED)
    val events: Flow<ShoppingEvent> = outbox.receiveAsFlow()

    /** Overrides the last list remembered in settings. */
    private val chosen = MutableStateFlow(initialList)

    /** Pending saves of checks already shown, by item id. */
    private val settling = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            combine(shopping.lists(), chosen, settings.settings.map { it.lastShoppingList }) { lists, chosen, remembered ->
                val id = listOf(chosen, remembered).firstOrNull { wanted -> lists.any { it.id == wanted } } ?: lists.firstOrNull()?.id
                lists to id
            }.distinctUntilChanged()
                .flatMapLatest { (lists, id) -> (id?.let(shopping::list) ?: flowOf(null)).map { list -> lists to list } }
                .collect { (lists, list) ->
                    val checks = list?.let(::settle).orEmpty()
                    mutableState.update { it.copy(lists = lists, list = list, isLoading = false, settlingChecks = checks) }
                }
        }
        // Apart from the list shown, so ticking an item off does not reload it.
        viewModelScope.launch {
            shopping.openCounts().collect { counts -> mutableState.update { it.copy(openCounts = counts) } }
        }
        mealPlans?.let { plans ->
            viewModelScope.launch {
                plans
                    .range(LocalDate.now(clock), PLAN_DAYS)
                    .map { entries -> entries.mapNotNull { it.recipe?.id }.distinct().size }
                    .distinctUntilChanged()
                    .collect { planned -> mutableState.update { it.copy(plannedRecipes = planned) } }
            }
        }
    }

    fun select(listId: String) {
        chosen.value = listId
        viewModelScope.launch { settings.setLastShoppingList(listId) }
    }

    fun onNewItemChange(text: String) = mutableState.update { it.copy(newItem = text) }

    /** Pasted multi-line text becomes one item per line; the very first item starts the list it goes on. */
    fun addItem() {
        val lines =
            state.value.newItem
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (lines.isEmpty() || state.value.isLoading) return
        val listId = state.value.list?.id
        mutableState.update { it.copy(newItem = "") }
        edit {
            val id = listId ?: shopping.listToFill(preferred = null).id.also(::select)
            lines.forEach { shopping.add(id, it) }
        }
    }

    /**
     * Shows the check at once but saves it [SETTLE_MILLIS] later, so the row moves only after its check is drawn.
     * A second tap in the meantime cancels it.
     */
    fun toggle(item: ShoppingItem) {
        val waiting = settling.remove(item.id)
        if (waiting != null) {
            waiting.cancel()
            mutableState.update { it.copy(settlingChecks = it.settlingChecks - item.id) }
            return
        }
        mutableState.update { it.copy(settlingChecks = it.settlingChecks + (item.id to !item.checked)) }
        settling[item.id] =
            viewModelScope.launch {
                delay(SETTLE_MILLIS)
                settling.remove(item.id)
                attempt { shopping.setChecked(item.listId, listOf(item.id), !item.checked) }
                    .onFailure { error ->
                        mutableState.update { it.copy(settlingChecks = it.settlingChecks - item.id) }
                        outbox.send(ShoppingEvent.Failed(error.toAromaError()))
                    }
            }
    }

    /** Checks [list] does not show yet; those it already shows have their pending save cancelled. */
    private fun settle(list: ShoppingList): Map<String, Boolean> {
        val checked = list.items.associate { it.id to it.checked }
        val (arrived, pending) =
            state.value.settlingChecks.entries
                .partition { (id, shown) -> checked[id] == shown }
        arrived.forEach { settling.remove(it.key)?.cancel() }
        return pending.filter { it.key in checked }.associate { it.key to it.value }
    }

    fun rename(item: ShoppingItem, text: String) = edit { shopping.rename(item.listId, item.id, text) }

    fun delete(item: ShoppingItem) =
        edit {
            shopping.delete(item.listId, item.id)?.let { removed -> outbox.send(ShoppingEvent.Deleted(removed)) }
        }

    fun undoRemove(removed: RemovedItems) = edit { shopping.restore(removed) }

    /** Removes checked items, undoable through [ShoppingEvent.Cleared]. */
    fun clearChecked() {
        val listId = state.value.list?.id ?: return
        settleNow()
        edit {
            val removed = shopping.clearChecked(listId)
            if (removed.count > 0) outbox.send(ShoppingEvent.Cleared(removed))
        }
    }

    /** For a delivery, or a shop done without the phone. */
    fun checkAll() = checkEvery(checked = true)

    /** For a list bought again and again. */
    fun putAllBack() = checkEvery(checked = false)

    private fun checkEvery(checked: Boolean) {
        val shown = state.value
        val list = shown.list ?: return
        // As shown, so a row checked a moment ago counts as checked.
        val ids = list.items.filter { shown.isChecked(it) != checked }.map { it.id }
        settleNow()
        if (ids.isEmpty()) return
        edit {
            val changed = shopping.setChecked(list.id, ids, checked)
            if (changed.isNotEmpty()) outbox.send(ShoppingEvent.CheckedAll(list.id, changed, checked))
        }
    }

    fun undoChecks(event: ShoppingEvent.CheckedAll) = edit { shopping.setChecked(event.listId, event.ids, !event.checked) }

    /** Saves pending checks now, so the following change starts from them. */
    private fun settleNow() {
        val waiting = state.value.settlingChecks
        if (waiting.isEmpty()) return
        settling.values.forEach { it.cancel() }
        settling.clear()
        val list = state.value.list ?: return
        val changed = list.items.filter { item -> waiting[item.id]?.let { it != item.checked } == true }
        mutableState.update { it.copy(settlingChecks = emptyMap()) }
        edit {
            changed.groupBy { waiting.getValue(it.id) }.forEach { (checked, items) ->
                shopping.setChecked(list.id, items.map { it.id }, checked)
            }
        }
    }

    /** [orderedIds] are one aisle's open items in their new order. */
    fun reorder(orderedIds: List<String>) {
        val listId = state.value.list?.id ?: return
        edit { shopping.reorder(listId, orderedIds) }
    }

    /** [aisleIds] in store order. */
    fun orderAisles(aisleIds: List<String>) {
        val listId = state.value.list?.id ?: return
        edit { shopping.orderAisles(listId, aisleIds) }
    }

    fun createAisle(name: String) = edit { shopping.createAisle(name) }

    fun renameAisle(aisle: Aisle, name: String) = edit { shopping.renameAisle(aisle.id, name) }

    fun deleteAisle(aisle: Aisle) = edit { shopping.deleteAisle(aisle.id) }

    /** [text] is null when unchanged; a null [aisle] means none. */
    fun editItem(item: ShoppingItem, text: String?, aisle: Aisle?) = edit { shopping.editItem(item.listId, item.id, text, aisle) }

    /** Adds the ingredients of every recipe planned in the next [PLAN_DAYS] days. */
    fun addFromPlan() {
        val plans = mealPlans ?: return
        val recipes = recipes ?: return
        val list = state.value.list ?: return
        viewModelScope.launch {
            attempt {
                val planned =
                    plans
                        .read(LocalDate.now(clock), PLAN_DAYS)
                        .mapNotNull { it.recipe?.id }
                        .distinct()
                        .mapNotNull { recipes.get(it) }
                planned.forEach { shopping.addRecipe(list.id, it, 1.0) }
                planned.size
            }.onSuccess { count ->
                if (count > 0) outbox.send(ShoppingEvent.AddedFromPlan(count, list.name))
            }.onFailure { error -> outbox.send(ShoppingEvent.Failed(error.toAromaError())) }
        }
    }

    fun createList(name: String) =
        viewModelScope.launch {
            attempt { shopping.createList(name) }
                .onSuccess(::select)
                .onFailure { error -> outbox.send(ShoppingEvent.Failed(error.toAromaError())) }
        }

    fun renameList(name: String) {
        val listId = state.value.list?.id ?: return
        edit { shopping.renameList(listId, name) }
    }

    fun deleteList() {
        val listId = state.value.list?.id ?: return
        viewModelScope.launch {
            attempt { shopping.deleteList(listId) }
                .onSuccess {
                    if (chosen.value == listId) chosen.value = null
                    if (settings.settings.first().lastShoppingList == listId) settings.setLastShoppingList(null)
                }.onFailure { error -> outbox.send(ShoppingEvent.Failed(error.toAromaError())) }
        }
    }

    private fun edit(block: suspend () -> Unit) {
        viewModelScope.launch {
            attempt { block() }.onFailure { error -> outbox.send(ShoppingEvent.Failed(error.toAromaError())) }
        }
    }
}
