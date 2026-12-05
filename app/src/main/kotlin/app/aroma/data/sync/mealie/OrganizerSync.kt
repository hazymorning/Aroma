package app.aroma.data.sync.mealie

import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.nameKey
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.util.UUID

/**
 * The categories, tags and tools of both sides. The first time, one of a name the phone has is the
 * phone's; after that each is made, renamed and removed on the other side as on its own. A name the
 * phone was given in the meantime goes to Mealie, as the phone's is the newer. They come before the
 * recipes, which name them.
 */
internal class OrganizerSync(private val round: SyncRound) {
    private val dao = round.database.organizers()

    suspend fun run() {
        for (kind in OrganizerKinds) sync(kind)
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
                // Removed on the phone.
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

    /**
     * Mealie's [organizer], new to the phone: one of its name the phone has is the same, and is written
     * as Mealie writes it; else it is made.
     */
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

    /**
     * Takes the name Mealie gave [organizer]. Where the phone has another of that name, not in Mealie
     * yet, the two become one, and its recipes are filed anew.
     */
    private suspend fun rename(kind: MealieKind, entity: OrganizerEntity, organizer: Listed) {
        round.transaction {
            val key = nameKey(organizer.name)
            val now = round.now()
            dao.byKey(entity.type, key)?.takeIf { it.id != entity.id }?.let { other ->
                val filed = dao.recipesOf(other.id)
                dao.merge(from = other.id, into = entity.id)
                filed.chunked(RecipeRepository.MAX_IDS).forEach { round.rows.touch(it, now) }
            }
            val renamed = entity.copy(name = organizer.name.trim(), key = key, updatedAt = now)
            dao.update(renamed)
            round.links.upsertLinks(listOf(MealieLink(kind, entity.id, organizer.id, now, organizer.json.toString())))
        }
    }

    /**
     * One Mealie no longer has: it goes from the phone too, unless the phone renamed it since, which
     * makes it anew in Mealie.
     */
    private suspend fun gone(kind: MealieKind, link: MealieLink) {
        round.transaction {
            val entity = dao.get(link.localId)
            if (entity != null && entity.updatedAt == link.localVersion) dao.delete(entity.id)
            round.links.deleteLink(kind, link.localId)
        }
    }

    /**
     * Makes the phone's [entity] in Mealie. Mealie gives each slug to one organizer only, so one it has
     * of a name that comes to the same slug, as "One-Pot" for "One Pot", is the same; where that one is
     * another of the phone's already, the phone's two become one, as they are in Mealie.
     */
    private suspend fun make(kind: MealieKind, entity: OrganizerEntity) {
        val path = kind.path()
        val made =
            try {
                Listed(round.api.createOrganizer(path, CreateOrganizerDto(entity.name)))
            } catch (error: HttpException) {
                if (!refusedForGood(error)) throw error
                val slug = mealieSlug(entity.name)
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
            val filed = dao.recipesOf(entity.id)
            dao.merge(from = entity.id, into = same)
            filed.chunked(RecipeRepository.MAX_IDS).forEach { round.rows.touch(it, round.now()) }
        }
    }

    /** One of Mealie's organizers as it sends it, all of which goes back when it is renamed. */
    private class Listed(val json: JsonObject) {
        val id: String = json.text("id").orEmpty()
        val name: String = json.text("name").orEmpty()
    }
}
