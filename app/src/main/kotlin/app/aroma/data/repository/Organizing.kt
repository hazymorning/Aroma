package app.aroma.data.repository

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Organizer
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.OrganizerDao
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import app.aroma.data.local.searchRow
import app.aroma.data.local.toRecipe
import java.util.UUID

/** Finds [wanted] by id, then by name, creating missing ones; deduplicated, in order. */
internal suspend fun OrganizerDao.resolve(type: OrganizerType, wanted: List<Organizer>, now: Long): List<OrganizerEntity> {
    val resolved = mutableListOf<OrganizerEntity>()
    for (organizer in wanted) {
        val name = organizer.name.trim()
        if (name.isEmpty()) continue
        val key = nameKey(name)
        val found =
            organizer.id
                .takeUnless { organizer.isNew }
                ?.let { get(it) }
                ?.takeIf { it.type == type } ?: byKey(type, key)
        val entity = found ?: OrganizerEntity(UUID.randomUUID().toString(), type, name, key, now).also { insert(it) }
        if (resolved.none { it.id == entity.id }) resolved += entity
    }
    return resolved
}

/**
 * Refiles [from]'s recipes under [into] and deletes [from]; cookbook rules that named [from] name [into].
 * The recipes and cookbooks this changes get [now] as their time, so the sync sends them. Call within a transaction.
 */
internal suspend fun AromaDatabase.mergeOrganizers(from: String, into: String, now: Long) {
    val organizers = organizers()
    val filed = organizers.recipeIds(from)
    organizers.moveLinks(from, into)
    organizers.delete(from)
    filed.chunked(RecipeRepository.MAX_IDS).forEach { recipes().touch(it, now) }
    reindex(filed)
    val cookbooks = cookbooks()
    for (book in cookbooks.all()) {
        val rule = CookbookRules.read(book.rule) as? CookbookRule.Filed ?: continue
        if (rule.conditions.none { from in it.organizerIds }) continue
        val renamed =
            rule.conditions.map { condition ->
                condition.copy(organizerIds = condition.organizerIds.map { if (it == from) into else it }.distinct())
            }
        cookbooks.upsert(book.copy(rule = CookbookRules.write(CookbookRule.Filed(renamed)), updatedAt = now))
    }
}

/** The search index holds organizer names, so it is rebuilt after a rename, merge or delete. */
internal suspend fun AromaDatabase.reindex(recipeIds: List<String>) {
    val recipes = recipes()
    for (recipeId in recipeIds) {
        val recipe = recipes.rows(recipeId)?.toRecipe() ?: continue
        recipes.clearSearch(recipeId)
        recipes.insertSearch(searchRow(recipe))
    }
}
