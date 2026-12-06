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
import app.aroma.data.local.searchRow
import app.aroma.data.local.toOrganizer
import app.aroma.data.local.toRecipe
import kotlinx.coroutines.flow.Flow
import java.text.Collator
import java.time.Clock

/** An organizer with the number of recipes filed under it. */
data class OrganizerUse(val organizer: Organizer, val recipes: Int)

/** Categories and tags; names are unique per kind, so renaming onto a taken name merges the two. */
class OrganizerRepository(private val database: AromaDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = database.organizers()
    private val recipes = database.recipes()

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

    /** Returns the existing organizer of that name, if any. */
    suspend fun create(kind: OrganizerKind, name: String): Organizer =
        database.withTransaction { dao.resolve(kind.type, listOf(Organizer.new(name)), clock.millis()) }.singleOrNull()?.toOrganizer()
            ?: throw AromaError.NotFound()

    /** If the name is taken within the kind, merges into that organizer, moving the recipes there. */
    suspend fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        database.withTransaction {
            val organizer = dao.get(id) ?: throw AromaError.NotFound()
            val other = dao.byKey(organizer.type, nameKey(trimmed))?.takeIf { it.id != id }
            if (other != null) {
                val filed = recipesOf(id)
                dao.merge(from = id, into = other.id)
                // Re-filing changes the recipes, so bump updatedAt for the sync to send them.
                val now = clock.millis()
                filed.chunked(RecipeRepository.MAX_IDS).forEach { recipes.touch(it, now) }
                reindex(filed)
            } else {
                dao.update(organizer.copy(name = trimmed, key = nameKey(trimmed), updatedAt = clock.millis()))
                reindex(recipesOf(id))
            }
        }
    }

    /** Unfiles its recipes; the recipes themselves stay. */
    suspend fun delete(id: String) {
        database.withTransaction {
            val filed = recipesOf(id)
            dao.delete(id)
            reindex(filed)
        }
    }

    private suspend fun recipesOf(id: String): List<String> = dao.recipesOf(id)

    /** The search index holds organizer names, so it is rebuilt after a rename or delete. */
    private suspend fun reindex(recipeIds: List<String>) {
        for (recipeId in recipeIds) {
            val recipe = recipes.rows(recipeId)?.toRecipe() ?: continue
            recipes.clearSearch(recipeId)
            recipes.insertSearch(searchRow(recipe))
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
