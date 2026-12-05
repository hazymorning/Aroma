package app.aroma.data.sync.mealie

import app.aroma.data.local.CookedEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant
import java.util.UUID

/**
 * When recipes were cooked: the phone's history, and Mealie's timeline, where its "I made this" notes
 * each time. Each time cooked goes to the other side once, as its own entry, and one removed goes from
 * there too; Mealie learns the last time from the phone. Mealie's timeline is read whole in a full run.
 */
internal class HistorySync(private val round: SyncRound) {
    private val api = round.api

    suspend fun run() {
        val recipes = round.links.recipeLinks()
        if (round.full) pull(recipes.associateBy { it.mealieId })
        push(recipes.associateBy { it.localId })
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
        for (event in events.filter { it.id !in linked }) {
            val recipe = recipes[event.recipeId] ?: continue
            val at = instantOf(event.timestamp)?.toEpochMilli() ?: continue
            round.transaction {
                if (round.rows.recipe(recipe.localId) == null) return@transaction
                val id = UUID.randomUUID().toString()
                round.rows.cook(CookedEntity(id, recipe.localId, at), round.now())
                round.links.upsertLinks(listOf(MealieLink(MealieKind.Cooked, id, event.id, at, null)))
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
            round.links.upsertLinks(listOf(MealieLink(MealieKind.Cooked, entry.id, event.id, entry.cookedAt, null)))
            cookedAgain += recipe
        }
        for (recipe in cookedAgain) {
            val last = round.rows.recipe(recipe.localId)?.lastCooked ?: continue
            orMissing { api.markMade(recipe.mealieId, LastMadeDto(Instant.ofEpochMilli(last).toString())) }
        }
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val COMMENT = "comment"

        /** The entries of the timeline that say a recipe was made; Mealie's own of type "system" say other things. */
        const val MADE = """eventType IN ["comment", "info"]"""
    }
}
