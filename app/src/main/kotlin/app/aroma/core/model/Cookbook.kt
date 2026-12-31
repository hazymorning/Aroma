package app.aroma.core.model

data class Cookbook(
    val id: String,
    val name: String,
    val description: String = "",
    val rule: CookbookRule = CookbookRule.Everything,
) {
    /** A category or a tag was deleted that every recipe of the cookbook needs. */
    fun missing(known: Organizers): OrganizerKind? = (rule as? CookbookRule.Filed)?.missing(known)
}

/** The [photos] are those of its newest recipes that have one, as many as a card shows. */
data class CookbookCover(val cookbook: Cookbook, val recipeCount: Int, val photos: List<Photo>)

/** The same for everything that is saved. */
data class SavedCover(val recipeCount: Int, val photos: List<Photo>)

/** Without a [change], Aroma cannot file the recipe in or out. */
data class CookbookChoice(
    val cookbook: Cookbook,
    val held: Boolean,
    val onHome: Boolean,
    val change: Organizers? = null,
    val missing: OrganizerKind? = null,
) {
    companion object {
        /** What Mealie holds by a rule of its own can only change there. */
        fun of(
            cookbook: Cookbook,
            filed: Organizers,
            all: Organizers,
            listed: Boolean = false,
            onHome: Boolean = false,
        ): CookbookChoice =
            when (val rule = cookbook.rule) {
                CookbookRule.Everything -> {
                    CookbookChoice(cookbook, held = true, onHome)
                }

                CookbookRule.Own -> {
                    CookbookChoice(cookbook, held = listed, onHome)
                }

                is CookbookRule.Filed -> {
                    val held = rule.holds(filed)
                    val change = if (held) rule.removing(filed) else rule.adding(filed, all)
                    CookbookChoice(cookbook, held, onHome, change, rule.missing(all))
                }
            }
    }
}
