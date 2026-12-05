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
 * The cookbooks of both sides. Mealie's rule of a cookbook is its filter, which the phone reads where
 * it asks for categories and tags alone; a cookbook made on the phone goes to Mealie with its rule as
 * such a filter. A cookbook whose rule the phone cannot read holds the recipes Mealie says it holds,
 * read anew in every full run. Where both sides changed a cookbook otherwise, the phone's wins, as Mealie
 * does not say when it changed, and Mealie's is kept beside it.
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

    /** What a cookbook says, to compare: its name, description and rule, as the phone reads them. */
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
     * A cookbook of Mealie's new to the phone. One of its name the phone has, not linked yet, is the
     * same: where the two say otherwise, the phone's goes to Mealie, and Mealie's is kept beside it.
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
        // Mealie's version is kept beside the phone's in the same go as the two are joined; the phone's goes after.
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
                // Where Mealie changed it otherwise too, its version stays beside the phone's, and is what the two agree on from then.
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

    /** Sends the phone's [entity]: its name and description, and its rule where Mealie's filter can say it. */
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

    /** Makes the phone's cookbook in Mealie, where its rule is one Mealie's filter can say. */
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

    /** A cookbook Mealie no longer has goes from the phone too, unless the phone changed it since: then it is made anew. */
    private suspend fun gone(link: MealieLink) {
        round.transaction {
            val entity = dao.get(link.localId)
            if (entity != null && entity.updatedAt == link.localVersion) dao.delete(entity.id)
            round.links.deleteLink(MealieKind.Cookbook, link.localId)
        }
    }

    /** Keeps Mealie's version of a cookbook beside the phone's, as a cookbook of its own, named so it is told apart. */
    private suspend fun keepBeside(book: JsonObject) {
        val name = round.words.otherVersion(book.text("name").orEmpty(), LocalDate.now(round.clock))
        val now = round.now()
        round.transaction { dao.upsert(entityOf(UUID.randomUUID().toString(), book, dao.nextPosition(), now).copy(name = name)) }
    }

    /** Reads which recipes the cookbooks whose rule the phone cannot read hold, as Mealie says. */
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

    /**
     * [rule] as Mealie's filter: every recipe for no rule, and for a rule of categories and tags each
     * condition by Mealie's ids, joined by "AND". Null where Mealie cannot say it, as for a rule of
     * Mealie's own or one naming an organizer Mealie does not have yet.
     */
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

        /** The phone's version of a cookbook whose differences are still to send: none it ever has. */
        const val NOT_AGREED = -1L
    }
}
