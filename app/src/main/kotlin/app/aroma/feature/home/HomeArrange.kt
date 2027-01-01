package app.aroma.feature.home

import app.aroma.core.model.Photo
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.pick
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLook

internal sealed interface HomePart {
    val key: String

    /** A card that needs only half a phone. Two of them in a row stand side by side. */
    val tile: Boolean
    val wide: Boolean
}

internal data object FirstRecipePart : HomePart {
    override val key = "first"
    override val tile = false
    override val wide = true
}

internal data class BlockPart(val block: HomeBlock, val recipes: List<RecipeSummary> = emptyList()) : HomePart {
    override val key get() = block.id
    override val tile get() = block.kind == HomeKind.Pantry || block.look == HomeLook.Count
    override val wide get() =
        block.kind == HomeKind.Today || block.kind == HomeKind.Cookbooks ||
            (recipes.isNotEmpty() && (block.look == HomeLook.Row || block.look == HomeLook.Grid))
}

/**
 * Home's page from top to bottom, leaving out what has nothing to show. The chosen recipes of cookbooks, categories,
 * tags and the saved ones show even if another section has them. Suggestions are filled from the top without a recipe
 * those or today's plan already show, and are left out below the least they make sense with.
 */
internal fun HomeUiState.arrange(columns: Int): List<HomePart> {
    if (isLoading) return emptyList()
    val sections = shown
    val chosen =
        sections.filter { it.kind.ordered }.associate { it.id to feeds[it.id].orEmpty().take(it.look.most(columns, chosen = true)) }
    val seen = chosen.values.flatten().mapTo(mutableSetOf()) { it.id }
    if (sections.any { it.kind == HomeKind.Today }) seen += todays.mapNotNull { it.recipe?.id }

    fun pick(from: List<RecipeSummary>, most: Int, least: Int): List<RecipeSummary> {
        val picked = from.filter { it.id !in seen }.take(most)
        if (picked.size < least) return emptyList()
        seen += picked.map { it.id }
        return picked
    }

    fun suggested(block: HomeBlock, from: List<RecipeSummary>): BlockPart? =
        BlockPart(block, pick(from, block.look.most(columns, chosen = false), block.look.least)).takeIf { it.recipes.isNotEmpty() }

    fun partOf(block: HomeBlock): BlockPart? =
        when (block.kind) {
            HomeKind.Today -> {
                val part = BlockPart(block, if (todays.isEmpty()) pick(suggestions, TODAY_SUGGESTIONS, least = 1) else emptyList())
                // Before the first recipe, today shows only what is planned, and the first box takes its place.
                part.takeIf { hasRecipes || todays.isNotEmpty() }
            }

            HomeKind.Week -> {
                BlockPart(block).takeIf { hasRecipes || week.isNotEmpty() }
            }

            HomeKind.Shopping -> {
                val list = listIdOf(block)
                val open = if (block.look == HomeLook.Items) items[list]?.size else openItems[list]
                BlockPart(block).takeIf { (open ?: 0) > 0 }
            }

            // Only useful once there are a few recipes to match.
            HomeKind.Pantry -> {
                BlockPart(block).takeIf { recipeCount >= SECTION_LEAST }
            }

            HomeKind.Rating -> {
                BlockPart(block).takeIf { toRate != null }
            }

            HomeKind.Cookbooks -> {
                BlockPart(block).takeIf { covers.isNotEmpty() }
            }

            // Lists, saved recipes and cookbooks say how to fill them; a category or tag without recipes has nothing to say.
            HomeKind.Pinned, HomeKind.Saved, HomeKind.Cookbook -> {
                BlockPart(block, chosen.getValue(block.id)).takeIf { hasRecipes }
            }

            HomeKind.Category, HomeKind.Tag -> {
                BlockPart(block, chosen.getValue(block.id)).takeIf { it.recipes.isNotEmpty() }
            }

            HomeKind.Ideas -> {
                suggested(block, suggestions)
            }

            // Another one turns the day's pick on by a whole section. What is planned these days comes last.
            HomeKind.Random -> {
                val planned = week.mapNotNullTo(mutableSetOf()) { it.recipe?.id }
                val pool = feeds[block.id].orEmpty().filter { it.id !in seen }.sortedBy { it.id in planned }
                val turned = (rolls[block.id] ?: 0) * block.look.most(columns, chosen = false)
                val start = if (pool.isEmpty()) 0 else turned % pool.size
                suggested(block, pool.drop(start) + pool.take(start))
            }

            else -> {
                suggested(block, feeds[block.id].orEmpty())
            }
        }
    return listOfNotNull(FirstRecipePart.takeUnless { hasRecipes }) + sections.mapNotNull(::partOf)
}

/** Parts in one line: two cards that are only half as wide as a phone, and otherwise one. */
internal data class HomeRow(val parts: List<HomePart>) {
    val key: String get() = parts.joinToString("+") { it.key }
    val wide: Boolean get() = parts.first().wide
}

internal fun rowsOf(parts: List<HomePart>): List<HomeRow> {
    val rows = mutableListOf<HomeRow>()
    for (part in parts) {
        val before = rows.lastOrNull()?.parts?.singleOrNull()
        if (part.tile && before?.tile == true) rows[rows.lastIndex] = HomeRow(listOf(before, part)) else rows += HomeRow(listOf(part))
    }
    return rows
}

/** In a wide window rows that need only half of it stand together. */
internal fun bandsOf(rows: List<HomeRow>): List<List<HomeRow>> {
    val bands = mutableListOf<MutableList<HomeRow>>()
    for (row in rows) {
        val last = bands.lastOrNull()
        if (row.wide || last == null || last.first().wide) bands += mutableListOf(row) else last += row
    }
    return bands
}

/** Photos for the card that asks what can be cooked. They are not the ones of today. */
internal fun HomeUiState.tilePhotos(): List<Photo> {
    val today = todays.mapNotNull { it.recipe?.id }.ifEmpty { suggestions.take(TODAY_SUGGESTIONS).map { it.id } }
    val others = (suggestions + feeds.values.flatten()).filter { it.id !in today }
    return others.mapNotNull { it.photo }.distinct().take(TILE_PHOTOS)
}

private const val TILE_PHOTOS = 3

/** The list a shopping section shows: its own while it is there, else the current one. */
internal fun HomeUiState.listIdOf(block: HomeBlock): String? = sources.lists.pick(block.source, currentList)?.id

/** Recipes a section of this look shows: more of the ones chosen, as they are few and wanted, than of suggestions. */
internal fun HomeLook.most(columns: Int, chosen: Boolean): Int =
    when (this) {
        HomeLook.Row -> if (chosen) 12 else 8
        HomeLook.List -> if (chosen) 5 else 3
        HomeLook.Grid -> GRID_ROWS * columns
        HomeLook.Large -> 1
        else -> 0
    }

/** Fewer suggestions than this would look like a mistake; one large recipe is enough. */
private val HomeLook.least: Int get() = if (this == HomeLook.Large) 1 else SECTION_LEAST

private const val SECTION_LEAST = 3
private const val TODAY_SUGGESTIONS = 3
internal const val GRID_ROWS = 2

/** The recipes read for a section: more than any look shows, so it can tell when there are others to lead to. */
internal const val FEED_SIZE = 24
