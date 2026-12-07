package app.aroma.data.sync.mealie

import app.aroma.core.format.slug
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.nameKey
import app.aroma.data.repository.mergeOrganizers
import app.aroma.data.repository.reindex
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.util.UUID

/**
 * Syncs categories, tags and tools; runs before recipes, which reference them. Unlinked ones are matched by name,
 * and a local rename wins over Mealie's.
 */
internal class OrganizerSync(private val round: SyncRound) {
    private val dao = round.database.organizers()

    suspend fun run() {
        for (kind in MealieOrganizerKinds) sync(kind)
        round.organizers = OrganizerLinks.read(round)
    }

    private suspend fun sync(kind: MealieKind) {
        val path = kind.path()
        val type = kind.organizerType()
        val server =
            round.api
                .organizers(path)
                .items
                .map(::Listed)
                .filter { it.name.isNotBlank() }
        val links = round.links.links(kind)
        val byMealie = links.associateBy { it.mealieId }
        for (organizer in server) {
            currentCoroutineContext().ensureActive()
            val link = byMealie[organizer.id]
            if (link == null) {
                adopt(kind, organizer)
                continue
            }
            val entity = dao.get(link.localId)?.takeIf { it.type == type }
            val agreed = link.base?.let { Listed(MealieJson.parseToJsonElement(it).jsonObject).name }
            when {
                entity == null -> {
                    orMissing { round.api.deleteOrganizer(path, organizer.id) }
                    round.links.deleteLink(kind, link.localId)
                }

                entity.updatedAt != link.localVersion && entity.name != organizer.name -> {
                    val renamed =
                        round.api.updateOrganizer(
                            path,
                            organizer.id,
                            JsonObject(organizer.json + ("name" to JsonPrimitive(entity.name))),
                        )
                    round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = renamed.toString())))
                }

                entity.name != organizer.name && agreed != organizer.name -> {
                    rename(kind, entity, organizer)
                }

                link.localVersion != entity.updatedAt || agreed != organizer.name -> {
                    round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = organizer.json.toString())))
                }
            }
        }
        val listed = server.mapTo(mutableSetOf()) { it.id }
        for (link in links.filter { it.mealieId !in listed }) gone(kind, link)
        val linked = round.links.links(kind).mapTo(mutableSetOf()) { it.localId }
        for (entity in dao.all(type).filter { it.id !in linked }) make(kind, entity)
    }

    /** Links a new Mealie organizer to an unlinked local one of the same name, taking Mealie's spelling, or creates it. */
    private suspend fun adopt(kind: MealieKind, organizer: Listed) {
        val type = kind.organizerType()
        val key = nameKey(organizer.name)
        round.transaction {
            val linked = round.links.links(kind).mapTo(mutableSetOf()) { it.localId }
            val same = dao.byKey(type, key)?.takeIf { it.id !in linked }
            val entity =
                when {
                    same == null -> {
                        OrganizerEntity(
                            UUID.randomUUID().toString(),
                            type,
                            organizer.name.trim(),
                            key,
                            round.now(),
                        ).also { dao.insert(it) }
                    }

                    same.name != organizer.name.trim() -> {
                        same
                            .copy(
                                name = organizer.name.trim(),
                                updatedAt = round.now(),
                            ).also { dao.update(it) }
                    }

                    else -> {
                        same
                    }
                }
            round.links.upsertLinks(listOf(MealieLink(kind, entity.id, organizer.id, entity.updatedAt, organizer.json.toString())))
        }
    }

    /** Takes Mealie's rename; a local namesake is merged in and its recipes touched so they sync again. */
    private suspend fun rename(kind: MealieKind, entity: OrganizerEntity, organizer: Listed) {
        round.transaction {
            val key = nameKey(organizer.name)
            val now = round.now()
            dao.byKey(entity.type, key)?.takeIf { it.id != entity.id }?.let { other ->
                round.database.mergeOrganizers(from = other.id, into = entity.id, now)
            }
            val renamed = entity.copy(name = organizer.name.trim(), key = key, updatedAt = now)
            dao.update(renamed)
            round.database.reindex(dao.recipeIds(entity.id))
            round.links.upsertLinks(listOf(MealieLink(kind, entity.id, organizer.id, now, organizer.json.toString())))
        }
    }

    /** Deleted in Mealie: deletes it locally unless changed here since, in which case it is recreated in Mealie. */
    private suspend fun gone(kind: MealieKind, link: MealieLink) {
        round.transaction {
            val entity = dao.get(link.localId)
            if (entity != null && entity.updatedAt == link.localVersion) {
                val filed = dao.recipeIds(entity.id)
                dao.delete(entity.id)
                round.database.reindex(filed)
            }
            round.links.deleteLink(kind, link.localId)
        }
    }

    /**
     * Creates [entity] in Mealie. Slugs are unique there, so on a clash ("One-Pot" vs "One Pot") it links to the
     * existing organizer and merges into its local twin, if any.
     */
    private suspend fun make(kind: MealieKind, entity: OrganizerEntity) {
        val path = kind.path()
        val made =
            try {
                Listed(round.api.createOrganizer(path, CreateOrganizerDto(entity.name)))
            } catch (error: HttpException) {
                if (!refusedForGood(error)) throw error
                val slug = slug(entity.name)
                round.api
                    .organizers(path)
                    .items
                    .map(::Listed)
                    .firstOrNull { it.json.text("slug") == slug || nameKey(it.name) == entity.key } ?: throw error
            }
        round.transaction {
            val same =
                round.links
                    .linkOf(kind, made.id)
                    ?.localId
                    ?.takeIf { it != entity.id }
            if (same == null) {
                round.links.upsertLinks(listOf(MealieLink(kind, entity.id, made.id, entity.updatedAt, made.json.toString())))
                return@transaction
            }
            round.database.mergeOrganizers(from = entity.id, into = same, round.now())
        }
    }

    /** Raw organizer JSON, sent back whole on rename so fields Aroma doesn't know survive. */
    private class Listed(val json: JsonObject) {
        val id: String = json.text("id").orEmpty()
        val name: String = json.text("name").orEmpty()
    }
}
