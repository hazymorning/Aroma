package app.aroma.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import java.time.ZoneId

/** Every word of a search must start a word of the recipe or be a part of its name. */
internal object RecipeQueries {
    fun of(query: RecipeQuery, rule: CookbookRule?, columns: String = "r.*", limit: Int? = null): SupportSQLiteQuery {
        val where = mutableListOf<String>()
        val args = mutableListOf<Any>()
        if (query.favoritesOnly) where += "r.favorite = 1"
        query.readyWithin?.let {
            where += "r.readyMinutes <= ?"
            args += it
        }
        query.cookedBefore?.let {
            where += "r.lastCooked < ?"
            args +=
                it
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
        }
        if (query.neverCooked) where += "r.lastCooked IS NULL"
        query.cookedAtLeast?.let { times ->
            if (times <= 1) {
                where += "r.lastCooked IS NOT NULL"
            } else {
                where += "$TIMES_COOKED >= ?"
                args += times
            }
        }
        query.minRating?.let {
            where += "r.rating >= ?"
            args += it
        }
        query.ids?.let { ids ->
            if (ids.isEmpty()) {
                where += "0"
            } else {
                where += "r.id IN (${marks(ids.size)})"
                args.addAll(ids)
            }
        }
        words(query.search).forEach { word ->
            where += "(r.id IN (SELECT recipeId FROM recipe_search WHERE recipe_search MATCH ?) " +
                "OR r.id IN (SELECT recipeId FROM recipe_search WHERE nameKey LIKE ?))"
            args += "$word*"
            args += "%${nameKey(word)}%"
        }
        FilingChoice(query.categories, query.tags).rule().conditions.forEach { where += condition(it, args) }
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
                RecipeSort.MostMade -> "$TIMES_COOKED DESC, r.lastCooked IS NULL, r.lastCooked DESC, r.createdAt DESC"
                RecipeSort.Newest, RecipeSort.Name, RecipeSort.Random -> "r.createdAt DESC"
            }
        val sql =
            buildString {
                append("SELECT $columns FROM recipe r")
                if (where.isNotEmpty()) append(where.joinToString(" AND ", prefix = " WHERE ") { "($it)" })
                append(" ORDER BY ").append(order).append(", r.id")
                if (limit != null) append(" LIMIT ").append(limit)
            }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun words(search: String): List<String> =
        search
            .lowercase()
            .split(NonWord)
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_WORDS)

    private fun condition(condition: FilingCondition, args: MutableList<Any>): String {
        val ids = condition.organizerIds
        args.addAll(ids)
        val inList = "ro.organizerId IN (${marks(ids.size)})"
        return when (condition.match) {
            FilingCondition.Match.AnyOf -> {
                "r.id IN (SELECT ro.recipeId FROM recipe_organizer ro WHERE $inList)"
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

    /** A whole text pasted into a search is too much for the database. */
    private const val MAX_WORDS = 20
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")

    private const val TIMES_COOKED = "(SELECT COUNT(*) FROM cooked c WHERE c.recipeId = r.id)"
}
