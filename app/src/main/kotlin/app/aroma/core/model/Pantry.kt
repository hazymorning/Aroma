package app.aroma.core.model

/** Assumed in every kitchen: never missing nor counted as the user's, so staple-only recipes never match. */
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
        val DEFAULT: Set<Staple> = setOf(Salt, Pepper, Oil, Water, Spices)
    }
}

/** How much of a recipe is at hand; [Almost] misses one or two things. */
enum class Fit { Ready, Almost, Partly }

/** [uses] counts the lines the user's ingredients cover; [missing] is in the recipe's own words and order. */
data class PantryMatch(val recipe: RecipeSummary, val uses: Int, val missing: List<String>) {
    val fit: Fit
        get() =
            when (missing.size) {
                0 -> Fit.Ready
                in 1..ALMOST -> Fit.Almost
                else -> Fit.Partly
            }

    private companion object {
        const val ALMOST = 2
    }
}

/** A food the user can pick, named as recipes most often write it; [key] is the pantry's comparison key. */
data class PantryWord(val name: String, val recipes: Int, val key: String = "")

/** A food a line asks for; [identity] is the part of [words] that tells it from other foods. */
data class PantryFood(
    val label: String,
    val words: List<String>,
    val identity: List<String> = words,
    val staples: Set<Staple> = emptySet(),
)

/** Any one of [options] satisfies the line; an [optional] need is never missing. */
data class PantryNeed(val label: String, val options: List<PantryFood>, val optional: Boolean = false)

data class PantryRecipe(val summary: RecipeSummary, val needs: List<PantryNeed>)
