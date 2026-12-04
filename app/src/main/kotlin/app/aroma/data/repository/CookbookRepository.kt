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
 * The cookbooks. One the user makes gathers its recipes by their categories and tags, or by a tag of
 * its own; one made in Mealie may have a rule Aroma cannot read, and holds the recipes Mealie last
 * said it does.
 */
class CookbookRepository(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.cookbooks()

    /** The cookbooks in their order, again whenever they change. */
    fun cookbooks(): Flow<List<Cookbook>> = database.observe("cookbook") { dao.all().map { it.toCookbook() } }

    /** The cookbooks, each with how many recipes it holds and the photo of its newest one with a photo. */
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

    /** The cookbooks of a rule Aroma cannot read that hold the recipe [recipeId], by id. */
    fun holding(recipeId: String): Flow<Set<String>> =
        database.observe("cookbook_recipe") { dao.members().filter { it.recipeId == recipeId }.mapTo(mutableSetOf()) { it.cookbookId } }

    suspend fun get(id: String): Cookbook? = dao.get(id)?.toCookbook()

    /** The cookbook [id], again whenever it changes; null once there is none. */
    fun cookbook(id: String): Flow<Cookbook?> = database.observe("cookbook") { dao.get(id)?.toCookbook() }

    /** Makes a cookbook called [name], at the end of the others, holding what [choice] says; its id. */
    suspend fun create(name: String, description: String, choice: FilingChoice): String {
        val id = UUID.randomUUID().toString()
        database.withTransaction {
            val rule = ruleOf(name, choice)
            dao.upsert(CookbookEntity(id, name.trim(), description.trim(), dao.nextPosition(), CookbookRules.write(rule), clock.millis()))
        }
        return id
    }

    /**
     * Gives the cookbook [id] another [name] and [description], and where [choice] is given, holds what
     * it says from now on; without it, the cookbook keeps its rule.
     */
    suspend fun update(id: String, name: String, description: String, choice: FilingChoice?) {
        database.withTransaction {
            val stored = dao.get(id) ?: throw AromaError.NotFound()
            val rule = choice?.let { ruleOf(name, it) }
            val changed = stored.copy(name = name.trim(), description = description.trim(), updatedAt = clock.millis())
            dao.upsert(if (rule != null) changed.copy(rule = CookbookRules.write(rule)) else changed)
            // A rule of the user's says itself which recipes the cookbook holds.
            if (rule != null) dao.clearMembers(id)
        }
    }

    /** The rule [choice] makes for a cookbook called [name]: without a choice, a tag of that name, made where there is none. */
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
