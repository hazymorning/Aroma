package app.aroma.data.sync.mealie

import app.aroma.data.local.CookedEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.isSameMealAs
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.util.UUID

/** Syncs when a recipe was cooked with what Mealie keeps as "I made this". */
internal class HistorySync(private val round: SyncRound) {
    private val api = round.api
    private val links = round.links
    private val recipeDao = round.recipeDao

    suspend fun run() {
        if (!round.full && !links.cookingToSend()) return
        val localIds = links.sharedRecipes()
        val mealieIds = localIds.entries.associate { (mealieId, localId) -> localId to mealieId }
        round.pass(
            MealieKind.Cooked,
            pages { api.timelineEvents(it, PAGE_SIZE, MADE) }.toList().flatten(),
            rows = recipeDao::allCooked,
            row = links::cooked,
            id = CookedEntity::id,
            adopt = { event -> localIds[event.text("recipeId")]?.let { adopt(event, it) } },
            merge = { _, _, _ -> },
            create = { entry -> mealieIds[entry.recipeId]?.let { create(entry, it) } },
            removeOnPhone = { _, entry -> recipeDao.deleteCooked(entry.id) },
            // The phone deletes them only together with their recipe. The next run asks whether Mealie lets that one go.
            deleteInMealie = {},
        )
    }

    /** One that was sent but not noted, as the run was cut short, is known by its time. */
    private suspend fun adopt(event: JsonObject, recipeId: String) {
        val at = instantOf(event.text("timestamp"))?.toEpochMilli() ?: return
        round.transaction {
            if (recipeDao.recipe(recipeId) == null) return@transaction
            val same =
                recipeDao.cooked(recipeId).firstOrNull { it.isSameMealAs(at) && links.link(MealieKind.Cooked, it.id) == null }
            val entry = same ?: CookedEntity(UUID.randomUUID().toString(), recipeId, at).also { recipeDao.cook(it, round.now()) }
            round.agree(MealieKind.Cooked, entry.id, event, entry.cookedAt)
        }
    }

    /** Sends what Mealie's own "I made this" does. */
    private suspend fun create(entry: CookedEntity, mealieId: String) {
        val at = Instant.ofEpochMilli(entry.cookedAt).toString()
        if (recipeDao.recipe(entry.recipeId)?.lastCooked == entry.cookedAt) unlessRefused { api.markMade(mealieId, LastMadeDto(at)) }
        val user = round.session.fullName.ifBlank { round.session.username }
        val event = api.createTimelineEvent(CreateTimelineEventDto(mealieId, round.words.madeThis(user), COMMENT, at))
        round.agree(MealieKind.Cooked, entry.id, event, entry.cookedAt)
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val COMMENT = "comment"

        /** Mealie also notes there when a recipe was added or changed. */
        const val MADE = """eventType IN ["comment", "info"]"""
    }
}
