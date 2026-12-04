package app.aroma.data.repository

import app.aroma.core.model.Organizer
import app.aroma.data.local.OrganizerDao
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.nameKey
import java.util.UUID

/**
 * [wanted] as organizers of [type] that are there: one just named is made, unless there is one of
 * that name already, which is taken; one that is gone meanwhile is made again. Each once, in order.
 */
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
