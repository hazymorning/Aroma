package app.aroma.data.sync.mealie

import app.aroma.core.format.slug
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.JpegMediaType
import app.aroma.data.JsonMediaType
import app.aroma.data.local.MAX_ROW
import app.aroma.data.local.RecipeEntity
import app.aroma.data.local.nameKey
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

internal class AmbiguousRecipeCreate : Exception()

internal const val PARALLEL_CARDS = 20

/**
 * Per-part three-way merge of recipes and photos; on conflict the newer side wins and the other is kept as a copy.
 * Unlinked recipes are first matched by source or name, so reconnecting creates no duplicates.
 */
internal class RecipeSync(private val round: SyncRound) {
    private val api = round.api
    private val links = round.links
    private val rows = round.rows
    private lateinit var take: () -> Boolean
    private lateinit var verifyScope: suspend () -> Unit

    private class PortionEnded : Exception()
    private class PhotoSourceHttpFailure(val failure: HttpException) : Exception(failure)

    private fun beforeRequest() {
        if (!take()) throw PortionEnded()
    }

    private suspend inline fun <T> request(recipeId: String? = null, call: () -> T): T {
        beforeRequest()
        val trace = requestTrace.get()
        if (recipeId == null || trace == null) return call()
        trace.recipeId = recipeId
        try {
            return call()
        } finally {
            trace.recipeId = null
        }
    }

    /** The user's Mealie ratings by recipe id. */
    private var ratings: Map<String, RatingDto> = emptyMap()

    /** Local recipes without a link, used up as Mealie recipes are matched to them. */
    private lateinit var unlinked: Unlinked

    suspend fun runPortion(
        pass: MealieSyncPass,
        take: () -> Boolean,
        verifyScope: suspend () -> Unit,
    ): MealieSyncPass {
        this.take = take
        this.verifyScope = { request { verifyScope() } }
        return try {
            when (SyncPhase.valueOf(pass.phase)) {
                SyncPhase.Catalog -> catalog(pass, take)
                SyncPhase.Incoming -> incoming(pass, take)
                SyncPhase.Missing -> missing(pass, take)
                SyncPhase.Outgoing -> outgoing(pass)
                SyncPhase.Ratings -> applyRatings(pass, take)
                else -> error("Unexpected recipe sync phase")
            }
        } catch (_: PortionEnded) {
            requireCurrent(pass)
        }
    }

    private suspend fun advance(pass: MealieSyncPass, phase: SyncPhase): MealieSyncPass =
        confirm(pass) { it.copy(phase = phase.name, position = null) }

    private suspend fun incoming(initial: MealieSyncPass, take: () -> Boolean): MealieSyncPass {
        var pass = loadRatings(initial, take) ?: return initial
        if (pass.createLocalId != null) {
            resumeCreate(pass)
            pass = requireCurrent(pass)
        }
        unlinked = Unlinked(rows.recipes(links.unlinkedRecipes()))
        val claims = links.claims().filter { it.heldUntil > round.now() }
        val held =
            if (claims.isEmpty()) {
                emptyMap()
            } else {
                val linked = links.recipeLinks().mapTo(HashSet()) { it.mealieId }
                val available = links.catalogEntries(pass.id).filter { it.id !in linked }.map { it.decode() }
                claimed(claims, available, round.session.userId)
            }
        while (true) {
            val entries = links.catalogAfter(pass.id, pass.position, PAGE_SIZE)
            if (entries.isEmpty()) return advance(pass, SyncPhase.Missing)
            val states = links.recipeLinksFor(entries.map { it.id }).associateBy { it.mealieId }
            val unchanged = entries.map { entry ->
                val link = states[entry.id] ?: return@map false
                val version = instantOf(entry.decode().updatedAt)
                link.complete && version != null && version == instantOf(link.serverVersion)
            }
            var start = 0
            while (start < entries.size) {
                var end = start
                if (unchanged[start]) {
                    while (end < entries.size && unchanged[end] && take()) end++
                    if (start == end) return pass
                    val count = end - start
                    pass = confirm(pass) {
                        it.copy(position = entries[end - 1].id, processed = it.processed + count, unchanged = it.unchanged + count)
                    }
                } else {
                    while (end < entries.size && !unchanged[end] && end - start < PARALLEL_CARDS) end++
                    pass = incomingBatch(pass, entries.subList(start, end), held.keys, states)
                    if (pass.position != entries[end - 1].id) return pass
                }
                start = end
            }
        }
    }

    internal enum class Change { Added, Updated, Unchanged }

    private fun MealieSyncPass.record(id: String, change: Change, counted: Boolean = false) = copy(
        position = id,
        processed = processed + if (counted) 0 else 1,
        saved = saved + if (change == Change.Unchanged) 0 else 1,
        added = added + if (change == Change.Added) 1 else 0,
        updated = updated + if (change == Change.Updated) 1 else 0,
        unchanged = unchanged + if (change == Change.Unchanged) 1 else 0,
    )

    private data class PendingCard(
        val entry: MealieCatalogEntry,
        val localId: String?,
        val trace: MealiePortionTrace,
        val response: Deferred<JsonObject?>?,
    )

    private suspend fun PendingCard.await(): JsonObject? =
        try {
            response?.await()
        } finally {
            requestTrace.get()?.last = trace.last
        }

    // Only reads overlap. A failed read must never advance the checkpoint past its UUID.
    private suspend fun incomingBatch(
        initial: MealieSyncPass,
        batch: List<MealieCatalogEntry>,
        held: Set<String>,
        states: Map<String, RecipeLinkState>,
    ): MealieSyncPass = supervisorScope {
        var pass = initial
        val pending = mutableListOf<PendingCard>()
        try {
            for (entry in batch) {
                if (!take()) break
                requireCurrent(pass)
                val link = states[entry.id]
                val trace = MealiePortionTrace()
                val response = if (link == null && entry.id in held) {
                    null
                } else {
                    if (!take()) break
                    async(requestTrace.asContextElement(trace), start = CoroutineStart.UNDISPATCHED) {
                        orMissing { api.recipeJson(entry.id).checkedRecipeCard(expectedId = entry.id) }
                    }
                }
                pending += PendingCard(entry, link?.localId, trace, response)
            }
            if (unlinked.empty && pending.size > 1 && pending.all { it.localId == null && it.response != null }) {
                val loaded = mutableListOf<JsonObject>()
                try {
                    for (card in pending) {
                        val server = card.await() ?: break
                        loaded += server
                    }
                } finally {
                    // Commit the contiguous prefix with one checkpoint, never holding a transaction over the network.
                    if (loaded.isNotEmpty()) {
                        pass = confirm(pass) { current ->
                            var saved = current
                            for (server in loaded) {
                                bring(UUID.randomUUID().toString(), server)
                                saved = saved.record(server.text("id")!!, Change.Added)
                            }
                            saved
                        }
                    }
                }
                if (loaded.isNotEmpty()) return@supervisorScope pass
            }
            for (card in pending) {
                val (entry, localId, _, response) = card
                currentCoroutineContext().ensureActive()
                requireCurrent(pass)
                val confirmed: suspend (Change) -> Unit = { change ->
                    pass = confirm(pass) { it.record(entry.id, change) }
                }
                if (response == null) {
                    pass = confirm(pass) { it.copy(position = entry.id, deferred = it.deferred + 1) }
                    continue
                }
                val server = card.await()
                requireCurrent(pass)
                when {
                    server == null -> pass = confirm(pass) {
                        links.upsertCatalog(listOf(entry.copy(missing = true)))
                        it.copy(position = entry.id, processed = it.processed + 1)
                    }
                    localId == null -> adopt(server, confirmed)
                    else -> merge(localId, server, confirmed)
                }
                if (pass.position != entry.id) break
            }
            pass
        } finally {
            pending.forEach { it.response?.cancel() }
        }
    }

    private suspend fun missing(initial: MealieSyncPass, take: () -> Boolean): MealieSyncPass {
        var pass = loadRatings(initial, take) ?: return initial
        var candidates = links.missingCatalogLinks(pass.id, pass.position, PAGE_SIZE, pass.full)
        if (candidates.isEmpty()) return advance(pass, SyncPhase.Outgoing)
        var refreshUnlinked = true
        while (candidates.isNotEmpty()) {
            for (candidate in candidates) {
                if (!take()) return pass
                currentCoroutineContext().ensureActive()
                requireCurrent(pass)
                val localId = candidate.localId
                val server = orMissing { readCard(candidate.mealieId) }
                if (localId != null) refreshUnlinked = true
                if (server == null) {
                    if (pass.full && localId != null) verifyScope()
                    pass = confirm(pass) {
                        if (pass.full && localId != null && !links.catalogContains(it.id, candidate.mealieId)) {
                            links.recipeLink(localId)?.let { current -> removeMissing(current) }
                        }
                        it.copy(position = candidate.mealieId)
                    }
                } else {
                    val confirmed: suspend (Change) -> Unit = { change ->
                        pass = confirm(pass) { it.record(candidate.mealieId, change, counted = true) }
                    }
                    if (localId == null) {
                        if (refreshUnlinked) unlinked = Unlinked(rows.recipes(links.unlinkedRecipes()))
                        adopt(server, confirmed)
                        refreshUnlinked = pass.position != candidate.mealieId
                    } else {
                        merge(localId, server, confirmed)
                    }
                }
                if (pass.position != candidate.mealieId) break
            }
            candidates = links.missingCatalogLinks(pass.id, pass.position, PAGE_SIZE, pass.full)
        }
        return advance(pass, SyncPhase.Outgoing)
    }

    private fun MealieCatalogEntry.decode(): RecipeSummaryDto =
        MealieJson.decodeFromString(RecipeSummaryDto.serializer(), summary)

    private suspend fun readCard(id: String): JsonObject =
        request { api.recipeJson(id) }.checkedRecipeCard(expectedId = id)

    private suspend fun outgoing(initial: MealieSyncPass): MealieSyncPass {
        var pass = initial
        if (pass.createLocalId != null) {
            resumeCreate(pass)
            pass = requireCurrent(pass)
        }
        while (true) {
            val ids = links.outgoingRecipesAfter(pass.position, PAGE_SIZE)
            if (ids.isEmpty()) return advance(pass, SyncPhase.Ratings)
            for (id in ids) {
                if (!take()) return pass
                currentCoroutineContext().ensureActive()
                requireCurrent(pass)
                when {
                    links.recipeLink(id) == null -> make(id, pass)
                    rows.recipe(id) == null -> removed(id)
                    else -> push(id, pass)
                }
                pass = confirm(pass) { it.copy(position = id, boundary = it.boundary.withoutSearch(NAME_SEARCH)) }
            }
        }
    }

    private suspend fun loadRatings(pass: MealieSyncPass, take: () -> Boolean): MealieSyncPass? {
        val snapshot = pass.ratingsJson
        if (snapshot != null) {
            // Older passes serialized an empty list as an empty object.
            ratings =
                if (snapshot == "{}") emptyMap()
                else MealieJson.decodeFromString(RatingsDto.serializer(), snapshot).ratings.associateBy { it.recipeId }
            return pass
        }
        if (!take()) return null
        val response = api.ratings()
        ratings = response.ratings.associateBy { it.recipeId }
        val json = MealieJson.encodeToString(RatingsDto.serializer(), response)
        // Refresh large snapshots next portion rather than making the checkpoint unreadable on Android.
        if (json.toByteArray().size > MAX_ROW) return pass
        return confirm(pass) { it.copy(ratingsJson = json) }
    }

    private suspend fun applyRatings(initial: MealieSyncPass, take: () -> Boolean): MealieSyncPass {
        var pass = loadRatings(initial, take) ?: return initial
        while (true) {
            val batch = links.recipeLinksAfter(pass.position, PAGE_SIZE)
            if (batch.isEmpty()) return advance(pass, SyncPhase.History)
            val local = rows.recipes(batch.map { it.localId }).associateBy { it.id }
            for (link in batch) {
                if (!take()) return pass
                currentCoroutineContext().ensureActive()
                requireCurrent(pass)
                pass = rate(link, local[link.localId], pass)
            }
        }
    }

    private suspend fun catalog(initial: MealieSyncPass, take: () -> Boolean): MealieSyncPass {
        var pass = initial
        if (!pass.full && pass.page == 1 && pass.listed == 0 && links.unlinkedRecipes().isNotEmpty()) {
            pass = confirm(pass) { it.copy(full = true) }
        }
        val byId = pass.full && round.session.serverVersion == "3.33.0"
        val known = if (pass.full) emptyMap() else links.recipeLinks().associateBy { it.mealieId }
        if (!byId && pass.page > 1) {
            if (!take()) return pass
            if (numberedPage(pass.page - 1).boundary() != pass.boundary) {
                pass = confirm(pass) {
                    links.clearCatalog()
                    it.copy(page = 1, boundary = null, listed = 0, estimated = null)
                }
            }
        }
        while (pass.phase == SyncPhase.Catalog.name && take()) {
            currentCoroutineContext().ensureActive()
            var after = pass.position
            val page =
                if (byId) {
                    api.recipes(
                        page = 1,
                        perPage = PAGE_SIZE,
                        orderBy = "id",
                        orderDirection = "asc",
                        queryFilter = after?.let { "id > \"$it\"" },
                    )
                } else {
                    numberedPage(pass.page)
                }
            require(page.items.size <= PAGE_SIZE)
            val entries = page.items.map { item ->
                val id = UUID.fromString(item.id).toString()
                require(id == item.id)
                if (byId) {
                    require(id > after.orEmpty())
                    after = id
                }
                val summary = RecipeSummaryDto(
                    id = id,
                    slug = item.slug,
                    name = item.name,
                    orgURL = item.orgURL,
                    userId = item.userId,
                    createdAt = item.createdAt,
                    updatedAt = item.updatedAt,
                )
                MealieCatalogEntry(pass.id, id, MealieJson.encodeToString(RecipeSummaryDto.serializer(), summary))
            }
            val done =
                if (byId) {
                    entries.isEmpty()
                } else {
                    entries.size < PAGE_SIZE || pass.page >= page.totalPages ||
                        page.items.any { item ->
                            instantOf(item.updatedAt) != null &&
                                known[item.id]?.let { sameVersion(it.serverVersion, item.updatedAt) } == true
                        }
                }
            pass = confirm(pass) { current ->
                if (entries.isNotEmpty()) links.upsertCatalog(entries)
                if (done && current.full) {
                    links.unbindUnconfirmed()
                    round.session.backupScope?.let { links.activateRecipeLinks(current.id, it) }
                    links.clearStagedRecipeLinks()
                }
                current.copy(
                    phase = if (done) SyncPhase.Incoming.name else SyncPhase.Catalog.name,
                    page = if (byId) current.page else current.page + 1,
                    position = if (done) null else after,
                    boundary = if (byId) null else page.boundary(),
                    listed = links.catalogCount(current.id),
                    estimated = current.estimated ?: page.total,
                )
            }
        }
        return pass
    }

    private suspend fun numberedPage(page: Int) =
        api.recipes(page, PAGE_SIZE, orderBy = "updated_at", orderDirection = "desc")

    // A legacy boundary with only the last row will differ and restart the catalog once.
    private fun RecipePageDto.boundary(): String =
        JsonObject(
            mapOf(
                "perPage" to JsonPrimitive(perPage),
                "total" to JsonPrimitive(total),
                "totalPages" to JsonPrimitive(totalPages),
                "items" to JsonArray(items.map { JsonArray(listOf(JsonPrimitive(it.id), JsonPrimitive(it.updatedAt))) }),
            ),
        ).toString()

    private suspend fun confirm(pass: MealieSyncPass, block: suspend (MealieSyncPass) -> MealieSyncPass): MealieSyncPass =
        round.transaction {
            block(requireCurrent(pass)).also { links.saveSyncPass(it) }
        }

    private suspend fun requireCurrent(pass: MealieSyncPass): MealieSyncPass {
        val current = links.syncPass()
        if (current?.id != pass.id || current.portion != pass.portion || current.pause == SyncPause.Manual.name) {
            throw CancellationException()
        }
        return current
    }

    /** Joins an unlinked Mealie recipe with a local one of the same source or name, or brings it to the phone. */
    private suspend fun adopt(server: JsonObject, confirmed: suspend (Change) -> Unit) {
        val dto = server.dto()
        val same = unlinked.take(dto)?.let { round.recipes.get(it) }
        if (same != null) join(same, server, confirmed) else bring(UUID.randomUUID().toString(), server, confirmed)
    }

    /** Unlinked local recipes, each matchable once. Same name from different sources means different recipes. */
    private inner class Unlinked(recipes: List<RecipeEntity>) {
        val empty = recipes.isEmpty()
        private val byName = recipes.groupBy { nameKey(it.name) }
        private val bySource = recipes.groupBy { it.sourceUrl?.let(::sourceKey) }
        private val used = mutableSetOf<String>()
        private var uniqueSources: Set<String>? = null

        suspend fun take(card: RecipeDto): String? {
            val key = card.orgURL?.let(::sourceKey)
            val names = byName[nameKey(card.name)].orEmpty()
            val exact = names.filter { it.sourceUrl?.let(::sourceKey) == key }
            val match = when {
                exact.size > 1 -> {
                    val created = instantOf(card.createdAt)?.toEpochMilli() ?: return null
                    exact.singleOrNull { it.createdAt == created }
                }
                exact.isNotEmpty() -> exact.singleOrNull()
                names.isNotEmpty() -> names.singleOrNull { key == null || it.sourceUrl == null }
                key != null -> renamed(key)
                else -> null
            }
            return match?.id?.takeIf(used::add)
        }

        // Only an ordinary first connection can infer a rename from a one-to-one source.
        private suspend fun renamed(key: String): RecipeEntity? {
            val row = bySource[key]?.singleOrNull() ?: return null
            if (row.id in used || links.restored(row.id, row.updatedAt)) return null
            if (uniqueSources == null) {
                val pass = links.syncPass() ?: return null
                if (!pass.full) return null
                val counts = mutableMapOf<String, Int>()
                var after: String? = null
                while (true) {
                    val page = links.catalogAfter(pass.id, after, PAGE_SIZE)
                    if (page.isEmpty()) break
                    for (item in page) {
                        val url = item.decode().orgURL?.let(::sourceKey) ?: continue
                        counts[url] = (counts[url] ?: 0) + 1
                    }
                    after = page.last().id
                }
                uniqueSources = counts.filterValues { it == 1 }.keys
            }
            return row.takeIf { key in uniqueSources.orEmpty() }
        }
    }

    /** Saves [server] locally as recipe [id], linked, also for an import's new Mealie recipe. */
    suspend fun bring(id: String, server: JsonObject, confirmed: suspend (Change) -> Unit = {}) {
        val dto = server.dto()
        val key = imageKey(dto.image)
        val photo = key?.let { Photo(UUID.randomUUID().toString()) }
        val rating = ratings[dto.id]
        val now = round.now()
        val recipe =
            local(dto, id, photo).copy(
                rating = rating?.rating?.takeIf { it > 0 },
                isFavorite = rating?.isFavorite == true,
                lastCooked = lastMade(dto),
                createdAt = instantOf(dto.createdAt ?: dto.dateAdded) ?: Instant.ofEpochMilli(now),
                updatedAt = Instant.ofEpochMilli(now),
            )
        round.transaction {
            round.recipes.write(recipe, now)
            links.upsertRecipeLinks(listOf(linkOf(id, server, now, key, photo?.id, recipe.rating, recipe.isFavorite)))
            confirmed(Change.Added)
        }
    }

    /** Merges a matched pair per part: the side that has it wins, else the newer; local extras are pushed later. */
    private suspend fun join(local: Recipe, server: JsonObject, confirmed: suspend (Change) -> Unit) {
        val row = rows.recipe(local.id) ?: return
        if (row.updatedAt != local.updatedAt.toEpochMilli()) return
        val dto = server.dto()
        val keeps = ServerKeeps.of(server)
        val mealie = compared(dto)
        val serverLocal = local(dto, local.id, null)
        val serverNewer = (instantOf(dto.updatedAt)?.toEpochMilli() ?: 0L) > row.updatedAt
        var merged = local
        for (part in RecipePart.entries) {
            if (local.said(part, keeps, round.organizers::key) == mealie.said(part, keeps, Organizer::id)) continue
            val takeMealie =
                when {
                    local.saysNothing(part) -> true
                    mealie.saysNothing(part) -> false
                    else -> serverNewer
                }
            if (takeMealie) merged = merged.with(part, serverLocal)
        }
        val key = imageKey(dto.image)
        // If both have a photo, each side keeps its own; neither is known to be newer.
        val takePhoto = key != null && local.photo == null
        val photo = if (takePhoto) Photo(UUID.randomUUID().toString()) else local.photo
        val rating = ratings[dto.id]
        val serverRating = rating?.rating?.takeIf { it > 0 }
        merged =
            merged.copy(
                photo = photo,
                rating = local.rating ?: serverRating,
                isFavorite = local.isFavorite || rating?.isFavorite == true,
                lastCooked = listOfNotNull(local.lastCooked, lastMade(dto)).maxOrNull(),
            )
        val now = round.now()
        round.transaction {
            val fresh = rows.recipe(local.id)?.takeIf { it.updatedAt == row.updatedAt } ?: return@transaction
            val current = round.recipes.get(fresh.id) ?: return@transaction
            val joined = if (fresh.userUpdatedAt != row.userUpdatedAt || current != local) merged.withUserFields(current) else merged
            round.recipes.write(joined.copy(updatedAt = Instant.ofEpochMilli(now)), fresh.userUpdatedAt)
            val restored = links.restored(local.id, row.updatedAt)
            if (restored) links.protectRestored(local.id)
            val agreed = agreed(joined, server, keeps)
            // Without a Mealie photo, leave photoId unset so the local one is pushed.
            val photoId = if (key != null) photo?.id else null
            links.upsertRecipeLinks(
                listOf(
                    linkOf(
                        local.id,
                        server,
                        if (agreed || restored) now else NOT_AGREED,
                        key,
                        photoId,
                        serverRating,
                        rating?.isFavorite == true,
                    ),
                ),
            )
            confirmed(if (joined == current) Change.Unchanged else Change.Updated)
        }
    }

    /**
     * Takes Mealie's changes since the base; parts both sides changed differently are conflicts.
     * Local changes are pushed afterwards.
     */
    private suspend fun merge(localId: String, server: JsonObject, confirmed: suspend (Change) -> Unit) {
        val link = links.recipeLink(localId) ?: return
        val row = rows.recipe(localId)
        val local = row?.let { round.recipes.get(it.id) }
        if (row == null || local == null) {
            // Deleted locally but changed in Mealie: restore it rather than lose those changes.
            round.transaction {
                if (rows.recipe(localId) != null) return@transaction
                if (!sameVersion(server.text("updatedAt"), link.serverVersion)) {
                    bringBack(link, server, confirmed)
                } else {
                    confirmed(Change.Unchanged)
                }
            }
            return
        }
        val dto = server.dto()
        val keeps = ServerKeeps.of(server)
        val base = link.base.takeIf { it.isNotEmpty() }?.let { compared(it.json().dto()) }
        val mealie = compared(dto)
        val serverLocal = local(dto, local.id, null)
        val localChanged = row.updatedAt != link.localVersion
        val theirs = RecipePart.entries.filter {
            base == null || mealie.said(it, keeps, Organizer::id) != base.said(it, keeps, Organizer::id)
        }
        val ours =
            if (localChanged) {
                RecipePart.entries.filter {
                    base == null || local.said(it, keeps, round.organizers::key) != base.said(it, keeps, Organizer::id)
                }
            } else {
                emptyList()
            }
        val conflicts =
            theirs.filter { it in ours && local.said(it, keeps, round.organizers::key) != mealie.said(it, keeps, Organizer::id) }
        val key = imageKey(dto.image)
        val theirPhoto = key != link.photoVersion
        val ourPhoto = local.photo?.id != link.photoId
        val serverNewer = base == null || (instantOf(dto.updatedAt)?.toEpochMilli() ?: 0L) > row.updatedAt
        var merged: Recipe = local
        for (part in theirs) {
            if (part !in conflicts || serverNewer) merged = merged.with(part, serverLocal)
        }
        val takePhoto = theirPhoto && (!ourPhoto || serverNewer)
        if (takePhoto) merged = merged.copy(photo = key?.let { Photo(UUID.randomUUID().toString()) })
        merged = merged.copy(lastCooked = listOfNotNull(local.lastCooked, lastMade(dto)).maxOrNull())
        val conflict = conflicts.isNotEmpty() || (theirPhoto && ourPhoto)
        // The losing version is kept as a copy, in the same transaction as the merge.
        val beside =
            when {
                !conflict -> null
                serverNewer -> besideOf(local)
                else -> besideOf(serverLocal.copy(rating = local.rating, isFavorite = local.isFavorite), mealiePhoto = key?.let { dto.id })
            }
        val now = round.now()
        round.transaction {
            val fresh = rows.recipe(local.id)?.takeIf { it.updatedAt == row.updatedAt } ?: return@transaction
            val current = round.recipes.get(fresh.id) ?: return@transaction
            val taken = if (fresh.userUpdatedAt != row.userUpdatedAt || current != local) merged.withUserFields(current) else merged
            val changed = taken != current
            val restored = localChanged && links.restored(local.id, fresh.updatedAt)
            if (changed) {
                round.recipes.write(taken.copy(updatedAt = Instant.ofEpochMilli(now)), fresh.userUpdatedAt)
                if (restored) links.protectRestored(local.id)
            }
            val agreed = agreed(taken, server, keeps)
            val photoId = if (takePhoto || !ourPhoto) taken.photo?.id else link.photoId
            val version = if (agreed && photoId == taken.photo?.id) (if (changed) now else fresh.updatedAt) else NOT_AGREED
            links.upsertRecipeLinks(listOf(linkOf(local.id, server, version, key, photoId, link.rating, link.favorite)))
            beside?.let {
                val copy = round.recipes.add(it)
                if (base == null || restored) links.protectRestored(copy)
            }
            confirmed(if (changed || beside != null) Change.Updated else Change.Unchanged)
        }
    }

    private fun Recipe.withUserFields(from: Recipe): Recipe =
        copy(rating = from.rating, isFavorite = from.isFavorite, lastCooked = from.lastCooked)

    /** A renamed conflict copy of [version] with its own photo: a local copy, or Mealie's photo of [mealiePhoto]. */
    private suspend fun besideOf(version: Recipe, mealiePhoto: String? = null): Recipe {
        val photo = when {
            mealiePhoto != null ->
                round.photos.save(request { api.recipePhoto(mealiePhoto, ORIGINAL_PHOTO) }.use { it.bytes() })
                    ?: throw AromaError.PhotoUnreadable()

            version.photo != null -> {
                val file = round.photos.requireFull(version.photo, ::beforeRequest)
                round.photos.save { file.inputStream() } ?: throw AromaError.PhotoUnreadable()
            }

            else -> null
        }
        val name = round.words.otherVersion(version.name, LocalDate.now(round.clock))
        return version.copy(id = "", name = name, photo = photo)
    }

    /** Whether [recipe] matches [server] in every part, so nothing is left to send. */
    private fun agreed(recipe: Recipe, server: JsonObject, keeps: ServerKeeps): Boolean {
        val mealie = compared(server.dto())
        return RecipePart.entries.all { recipe.said(it, keeps, round.organizers::key) == mealie.said(it, keeps, Organizer::id) }
    }

    /** Pushes only the parts changed since the base, and the photo. A permanently refused change is kept as a copy. */
    private suspend fun push(localId: String, pass: MealieSyncPass) {
        val link = links.recipeLink(localId) ?: return
        val row = rows.recipe(localId) ?: return
        val local = round.recipes.get(row.id) ?: return
        val base = if (link.base.isEmpty()) {
            val latest = orMissing { readCard(link.mealieId) } ?: return gone(localId, pass)
            if (!sameVersion(latest.text("updatedAt"), link.serverVersion) || instantOf(link.serverVersion) == null) {
                merge(localId, latest) {}
                return
            }
            latest
        } else {
            link.base.json()
        }
        val keeps = ServerKeeps.of(base)
        val agreedOn = compared(base.dto())
        val parts =
            RecipePart.entries
                .filter {
                    local.said(
                        it,
                        keeps,
                        round.organizers::key,
                    ) != agreedOn.said(it, keeps, Organizer::id)
                }.toSet()
        var server = base
        // Organizers Mealie lacks are created by the next run, which resends this.
        var unsent = false
        try {
            if (parts.isNotEmpty()) {
                val patch =
                    RecipePatch(keeps, round.words::duration) { _, organizer ->
                        round.organizers.json(organizer).also { if (it == null) unsent = true }
                    }.build(local, base, parts)
                server = send(link, local, patch, RecipePart.Name in parts, pass)
            }
            var photoVersion = imageKey(server.dto().image)
            if (local.photo?.id != link.photoId) {
                photoVersion = sendPhoto(server, local)
                server = readCard(link.mealieId)
            }
            settle(link, row, local, server, photoVersion, unsent)
        } catch (error: PhotoSourceHttpFailure) {
            throw error.failure
        } catch (error: HttpException) {
            when {
                error.code() == NOT_FOUND -> gone(link.localId, pass)
                refusedForGood(error) -> refused(link, local, pass)
                else -> throw error
            }
        }
    }

    /**
     * Records [server] as the new base. Parts Mealie stored differently, e.g. a deduplicated name, are taken
     * locally unless the recipe changed meanwhile.
     */
    private suspend fun settle(
        link: MealieRecipeLink,
        row: RecipeEntity,
        local: Recipe,
        server: JsonObject,
        photoVersion: String?,
        unsent: Boolean,
    ) {
        val dto = server.dto()
        val keeps = ServerKeeps.of(server)
        val mealie = compared(dto)
        val kept = RecipePart.entries.filter { local.said(it, keeps, round.organizers::key) != mealie.said(it, keeps, Organizer::id) }
        round.transaction {
            val fresh = rows.recipe(link.localId)
            val still = fresh != null && fresh.updatedAt == row.updatedAt && fresh.photoId == row.photoId
            var version = if (still && !unsent) row.updatedAt else NOT_AGREED
            val current = if (fresh != null && still && !unsent && kept.isNotEmpty()) round.recipes.get(fresh.id) else null
            if (fresh != null && current != null) {
                val serverLocal = local(dto, local.id, null)
                val taken = kept.fold(current) { recipe, part -> recipe.with(part, serverLocal) }
                version = round.now()
                round.recipes.write(taken.copy(updatedAt = Instant.ofEpochMilli(version)), fresh.userUpdatedAt)
            }
            links.upsertRecipeLinks(listOf(linkOf(local.id, server, version, photoVersion, local.photo?.id, link.rating, link.favorite)))
        }
    }

    /** Renames go as a full PUT with a free name, as Mealie 2.0 updates the slug only on PUT and names are unique. */
    private suspend fun send(
        link: MealieRecipeLink,
        local: Recipe,
        patch: JsonObject,
        renamed: Boolean,
        pass: MealieSyncPass,
    ): JsonObject {
        if (!renamed) return request { api.patchRecipe(link.mealieId, patch) }.checkedRecipeCard(expectedId = link.mealieId)
        val fresh = readCard(link.mealieId)
        val name = freeName(local.name.trim(), link.mealieId, local.id, pass)
        val body = JsonObject(fresh + patch + ("name" to JsonPrimitive(name)))
        return request { api.updateRecipe(link.mealieId, body) }.checkedRecipeCard(expectedId = link.mealieId)
    }

    /** [name], or the first of "name (1)", "name (2)", … that is free in Mealie. */
    private suspend fun freeName(name: String, self: String?, localId: String, pass: MealieSyncPass): String {
        val saved =
            pass.boundary?.takeIf { it.startsWith(NAME_SEARCH) }?.removePrefix(NAME_SEARCH)
                ?.let { MealieJson.decodeFromString<NameSearch>(it) }
        val start = saved?.takeIf { it.localId == localId && it.name == name }?.suffix ?: 0
        var count = start
        try {
            while (true) {
                val candidate = if (count == 0) name else "$name ($count)"
                val slug = slug(candidate)
                val other = if (slug.isEmpty()) null else orMissing { request { api.recipeJson(slug) }.checkedRecipeCard() }?.text("id")
                if (other == null || other == self) return candidate
                count++
            }
        } finally {
            if (count > start) {
                confirm(pass) { it.copy(boundary = NAME_SEARCH + MealieJson.encodeToString(NameSearch(localId, name, count))) }
            }
        }
    }

    @Serializable
    private data class NameSearch(val localId: String, val name: String, val suffix: Int)

    private fun String?.withoutSearch(prefix: String): String? = this?.takeUnless { it.startsWith(prefix) }

    /** Uploads or removes the photo; returns Mealie's new image key, null if none. */
    private suspend fun sendPhoto(server: JsonObject, local: Recipe): String? {
        val slug = server.text("slug").orEmpty()
        val recipeId = server.text("id")
        val photo = local.photo
        if (photo == null) {
            // Mealie 2.0 can't delete photos, so there it keeps its own.
            orMissing { request(recipeId) { api.deleteImage(slug) } }
            return imageKey(server.dto().image)
        }
        val file = try {
            round.photos.requireFull(photo, ::beforeRequest)
        } catch (error: HttpException) {
            // The source photo's failure says nothing about the target recipe.
            throw PhotoSourceHttpFailure(error)
        }
        val image = MultipartBody.Part.createFormData("image", "image.jpg", file.readBytes().toRequestBody(JpegMediaType))
        val extension = MultipartBody.Part.createFormData("extension", "jpg")
        return request(recipeId) { api.uploadImage(slug, image, extension) }.image
    }

    /** Keeps the refused local version as a copy and resets the recipe to Mealie's, in one transaction. */
    private suspend fun refused(link: MealieRecipeLink, local: Recipe, pass: MealieSyncPass) {
        val server = orMissing { readCard(link.mealieId) } ?: return gone(link.localId, pass)
        val beside = besideOf(local)
        val now = round.now()
        val dto = server.dto()
        val key = imageKey(dto.image)
        val photo =
            if (key ==
                link.photoVersion
            ) {
                local.photo?.takeIf { link.photoId == it.id }
            } else {
                key?.let { Photo(UUID.randomUUID().toString()) }
            }
        round.transaction {
            val fresh = rows.recipe(local.id)?.takeIf { it.updatedAt == local.updatedAt.toEpochMilli() } ?: return@transaction
            val current = round.recipes.get(fresh.id) ?: return@transaction
            round.recipes.write(
                local(dto, local.id, photo).copy(
                    rating = current.rating,
                    isFavorite = current.isFavorite,
                    lastCooked = current.lastCooked,
                    createdAt = current.createdAt,
                    updatedAt = Instant.ofEpochMilli(now),
                ),
                fresh.userUpdatedAt,
            )
            links.upsertRecipeLinks(listOf(linkOf(local.id, server, now, key, photo?.id, link.rating, link.favorite)))
            round.recipes.add(beside)
        }
    }

    /** Deleted locally: deletes it in Mealie, unless it changed there since; then it is restored locally. */
    private suspend fun removed(localId: String) {
        val link = links.recipeLink(localId) ?: return
        val server = orMissing { readCard(link.mealieId) }
        when {
            server == null -> {
                verifyScope()
                links.deleteRecipeLink(link.localId)
            }

            sameVersion(server.text("updatedAt"), link.serverVersion) -> {
                if (orMissing { request { api.deleteRecipe(link.mealieId) } } == null) verifyScope()
                links.deleteRecipeLink(link.localId)
            }

            else -> {
                bringBack(link, server)
            }
        }
    }

    /**
     * Restores a locally deleted recipe. Its cooked and plan links are dropped, so those entries come back from Mealie
     * instead of being deleted there.
     */
    private suspend fun bringBack(link: MealieRecipeLink, server: JsonObject, confirmed: suspend (Change) -> Unit = {}) {
        round.transaction {
            bring(link.localId, server)
            for (kind in listOf(MealieKind.Cooked, MealieKind.Plan)) {
                links
                    .links(kind)
                    .filter { it.base?.json()?.text("recipeId") == link.mealieId }
                    .forEach { links.deleteLink(kind, it.localId) }
            }
            confirmed(Change.Added)
        }
    }

    /** Rechecks an outgoing 404 before removing a missing link. */
    private suspend fun gone(localId: String, pass: MealieSyncPass) {
        val link = links.recipeLink(localId) ?: return
        if (orMissing { readCard(link.mealieId) } != null) return
        verifyScope()
        round.transaction {
            requireCurrent(pass)
            if (!links.catalogContains(pass.id, link.mealieId)) removeMissing(link)
        }
    }

    private suspend fun removeMissing(link: MealieRecipeLink) {
        val row = rows.recipe(link.localId)
        if (row != null &&
            row.updatedAt == link.localVersion && row.photoId == link.photoId &&
            row.rating == link.rating && row.favorite == link.favorite && !links.hasUnsentCooking(row.id)
        ) {
            round.recipes.delete(row.id)
        }
        links.deleteRecipeLink(link.localId)
    }

    /** Creates the recipe in Mealie under a free name, which the phone adopts, then pushes it in full. */
    private suspend fun make(id: String, pass: MealieSyncPass) {
        val local = round.recipes.get(id) ?: return
        val name = freeName(local.name.trim().ifEmpty { "?" }, null, id, pass)
        val since = creationWatermark()
        val body = MealieJson.encodeToString(CreateRecipeDto.serializer(), CreateRecipeDto(name)).toRequestBody(JsonMediaType)
        val pending =
            round.transaction {
                val current = requireCurrent(pass)
                if (current.createLocalId != null) throw AmbiguousRecipeCreate()
                // Reserve the POST before saving an intent that recovery will treat as sent.
                beforeRequest()
                current.copy(
                    createLocalId = id,
                    createName = name,
                    createSince = since,
                    boundary = current.boundary.withoutSearch(NAME_SEARCH),
                ).also { links.saveSyncPass(it) }
            }
        val slug =
            try {
                api.createRecipe(Once(body))
            } catch (error: HttpException) {
                val code = error.code()
                // A rejected request did not create a recipe. Timeouts and server errors can hide a completed write.
                if (code in 400..499 && code != 408 && code != 499) {
                    round.transaction { clearCreate(pending) }
                }
                throw error
            }
        val made = request { api.recipeJson(slug) }.checkedRecipeCard(expectedSlug = slug)
        finishCreate(id, made, pending, local.name)
        push(id, pass)
    }

    /** Uses Mealie's clock so a phone clock ahead of the server cannot hide a completed create. */
    private suspend fun creationWatermark(): Long {
        val latest = request { api.recipes(1, 1, orderBy = "created_at", orderDirection = "desc") }.items.firstOrNull()
            ?: return Long.MIN_VALUE
        return instantOf(latest.createdAt)?.toEpochMilli() ?: Long.MAX_VALUE
    }

    /** Recover before ordinary name matching can adopt the result or make another recipe. */
    private suspend fun resumeCreate(pass: MealieSyncPass) {
        val pending = requireCurrent(pass)
        val id = pending.createLocalId ?: return
        val name = pending.createName ?: throw AmbiguousRecipeCreate()
        val since = pending.createSince ?: throw AmbiguousRecipeCreate()
        try {
            val candidate = findCreated(pending, name, since)
            val made = orMissing { readCard(candidate.id) } ?: throw AmbiguousRecipeCreate()
            if (made.text("name") != name ||
                made.text("userId") != round.session.userId ||
                !sameVersion(made.text("createdAt"), candidate.createdAt)
            ) {
                throw AmbiguousRecipeCreate()
            }
            finishCreate(id, made, pending)
        } catch (_: PortionEnded) {
            // Mealie offers no stable snapshot for carrying a partial search into another portion.
            throw AmbiguousRecipeCreate()
        }
    }

    private suspend fun findCreated(pass: MealieSyncPass, name: String, since: Long): RecipeSummaryDto {
        val numbered = Regex("""${Regex.escape(name)} \(\d+\)""")
        var candidate: RecipeSummaryDto? = null
        var page = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            val found = request { api.recipes(page, PAGE_SIZE, orderBy = "created_at", orderDirection = "desc") }
            requireCurrent(pass)
            if (found.items.isEmpty() || found.totalPages < page) throw AmbiguousRecipeCreate()
            for (item in found.items) {
                if (item.name != name && !numbered.matches(item.name)) continue
                val created = instantOf(item.createdAt)?.toEpochMilli()
                if (created != null && created <= since) continue
                if (item.userId != null && item.userId != round.session.userId) continue
                if (links.recipeLinkOf(item.id) != null) continue
                if (item.name != name || created == null || item.userId == null || candidate != null) throw AmbiguousRecipeCreate()
                candidate = item
            }
            val oldest = instantOf(found.items.last().createdAt)?.toEpochMilli()
            if (page >= found.totalPages || (oldest != null && oldest <= since)) break
            page++
        }
        return candidate ?: throw AmbiguousRecipeCreate()
    }

    private suspend fun finishCreate(id: String, made: JsonObject, pending: MealieSyncPass, originalName: String? = null) {
        round.transaction {
            clearCreate(pending)
            val dto = made.dto()
            val serverLink = links.recipeLinkOf(dto.id)
            if (serverLink != null && serverLink.localId != id) throw AmbiguousRecipeCreate()
            if (originalName != null) {
                val row = rows.recipe(id)
                val current = round.recipes.get(id)
                val madeName = made.text("name")
                // Only a live POST knows whether the local name changed while the request was in flight.
                if (row != null && current != null && madeName != null && madeName != current.name && current.name == originalName) {
                    round.recipes.write(current.copy(name = madeName, updatedAt = Instant.ofEpochMilli(round.now())), row.userUpdatedAt)
                }
            }
            links.upsertRecipeLinks(listOf(linkOf(id, made, NOT_AGREED, imageKey(dto.image), null, null, false)))
        }
    }

    private suspend fun clearCreate(pending: MealieSyncPass) {
        val pass = requireCurrent(pending)
        if (pass.createLocalId != pending.createLocalId || pass.createName != pending.createName || pass.createSince != pending.createSince
        ) {
            throw AmbiguousRecipeCreate()
        }
        links.saveSyncPass(pass.copy(createLocalId = null, createName = null, createSince = null))
    }

    /** Syncs rating and favorite; if both sides changed, the phone wins, as Mealie has no change time. */
    private suspend fun rate(link: RecipeLinkState, row: RecipeEntity?, pass: MealieSyncPass): MealieSyncPass {
        val server = ratings[link.mealieId]
        val serverRating = server?.rating?.takeIf { it > 0 }
        val serverFavorite = server?.isFavorite == true
        val ours = row != null && (row.rating != link.rating || row.favorite != link.favorite)
        val theirs = serverRating != link.rating || serverFavorite != link.favorite
        if (row != null && ours && (row.rating != serverRating || row.favorite != serverFavorite)) {
            request {
                api.setRating(
                    round.session.userId,
                    link.mealieId,
                    RatingUpdateDto(rating = row.rating ?: 0.0, isFavorite = row.favorite),
                )
            }
        }

        return confirm(pass) {
            if (row != null) {
                when {
                    ours -> links.setAgreedRating(link.localId, row.rating, row.favorite)
                    theirs -> {
                        val fresh = rows.recipe(row.id)
                        if (fresh != null && fresh.rating == row.rating && fresh.favorite == row.favorite) {
                            val now = round.now()
                            rows.setRating(row.id, serverRating, now)
                            rows.setFavorite(row.id, serverFavorite, now)
                            links.setAgreedRating(link.localId, serverRating, serverFavorite)
                        }
                    }
                }
            }
            it.copy(position = link.localId)
        }
    }

    /** Mealie's recipe with local organizers. */
    private fun local(dto: RecipeDto, id: String, photo: Photo?): Recipe =
        dto.toRecipe(id, round.organizers::local, photo, Instant.EPOCH, Instant.EPOCH)

    /** Mealie's recipe for comparison, organizers keyed by Mealie id. */
    private fun compared(dto: RecipeDto): Recipe =
        dto.toRecipe(dto.id, { _, organizer -> Organizer(organizer.id, organizer.name) }, null, Instant.EPOCH, Instant.EPOCH)

    /** Only Mealie 2.0 has this per recipe; newer servers keep it per household, so [HistorySync] covers them. */
    private fun lastMade(dto: RecipeDto): Instant? = instantOf(dto.lastMade)?.takeIf { it.isAfter(EarliestMade) }

    private fun linkOf(
        localId: String,
        server: JsonObject,
        localVersion: Long,
        photoVersion: String?,
        photoId: String?,
        rating: Double?,
        favorite: Boolean,
    ) = MealieRecipeLink(
        localId = localId,
        mealieId = server.text("id").orEmpty(),
        slug = server.text("slug").orEmpty(),
        serverVersion = server.text("updatedAt"),
        localVersion = localVersion,
        base = server.toString(),
        complete = true,
        photoVersion = photoVersion,
        photoId = photoId,
        rating = rating,
        favorite = favorite,
    )

    private companion object {
        const val NAME_SEARCH = "name-search:"
        const val PAGE_SIZE = 100
    }
}

internal fun JsonObject.checkedRecipeCard(expectedId: String? = null, expectedSlug: String? = null): JsonObject = apply {
    require(toString().toByteArray().size <= MAX_ROW)
    val id = text("id")
    require(id != null && UUID.fromString(id).toString() == id && (expectedId == null || id == expectedId))
    require((this["slug"] as? JsonPrimitive)?.isString == true && (this["name"] as? JsonPrimitive)?.isString == true)
    require(expectedSlug == null || text("slug") == expectedSlug)
    require(this["recipeIngredient"] is JsonArray && this["recipeInstructions"] is JsonArray)
    dto()
}

private fun JsonObject.dto(): RecipeDto = MealieJson.decodeFromJsonElement(RecipeDto.serializer(), this)

/** Compares as instants, since Mealie formats times differently in listings and recipes. */
internal fun sameVersion(one: String?, other: String?): Boolean = instantOf(one) == instantOf(other)

/** Paths, query strings and fragments can all identify different recipes on one site. */
internal fun sourceKey(url: String): String? {
    val address = url.trim().substringAfter("://")
    val host = address.takeWhile { it !in "/?#" }
    if (host.isEmpty()) return null
    return host.lowercase(Locale.ROOT).removePrefix("www.") + address.drop(host.length).trimEnd('/')
}
