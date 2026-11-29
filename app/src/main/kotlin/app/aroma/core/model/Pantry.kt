package app.aroma.core.model

/**
 * What a kitchen has without anyone saying so. A staple never counts as missing from a recipe, nor as
 * one of the user's own ingredients, so a recipe of staples alone is no idea for what is at hand.
 */
enum class Staple {
    Salt,
    Pepper,
    Oil,
    Water,
    Spices,
    Sugar,
    Flour,
    Butter,
    Eggs,
    Milk,
    Vinegar,
    Stock,
    Mustard,
    Honey,
    ;

    companion object {
        /** What counts as always there until the user says otherwise. */
        val DEFAULT: Set<Staple> = setOf(Salt, Pepper, Oil, Water, Spices)
    }
}

/** How much of a recipe is at hand: all of it, all but one or two things, or less. */
enum class Fit { Ready, Almost, Partly }

/**
 * A recipe the user's ingredients go into: how many of its lines they cover, [uses], and what it still
 * needs, [missing], in the recipe's own words and in the order of its list.
 */
data class PantryMatch(val recipe: RecipeSummary, val uses: Int, val missing: List<String>) {
    val fit: Fit
        get() =
            when (missing.size) {
                0 -> Fit.Ready
                in 1..ALMOST -> Fit.Almost
                else -> Fit.Partly
            }

    private companion object {
        /** As many things as may still be missing from a dish that is almost there. */
        const val ALMOST = 2
    }
}

/**
 * A food the user can say they have: [name] as their recipes write it most often, in how many [recipes] it is,
 * and the [key] that tells it from other foods, as the pantry compares them.
 */
data class PantryWord(val name: String, val recipes: Int, val key: String = "")

/**
 * One food an ingredient line asks for: [label] in the recipe's words, the [words] that name it, those of them
 * that tell it from other foods, its [identity], and the [staples] it counts as.
 */
data class PantryFood(
    val label: String,
    val words: List<String>,
    val identity: List<String> = words,
    val staples: Set<Staple> = emptySet(),
)

/** What one line of a recipe's ingredients asks for: any one of its [options]. An [optional] one is never missing. */
data class PantryNeed(val label: String, val options: List<PantryFood>, val optional: Boolean = false)

/** A recipe as the pantry reads it: its [summary] to show it, what it [needs], and when it last changed in Mealie. */
data class PantryRecipe(val summary: RecipeSummary, val needs: List<PantryNeed>, val updatedAt: String? = null)
