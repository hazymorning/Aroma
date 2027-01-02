package app.aroma.data.sync.mealie

import androidx.room.withTransaction
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.SyncProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import java.time.Clock

/** One run of the sync. Unless it is [full], it looks only at the recipes that changed in Mealie and misses deleted ones. */
internal class SyncRound(
    val api: MealieApi,
    val session: Session,
    val database: AromaDatabase,
    val recipes: RecipeRepository,
    val photos: PhotoStore,
    val words: SyncWords,
    val clock: Clock,
    val full: Boolean,
    val progress: MutableStateFlow<SyncProgress?>,
    /** For something that can't be synced, for instance a change this account may not make in Mealie. */
    val noteRefusal: suspend () -> Unit,
) {
    val links = database.mealie()
    val recipeDao = database.recipes()

    private var mayOrganize = true

    fun now(): Long = clock.millis()

    suspend fun <T> transaction(block: suspend () -> T): T = database.withTransaction { block() }

    /** Syncs one item. If Mealie refuses it, the others go on and the settings say so; then this is false. */
    suspend fun item(block: suspend () -> Unit): Boolean {
        val accepted = unlessRefused(block) != null
        if (!accepted) noteRefusal()
        return accepted
    }

    /** Adds a category, tag, tool or label in Mealie. Without the right to, Mealie is not asked again for each of the others. */
    suspend fun organize(create: suspend () -> JsonObject?): JsonObject? =
        unlessRefused {
            try {
                if (mayOrganize) create() else null
            } catch (error: HttpException) {
                mayOrganize = error.code() != FORBIDDEN
                throw error
            }
        }

    /** From [version] on, both sides have the same. */
    suspend fun agree(kind: MealieKind, localId: String, theirs: JsonObject, version: Long) {
        val link = MealieLink(kind, localId, theirs.id, version, theirs.toString())
        if (link != links.link(kind, localId)) links.upsertLink(link)
    }
}

/**
 * Brings everything of one [kind] together. What Mealie no longer lists goes first, which frees its name for another;
 * then come Mealie's items and last those only the phone has. What the phone deleted is deleted in Mealie, and comes
 * back to the phone if Mealie refuses.
 */
internal suspend fun <Row : Any> SyncRound.pass(
    kind: MealieKind,
    listed: List<JsonObject>,
    rows: suspend () -> List<Row>,
    row: suspend (String) -> Row?,
    id: (Row) -> String,
    adopt: suspend (JsonObject) -> Unit,
    merge: suspend (MealieLink, Row, JsonObject) -> Unit,
    create: suspend (Row) -> Unit,
    removeOnPhone: suspend (MealieLink, Row) -> Unit,
    deleteInMealie: suspend (String) -> Unit,
    restore: suspend (JsonObject) -> Unit = adopt,
    isInReach: (Row) -> Boolean = { true },
    changedAt: (Row) -> Long = { 0 },
) {
    val ids = listed.mapTo(mutableSetOf()) { it.id }
    for (link in links.links(kind).filter { it.mealieId !in ids }) {
        transaction {
            val here = row(link.localId)
            if (here != null && !isInReach(here)) return@transaction
            if (here != null) removeOnPhone(link, here)
            links.deleteLink(kind, link.localId)
        }
    }
    // First what the phone deleted, then the rest in the order it was changed there: one may have taken the name another gave up.
    val onPhone = rows().associateBy(id)
    val changes = links.links(kind).associate { link -> link.mealieId to onPhone[link.localId]?.let(changedAt) }
    for (theirs in listed.sortedBy { changes[it.id] }) {
        item {
            val link = links.linkOf(kind, theirs.id)
            val here = link?.let { row(it.localId) }
            when {
                link == null -> {
                    adopt(theirs)
                }

                here != null -> {
                    merge(link, here, theirs)
                }

                else -> {
                    // Mealie has just listed it. If it can't find it now, it belongs to another household.
                    val deleted = item { deleteInMealie(theirs.id) }
                    links.deleteLink(kind, link.localId)
                    if (!deleted) restore(theirs)
                }
            }
        }
    }
    val linked = links.links(kind).mapTo(mutableSetOf()) { it.localId }
    for (here in rows().filter { id(it) !in linked }) item { create(here) }
}

internal fun <T> pages(load: suspend (Int) -> PageDto<T>): Flow<List<T>> =
    flow {
        var page = 1
        do {
            val found = load(page)
            emit(found.items)
        } while (page++ < found.totalPages)
    }

internal suspend fun <T> orMissing(block: suspend () -> T): T? =
    try {
        block()
    } catch (error: HttpException) {
        if (error.code() == NOT_FOUND) null else throw error
    }

/** A recipe has more text than the phone's database can hold. */
internal class TooLong : Exception()

internal suspend fun <T> unlessRefused(block: suspend () -> T): T? =
    try {
        block()
    } catch (_: TooLong) {
        null
    } catch (error: HttpException) {
        if (error.isRefusal) null else throw error
    }

/**
 * Something Mealie does not accept, does not have or this account may not do. Signed out, too slow and too many requests
 * are none, as they concern every item. Mealie 2.0 fails like this at a recipe that another app renamed or made without
 * all that belongs to it, and when it deletes the favorite of another account.
 */
private val HttpException.isRefusal: Boolean
    get() =
        when (code()) {
            UNAUTHORIZED, REQUEST_TIMEOUT, TOO_MANY_REQUESTS -> false
            in CLIENT_ERRORS -> true
            SERVER_ERROR -> reason().let { reason -> ErrorsOfOneItem.any { it in reason } }
            else -> false
        }

private val ErrorsOfOneItem = listOf("NoResultFound", "StaleDataError", "ValidationError")

private fun HttpException.reason(): String = response()?.errorBody()?.string().orEmpty()

/**
 * What the phone is about to send is noted beside what both sides agreed on. If the connection breaks before Mealie
 * answers, the next run knows it for the phone's own.
 */
internal fun JsonObject.sending(fields: JsonObject): JsonObject = JsonObject(this + (SENT to fields))

internal val JsonObject.sent: JsonObject? get() = this[SENT] as? JsonObject

internal fun JsonObject.withoutSent(): JsonObject = JsonObject(this - SENT)

/** What both sides agreed on, with what the phone sent since then as far as [theirs] has it. */
internal fun JsonObject.withSentIn(theirs: JsonObject): JsonObject =
    JsonObject(withoutSent() + sent.orEmpty().filter { (field, value) -> theirs[field] == value })

private const val SENT = "sentByAroma"

internal val JsonObject.id: String get() = text("id").orEmpty()

internal val JsonObject.name: String get() = text("name").orEmpty().trim()

internal fun JsonObject.withName(name: String): JsonObject = JsonObject(this + ("name" to JsonPrimitive(name)))

internal const val UNAUTHORIZED = 401
internal const val FORBIDDEN = 403
internal const val NOT_FOUND = 404
internal const val METHOD_NOT_ALLOWED = 405
private const val REQUEST_TIMEOUT = 408
private const val TOO_MANY_REQUESTS = 429
internal const val SERVER_ERROR = 500
private val CLIENT_ERRORS = 400..499

internal const val DATE_LENGTH = 10

internal const val SECONDS_PER_MINUTE = 60

internal const val ORIGINAL_PHOTO = "original.webp"
internal const val SMALL_PHOTO = "min-original.webp"
