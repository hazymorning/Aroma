package app.aroma.data.sync.mealie

import androidx.room.withTransaction
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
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
import java.util.UUID

/** Localized text the sync writes to Mealie and to local data. */
interface SyncWords {
    /** Formats a duration like "1 Std. 20 Min.". */
    fun duration(seconds: Int): String

    /** Timeline subject such as "Mara made this". */
    fun madeThis(user: String): String

    /** Name of a conflict copy of [name], dated [day]. */
    fun otherVersion(name: String, day: LocalDate): String
}

internal val Session.catalogConnectionId: String
    get() = UUID.nameUUIDFromBytes("$serverUrl\n$userId".toByteArray()).toString()

internal val Session.backupScope: String?
    get() {
        if (groupId.isNullOrBlank() || userId.isBlank()) return null
        return UUID.nameUUIDFromBytes("$catalogConnectionId\n$groupId".toByteArray()).toString()
    }

/** State of one sync run. A [full] run lists all recipes, which is required to treat a missing one as deleted. */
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

    /** Set by [OrganizerSync], which runs first. */
    var organizers: OrganizerLinks = OrganizerLinks(emptyMap(), emptyMap())

    fun now(): Long = clock.millis()

    suspend fun <T> transaction(block: suspend () -> T): T = database.withTransaction { block() }
}

/** Two-way mapping between local and Mealie organizers. */
internal class OrganizerLinks(
    /** By local id. */
    private val mealie: Map<String, OrganizerDto>,
    /** By kind and Mealie id. */
    private val local: Map<Pair<MealieKind, String>, Organizer>,
) {
    /** Comparison key: Mealie's id, or the name while Mealie doesn't have it. */
    fun key(organizer: Organizer): String = mealie[organizer.id]?.id ?: newOrganizerKey(organizer)

    /** The organizer as a Mealie recipe references it; null if Mealie doesn't have it. */
    fun json(organizer: Organizer): JsonObject? =
        mealie[organizer.id]?.let { MealieJson.encodeToJsonElement(OrganizerDto.serializer(), it).jsonObject }

    /** The local organizer; an unknown one is created by name when the recipe is saved. */
    fun local(kind: MealieKind, organizer: OrganizerDto): Organizer = local[kind to organizer.id] ?: Organizer.new(organizer.name)

    fun mealieId(id: String): String? = mealie[id]?.id

    /** Local id of the organizer a cookbook filter names by [key] ("id", "slug" or name). */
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
            for (kind in MealieOrganizerKinds) {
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

/** Organizer kinds in sync order. */
internal val MealieOrganizerKinds = listOf(MealieKind.Category, MealieKind.Tag, MealieKind.Tool)

internal fun MealieKind.organizerType(): OrganizerType =
    when (this) {
        MealieKind.Category -> OrganizerType.Category
        MealieKind.Tag -> OrganizerType.Tag
        else -> OrganizerType.Tool
    }

internal fun OrganizerKind.mealieKind(): MealieKind =
    when (this) {
        OrganizerKind.Category -> MealieKind.Category
        OrganizerKind.Tag -> MealieKind.Tag
    }

/** API path segment of this kind. */
internal fun MealieKind.path(): String =
    when (this) {
        MealieKind.Category -> "categories"
        MealieKind.Tag -> "tags"
        else -> "tools"
    }

/** Runs [block], returning null on 404. */
internal suspend fun <T> orMissing(block: suspend () -> T): T? =
    try {
        block()
    } catch (error: HttpException) {
        if (error.code() == NOT_FOUND) null else throw error
    }

/**
 * Whether a retry would be refused again: invalid data, a conflict, or, in Mealie 2.0,
 * a recipe renamed by a PATCH, which then fails with 500 NoResultFound.
 */
internal fun refusedForGood(error: Throwable): Boolean {
    if (error !is HttpException) return false
    return when (error.code()) {
        BAD_REQUEST, CONFLICT, UNPROCESSABLE -> {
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

private const val BAD_REQUEST = 400
internal const val NOT_FOUND = 404
private const val CONFLICT = 409
private const val UNPROCESSABLE = 422
internal const val SERVER_ERROR = 500

/** A link's local version that matches no real one, so the item counts as changed locally. */
internal const val NOT_AGREED = -1L

/** Length of the date part, "2026-11-24". */
internal const val DATE_LENGTH = 10

internal const val SECONDS_PER_MINUTE = 60

/** Mealie's photo in full size and scaled down. */
internal const val ORIGINAL_PHOTO = "original.webp"
internal const val SMALL_PHOTO = "min-original.webp"
