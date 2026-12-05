package app.aroma.data.sync.mealie

import androidx.room.withTransaction
import app.aroma.core.model.Organizer
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.time.Clock
import java.time.LocalDate

/** The words the sync writes into Mealie and into the phone's data, in the app's language. */
interface SyncWords {
    /** A time as recipes give it, such as "1 Std. 20 Min.". */
    fun duration(seconds: Int): String

    /** The line of Mealie's timeline for a recipe [user] cooked, such as "Mara made this". */
    fun madeThis(user: String): String

    /** The name of the version of a recipe kept beside it where the phone and Mealie both changed it, with the [day]. */
    fun otherVersion(name: String, day: LocalDate): String
}

/**
 * What one run of the sync works with: the user's Mealie as [session] signed in to it, and the phone's
 * data. A [full] run reads all of Mealie's recipes, so it alone may take one Mealie no longer has
 * for removed there.
 */
internal class SyncRound(
    val api: MealieApi,
    val session: Session,
    val database: AromaDatabase,
    val recipes: RecipeRepository,
    val photos: PhotoStore,
    val words: SyncWords,
    val clock: Clock,
    val full: Boolean,
) {
    val links = database.mealie()
    val rows = database.recipes()

    /** The categories, tags and tools on both sides, as the sync of organizers left them; see [OrganizerSync]. */
    var organizers: OrganizerLinks = OrganizerLinks(emptyMap(), emptyMap())

    fun now(): Long = clock.millis()

    suspend fun <T> transaction(block: suspend () -> T): T = database.withTransaction { block() }
}

/** Which of Mealie's categories, tags and tools each of the phone's is, and back. */
internal class OrganizerLinks(
    /** Mealie's organizer, as Mealie sends it, by the phone's id. */
    private val mealie: Map<String, OrganizerDto>,
    /** The phone's organizer by its kind and Mealie's id. */
    private val local: Map<Pair<MealieKind, String>, Organizer>,
) {
    /** What tells [organizer] apart in a recipe: Mealie's id, or its name where Mealie does not have it yet. */
    fun key(organizer: Organizer): String = mealie[organizer.id]?.id ?: newOrganizerKey(organizer)

    /** Mealie's [organizer] as a recipe names it; null where Mealie does not have it. */
    fun json(organizer: Organizer): JsonObject? =
        mealie[organizer.id]?.let { MealieJson.encodeToJsonElement(OrganizerDto.serializer(), it).jsonObject }

    /** The phone's organizer for Mealie's [organizer] of [kind]; one the phone does not have is made by its name as the recipe is kept. */
    fun local(kind: MealieKind, organizer: OrganizerDto): Organizer = local[kind to organizer.id] ?: Organizer.new(organizer.name)

    /** Mealie's id of the phone's organizer [id]; null where Mealie does not have it. */
    fun mealieId(id: String): String? = mealie[id]?.id

    /**
     * The phone's id of the organizer of [kind] a cookbook's filter names by Mealie's id, slug or name
     * ([key]) as [value]; null where the phone has none.
     */
    fun find(kind: MealieKind, key: String, value: String): String? =
        local.entries
            .firstOrNull { (named, organizer) ->
                named.first == kind &&
                    when (key) {
                        "id" -> named.second == value
                        "slug" -> mealie[organizer.id]?.slug == value
                        else -> nameKey(organizer.name) == nameKey(value)
                    }
            }?.value
            ?.id

    companion object {
        suspend fun read(round: SyncRound): OrganizerLinks {
            val mealie = mutableMapOf<String, OrganizerDto>()
            val local = mutableMapOf<Pair<MealieKind, String>, Organizer>()
            val dao = round.database.organizers()
            for (kind in OrganizerKinds) {
                val entities = dao.all(kind.organizerType()).associateBy { it.id }
                for (link in round.links.links(kind)) {
                    val entity = entities[link.localId] ?: continue
                    val dto =
                        link.base?.let { MealieJson.decodeFromString(OrganizerDto.serializer(), it) }
                            ?: OrganizerDto(link.mealieId, entity.name)
                    mealie[entity.id] = dto
                    local[kind to link.mealieId] = Organizer(entity.id, entity.name)
                }
            }
            return OrganizerLinks(mealie, local)
        }
    }
}

/** The kinds of organizers, in the order the sync goes through them. */
internal val OrganizerKinds = listOf(MealieKind.Category, MealieKind.Tag, MealieKind.Tool)

internal fun MealieKind.organizerType(): OrganizerType =
    when (this) {
        MealieKind.Category -> OrganizerType.Category
        MealieKind.Tag -> OrganizerType.Tag
        else -> OrganizerType.Tool
    }

/** Where Mealie keeps organizers of this kind: "categories", "tags" or "tools". */
internal fun MealieKind.path(): String =
    when (this) {
        MealieKind.Category -> "categories"
        MealieKind.Tag -> "tags"
        else -> "tools"
    }

/** [block], a request for one thing; null where Mealie has no such thing (any more). */
internal suspend fun <T> orMissing(block: suspend () -> T): T? =
    try {
        block()
    } catch (error: HttpException) {
        if (error.code() == NOT_FOUND) null else throw error
    }

/**
 * Whether Mealie refused a change of one thing for good, so sending it again would be refused again:
 * what it takes for wrong, a recipe of another household it may not change, or, in Mealie 2.0, a
 * recipe renamed by a patch, which it cannot find any more to change.
 */
internal fun refusedForGood(error: Throwable): Boolean {
    if (error !is HttpException) return false
    return when (error.code()) {
        BAD_REQUEST, FORBIDDEN, CONFLICT, UNPROCESSABLE -> {
            true
        }

        SERVER_ERROR -> {
            error
                .response()
                ?.errorBody()
                ?.string()
                ?.contains("NoResultFound") == true
        }

        else -> {
            false
        }
    }
}

/** Whether [error] says the sign-in is no longer taken. */
internal fun signedOut(error: Throwable): Boolean = (error as? HttpException)?.code() == UNAUTHORIZED || error is AromaError.Unauthorized

private const val BAD_REQUEST = 400
private const val UNAUTHORIZED = 401
private const val FORBIDDEN = 403
private const val NOT_FOUND = 404
private const val CONFLICT = 409
private const val UNPROCESSABLE = 422
private const val SERVER_ERROR = 500
