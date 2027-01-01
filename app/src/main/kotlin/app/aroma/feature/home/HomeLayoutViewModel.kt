package app.aroma.feature.home

import app.aroma.core.model.FilingChoice
import app.aroma.core.model.RecipeSummary
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeOrder
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.adding
import app.aroma.data.settings.addingList
import app.aroma.data.settings.changing
import app.aroma.data.settings.inOrder
import app.aroma.data.settings.pinning
import app.aroma.data.settings.removing
import app.aroma.data.settings.restoring
import app.aroma.data.settings.sameAs
import app.aroma.data.settings.togglingRecipe
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

sealed interface HomeLayoutEvent {
    data object Pinned : HomeLayoutEvent

    data class Removed(val block: HomeBlock, val index: Int) : HomeLayoutEvent

    data class Reset(val before: List<HomeBlock>) : HomeLayoutEvent
}

data class PinnedList(val block: HomeBlock, val count: Int)

@OptIn(ExperimentalCoroutinesApi::class)
internal fun RecipeRepository.pinnedLists(home: Flow<List<HomeBlock>>): Flow<List<PinnedList>> =
    home
        .map { blocks -> blocks.filter { it.kind == HomeKind.Pinned } }
        .distinctUntilChanged()
        .flatMapLatest { lists ->
            existing(lists.flatMapTo(mutableSetOf()) { it.arranged }).map { existing ->
                lists.map { list -> PinnedList(list, list.arranged.count { it in existing }) }
            }
        }

class HomeLayoutViewModel(
    private val settings: SettingsRepository,
    private val recipes: RecipeRepository,
    private val cookbooks: CookbookRepository,
) : AromaViewModel<HomeLayoutEvent>() {
    private val blocks = settings.settings.map { it.home }.distinctUntilChanged()

    val home: StateFlow<List<HomeBlock>?> = blocks.whileShown(null)
    val lists: StateFlow<List<PinnedList>?> = recipes.pinnedLists(blocks).whileShown(null)

    fun order(ids: List<String>) = changeHome { it.inOrder(ids) }

    fun add(kind: HomeKind, source: String?) = changeHome { it.adding(kind, source) }

    fun addList(name: String) = changeHome { it.addingList(name) }

    fun addCookbook(name: String) =
        change {
            val id = cookbooks.create(name, "", FilingChoice())
            settings.changeHome { it.adding(HomeKind.Cookbook, id) }
        }

    fun togglePin(kind: HomeKind, source: String?) =
        change {
            val pinned = blocks.first().firstOrNull { it.sameAs(kind, source) }
            if (pinned == null) {
                settings.changeHome { it.pinning(kind, source) }
                send(HomeLayoutEvent.Pinned)
            } else {
                removeBlock(pinned.id)
            }
        }

    fun toggleRecipe(list: String, recipe: String) = changeHome { it.togglingRecipe(list, recipe) }

    fun addListHolding(name: String, recipe: String) = changeHome { it.addingList(name, listOf(recipe), first = true) }

    fun change(id: String, change: (HomeBlock) -> HomeBlock) = changeHome { it.changing(id, change) }

    fun arrange(id: String, recipeIds: List<String>) = change(id) { it.copy(order = HomeOrder.Own, arranged = recipeIds) }

    fun remove(id: String) = change { removeBlock(id) }

    private suspend fun removeBlock(id: String) {
        val home = blocks.first()
        val index = home.indexOfFirst { it.id == id }
        if (index < 0) return
        settings.changeHome { it.removing(id) }
        send(HomeLayoutEvent.Removed(home[index], index))
    }

    fun restore(removed: HomeLayoutEvent.Removed) = changeHome { it.restoring(removed.block, removed.index) }

    fun reset() =
        change {
            val before = blocks.first()
            if (before == HomeLayout.DEFAULT) return@change
            settings.changeHome { HomeLayout.DEFAULT }
            send(HomeLayoutEvent.Reset(before))
        }

    fun undoReset(before: List<HomeBlock>) = changeHome { before }

    fun members(block: HomeBlock): Flow<List<RecipeSummary>> =
        block.copy(order = HomeOrder.Own).recipeQuery(LocalDate.now())?.let(recipes::recipes) ?: flowOf(emptyList())

    private fun changeHome(change: (List<HomeBlock>) -> List<HomeBlock>) = change { settings.changeHome(change) }
}
