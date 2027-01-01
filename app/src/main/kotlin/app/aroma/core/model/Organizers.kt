package app.aroma.core.model

import kotlinx.serialization.Serializable

/** A new one has no id until it is saved, or until one of that name turns up. */
@Serializable
data class Organizer(val id: String, val name: String) {
    val isNew: Boolean get() = id.isEmpty()

    fun sameAs(other: Organizer): Boolean =
        if (isNew || other.isNew) name.trim().equals(other.name.trim(), ignoreCase = true) else id == other.id

    companion object {
        fun new(name: String) = Organizer(id = "", name = name.trim())
    }
}

/** With one called [name], unless that is blank or there is one already. */
fun List<Organizer>.with(name: String): List<Organizer> {
    val new = Organizer.new(name)
    return if (new.name.isEmpty()) this else this + (listOf(new) without this)
}

/** Takes over what was added and removed [from] one list [to] the other. What has changed here since stays. */
fun List<Organizer>.adopt(from: List<Organizer>, to: List<Organizer>): List<Organizer> =
    (this without (from without to)) + (to without from without this)

private infix fun List<Organizer>.without(others: List<Organizer>): List<Organizer> = filter { others.none(it::sameAs) }

data class OrganizerUse(val id: String, val name: String, val recipes: Int)

enum class OrganizerKind { Category, Tag }

data class Organizers(val categories: List<Organizer> = emptyList(), val tags: List<Organizer> = emptyList()) {
    val meals: Set<Meal> get() = Meal.entries.filterTo(mutableSetOf()) { meal -> (categories + tags).any(meal::matches) }

    fun of(kind: OrganizerKind): List<Organizer> =
        when (kind) {
            OrganizerKind.Category -> categories
            OrganizerKind.Tag -> tags
        }

    fun with(kind: OrganizerKind, added: List<Organizer>): Organizers = change(kind) { now -> now + (added without now) }

    fun without(kind: OrganizerKind, leaves: (Organizer) -> Boolean): Organizers = change(kind) { it.filterNot(leaves) }

    private fun change(kind: OrganizerKind, change: (List<Organizer>) -> List<Organizer>): Organizers =
        when (kind) {
            OrganizerKind.Category -> copy(categories = change(categories))
            OrganizerKind.Tag -> copy(tags = change(tags))
        }

    fun toggle(meal: Meal, available: List<Organizer>, label: String): Organizers =
        if (meal in meals) {
            Organizers(categories.filterNot(meal::matches), tags.filterNot(meal::matches))
        } else {
            copy(categories = categories + meal.categoryIn(available, label))
        }
}
