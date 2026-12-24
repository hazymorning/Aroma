package app.aroma.data.sync.mealie

import app.aroma.core.format.slug
import app.aroma.core.model.Organizer
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import app.aroma.data.local.toOrganizer
import app.aroma.data.repository.mergeOrganizers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.util.UUID

/**
 * Syncs categories, tags or tools. New ones are matched by name, and a new name from the phone counts more than one from
 * Mealie. They come before the recipes, which are filed under them.
 */
internal class OrganizerSync(private val round: SyncRound, private val type: OrganizerType) {
    private val api = round.api
    private val links = round.links
    private val dao = round.database.organizers()

    /** Mealie's names by id as its web addresses have them. Each exists only once, so "One-Pot" and "One Pot" are the same. */
    private val slugs = mutableMapOf<String, String>()

    suspend fun run() {
        val listed = api.organizers(type.path).items.filter { it.name.isNotEmpty() }
        listed.forEach { slugs[it.id] = it.text("slug").orEmpty() }
        round.pass(
            type.kind,
            listed,
            rows = { dao.all(type) },
            row = dao::get,
            id = OrganizerEntity::id,
            adopt = ::adopt,
            merge = ::merge,
            create = ::create,
            removeOnPhone = ::deletedInMealie,
            deleteInMealie = {
                slugs -= it
                api.deleteOrganizer(type.path, it)
            },
            restore = ::restore,
            changedAt = OrganizerEntity::updatedAt,
        )
    }

    /** Joins a new one of Mealie's with the phone's own of that name, or adds it to the phone. */
    suspend fun adopt(theirs: JsonObject) {
        val name = theirs.name.ifEmpty { return }
        round.transaction {
            if (links.linkOf(type.kind, theirs.id) != null) return@transaction
            val same = namesake(name)
            val here = same ?: OrganizerEntity(UUID.randomUUID().toString(), type, name, nameKey(name), round.now()).also { dao.insert(it) }
            takeName(here, theirs)
            if (same != null) links.sendFiledUnder(same.id)
        }
    }

    private suspend fun merge(link: MealieLink, here: OrganizerEntity, theirs: JsonObject) {
        val renamedHere = here.updatedAt != link.localVersion && here.name != theirs.name
        if (!renamedHere || !sendName(here, theirs)) takeName(here, theirs)
    }

    private suspend fun sendName(here: OrganizerEntity, theirs: JsonObject): Boolean {
        if (twin(here.name, except = theirs.id) != null) {
            round.noteRefusal()
            return false
        }
        return round.item {
            val renamed = unlessTaken { api.updateOrganizer(type.path, theirs.id, theirs.withName(here.name)) }
            if (renamed == null) round.noteRefusal() else agree(here, renamed)
        }
    }

    /** Gives the phone's one the name it has in Mealie. Another one the phone calls so and Mealie does not have joins it. */
    private suspend fun takeName(here: OrganizerEntity, theirs: JsonObject) =
        round.transaction {
            val name = theirs.name
            var named = here
            if (here.name != name || here.key != nameKey(name)) {
                namesake(name, except = here)?.let { round.database.mergeOrganizers(from = it.id, into = here.id, round.now()) }
                named = here.copy(name = name, key = nameKey(name), updatedAt = round.now())
                dao.update(named)
                round.recipeDao.reindex(dao.recipeIds(here.id))
            }
            agree(named, theirs)
        }

    /**
     * The phone's one called [name] that Mealie does not have. If Mealie has it, it goes by another name there by now, which
     * the phone takes over too, so it gives up this one.
     */
    private suspend fun namesake(name: String, except: OrganizerEntity? = null): OrganizerEntity? {
        val same = dao.byKey(type, nameKey(name))?.takeIf { it.id != except?.id } ?: return null
        if (links.link(type.kind, same.id) == null) return same
        dao.update(same.copy(key = same.id))
        return null
    }

    /** Without the right to add categories in Mealie, the phone's own stay on the phone. */
    private suspend fun create(here: OrganizerEntity) {
        val twin = twin(here.name)
        if (twin != null) {
            val link = links.linkOf(type.kind, twin) ?: return
            return round.transaction { round.database.mergeOrganizers(from = here.id, into = link.localId, round.now()) }
        }
        val created = round.organize { unlessTaken { api.createOrganizer(type.path, NameDto(here.name)) } } ?: return
        round.transaction {
            agree(here, created)
            links.sendFiledUnder(here.id)
        }
    }

    /**
     * If the phone gave it a new name since, it stays and is made again in Mealie. The recipes under it are loaded again: if
     * Mealie put it together with another, they are filed under that one now, but have no new version.
     */
    private suspend fun deletedInMealie(link: MealieLink, here: OrganizerEntity) {
        if (here.updatedAt != link.localVersion) return
        links.loadFiledUnder(here.id)
        val filed = dao.recipeIds(here.id)
        dao.delete(here.id)
        round.recipeDao.reindex(filed)
    }

    /** Back on the phone with the recipes that are filed under it in Mealie. */
    private suspend fun restore(theirs: JsonObject) =
        round.transaction {
            adopt(theirs)
            val here = links.linkOf(type.kind, theirs.id)?.localId ?: return@transaction
            links.fileAsInMealie(here, theirs.id)
            round.recipeDao.reindex(dao.recipeIds(here))
        }

    private suspend fun agree(here: OrganizerEntity, theirs: JsonObject) {
        slugs[theirs.id] = theirs.text("slug").orEmpty()
        round.agree(type.kind, here.id, theirs, here.updatedAt)
    }

    private fun twin(name: String, except: String? = null): String? {
        val slug = slug(name).ifEmpty { return null }
        return slugs.entries.firstOrNull { (id, other) -> id != except && other == slug }?.key
    }

    /** If two tags are the same to Mealie, it answers as if it were broken. The one on the phone then keeps its name. */
    private suspend fun unlessTaken(block: suspend () -> JsonObject): JsonObject? =
        try {
            block()
        } catch (error: HttpException) {
            if (error.code() == SERVER_ERROR) null else throw error
        }
}

/** The categories, tags and tools that both sides have. */
internal class OrganizerLinks(private val linked: Collection<Linked>) {
    class Linked(val type: OrganizerType, val here: Organizer, val there: OrganizerDto)

    private val byId = linked.associateBy { it.here.id }
    private val byMealieId = linked.associateBy { it.there.id }

    fun mealieId(localId: String): String? = byId[localId]?.there?.id

    /** As Mealie's recipes name it. */
    fun json(organizer: Organizer): JsonObject? = byId[organizer.id]?.there?.json()

    fun local(organizer: OrganizerDto): Organizer? = byMealieId[organizer.id]?.here

    /** The one a cookbook's filter names by its [key]: "id", "slug" or "name". */
    fun find(type: OrganizerType, key: String, value: String): Organizer? =
        linked
            .firstOrNull {
                it.type == type &&
                    when (key) {
                        "id" -> it.there.id == value
                        "slug" -> it.there.slug == value
                        "name" -> nameKey(it.there.name) == nameKey(value)
                        else -> false
                    }
            }?.here

    companion object {
        suspend fun read(database: AromaDatabase): OrganizerLinks =
            OrganizerLinks(
                OrganizerType.entries.flatMap { type ->
                    val here = database.organizers().all(type).associateBy { it.id }
                    database.mealie().links(type.kind).mapNotNull { link ->
                        here[link.localId]?.toOrganizer()?.let { organizer ->
                            val there = link.base?.let { MealieJson.decodeFromString(OrganizerDto.serializer(), it) }
                            Linked(type, organizer, there ?: OrganizerDto(link.mealieId, organizer.name))
                        }
                    }
                },
            )
    }
}

internal val OrganizerType.kind: MealieKind
    get() =
        when (this) {
            OrganizerType.Category -> MealieKind.Category
            OrganizerType.Tag -> MealieKind.Tag
            OrganizerType.Tool -> MealieKind.Tool
        }

private val OrganizerType.path: String
    get() =
        when (this) {
            OrganizerType.Category -> "categories"
            OrganizerType.Tag -> "tags"
            OrganizerType.Tool -> "tools"
        }

internal fun OrganizerDto.json(): JsonObject = MealieJson.encodeToJsonElement(OrganizerDto.serializer(), this).jsonObject
