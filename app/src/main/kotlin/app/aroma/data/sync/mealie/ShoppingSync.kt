package app.aroma.data.sync.mealie

import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.MealieItemLink
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.NOT_AGREED
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.nameKey
import app.aroma.data.local.words
import app.aroma.data.repository.times
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.UUID

/**
 * Syncs the shopping lists. What changed on the phone goes first. Then Mealie's list counts, as Mealie may have put two
 * items together. [aisles] says which aisle goes with which label, [recipeIds] has the phone's recipes by their id there.
 */
internal class ShoppingSync(private val round: SyncRound, aisles: List<MealieLink>, private val recipeIds: Map<String, String>) {
    private val api = round.api
    private val links = round.links
    private val dao = round.database.shopping()
    private val aisleIds = aisles.associate { it.mealieId to it.localId }
    private val labelIds = aisles.associate { it.localId to it.mealieId }

    suspend fun run() {
        sendQueue()
        round.pass(
            MealieKind.List,
            api.shoppingLists().items,
            rows = dao::lists,
            row = dao::list,
            id = ShoppingListEntity::id,
            adopt = ::adopt,
            merge = { link, _, _ -> sync(link) },
            create = ::create,
            removeOnPhone = { link, here ->
                if (here.updatedAt == link.localVersion && links.itemsAgreed(here.id)) dao.deleteList(here.id)
            },
            deleteInMealie = api::deleteShoppingList,
        )
    }

    /** What Aroma 1.1 had not sent yet goes in the order it was made. What Mealie does not take any more is dropped. */
    private suspend fun sendQueue() {
        for (change in links.queued()) {
            val payload = change.payload.json()
            unlessRefused {
                when (change.kind) {
                    "create" -> api.createShoppingItem(payload)
                    "update" -> api.updateShoppingItem(change.itemId, payload)
                    "delete" -> api.deleteShoppingItem(change.itemId)
                    "aisles" -> api.updateLabelSettings(change.listId, JsonArray(payload["settings"].objects()))
                }
            }
            links.dequeue(change.id)
        }
    }

    /** Joins a new one of Mealie's with the phone's own of that name, or adds it to the phone. */
    private suspend fun adopt(theirs: JsonObject) {
        val link =
            round.transaction {
                val key = nameKey(theirs.name)
                val same = dao.lists().firstOrNull { nameKey(it.name) == key && links.link(MealieKind.List, it.id) == null }
                val now = round.now()
                val here = same ?: ShoppingListEntity(UUID.randomUUID().toString(), theirs.name, now, now).also { dao.insertList(it) }
                dao.orderAisles(here.id)
                MealieLink(MealieKind.List, here.id, theirs.id, here.updatedAt, null).also { links.upsertLink(it) }
            }
        sync(link)
    }

    private suspend fun create(here: ShoppingListEntity) {
        val made = api.createShoppingList(NameDto(here.name))
        sync(MealieLink(MealieKind.List, here.id, made.id, NOT_AGREED, null).also { links.upsertLink(it) })
    }

    private suspend fun sync(link: MealieLink) {
        val here = dao.list(link.localId) ?: return
        var theirs = MealieList(orMissing { api.shoppingList(link.mealieId) } ?: return)
        val headChanged = here.updatedAt != link.localVersion
        if (headChanged) round.item { sendHead(here, theirs, link) }
        addUp(here.id, theirs)
        if (sendItems(here.id, theirs) || headChanged) theirs = MealieList(api.shoppingList(link.mealieId))
        take(here, theirs)
    }

    /**
     * Sends the name and the order of the aisles, each only if the phone changed it since both sides agreed. Labels the
     * phone has no aisle for go last.
     */
    private suspend fun sendHead(here: ShoppingListEntity, theirs: MealieList, link: MealieLink) {
        val agreed = link.base?.let { MealieList(it.json().withSentIn(theirs.json)) }
        val ours = dao.aislesOf(here.id).mapNotNull { labelIds[it.id] }
        // Mealie puts a new label last.
        val before = agreed?.order.orEmpty() union theirs.order
        val reordered = agreed == null || ours.filter(before::contains) != before.filter(ours::contains)
        val order = (ours.intersect(theirs.order) + theirs.order).toList()
        val settings = theirs.settings(order)
        val changes =
            buildJsonObject {
                if (here.name != theirs.name && here.name != agreed?.name) put("name", here.name)
                if (reordered && order != theirs.order) put("labelSettings", settings)
            }
        if (agreed != null) links.upsertLink(link.copy(base = "${agreed.json.sending(changes)}"))
        if ("name" in changes) api.updateShoppingList(theirs.id, theirs.json.withName(here.name))
        if ("labelSettings" in changes) api.updateLabelSettings(theirs.id, settings)
    }

    /**
     * Mealie puts open items that read the same together and knows their amounts only as words, so of twice "1 onion" one
     * would be lost there. The phone makes it "2 onions" before, unless someone ticked, changed or deleted the first in
     * Mealie meanwhile.
     */
    private suspend fun addUp(listId: String, theirs: MealieList): Unit =
        round.transaction {
            val itemLinks = links.itemLinks(listId).associateBy { it.localId }
            val there = theirs.items.filterNot { it.dto.checked }.associate { it.id to it.words }

            fun ShoppingItemEntity.agreed() = itemLinks[id]?.takeIf { it.localVersion == updatedAt }
            val open =
                dao.items(listId).filter { item ->
                    val agreed = item.agreed()
                    !item.checked && (agreed == null || there[agreed.mealieId] == item.words)
                }
            for (same in open.groupBy { it.words }.values) {
                if (same.size == 1 || same.all { it.agreed() != null }) continue
                val kept = same.firstOrNull { it.id in itemLinks } ?: same.first()
                val others = same - kept
                val sum = kept.times(same.size) ?: continue
                dao.upsertItems(listOf(sum.copy(updatedAt = round.now())))
                dao.upsertItemRecipes(others.flatMap { dao.recipesOf(it.id) }.map { it.copy(itemId = kept.id) })
                dao.deleteItems(others.map { it.id })
                // The sum can read like another item.
                return@transaction addUp(listId, theirs)
            }
        }

    /** Whether Mealie's list changed by it. */
    private suspend fun sendItems(listId: String, theirs: MealieList): Boolean {
        val itemLinks = links.itemLinks(listId).associateBy { it.localId }
        val items = dao.items(listId)
        var sent = false
        val byId = theirs.items.associateBy { it.id }
        val openThere = theirs.items.filterNot { it.dto.checked }
        for (deletedHere in (itemLinks - items.mapTo(mutableSetOf()) { it.id }).values) {
            // If Mealie refuses, the item comes back with Mealie's list, as does a ticked one that someone opened again there.
            val opened = MealieItem(deletedHere.base.json()).dto.checked && openThere.any { it.id == deletedHere.mealieId }
            if (!opened) round.item { orMissing { api.deleteShoppingItem(deletedHere.mealieId) } }
            links.deleteItemLink(deletedHere.localId)
            sent = true
        }

        // The words of another that is still open in Mealie go last, or Mealie puts the two together.
        fun takesOver(item: ShoppingItemEntity) = openThere.any { it.words == item.words && it.id != itemLinks[item.id]?.mealieId }
        for (item in items.sortedWith(compareBy(::takesOver, { it.updatedAt }))) {
            val link = itemLinks[item.id] ?: continue
            val there = byId[link.mealieId]
            if (there != null) {
                if (link.localVersion != item.updatedAt && update(item, link, there)) sent = true
            } else if (link.localVersion == NOT_AGREED) {
                // The run that made it was cut short. Any other is gone from Mealie or was put together with another item.
                if (create(item, theirs.id)) sent = true
            }
        }
        val new = items.filter { it.id !in itemLinks }.sortedBy { it.createdAt }
        val linked = itemLinks.values.mapTo(mutableSetOf()) { it.mealieId }
        val pairs = pairs(new, theirs.items.filter { it.id !in linked })
        for (item in new) {
            if (pairs[item]?.let { join(item, it) } ?: create(item, theirs.id)) sent = true
        }
        return sent
    }

    /** Connects an item that both sides had before. If only one of them has it ticked, the later change counts. */
    private suspend fun join(item: ShoppingItemEntity, same: MealieItem): Boolean {
        val isLater = item.checked != same.dto.checked && item.updatedAt > same.changedAt
        val link = MealieItemLink(item.id, item.listId, same.id, if (isLater) NOT_AGREED else item.updatedAt, "${same.json}")
        links.upsertItemLink(link)
        return isLater && update(item, link, same)
    }

    /** Noted at once, so that the next run also sees when the cook takes the change back. */
    private suspend fun update(item: ShoppingItemEntity, link: MealieItemLink, there: MealieItem): Boolean =
        round.item {
            val agreed = MealieItem(link.base.json().withSentIn(there.json))
            val changes = changes(item, agreed)
            links.upsertItemLink(link.copy(localVersion = NOT_AGREED, base = "${agreed.json.sending(changes)}"))
            api.updateShoppingItem(there.id, there.json.with(changes))
            links.upsertItemLink(link.copy(localVersion = item.updatedAt, base = "${agreed.json.with(changes)}"))
        }

    private fun JsonObject.with(changes: JsonObject) = JsonObject(this - "label" + changes)

    /** Notes the item before Mealie is asked to make it, so a run that is cut short in between does not make it twice. */
    private suspend fun create(item: ShoppingItemEntity, listId: String): Boolean =
        round.item {
            // Not the phone's id: Mealie may have that from before it was disconnected, even in another list.
            val new = new(item, listId, id = UUID.randomUUID().toString())
            val link = MealieItemLink(item.id, item.listId, new.id, NOT_AGREED, "$new")
            links.upsertItemLink(link)
            api.createShoppingItem(new)
            links.upsertItemLink(link.copy(localVersion = item.updatedAt))
        }

    private suspend fun new(item: ShoppingItemEntity, listId: String, id: String): JsonObject {
        val recipes = dao.recipesOf(item.id).map { it.recipeId }
        val fields =
            buildJsonObject {
                put("id", id)
                put("shoppingListId", listId)
                put("checked", item.checked)
                put("position", item.position)
                put("labelId", labelIds[item.aisleId])
                putJsonArray("recipeReferences") {
                    for (recipe in recipeIds.filterValues { it in recipes }.keys) {
                        addJsonObject {
                            put("recipeId", recipe)
                            put("recipeQuantity", 1)
                        }
                    }
                }
            }
        return JsonObject(fields + text(item))
    }

    /** What the phone changed since both sides [agreed]. */
    private fun changes(item: ShoppingItemEntity, agreed: MealieItem): JsonObject {
        val label = labelIds[item.aisleId]
        val moved = item.aisleId != aisleIds[agreed.labelId] && label != agreed.labelId
        val reworded = item.words != agreed.words
        val fields =
            buildJsonObject {
                // If someone ticked "100 g rice" in Mealie and the phone made it "300 g rice" meanwhile, it is open.
                if (item.checked != agreed.dto.checked || (reworded && !item.checked)) put("checked", item.checked)
                if (item.position != agreed.dto.position) put("position", item.position)
                if (moved) put("labelId", label)
            }
        return JsonObject(fields + if (reworded) text(item) else emptyMap())
    }

    /** Mealie takes units and foods only if it knows them, so an item goes there as one line of text. */
    private fun text(item: ShoppingItemEntity): JsonObject =
        buildJsonObject {
            put("note", item.words)
            put("quantity", 0.0)
            for (field in listOf("unit", "unitId", "food", "foodId")) put(field, JsonNull)
        }

    /** Takes Mealie's list over, except for what changed on the phone since [before] or since it was sent. */
    private suspend fun take(before: ShoppingListEntity, theirs: MealieList) =
        round.transaction {
            val here = dao.list(before.id) ?: return@transaction
            val aisles = dao.aisles().map { it.id }
            val known = aisleIds.filterValues { it in aisles }
            takeItems(here.id, theirs, known)
            if (here.updatedAt != before.updatedAt) return@transaction
            dao.orderAisles(here.id, theirs.order.mapNotNull(known::get))
            val version = if (here.name == theirs.name) here.updatedAt else round.now()
            if (here.name != theirs.name) dao.renameList(here.id, theirs.name, version)
            round.agree(MealieKind.List, here.id, theirs.head, version)
        }

    private suspend fun takeItems(listId: String, theirs: MealieList, aisles: Map<String, String>) {
        val items = dao.items(listId).associateBy { it.id }
        val recipes = dao.itemRecipes(listId).groupBy { it.itemId }
        val left = links.itemLinks(listId).associateByTo(mutableMapOf()) { it.mealieId }
        for (item in theirs.items) {
            val link = left.remove(item.id)
            val here = items[link?.localId]
            if (link != null && here?.updatedAt != link.localVersion) continue
            val agreed = link?.let { MealieItem(it.base.json()) }
            var taken = read(item, here, agreed, listId, aisles)
            val known = recipes[taken.id].orEmpty()
            val from = recipesOf(taken.id, known, item, agreed, theirs)
            if (taken != here || from.toSet() != known.toSet()) {
                taken = taken.copy(updatedAt = round.now())
                dao.upsertItems(listOf(taken))
                dao.deleteItemRecipes(taken.id)
                dao.upsertItemRecipes(from)
            }
            val new = MealieItemLink(taken.id, listId, item.id, taken.updatedAt, "${item.json}")
            if (new != link) links.upsertItemLink(new)
        }
        // Mealie deleted these or put them together with others. One that changed on the phone stays and is made there again.
        for (link in left.values) {
            if (items[link.localId]?.updatedAt == link.localVersion) dao.deleteItems(listOf(link.localId))
            links.deleteItemLink(link.localId)
        }
    }

    /**
     * The recipes an item is for. Mealie tells the names only of those that were put on the list there, so what the phone
     * knows stays, except for recipes that were taken off the item in Mealie. In 2.0 a ticked item forgets its recipes.
     */
    private suspend fun recipesOf(
        itemId: String,
        known: List<ItemRecipeEntity>,
        item: MealieItem,
        agreed: MealieItem?,
        list: MealieList,
    ): List<ItemRecipeEntity> {
        val names = known.associateTo(mutableMapOf()) { it.recipeId to it.name }
        if (!item.dto.checked) names -= (agreed?.recipes.orEmpty() - item.recipes).mapNotNull(recipeIds::get).toSet()
        for (id in item.recipes) {
            val recipe = recipeIds[id] ?: continue
            val name = list.recipeNames[id].trimmedOrNull() ?: names[recipe].trimmedOrNull()
            names[recipe] = name ?: round.recipeDao.recipe(recipe)?.name ?: ""
        }
        return names.map { (recipe, name) -> ItemRecipeEntity(itemId, recipe, name) }
    }

    /**
     * The phone keeps its amount, unit and food unless Mealie has new words. Its aisle stays unless Mealie has one for the
     * item or took it away.
     */
    private fun read(
        theirs: MealieItem,
        here: ShoppingItemEntity?,
        agreed: MealieItem?,
        listId: String,
        aisles: Map<String, String>,
    ): ShoppingItemEntity {
        val aisle = aisles[theirs.labelId] ?: here?.aisleId?.takeIf { it !in labelIds || theirs.labelId == agreed?.labelId }
        val known = listOf(here?.words, agreed?.words)
        if (here != null && theirs.words in known) {
            return here.copy(position = theirs.dto.position, checked = theirs.dto.checked, aisleId = aisle)
        }
        val new = theirs.dto.toEntity(here?.id ?: UUID.randomUUID().toString(), listId, aisle, round.now())
        return if (here == null) new else new.copy(createdAt = here.createdAt)
    }
}

/** A list as Mealie has it. Its [json] goes back there together with what the phone changed. */
private class MealieList(val json: JsonObject) {
    val items = json["listItems"].objects().map(::MealieItem)
    val head = JsonObject(json - "listItems")
    private val dto = MealieJson.decodeFromJsonElement(ShoppingListDto.serializer(), head)
    val id = dto.id
    val name = dto.name.orEmpty().trim()
    val order = dto.labelOrder
    val recipeNames = dto.recipeReferences.associate { it.recipeId to it.recipe?.name.orEmpty() }

    /** Its label settings for a new [order], sorted as Mealie returns them. */
    fun settings(order: List<String>): JsonArray {
        val settings = json["labelSettings"].objects().associateBy { it.text("labelId") }
        return JsonArray(order.mapIndexed { at, id -> JsonObject(settings.getValue(id) + ("position" to JsonPrimitive(at))) })
    }
}

private class MealieItem(val json: JsonObject) {
    val dto = MealieJson.decodeFromJsonElement(ShoppingItemDto.serializer(), json)
    val id = dto.id
    val labelId = json.text("labelId")
    val changedAt: Long get() = instantOf(json.text("updatedAt"))?.toEpochMilli() ?: 0
    val words = dto.toEntity(id, listId = "", aisleId = null, now = 0).words
    val recipes = dto.recipeReferences.mapNotNullTo(mutableSetOf()) { it.recipeId }
}

/** The phone's items with those of Mealie that have the same words, first where both are ticked or both open. */
private fun pairs(here: List<ShoppingItemEntity>, there: List<MealieItem>): Map<ShoppingItemEntity, MealieItem> {
    val left = there.toMutableList()
    val pairs = mutableMapOf<ShoppingItemEntity, MealieItem>()
    for (sameTick in listOf(true, false)) {
        for (item in here - pairs.keys) {
            val words = item.words
            val same = left.firstOrNull { it.words == words && (!sameTick || it.dto.checked == item.checked) } ?: continue
            left -= same
            pairs[item] = same
        }
    }
    return pairs
}
