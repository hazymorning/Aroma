package app.aroma.core.model

data class Cookbook(
    val id: String,
    val name: String,
    val description: String = "",
    val rule: CookbookRule = CookbookRule.Everything,
)

/** [photo] is that of the newest recipe that has one. */
data class CookbookCover(val cookbook: Cookbook, val recipeCount: Int, val photo: Photo?)
