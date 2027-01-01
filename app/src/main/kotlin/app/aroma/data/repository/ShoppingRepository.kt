package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.LeadingQuantityParser
import app.aroma.core.format.Quantities
import app.aroma.core.format.canBeBought
import app.aroma.core.format.onOneLine
import app.aroma.core.format.withoutPictographs
import app.aroma.core.model.Aisle
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.pick
import app.aroma.data.AromaError
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.ShoppingListRows
import app.aroma.data.local.changes
import app.aroma.data.local.nameKey
import app.aroma.data.local.observe
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

class RemovedItems internal constructor(
    internal val listId: String,
    internal val items: List<ShoppingItemEntity>,
    internal val recipes: List<ItemRecipeEntity>,
) {
    val count: Int get() = items.size
}

/** Every list has every aisle, in an order of its own. The aisle chosen for an item is remembered for the next time. */
class ShoppingRepository(
    private val database: AromaDatabase,
    private val defaultListName: () -> String,
    private val defaultAisles: () -> List<String>,
    private val clock: Clock,
) {
    private val dao = database.shopping()

    fun changes(): Flow<Unit> = database.changes(*LIST)

    fun lists(): Flow<List<ShoppingListInfo>> = database.observe("shopping_list") { infos() }

    private suspend fun infos() = dao.lists().map { ShoppingListInfo(it.id, it.name) }

    fun list(listId: String): Flow<ShoppingList?> = database.observe(*LIST) { dao.rows(listId)?.toList() }

    fun openCounts(): Flow<Map<String, Int>> = database.observe("shopping_item") { dao.openCounts().associate { it.listId to it.open } }

    /** True while something for the recipe is still open on any list. */
    fun isToBuy(recipeId: String): Flow<Boolean> = database.observe("shopping_item", "shopping_item_recipe") { dao.isToBuy(recipeId) }

    /**
     * The recipes whose ingredients are on a list for the week from [weekStart] on, each with the id of that list. What was
     * bought within the last seven days counts, too, unless the dish was planned for a day before that week. What has been open
     * for more than two weeks is left over from another time.
     */
    fun recipesOnLists(weekStart: LocalDate): Flow<Map<String, String>> =
        database.observe("shopping_item", "shopping_item_recipe", "meal_plan") {
            val now = clock.millis()
            dao.recipesOnLists(since = now - WEEK, openSince = now - 2 * WEEK, weekStart).associate { it.recipeId to it.listId }
        }

    suspend fun listToFill(preferred: String?): ShoppingListInfo =
        database.withTransaction {
            infos().pick(preferred) ?: defaultListName().let { ShoppingListInfo(createList(it), it) }
        }

    /** The first list brings the usual aisles with it. */
    suspend fun createList(name: String): String =
        database.withTransaction {
            val now = clock.millis()
            if (dao.aisles().isEmpty()) {
                dao.upsertAisles(
                    defaultAisles().mapIndexed { place, aisle ->
                        AisleEntity(UUID.randomUUID().toString(), aisle, nameKey(aisle), place, now)
                    },
                )
            }
            val id = UUID.randomUUID().toString()
            dao.insertList(ShoppingListEntity(id, name, now, now))
            dao.orderAisles(id)
            id
        }

    suspend fun renameList(listId: String, name: String) {
        if (dao.renameList(listId, name, clock.millis()) == 0) throw AromaError.NotFound()
    }

    suspend fun deleteList(listId: String) = dao.deleteList(listId)

    /** New items follow the open ones, each in the aisle remembered for it. */
    suspend fun add(listId: String, lines: List<String>) {
        database.withTransaction {
            requireList(listId)
            val now = clock.millis()
            val first = dao.nextPosition(listId)
            dao.upsertItems(
                lines.mapIndexed { index, text ->
                    ShoppingItemEntity(
                        id = UUID.randomUUID().toString(),
                        listId = listId,
                        position = first + index,
                        note = text,
                        aisleId = rememberedAisle(text),
                        createdAt = now,
                        updatedAt = now,
                    )
                },
            )
        }
    }

    suspend fun toggle(listId: String, itemId: String) {
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: throw AromaError.NotFound()
            dao.upsertItems(listOf(item.copy(checked = !item.checked, updatedAt = clock.millis())))
        }
    }

    suspend fun setChecked(listId: String, itemIds: Collection<String>, checked: Boolean): List<String> =
        database.withTransaction {
            val wanted = itemIds.toSet()
            val now = clock.millis()
            val changed = dao.items(listId).filter { it.id in wanted && it.checked != checked }
            dao.upsertItems(changed.map { it.copy(checked = checked, updatedAt = now) })
            changed.map { it.id }
        }

    /**
     * Puts items of one aisle in a new order. They trade places among themselves, so all others keep theirs. Items from
     * Mealie can share a place; they then line up from the first.
     */
    suspend fun reorder(listId: String, orderedIds: List<String>) {
        database.withTransaction {
            val byId = dao.items(listId).associateBy { it.id }
            val items = orderedIds.mapNotNull(byId::get)
            val taken = items.map { it.position }.sorted()
            val places = if (taken.distinct() == taken) taken else taken.indices.map { taken.first() + it }
            val now = clock.millis()
            val moved = items.zip(places).filter { (item, place) -> item.position != place }
            dao.upsertItems(moved.map { (item, place) -> item.copy(position = place, updatedAt = now) })
        }
    }

    /** New lists start in this order too. */
    suspend fun orderAisles(listId: String, aisleIds: List<String>) {
        database.withTransaction {
            if (dao.list(listId) == null) return@withTransaction
            dao.orderAisles(listId, aisleIds)
            dao.upsertAisles(dao.aislesOf(listId).mapIndexed { place, aisle -> aisle.copy(position = place) })
            dao.touchList(listId, clock.millis())
        }
    }

    suspend fun editItem(listId: String, itemId: String, text: String?, aisle: Aisle?) {
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: throw AromaError.NotFound()
            val aisleId = aisle?.id?.takeIf { dao.aisle(it) != null }
            val edited = (if (text != null) item.renamed(text) else item).copy(aisleId = aisleId)
            val keys = aisleKeys(edited.itemText())
            if (aisleId != item.aisleId && keys.first().isNotEmpty()) {
                if (aisleId != null) dao.remember(AisleMemoryEntity(keys.first(), aisleId)) else keys.forEach { dao.forget(it) }
            }
            if (edited != item) dao.upsertItems(listOf(edited.copy(updatedAt = clock.millis())))
        }
    }

    suspend fun delete(listId: String, itemId: String): RemovedItems? =
        database.withTransaction {
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: return@withTransaction null
            val recipes = dao.recipesOf(itemId)
            dao.deleteItems(listOf(itemId))
            RemovedItems(listId, listOf(item), recipes)
        }

    suspend fun clearChecked(listId: String): RemovedItems =
        database.withTransaction {
            val checked = dao.items(listId).filter { it.checked }
            val ids = checked.map { it.id }.toSet()
            val recipes = dao.itemRecipes(listId).filter { it.itemId in ids }
            dao.deleteChecked(listId)
            RemovedItems(listId, checked, recipes)
        }

    /** A list deleted since stays deleted. An item whose aisle was deleted since comes back without one. */
    suspend fun restore(removed: RemovedItems) {
        database.withTransaction {
            if (dao.list(removed.listId) == null) return@withTransaction
            val aisles = dao.aisles().map { it.id }.toSet()
            val now = clock.millis()
            dao.upsertItems(removed.items.map { it.copy(aisleId = it.aisleId?.takeIf { aisle -> aisle in aisles }, updatedAt = now) })
            dao.upsertItemRecipes(removed.recipes)
        }
    }

    /** Without [chosen], all ingredients. What is on the list and still open is not added again but gets the sum of both amounts. */
    suspend fun addRecipe(listId: String, recipe: Recipe, scale: Double, chosen: Set<Int>? = null) {
        database.withTransaction {
            requireList(listId)
            val now = clock.millis()
            val aisles = dao.aisles().associate { it.key to it.id }
            val open = mutableMapOf<ItemKey, ShoppingItemEntity>()
            dao.items(listId).filterNot { it.checked }.forEach { item -> item.key()?.let { open.putIfAbsent(it, item) } }
            val changed = mutableMapOf<String, ShoppingItemEntity>()
            var position = dao.nextPosition(listId)
            recipe.ingredients.forEachIndexed { index, ingredient ->
                if (!ingredient.canBeBought || (chosen != null && index !in chosen)) return@forEachIndexed
                val wanted = itemOf(ingredient, scale, listId, now)
                val key = wanted.key()
                val aisleId = ingredient.food?.aisle?.let { aisles[nameKey(it)] } ?: rememberedAisle(wanted.itemText())
                val item = open[key]?.plus(wanted) ?: wanted.copy(position = position++, aisleId = aisleId)
                if (key != null) open[key] = item
                changed[item.id] = item
            }
            dao.upsertItems(changed.values.toList())
            dao.upsertItemRecipes(changed.keys.map { ItemRecipeEntity(it, recipe.id, recipe.name) })
        }
    }

    suspend fun addRecipes(listId: String, recipes: List<Recipe>) {
        database.withTransaction { recipes.forEach { addRecipe(listId, it, scale = 1.0) } }
    }

    /** A name that is taken leads to the aisle that has it. */
    suspend fun createAisle(name: String): Aisle =
        database.withTransaction {
            val aisle = dao.aisleByKey(nameKey(name)) ?: dao.addAisle(name, clock.millis())
            Aisle(aisle.id, aisle.name)
        }

    /** Renaming onto a taken name merges this aisle into the other. */
    suspend fun renameAisle(id: String, name: String) {
        database.withTransaction {
            val aisle = dao.aisle(id) ?: throw AromaError.NotFound()
            val other = dao.aisleByKey(nameKey(name))?.takeIf { it.id != id }
            if (other == null) {
                dao.upsertAisles(listOf(aisle.copy(name = name, key = nameKey(name), updatedAt = clock.millis())))
            } else {
                dao.moveAisle(from = id, into = other.id, at = clock.millis())
                dao.deleteAisle(id)
            }
        }
    }

    /** Its items stay, without an aisle. */
    suspend fun deleteAisle(id: String) = dao.deleteAisle(id)

    private suspend fun rememberedAisle(text: String): String? = aisleKeys(text).firstNotNullOfOrNull { dao.rememberedAisle(it) }

    private suspend fun requireList(listId: String) {
        dao.list(listId) ?: throw AromaError.NotFound()
    }

    private fun ShoppingListRows.toList(): ShoppingList {
        val byId = aisles.associate { it.id to Aisle(it.id, it.name) }
        val dishes = recipes.groupBy { it.itemId }
        val photoOf = photos.associate { it.recipeId to Photo(it.photoId) }
        return ShoppingList(
            id = list.id,
            name = list.name,
            items =
                items.map { item ->
                    val its = dishes[item.id].orEmpty()
                    ShoppingItem(
                        id = item.id,
                        listId = item.listId,
                        quantity = item.quantity,
                        unit = item.unit,
                        food = item.food,
                        note = item.note,
                        checked = item.checked,
                        aisle = item.aisleId?.let(byId::get),
                        recipeNames = its.map { it.name }.filter { it.isNotBlank() }.distinct(),
                        photo = its.firstNotNullOfOrNull { photoOf[it.recipeId] },
                    )
                },
            aisles = byId.values.toList(),
        )
    }

    private companion object {
        val LIST = arrayOf("shopping_list", "shopping_item", "shopping_item_recipe", "shopping_list_aisle", "aisle", "recipe")
        val WEEK = Duration.ofDays(7).toMillis()
    }
}

private fun itemOf(ingredient: Ingredient, scale: Double, listId: String, now: Long): ShoppingItemEntity {
    val item =
        ShoppingItemEntity(
            UUID.randomUUID().toString(),
            listId,
            position = 0,
            note = ingredient.note.trim(),
            createdAt = now,
            updatedAt = now,
        )
    return if (ingredient.isParsed) {
        item.copy(quantity = ingredient.quantity * scale, unit = ingredient.unit, food = ingredient.food)
    } else {
        item.copy(note = IngredientFormatter.format(ingredient, scale, Locale.ROOT).toPlainText().trim())
    }
}

private data class ItemKey(
    val food: String?,
    val unit: String,
    val hasAmount: Boolean,
    val words: String,
)

/** A line with a range such as "2–3 apples" stands for itself. */
private fun ShoppingItemEntity.key(): ItemKey? {
    if (food != null || unit != null) {
        return ItemKey(nameKey(food?.name.orEmpty()), nameKey(unit?.name.orEmpty()), quantity > 0, nameKey(note))
    }
    val amount = amountOf(note)
    return if (amount?.upTo != null) null else ItemKey(null, "", amount != null, nameKey(amount?.let { wordsAt(1 / it.value) } ?: note))
}

private operator fun ShoppingItemEntity.plus(other: ShoppingItemEntity): ShoppingItemEntity {
    val sum =
        amountOf(note)?.takeIf { food == null && unit == null }?.let { mine ->
            val amount = mine.value + (amountOf(other.note)?.value ?: 0.0)
            Quantities.display(amount, preferFraction = true, Locale.ROOT, asWritten = true)?.let { "$it ${wordsAt(amount / mine.value)}" }
        }
    val both = if (sum == null) copy(quantity = quantity + other.quantity) else copy(note = sum)
    return both.copy(updatedAt = other.updatedAt)
}

/** So many times the amount, or null for a line without one or with a range. */
internal fun ShoppingItemEntity.times(count: Int): ShoppingItemEntity? =
    takeIf { it.key()?.hasAmount == true }?.let { (1 until count).fold(it) { sum, _ -> sum + it } }

private fun amountOf(text: String) = LeadingQuantityParser.parse(text)?.takeIf { it.value > 0 }

/** What follows the amount of a line, for [scale] times as much: twice "1 cup (240 ml) milk" has 480 ml in its brackets. */
private fun ShoppingItemEntity.wordsAt(scale: Double): String =
    IngredientFormatter.freeText(note, 0.0, scale, Locale.ROOT).let { listOfNotNull(it.unit, it.text).joinToString(" ") }

private fun ShoppingItemEntity.itemText(): String = food?.name?.takeIf { it.isNotBlank() } ?: note

private fun ShoppingItemEntity.renamed(text: String) = copy(note = text, quantity = 0.0, unit = null, food = null)

/**
 * What the aisle of an item is remembered by, without the amount, so that "2 Avocados" and "avocados" share one. The second is
 * from Aroma 1.6, which knew fewer units: it kept "1 Kugel Mozzarella" as "kugel mozzarella".
 */
private fun aisleKeys(text: String): List<String> {
    val line = text.withoutPictographs().trim()
    val food = IngredientFormatter.freeText(text, 0.0, 1.0, Locale.ROOT).text
    return listOf(food, LeadingQuantityParser.parse(line)?.rest ?: line).map { it.lowercase(Locale.ROOT).onOneLine() }.distinct()
}
