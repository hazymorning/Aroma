package app.aroma.feature.shopping

import app.aroma.core.model.Aisle
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.pick
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.RemovedItems
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.time.LocalDate

sealed interface ShoppingEvent {
    data class ItemDeleted(val removed: RemovedItems) : ShoppingEvent

    data class CheckedCleared(val removed: RemovedItems) : ShoppingEvent

    data class AllChecked(val listId: String, val itemIds: List<String>, val checked: Boolean) : ShoppingEvent

    data class PlanAdded(val recipes: Int, val listName: String) : ShoppingEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingViewModel(
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val mealPlans: MealPlanRepository,
    private val recipes: RecipeRepository,
    initialList: String? = null,
) : AromaViewModel<ShoppingEvent>() {
    private val chosen = MutableStateFlow(initialList)
    private val mutableState = MutableStateFlow(ShoppingUiState())
    private var adding: Job? = null

    val state: StateFlow<ShoppingUiState> =
        mutableState.fedBy(
            combine(shopping.lists(), chosen, settings.settings.map { it.lastShoppingList }) { lists, chosen, lastUsed ->
                lists to lists.pick(chosen, lastUsed)?.id
            }.distinctUntilChanged()
                .flatMapLatest { (lists, id) -> (id?.let(shopping::list) ?: flowOf(null)).map { list -> lists to list } }
                .onEach { (lists, list) -> mutableState.update { it.copy(lists = lists, list = list, isLoading = false) } },
            shopping.openCounts().onEach { counts -> mutableState.update { it.copy(openCounts = counts) } },
            days()
                .flatMapLatest { today -> mealPlans.range(today, PLAN_DAYS) }
                .onEach { plan -> mutableState.update { it.copy(plannedRecipes = plan.recipeIds().size) } },
        )

    fun select(listId: String) {
        chosen.value = listId
        change { settings.change { it.copy(lastShoppingList = listId) } }
    }

    /** Pasted text adds one item per line. */
    fun addItem(text: String) = change { shopping.add(listToFill().id, text.lines().map { it.trim() }.filter { it.isNotEmpty() }) }

    /** The item keeps its place for a moment, so its check is seen before it moves away. */
    fun toggle(item: ShoppingItem) =
        change {
            mutableState.update { it.copy(movingSoon = mapOf(item.id to item.checked) + it.movingSoon) }
            try {
                shopping.toggle(item.listId, item.id)
                delay(CHECK_SEEN_MILLIS)
            } finally {
                mutableState.update { it.copy(movingSoon = it.movingSoon - item.id) }
            }
        }

    fun delete(item: ShoppingItem) =
        change { shopping.delete(item.listId, item.id)?.let { removed -> send(ShoppingEvent.ItemDeleted(removed)) } }

    fun undoRemove(removed: RemovedItems) = change { shopping.restore(removed) }

    fun clearChecked() =
        changeList { list ->
            val removed = shopping.clearChecked(list.id)
            if (removed.count > 0) send(ShoppingEvent.CheckedCleared(removed))
        }

    /** For a delivery, or a shop done without the phone. */
    fun checkAll() = setAllChecked(true)

    /** For a list bought again and again. */
    fun putAllBack() = setAllChecked(false)

    private fun setAllChecked(checked: Boolean) =
        changeList { list ->
            val changed = shopping.setChecked(list.id, list.items.map { it.id }, checked)
            if (changed.isNotEmpty()) send(ShoppingEvent.AllChecked(list.id, changed, checked))
        }

    fun undoChecks(event: ShoppingEvent.AllChecked) = change { shopping.setChecked(event.listId, event.itemIds, !event.checked) }

    fun reorder(itemIds: List<String>) = changeList { shopping.reorder(it.id, itemIds) }

    fun orderAisles(aisleIds: List<String>) = changeList { shopping.orderAisles(it.id, aisleIds) }

    fun createAisle(name: String) = change { shopping.createAisle(name) }

    fun renameAisle(id: String, name: String) = change { shopping.renameAisle(id, name) }

    fun deleteAisle(id: String) = change { shopping.deleteAisle(id) }

    fun editItem(item: ShoppingItem, text: String?, aisle: Aisle?) = change { shopping.editItem(item.listId, item.id, text, aisle) }

    /** Fills an empty list. A second tap would double the amounts. */
    fun addFromPlan() {
        val shown = mutableState.value.list
        if (adding?.isActive == true || shown?.items?.isNotEmpty() == true) return
        adding =
            change {
                val planned = mealPlans.read(LocalDate.now(), PLAN_DAYS).recipeIds().mapNotNull { recipes.get(it) }
                if (planned.isEmpty()) return@change
                val list = listToFill()
                shopping.addRecipes(list.id, planned)
                send(ShoppingEvent.PlanAdded(planned.size, list.name))
            }
    }

    fun createList(name: String) = change { select(shopping.createList(name)) }

    fun renameList(name: String) = changeList { shopping.renameList(it.id, name) }

    fun deleteList() = changeList { shopping.deleteList(it.id) }

    private fun changeList(block: suspend (ShoppingList) -> Unit) {
        val list = mutableState.value.list ?: return
        change { block(list) }
    }

    /** The list shown. What is added before there is one starts the first. */
    private suspend fun listToFill(): ShoppingListInfo {
        val shown = mutableState.value.list?.id
        return shopping.listToFill(shown).also { if (it.id != shown) select(it.id) }
    }

    private fun List<MealPlanEntry>.recipeIds(): List<String> = mapNotNull { it.recipe?.id }.distinct()

    private companion object {
        const val CHECK_SEEN_MILLIS = 450L
        const val PLAN_DAYS = 7L
    }
}
