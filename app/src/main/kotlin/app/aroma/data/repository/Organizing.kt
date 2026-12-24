package app.aroma.data.repository

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Organizer
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.OrganizerDao
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import java.text.Collator
import java.util.UUID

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

/** Recipes and cookbooks move along. They count as changed, so Mealie gets the change too. */
internal suspend fun AromaDatabase.mergeOrganizers(from: String, into: String, now: Long) {
    val organizers = organizers()
    val filed = organizers.recipeIds(from)
    recipes().touchFiledUnder(from, now)
    organizers.moveLinks(from, into)
    organizers.delete(from)
    recipes().reindex(filed)
    val cookbooks = cookbooks()
    for (book in cookbooks.all()) {
        val rule = book.rule as? CookbookRule.Filed ?: continue
        if (rule.conditions.none { from in it.organizerIds }) continue
        val renamed =
            rule.conditions.map { condition ->
                condition.copy(organizerIds = condition.organizerIds.map { if (it == from) into else it }.distinct())
            }
        cookbooks.upsert(book.copy(rule = CookbookRule.Filed(renamed), updatedAt = now))
    }
}

internal inline fun <T> List<T>.sortedByName(crossinline name: (T) -> String): List<T> =
    sortedWith(compareBy(Collator.getInstance()) { name(it) })
