package app.aroma.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Filing a recipe under categories and tags also puts it into the cookbooks that ask for them, or takes it out. */
@Serializable
sealed interface CookbookRule {
    @Serializable
    @SerialName("everything")
    data object Everything : CookbookRule

    @Serializable
    @SerialName("filed")
    data class Filed(val conditions: List<FilingCondition> = emptyList()) : CookbookRule {
        fun holds(organizers: Organizers): Boolean = conditions.all { it.holds(organizers) }

        /** Null where the cookbook asks for something that filing cannot give, such as not being under a tag. */
        fun adding(organizers: Organizers, available: Organizers): Organizers? =
            conditions.fold(organizers as Organizers?) { filed, condition -> filed?.let { condition.meetBy(it, available) } }

        fun removing(organizers: Organizers): Organizers? =
            conditions.firstOrNull { it.match != FilingCondition.Match.NoneOf && it.holds(organizers) }?.let { condition ->
                organizers.without(condition.kind) { condition.names(it) }
            }

        fun missing(known: Organizers): OrganizerKind? =
            conditions.firstOrNull { it.match != FilingCondition.Match.NoneOf && it.meetBy(Organizers(), known) == null }?.kind
    }

    /** A rule only Mealie can follow, such as one on ratings, dates or tools. The cookbook holds what Mealie last listed. */
    @Serializable
    @SerialName("own")
    data object Own : CookbookRule
}

@Serializable
data class FilingCondition(
    val kind: OrganizerKind,
    val match: Match,
    @SerialName("ids") val organizerIds: List<String>,
) {
    enum class Match { AnyOf, AllOf, NoneOf }

    fun names(organizer: Organizer): Boolean = organizer.id in organizerIds

    fun holds(organizers: Organizers): Boolean {
        val filed = organizers.of(kind)
        return when (match) {
            Match.AnyOf -> filed.any(::names)
            Match.AllOf -> organizerIds.all { id -> filed.any { it.id == id } }
            Match.NoneOf -> filed.none(::names)
        }
    }

    fun meetBy(organizers: Organizers, available: Organizers): Organizers? {
        if (holds(organizers)) return organizers
        val named = organizerIds.map { id -> available.of(kind).firstOrNull { it.id == id } }
        val wanted =
            when (match) {
                Match.AnyOf -> listOfNotNull(named.firstOrNull { it != null })
                Match.AllOf -> if (named.any { it == null }) return null else named.filterNotNull()
                Match.NoneOf -> return null
            }
        if (wanted.isEmpty()) return null
        return organizers.with(kind, wanted)
    }
}

/**
 * Any of the categories and any of the tags, one of each where both are chosen. Without a choice the cookbook holds what
 * is tagged with its own name.
 */
data class FilingChoice(val categoryIds: List<String> = emptyList(), val tagIds: List<String> = emptyList()) {
    val isEmpty: Boolean get() = categoryIds.isEmpty() && tagIds.isEmpty()

    fun rule(): CookbookRule.Filed =
        CookbookRule.Filed(
            listOfNotNull(
                categoryIds.takeIf { it.isNotEmpty() }?.let { FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, it) },
                tagIds.takeIf { it.isNotEmpty() }?.let { FilingCondition(OrganizerKind.Tag, FilingCondition.Match.AnyOf, it) },
            ),
        )

    companion object {
        /** Null for a rule made in Mealie that Aroma has no choice for. */
        fun of(rule: CookbookRule): FilingChoice? {
            if (rule !is CookbookRule.Filed || rule.conditions.isEmpty()) return null
            val byKind = rule.conditions.groupBy { it.kind }
            if (rule.conditions.any { it.match != FilingCondition.Match.AnyOf } || byKind.values.any { it.size > 1 }) return null
            return FilingChoice(
                byKind[OrganizerKind.Category]?.single()?.organizerIds.orEmpty(),
                byKind[OrganizerKind.Tag]?.single()?.organizerIds.orEmpty(),
            )
        }
    }
}
