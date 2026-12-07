package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import app.aroma.data.local.observe
import app.aroma.data.local.toOrganizer
import kotlinx.coroutines.flow.Flow
import java.text.Collator
import java.time.Clock

/** An organizer with the number of recipes filed under it. */
data class OrganizerUse(val organizer: Organizer, val recipes: Int)

/** Categories and tags; names are unique per kind, so renaming onto a taken name merges the two. */
class OrganizerRepository(private val database: AromaDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = database.organizers()

    fun organizers(): Flow<Organizers> =
        database.observe("organizer") {
            Organizers(
                categories = sorted(dao.all(OrganizerType.Category).map { it.toOrganizer() }),
                tags = sorted(dao.all(OrganizerType.Tag).map { it.toOrganizer() }),
            )
        }

    fun uses(kind: OrganizerKind): Flow<List<OrganizerUse>> =
        database.observe("organizer", "recipe_organizer") {
            val collator = Collator.getInstance()
            dao
                .uses(kind.type)
                .map { OrganizerUse(Organizer(it.id, it.name), it.recipes) }
                .sortedWith(compareBy(collator) { it.organizer.name })
        }

    /** Returns the existing organizer of that name, if any; null for a blank name. */
    suspend fun create(kind: OrganizerKind, name: String): Organizer? {
        if (name.isBlank()) return null
        return database.withTransaction { dao.resolve(kind.type, listOf(Organizer.new(name)), clock.millis()) }.single().toOrganizer()
    }

    /** If the name is taken within the kind, merges into that organizer, moving the recipes there. */
    suspend fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        database.withTransaction {
            val organizer = dao.get(id) ?: throw AromaError.NotFound()
            val other = dao.byKey(organizer.type, nameKey(trimmed))?.takeIf { it.id != id }
            if (other != null) {
                database.mergeOrganizers(from = id, into = other.id, clock.millis())
            } else {
                dao.update(organizer.copy(name = trimmed, key = nameKey(trimmed), updatedAt = clock.millis()))
                database.reindex(dao.recipeIds(id))
            }
        }
    }

    /** Unfiles its recipes; the recipes themselves stay. */
    suspend fun delete(id: String) {
        database.withTransaction {
            val filed = dao.recipeIds(id)
            dao.delete(id)
            database.reindex(filed)
        }
    }

    private fun sorted(organizers: List<Organizer>): List<Organizer> = organizers.sortedWith(compareBy(Collator.getInstance()) { it.name })
}

internal val OrganizerKind.type: OrganizerType
    get() =
        when (this) {
            OrganizerKind.Category -> OrganizerType.Category
            OrganizerKind.Tag -> OrganizerType.Tag
        }
