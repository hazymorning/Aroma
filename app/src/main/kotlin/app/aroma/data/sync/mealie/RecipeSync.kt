package app.aroma.data.sync.mealie

import app.aroma.core.format.slug
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.data.JpegMediaType
import app.aroma.data.local.ClaimKind
import app.aroma.data.local.MAX_ROW
import app.aroma.data.local.MealieClaim
import app.aroma.data.local.MealieRecipeLink
import app.aroma.data.local.NOT_AGREED
import app.aroma.data.local.RecipeHead
import app.aroma.data.local.RecipeLinkState
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Syncs recipes with their photos and ratings. What only one side changed goes to the other. If both changed the same
 * part of a recipe, the later change counts and the other version is kept beside it as a recipe of its own.
 */
internal class RecipeSync(private val round: SyncRound, private var organizers: OrganizerLinks) {
    private val api = round.api
    private val links = round.links
    private val recipeDao = round.recipeDao

    /** The phone's own recipes that Mealie may have as well, by their id there. */
    private var pairs = emptyMap<String, String>()

    private var newestMade: Instant? = null

    suspend fun run(saved: FirstDownload? = null, remember: (suspend (FirstDownload?) -> Unit)? = null) {
        links.forgetOldClaims(round.now())
        round.transaction {
            val nameless = links.recipesWithNamelessLines()
            links.nameLinkedRecipes()
            recipeDao.reindex(nameless)
            links.dropHiddenAmounts()
        }
        val known = links.recipeLinks().associateBy { it.mealieId }
        val new = links.unlinkedRecipes()
        val full = round.full || new.isNotEmpty()
        val pendingClaims = links.claims()
        val first = remember != null && full && new.isEmpty() && pendingClaims.isEmpty()
        if (first && saved != null && resume(saved, known)) {
            rate(api.ratings().ratings.associateBy { it.recipeId })
            return
        }
        if (saved != null) remember?.invoke(null)
        val listed = listed(known, full)
        if (first && known.isEmpty() && listed.size > PAGE_SIZE) {
            val ids = listed.map { it.id }.distinct().asReversed()
            // Bound the encrypted preference to about 1.5 MiB for UUIDs. Larger catalogs use the normal listing.
            if (ids.size <= 30_000 && ids.all { it.length == 36 }) {
                remember(FirstDownload(round.session.serverUrl, round.session.userId, round.now(), ids))
            }
        }
        newestMade = listed.mapNotNull { instantOf(it.createdAt) }.maxOrNull()
        val claims = claimed(pendingClaims, listed.filter { it.id !in known }, round.session.userId)
        val asked = claims.values.map { it.id }
        pairs =
            sameRecipes(
                theirs = listed.filter { it.id !in known && it.id !in claims }.map { RecipeHead(it.id, it.name, it.orgURL) },
                ours = new.filter { it.id !in asked },
            )

        // From the oldest change on: a run that is cut short leaves the newest, and those are what the next one looks for.
        val changed = listed.filter { !it.isCurrent(known) }.map { it.id }.asReversed()
        val incomplete = known.values.filter { !it.complete }.map { it.mealieId }
        var left = (changed + incomplete).distinct()
        while (left.isNotEmpty()) {
            val id = left.first()
            val unknown = left.take(AT_ONCE).takeWhile { it !in known && it !in claims }
            if (unknown.isEmpty()) round.item { takeIn(id, claims[id]) } else addNew(unknown)
            left = left.drop(unknown.size.coerceAtLeast(1))
        }
        if (full) {
            val ids = listed.mapTo(mutableSetOf()) { it.id }
            for (link in known.values.filter { it.mealieId !in ids }) round.item { deletedInMealie(link.localId) }
        }
        val ratings = api.ratings().ratings.associateBy { it.recipeId }
        for (id in links.deletedRecipes()) round.item { deletedOnPhone(id, ratings) }
        links.forgetClaimsOfDeleted()
        for (id in links.changedRecipes()) sendOrGiveWay(id)
        for (recipe in links.unlinkedRecipes()) {
            if (links.hasEmptyAddition()) break
            round.item { createInMealie(recipe.id, recipe.name) }
        }
        rate(ratings)
    }

    /** Only finish an initial import. A saved list must never be used to infer deletions or match local additions. */
    private suspend fun resume(download: FirstDownload, known: Map<String, RecipeLinkState>): Boolean {
        if (download.server != round.session.serverUrl || download.user != round.session.userId) return false
        if (round.now() - download.started !in 0L..Duration.ofHours(6).toMillis()) return false
        if (known.isEmpty() || known.values.any { !it.complete } || !download.ids.toSet().containsAll(known.keys)) return false
        if (links.deletedRecipes().isNotEmpty() || links.changedRecipes().isNotEmpty()) return false
        val remaining = download.ids.filterNot(known::containsKey)
        if (remaining.isEmpty()) return false
        for (batch in remaining.chunked(AT_ONCE)) addNew(batch)
        return true
    }

    /** Mealie's recipes, the last changed first. Unless [full], only as far as those that did not change. */
    private suspend fun listed(known: Map<String, RecipeLinkState>, full: Boolean): List<RecipeDto> =
        pages { api.recipes(it, PAGE_SIZE, orderBy = "updated_at") }
            .transformWhile { page ->
                emit(page)
                full || page.none { it.isCurrent(known) }
            }.toList()
            .flatten()

    private fun RecipeDto.isCurrent(known: Map<String, RecipeLinkState>): Boolean =
        known[id]?.let { it.complete && sameVersion(it.serverVersion, updatedAt) } == true

    /** Takes recipes that are new in Mealie. If one can't be loaded, the phone keeps those before it. */
    private suspend fun addNew(ids: List<String>) {
        val loaded = mutableListOf<suspend () -> Unit>()
        try {
            supervisorScope {
                val loading = ids.map { async { load(it)?.let { server -> taking(server) } } }
                for (taking in loading) round.item { taking.await()?.let(loaded::add) }
            }
        } finally {
            round.transaction { loaded.forEach { take -> take() } }
        }
    }

    private suspend fun taking(server: JsonObject): suspend () -> Unit {
        val here = pairs[server.id]?.let { round.recipes.get(it) }
        if (here == null || !here.isSameAs(recipeOf(server, here.id))) return { addFromMealie(UUID.randomUUID().toString(), server) }
        // Mealie also names a photo where it could not load the one of a web page.
        val photo =
            server.newPhoto()?.takeIf {
                here.photo == null ||
                    orMissing { api.recipePhoto(server.id, SMALL_PHOTO, server.photoKey) } != null
            }
        return { join(here.id, server, photo) }
    }

    private suspend fun load(mealieId: String): JsonObject? {
        val server = orMissing { api.recipeJson(mealieId) } ?: return null
        if (server.isTooLong) {
            links.setIncomplete(mealieId)
            throw TooLong()
        }
        return server
    }

    private val JsonObject.isTooLong: Boolean get() = toString().toByteArray().size > MAX_ROW

    /**
     * Takes a recipe that changed in Mealie. One that an import on this phone asked for is left to the import, and one that
     * an earlier run added gets the content it lacks since that run was cut short.
     */
    private suspend fun takeIn(mealieId: String, claim: MealieClaim?) {
        if (claim != null && claim.kind != ClaimKind.Added) return
        val server = load(mealieId) ?: return
        val link = links.recipeLinkOf(mealieId)
        if (link != null) {
            merge(link, server)
        } else if (claim != null) {
            added(claim, server)
        }
    }

    suspend fun addFromMealie(localId: String, server: JsonObject) =
        round.transaction {
            val now = round.clock.instant()
            val added = instantOf(server.text("createdAt") ?: server.text("dateAdded")) ?: now
            val recipe = read(server, localId).copy(photo = server.newPhoto(), createdAt = added, updatedAt = now)
            round.recipes.write(recipe, now.toEpochMilli())
            agree(localId, server, recipe.photo?.id)
        }

    /**
     * Connects a recipe that both sides had before. What only one of them says goes to the other, else the later change
     * counts. If both have a photo, each keeps its own.
     */
    private suspend fun join(localId: String, server: JsonObject, photoThere: Photo?) =
        round.transaction {
            val here = round.recipes.get(localId) ?: return@transaction
            val theirs = read(server, localId)
            val (joined, _) = merged(here, theirs, Recipe(id = "", name = ""), server, server.isLaterThan(here))
            val photo = here.photo ?: photoThere
            save(here, joined.copy(photo = photo), theirs)
            agree(localId, server, photo?.id?.takeIf { photoThere != null })
            links.dropHiddenAmounts()
        }

    private suspend fun merge(link: MealieRecipeLink, server: JsonObject) {
        val here = round.recipes.get(link.localId) ?: return
        val loaded = read(server, here.id)
        val agreed = agreed(link, loaded, server)
        val unchanged = here.updatedAt.toEpochMilli() == link.localVersion
        val theirs = if (unchanged) loaded.withLinesOf(here, agreed) else loaded
        val later = server.isLaterThan(here)
        val (merged, changedTwice) = merged(here, theirs, base = if (unchanged) here else agreed, server, later)
        val photoThere = server.hasNewPhoto(link)
        val photoHere = here.photo?.id != link.photoId
        val takePhoto = photoThere && (later || !photoHere)
        val photo = if (takePhoto) server.newPhoto() else here.photo
        val agreedPhoto =
            when {
                takePhoto -> photo?.id
                photoThere -> PHOTO_SENT
                else -> link.photoId
            }
        val beside =
            when {
                !changedTwice && !(photoThere && photoHere) -> null
                later -> here
                else -> theirs.copy(photo = photoOf(server), rating = here.rating, isFavorite = here.isFavorite)
            }
        val saved =
            round.transaction {
                val upToDate = recipeDao.recipe(here.id)?.updatedAt == here.updatedAt.toEpochMilli()
                if (upToDate) {
                    beside?.let { keepBeside(it, photo) }
                    save(here, merged.copy(photo = photo), theirs)
                    agree(here.id, server, agreedPhoto)
                }
                upToDate
            }
        // The cook changed it while Mealie's photo was loading.
        if (!saved) merge(link, server)
    }

    /** The recipe as both sides last agreed on it, with what the phone sent since then and Mealie has by now. */
    private fun agreed(link: MealieRecipeLink, theirs: Recipe, server: JsonObject): Recipe {
        val base = link.base.json()
        val agreed = recipeOf(base, link.localId)
        val sent = recipeOf(JsonObject(base + (base.sent ?: return agreed)), link.localId)
        return agreed.with(RecipePart.entries - differing(theirs, sent, server).toSet(), sent)
    }

    /**
     * [here] with what differs between [theirs] and [base], and whether both sides changed one part differently since. Such
     * a part is only taken if Mealie's is [later].
     */
    private fun merged(
        here: Recipe,
        theirs: Recipe,
        base: Recipe,
        server: JsonObject,
        later: Boolean,
    ): Pair<Recipe, Boolean> {
        val changedThere = differing(here, theirs, server) intersect differing(theirs, base, server)
        val changedTwice = changedThere intersect differing(here, base, server)
        val taken = if (later) changedThere else changedThere - changedTwice
        return here.with(taken, theirs) to changedTwice.isNotEmpty()
    }

    private suspend fun sendOrGiveWay(localId: String) {
        val accepted = round.item { orMissing { send(localId) } ?: deletedInMealie(localId) }
        if (!accepted) round.item { giveWay(localId) }
    }

    /**
     * Sends what the phone changed. The recipe is loaded again first, unless it was just made: someone may have changed it
     * since the run began, and what its lines name can be put together with another or deleted in Mealie without a new
     * version of the recipe. After an update Mealie may also store more of it than when both sides agreed.
     */
    private suspend fun send(localId: String) {
        val link = links.recipeLink(localId)?.takeIf { it.complete } ?: return
        val here = round.recipes.get(localId) ?: return
        val base = link.base.json().withoutSent()
        var server = if (links.claim(localId) != null) base else api.recipeJson(link.mealieId)
        if (!sameVersion(server.text("updatedAt"), link.serverVersion)) {
            merge(link, server)
            return send(localId)
        }
        val parts = differing(here, recipeOf(base, localId), server)
        if (parts.isNotEmpty()) {
            val renamed = RecipePart.Name in parts
            val patch = RecipePatch(here, base, server, organizers, round.words).of(parts)
            val changes = if (renamed) patch.withName(freeName(patch.name, server.id)) else patch
            val noted = base.sending(changes)
            if (!noted.isTooLong) links.upsertRecipeLink(link.copy(base = "$noted"))
            // Mealie 2.0 gives a recipe the address that goes with its name only if it gets the whole recipe.
            server = if (renamed) api.updateRecipe(server.id, JsonObject(server + changes)) else api.patchRecipe(server.id, changes)
        }
        settle(here, server, link.photoId)
        if (here.photo?.id != link.photoId) {
            links.recipeLink(localId)?.let { links.upsertRecipeLink(it.copy(photoVersion = PHOTO_SENT, photoId = PHOTO_SENT)) }
            sendPhoto(server.text("slug").orEmpty(), here.photo)
            settle(here, api.recipeJson(link.mealieId), here.photo?.id)
        }
    }

    /** Where Mealie stores what was [sent] differently, the phone follows, except for what the cook changed meanwhile. */
    private suspend fun settle(sent: Recipe, server: JsonObject, photoId: String?) =
        round.transaction {
            round.recipes.get(sent.id)?.let { here ->
                val theirs = read(server, sent.id)
                val (settled, _) = merged(here, theirs, base = sent, server, later = false)
                save(here, settled, theirs)
            }
            agree(sent.id, server, photoId)
        }

    /** [name], with a number if another recipe in Mealie has it. */
    private suspend fun freeName(name: String, mealieId: String): String =
        (sequenceOf(name) + generateSequence(1) { it + 1 }.map { "$name ($it)" }).first { candidate ->
            val taken = slug(candidate).ifEmpty { null }?.let { orMissing { api.recipeJson(it) } }
            taken == null || taken.id == mealieId
        }

    /** Mealie 2.0 can't delete a photo and keeps it. If Mealie does not take a photo, each side keeps its own. */
    private suspend fun sendPhoto(slug: String, photo: Photo?) {
        if (photo == null) {
            unlessRefused { api.deleteImage(slug) }
            return
        }
        val file = round.photos.load(photo, PhotoSize.Full) ?: return
        val image = MultipartBody.Part.createFormData("image", "image.jpg", file.asRequestBody(JpegMediaType))
        round.item { api.uploadImage(slug, image, MultipartBody.Part.createFormData("extension", "jpg")) }
    }

    /**
     * Keeps what Mealie refused as a recipe of its own, unless only its categories, tags or tools differ, and goes back to
     * Mealie's version. One that is new in Mealie has no content there yet, so it is deleted there again and stays on the
     * phone only.
     */
    private suspend fun giveWay(localId: String) {
        val link = links.recipeLink(localId) ?: return
        if (links.claim(localId) != null) {
            unlessRefused { api.deleteRecipe(link.mealieId) } ?: return
            links.deleteClaim(localId)
            links.forgetUses(link.mealieId)
            return links.deleteRecipeLink(localId)
        }
        val server = orMissing { api.recipeJson(link.mealieId) } ?: return deletedInMealie(localId)
        round.transaction {
            val here = round.recipes.get(localId) ?: return@transaction
            val theirs = read(server, localId)
            val photo = if (server.photoKey == link.photoVersion) link.photoId?.let(::Photo) else server.newPhoto()
            val filing = setOf(RecipePart.Categories, RecipePart.Tags, RecipePart.Tools)
            if (here.photo != photo || !filing.containsAll(differing(here, theirs, server))) keepBeside(here, photo)
            save(here, here.with(RecipePart.entries, theirs).copy(photo = photo), theirs)
            agree(localId, server, photo?.id)
        }
    }

    /** Notes the recipe before Mealie is asked to make it, so a run that is cut short in between does not make it twice. */
    private suspend fun createInMealie(localId: String, name: String) {
        val claim = MealieClaim(localId, ClaimKind.Added, newestMade?.toString(), null, name, round.now(), heldUntil = Long.MAX_VALUE)
        links.upsertClaim(claim)
        added(claim, api.recipeJson(api.createRecipe(NameDto(name.trim().ifEmpty { "?" }))))
        sendOrGiveWay(localId)
    }

    /**
     * Connects a recipe that was just made in Mealie. Until the phone's content is there, it has only Mealie's sample text,
     * and [claim] says so. If the name was taken, Mealie put a number after it, and the phone does the same. What someone
     * wrote in Mealie before this run is kept beside, or if the phone deleted the recipe since, it is back with that.
     */
    private suspend fun added(claim: MealieClaim, server: JsonObject) =
        round.transaction {
            val here = round.recipes.get(claim.id)
            val made = server.recipe()
            if (here == null && !made.isAsMade) return@transaction addFromMealie(claim.id, server)
            if (here != null && here.name == claim.name && made.name != claim.name) round.recipes.update(here.copy(name = made.name))
            val theirs = read(server, claim.id)
            if (!agree(claim.id, server, photoId = null)) {
                if (!made.isAsMade) keepBeside(theirs, photo = null)
                links.upsertClaim(claim)
            }
        }

    /** Deletes in Mealie what the phone deleted. If it changed there since, or Mealie refuses, it comes back to the phone. */
    private suspend fun deletedOnPhone(localId: String, ratings: Map<String, RatingDto>) {
        val link = links.recipeLink(localId) ?: return
        val server = orMissing { api.recipeJson(link.mealieId) } ?: return links.deleteRecipeLink(localId)
        if (isAsAgreed(server, link) && deleteInMealie(link.mealieId, ratings[link.mealieId])) return links.deleteRecipeLink(localId)
        round.transaction {
            links.deleteRecipeLink(localId)
            links.forgetUses(link.mealieId)
            addFromMealie(localId, server)
        }
    }

    /** Stars give a recipe a new version in Mealie, and in 2.0 cooking does too, but its content stays the same. */
    private fun isAsAgreed(server: JsonObject, link: MealieRecipeLink): Boolean {
        if (sameVersion(server.text("updatedAt"), link.serverVersion)) return true
        val theirs = recipeOf(server, link.localId)
        return differing(theirs, agreed(link, theirs, server), server).isEmpty() && !server.hasNewPhoto(link)
    }

    /** Mealie 2.0 can't delete a favorite. If Mealie refuses, the recipe is one again. */
    private suspend fun deleteInMealie(mealieId: String, rated: RatingDto?): Boolean {
        if (rated?.isFavorite == true) setRating(mealieId, rated.rating, favorite = false)
        val deleted = round.item { orMissing { api.deleteRecipe(mealieId) } }
        if (rated?.isFavorite == true && !deleted) setRating(mealieId, rated.rating, favorite = true)
        return deleted
    }

    /**
     * Deletes a recipe that is missing in Mealie's list, after asking for it once more. If the phone changed it since, it
     * stays and is added to Mealie again, with the times it was cooked and its planned meals.
     */
    private suspend fun deletedInMealie(localId: String) {
        val link = links.recipeLink(localId) ?: return
        if (orMissing { api.recipeJson(link.mealieId) } != null) return
        round.transaction {
            val here = recipeDao.recipe(localId)
            if (here != null && here.updatedAt == link.localVersion && here.photoId == link.photoId) round.recipes.delete(localId)
            links.deleteRecipeLink(localId)
            links.forgetUses(link.mealieId)
        }
    }

    /** Mealie does not say when a rating changed, so one the phone changed counts more. */
    private suspend fun rate(ratings: Map<String, RatingDto>) {
        for (here in links.ratings()) {
            val there = ratings[here.mealieId]
            val ratingThere = there?.rating?.takeIf { it > 0 }
            val favoriteThere = there?.isFavorite == true
            val rating = if (here.rating != here.agreedRating) here.rating else ratingThere
            val favorite = if (here.favorite != here.agreedFavorite) here.favorite else favoriteThere
            if (rating == here.agreedRating && favorite == here.agreedFavorite) continue
            round.item {
                if (rating != ratingThere || favorite != favoriteThere) {
                    setRating(here.mealieId, rating, favorite)
                }
                round.transaction {
                    if (rating != here.rating) recipeDao.setRating(here.localId, rating, round.now())
                    if (favorite != here.favorite) recipeDao.setFavorite(here.localId, favorite, round.now())
                    links.setAgreedRating(here.localId, rating, favorite)
                }
            }
        }
    }

    private suspend fun setRating(mealieId: String, rating: Double?, favorite: Boolean) =
        api.setRating(round.session.userId, mealieId, RatingUpdateDto(rating ?: 0.0, favorite))

    /** Mealie's recipe for the phone. A category the phone does not have yet is added. */
    private suspend fun read(server: JsonObject, localId: String): Recipe {
        val unknown = server.recipe().organizers.filter { (_, organizer) -> organizers.local(organizer) == null }
        for ((type, organizer) in unknown) OrganizerSync(round, type).adopt(organizer.json())
        if (unknown.isNotEmpty()) organizers = OrganizerLinks.read(round.database)
        return recipeOf(server, localId)
    }

    private fun recipeOf(server: JsonObject, localId: String): Recipe = server.recipe().toRecipe(localId, organizers::local)

    private fun differing(one: Recipe, other: Recipe, server: JsonObject): List<RecipePart> =
        differing(one, other, StoredFields.of(server), ::mealieId)

    private fun Recipe.with(parts: Collection<RecipePart>, theirs: Recipe): Recipe =
        parts.fold(this) { recipe, part -> recipe.with(part, theirs, ::mealieId) }

    private fun mealieId(organizer: Organizer): String? = organizers.mealieId(organizer.id)

    /** Mealie 2.0 says in the recipe itself when it was last made. */
    private suspend fun save(here: Recipe, changed: Recipe, theirs: Recipe) {
        if (changed != here) round.recipes.update(changed)
        val cooked = theirs.lastCooked ?: return
        if (here.lastCooked?.isBefore(cooked) != false) recipeDao.setLastCooked(here.id, cooked.toEpochMilli(), round.now())
    }

    /** Keeps [version] as a recipe of its own, beside the one that now has [photo]. */
    private suspend fun keepBeside(version: Recipe, photo: Photo?) {
        val name = round.words.otherVersion(version.name, LocalDate.now(round.clock))
        val own = version.photo?.takeIf { it == photo || round.photos.load(it, PhotoSize.Full, fetch = false) != null }
        round.recipes.add(version.copy(name = name, photo = own))
    }

    /** Notes that both sides have the recipe as [server]. False if the phone's still has to be sent as it reads differently. */
    private suspend fun agree(localId: String, server: JsonObject, photoId: String?): Boolean {
        if (server.isTooLong) throw TooLong()
        val here = round.recipes.get(localId)
        val same = here != null && differing(here, recipeOf(server, localId), server).isEmpty()
        val link = links.recipeLink(localId)
        links.deleteClaim(localId)
        links.upsertRecipeLink(
            MealieRecipeLink(
                localId = localId,
                mealieId = server.id,
                slug = server.text("slug").orEmpty(),
                serverVersion = server.text("updatedAt"),
                localVersion = if (same) here.updatedAt.toEpochMilli() else NOT_AGREED,
                base = server.toString(),
                complete = true,
                photoVersion = if (photoId == PHOTO_SENT) PHOTO_SENT else server.photoKey,
                photoId = photoId,
                rating = link?.rating,
                favorite = link?.favorite == true,
            ),
        )
        return same
    }

    private suspend fun photoOf(server: JsonObject): Photo? {
        if (server.photoKey == null) return null
        return orMissing { api.recipePhoto(server.id, ORIGINAL_PHOTO, server.photoKey) }?.let { round.photos.save(it.bytes()) }
    }

    /** Loaded as soon as it is shown. */
    private fun JsonObject.newPhoto(): Photo? = photoKey?.let { Photo(UUID.randomUUID().toString()) }

    private val JsonObject.photoKey: String? get() = imageKey(text("image"))

    private fun JsonObject.hasNewPhoto(link: MealieRecipeLink): Boolean = link.photoVersion != PHOTO_SENT && photoKey != link.photoVersion

    private fun JsonObject.isLaterThan(here: Recipe): Boolean = instantOf(text("updatedAt"))?.isAfter(here.updatedAt) == true

    private fun JsonObject.recipe(): RecipeDto = MealieJson.decodeFromJsonElement(RecipeDto.serializer(), this)

    /** Nobody changed it since it was made. Mealie notes both times one right after the other. */
    private val RecipeDto.isAsMade: Boolean
        get() = instantOf(updatedAt)?.isAfter(instantOf(createdAt)?.plusSeconds(1) ?: Instant.MAX) != true

    private companion object {
        const val PAGE_SIZE = 100

        /** Loaded one at a time, the first sync of a large Mealie would take very long. */
        const val AT_ONCE = 20

        /** Noted in place of both sides' photo while the phone sends or deletes its own, until it is known to be done. */
        const val PHOTO_SENT = "on its way"
    }
}

/** Mealie writes the same time differently in its list and in the recipe. */
private fun sameVersion(one: String?, other: String?): Boolean = instantOf(one) == instantOf(other)
