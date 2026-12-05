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
 * The recipes of both sides, with their photos.
 *
 * What the two last agreed on is kept with each link: Mealie's JSON of the recipe then, the phone's
 * version, and which photo was which. A part one side changed since goes to the other; a part both
 * changed alike stays; a part both changed otherwise is a conflict: the newer version wins, and the
 * other is kept beside it as a recipe of its own, so nothing is lost. Only the parts the phone changed
 * go to Mealie, and what Aroma does not know of a recipe stays in Mealie as it is.
 *
 * A recipe the phone has and Mealie does not, or the other way round, is first looked for on the other
 * side by its source or its name, so connecting twice makes nothing twice. A recipe gone from Mealie
 * counts as removed only when a whole listing misses it and Mealie says so of it once more.
 */
internal class RecipeSync(private val round: SyncRound) {
    private val api = round.api
    private val links = round.links
    private val rows = round.rows

    /** What Mealie lists of each recipe, by its id, as the listing found it. */
    private val listed = linkedMapOf<String, RecipeSummaryDto>()

    /** The user's own ratings in Mealie, by Mealie's recipe id. */
    private var ratings: Map<String, RatingDto> = emptyMap()

    /** The phone's recipes Mealie does not have yet, by source and by name, as long as none of Mealie's is found to be one of them. */
    private lateinit var unlinked: Unlinked

    suspend fun run() {
        ratings = api.ratings().ratings.associateBy { it.recipeId }
        val ids = links.unlinkedRecipes()
        unlinked = Unlinked(ids.chunked(RecipeRepository.MAX_IDS).flatMap { rows.recipesOf(it) })
        // A recipe the phone has and Mealie does not is looked for among all of Mealie's.
        val full = round.full || ids.isNotEmpty()
        list(full)
        val known = links.recipeLinks().associateBy { it.mealieId }
        // A recipe Mealie makes for an import is the import's to take, or to remove again.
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
        // A recipe Mealie listed only in part before is read whole, whether it changed or not.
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

    /**
     * Lists Mealie's recipes, the last changed first. A [full] listing reads them all; another stops at
     * the first it knows unchanged, as all after it are older.
     */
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

    /**
     * A recipe of Mealie's the phone has no link to: the phone's of the same source, or else of the same
     * name, is the same recipe, and the two are joined; else it comes to the phone.
     */
    private suspend fun adopt(summary: RecipeSummaryDto) {
        val server = api.recipeJson(summary.id)
        val dto = server.dto()
        val same = unlinked.take(dto.orgURL, dto.name)?.let { round.recipes.get(it) }
        if (same != null) join(same, server) else bring(UUID.randomUUID().toString(), server)
    }

    /**
     * The phone's recipes Mealie does not have, to be found by their source or name once each. Two of
     * one name from different sources are different recipes.
     */
    private class Unlinked(recipes: List<RecipeEntity>) {
        private val sources = recipes.associate { it.id to it.sourceUrl?.let(::sourceKey) }
        private val bySource =
            recipes.filter { it.sourceUrl != null }.groupBy { sourceKey(it.sourceUrl!!) }.mapValues { (_, it) ->
                it.map { r -> r.id }.toMutableList()
            }
        private val byName = recipes.groupBy { nameKey(it.name) }.mapValues { (_, it) -> it.map { r -> r.id }.toMutableList() }

        /** The id of one of the recipes of [source], or else of [name] and no other source, which is found no more after. */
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

    /** Takes Mealie's new recipe [server], made for an import, onto the phone as the recipe [id], linked to it. */
    suspend fun take(id: String, server: JsonObject) = bring(id, server)

    /** Takes Mealie's recipe [server] onto the phone as the recipe [id], linked to it. */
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

    /**
     * The phone's [local] recipe and Mealie's [server], found to be the same: each part comes from the
     * side that has it, and from the newer one where both have it otherwise. The phone then sends what it has more.
     */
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
        // Where both have a photo, each keeps its own: neither is known to be newer, and none is lost.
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
            // A photo only the phone has goes to Mealie.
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
     * Mealie's recipe [server] changed since the two last agreed, or was listed only in part before:
     * the parts it changed come to the phone, those both changed otherwise are a conflict, and what the
     * phone changed is sent after.
     */
    private suspend fun merge(link: MealieRecipeLink, server: JsonObject) {
        val row = rows.recipe(link.localId)
        val local = row?.let { round.recipes.get(it.id) }
        if (row == null || local == null) {
            // Removed on the phone, but changed in Mealie since: the phone takes it back rather than lose those changes.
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
        // The version that loses is kept beside the recipe, as a recipe of its own, in the same go as the other wins.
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

    /**
     * [version] of a recipe as one to keep beside it, named so it is told apart, with a photo of its
     * own: a copy of the phone's, or Mealie's photo of the recipe [mealiePhoto].
     */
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

    /** Whether the phone's [recipe] says all Mealie's [server] says, so nothing is left to send. */
    private fun agreed(recipe: Recipe, server: JsonObject, keeps: ServerKeeps): Boolean {
        val mealie = compared(server.dto())
        return RecipePart.entries.all { recipe.said(it, keeps, round.organizers::key) == mealie.said(it, keeps, ::mealieKey) }
    }

    /**
     * Sends what the phone changed since the two last agreed: those parts alone, and the photo. A
     * change Mealie refuses for good is kept as a recipe of its own, and the recipe takes Mealie's again.
     */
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
        // An organizer Mealie does not have yet goes with the next run, once it is made.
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
     * Notes that Mealie's recipe is now [server], as the phone sent [local]. Where Mealie keeps a part
     * otherwise than it was sent, as a name it gives one recipe only, the phone takes Mealie's, into
     * the recipe as it is now, with what the user did with it meanwhile. A change made on the phone
     * meanwhile is sent with the next run.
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

    /**
     * Sends [patch] for [link]'s recipe. A new name goes with the whole recipe, as Mealie 2.0 gives a
     * recipe the slug of a new name only so, and as one Mealie does not have yet, as it gives each name
     * to one recipe only; other parts go alone.
     */
    private suspend fun send(link: MealieRecipeLink, local: Recipe, patch: JsonObject, renamed: Boolean): JsonObject {
        if (!renamed) return api.patchRecipe(link.mealieId, patch)
        val fresh = api.recipeJson(link.mealieId)
        val name = freeName(local.name.trim(), link.mealieId)
        return api.updateRecipe(link.mealieId, JsonObject(fresh + patch + ("name" to JsonPrimitive(name))))
    }

    /** [name], or the first of "name (1)", "name (2)" … no other recipe of Mealie's has. */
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

    /** Sends the phone's photo of [local] for Mealie's [server]; the key Mealie gives it, or null where it has none now. */
    private suspend fun sendPhoto(server: JsonObject, local: Recipe): String? {
        val slug = server.text("slug").orEmpty()
        val photo = local.photo
        if (photo == null) {
            // Mealie 2.0 cannot take a photo away: the phone keeps none, and Mealie its own.
            orMissing { api.deleteImage(slug) }
            return imageKey(server.dto().image)
        }
        val file = round.photos.load(photo, PhotoSize.Full)?.takeIf { it.isFile } ?: return imageKey(server.dto().image)
        val image = MultipartBody.Part.createFormData("image", "image.jpg", file.readBytes().toRequestBody(JPEG))
        val extension = MultipartBody.Part.createFormData("extension", "jpg")
        return api.uploadImage(slug, image, extension).image
    }

    /**
     * The phone's change Mealie will not take: it is kept as a recipe of its own, and the recipe takes
     * Mealie's version again, in the same go, with what the user did with it. A change made on the
     * phone meanwhile waits for the next run.
     */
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

    /** The phone removed the recipe: so does Mealie, unless it changed there since, which brings it back to the phone. */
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
     * Takes back the recipe of [link] the phone removed, as Mealie's [server] changed since: when it
     * was cooked and planned goes with the recipe on the phone, so it comes back from Mealie too,
     * rather than going from there.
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

    /**
     * A recipe a whole listing missed: once Mealie says it has it no more, it goes from the phone too,
     * unless the phone changed it since; then it stays, and goes to Mealie anew.
     */
    private suspend fun gone(link: MealieRecipeLink) {
        if (orMissing { api.recipeJson(link.mealieId) } != null) return
        round.transaction {
            val row = rows.recipe(link.localId)
            if (row != null && row.updatedAt == link.localVersion && row.photoId == link.photoId) round.recipes.delete(row.id)
            links.deleteRecipeLink(link.localId)
        }
    }

    /**
     * Makes the phone's recipe [id] in Mealie: under its name, or the name Mealie gives it where another
     * has that name, which the phone takes too; then it is sent whole, with its photo.
     */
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
            // The name Mealie gave it, unless the user renamed it meanwhile; that name goes with the next run.
            if (madeName != current.name && current.name == local.name) {
                round.recipes.restore(current.copy(name = madeName, updatedAt = Instant.ofEpochMilli(now)), row.userUpdatedAt)
            }
            links.upsertRecipeLinks(listOf(linkOf(id, made, NOT_AGREED, imageKey(made.dto().image), null, null, false)))
        }
        links.recipeLink(id)?.let { push(it) }
    }

    /**
     * The user's rating and whether the recipe is saved, both kept per user in Mealie: what changed on
     * one side goes to the other; where both changed, the phone's stays, as Mealie does not say when.
     */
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

    /** Mealie's recipe as the phone keeps it, as the recipe [id], filed under the phone's organizers, with [photo]. */
    private fun local(dto: RecipeDto, id: String, photo: Photo?): Recipe =
        dto.toRecipe(id, round.organizers::local, photo, Instant.EPOCH, Instant.EPOCH)

    /** Mealie's recipe as it is compared: its organizers by Mealie's ids. */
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

    /** When Mealie 2.0 says the recipe was last made; newer servers keep it per household, and the timeline tells. */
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

        /** The file of a recipe's photo Mealie keeps as it was sent. */
        const val ORIGINAL = "original.webp"

        /** The phone's version of a recipe that has changes still to send: none it ever has. */
        const val NOT_AGREED = -1L

        val JPEG = "image/jpeg".toMediaType()

        /** Mealie writes a recipe never made as made at the start of 1970 or so. */
        val EarliestMade: Instant = Instant.parse("1971-01-01T00:00:00Z")
    }
}

/** Whether two of Mealie's times are the same, as Mealie writes one time otherwise in a listing than in a recipe. */
internal fun sameVersion(one: String?, other: String?): Boolean = instantOf(one) == instantOf(other)

/** A recipe's source as it compares: without scheme, "www.", query or a slash at the end. */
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

/** The slug Mealie makes of a recipe's name, as its slugify does: letters without their marks, digits and dashes. */
internal fun mealieSlug(name: String): String =
    Normalizer
        .normalize(name.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
        .replace(Regex("""\p{Mn}+"""), "")
        .replace(Regex("""[^a-z0-9]+"""), "-")
        .trim('-')
