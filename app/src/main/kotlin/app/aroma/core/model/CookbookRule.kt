package app.aroma.core.model

/**
 * Which recipes a cookbook holds. A cookbook gathers its recipes by a rule, such as "in one of these
 * categories" or "with all of these tags". Where the rule asks for categories and tags alone, a recipe
 * goes into the cookbook by being filed under them, and out of it by being filed under them no longer.
 */
sealed interface CookbookRule {
    /** No rule: the cookbook holds every recipe. */
    data object Everything : CookbookRule

    /** Categories and tags alone, every one of [conditions] to be met. */
    data class Filed(val conditions: List<FilingCondition>) : CookbookRule {
        /** Whether a recipe filed under [filing] is in the cookbook. */
        fun holds(filing: Filing): Boolean = conditions.all { it.holds(filing) }

        /**
         * [filing] with what the cookbook asks for added, from the [available] categories and tags;
         * null where that cannot be done by adding, as where a condition asks for one to be left out.
         */
        fun adding(filing: Filing, available: Organizers): Filing? =
            conditions.fold(filing as Filing?) { filed, condition -> filed?.let { condition.meetBy(it, available) } }

        /**
         * [filing] without what the cookbook asks for: every category and tag its first condition that
         * holds names, which takes the recipe out. Null where the cookbook asks only for some to be left out.
         */
        fun removing(filing: Filing): Filing? =
            conditions.firstOrNull { it.match != FilingCondition.Match.NoneOf && it.holds(filing) }?.let { condition ->
                filing.without(condition.kind) { condition.names(it) }
            }
    }

    /**
     * A rule Aroma cannot read, such as one about ratings, dates or tools, or one condition or another,
     * from a cookbook made in Mealie: the recipes it holds are the ones Mealie last said it does.
     */
    data object Own : CookbookRule
}

/** A condition on a recipe's categories or tags: [match] the ones with the ids [organizerIds]. */
data class FilingCondition(val kind: OrganizerKind, val match: Match, val organizerIds: List<String>) {
    enum class Match { AnyOf, AllOf, NoneOf }

    /** Whether [organizer] is one this condition names. */
    fun names(organizer: Organizer): Boolean = organizer.id in organizerIds

    fun holds(filing: Filing): Boolean {
        val filed = filing.of(kind)
        return when (match) {
            Match.AnyOf -> filed.any(::names)
            Match.AllOf -> organizerIds.all { id -> filed.any { it.id == id } }
            Match.NoneOf -> filed.none(::names)
        }
    }

    /** [filing] with this condition met from [available], or null where it cannot be met by adding. */
    fun meetBy(filing: Filing, available: Organizers): Filing? {
        if (holds(filing)) return filing
        val named = organizerIds.map { id -> available.of(kind).firstOrNull { it.id == id } }
        val wanted =
            when (match) {
                Match.AnyOf -> listOfNotNull(named.firstOrNull { it != null })

                // Every one is asked for, so one that is gone cannot be met.
                Match.AllOf -> if (named.any { it == null }) return null else named.filterNotNull()

                Match.NoneOf -> return null
            }
        if (wanted.isEmpty()) return null
        return filing.with(kind, wanted)
    }
}

/** The categories or the tags of [this] filing. */
fun Filing.of(kind: OrganizerKind): List<Organizer> =
    when (kind) {
        OrganizerKind.Category -> categories
        OrganizerKind.Tag -> tags
    }

/** The categories or tags of [this] set. */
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
 * What a cookbook the user sets up holds: the recipes in any of the categories [categoryIds] and with
 * any of the tags [tagIds], where both are given a recipe needs one of each. With neither, the
 * cookbook holds the recipes with a tag of its own name.
 */
data class FilingChoice(val categoryIds: List<String> = emptyList(), val tagIds: List<String> = emptyList()) {
    val isEmpty: Boolean get() = categoryIds.isEmpty() && tagIds.isEmpty()

    /** The rule of this choice, given what it holds; see [CookbookRule.Filed]. */
    fun rule(): CookbookRule.Filed =
        CookbookRule.Filed(
            listOfNotNull(
                categoryIds.takeIf { it.isNotEmpty() }?.let { FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, it) },
                tagIds.takeIf { it.isNotEmpty() }?.let { FilingCondition(OrganizerKind.Tag, FilingCondition.Match.AnyOf, it) },
            ),
        )

    companion object {
        /**
         * The choice [rule] is, where it is one the user could have made; null for any other, such as a
         * rule from Mealie that leaves recipes out or asks for all of several, which only Mealie changes.
         */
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
