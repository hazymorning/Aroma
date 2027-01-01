package app.aroma.data.settings

import app.aroma.core.format.onOneLine
import app.aroma.core.model.enumOrNull
import app.aroma.data.TolerantJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID

enum class HomeKind(val own: HomeLook) {
    Today(HomeLook.Photo),
    Week(HomeLook.Strip),
    Shopping(HomeLook.Count),
    Pantry(HomeLook.Box),
    Rating(HomeLook.Box),
    Ideas(HomeLook.Row),
    Quick(HomeLook.List),
    Newest(HomeLook.Large),
    Random(HomeLook.Large),
    NotCooked(HomeLook.Row),
    LongAgo(HomeLook.List),
    CookedLately(HomeLook.Row),
    CookedOften(HomeLook.List),
    TopRated(HomeLook.Row),

    /** Recipes pinned to a list of its own. It leaves the phone only in a backup, as all of Home does. */
    Pinned(HomeLook.Row),
    Saved(HomeLook.Row),
    Cookbook(HomeLook.Row),
    Category(HomeLook.Row),
    Tag(HomeLook.Row),
    Cookbooks(HomeLook.Row),
    ;

    val looks: List<HomeLook>
        get() =
            when (this) {
                Today -> listOf(HomeLook.Photo, HomeLook.Compact)
                Week -> listOf(HomeLook.Strip, HomeLook.Days)
                Shopping -> listOf(HomeLook.Count, HomeLook.Items)
                Pantry, Rating -> listOf(HomeLook.Box)
                Cookbooks -> listOf(HomeLook.Row, HomeLook.Grid)
                else -> listOf(HomeLook.Row, HomeLook.List, HomeLook.Grid, HomeLook.Large)
            }

    val sourced: Boolean get() = this == Cookbook || this == Category || this == Tag
    val ordered: Boolean get() = this == Saved || this == Pinned || sourced
    val once: Boolean get() = !sourced && this != Shopping && this != Pinned
    val boxed: Boolean get() = this == Today || this == Week || this == Shopping || this == Pantry || this == Rating
}

enum class HomeLook {
    Row,
    List,
    Grid,
    Large,
    Photo,
    Compact,
    Strip,
    Days,
    Count,
    Items,
    Box,
}

/** With [Own] the recipes put in order by hand come first, then the newest. */
enum class HomeOrder { Own, Daily, Newest, Rating, Name }

/**
 * Without a [title] the section goes by the name of its [source], or by its own in the app's language. A shopping section
 * without a source shows the current list.
 */
data class HomeBlock(
    val id: String,
    val kind: HomeKind,
    val title: String? = null,
    val look: HomeLook = kind.own,
    val order: HomeOrder = HomeOrder.Own,
    val source: String? = null,
    val arranged: List<String> = emptyList(),
)

object HomeLayout {
    val DEFAULT: List<HomeBlock> =
        listOf(HomeKind.Today, HomeKind.Week, HomeKind.Pantry, HomeKind.Rating, HomeKind.Ideas, HomeKind.Quick, HomeKind.Newest)
            .map(::standard)

    /** Home up to Aroma 1.5. The prompt to rate a dish was always shown. */
    private val LEGACY =
        listOf(
            HomeKind.Today,
            HomeKind.Week,
            HomeKind.Shopping,
            HomeKind.Pantry,
            HomeKind.Rating,
            HomeKind.Ideas,
            HomeKind.Quick,
            HomeKind.Newest,
        )

    /** Home up to Aroma 1.0. */
    private val FIRST = setOf("Today", "Week", "Shopping", "Ideas", "Quick", "Newest")

    fun standard(kind: HomeKind): HomeBlock = HomeBlock(id = kind.name.lowercase(), kind = kind)

    /** Up to Aroma 1.5 the settings named the [hidden] sections, up to 1.0 the [shown] ones. */
    fun legacy(hidden: Set<String>?, shown: Set<String>?): List<HomeBlock> {
        val left = hidden ?: shown?.let { FIRST - it } ?: setOf(HomeKind.Shopping.name)
        return LEGACY.filter { it.name !in left }.map(::standard)
    }

    /** For backups that an older Aroma reads. */
    fun hidden(blocks: List<HomeBlock>): List<String> =
        (LEGACY - HomeKind.Rating).filter { kind -> blocks.none { it.kind == kind } }.map { it.name }

    private val Stored = ListSerializer(HomeBlockRecord.serializer())

    fun write(blocks: List<HomeBlock>): String = TolerantJson.encodeToString(Stored, blocks.map(::record))

    fun read(text: String): List<HomeBlock>? = runCatching { blocks(TolerantJson.decodeFromString(Stored, text)) }.getOrNull()

    internal fun record(block: HomeBlock) =
        HomeBlockRecord(
            id = block.id,
            kind = block.kind.name,
            title = block.title,
            look = block.look.name,
            order = block.order.name.takeIf { block.kind.ordered },
            source = block.source,
            arranged = block.arranged.takeIf { it.isNotEmpty() && block.kind.ordered },
        )

    /** What this version does not know is left out, and so are repeats and sections without their source. */
    internal fun blocks(records: List<HomeBlockRecord>): List<HomeBlock> {
        val kept = mutableListOf<HomeBlock>()
        for (record in records) {
            val kind = enumOrNull<HomeKind>(record.kind) ?: continue
            val source = record.source?.ifBlank { null }
            if (kept.has(kind, source) || (kind.sourced && source == null)) continue
            kept +=
                HomeBlock(
                    id = record.id.takeIf { id -> id.isNotBlank() && kept.none { it.id == id } } ?: UUID.randomUUID().toString(),
                    kind = kind,
                    title = record.title?.let(::titleOf),
                    look = enumOrNull<HomeLook>(record.look)?.takeIf { it in kind.looks } ?: kind.own,
                    order = enumOrNull<HomeOrder>(record.order) ?: HomeOrder.Own,
                    source = source,
                    arranged = record.arranged.orEmpty().distinct(),
                )
        }
        return kept
    }

    fun titleOf(text: String): String? = text.onOneLine().take(MAX_TITLE).ifEmpty { null }

    private const val MAX_TITLE = 60
}

/** Lists of Home's own never repeat one another. */
fun HomeBlock.sameAs(kind: HomeKind, source: String?): Boolean =
    this.kind == kind && kind != HomeKind.Pinned && (kind.once || this.source == source)

fun List<HomeBlock>.has(kind: HomeKind, source: String? = null): Boolean = any { it.sameAs(kind, source) }

fun List<HomeBlock>.adding(kind: HomeKind, source: String? = null): List<HomeBlock> =
    when {
        has(kind, source) -> this
        kind.once && none { it.id == HomeLayout.standard(kind).id } -> this + HomeLayout.standard(kind)
        else -> this + HomeBlock(id = UUID.randomUUID().toString(), kind = kind, source = source)
    }

/** A pinned section stands where it is seen first, after the boxes Home opens with. */
fun List<HomeBlock>.pinning(kind: HomeKind, source: String? = null): List<HomeBlock> {
    val added = adding(kind, source)
    return if (added.size == size) this else afterBoxes(added.last())
}

private fun List<HomeBlock>.afterBoxes(block: HomeBlock): List<HomeBlock> {
    val boxes = takeWhile { it.kind.boxed }
    return boxes + block + drop(boxes.size)
}

fun List<HomeBlock>.removing(id: String): List<HomeBlock> = filterNot { it.id == id }

fun List<HomeBlock>.restoring(block: HomeBlock, index: Int): List<HomeBlock> =
    if (any { it.id == block.id } || has(block.kind, block.source)) this else take(index) + block + drop(index)

/** A list made while pinning a recipe stands where it is seen first, any other at the end. */
fun List<HomeBlock>.addingList(name: String, recipes: List<String> = emptyList(), first: Boolean = false): List<HomeBlock> {
    val list =
        HomeBlock(
            id = UUID.randomUUID().toString(),
            kind = HomeKind.Pinned,
            title = HomeLayout.titleOf(name),
            arranged = recipes.distinct(),
        )
    return if (first) afterBoxes(list) else this + list
}

/** The recipe pinned last comes first. */
fun List<HomeBlock>.togglingRecipe(id: String, recipe: String): List<HomeBlock> =
    changing(id) { list ->
        list.copy(arranged = if (recipe in list.arranged) list.arranged - recipe else listOf(recipe) + list.arranged)
    }

fun List<HomeBlock>.inOrder(ids: List<String>): List<HomeBlock> {
    val byId = associateBy { it.id }
    return ids.mapNotNull(byId::get) + filter { it.id !in ids }
}

fun List<HomeBlock>.changing(id: String, change: (HomeBlock) -> HomeBlock): List<HomeBlock> = map { if (it.id == id) change(it) else it }

/** No two sections show the same list. One whose list was deleted shows the current one. */
fun List<HomeBlock>.listsFor(block: HomeBlock, lists: Set<String>): List<String?> {
    val own = block.source.takeIf { it in lists }
    return (listOf(null) + lists).filter { it == own || !has(HomeKind.Shopping, it) }
}

@Serializable
internal data class HomeBlockRecord(
    val id: String,
    val kind: String,
    val title: String? = null,
    val look: String? = null,
    val order: String? = null,
    val source: String? = null,
    val arranged: List<String>? = null,
)
