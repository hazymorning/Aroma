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

/** How long a checked row stays in place before it moves into or out of the basket. */
private const val SETTLE_MILLIS = 450L

/** The days ahead whose planned recipes fill an empty list. */
private const val PLAN_DAYS = 7L

sealed interface ShoppingEvent {
    /** An item left its list; [ShoppingViewModel.undoRemove] puts it back. */
    data class Deleted(val removed: RemovedItems) : ShoppingEvent

    /** What was ticked off left its list; [ShoppingViewModel.undoRemove] puts it back. */
    data class Cleared(val removed: RemovedItems) : ShoppingEvent

    /** The items [ids] were all ticked off, or all put back where [checked] is false; [ShoppingViewModel.undoChecks] turns them back. */
    data class CheckedAll(val listId: String, val ids: List<String>, val checked: Boolean) : ShoppingEvent

    /** The ingredients of [count] planned recipes went onto list [listName]. */
    data class AddedFromPlan(val count: Int, val listName: String) : ShoppingEvent

    data class Failed(val error: AromaError) : ShoppingEvent
}

/**
 * The shopping lists and the one shown: the one asked for, or else the one used last, or the first.
 * Every change shows at once; a tick shows first and moves its row a moment later.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingViewModel(
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val mealPlans: MealPlanRepository? = null,
    private val recipes: RecipeRepository? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    /** The list to show from the start, as shopping mode shows the list it was opened for. */
    initialList: String? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ShoppingUiState())
    val state: StateFlow<ShoppingUiState> = mutableState.asStateFlow()

    private val outbox = Channel<ShoppingEvent>(Channel.BUFFERED)
    val events: Flow<ShoppingEvent> = outbox.receiveAsFlow()

    /** The list asked for here, which takes the place of the one the settings remember. */
    private val chosen = MutableStateFlow(initialList)

    /** Checks that are shown but not yet kept, by item id. */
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
    }

    fun select(listId: String) {
        chosen.value = listId
        viewModelScope.launch { settings.setLastShoppingList(listId) }
    }

    fun onNewItemChange(text: String) = mutableState.update { it.copy(newItem = text) }

    /** Adds what was typed; a list pasted line by line becomes an item per line. */
    fun addItem() {
        val lines =
            state.value.newItem
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        val listId = state.value.list?.id ?: return
        if (lines.isEmpty()) return
        mutableState.update { it.copy(newItem = "") }
        edit { lines.forEach { shopping.add(listId, it) } }
    }

    /**
     * Shows the new check at once but changes the list [SETTLE_MILLIS] later, so the row stays in
     * place until its check is drawn and only then moves. A second tap in the meantime takes it back.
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

    /** The checks [list] does not show yet. A check the list already shows, because the change came first, is not kept again. */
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

    /** Puts back what a deletion or a clearing took. */
    fun undoRemove(removed: RemovedItems) = edit { shopping.restore(removed) }

    /** Takes what is ticked off the list, so it can be put back. */
    fun clearChecked() {
        val listId = state.value.list?.id ?: return
        settleNow()
        edit {
            val removed = shopping.clearChecked(listId)
            if (removed.count > 0) outbox.send(ShoppingEvent.Cleared(removed))
        }
    }

    /** Ticks off everything still open, as after a delivery or a shop done without the phone. */
    fun checkAll() = checkEvery(checked = true)

    /** Puts everything ticked off back on the list, for a list bought again and again. */
    fun putAllBack() = checkEvery(checked = false)

    private fun checkEvery(checked: Boolean) {
        val shown = state.value
        val list = shown.list ?: return
        // As the rows show them: a row ticked a moment ago counts as ticked.
        val ids = list.items.filter { shown.isChecked(it) != checked }.map { it.id }
        settleNow()
        if (ids.isEmpty()) return
        edit {
            val changed = shopping.setChecked(list.id, ids, checked)
            if (changed.isNotEmpty()) outbox.send(ShoppingEvent.CheckedAll(list.id, changed, checked))
        }
    }

    fun undoChecks(event: ShoppingEvent.CheckedAll) = edit { shopping.setChecked(event.listId, event.ids, !event.checked) }

    /** Checks that are still on their way are kept at once, so what follows starts from them. */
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

    /** The open items of one aisle, [orderedIds], in the order they were dragged into. */
    fun reorder(orderedIds: List<String>) {
        val listId = state.value.list?.id ?: return
        edit { shopping.reorder(listId, orderedIds) }
    }

    /** The list's aisles in the order of the shop, [aisleIds]. */
    fun orderAisles(aisleIds: List<String>) {
        val listId = state.value.list?.id ?: return
        edit { shopping.orderAisles(listId, aisleIds) }
    }

    fun createAisle(name: String) = edit { shopping.createAisle(name) }

    fun renameAisle(aisle: Aisle, name: String) = edit { shopping.renameAisle(aisle.id, name) }

    fun deleteAisle(aisle: Aisle) = edit { shopping.deleteAisle(aisle.id) }

    /** New [text] for [item], where it changed, and the aisle it belongs in, [aisle], or none. */
    fun editItem(item: ShoppingItem, text: String?, aisle: Aisle?) = edit { shopping.editItem(item.listId, item.id, text, aisle) }

    /** Puts the ingredients of every recipe planned for the coming week on the list shown. */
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
