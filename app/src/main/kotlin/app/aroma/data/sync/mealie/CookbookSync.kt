package app.aroma.data.sync.mealie

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.NOT_AGREED
import app.aroma.data.local.nameKey
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.util.UUID

/**
 * Syncs cookbooks. Mealie does not say when one changed, so if both sides changed it, the phone's counts and Mealie's is
 * kept beside it. A cookbook with a filter only Mealie understands holds the recipes Mealie finds with it.
 */
internal class CookbookSync(private val round: SyncRound, private val organizers: OrganizerLinks) {
    private val api = round.api
    private val links = round.links
    private val dao = round.database.cookbooks()

    suspend fun run() {
        round.pass(
            MealieKind.Cookbook,
            api.cookbooks().items,
            rows = dao::all,
            row = dao::get,
            id = CookbookEntity::id,
            adopt = ::adopt,
            merge = ::merge,
            create = ::create,
            removeOnPhone = { link, here -> if (here.updatedAt == link.localVersion) dao.delete(here.id) },
            deleteInMealie = api::deleteCookbook,
        )
        if (round.full) readMembers()
    }

    private fun CookbookEntity.with(book: JsonObject): CookbookEntity {
        val theirs = MealieJson.decodeFromJsonElement(CookbookDto.serializer(), book)
        return copy(name = theirs.name.trim(), description = theirs.description.orEmpty().trim(), rule = cookbookRule(theirs, organizers))
    }

    /** Joins a new one of Mealie's with the phone's own of that name, or adds it to the phone. */
    private suspend fun adopt(book: JsonObject) {
        val name = nameKey(book.name)
        val same = dao.all().firstOrNull { nameKey(it.name) == name && links.link(MealieKind.Cookbook, it.id) == null }
        if (same != null) return merge(MealieLink(MealieKind.Cookbook, same.id, book.id, NOT_AGREED, null), same, book)
        round.transaction {
            val new = CookbookEntity(UUID.randomUUID().toString(), "", "", dao.nextPosition(), CookbookRule.Own, round.now()).with(book)
            dao.upsert(new)
            round.agree(MealieKind.Cookbook, new.id, book, new.updatedAt)
        }
    }

    private suspend fun merge(link: MealieLink, here: CookbookEntity, book: JsonObject) {
        val theirs = here.with(book)
        if (theirs == here) return round.agree(MealieKind.Cookbook, here.id, book, here.updatedAt)
        val agreed = link.base?.json()
        val base = agreed?.let { here.with(it) }
        if (here.updatedAt == link.localVersion) {
            // Neither side changed it, but a category it collects by was deleted, so Mealie's filter can't be read any more.
            if (theirs == base && theirs.rule == CookbookRule.Own) return
            return take(here, theirs, book)
        }
        // The cook can't choose Mealie's own filter, so that one is never what the phone changed.
        val ours = if (here.rule == CookbookRule.Own) here.copy(rule = theirs.rule) else here
        val hasOurs = agreed?.sent?.all { (field, value) -> book[field] == value } == true
        val changedTwice = theirs != ours && theirs != base && !hasOurs
        // Only the phone's can be kept beside then.
        if (changedTwice && theirs.rule != ours.rule && theirs.rule == CookbookRule.Own) return take(here, theirs, book, beside = here)
        if (changedTwice) {
            round.transaction {
                keepBeside(theirs)
                round.agree(MealieKind.Cookbook, here.id, book, NOT_AGREED)
            }
        }
        if (!round.item { send(ours, book) }) take(here, theirs, book, beside = here)
    }

    /** Takes Mealie's version over, and keeps [beside] as a cookbook of its own. */
    private suspend fun take(here: CookbookEntity, theirs: CookbookEntity, book: JsonObject, beside: CookbookEntity? = null) =
        round.transaction {
            if (dao.get(here.id)?.updatedAt != here.updatedAt) return@transaction
            beside?.let { keepBeside(it) }
            val now = round.now()
            dao.upsert(theirs.copy(updatedAt = now))
            round.agree(MealieKind.Cookbook, here.id, book, now)
        }

    /** What Mealie has no filter for yet, such as a category that is only on the phone, is sent as soon as it has one. */
    private suspend fun send(here: CookbookEntity, book: JsonObject) {
        val filter = if (here.rule == here.with(book).rule) null else filterOf(here.rule)
        val fields = fields(here, filter)
        round.agree(MealieKind.Cookbook, here.id, book.sending(fields), NOT_AGREED)
        val wanted = JsonObject(book + fields)
        val sent = if (wanted == book) book else api.updateCookbook(book.id, wanted)
        round.agree(MealieKind.Cookbook, here.id, sent, if (here.with(sent) == here) here.updatedAt else NOT_AGREED)
    }

    private suspend fun create(here: CookbookEntity) {
        val filter = filterOf(here.rule) ?: return
        val new = mapOf("public" to JsonPrimitive(false), "position" to JsonPrimitive(here.position))
        val created = api.createCookbook(JsonObject(fields(here, filter) + new))
        round.agree(MealieKind.Cookbook, here.id, created, here.updatedAt)
    }

    private fun fields(here: CookbookEntity, filter: String?): JsonObject =
        buildJsonObject {
            put("name", here.name.trim())
            put("description", here.description.trim())
            filter?.let { put("queryFilterString", it) }
        }

    /** One with a filter only Mealie understands would stay empty. */
    private suspend fun keepBeside(version: CookbookEntity) {
        if (version.rule == CookbookRule.Own) return
        val name = round.words.otherVersion(version.name, LocalDate.now(round.clock))
        dao.upsert(version.copy(id = UUID.randomUUID().toString(), name = name, position = dao.nextPosition(), updatedAt = round.now()))
    }

    private suspend fun readMembers() {
        for (here in dao.all().filter { it.rule == CookbookRule.Own }) {
            val link = links.link(MealieKind.Cookbook, here.id) ?: continue
            round.item {
                val found = pages { api.recipes(it, PAGE_SIZE, cookbook = link.mealieId) }.toList().flatten()
                round.transaction {
                    val recipes = links.sharedRecipes()
                    if (dao.get(here.id) != null) dao.setMembers(here.id, found.mapNotNull { recipes[it.id] })
                }
            }
        }
    }

    /** Mealie's filter for [rule], if Mealie can filter for it. */
    private fun filterOf(rule: CookbookRule): String? =
        when (rule) {
            CookbookRule.Everything -> ""
            CookbookRule.Own -> null
            is CookbookRule.Filed -> rule.conditions.map { filterOf(it) ?: return null }.joinToString(" AND ")
        }

    private fun filterOf(condition: FilingCondition): String? {
        val ids = condition.organizerIds.map { JsonPrimitive(organizers.mealieId(it) ?: return null) }
        val field =
            when (condition.kind) {
                OrganizerKind.Category -> "recipe_category"
                OrganizerKind.Tag -> "tags"
            }
        val match =
            when (condition.match) {
                FilingCondition.Match.AnyOf -> "IN"
                FilingCondition.Match.AllOf -> "CONTAINS ALL"
                FilingCondition.Match.NoneOf -> "NOT IN"
            }
        return "$field.id $match [${ids.joinToString(", ")}]"
    }

    private companion object {
        const val PAGE_SIZE = 200
    }
}
