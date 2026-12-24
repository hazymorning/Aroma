package app.aroma.data.sync.mealie

import app.aroma.data.local.CookedEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

/**
 * Syncs cooking history with Mealie's "I made this" timeline events. The timeline is read before sending, so an event
 * left by an interrupted run or an earlier connection is matched by recipe and time instead of sent twice.
 */
internal class HistorySync(private val round: SyncRound) {
    private val api = round.api

    suspend fun run() {
        val recipes = round.links.recipeLinks()
        val byLocal = recipes.associateBy { it.localId }
        val linked = round.links.links(MealieKind.Cooked).mapTo(mutableSetOf()) { it.localId }
        val unsent =
            round.database
                .recipes()
                .allCooked()
                .any { it.id !in linked && it.recipeId in byLocal }
        if (round.full || unsent) pull(recipes.associateBy { it.mealieId })
        push(byLocal)
    }

    private suspend fun pull(recipes: Map<String, RecipeLinkState>) {
        val events = mutableListOf<TimelineEventDto>()
        var page = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            val found = api.timelineEvents(page, PAGE_SIZE, MADE)
            events += found.items
            if (found.items.size < PAGE_SIZE || page >= found.totalPages) break
            page++
        }
        val known = round.links.links(MealieKind.Cooked)
        val linked = known.mapTo(mutableSetOf()) { it.mealieId }
        val linkedHere = known.mapTo(mutableSetOf()) { it.localId }
        val unsent =
            round.database
                .recipes()
                .allCooked()
                .filter { it.id !in linkedHere }
                .groupBy { it.recipeId }
                .mapValues { (_, entries) -> entries.toMutableList() }
        for (event in events.filter { it.id !in linked }) {
            val recipe = recipes[event.recipeId] ?: continue
            val at = instantOf(event.timestamp)?.toEpochMilli() ?: continue
            val same = unsent[recipe.localId]?.firstOrNull { abs(it.cookedAt - at) < SAME_TIME_MILLIS }
            if (same != null) {
                unsent[recipe.localId]?.remove(same)
                round.links.upsertLinks(listOf(MealieLink(MealieKind.Cooked, same.id, event.id, same.cookedAt, baseOf(recipe))))
                continue
            }
            round.transaction {
                if (round.rows.recipe(recipe.localId) == null) return@transaction
                val id = UUID.randomUUID().toString()
                round.rows.cook(CookedEntity(id, recipe.localId, at), round.now())
                round.links.upsertLinks(listOf(MealieLink(MealieKind.Cooked, id, event.id, at, baseOf(recipe))))
            }
        }
        val listed = events.mapTo(mutableSetOf()) { it.id }
        for (link in known.filter { it.mealieId !in listed }) {
            round.transaction {
                round.rows.deleteCooked(link.localId)
                round.links.deleteLink(MealieKind.Cooked, link.localId)
            }
        }
    }

    private suspend fun push(recipes: Map<String, RecipeLinkState>) {
        val linked = round.links.links(MealieKind.Cooked).associateBy { it.localId }
        val cooked = round.database.recipes().allCooked()
        val ids = cooked.mapTo(mutableSetOf()) { it.id }
        for (link in linked.values.filter { it.localId !in ids }) {
            orMissing { api.deleteTimelineEvent(link.mealieId) }
            round.links.deleteLink(MealieKind.Cooked, link.localId)
        }
        val made = round.words.madeThis(round.session.fullName.ifBlank { round.session.username })
        val cookedAgain = mutableSetOf<RecipeLinkState>()
        for (entry in cooked.filter { it.id !in linked }) {
            currentCoroutineContext().ensureActive()
            val recipe = recipes[entry.recipeId] ?: continue
            // Same subject and type as Mealie's own "I made this".
            val event =
                api.createTimelineEvent(
                    CreateTimelineEventDto(recipe.mealieId, made, COMMENT, Instant.ofEpochMilli(entry.cookedAt).toString()),
                )
            round.links.upsertLinks(listOf(MealieLink(MealieKind.Cooked, entry.id, event.id, entry.cookedAt, baseOf(recipe))))
            cookedAgain += recipe
        }
        for (recipe in cookedAgain) {
            val last = round.rows.recipe(recipe.localId)?.lastCooked ?: continue
            orMissing { api.markMade(recipe.mealieId, LastMadeDto(Instant.ofEpochMilli(last).toString())) }
        }
    }

    /** Link base with the Mealie recipe id, so [RecipeSync] can drop these links when it restores a deleted recipe. */
    private fun baseOf(recipe: RecipeLinkState): String = JsonObject(mapOf("recipeId" to JsonPrimitive(recipe.mealieId))).toString()

    private companion object {
        const val PAGE_SIZE = 200
        const val COMMENT = "comment"

        /** Entries of one recipe within a minute are the same meal. */
        const val SAME_TIME_MILLIS = 60_000L

        /** Excludes Mealie's own "system" events, which don't mean the recipe was made. */
        const val MADE = """eventType IN ["comment", "info"]"""
    }
}
