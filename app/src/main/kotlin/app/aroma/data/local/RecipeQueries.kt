package app.aroma.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import java.time.ZoneId

/**
 * Every search word must match a word prefix or a part of the name. Name and random order are left to
 * the caller, which uses a collator and the query's seed.
 */
internal object RecipeQueries {
    /**
     * [rule] belongs to the cookbook [query] names, if any; [zone] turns dates into times.
     * Selects only the ids with [idsOnly], and at most [limit] recipes.
     */
    fun of(
        query: RecipeQuery,
        rule: CookbookRule?,
        idsOnly: Boolean = false,
        limit: Int? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SupportSQLiteQuery {
        val where = mutableListOf<String>()
        val args = mutableListOf<Any>()
        if (query.favoritesOnly) where += "r.favorite = 1"
        query.readyWithin?.let {
            where += "r.readyMinutes IS NOT NULL AND r.readyMinutes <= ?"
            args += it
        }
        query.cookedBefore?.let {
            where += "r.lastCooked IS NOT NULL AND r.lastCooked < ?"
            args +=
                it
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
        }
        words(query.search).forEach { word ->
            where += "(r.id IN (SELECT recipeId FROM recipe_search WHERE recipe_search MATCH ?) " +
                "OR r.id IN (SELECT recipeId FROM recipe_search WHERE nameKey LIKE ? ESCAPE '\\'))"
            args += "$word*"
            args += "%${nameKey(word).likeEscaped()}%"
        }
        if (query.categories.isNotEmpty()) {
            where += condition(FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, query.categories), args)
        }
        if (query.tags.isNotEmpty()) {
            where += condition(FilingCondition(OrganizerKind.Tag, FilingCondition.Match.AnyOf, query.tags), args)
        }
        if (query.mealNames.isNotEmpty()) {
            val keys = query.mealNames.map(::nameKey).distinct()
            where += "EXISTS (SELECT 1 FROM recipe_organizer ro JOIN organizer o ON o.id = ro.organizerId " +
                "WHERE ro.recipeId = r.id AND o.type != 'Tool' AND o.`key` IN (${marks(keys.size)}))"
            args.addAll(keys)
        }
        if (query.cookbook != null) {
            when (rule) {
                null, CookbookRule.Everything -> {}

                CookbookRule.Own -> {
                    where += "r.id IN (SELECT recipeId FROM cookbook_recipe WHERE cookbookId = ?)"
                    args += query.cookbook
                }

                is CookbookRule.Filed -> {
                    rule.conditions.forEach { where += condition(it, args) }
                }
            }
        }
        val order =
            when (query.sort) {
                RecipeSort.Rating -> "r.rating IS NULL, r.rating DESC, r.createdAt DESC"
                RecipeSort.LastMade -> "r.lastCooked IS NULL, r.lastCooked DESC, r.createdAt DESC"
                RecipeSort.Newest, RecipeSort.Name, RecipeSort.Random -> "r.createdAt DESC"
            }
        val sql =
            buildString {
                append(if (idsOnly) "SELECT r.id FROM recipe r" else "SELECT r.* FROM recipe r")
                if (where.isNotEmpty()) append(where.joinToString(" AND ", prefix = " WHERE ") { "($it)" })
                append(" ORDER BY ").append(order).append(", r.id")
                if (limit != null) append(" LIMIT ").append(limit)
            }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    /** Lowercase runs of letters and digits, matching how the FTS index tokenizes. */
    fun words(search: String): List<String> =
        search
            .lowercase()
            .split(NonWord)
            .filter { it.isNotEmpty() }
            .distinct()

    private fun condition(condition: FilingCondition, args: MutableList<Any>): String {
        val ids = condition.organizerIds
        args.addAll(ids)
        val inList = "ro.organizerId IN (${marks(ids.size)})"
        return when (condition.match) {
            FilingCondition.Match.AnyOf -> {
                "EXISTS (SELECT 1 FROM recipe_organizer ro WHERE ro.recipeId = r.id AND $inList)"
            }

            FilingCondition.Match.AllOf -> {
                args += ids.distinct().size
                "(SELECT COUNT(DISTINCT ro.organizerId) FROM recipe_organizer ro WHERE ro.recipeId = r.id AND $inList) = ?"
            }

            FilingCondition.Match.NoneOf -> {
                "NOT EXISTS (SELECT 1 FROM recipe_organizer ro WHERE ro.recipeId = r.id AND $inList)"
            }
        }
    }

    private fun marks(count: Int): String = List(count) { "?" }.joinToString(", ")

    private fun String.likeEscaped(): String = replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private val NonWord = Regex("""[^\p{L}\p{N}]+""")
}
