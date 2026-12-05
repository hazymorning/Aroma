package app.aroma.data.sync.mealie

import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.data.local.RecipeEntity
import app.aroma.data.local.nameKey
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/**
 * Per-part three-way merge of recipes and photos; on conflict the newer side wins and the other is kept as a copy.
 * Unlinked recipes are first matched by source or name, so reconnecting creates no duplicates.
 */
internal class RecipeSync(private val round: SyncRound) {
    private val api = round.api
    private val links = round.links
    private val rows = round.rows

    /** Listing summaries by Mealie id. */
    private val listed = linkedMapOf<String, RecipeSummaryDto>()

    /** The user's Mealie ratings by recipe id. */
    private var ratings: Map<String, RatingDto> = emptyMap()

    /** Local recipes without a link, used up as Mealie recipes are matched to them. */
    private lateinit var unlinked: Unlinked

    suspend fun run() {
        ratings = api.ratings().ratings.associateBy { it.recipeId }
        val ids = links.unlinkedRecipes()
        unlinked = Unlinked(ids.chunked(RecipeRepository.MAX_IDS).flatMap { rows.recipesOf(it) })
        // Matching unlinked local recipes needs a full listing.
        val full = round.full || ids.isNotEmpty()
        list(full)
        val known = links.recipeLinks().associateBy { it.mealieId }
        // Recipes claimed by imports are left to them, so they aren't adopted twice.
        val now = round.now()
        val held = claimed(links.claims().filter { it.heldUntil > now }, listed.values.filter { it.id !in known }, round.session.userId)
        for (summary in listed.values) {
            currentCoroutineContext().ensureActive()
            val link = known[summary.id]
            when {
                link == null -> if (summary.id !in held) adopt(summary)
                !link.complete || !sameVersion(summary.updatedAt, link.serverVersion) -> merge(link, api.recipeJson(summary.id))
            }
        }
        // Load incomplete recipes in full, even if unchanged.
        for (link in links.recipeLinks().filter { !it.complete && it.mealieId !in listed }) {
            currentCoroutineContext().ensureActive()
            orMissing { api.recipeJson(link.mealieId) }?.let { merge(link, it) }
        }
        if (full) {
            for (link in links.recipeLinks().filter { it.mealieId !in listed }) gone(link)
        }
        for (link in links.recipeLinks()) {
            currentCoroutineContext().ensureActive()
            val row = rows.recipe(link.localId)
            when {
                row == null -> removed(link)
                row.updatedAt != link.localVersion || row.photoId != link.photoId -> push(link)
            }
        }
        for (id in links.unlinkedRecipes()) {
            currentCoroutineContext().ensureActive()
            make(id)
        }
        rate()
    }

    /** Lists by last change, newest first; unless [full], stops after the page with a known unchanged recipe. */
    private suspend fun list(full: Boolean) {
        val known = links.recipeLinks().associateBy { it.mealieId }
        var page = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            val found = api.recipes(page, PAGE_SIZE, orderBy = "updated_at", orderDirection = "desc")
            var unchanged = false
            for (summary in found.items) {
                listed[summary.id] = summary
                if (known[summary.id]?.let { sameVersion(it.serverVersion, summary.updatedAt) } == true) unchanged = true
            }
            if (found.items.size < PAGE_SIZE || page >= found.totalPages || (!full && unchanged)) return
            page++
        }
    }

    /** Joins an unlinked Mealie recipe with a local one of the same source or name, or brings it to the phone. */
    private suspend fun adopt(summary: RecipeSummaryDto) {
        val server = api.recipeJson(summary.id)
        val dto = server.dto()
        val same = unlinked.take(dto.orgURL, dto.name)?.let { round.recipes.get(it) }
        if (same != null) join(same, server) else bring(UUID.randomUUID().toString(), server)
    }

    /** Unlinked local recipes, each matchable once. Same name from different sources means different recipes. */
    private class Unlinked(recipes: List<RecipeEntity>) {
        private val sources = recipes.associate { it.id to it.sourceUrl?.let(::sourceKey) }
        private val bySource =
            recipes.filter { it.sourceUrl != null }.groupBy { sourceKey(it.sourceUrl!!) }.mapValues { (_, it) ->
                it.map { r -> r.id }.toMutableList()
            }
        private val byName = recipes.groupBy { nameKey(it.name) }.mapValues { (_, it) -> it.map { r -> r.id }.toMutableList() }

        /** Takes a match by [source], else by [name] with no conflicting source; each id matches once. */
        fun take(source: String?, name: String): String? {
            val key = source?.let(::sourceKey)
            val id =
                key?.let { bySource[it]?.firstOrNull() }
                    ?: byName[nameKey(name)]?.firstOrNull { key == null || sources[it] == null }
                    ?: return null
            bySource.values.forEach { it.remove(id) }
            byName.values.forEach { it.remove(id) }
            return id
        }
    }

    /** Saves an import's new Mealie recipe as the linked local recipe [id]. */
    suspend fun take(id: String, server: JsonObject) = bring(id, server)

    /** Saves [server] locally as recipe [id], linked. */
    private suspend fun bring(id: String, server: JsonObject) {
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
            round.recipes.restore(recipe, now)
            links.upsertRecipeLinks(listOf(linkOf(id, server, now, key, photo?.id, recipe.rating, recipe.isFavorite)))
        }
    }

    /** Merges a matched pair per part: the side that has it wins, else the newer; local extras are pushed later. */
    private suspend fun join(local: Recipe, server: JsonObject) {
        val row = rows.recipe(local.id) ?: return
        val dto = server.dto()
        val keeps = ServerKeeps.of(server)
        val mealie = compared(dto)
        val serverLocal = local(dto, local.id, null)
        val serverNewer = (instantOf(dto.updatedAt)?.toEpochMilli() ?: 0L) > row.updatedAt
        var merged = local
        for (part in RecipePart.entries) {
            if (local.said(part, keeps, round.organizers::key) == mealie.said(part, keeps, ::mealieKey)) continue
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
            if (rows.recipe(local.id)?.updatedAt != row.updatedAt) return@transaction
            round.recipes.restore(merged.copy(updatedAt = Instant.ofEpochMilli(now)), now)
            val agreed = agreed(merged, server, keeps)
            // Without a Mealie photo, leave photoId unset so the local one is pushed.
            val photoId = if (key != null) photo?.id else null
            links.upsertRecipeLinks(
                listOf(
                    linkOf(
                        local.id,
                        server,
                        if (agreed) now else NOT_AGREED,
                        key,
                        photoId,
                        serverRating,
                        rating?.isFavorite == true,
                    ),
                ),
            )
        }
    }

    /**
     * Takes Mealie's changes since the base; parts both sides changed differently are conflicts.
     * Local changes are pushed afterwards.
     */
    private suspend fun merge(link: MealieRecipeLink, server: JsonObject) {
        val row = rows.recipe(link.localId)
        val local = row?.let { round.recipes.get(it.id) }
        if (row == null || local == null) {
            // Deleted locally but changed in Mealie: restore it rather than lose those changes.
            if (!sameVersion(server.text("updatedAt"), link.serverVersion)) bringBack(link, server)
            return
        }
        val dto = server.dto()
        val keeps = ServerKeeps.of(server)
        val base = compared(link.base.json().dto())
        val mealie = compared(dto)
        val serverLocal = local(dto, local.id, null)
        val localChanged = row.updatedAt != link.localVersion
        val theirs = RecipePart.entries.filter { mealie.said(it, keeps, ::mealieKey) != base.said(it, keeps, ::mealieKey) }
        val ours =
            if (localChanged) {
                RecipePart.entries.filter {
                    local.said(it, keeps, round.organizers::key) !=
                        base.said(it, keeps, ::mealieKey)
                }
            } else {
                emptyList()
            }
        val conflicts = theirs.filter { it in ours && local.said(it, keeps, round.organizers::key) != mealie.said(it, keeps, ::mealieKey) }
        val key = imageKey(dto.image)
        val theirPhoto = key != link.photoVersion
        val ourPhoto = local.photo?.id != link.photoId
        val serverNewer = (instantOf(dto.updatedAt)?.toEpochMilli() ?: 0L) > row.updatedAt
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
            if (rows.recipe(local.id)?.updatedAt != row.updatedAt) return@transaction
            if (merged != local) round.recipes.restore(merged.copy(updatedAt = Instant.ofEpochMilli(now)), row.userUpdatedAt)
            val agreed = agreed(merged, server, keeps)
            val photoId = if (takePhoto || !ourPhoto) merged.photo?.id else link.photoId
            val version = if (agreed && photoId == merged.photo?.id) (if (merged != local) now else row.updatedAt) else NOT_AGREED
            links.upsertRecipeLinks(listOf(linkOf(local.id, server, version, key, photoId, link.rating, link.favorite)))
            beside?.let { round.recipes.add(it) }
        }
    }

    /** A renamed conflict copy of [version] with its own photo: a local copy, or Mealie's photo of [mealiePhoto]. */
    private suspend fun besideOf(version: Recipe, mealiePhoto: String? = null): Recipe {
        val photo =
            if (mealiePhoto != null) {
                round.photos.save(api.recipePhoto(mealiePhoto, ORIGINAL).use { it.bytes() })
            } else {
                version.photo?.let { round.photos.load(it, PhotoSize.Full) }?.takeIf { it.isFile }?.let { file ->
                    round.photos.save { file.inputStream() }
                }
            }
        val name = round.words.otherVersion(version.name, LocalDate.now(round.clock))
        return version.copy(id = "", name = name, photo = photo)
    }

    /** Whether [recipe] matches [server] in every part, so nothing is left to send. */
    private fun agreed(recipe: Recipe, server: JsonObject, keeps: ServerKeeps): Boolean {
        val mealie = compared(server.dto())
        return RecipePart.entries.all { recipe.said(it, keeps, round.organizers::key) == mealie.said(it, keeps, ::mealieKey) }
    }

    /** Pushes only the parts changed since the base, and the photo. A permanently refused change is kept as a copy. */
    private suspend fun push(link: MealieRecipeLink) {
        val row = rows.recipe(link.localId) ?: return
        val local = round.recipes.get(row.id) ?: return
        val base = link.base.json()
        val keeps = ServerKeeps.of(base)
        val agreedOn = compared(base.dto())
        val parts =
            RecipePart.entries
                .filter {
                    local.said(
                        it,
                        keeps,
                        round.organizers::key,
                    ) != agreedOn.said(it, keeps, ::mealieKey)
                }.toSet()
        var server = base
        // Organizers Mealie lacks are created by the next run, which resends this.
        var unsent = false
        try {
            if (parts.isNotEmpty()) {
                val patch =
                    RecipePatch(keeps, round.words::duration) { _, organizer ->
                        round.organizers.json(organizer).also {
                            if (it ==
                                null
                            ) {
                                unsent = true
                            }
                        }
                    }.build(local, base, parts)
                server = send(link, local, patch, RecipePart.Name in parts)
            }
            var photoVersion = imageKey(server.dto().image)
            if (local.photo?.id != link.photoId) {
                photoVersion = sendPhoto(server, local)
                server = api.recipeJson(link.mealieId)
            }
            settle(link, row, local, server, photoVersion, unsent)
        } catch (error: HttpException) {
            when {
                error.code() == NOT_FOUND -> gone(link)
                refusedForGood(error) -> refused(link, local)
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
        val kept = RecipePart.entries.filter { local.said(it, keeps, round.organizers::key) != mealie.said(it, keeps, ::mealieKey) }
        round.transaction {
            val fresh = rows.recipe(link.localId)
            val still = fresh != null && fresh.updatedAt == row.updatedAt && fresh.photoId == row.photoId
            var version = if (still && !unsent) row.updatedAt else NOT_AGREED
            val current = if (fresh != null && still && !unsent && kept.isNotEmpty()) round.recipes.get(fresh.id) else null
            if (fresh != null && current != null) {
                val serverLocal = local(dto, local.id, null)
                val taken = kept.fold(current) { recipe, part -> recipe.with(part, serverLocal) }
                version = round.now()
                round.recipes.restore(taken.copy(updatedAt = Instant.ofEpochMilli(version)), fresh.userUpdatedAt)
            }
            links.upsertRecipeLinks(listOf(linkOf(local.id, server, version, photoVersion, local.photo?.id, link.rating, link.favorite)))
        }
    }

    /** Renames go as a full PUT with a free name, as Mealie 2.0 updates the slug only on PUT and names are unique. */
    private suspend fun send(link: MealieRecipeLink, local: Recipe, patch: JsonObject, renamed: Boolean): JsonObject {
        if (!renamed) return api.patchRecipe(link.mealieId, patch)
        val fresh = api.recipeJson(link.mealieId)
        val name = freeName(local.name.trim(), link.mealieId)
        return api.updateRecipe(link.mealieId, JsonObject(fresh + patch + ("name" to JsonPrimitive(name))))
    }

    /** [name], or the first of "name (1)", "name (2)", … that is free in Mealie. */
    private suspend fun freeName(name: String, self: String?): String {
        var candidate = name
        var count = 0
        while (true) {
            val slug = mealieSlug(candidate)
            val other = if (slug.isEmpty()) null else orMissing { api.recipeJson(slug) }?.text("id")
            if (other == null || other == self) return candidate
            candidate = "$name (${++count})"
        }
    }

    /** Uploads or removes the photo; returns Mealie's new image key, null if none. */
    private suspend fun sendPhoto(server: JsonObject, local: Recipe): String? {
        val slug = server.text("slug").orEmpty()
        val photo = local.photo
        if (photo == null) {
            // Mealie 2.0 can't delete photos, so there it keeps its own.
            orMissing { api.deleteImage(slug) }
            return imageKey(server.dto().image)
        }
        val file = round.photos.load(photo, PhotoSize.Full)?.takeIf { it.isFile } ?: return imageKey(server.dto().image)
        val image = MultipartBody.Part.createFormData("image", "image.jpg", file.readBytes().toRequestBody(JPEG))
        val extension = MultipartBody.Part.createFormData("extension", "jpg")
        return api.uploadImage(slug, image, extension).image
    }

    /** Keeps the refused local version as a copy and resets the recipe to Mealie's, in one transaction. */
    private suspend fun refused(link: MealieRecipeLink, local: Recipe) {
        val server = orMissing { api.recipeJson(link.mealieId) } ?: return gone(link)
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
            round.recipes.restore(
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
    private suspend fun removed(link: MealieRecipeLink) {
        val server = orMissing { api.recipeJson(link.mealieId) }
        when {
            server == null -> {
                links.deleteRecipeLink(link.localId)
            }

            sameVersion(server.text("updatedAt"), link.serverVersion) -> {
                orMissing { api.deleteRecipe(link.mealieId) }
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
    private suspend fun bringBack(link: MealieRecipeLink, server: JsonObject) {
        round.transaction {
            bring(link.localId, server)
            for (kind in listOf(MealieKind.Cooked, MealieKind.Plan)) {
                links
                    .links(kind)
                    .filter { it.base?.json()?.text("recipeId") == link.mealieId }
                    .forEach { links.deleteLink(kind, it.localId) }
            }
        }
    }

    /** Missing from a full listing: once Mealie confirms with 404, deleted locally, or recreated if changed here. */
    private suspend fun gone(link: MealieRecipeLink) {
        if (orMissing { api.recipeJson(link.mealieId) } != null) return
        round.transaction {
            val row = rows.recipe(link.localId)
            if (row != null && row.updatedAt == link.localVersion && row.photoId == link.photoId) round.recipes.delete(row.id)
            links.deleteRecipeLink(link.localId)
        }
    }

    /** Creates the recipe in Mealie under a free name, which the phone adopts, then pushes it in full. */
    private suspend fun make(id: String) {
        val local = round.recipes.get(id) ?: return
        val name = freeName(local.name.trim().ifEmpty { "?" }, null)
        val slug = api.createRecipe(CreateRecipeDto(name))
        val made = api.recipeJson(slug)
        val now = round.now()
        round.transaction {
            val row = rows.recipe(id) ?: return@transaction
            val current = round.recipes.get(id) ?: return@transaction
            val madeName = made.text("name") ?: name
            // Take Mealie's name unless the user renamed it meanwhile; that rename goes with the next run.
            if (madeName != current.name && current.name == local.name) {
                round.recipes.restore(current.copy(name = madeName, updatedAt = Instant.ofEpochMilli(now)), row.userUpdatedAt)
            }
            links.upsertRecipeLinks(listOf(linkOf(id, made, NOT_AGREED, imageKey(made.dto().image), null, null, false)))
        }
        links.recipeLink(id)?.let { push(it) }
    }

    /** Syncs rating and favorite; if both sides changed, the phone wins, as Mealie has no change time. */
    private suspend fun rate() {
        for (link in links.recipeLinks()) {
            currentCoroutineContext().ensureActive()
            val row = rows.recipe(link.localId) ?: continue
            val server = ratings[link.mealieId]
            val serverRating = server?.rating?.takeIf { it > 0 }
            val serverFavorite = server?.isFavorite == true
            val ours = row.rating != link.rating || row.favorite != link.favorite
            val theirs = serverRating != link.rating || serverFavorite != link.favorite
            when {
                ours && (row.rating != serverRating || row.favorite != serverFavorite) -> {
                    api.setRating(
                        round.session.userId,
                        link.mealieId,
                        RatingUpdateDto(rating = row.rating ?: 0.0, isFavorite = row.favorite),
                    )
                    links.upsertRecipeLinks(listOf(link.copy(rating = row.rating, favorite = row.favorite)))
                }

                theirs -> {
                    round.transaction {
                        val now = round.now()
                        rows.setRating(row.id, serverRating, now)
                        rows.setFavorite(row.id, serverFavorite, now)
                        links.upsertRecipeLinks(listOf(link.copy(rating = serverRating, favorite = serverFavorite)))
                    }
                }

                ours -> {
                    links.upsertRecipeLinks(listOf(link.copy(rating = row.rating, favorite = row.favorite)))
                }
            }
        }
    }

    /** Mealie's recipe with local organizers. */
    private fun local(dto: RecipeDto, id: String, photo: Photo?): Recipe =
        dto.toRecipe(id, round.organizers::local, photo, Instant.EPOCH, Instant.EPOCH)

    /** Mealie's recipe for comparison, organizers keyed by Mealie id. */
    private fun compared(dto: RecipeDto): Recipe =
        dto.toRecipe(
            dto.id,
            { _, organizer ->
                app.aroma.core.model
                    .Organizer(organizer.id, organizer.name)
            },
            null,
            Instant.EPOCH,
            Instant.EPOCH,
        )

    private fun mealieKey(organizer: app.aroma.core.model.Organizer): String = organizer.id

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

    private fun JsonObject.dto(): RecipeDto = MealieJson.decodeFromJsonElement(RecipeDto.serializer(), this)

    private fun String.json(): JsonObject = MealieJson.parseToJsonElement(this).jsonObject

    private companion object {
        const val PAGE_SIZE = 100
        const val NOT_FOUND = 404

        /** Mealie's unscaled rendition. */
        const val ORIGINAL = "original.webp"

        /** Matches no real version, so the recipe counts as changed locally. */
        const val NOT_AGREED = -1L

        val JPEG = "image/jpeg".toMediaType()

        /** Mealie dates never-made recipes around 1970. */
        val EarliestMade: Instant = Instant.parse("1971-01-01T00:00:00Z")
    }
}

/** Compares as instants, since Mealie formats times differently in listings and recipes. */
internal fun sameVersion(one: String?, other: String?): Boolean = instantOf(one) == instantOf(other)

/** Source URL for matching: no scheme, "www.", query, fragment or trailing slash. */
internal fun sourceKey(url: String): String? =
    url
        .trim()
        .lowercase(Locale.ROOT)
        .substringAfter("://")
        .removePrefix("www.")
        .substringBefore('?')
        .substringBefore('#')
        .trimEnd('/')
        .takeIf { it.isNotEmpty() }

/** Mirrors Mealie's slugify. */
internal fun mealieSlug(name: String): String =
    Normalizer
        .normalize(name.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
        .replace(Regex("""\p{Mn}+"""), "")
        .replace(Regex("""[^a-z0-9]+"""), "-")
        .trim('-')
