package app.aroma.core.model

/** Which recipes a cookbook holds; with a [Filed] rule, filing a recipe adds it or takes it out. */
sealed interface CookbookRule {
    data object Everything : CookbookRule

    /** All [conditions] on categories and tags must hold. */
    data class Filed(val conditions: List<FilingCondition>) : CookbookRule {
        fun holds(filing: Filing): Boolean = conditions.all { it.holds(filing) }

        /** [filing] plus what the cookbook asks for; null where adding cannot meet it, as with a NoneOf condition. */
        fun adding(filing: Filing, available: Organizers): Filing? =
            conditions.fold(filing as Filing?) { filed, condition -> filed?.let { condition.meetBy(it, available) } }

        /** Drops what the first holding condition names, taking the recipe out; null if the cookbook only excludes. */
        fun removing(filing: Filing): Filing? =
            conditions.firstOrNull { it.match != FilingCondition.Match.NoneOf && it.holds(filing) }?.let { condition ->
                filing.without(condition.kind) { condition.names(it) }
            }
    }

    /** A Mealie rule Aroma cannot evaluate, e.g. on ratings, dates or tools, or an OR; it holds what Mealie last listed. */
    data object Own : CookbookRule
}

data class FilingCondition(val kind: OrganizerKind, val match: Match, val organizerIds: List<String>) {
    enum class Match { AnyOf, AllOf, NoneOf }

    fun names(organizer: Organizer): Boolean = organizer.id in organizerIds

    fun holds(filing: Filing): Boolean {
        val filed = filing.of(kind)
        return when (match) {
            Match.AnyOf -> filed.any(::names)
            Match.AllOf -> organizerIds.all { id -> filed.any { it.id == id } }
            Match.NoneOf -> filed.none(::names)
        }
    }

    /** Null when adding from [available] cannot meet the condition. */
    fun meetBy(filing: Filing, available: Organizers): Filing? {
        if (holds(filing)) return filing
        val named = organizerIds.map { id -> available.of(kind).firstOrNull { it.id == id } }
        val wanted =
            when (match) {
                Match.AnyOf -> listOfNotNull(named.firstOrNull { it != null })

                // A deleted organizer makes AllOf impossible to meet.
                Match.AllOf -> if (named.any { it == null }) return null else named.filterNotNull()

                Match.NoneOf -> return null
            }
        if (wanted.isEmpty()) return null
        return filing.with(kind, wanted)
    }
}

fun Filing.of(kind: OrganizerKind): List<Organizer> =
    when (kind) {
        OrganizerKind.Category -> categories
        OrganizerKind.Tag -> tags
    }

fun Organizers.of(kind: OrganizerKind): List<Organizer> =
    when (kind) {
        OrganizerKind.Category -> categories
        OrganizerKind.Tag -> tags
    }

private fun Filing.with(kind: OrganizerKind, added: List<Organizer>): Filing {
    val now = of(kind)
    val more = now + added.filter { organizer -> now.none(organizer::sameAs) }
    return when (kind) {
        OrganizerKind.Category -> copy(categories = more)
        OrganizerKind.Tag -> copy(tags = more)
    }
}

private fun Filing.without(kind: OrganizerKind, leaves: (Organizer) -> Boolean): Filing =
    when (kind) {
        OrganizerKind.Category -> copy(categories = categories.filterNot(leaves))
        OrganizerKind.Tag -> copy(tags = tags.filterNot(leaves))
    }

/**
 * A user-made cookbook's filter: any of [categoryIds] and any of [tagIds], one of each when both are set.
 * With neither, it holds the recipes tagged with its own name.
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
        /** Null for rules the user cannot make in Aroma, such as Mealie's NoneOf or AllOf, which only Mealie edits. */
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
