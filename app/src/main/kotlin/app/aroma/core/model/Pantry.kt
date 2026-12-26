package app.aroma.core.model

import kotlinx.serialization.Serializable

/** What the cook can mark as always at home: never missing, and never a reason to suggest a recipe. */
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

/** [Almost] misses one or two things. */
enum class Fit { Ready, Almost, Partly }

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

/** [name] is how the recipes most often write it. */
data class PantryWord(val name: String, val recipes: Int, val key: String)

/** [identity] are the words that tell the food from others. */
@Serializable
data class PantryFood(
    val label: String,
    val words: List<String>,
    val identity: List<String>,
    val staples: Set<Staple> = emptySet(),
)

/** One of the [options] is enough. An [optional] ingredient is never missing. */
@Serializable
data class PantryNeed(val label: String, val options: List<PantryFood>, val optional: Boolean = false)

data class PantryRecipe(val summary: RecipeSummary, val needs: List<PantryNeed>)
