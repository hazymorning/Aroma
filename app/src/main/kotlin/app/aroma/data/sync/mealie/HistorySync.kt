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
 * When recipes were cooked: the phone's history, and Mealie's timeline, where its "I made this" notes
 * each time. Each time cooked goes to the other side once, as its own entry, and one removed goes from
 * there too; Mealie learns the last time from the phone. Mealie's timeline is read whole in a full run,
 * and before the phone sends entries: one Mealie has already, as one sent by a run cut short or before
 * the phone was connected anew, is the same entry, found by its recipe and time rather than sent twice.
 */
internal class HistorySync(private val round: SyncRound) {
    private val api = round.api

    suspend fun run() {
        val recipes = round.links.recipeLinks()
        val byLocal = recipes.associateBy { it.localId }
        val linked = round.links.links(MealieKind.Cooked).mapTo(mutableSetOf()) { it.localId }
        val unsent =
            round.database
                .backup()
                .cooked()
                .any { it.id !in linked && it.recipeId in byLocal }
        if (round.full || unsent) pull(recipes.associateBy { it.mealieId })
        push(byLocal)
    }

    private suspend fun pull(recipes: Map<String, MealieRecipeLink>) {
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
                .backup()
                .cooked()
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

    private suspend fun push(recipes: Map<String, MealieRecipeLink>) {
        val linked = round.links.links(MealieKind.Cooked).associateBy { it.localId }
        val cooked = round.database.backup().cooked()
        val ids = cooked.mapTo(mutableSetOf()) { it.id }
        for (link in linked.values.filter { it.localId !in ids }) {
            orMissing { api.deleteTimelineEvent(link.mealieId) }
            round.links.deleteLink(MealieKind.Cooked, link.localId)
        }
        val made = round.words.madeThis(round.session.fullName.ifBlank { round.session.username })
        val cookedAgain = mutableSetOf<MealieRecipeLink>()
        for (entry in cooked.filter { it.id !in linked }) {
            currentCoroutineContext().ensureActive()
            val recipe = recipes[entry.recipeId] ?: continue
            // As Mealie's own "I made this" notes it.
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

    /** What a link of an entry keeps: the recipe it is of, by Mealie's id, as the entry goes with the recipe on the phone. */
    private fun baseOf(recipe: MealieRecipeLink): String = JsonObject(mapOf("recipeId" to JsonPrimitive(recipe.mealieId))).toString()

    private companion object {
        const val PAGE_SIZE = 200
        const val COMMENT = "comment"

        /** Two entries of one recipe this close in time are one, as a minute holds no two meals of it. */
        const val SAME_TIME_MILLIS = 60_000L

        /** The entries of the timeline that say a recipe was made; Mealie's own of type "system" say other things. */
        const val MADE = """eventType IN ["comment", "info"]"""
    }
}
