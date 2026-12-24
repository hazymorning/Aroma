package app.aroma.data.sync.mealie

import app.aroma.core.format.slug
import app.aroma.data.AromaError
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.nameKey
import app.aroma.data.repository.mergeOrganizers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.util.UUID

/**
 * Syncs categories, tags and tools; runs before recipes, which reference them. Unlinked ones are matched by name,
 * and a local rename wins over Mealie's.
 */
internal class OrganizerSync(
    private val round: SyncRound,
    private var pass: MealieSyncPass,
    private val take: () -> Boolean,
    private val connection: MealieConnection,
) {
    private val dao = round.database.organizers()

    private class PortionEnded : Exception()

    suspend fun runPortion(): Boolean =
        try {
            for ((index, kind) in MealieOrganizerKinds.withIndex()) {
                // Each kind uses three positions for listed, missing and unlinked organizers.
                val firstPage = index * 3 + 1
                if (pass.page < firstPage + 3) sync(kind, firstPage)
            }
            round.organizers = OrganizerLinks.read(round)
            true
        } catch (_: PortionEnded) {
            false
        }

    private suspend fun sync(kind: MealieKind, firstPage: Int) {
        val type = kind.organizerType()
        if (pass.page == firstPage + 1) {
            pass.boundary?.let { id ->
                visit(id) { round.links.linkOf(kind, id)?.let { gone(kind, it, resuming = true) } }
            }
        }
        val server = if (pass.page < firstPage + 2) listed(kind) else emptyList()
        if (pass.page == firstPage) {
            val byId = server.associateBy { it.id }
            for (organizer in server.sortedBy { it.id }) {
                if (!afterPosition(organizer.id)) continue
                visit(organizer.id) { reconcile(kind, organizer, byId) }
            }
            nextPage()
        }
        if (pass.page == firstPage + 1) {
            val present = server.mapTo(mutableSetOf()) { it.id }
            for (link in round.links.links(kind).sortedBy { it.mealieId }) {
                if (link.mealieId in present || !afterPosition(link.mealieId)) continue
                visit(link.mealieId) {
                    // Keep the confirmed list result if the detail and scope checks need another portion.
                    checkpoint(boundary = link.mealieId)
                    gone(kind, link)
                }
            }
            nextPage()
        }

        pass.boundary?.let { boundary ->
            // Old checkpoints recorded only the code and id, so they can't prove which version was refused.
            if (!boundary.startsWith('{')) {
                checkpoint(position = boundary.substringAfter(':'))
            } else {
                val refusal = MealieJson.decodeFromString<RefusedCreate>(boundary)
                visit(refusal.id) {
                    val entity = dao.get(refusal.id)?.takeIf { refusal.matches(it) && it.type == type }
                    if (entity != null && round.links.link(kind, refusal.id) == null) {
                        resolveCreate(kind, entity, refusal, AromaError.Server(refusal.code))
                    }
                }
            }
        }
        val linked = round.links.links(kind).mapTo(mutableSetOf()) { it.localId }
        for (entity in dao.all(type).sortedBy { it.id }) {
            if (entity.id in linked || !afterPosition(entity.id)) continue
            visit(entity.id) { make(kind, entity) }
        }
        nextPage()
    }

    private fun afterPosition(id: String): Boolean = pass.position?.let { id > it } ?: true

    private suspend inline fun visit(id: String, block: () -> Unit) {
        beforeOperation()
        block()
        checkpoint(position = id)
    }

    private suspend inline fun <T> request(block: () -> T): T {
        beforeOperation()
        return block()
    }

    private suspend fun beforeOperation() {
        currentCoroutineContext().ensureActive()
        if (!take()) throw PortionEnded()
    }

    private suspend fun listed(kind: MealieKind): List<Listed> {
        val page = request { round.api.organizers(kind.path()) }
        require(
            page.page == 1 && page.total == page.items.size &&
                (page.totalPages == 1 || page.total == 0 && page.totalPages == 0) &&
                (page.perPage == -1 || page.perPage >= page.total) &&
                page.next == null && page.previous == null,
        ) { "Incomplete Mealie organizer list" }
        val entries = page.items.map { readOrganizer(kind, it) }
        require(entries.map { it.id }.toSet().size == entries.size && entries.map { nameKey(it.name) }.toSet().size == entries.size) {
            "Contradictory Mealie organizer list"
        }
        val slugs = entries.mapNotNull { it.slug?.takeIf(String::isNotBlank) }
        require(slugs.toSet().size == slugs.size) { "Contradictory Mealie organizer slugs" }
        return entries
    }

    private fun readOrganizer(kind: MealieKind, json: JsonObject): Listed {
        val organizer = Listed(json)
        require(organizer.id.isNotBlank() && organizer.id == organizer.id.trim() && organizer.name.isNotBlank() && organizer.slug != null) {
            "Invalid Mealie organizer identity"
        }
        val group = connection.session.value?.groupId
        val legacyTool = kind == MealieKind.Tool && !MealieVersion.isAtLeast(round.session.serverVersion, 3, 0)
        val listedGroup = json["groupId"]
        require(legacyTool && listedGroup == null || group != null && listedGroup == JsonPrimitive(group)) {
            "Invalid Mealie organizer group"
        }
        return organizer
    }

    private suspend fun confirmScope() {
        request { connection.verifyScope() }
        val session = connection.session.value ?: throw CancellationException()
        if ((session.connectionId ?: session.catalogConnectionId) != pass.connectionId) throw CancellationException()
        require(!session.groupId.isNullOrBlank()) { "Mealie did not confirm the organizer group" }
        currentPass()
    }

    private suspend fun confirmOrganizer(kind: MealieKind, listed: Listed, allowMissing: Boolean = false): Boolean {
        val detail = orMissing { request { round.api.organizer(kind.path(), listed.id) } }
        if (detail == null) {
            require(allowMissing) { "Mealie organizer detail contradicts the list" }
        } else {
            val verified = readOrganizer(kind, detail)
            require(verified.id == listed.id && verified.name == listed.name && verified.slug == listed.slug) {
                "Mealie organizer detail contradicts the list"
            }
        }
        confirmScope()
        return detail != null
    }

    private suspend fun nextPage() = checkpoint(page = pass.page + 1, position = null)

    private suspend fun checkpoint(page: Int = pass.page, position: String? = pass.position, boundary: String? = null) {
        round.transaction {
            pass = currentPass().copy(page = page, position = position, boundary = boundary)
            round.links.saveSyncPass(pass)
        }
    }

    private suspend fun currentPass(): MealieSyncPass =
        round.links.syncPass()?.takeIf {
            it.connectionId == pass.connectionId && it.id == pass.id && it.portion == pass.portion && it.pause == null
        } ?: throw CancellationException()

    private suspend fun reconcile(kind: MealieKind, organizer: Listed, byId: Map<String, Listed>) {
        val link = round.links.linkOf(kind, organizer.id)
        if (link == null) {
            adopt(kind, organizer)
            return
        }
        val path = kind.path()
        val entity = dao.get(link.localId)?.takeIf { it.type == kind.organizerType() }
        val agreed = link.base?.let { Listed(MealieJson.parseToJsonElement(it).jsonObject).name }
        when {
            entity == null -> {
                if (confirmOrganizer(kind, organizer, allowMissing = true)) {
                    orMissing { request { round.api.deleteOrganizer(path, organizer.id) } }
                    confirmScope()
                }
                round.transaction {
                    currentPass()
                    round.links.deleteLink(kind, link.localId)
                }
            }

            entity.updatedAt != link.localVersion && entity.name != organizer.name -> {
                val renamed = request {
                    round.api.updateOrganizer(
                        path,
                        organizer.id,
                        JsonObject(organizer.json + ("name" to JsonPrimitive(entity.name))),
                    )
                }
                round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = renamed.toString())))
            }

            entity.name != organizer.name && agreed != organizer.name -> {
                if (freeLinkedName(kind, entity, organizer, byId)) rename(kind, entity, organizer)
            }

            link.localVersion != entity.updatedAt || agreed != organizer.name -> {
                round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = organizer.json.toString())))
            }
        }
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

    /** Applies linked blockers from the free end of the chain, independently of the listed cursor. */
    private suspend fun freeLinkedName(
        kind: MealieKind,
        entity: OrganizerEntity,
        organizer: Listed,
        byId: Map<String, Listed>,
    ): Boolean {
        val dependencies = mutableListOf<Pair<OrganizerEntity, Listed>>()
        val seen = mutableSetOf(entity.id)
        var wanted = organizer
        var current = entity.id
        while (true) {
            val other = dao.byKey(entity.type, nameKey(wanted.name))?.takeIf { it.id != current } ?: break
            val link = round.links.link(kind, other.id) ?: break
            if (!seen.add(other.id) || other.updatedAt != link.localVersion) return false
            wanted = byId[link.mealieId] ?: return false
            current = other.id
            dependencies += other to wanted
        }
        for ((other, destination) in dependencies.asReversed()) {
            beforeOperation()
            if (!rename(kind, other, destination)) return false
        }
        return true
    }

    /** Takes Mealie's rename and transfers recipes from an unlinked local namesake. */
    private suspend fun rename(kind: MealieKind, entity: OrganizerEntity, organizer: Listed): Boolean {
        val key = nameKey(organizer.name)
        val namesake = dao.byKey(entity.type, key)?.takeIf { it.id != entity.id }
        if (namesake != null && round.links.link(kind, namesake.id) != null) return false
        if (namesake != null) confirmOrganizer(kind, organizer)
        return round.transaction {
            currentPass()
            if (dao.get(entity.id) != entity) return@transaction false
            val other = dao.byKey(entity.type, key)?.takeIf { it.id != entity.id }
            if (other != null && other != namesake) throw PortionEnded()
            val now = round.now()
            if (other != null) {
                if (round.links.link(kind, other.id) != null) return@transaction false
                round.database.mergeOrganizers(from = other.id, into = entity.id, now)
            }
            val renamed = entity.copy(name = organizer.name.trim(), key = key, updatedAt = now)
            dao.update(renamed)
            round.rows.reindex(dao.recipeIds(entity.id))
            round.links.upsertLinks(listOf(MealieLink(kind, entity.id, organizer.id, now, organizer.json.toString())))
            true
        }
    }

    /** Deleted in Mealie: deletes it locally unless changed here since, in which case it is recreated in Mealie. */
    private suspend fun gone(kind: MealieKind, link: MealieLink, resuming: Boolean = false) {
        val detail = orMissing { request { round.api.organizer(kind.path(), link.mealieId) } }
        if (resuming && detail != null) return
        require(detail == null) { "Mealie organizer detail contradicts the list" }
        confirmScope()
        round.transaction {
            currentPass()
            if (round.links.link(kind, link.localId) != link) return@transaction
            val entity = dao.get(link.localId)
            if (entity != null && entity.updatedAt == link.localVersion) {
                val filed = dao.recipeIds(entity.id)
                dao.delete(entity.id)
                round.rows.reindex(filed)
            }
            round.links.deleteLink(kind, link.localId)
        }
    }

    /**
     * Creates [entity] in Mealie. Slugs are unique there, so on a clash ("One-Pot" vs "One Pot") it links to the
     * existing organizer and merges into its local twin, if any.
     */
    private suspend fun make(kind: MealieKind, entity: OrganizerEntity) {
        val made =
            try {
                readOrganizer(kind, request { round.api.createOrganizer(kind.path(), CreateOrganizerDto(entity.name)) })
            } catch (error: HttpException) {
                if (!refusedForGood(error)) throw error
                // The lookup may need another portion after Mealie has refused the creation.
                val refusal = RefusedCreate(error.code(), entity.id, entity.name, entity.updatedAt)
                checkpoint(boundary = MealieJson.encodeToString(RefusedCreate.serializer(), refusal))
                resolveCreate(kind, entity, refusal, error)
                return
            }
        require(nameKey(made.name) == entity.key) { "Mealie returned a different organizer after creation" }
        linkMade(kind, entity, made)
    }

    private suspend fun resolveCreate(kind: MealieKind, entity: OrganizerEntity, refusal: RefusedCreate, error: Exception) {
        val slug = slug(refusal.name)
        val key = nameKey(refusal.name)
        val trace = requestTrace.get()
        val post = trace?.last
        val matches = listed(kind).filter { (slug.isNotEmpty() && it.slug == slug) || nameKey(it.name) == key }
        if (dao.get(entity.id)?.let(refusal::matches) != true) return
        require(matches.size <= 1) { "Conflicting Mealie organizer identities" }
        val found = matches.singleOrNull()
        if (found == null) {
            checkpoint()
            trace?.last = post
            throw error
        }
        confirmOrganizer(kind, found)
        linkMade(kind, entity, found, refusal)
    }

    private suspend fun linkMade(kind: MealieKind, entity: OrganizerEntity, made: Listed, refusal: RefusedCreate? = null) {
        val target = round.links.linkOf(kind, made.id)?.localId?.takeIf { it != entity.id }
        require(target == null || refusal != null) { "Mealie returned an existing organizer after creation" }
        round.transaction {
            currentPass()
            if (refusal != null && dao.get(entity.id)?.let(refusal::matches) != true) return@transaction
            if (target == null) {
                round.links.upsertLinks(listOf(MealieLink(kind, entity.id, made.id, entity.updatedAt, made.json.toString())))
                return@transaction
            }
            require(dao.get(target)?.type == entity.type) { "Missing local organizer for the Mealie link" }
            round.database.mergeOrganizers(from = entity.id, into = target, round.now())
        }
    }

    @Serializable
    private data class RefusedCreate(
        val code: Int,
        val id: String,
        val name: String,
        val version: Long,
    ) {
        fun matches(entity: OrganizerEntity): Boolean = entity.name == name && entity.updatedAt == version
    }

    /** Raw organizer JSON, sent back whole on rename so fields Aroma doesn't know survive. */
    private class Listed(val json: JsonObject) {
        val id: String = string("id").orEmpty()
        val name: String = string("name").orEmpty()
        val slug: String? = string("slug")

        private fun string(field: String): String? = (json[field] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
