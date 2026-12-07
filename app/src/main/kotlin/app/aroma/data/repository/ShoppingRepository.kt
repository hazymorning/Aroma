package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.LeadingQuantityParser
import app.aroma.core.format.Quantities
import app.aroma.core.model.Aisle
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.AromaError
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.ListAisleEntity
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.ShoppingListRows
import app.aroma.data.local.nameKey
import app.aroma.data.local.observe
import app.aroma.data.local.toColumns
import app.aroma.data.local.toFood
import app.aroma.data.local.toUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/** Snapshot of removed items, for undo. */
class RemovedItems internal constructor(
    internal val listId: String,
    internal val items: List<ShoppingItemEntity>,
    internal val recipes: List<ItemRecipeEntity>,
) {
    val count: Int get() = items.size
}

/**
 * Every list has every aisle in its own order; the first list seeds them from [defaultAisles]. The aisle
 * chosen for an item is remembered by [aisleKey]; [defaultListName] names a list created on demand.
 */
class ShoppingRepository(
    private val database: AromaDatabase,
    private val defaultListName: () -> String,
    private val defaultAisles: () -> List<String>,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.shopping()

    /** Emits on each later change to lists, items or aisles, not on collection. */
    fun changes(): Flow<Unit> = database.invalidationTracker.createFlow(*LIST, emitInitialState = false).map { }

    /** Oldest first. */
    fun lists(): Flow<List<ShoppingListInfo>> = database.observe("shopping_list") { dao.lists().map { ShoppingListInfo(it.id, it.name) } }

    fun list(listId: String): Flow<ShoppingList?> = database.observe(*LIST) { dao.rows(listId)?.toList() }

    /** Number of unchecked items. */
    fun openCount(listId: String): Flow<Int> = database.observe("shopping_item") { dao.openCount(listId) }

    /** Unchecked items by list id; a list with none is missing. */
    fun openCounts(): Flow<Map<String, Int>> = database.observe("shopping_item") { dao.openCounts().associate { it.listId to it.open } }

    /** In the order new lists start from. */
    fun aisles(): Flow<List<Aisle>> = database.observe("aisle") { dao.aisles().map { Aisle(it.id, it.name) } }

    /** [preferred] if it exists, else the first list, else a newly created list. */
    suspend fun listToFill(preferred: String?): ShoppingListInfo =
        database.withTransaction {
            val lists = dao.lists()
            val list = lists.firstOrNull { it.id == preferred } ?: lists.firstOrNull()
            list?.let { ShoppingListInfo(it.id, it.name) } ?: ShoppingListInfo(createListNow(defaultListName()), defaultListName())
        }

    /** Returns the new list's id; the first list also creates the default aisles. */
    suspend fun createList(name: String): String = database.withTransaction { createListNow(name.trim()) }

    private suspend fun createListNow(name: String): String {
        val now = clock.millis()
        if (dao.aisles().isEmpty()) {
            val aisles =
                defaultAisles().mapIndexed {
                    index,
                    name,
                    ->
                    AisleEntity(UUID.randomUUID().toString(), name, nameKey(name), index, now)
                }
            dao.insertAisles(aisles)
        }
        val id = UUID.randomUUID().toString()
        dao.insertList(ShoppingListEntity(id, name, now, now))
        dao.insertListAisles(dao.aisles().mapIndexed { index, aisle -> ListAisleEntity(id, aisle.id, index) })
        return id
    }

    suspend fun renameList(listId: String, name: String) {
        if (dao.renameList(listId, name.trim(), clock.millis()) == 0) throw AromaError.NotFound()
    }

    suspend fun deleteList(listId: String) = dao.deleteList(listId)

    /** Appends [text] after the open items, in the aisle remembered for it. */
    suspend fun add(listId: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        database.withTransaction {
            requireList(listId)
            val now = clock.millis()
            val aisle = dao.rememberedAisle(aisleKey(trimmed))
            dao.insertItems(listOf(newItem(listId, nextPosition(listId), note = trimmed, aisleId = aisle, now = now)))
        }
    }

    suspend fun toggle(listId: String, itemId: String) {
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: throw AromaError.NotFound()
            dao.updateItems(listOf(item.copy(checked = !item.checked, updatedAt = clock.millis())))
        }
    }

    /** Returns the ids of the items whose state changed. */
    suspend fun setChecked(listId: String, itemIds: Collection<String>, checked: Boolean): List<String> =
        database.withTransaction {
            val ids = itemIds.toSet()
            val now = clock.millis()
            val changed =
                dao
                    .items(
                        listId,
                    ).filter { it.id in ids && it.checked != checked }
                    .map { it.copy(checked = checked, updatedAt = now) }
            dao.updateItems(changed)
            changed.map { it.id }
        }

    /**
     * Reorders one aisle's open items by reassigning the positions they already hold, so other items keep theirs.
     * Duplicate positions become a run starting at the lowest.
     */
    suspend fun reorder(listId: String, orderedIds: List<String>) {
        database.withTransaction {
            val items = dao.items(listId)
            val byId = items.associateBy { it.id }
            val places = orderedIds.mapNotNull { byId[it]?.position }.sorted()
            val first = places.firstOrNull() ?: 0
            val distinct = places.distinct().size == places.size
            val now = clock.millis()
            val moved =
                orderedIds.filter { it in byId }.mapIndexedNotNull { index, id ->
                    val place = if (distinct) places[index] else first + index
                    byId.getValue(id).takeIf { it.position != place }?.copy(position = place, updatedAt = now)
                }
            dao.updateItems(moved)
        }
    }

    /** Aisles missing from [aisleIds] follow in their old order; new lists also start in this order. */
    suspend fun orderAisles(listId: String, aisleIds: List<String>) {
        database.withTransaction {
            val rank = aisleIds.withIndex().associate { (index, id) -> id to index }
            val rows =
                dao
                    .listAisleRows(listId)
                    .sortedWith(compareBy({ rank[it.aisleId] ?: Int.MAX_VALUE }, { it.position }))
                    .mapIndexed { index, row -> row.copy(position = index) }
            dao.upsertListAisles(rows)
            val now = clock.millis()
            val places = rows.associate { it.aisleId to it.position }
            dao.updateAisles(dao.aisles().map { it.copy(position = places[it.id] ?: it.position, updatedAt = now) })
            dao.touchList(listId, now)
        }
    }

    /** Non-null [text] replaces the whole item as in [rename]; a changed [aisle] is remembered. */
    suspend fun editItem(listId: String, itemId: String, text: String?, aisle: Aisle?) {
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: throw AromaError.NotFound()
            var edited = if (text != null) item.renamed(text) else item
            if (item.aisleId != aisle?.id) {
                edited = edited.copy(aisleId = aisle?.id?.takeIf { dao.aisle(it) != null })
                val key = aisleKey(edited.itemText())
                if (key.isNotEmpty()) {
                    val filed = edited.aisleId
                    if (filed != null) dao.remember(AisleMemoryEntity(key, filed)) else dao.forget(key)
                }
            }
            if (edited != item) dao.updateItems(listOf(edited.copy(updatedAt = clock.millis())))
        }
    }

    /** Also clears amount and food, since the typed text is now the whole item. */
    suspend fun rename(listId: String, itemId: String, text: String) {
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: throw AromaError.NotFound()
            dao.updateItems(listOf(item.renamed(text).copy(updatedAt = clock.millis())))
        }
    }

    /** Returns what was removed, for [restore]; null if the item was already gone. */
    suspend fun delete(listId: String, itemId: String): RemovedItems? =
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: return@withTransaction null
            val recipes = dao.recipesOf(itemId)
            dao.deleteItems(listOf(itemId))
            RemovedItems(listId, listOf(item), recipes)
        }

    /** Removes checked items and returns them for [restore]. */
    suspend fun clearChecked(listId: String): RemovedItems =
        database.withTransaction {
            val checked = dao.items(listId).filter { it.checked }
            val recipes = checked.flatMap { dao.recipesOf(it.id) }
            dao.deleteItems(checked.map { it.id })
            RemovedItems(listId, checked, recipes)
        }

    /** Does nothing if the list is gone; aisles deleted meanwhile are dropped from the items. */
    suspend fun restore(removed: RemovedItems) {
        database.withTransaction {
            if (dao.list(removed.listId) == null) return@withTransaction
            val aisles = dao.aisles().mapTo(mutableSetOf()) { it.id }
            val now = clock.millis()
            dao.upsertItems(removed.items.map { it.copy(aisleId = it.aisleId?.takeIf { aisle -> aisle in aisles }, updatedAt = now) })
            dao.insertItemRecipes(removed.recipes)
        }
    }

    /**
     * Adds the ingredients at the [chosen] indexes (all if null), scaled by [scale]. Matching open items absorb
     * them with amounts summed; new items go into the food's aisle or the remembered aisle.
     */
    suspend fun addRecipe(listId: String, recipe: Recipe, scale: Double, chosen: Set<Int>? = null) {
        database.withTransaction {
            requireList(listId)
            val now = clock.millis()
            val open = dao.items(listId).filterNot { it.checked }.toMutableList()
            val aisles = dao.aisles()
            var position = nextPosition(listId)
            val links = mutableListOf<ItemRecipeEntity>()
            val updated = mutableMapOf<String, ShoppingItemEntity>()
            val added = mutableListOf<ShoppingItemEntity>()
            recipe.ingredients.forEachIndexed { index, ingredient ->
                if (chosen != null && index !in chosen) return@forEachIndexed
                val wanted = itemOf(ingredient, scale) ?: return@forEachIndexed
                val same = (open + added).firstOrNull { it.mergesWith(wanted) }
                val item =
                    if (same != null) {
                        same.joined(wanted, now).also { joined ->
                            if (same in added) added[added.indexOf(same)] = joined else updated[joined.id] = joined
                            open.replaceAll { if (it.id == joined.id) joined else it }
                        }
                    } else {
                        val aisle =
                            ingredient.food?.aisle?.let { name -> aisles.firstOrNull { it.key == nameKey(name) }?.id }
                                ?: dao.rememberedAisle(aisleKey(wanted.itemText()))
                        val new =
                            wanted.copy(
                                id = UUID.randomUUID().toString(),
                                listId = listId,
                                position = position++,
                                aisleId = aisle,
                                createdAt = now,
                                updatedAt = now,
                            )
                        added += new
                        new
                    }
                links += ItemRecipeEntity(item.id, recipe.id, recipe.name)
            }
            dao.updateItems(updated.values.toList())
            dao.insertItems(added)
            dao.insertItemRecipes(links.distinctBy { it.itemId to it.recipeId })
        }
    }

    /** Appends the aisle to every list, or returns the existing aisle of that name. */
    suspend fun createAisle(name: String): Aisle =
        database.withTransaction {
            val trimmed = name.trim()
            dao.aisleByKey(nameKey(trimmed))?.let { return@withTransaction Aisle(it.id, it.name) }
            val now = clock.millis()
            val aisle =
                AisleEntity(
                    UUID.randomUUID().toString(),
                    trimmed,
                    nameKey(trimmed),
                    (dao.aisles().maxOfOrNull { it.position } ?: -1) + 1,
                    now,
                )
            dao.insertAisles(listOf(aisle))
            val ends = dao.allListAisleRows().groupBy { it.listId }.mapValues { (_, rows) -> rows.maxOf { it.position } + 1 }
            dao.insertListAisles(dao.lists().map { ListAisleEntity(it.id, aisle.id, ends[it.id] ?: 0) })
            Aisle(aisle.id, aisle.name)
        }

    /** Renaming onto a taken name merges this aisle into the other. */
    suspend fun renameAisle(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        database.withTransaction {
            val aisle = dao.aisle(id) ?: throw AromaError.NotFound()
            val other = dao.aisleByKey(nameKey(trimmed))?.takeIf { it.id != id }
            if (other == null) {
                dao.updateAisles(listOf(aisle.copy(name = trimmed, key = nameKey(trimmed), updatedAt = clock.millis())))
            } else {
                dao.moveAisle(from = id, into = other.id, at = clock.millis())
                dao.deleteAisle(id)
            }
        }
    }

    /** Its items stay, without an aisle. */
    suspend fun deleteAisle(id: String) = dao.deleteAisle(id)

    private suspend fun requireList(listId: String) {
        dao.list(listId) ?: throw AromaError.NotFound()
    }

    private suspend fun nextPosition(listId: String): Int =
        (dao.items(listId).filterNot { it.checked }.maxOfOrNull { it.position } ?: -1) + 1

    private fun ShoppingListRows.toList(): ShoppingList {
        val byId = aisles.associate { it.id to Aisle(it.id, it.name) }
        val names = recipes.groupBy({ it.itemId }, { it.name })
        return ShoppingList(
            id = list.id,
            name = list.name,
            items =
                items.map { item ->
                    ShoppingItem(
                        id = item.id,
                        listId = item.listId,
                        quantity = item.quantity,
                        unit = item.unit.toUnit(),
                        food = item.food.toFood(),
                        note = item.note,
                        checked = item.checked,
                        position = item.position,
                        aisle = item.aisleId?.let(byId::get),
                        recipeNames = names[item.id].orEmpty().filter { it.isNotBlank() }.distinct(),
                    )
                },
            aisles = byId.values.toList(),
        )
    }

    private companion object {
        val LIST = arrayOf("shopping_list", "shopping_item", "shopping_item_recipe", "shopping_list_aisle", "aisle")
    }
}

private fun newItem(
    listId: String,
    position: Int,
    note: String,
    aisleId: String?,
    now: Long,
) = ShoppingItemEntity(UUID.randomUUID().toString(), listId, position, false, 0.0, null, null, note, aisleId, now, now)

/** Null for lines that are not ingredients, such as headings ending in ':'. */
private fun itemOf(ingredient: Ingredient, scale: Double): ShoppingItemEntity? {
    if (ingredient.isParsed) {
        return ShoppingItemEntity(
            id = "",
            listId = "",
            position = 0,
            checked = false,
            quantity = ingredient.quantity * scale,
            unit = ingredient.unit.toColumns(),
            food = ingredient.food.toColumns(),
            note = ingredient.note.trim(),
            aisleId = null,
            createdAt = 0,
            updatedAt = 0,
        )
    }
    val text = IngredientFormatter.format(ingredient, scale, Locale.ROOT).toPlainText().trim()
    if (text.isEmpty() || text.endsWith(':')) return null
    return ShoppingItemEntity("", "", 0, false, 0.0, null, null, text, null, 0, 0)
}

/** Whether [other] is the same thing, so adding it sums the amounts instead of adding a line. */
private fun ShoppingItemEntity.mergesWith(other: ShoppingItemEntity): Boolean {
    val food = food?.name
    val otherFood = other.food?.name
    if (food != null || otherFood != null) {
        if (food == null || otherFood == null || nameKey(food) != nameKey(otherFood)) return false
        if (nameKey(unit?.name.orEmpty()) != nameKey(other.unit?.name.orEmpty())) return false
        return (quantity > 0) == (other.quantity > 0) && nameKey(note) == nameKey(other.note)
    }
    val mine = amountOf(note)
    val theirs = amountOf(other.note)
    return when {
        mine == null && theirs == null -> nameKey(note) == nameKey(other.note)
        mine == null || theirs == null -> false
        else -> mine.upper == null && theirs.upper == null && nameKey(mine.rest) == nameKey(theirs.rest)
    }
}

/** Sums the amounts. */
private fun ShoppingItemEntity.joined(other: ShoppingItemEntity, now: Long): ShoppingItemEntity {
    if (food != null) return copy(quantity = quantity + other.quantity, updatedAt = now)
    val mine = amountOf(note) ?: return copy(updatedAt = now)
    val theirs = amountOf(other.note) ?: return copy(updatedAt = now)
    val total = Quantities.display(mine.value + theirs.value, true, Locale.ROOT)?.toPlainText() ?: return copy(updatedAt = now)
    return copy(note = "$total ${mine.rest}", updatedAt = now)
}

private fun amountOf(text: String) = LeadingQuantityParser.parse(text)?.takeIf { abs(it.value) > 0 && it.rest.isNotBlank() }

/** The food name if set, else the note. */
private fun ShoppingItemEntity.itemText(): String = food?.name?.takeIf { it.isNotBlank() } ?: note

/** Replaces the whole item with [text], dropping amount, unit and food. */
private fun ShoppingItemEntity.renamed(text: String) = copy(note = text.trim(), quantity = 0.0, unit = null, food = null)

/** Amount-free key for aisle memory, so "2 Avocados" and "avocados" share an aisle. */
internal fun aisleKey(text: String): String =
    IngredientFormatter
        .freeText(text, 0.0, 1.0, Locale.ROOT)
        .text
        .lowercase(Locale.ROOT)
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ")
