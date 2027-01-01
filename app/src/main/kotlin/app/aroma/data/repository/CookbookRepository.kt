package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.SavedCover
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.RecipeQueries
import app.aroma.data.local.observe
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.util.UUID

class CookbookRepository(private val database: AromaDatabase, private val clock: Clock) {
    private val dao = database.cookbooks()
    private val recipes = database.recipes()
    private val organizers = database.organizers()

    fun cookbooks(): Flow<List<Cookbook>> = database.observe("cookbook") { dao.all().map { it.toCookbook() } }

    fun covers(): Flow<List<CookbookCover>> =
        database.observe(*COVERS) {
            dao.all().map { row ->
                val book = row.toCookbook()
                val found = photosOf(RecipeQuery(cookbook = book.id), book.rule)
                CookbookCover(book, found.size, found.onCover())
            }
        }

    fun savedCover(): Flow<SavedCover> =
        database.observe(*COVERS) {
            val found = photosOf(RecipeQuery(favoritesOnly = true))
            SavedCover(found.size, found.onCover())
        }

    /** Of every recipe that is found, with null for one that has no photo. */
    private suspend fun photosOf(query: RecipeQuery, rule: CookbookRule? = null): List<String?> =
        recipes.findPhotos(RecipeQueries.of(query, rule, "r.photoId")).map { it.photoId }

    private fun List<String?>.onCover(): List<Photo> = filterNotNull().take(PHOTOS_ON_COVER).map(::Photo)

    fun holding(recipeId: String): Flow<Set<String>> = database.observe("cookbook_recipe") { dao.holding(recipeId).toSet() }

    suspend fun get(id: String): Cookbook? = dao.get(id)?.toCookbook()

    fun cookbook(id: String): Flow<Cookbook?> = database.observe("cookbook") { dao.get(id)?.toCookbook() }

    suspend fun create(name: String, description: String, choice: FilingChoice): String {
        val id = UUID.randomUUID().toString()
        database.withTransaction {
            val rule = ruleOf(name, choice)
            dao.upsert(CookbookEntity(id, name.trim(), description.trim(), dao.nextPosition(), rule, clock.millis()))
        }
        return id
    }

    suspend fun update(id: String, name: String, description: String, choice: FilingChoice?) {
        database.withTransaction {
            val stored = dao.get(id) ?: throw AromaError.NotFound()
            val rule = choice?.let { ruleOf(name, it) }
            val changed = stored.copy(name = name.trim(), description = description.trim(), updatedAt = clock.millis())
            dao.upsert(if (rule != null) changed.copy(rule = rule) else changed)
            // From now on the rule decides, not the list Mealie sent.
            if (rule != null) dao.clearMembers(id)
        }
    }

    /**
     * Without a [choice] the cookbook holds what is tagged with its name. A category or tag deleted since does not count,
     * or nothing could ever be filed into the cookbook again.
     */
    private suspend fun ruleOf(name: String, choice: FilingChoice): CookbookRule.Filed {
        val there =
            FilingChoice(choice.categoryIds.filter { organizers.get(it) != null }, choice.tagIds.filter { organizers.get(it) != null })
        if (!there.isEmpty) return there.rule()
        val tag = organizers.resolve(OrganizerType.Tag, listOf(Organizer.new(name)), clock.millis()).single()
        return FilingChoice(tagIds = listOf(tag.id)).rule()
    }

    suspend fun delete(id: String) = dao.delete(id)

    private companion object {
        const val PHOTOS_ON_COVER = 3
        val COVERS = arrayOf("cookbook", "cookbook_recipe", "recipe", "recipe_organizer", "organizer")
    }
}

private fun CookbookEntity.toCookbook() = Cookbook(id, name, description, rule)
