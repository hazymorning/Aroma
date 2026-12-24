package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.OrganizerUse
import app.aroma.core.model.Organizers
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import app.aroma.data.local.observe
import app.aroma.data.local.toOrganizer
import kotlinx.coroutines.flow.Flow
import java.time.Clock

/** Two categories, or two tags, never have the same name, so renaming one to a taken name merges the two. */
class OrganizerRepository(private val database: AromaDatabase, private val clock: Clock) {
    private val dao = database.organizers()

    fun organizers(): Flow<Organizers> =
        database.observe("organizer") {
            Organizers(categories = named(OrganizerType.Category), tags = named(OrganizerType.Tag))
        }

    fun uses(kind: OrganizerKind): Flow<List<OrganizerUse>> =
        database.observe("organizer", "recipe_organizer") {
            dao.uses(kind.type).sortedByName { it.name }
        }

    suspend fun create(kind: OrganizerKind, name: String) {
        database.withTransaction { dao.resolve(kind.type, listOf(Organizer.new(name)), clock.millis()) }
    }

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
                database.recipes().reindex(dao.recipeIds(id))
            }
        }
    }

    /** The recipes filed under it stay. */
    suspend fun delete(id: String) {
        database.withTransaction {
            val filed = dao.recipeIds(id)
            dao.delete(id)
            database.recipes().reindex(filed)
        }
    }

    private suspend fun named(type: OrganizerType): List<Organizer> = dao.all(type).map { it.toOrganizer() }.sortedByName { it.name }
}

internal val OrganizerKind.type: OrganizerType
    get() =
        when (this) {
            OrganizerKind.Category -> OrganizerType.Category
            OrganizerKind.Tag -> OrganizerType.Tag
        }
