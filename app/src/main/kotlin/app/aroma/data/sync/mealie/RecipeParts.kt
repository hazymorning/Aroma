package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.data.local.nameKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.UUID

/*
 * Per-part recipe comparison, so changes to different parts on each side both survive a merge. Parts compare
 * by content, never by ids or storage format, so a recipe sent to Mealie and read back compares equal.
 */

/** Merge units; ingredients and steps form one part ([Method]) because steps reference ingredients. */
internal enum class RecipePart { Name, Description, Times, Yield, Categories, Tags, Tools, Source, Method, Notes, Nutrition }

/**
 * Optional fields the server stores, detected from a recipe's JSON. Fields it lacks are left out of comparisons,
 * as they would never round-trip.
 */
internal data class ServerKeeps(val servings: Boolean, val stepTimes: Boolean) {
    companion object {
        fun of(json: JsonObject) =
            ServerKeeps(
                servings = "recipeServings" in json,
                stepTimes = json["recipeInstructions"].objects().any { "durationSeconds" in it },
            )
    }
}

/** Comparable value of [part]; organizers compare by [organizerKey], so a rename is no change. */
internal fun Recipe.said(part: RecipePart, keeps: ServerKeeps, organizerKey: (Organizer) -> String): Any? =
    when (part) {
        RecipePart.Name -> {
            name.trim()
        }

        RecipePart.Description -> {
            description.trim()
        }

        RecipePart.Times -> {
            listOf(prepTime.said(), cookTime.said(), totalTime.said())
        }

        RecipePart.Yield -> {
            if (keeps.servings) servings to yieldText?.trim()?.takeIf { it.isNotEmpty() } else yieldLine()
        }

        RecipePart.Categories -> {
            categories.mapTo(mutableSetOf(), organizerKey)
        }

        RecipePart.Tags -> {
            tags.mapTo(mutableSetOf(), organizerKey)
        }

        RecipePart.Tools -> {
            tools.mapTo(mutableSetOf(), organizerKey)
        }

        RecipePart.Source -> {
            sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        }

        RecipePart.Method -> {
            method(keeps)
        }

        RecipePart.Notes -> {
            notes.map { it.title.trim() to it.text.trim() }.filter { (title, text) ->
                title.isNotEmpty() ||
                    text.isNotEmpty()
            }
        }

        RecipePart.Nutrition -> {
            nutrition.filter { it.value.isNotBlank() }.associate { it.kind to it.value.trim() }
        }
    }

/** Whether [part] is empty, as in a recipe just created in Mealie. */
internal fun Recipe.saysNothing(part: RecipePart): Boolean =
    when (part) {
        RecipePart.Name -> name.isBlank()
        RecipePart.Description -> description.isBlank()
        RecipePart.Times -> listOf(prepTime, cookTime, totalTime).all { it == null || it.isEmpty }
        RecipePart.Yield -> servings <= 0.0 && yieldText.isNullOrBlank()
        RecipePart.Categories -> categories.isEmpty()
        RecipePart.Tags -> tags.isEmpty()
        RecipePart.Tools -> tools.isEmpty()
        RecipePart.Source -> sourceUrl.isNullOrBlank()
        RecipePart.Method -> ingredients.isEmpty() && steps.isEmpty()
        RecipePart.Notes -> notes.all { it.title.isBlank() && it.text.isBlank() }
        RecipePart.Nutrition -> nutrition.all { it.value.isBlank() }
    }

/** Copies [part] from [from]. */
internal fun Recipe.with(part: RecipePart, from: Recipe): Recipe =
    when (part) {
        RecipePart.Name -> copy(name = from.name)
        RecipePart.Description -> copy(description = from.description)
        RecipePart.Times -> copy(prepTime = from.prepTime, cookTime = from.cookTime, totalTime = from.totalTime)
        RecipePart.Yield -> copy(servings = from.servings, yieldText = from.yieldText)
        RecipePart.Categories -> copy(categories = from.categories)
        RecipePart.Tags -> copy(tags = from.tags)
        RecipePart.Tools -> copy(tools = from.tools)
        RecipePart.Source -> copy(sourceUrl = from.sourceUrl)
        RecipePart.Method -> copy(ingredients = keptLines(from.ingredients), steps = from.steps)
        RecipePart.Notes -> copy(notes = from.notes)
        RecipePart.Nutrition -> copy(nutrition = from.nutrition)
    }

/**
 * Mealie's [taken] lines, replacing each that reads like a local line with that line under Mealie's id. Mealie
 * stores sent lines as text, so this keeps the local amount, unit and food; Mealie's steps reference its ids.
 */
private fun Recipe.keptLines(taken: List<Ingredient>): List<Ingredient> {
    val own = ingredients.groupBy { it.said() }.mapValues { it.value.toMutableList() }
    return taken.map { line -> own[line.said()]?.removeFirstOrNull()?.copy(id = line.id) ?: line }
}

/** An ingredient line as compared. */
internal data class SaidLine(val section: String?, val text: String)

internal fun Ingredient.said() = SaidLine(section?.trim()?.takeIf { it.isNotEmpty() }, IngredientLines.line(this, Locale.ROOT).trim())

/** A step as compared; ingredients by position, since ids differ between the sides. */
private data class SaidStep(
    val title: String?,
    val text: String,
    val uses: List<Int>,
    val seconds: Int?,
)

private fun Recipe.method(keeps: ServerKeeps): Pair<List<SaidLine>, List<SaidStep>> {
    val places = ingredients.withIndex().associate { (index, line) -> line.id to index }
    val steps =
        steps.map { step ->
            SaidStep(
                title = step.title?.trim()?.takeIf { it.isNotEmpty() },
                text = step.text.trim(),
                uses =
                    step.ingredientIds
                        .mapNotNull { places[it] }
                        .distinct()
                        .sorted(),
                seconds = step.durationSeconds?.takeIf { keeps.stepTimes && it > 0 },
            )
        }
    return ingredients.map { it.said() } to steps
}

private fun RecipeTime?.said(): String? {
    if (this == null || isEmpty) return null
    minutes?.takeIf { it > 0 }?.let { return "$it min" }
    return text?.trim()
}

/** The yield as one text, for servers without a servings field. */
private fun Recipe.yieldLine(): String? = yieldText?.trim()?.takeIf { it.isNotEmpty() } ?: servings.takeIf { it > 0 }?.let(::number)

/** Whole numbers without a decimal point. */
internal fun number(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

/**
 * Builds a patch of [parts] onto Mealie's [base]. Lines that match [base] go back as Mealie has them;
 * others go as text, since Mealie accepts foods and units only by its own ids.
 */
internal class RecipePatch(
    private val keeps: ServerKeeps,
    private val durationText: (Int) -> String,
    /** Mealie's JSON for a local organizer; null if Mealie doesn't have it yet. */
    private val organizer: (RecipePart, Organizer) -> JsonObject?,
) {
    fun build(recipe: Recipe, base: JsonObject, parts: Set<RecipePart>): JsonObject =
        buildJsonObject {
            for (part in parts) {
                when (part) {
                    RecipePart.Name -> put("name", recipe.name.trim())
                    RecipePart.Description -> put("description", recipe.description.trim())
                    RecipePart.Times -> times(recipe)
                    RecipePart.Yield -> yield(recipe)
                    RecipePart.Categories -> put("recipeCategory", organizers(RecipePart.Categories, recipe.categories))
                    RecipePart.Tags -> put("tags", organizers(RecipePart.Tags, recipe.tags))
                    RecipePart.Tools -> put("tools", organizers(RecipePart.Tools, recipe.tools))
                    RecipePart.Source -> put("orgURL", recipe.sourceUrl?.trim()?.let(::JsonPrimitive) ?: JsonNull)
                    RecipePart.Method -> method(recipe, base)
                    RecipePart.Notes -> put("notes", notes(recipe))
                    RecipePart.Nutrition -> put("nutrition", nutrition(recipe, base))
                }
            }
        }

    private fun JsonObjectBuilder.times(recipe: Recipe) {
        for ((field, time) in listOf("prepTime" to recipe.prepTime, "performTime" to recipe.cookTime, "totalTime" to recipe.totalTime)) {
            val minutes = time?.minutes?.takeIf { it > 0 }
            val text = minutes?.let { durationText(it * SECONDS_PER_MINUTE) } ?: time?.text?.trim()?.takeIf { it.isNotEmpty() }
            put(field, text?.let(::JsonPrimitive) ?: JsonNull)
            put("${field}Seconds", minutes?.let { JsonPrimitive(it * SECONDS_PER_MINUTE) } ?: JsonNull)
        }
    }

    private fun JsonObjectBuilder.yield(recipe: Recipe) {
        val text = recipe.yieldText?.trim()?.takeIf { it.isNotEmpty() }
        if (keeps.servings) {
            put("recipeServings", recipe.servings.coerceAtLeast(0.0))
            put("recipeYieldQuantity", 0.0)
            put("recipeYield", text.orEmpty())
        } else {
            put("recipeYield", recipe.yieldLine().orEmpty())
        }
    }

    private fun organizers(part: RecipePart, chosen: List<Organizer>): JsonArray =
        buildJsonArray { chosen.mapNotNull { organizer(part, it) }.forEach { add(it) } }

    private fun JsonObjectBuilder.method(recipe: Recipe, base: JsonObject) {
        val unused =
            base["recipeIngredient"]
                .objects()
                .groupBy { MealieJson.decodeFromJsonElement(IngredientDto.serializer(), it).toIngredient().said() }
                .mapValues { it.value.toMutableList() }
        val sent = mutableMapOf<String, String>()
        val lines =
            recipe.ingredients.map { ingredient ->
                val kept = unused[ingredient.said()]?.removeFirstOrNull()
                val reference = kept?.text("referenceId") ?: ingredient.id.takeIf(::isUuid4) ?: UUID.randomUUID().toString()
                sent[ingredient.id] = reference
                kept ?: textLine(ingredient, reference)
            }
        put("recipeIngredient", JsonArray(lines))
        val baseSteps = base["recipeInstructions"].objects()
        val steps =
            recipe.steps.map { step ->
                val same =
                    baseSteps.firstOrNull {
                        it.text("text")?.trim() == step.text.trim() &&
                            it.text("title").orEmpty() == step.title.orEmpty()
                    }
                buildJsonObject {
                    put("id", UUID.randomUUID().toString())
                    put("title", step.title.orEmpty())
                    put("text", step.text)
                    // Preserve step fields Aroma doesn't model, such as the summary.
                    same?.get("summary")?.let { put("summary", it) }
                    same?.get("noteReferences")?.let { put("noteReferences", it) }
                    put(
                        "ingredientReferences",
                        buildJsonArray {
                            step.ingredientIds.mapNotNull { sent[it] }.distinct().forEach {
                                add(
                                    buildJsonObject { put("referenceId", it) },
                                )
                            }
                        },
                    )
                    put("durationSeconds", step.durationSeconds?.takeIf { it > 0 }?.let(::JsonPrimitive) ?: JsonNull)
                }
            }
        put("recipeInstructions", JsonArray(steps))
    }

    /** A text-only line; its section is sent as the title. */
    private fun textLine(ingredient: Ingredient, reference: String): JsonObject {
        val text = IngredientLines.line(ingredient, Locale.ROOT).trim()
        return buildJsonObject {
            put("referenceId", reference)
            put(
                "title",
                ingredient.section
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(::JsonPrimitive) ?: JsonNull,
            )
            put("quantity", 0)
            put("unit", JsonNull)
            put("food", JsonNull)
            put("note", text)
            put("display", text)
            put("originalText", text)
        }
    }

    private fun notes(recipe: Recipe): JsonArray =
        buildJsonArray {
            recipe.notes.filter { it.title.isNotBlank() || it.text.isNotBlank() }.forEach { note ->
                add(
                    buildJsonObject {
                        put("title", note.title.trim())
                        put("text", note.text.trim())
                    },
                )
            }
        }

    /** Sets the known nutrition fields and keeps Mealie's others. */
    private fun nutrition(recipe: Recipe, base: JsonObject): JsonObject {
        val values = recipe.nutrition.filter { it.value.isNotBlank() }.associate { it.kind to it.value.trim() }
        val known = NutritionKind.entries.associate { kind -> kind.schemaName to (values[kind]?.let(::JsonPrimitive) ?: JsonNull) }
        return JsonObject((base["nutrition"] as? JsonObject).orEmpty() + known)
    }
}

/** Mealie accepts only random (v4) UUIDs as reference ids. */
internal fun isUuid4(id: String): Boolean =
    runCatching {
        UUID.fromString(id).version() == 4 &&
            UUID.fromString(id).toString() == id.lowercase()
    }.getOrDefault(false)

internal fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

internal fun JsonObject.text(field: String): String? = (this[field] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

/** Parses a stored base or payload. */
internal fun String.json(): JsonObject = MealieJson.parseToJsonElement(this).jsonObject

private fun JsonObject?.orEmpty(): JsonObject = this ?: JsonObject(emptyMap())

/** Comparison key of a local organizer Mealie doesn't have yet. */
internal fun newOrganizerKey(organizer: Organizer) = "new:" + nameKey(organizer.name)
