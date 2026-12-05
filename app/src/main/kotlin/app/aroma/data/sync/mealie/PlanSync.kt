package app.aroma.data.sync.mealie

import app.aroma.core.model.MealType
import app.aroma.data.local.MealPlanEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.util.UUID

/**
 * The meal plan of both sides, from some weeks back to half a year ahead; what lies outside stays
 * where it is. A meal both sides planned alike, on one day for one meal, is one; a meal changed on
 * both sides otherwise keeps the newer version, and the other stays beside it, as a meal of its own.
 */
internal class PlanSync(private val round: SyncRound) {
    private val api = round.api
    private val dao = round.database.mealPlan()

    suspend fun run() {
        val today = LocalDate.now(round.clock)
        val from = today.minusDays(PAST_DAYS)
        val to = today.plusDays(AHEAD_DAYS)
        val server = api.mealPlans(from.toString(), to.toString()).items
        val recipes = round.links.recipeLinks()
        val localRecipe = recipes.associate { it.mealieId to it.localId }
        val mealieRecipe = recipes.associate { it.localId to it.mealieId }
        val links = round.links.links(MealieKind.Plan)
        val byMealie = links.associateBy { it.mealieId }
        for (meal in server) {
            currentCoroutineContext().ensureActive()
            val id = meal.text("id") ?: continue
            val link = byMealie[id]
            val entity = link?.let { dao.get(it.localId) }
            val theirs = said(meal, localRecipe)
            when {
                link == null -> {
                    adopt(meal, theirs)
                }

                entity == null -> {
                    orMissing { api.deleteMealPlanEntry(id.toInt()) }
                    round.links.deleteLink(MealieKind.Plan, link.localId)
                }

                else -> {
                    merge(link, entity, meal, theirs, localRecipe, mealieRecipe)
                }
            }
        }
        val listed = server.mapNotNullTo(mutableSetOf()) { it.text("id") }
        for (link in links.filter { it.mealieId !in listed }) {
            val entity = dao.get(link.localId)
            // A meal outside what Mealie was asked for is not gone.
            if (entity != null && LocalDate.parse(entity.day) !in from..to) continue
            round.transaction {
                if (entity != null && entity.updatedAt == link.localVersion) dao.delete(entity.id)
                round.links.deleteLink(MealieKind.Plan, link.localId)
            }
        }
        val linked = round.links.links(MealieKind.Plan).mapTo(mutableSetOf()) { it.localId }
        for (entity in dao.range(from.toString(), to.toString()).filter { it.id !in linked }) make(entity, mealieRecipe)
    }

    /** What a planned meal says: its day and meal, and its recipe, or its own words. */
    private data class Said(
        val day: String,
        val meal: String,
        val recipe: String?,
        val title: String,
        val note: String,
    )

    private fun said(meal: JsonObject, localRecipe: Map<String, String>) =
        Said(
            day = meal.text("date").orEmpty().take(DATE_LENGTH),
            meal = mealTypeOf(meal.text("entryType")).name,
            recipe = meal.text("recipeId")?.let { localRecipe[it] ?: "mealie:$it" },
            title = meal.text("title").orEmpty().trim(),
            note = meal.text("text").orEmpty().trim(),
        )

    private fun said(entity: MealPlanEntity) = Said(entity.day, entity.meal, entity.recipeId, entity.title.trim(), entity.note.trim())

    /** A meal of Mealie's new to the phone: one the phone planned alike, not linked yet, is the same, else it comes to the phone. */
    private suspend fun adopt(meal: JsonObject, theirs: Said) {
        val id = meal.text("id").orEmpty()
        round.transaction {
            val linked = round.links.links(MealieKind.Plan).mapTo(mutableSetOf()) { it.localId }
            val same = dao.range(theirs.day, theirs.day).firstOrNull { it.id !in linked && said(it) == theirs }
            // A meal of a recipe the phone does not have waits until the recipe comes.
            if (same == null && theirs.recipe?.startsWith("mealie:") == true) return@transaction
            val entity = same ?: entityOf(UUID.randomUUID().toString(), theirs, round.now()).also { dao.insert(it) }
            round.links.upsertLinks(listOf(MealieLink(MealieKind.Plan, entity.id, id, entity.updatedAt, meal.toString())))
        }
    }

    private suspend fun merge(
        link: MealieLink,
        entity: MealPlanEntity,
        meal: JsonObject,
        theirs: Said,
        localRecipe: Map<String, String>,
        mealieRecipe: Map<String, String>,
    ) {
        val agreed = link.base?.let { said(it.json(), localRecipe) }
        val changedThere = agreed?.let { it != theirs } ?: (said(entity) != theirs)
        val changedHere = entity.updatedAt != link.localVersion
        when {
            changedHere && changedThere && said(entity) != theirs -> {
                val mealieNewer = (instantOf(meal.text("updatedAt"))?.toEpochMilli() ?: 0L) > entity.updatedAt
                when {
                    // Mealie's meal names a recipe the phone does not have yet: both wait until it comes.
                    mealieNewer && theirs.recipe?.startsWith("mealie:") == true -> {
                        Unit
                    }

                    mealieNewer -> {
                        take(link, entity, meal, theirs, beside = said(entity))
                    }

                    else -> {
                        // Mealie's version is kept beside the phone's before the phone's goes, as the one they last agreed on.
                        val agreed = link.copy(base = meal.toString())
                        round.transaction {
                            keepBeside(theirs)
                            round.links.upsertLinks(listOf(agreed))
                        }
                        push(agreed, entity, meal, mealieRecipe)
                    }
                }
            }

            changedHere -> {
                push(link, entity, meal, mealieRecipe)
            }

            changedThere -> {
                take(link, entity, meal, theirs)
            }

            link.base == null -> {
                round.links.upsertLinks(listOf(link.copy(base = meal.toString())))
            }
        }
    }

    /** Takes Mealie's [meal] onto the phone; where the phone's version lost, it stays [beside], in the same go. */
    private suspend fun take(
        link: MealieLink,
        entity: MealPlanEntity,
        meal: JsonObject,
        theirs: Said,
        beside: Said? = null,
    ) {
        // A meal of a recipe the phone does not have stays as it is, until the recipe comes.
        if (theirs.recipe?.startsWith("mealie:") == true) return
        val now = round.now()
        round.transaction {
            if (dao.get(entity.id)?.updatedAt != entity.updatedAt) return@transaction
            dao.upsert(entityOf(entity.id, theirs, now).copy(createdAt = entity.createdAt))
            round.links.upsertLinks(listOf(link.copy(localVersion = now, base = meal.toString())))
            beside?.let { keepBeside(it) }
        }
    }

    private suspend fun push(link: MealieLink, entity: MealPlanEntity, meal: JsonObject, mealieRecipe: Map<String, String>) {
        val recipe = entity.recipeId?.let { mealieRecipe[it] ?: return }
        val sent = api.updateMealPlanEntry(link.mealieId.toInt(), JsonObject(meal + fields(entity, recipe)))
        round.links.upsertLinks(listOf(link.copy(localVersion = entity.updatedAt, base = sent.toString())))
    }

    /** Plans the phone's [entity] in Mealie, once its recipe is there. */
    private suspend fun make(entity: MealPlanEntity, mealieRecipe: Map<String, String>) {
        val recipe = entity.recipeId?.let { mealieRecipe[it] ?: return }
        val made = api.createMealPlanEntry(CreateMealPlanDto(entity.day, entity.mealType().mealieName, entity.title, entity.note, recipe))
        round.links.upsertLinks(
            listOf(MealieLink(MealieKind.Plan, entity.id, made.text("id").orEmpty(), entity.updatedAt, made.toString())),
        )
    }

    /** Keeps the version of a meal that lost beside the other, as a meal of its own. */
    private suspend fun keepBeside(version: Said) {
        if (version.recipe?.startsWith("mealie:") == true) return
        dao.insert(entityOf(UUID.randomUUID().toString(), version, round.now()))
    }

    private fun fields(entity: MealPlanEntity, recipe: String?): Map<String, kotlinx.serialization.json.JsonElement> =
        mapOf(
            "date" to JsonPrimitive(entity.day),
            "entryType" to JsonPrimitive(entity.mealType().mealieName),
            "title" to JsonPrimitive(entity.title),
            "text" to JsonPrimitive(entity.note),
            "recipeId" to (recipe?.let(::JsonPrimitive) ?: JsonNull),
        )

    private fun entityOf(id: String, said: Said, now: Long) =
        MealPlanEntity(id, said.day, said.meal, said.recipe, said.title, said.note, now, now)

    private fun MealPlanEntity.mealType(): MealType = MealType.entries.firstOrNull { it.name == meal } ?: MealType.Dinner

    private fun String.json(): JsonObject = MealieJson.parseToJsonElement(this).jsonObject

    private companion object {
        const val PAST_DAYS = 35L
        const val AHEAD_DAYS = 183L
        const val DATE_LENGTH = 10
    }
}
