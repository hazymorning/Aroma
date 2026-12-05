package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.ListAisleEntity
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.nameKey
import app.aroma.data.local.toColumns
import app.aroma.data.local.toFood
import app.aroma.data.local.toUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import retrofit2.HttpException
import java.util.Locale
import java.util.UUID

/**
 * The shopping lists of both sides, their items, and the aisles, which are Mealie's labels.
 *
 * A change made on the phone holds there at once. The sync sends what Aroma 1.1 still had to send
 * first, then the phone's changes in the order they were made: what went, what changed, what came.
 * Then the phone takes Mealie's list as it is, as Mealie may have joined two items of the same thing
 * into one. An item that reads as it read keeps the amount, unit and food the phone gave it.
 */
internal class ShoppingSync(private val round: SyncRound) {
    private val api = round.api
    private val dao = round.database.shopping()

    suspend fun run() {
        aisles()
        sendQueue()
        lists()
    }

    /** The aisles and Mealie's labels, by name the first time, then each made, renamed and removed on the other side as on its own. */
    private suspend fun aisles() {
        val labels = api.labels().items.filter { !it.text("name").isNullOrBlank() }
        val links = round.links.links(MealieKind.Aisle)
        val byMealie = links.associateBy { it.mealieId }
        for (label in labels) {
            val id = label.text("id") ?: continue
            val name = label.text("name").orEmpty().trim()
            val link = byMealie[id]
            val aisle = link?.let { dao.aisle(it.localId) }
            val agreed = link?.base?.json()?.text("name")
            when {
                link == null -> {
                    adoptLabel(label, name)
                }

                aisle == null -> {
                    orMissing { api.deleteLabel(id) }
                    round.links.deleteLink(MealieKind.Aisle, link.localId)
                }

                aisle.updatedAt != link.localVersion && aisle.name != name && aisle.name != agreed -> {
                    val renamed = api.updateLabel(id, JsonObject(label + ("name" to JsonPrimitive(aisle.name))))
                    round.links.upsertLinks(listOf(link.copy(localVersion = aisle.updatedAt, base = renamed.toString())))
                }

                aisle.name != name -> {
                    round.transaction {
                        val now = round.now()
                        val key = nameKey(name)
                        // Renamed to the name of another aisle, the two become one, as when the phone renames one.
                        dao.aisleByKey(key)?.takeIf { it.id != aisle.id }?.let { other ->
                            dao.moveAisle(from = other.id, into = aisle.id, at = now)
                            dao.deleteAisle(other.id)
                            round.links.deleteLink(MealieKind.Aisle, other.id)
                        }
                        dao.upsertAisle(aisle.copy(name = name, key = key, updatedAt = now))
                        round.links.upsertLinks(listOf(link.copy(localVersion = now, base = label.toString())))
                    }
                }

                agreed != name || link.localVersion != aisle.updatedAt -> {
                    round.links.upsertLinks(listOf(link.copy(localVersion = aisle.updatedAt, base = label.toString())))
                }
            }
        }
        val listed = labels.mapNotNullTo(mutableSetOf()) { it.text("id") }
        for (link in links.filter { it.mealieId !in listed }) {
            round.transaction {
                val aisle = dao.aisle(link.localId)
                val agreed = link.base?.json()?.text("name")
                if (aisle != null && (aisle.updatedAt == link.localVersion || aisle.name == agreed)) dao.deleteAisle(aisle.id)
                round.links.deleteLink(MealieKind.Aisle, link.localId)
            }
        }
        val linked = round.links.links(MealieKind.Aisle).mapTo(mutableSetOf()) { it.localId }
        for (aisle in dao.aisles().filter { it.id !in linked }) {
            val made = api.createLabel(CreateLabelDto(aisle.name))
            round.links.upsertLinks(
                listOf(MealieLink(MealieKind.Aisle, aisle.id, made.text("id").orEmpty(), aisle.updatedAt, made.toString())),
            )
        }
    }

    /**
     * A label new to the phone: an aisle of its name, not linked yet, is the same one, else the aisle is
     * made, on every list. A label whose name comes to that of another label's aisle, as "obst" beside
     * "Obst", has no aisle of its own on the phone, which names each aisle once.
     */
    private suspend fun adoptLabel(label: JsonObject, name: String) {
        round.transaction {
            val linked = round.links.links(MealieKind.Aisle).mapTo(mutableSetOf()) { it.localId }
            val named = dao.aisleByKey(nameKey(name))
            if (named != null && named.id in linked) return@transaction
            val same = named
            if (same != null && same.name != name) dao.upsertAisle(same.copy(name = name, updatedAt = round.now()))
            val aisle =
                same?.let { dao.aisle(it.id) }
                    ?: AisleEntity(UUID.randomUUID().toString(), name, nameKey(name), dao.aisles().size, round.now()).also { made ->
                        dao.insertAisles(listOf(made))
                        val rows = dao.allListAisleRows().groupBy { it.listId }
                        dao.insertListAisles(dao.lists().map { list -> ListAisleEntity(list.id, made.id, rows[list.id].orEmpty().size) })
                    }
            round.links.upsertLinks(
                listOf(MealieLink(MealieKind.Aisle, aisle.id, label.text("id").orEmpty(), aisle.updatedAt, label.toString())),
            )
        }
    }

    /**
     * Sends what Aroma 1.1 had still to send, in its order, as 1.1 would have: a change Mealie no
     * longer can take, as of an item gone, is let go.
     */
    private suspend fun sendQueue() {
        for (change in round.links.queued()) {
            currentCoroutineContext().ensureActive()
            val payload = MealieJson.parseToJsonElement(change.payload).jsonObject
            try {
                when (change.kind) {
                    "create" -> api.createShoppingItem(payload)
                    "update" -> api.updateShoppingItem(change.itemId, payload)
                    "delete" -> orMissing { api.deleteShoppingItem(change.itemId) }
                    "aisles" -> api.updateLabelSettings(change.listId, payload["settings"] as? JsonArray ?: JsonArray(emptyList()))
                }
            } catch (error: HttpException) {
                if (error.code() != NOT_FOUND && !refusedForGood(error)) throw error
            }
            round.links.dequeue(change.id)
        }
    }

    private suspend fun lists() {
        val server = api.shoppingLists().items
        val links = round.links.links(MealieKind.List)
        val byMealie = links.associateBy { it.mealieId }
        for (summary in server) {
            currentCoroutineContext().ensureActive()
            val link = byMealie[summary.id] ?: adoptList(summary)
            if (dao.list(link.localId) == null) {
                orMissing { api.deleteShoppingList(summary.id) }
                round.transaction {
                    round.links.deleteItemLinks(link.localId)
                    round.links.deleteLink(MealieKind.List, link.localId)
                }
            } else {
                list(link)
            }
        }
        val listed = server.mapTo(mutableSetOf()) { it.id }
        for (link in links.filter { it.mealieId !in listed }) goneList(link)
        val linked = round.links.links(MealieKind.List).mapTo(mutableSetOf()) { it.localId }
        for (list in dao.lists().filter { it.id !in linked }) {
            val made = api.createShoppingList(CreateShoppingListDto(list.name))
            val link = MealieLink(MealieKind.List, list.id, made.text("id").orEmpty(), NOT_AGREED, null)
            round.links.upsertLinks(listOf(link))
            list(link)
        }
    }

    /** A list of Mealie's the phone has no link to: the phone's of its name, not linked yet, is the same one, else it is made. */
    private suspend fun adoptList(summary: ShoppingListSummaryDto): MealieLink =
        round.transaction {
            val name = summary.name.orEmpty().trim()
            val linked = round.links.links(MealieKind.List).mapTo(mutableSetOf()) { it.localId }
            val same = dao.lists().firstOrNull { it.id !in linked && nameKey(it.name) == nameKey(name) }
            val list =
                same ?: ShoppingListEntity(UUID.randomUUID().toString(), name, round.now(), round.now()).also { made ->
                    dao.insertList(made)
                    dao.insertListAisles(dao.aisles().mapIndexed { index, aisle -> ListAisleEntity(made.id, aisle.id, index) })
                }
            // Joined, the list takes Mealie's name and order of aisles; its items go to Mealie.
            MealieLink(MealieKind.List, list.id, summary.id, list.updatedAt, null).also { round.links.upsertLinks(listOf(it)) }
        }

    /** A list Mealie no longer has goes from the phone too, unless the phone changed it or its items since: then it is made anew. */
    private suspend fun goneList(link: MealieLink) {
        round.transaction {
            val list = dao.list(link.localId)
            val items = round.links.itemLinks(link.localId).associateBy { it.localId }
            val changed =
                list != null &&
                    (list.updatedAt != link.localVersion || dao.items(list.id).any { items[it.id]?.localVersion != it.updatedAt })
            if (list != null && !changed) dao.deleteList(list.id)
            round.links.deleteItemLinks(link.localId)
            round.links.deleteLink(MealieKind.List, link.localId)
        }
    }

    /** One list: its name and order of aisles, the phone's changes to its items, then Mealie's list as it is. */
    private suspend fun list(link: MealieLink) {
        var fresh = api.shoppingList(link.mealieId)
        val list = dao.list(link.localId) ?: return
        val changedHere = list.updatedAt != link.localVersion
        val agreed = link.base?.json()
        val name = fresh.text("name").orEmpty()
        if (changedHere && list.name != name) {
            fresh = api.updateShoppingList(link.mealieId, JsonObject(fresh + ("name" to JsonPrimitive(list.name))))
        }
        if (changedHere) sendOrder(link, fresh)
        val sent = sendItems(link, fresh)
        fresh = api.shoppingList(link.mealieId)
        take(link, fresh, sent, takeName = !changedHere && name != list.name && agreed?.text("name") != name, takeOrder = !changedHere)
    }

    /** Sends the order of the list's aisles: every label setting of Mealie's list, at the place its aisle has on the phone. */
    private suspend fun sendOrder(link: MealieLink, fresh: JsonObject) {
        val labels = round.links.links(MealieKind.Aisle).associate { it.localId to it.mealieId }
        val order = dao.listAisleRows(link.localId).sortedBy { it.position }.mapNotNull { labels[it.aisleId] }
        val settings = fresh["labelSettings"].objects()
        if (settings.isEmpty()) return
        val placed =
            settings
                .sortedWith(
                    compareBy({
                        order.indexOf(it.text("labelId")).let { place ->
                            if (place <
                                0
                            ) {
                                Int.MAX_VALUE
                            } else {
                                place
                            }
                        }
                    }, { it.int("position") }),
                ).mapIndexed { index, setting -> JsonObject(setting + ("position" to JsonPrimitive(index))) }
        api.updateLabelSettings(link.mealieId, JsonArray(placed))
    }

    /**
     * Sends the phone's changes to the list's items, in the order they were made: removed ones first,
     * then changed ones, as changes to Mealie's items as they are in [fresh], then new ones. A new one
     * Mealie has already, of the same words, ticked or not alike and linked to none, is the same, as
     * after connecting anew; the others are made under their ids on the phone, so sending one again
     * makes nothing twice, and one a run cut short sent but Mealie never made is made then. The
     * versions of the items as sent, by their ids.
     */
    private suspend fun sendItems(link: MealieLink, fresh: JsonObject): Map<String, Long> {
        val listId = link.localId
        val links = round.links.itemLinks(listId).associateBy { it.localId }
        val items = dao.items(listId)
        val present = items.mapTo(mutableSetOf()) { it.id }
        val theirs = fresh["listItems"].objects().associateBy { it.text("id").orEmpty() }
        val labels = round.links.links(MealieKind.Aisle).associate { it.localId to it.mealieId }
        val sent = mutableMapOf<String, Long>()
        for (gone in links.values.filter { it.localId !in present }) {
            currentCoroutineContext().ensureActive()
            orMissing { api.deleteShoppingItem(gone.mealieId) }
            round.links.deleteItemLink(gone.localId)
        }
        for (item in items.filter { it.id in links }.sortedBy { it.updatedAt }) {
            currentCoroutineContext().ensureActive()
            val kept = links.getValue(item.id)
            val current = theirs[kept.mealieId]
            when {
                current == null && kept.localVersion == NOT_AGREED -> {
                    make(item, link, kept.mealieId, labels)
                    sent[item.id] = item.updatedAt
                }

                // Gone from Mealie, as joined with another item: the phone takes Mealie's list as it is.
                current == null || kept.localVersion == item.updatedAt -> {
                    Unit
                }

                else -> {
                    orMissing { api.updateShoppingItem(kept.mealieId, changes(item, kept.base.json(), current, link.mealieId, labels)) }
                    sent[item.id] = item.updatedAt
                }
            }
        }
        val linkedThere = links.values.mapTo(mutableSetOf()) { it.mealieId }
        val unlinked = theirs.values.filter { it.text("id") !in linkedThere }.toMutableList()
        for (item in items.filter { it.id !in links }.sortedBy { it.createdAt }) {
            currentCoroutineContext().ensureActive()
            val same = unlinked.firstOrNull { said(it) == said(item) && it.checked() == item.checked }
            if (same != null) {
                unlinked.remove(same)
                round.links.upsertItemLinks(
                    listOf(MealieItemLink(item.id, listId, same.text("id").orEmpty(), item.updatedAt, same.toString())),
                )
                continue
            }
            make(item, link, item.id.takeIf(::isUuid4) ?: UUID.randomUUID().toString(), labels)
            sent[item.id] = item.updatedAt
        }
        return sent
    }

    /** Makes the phone's [item] in Mealie as Mealie's item [id], linked before it goes, so a run cut short finds it by that id. */
    private suspend fun make(item: ShoppingItemEntity, link: MealieLink, id: String, labels: Map<String, String>) {
        round.links.upsertItemLinks(
            listOf(MealieItemLink(item.id, link.localId, id, NOT_AGREED, JsonObject(mapOf("id" to JsonPrimitive(id))).toString())),
        )
        val recipes = round.links.recipeLinks().associate { it.localId to it.mealieId }
        val references = dao.recipesOf(item.id).mapNotNull { recipes[it.recipeId] }
        api.createShoppingItem(made(item, link.mealieId, labels, references, id))
    }

    /** Mealie's new item [id] for the phone's [item]: its words, as Mealie takes a unit or food only by its own id. */
    private fun made(
        item: ShoppingItemEntity,
        listId: String,
        labels: Map<String, String>,
        recipes: List<String>,
        id: String,
    ): JsonObject =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "shoppingListId" to JsonPrimitive(listId),
                "checked" to JsonPrimitive(item.checked),
                "position" to JsonPrimitive(item.position),
                "labelId" to (item.aisleId?.let { labels[it] }?.let(::JsonPrimitive) ?: JsonNull),
                "recipeReferences" to
                    buildJsonArray {
                        recipes.forEach { recipe ->
                            add(
                                buildJsonObject {
                                    put("recipeId", recipe)
                                    put("recipeQuantity", 1)
                                },
                            )
                        }
                    },
            ) + words(item),
        )

    /**
     * What the phone changed of [item] since the two agreed on [agreed], onto Mealie's item as it is
     * now, [current]: only that goes, so a change made in Mealie meanwhile, as to the words of an item
     * the phone ticked, stays.
     */
    private fun changes(
        item: ShoppingItemEntity,
        agreed: JsonObject,
        current: JsonObject,
        listId: String,
        labels: Map<String, String>,
    ): JsonObject {
        val label = item.aisleId?.let { labels[it] }
        val fields =
            buildMap<String, JsonElement> {
                put("shoppingListId", JsonPrimitive(listId))
                if (item.checked != agreed.checked()) put("checked", JsonPrimitive(item.checked))
                if (item.position != agreed.int("position")) put("position", JsonPrimitive(item.position))
                if (label != agreed.text("labelId")) put("labelId", label?.let(::JsonPrimitive) ?: JsonNull)
                if (said(item) != said(agreed)) putAll(words(item))
            }
        return JsonObject(current - "label" + fields)
    }

    /** The words of the phone's [item] as Mealie's item, with no unit or food of Mealie's. */
    private fun words(item: ShoppingItemEntity): Map<String, JsonElement> =
        mapOf(
            "note" to JsonPrimitive(said(item)),
            "quantity" to JsonPrimitive(0),
            "unit" to JsonNull,
            "unitId" to JsonNull,
            "food" to JsonNull,
            "foodId" to JsonNull,
        )

    /**
     * Takes Mealie's list [fresh] onto the phone: its items, where the phone did not change them while
     * this ran, and, where asked, its name and the order of its aisles.
     */
    private suspend fun take(
        link: MealieLink,
        fresh: JsonObject,
        sent: Map<String, Long>,
        takeName: Boolean,
        takeOrder: Boolean,
    ) {
        val listId = link.localId
        val dto = MealieJson.decodeFromJsonElement(ShoppingListDto.serializer(), fresh)
        val raw = fresh["listItems"].objects().associateBy { it.text("id").orEmpty() }
        val aisles = round.links.links(MealieKind.Aisle).associate { it.mealieId to it.localId }
        val recipes = round.links.recipeLinks().associate { it.mealieId to it.localId }
        val names = dto.recipeReferences.associate { it.recipeId to it.recipe?.name.orEmpty() }
        round.transaction {
            val list = dao.list(listId) ?: return@transaction
            val now = round.now()
            val links = round.links.itemLinks(listId).associateBy { it.mealieId }
            val items = dao.items(listId).associateBy { it.id }
            val kept = mutableSetOf<String>()
            for (theirs in dto.listItems) {
                val itemLink = links[theirs.id]
                val ours = itemLink?.let { items[it.localId] }
                // Changed on the phone while this ran: it goes with the next run.
                if (ours != null && ours.updatedAt != (sent[ours.id] ?: itemLink.localVersion)) {
                    kept += ours.id
                    continue
                }
                val id = ours?.id ?: UUID.randomUUID().toString()
                val item = itemOf(theirs, ours, id, listId, aisles, now)
                val references =
                    theirs.recipeReferences.mapNotNull { reference ->
                        reference.recipeId?.let { recipes[it] }?.let { local ->
                            ItemRecipeEntity(id, local, names[reference.recipeId].orEmpty())
                        }
                    }
                // An item as it was is not written again: each write is a change the next run would look for.
                val same = ours != null && item.copy(updatedAt = ours.updatedAt) == ours && dao.recipesOf(id).toSet() == references.toSet()
                if (!same) {
                    dao.upsertItems(listOf(item))
                    dao.clearItemRecipes(id)
                    dao.insertItemRecipes(references)
                }
                val version = if (same && ours != null) ours.updatedAt else now
                round.links.upsertItemLinks(listOf(MealieItemLink(id, listId, theirs.id, version, raw.getValue(theirs.id).toString())))
                kept += id
            }
            // Items Mealie no longer has, as one it joined with another, go from the phone too.
            val linked = round.links.itemLinks(listId)
            for (gone in linked.filter { it.localId !in kept }) {
                val item = items[gone.localId]
                if (item == null || item.updatedAt == (sent[item.id] ?: gone.localVersion)) {
                    item?.let { dao.deleteItems(listOf(it.id)) }
                    round.links.deleteItemLink(gone.localId)
                }
            }
            var version = list.updatedAt
            if (takeName && list.name != dto.name.orEmpty()) {
                version = now
                dao.renameList(listId, dto.name.orEmpty().trim(), now)
            }
            if (takeOrder) takeOrder(listId, dto, aisles)
            round.links.upsertLinks(listOf(link.copy(localVersion = version, base = JsonObject(fresh - "listItems").toString())))
        }
    }

    /** Puts the list's aisles in the order of Mealie's labels; aisles without a label follow in their own order. */
    private suspend fun takeOrder(listId: String, dto: ShoppingListDto, aisles: Map<String, String>) {
        val order =
            dto.labelSettings.sortedBy { it.position }.mapNotNull { setting ->
                (setting.labelId ?: setting.label?.id)?.let { aisles[it] }
            }
        val rows = dao.listAisleRows(listId)
        val placed =
            rows
                .sortedWith(
                    compareBy({
                        order.indexOf(it.aisleId).let { place ->
                            if (place <
                                0
                            ) {
                                Int.MAX_VALUE
                            } else {
                                place
                            }
                        }
                    }, { it.position }),
                ).mapIndexed { index, row -> row.copy(position = index) }
        if (placed != rows.sortedBy { it.position }) dao.upsertListAisles(placed)
    }

    /** Mealie's item [theirs] as the phone's [id]: where it reads as the phone's [ours], with the phone's amount, unit and food. */
    private fun itemOf(
        theirs: ShoppingItemDto,
        ours: ShoppingItemEntity?,
        id: String,
        listId: String,
        aisles: Map<String, String>,
        now: Long,
    ): ShoppingItemEntity {
        val sameWords = ours != null && said(ours) == said(theirs)
        return ShoppingItemEntity(
            id = id,
            listId = listId,
            position = theirs.position,
            checked = theirs.checked,
            quantity = if (sameWords) ours.quantity else theirs.quantity,
            unit = if (sameWords) ours.unit else theirs.unit?.toUnit().toColumns(),
            food = if (sameWords) ours.food else theirs.food?.toFood().toColumns(),
            note = if (sameWords) ours.note else theirs.note.orEmpty(),
            aisleId = theirs.label?.id?.let { aisles[it] },
            createdAt = ours?.createdAt ?: now,
            updatedAt = now,
        )
    }

    /** An item as it reads: amount, unit, food and note in one line. */
    private fun said(item: ShoppingItemEntity): String =
        IngredientLines.line(Ingredient("", null, item.quantity, item.unit.toUnit(), item.food.toFood(), item.note), Locale.ROOT).trim()

    private fun said(item: ShoppingItemDto): String =
        IngredientLines
            .line(
                Ingredient("", null, item.quantity, item.unit?.toUnit(), item.food?.toFood(), item.note.orEmpty()),
                Locale.ROOT,
            ).trim()

    private fun said(item: JsonObject): String = said(MealieJson.decodeFromJsonElement(ShoppingItemDto.serializer(), item))

    private fun JsonObject.int(field: String): Int = (this[field] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0

    private fun JsonObject.checked(): Boolean = (this["checked"] as? JsonPrimitive)?.content == "true"

    private fun String?.json(): JsonObject = this?.let { MealieJson.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())

    private companion object {
        const val NOT_FOUND = 404

        /** The phone's version of something just linked whose differences are still to send. */
        const val NOT_AGREED = -1L
    }
}
