package app.aroma.data.sync.mealie

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.nameKey
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.util.UUID

/**
 * Category and tag filters map to local rules; other filters keep Mealie's member list, refreshed on full runs.
 * On conflict the phone wins, as Mealie has no change time, and Mealie's version is kept as a copy.
 */
internal class CookbookSync(private val round: SyncRound) {
    private val api = round.api
    private val dao = round.database.cookbooks()

    suspend fun run() {
        val server = api.cookbooks().items
        val links = round.links.links(MealieKind.Cookbook)
        val byMealie = links.associateBy { it.mealieId }
        for (book in server) {
            currentCoroutineContext().ensureActive()
            val id = book.text("id") ?: continue
            val link = byMealie[id]
            val entity = link?.let { dao.get(it.localId) }
            when {
                link == null -> {
                    adopt(book)
                }

                entity == null -> {
                    orMissing { api.deleteCookbook(id) }
                    round.links.deleteLink(MealieKind.Cookbook, link.localId)
                }

                else -> {
                    merge(link, entity, book)
                }
            }
        }
        val listed = server.mapNotNullTo(mutableSetOf()) { it.text("id") }
        for (link in links.filter { it.mealieId !in listed }) gone(link)
        val linked = round.links.links(MealieKind.Cookbook).mapTo(mutableSetOf()) { it.localId }
        for (entity in dao.all().filter { it.id !in linked }) make(entity)
        if (round.full) members()
    }

    /** A cookbook's comparable content. */
    private data class Said(val name: String, val description: String, val rule: CookbookRule)

    private fun said(book: JsonObject) = Said(book.text("name").orEmpty().trim(), book.text("description").orEmpty().trim(), ruleOf(book))

    private fun said(entity: CookbookEntity) = Said(entity.name.trim(), entity.description.trim(), CookbookRules.read(entity.rule))

    private fun ruleOf(book: JsonObject): CookbookRule {
        val dto = MealieJson.decodeFromJsonElement(CookbookDto.serializer(), book)
        val parts =
            dto.queryFilter
                ?.parts
                .orEmpty()
                .map { it.toPart() }
        return cookbookRule(parts, dto.queryFilterString) { kind, key, value ->
            round.organizers.find(if (kind == OrganizerKind.Category) MealieKind.Category else MealieKind.Tag, key, value)
        }
    }

    /**
     * Links a new Mealie cookbook to an unlinked local one of the same name, or creates it. If the two differ,
     * the phone's wins and Mealie's is kept as a copy.
     */
    private suspend fun adopt(book: JsonObject) {
        val id = book.text("id").orEmpty()
        val linked = round.links.links(MealieKind.Cookbook).mapTo(mutableSetOf()) { it.localId }
        val same = dao.all().firstOrNull { it.id !in linked && nameKey(it.name) == nameKey(book.text("name").orEmpty()) }
        if (same == null) {
            val now = round.now()
            round.transaction {
                val entity = entityOf(UUID.randomUUID().toString(), book, dao.nextPosition(), now)
                dao.upsert(entity)
                round.links.upsertLinks(listOf(MealieLink(MealieKind.Cookbook, entity.id, id, now, book.toString())))
            }
            return
        }
        val differs = said(same) != said(book)
        // Link and keep Mealie's copy in one transaction, then push the phone's version.
        val link = MealieLink(MealieKind.Cookbook, same.id, id, if (differs) NOT_AGREED else same.updatedAt, book.toString())
        round.transaction {
            round.links.upsertLinks(listOf(link))
            if (differs) keepBeside(book)
        }
        if (differs) push(link, same, book)
    }

    private suspend fun merge(link: MealieLink, entity: CookbookEntity, book: JsonObject) {
        val theirs = link.base?.let { said(it.json()) != said(book) } ?: (said(entity) != said(book))
        val ours = entity.updatedAt != link.localVersion
        when {
            ours -> {
                // Both changed: keep Mealie's version as a copy and as the new base, then push.
                var agreed = link
                if (theirs && said(book) != said(entity)) {
                    agreed = link.copy(base = book.toString())
                    round.transaction {
                        keepBeside(book)
                        round.links.upsertLinks(listOf(agreed))
                    }
                }
                push(agreed, entity, book)
            }

            theirs -> {
                val now = round.now()
                round.transaction {
                    if (dao.get(entity.id)?.updatedAt != entity.updatedAt) return@transaction
                    dao.upsert(entityOf(entity.id, book, entity.position, now))
                    round.links.upsertLinks(listOf(link.copy(localVersion = now, base = book.toString())))
                }
            }

            link.base == null -> {
                round.links.upsertLinks(listOf(link.copy(base = book.toString())))
            }
        }
    }

    /** Pushes name and description, and the rule if a Mealie filter can express it. */
    private suspend fun push(link: MealieLink, entity: CookbookEntity, book: JsonObject) {
        val filter = filterOf(CookbookRules.read(entity.rule))
        val changes =
            buildJsonObject {
                put("name", entity.name.trim())
                put("description", entity.description.trim())
                filter?.let { put("queryFilterString", it) }
            }
        val sent = api.updateCookbook(link.mealieId, JsonObject(book + changes))
        round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = sent.toString())))
    }

    /** Creates the cookbook in Mealie if a filter can express its rule. */
    private suspend fun make(entity: CookbookEntity) {
        val filter = filterOf(CookbookRules.read(entity.rule)) ?: return
        val made =
            api.createCookbook(
                buildJsonObject {
                    put("name", entity.name.trim())
                    put("description", entity.description.trim())
                    put("queryFilterString", filter)
                    put("public", false)
                    put("position", entity.position)
                },
            )
        round.links.upsertLinks(
            listOf(MealieLink(MealieKind.Cookbook, entity.id, made.text("id").orEmpty(), entity.updatedAt, made.toString())),
        )
    }

    /** Deleted in Mealie: deletes it locally unless changed here since, in which case it is recreated. */
    private suspend fun gone(link: MealieLink) {
        round.transaction {
            val entity = dao.get(link.localId)
            if (entity != null && entity.updatedAt == link.localVersion) dao.delete(entity.id)
            round.links.deleteLink(MealieKind.Cookbook, link.localId)
        }
    }

    /** Keeps Mealie's version as a separate, renamed cookbook. */
    private suspend fun keepBeside(book: JsonObject) {
        val name = round.words.otherVersion(book.text("name").orEmpty(), LocalDate.now(round.clock))
        val now = round.now()
        round.transaction { dao.upsert(entityOf(UUID.randomUUID().toString(), book, dao.nextPosition(), now).copy(name = name)) }
    }

    /** Fetches the members of cookbooks whose filter has no local rule. */
    private suspend fun members() {
        val recipes = round.links.recipeLinks().associate { it.mealieId to it.localId }
        for (link in round.links.links(MealieKind.Cookbook)) {
            currentCoroutineContext().ensureActive()
            val entity = dao.get(link.localId) ?: continue
            if (CookbookRules.read(entity.rule) != CookbookRule.Own) continue
            val held = mutableListOf<String>()
            var page = 1
            while (true) {
                val found = api.recipes(page, PAGE_SIZE, cookbook = link.mealieId)
                held += found.items.mapNotNull { recipes[it.id] }
                if (found.items.size < PAGE_SIZE || page >= found.totalPages) break
                page++
            }
            dao.setMembers(entity.id, held)
        }
    }

    private fun entityOf(id: String, book: JsonObject, position: Int, now: Long) =
        CookbookEntity(
            id = id,
            name = book.text("name").orEmpty().trim(),
            description = book.text("description").orEmpty().trim(),
            position = position,
            rule = CookbookRules.write(ruleOf(book)),
            updatedAt = now,
        )

    /** [rule] as a Mealie filter; null for [CookbookRule.Own] or an organizer Mealie doesn't have yet. */
    private fun filterOf(rule: CookbookRule): String? =
        when (rule) {
            CookbookRule.Everything -> {
                ""
            }

            CookbookRule.Own -> {
                null
            }

            is CookbookRule.Filed -> {
                val parts =
                    rule.conditions.map { condition ->
                        val ids = condition.organizerIds.map { round.organizers.mealieId(it) ?: return null }
                        val attribute = if (condition.kind == OrganizerKind.Category) "recipe_category.id" else "tags.id"
                        val operator =
                            when (condition.match) {
                                FilingCondition.Match.AnyOf -> "IN"
                                FilingCondition.Match.AllOf -> "CONTAINS ALL"
                                FilingCondition.Match.NoneOf -> "NOT IN"
                            }
                        """$attribute $operator [${ids.joinToString(", ") { JsonPrimitive(it).toString() }}]"""
                    }
                parts.joinToString(" AND ")
            }
        }

    private fun String.json(): JsonObject = MealieJson.parseToJsonElement(this).jsonObject

    private companion object {
        const val PAGE_SIZE = 200

        /** Matches no real version, so the cookbook counts as changed locally. */
        const val NOT_AGREED = -1L
    }
}
