package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Filing
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Organizer
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.observe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.UUID

/**
 * Cookbooks select recipes by category and tag rules. A cookbook with a Mealie rule Aroma cannot read
 * holds the members Mealie last reported.
 */
class CookbookRepository(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.cookbooks()

    fun cookbooks(): Flow<List<Cookbook>> = database.observe("cookbook") { dao.all().map { it.toCookbook() } }

    /** Each cookbook with its recipe count and, as cover, the photo of its newest recipe that has one. */
    fun covers(): Flow<List<CookbookCover>> =
        database.observe(*COVERS) {
            val books = dao.all().map { it.toCookbook() }
            val all = recipes.read(RecipeQuery(sort = RecipeSort.Newest))
            val members = dao.members().groupBy({ it.cookbookId }, { it.recipeId }).mapValues { it.value.toSet() }
            withContext(Dispatchers.Default) {
                books.map { book ->
                    val held = all.filter { book.holds(it, members[book.id].orEmpty()) }
                    CookbookCover(book, held.size, held.firstOrNull { it.photo != null }?.photo)
                }
            }
        }

    /** Ids of member-list cookbooks (unreadable Mealie rule) that hold [recipeId]. */
    fun holding(recipeId: String): Flow<Set<String>> =
        database.observe("cookbook_recipe") { dao.members().filter { it.recipeId == recipeId }.mapTo(mutableSetOf()) { it.cookbookId } }

    suspend fun get(id: String): Cookbook? = dao.get(id)?.toCookbook()

    fun cookbook(id: String): Flow<Cookbook?> = database.observe("cookbook") { dao.get(id)?.toCookbook() }

    /** Appends a new cookbook and returns its id. */
    suspend fun create(name: String, description: String, choice: FilingChoice): String {
        val id = UUID.randomUUID().toString()
        database.withTransaction {
            val rule = ruleOf(name, choice)
            dao.upsert(CookbookEntity(id, name.trim(), description.trim(), dao.nextPosition(), CookbookRules.write(rule), clock.millis()))
        }
        return id
    }

    /** A null [choice] keeps the current rule. */
    suspend fun update(id: String, name: String, description: String, choice: FilingChoice?) {
        database.withTransaction {
            val stored = dao.get(id) ?: throw AromaError.NotFound()
            val rule = choice?.let { ruleOf(name, it) }
            val changed = stored.copy(name = name.trim(), description = description.trim(), updatedAt = clock.millis())
            dao.upsert(if (rule != null) changed.copy(rule = CookbookRules.write(rule)) else changed)
            // A user rule defines the members, so the Mealie member list no longer applies.
            if (rule != null) dao.clearMembers(id)
        }
    }

    /** An empty [choice] files the cookbook under a tag named [name], created if missing. */
    private suspend fun ruleOf(name: String, choice: FilingChoice): CookbookRule.Filed {
        if (!choice.isEmpty) return choice.rule()
        val tag = database.organizers().resolve(OrganizerType.Tag, listOf(Organizer.new(name)), clock.millis()).single()
        return FilingChoice(tagIds = listOf(tag.id)).rule()
    }

    suspend fun delete(id: String) = dao.delete(id)

    private fun Cookbook.holds(recipe: RecipeSummary, members: Set<String>): Boolean =
        when (val rule = rule) {
            CookbookRule.Everything -> true
            CookbookRule.Own -> recipe.id in members
            is CookbookRule.Filed -> rule.holds(Filing(recipe.categories, recipe.tags))
        }

    private companion object {
        val COVERS = arrayOf("cookbook", "cookbook_recipe", "recipe", "recipe_organizer", "organizer")
    }
}

internal fun CookbookEntity.toCookbook() = Cookbook(id, name, description, CookbookRules.read(rule))
