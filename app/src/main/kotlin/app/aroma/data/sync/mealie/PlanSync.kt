package app.aroma.data.sync.mealie

import app.aroma.core.model.Meal
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.NOT_AGREED
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.util.UUID

/**
 * Syncs the meals planned from five weeks back to half a year ahead. If both sides changed one, both versions are
 * planned. A meal waits until the other side has its recipe.
 */
internal class PlanSync(private val round: SyncRound, private val localIds: Map<String, String>) {
    private val api = round.api
    private val links = round.links
    private val dao = round.database.mealPlan()
    private val mealieIds = localIds.entries.associate { (mealieId, localId) -> localId to mealieId }

    private val knowsEveryMeal = MealieVersion.isAtLeast(round.session.serverVersion, 3, 7)

    suspend fun run() {
        val today = LocalDate.now(round.clock)
        val from = today.minusDays(PAST_DAYS)
        val to = today.plusDays(AHEAD_DAYS)
        // Meals of a recipe the phone deleted during this run. The next one asks whether Mealie lets the recipe go.
        val deletedSince = links.deletedRecipes().mapNotNull { links.recipeLink(it)?.mealieId }
        round.pass(
            MealieKind.Plan,
            api.mealPlans("$from", "$to").items.filter { it.text("recipeId") !in deletedSince },
            rows = { dao.range(from, to).map { it.trimmed() } },
            row = { dao.get(it)?.trimmed() },
            id = MealPlanEntity::id,
            adopt = ::adopt,
            merge = ::merge,
            create = { here -> if (here.isShared) agree(here, api.createMealPlanEntry(fields(here))) },
            removeOnPhone = { link, here -> if (here.updatedAt == link.localVersion) dao.delete(here.id) },
            deleteInMealie = { api.deleteMealPlanEntry(it.toInt()) },
            isInReach = { it.day in from..to },
        )
    }

    /** Before 3.7 Mealie knows no snacks, drinks and desserts. There they are side dishes, on the phone they stay what they are. */
    private val Meal.nameInMealie: String
        get() = if (knowsEveryMeal || this !in setOf(Meal.Snack, Meal.Drink, Meal.Dessert)) mealieName else Meal.Side.mealieName

    private val JsonObject.meal: Meal get() = mealOf(text("entryType"))

    private val JsonObject.day: LocalDate get() = LocalDate.parse(text("date").orEmpty().take(DATE_LENGTH))

    /** A recipe the phone does not have yet goes by its id in Mealie. */
    private fun MealPlanEntity.with(theirs: JsonObject): MealPlanEntity =
        copy(
            day = theirs.day,
            meal = if (theirs.meal.nameInMealie == meal.nameInMealie) meal else theirs.meal,
            recipeId = theirs.text("recipeId")?.let { localIds[it] ?: it },
            title = theirs.text("title").orEmpty().trim(),
            note = theirs.text("text").orEmpty().trim(),
        )

    /** Meals from Aroma 1.1 can have spaces around their words, which are no difference. */
    private fun MealPlanEntity.trimmed(): MealPlanEntity = copy(title = title.trim(), note = note.trim())

    private val MealPlanEntity.isShared: Boolean get() = recipeId == null || recipeId in mealieIds

    /** Joins a new one of Mealie's with the same one on the phone, or plans it there. */
    private suspend fun adopt(meal: JsonObject) =
        round.transaction {
            val now = round.now()
            val new = MealPlanEntity(UUID.randomUUID().toString(), meal.day, meal.meal, null, "", "", now, now).with(meal)
            val planned = dao.range(new.day, new.day).map { it.trimmed() }
            val same = planned.firstOrNull { it.with(meal) == it && links.link(MealieKind.Plan, it.id) == null }
            if (same == null && !new.isShared) return@transaction
            if (same == null) dao.upsert(new)
            agree(same ?: new, meal)
        }

    private suspend fun merge(link: MealieLink, here: MealPlanEntity, meal: JsonObject) {
        val theirs = here.with(meal)
        if (theirs == here) return agree(here, meal)
        if (theirs == link.base?.let { here.with(it.json().withSentIn(meal)) }) return send(here, meal)
        if (!theirs.isShared) return
        round.transaction {
            if (dao.get(here.id)?.updatedAt != here.updatedAt) return@transaction
            val now = round.now()
            if (here.updatedAt != link.localVersion) {
                dao.upsert(here.copy(id = UUID.randomUUID().toString(), createdAt = now, updatedAt = now))
            }
            val taken = theirs.copy(updatedAt = now)
            dao.upsert(taken)
            agree(taken, meal)
        }
    }

    /** If Mealie refuses a change, its meal stays as it is there and the phone's becomes one of its own. */
    private suspend fun send(here: MealPlanEntity, meal: JsonObject) {
        if (!here.isShared) return
        val fields = fields(here)
        round.agree(MealieKind.Plan, here.id, meal.sending(fields), NOT_AGREED)
        if (round.item { agree(here, api.updateMealPlanEntry(meal.id.toInt(), JsonObject(meal + fields))) }) return
        round.transaction {
            links.deleteLink(MealieKind.Plan, here.id)
            adopt(meal)
        }
    }

    private suspend fun agree(here: MealPlanEntity, meal: JsonObject) = round.agree(MealieKind.Plan, here.id, meal, here.updatedAt)

    private fun fields(here: MealPlanEntity): JsonObject =
        buildJsonObject {
            put("date", "${here.day}")
            put("entryType", here.meal.nameInMealie)
            put("recipeId", here.recipeId?.let(mealieIds::get))
            put("title", here.title)
            put("text", here.note)
        }

    private companion object {
        const val PAST_DAYS = 35L
        const val AHEAD_DAYS = 183L
    }
}
