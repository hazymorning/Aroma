package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.SharedLink
import app.aroma.core.model.Recipe
import app.aroma.data.local.RecipeHead
import app.aroma.data.local.nameKey
import java.util.Locale
import java.util.UUID

/** A backup can suggest a match, never establish a link. Keep server and user out of the archive. */
internal fun Session.recipeHint(id: String): String = UUID.nameUUIDFromBytes("$serverUrl\n$userId\n$id".toByteArray()).toString()

/**
 * Which of [ours] each of Mealie's recipes may be, by their ids. Those that share source and name come first, then those
 * that share one of them. [isSameAs] tells if it is the same recipe.
 */
internal fun sameRecipes(theirs: List<RecipeHead>, ours: List<RecipeHead>, hints: Map<String, String> = emptyMap()): Map<String, String> {
    val left = ours.map(::Compared).associateByTo(mutableMapOf()) { it.id }
    val pairs = mutableMapOf<String, String>()
    val recipes = theirs.map(::Compared)
    for (recipe in recipes) {
        val hint = hints[recipe.id]?.let(left::get) ?: continue
        if (recipe.hasNameOf(hint) && recipe.source == hint.source) {
            pairs[recipe.id] = hint.id
            left.remove(hint.id)
        }
    }
    for (isSame in listOf<Compared.(Compared) -> Boolean>({ hasSourceOf(it) && hasNameOf(it) }, { hasSourceOf(it) }, { hasNameOf(it) })) {
        for (recipe in recipes.filter { it.id !in pairs }) {
            val our = left.values.firstOrNull { recipe.isSame(it) } ?: continue
            left.remove(our.id)
            pairs[recipe.id] = our.id
        }
    }
    return pairs
}

private class Compared(recipe: RecipeHead) {
    val id = recipe.id
    private val name = nameKey(recipe.name)
    val source = recipe.sourceUrl?.let(::sourceKey)

    fun hasSourceOf(other: Compared) = source != null && source == other.source

    /** Two of one name from different pages are two recipes. What follows the address may only say for how many it is. */
    fun hasNameOf(other: Compared) =
        name == other.name && listOfNotNull(source, other.source).distinctBy { it.substringBefore('?') }.size <= 1
}

/**
 * Whether [other], which has the source or the name of this recipe, is the same one. Two cooks may each have their own
 * "Pancakes", so unless it has both, at least half of the ingredients and steps have to be the same, if both have any.
 */
internal fun Recipe.isSameAs(other: Recipe): Boolean {
    val (one, two) = listOf(this, other).map { Compared(RecipeHead(it.id, it.name, it.sourceUrl)) }
    if (one.hasSourceOf(two) && one.hasNameOf(two)) return true
    return lines.isEmpty() || other.lines.isEmpty() || 2 * (lines intersect other.lines).size >= minOf(lines.size, other.lines.size)
}

private val Recipe.lines: Set<String>
    get() = (ingredients.map(IngredientLines::line) + steps.map { it.text }).mapTo(mutableSetOf(), ::nameKey)

/** What tells two links to one page. "https", "www." and what only says where a link was shared make no difference. */
internal fun sourceKey(url: String): String? =
    SharedLink
        .clean(url)
        .lowercase(Locale.ROOT)
        .substringAfter("://")
        .removePrefix("www.")
        .substringBefore('#')
        .replace("/?", "?")
        .trimEnd('/')
        .ifEmpty { null }
