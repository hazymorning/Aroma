package app.aroma.data.ai

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed.Reason
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import java.util.UUID

/**
 * A recipe as an AI answers with it, in the shape [Schema] asks for. Nothing in it is trusted: [toRecipe]
 * keeps only what is within reason, and a recipe without a name, ingredients or steps is none.
 */
@Serializable
internal data class AiRecipe(
    val found: Boolean = false,
    val name: String = "",
    val description: String = "",
    val servings: Double? = null,
    val yieldText: String? = null,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val totalMinutes: Int? = null,
    val ingredients: List<AiIngredient> = emptyList(),
    val steps: List<AiStep> = emptyList(),
    val notes: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
) {
    /** The recipe, as far as it is one; null where the answer holds none. */
    fun toRecipe(): Recipe? {
        val title = name.limited(MAX_NAME) ?: return null
        val lines =
            ingredients.take(MAX_LINES).mapNotNull { line ->
                val text = line.text.limited(MAX_LINE) ?: return@mapNotNull null
                val food = line.food.limited(MAX_WORD)
                val quantity = line.quantity?.takeIf { it > 0 && it <= MAX_QUANTITY } ?: 0.0
                Ingredient(
                    id = UUID.randomUUID().toString(),
                    section = line.section.limited(MAX_WORD),
                    quantity = if (food != null) quantity else 0.0,
                    unit =
                        line.unit
                            .limited(MAX_WORD)
                            ?.takeIf { food != null }
                            ?.let { IngredientUnit(it) },
                    food = food?.let { IngredientFood(it) },
                    note = if (food != null) line.note.limited(MAX_LINE).orEmpty() else text,
                )
            }
        val made =
            steps.take(MAX_LINES).mapNotNull { step ->
                val text = step.text.limitedText(MAX_STEP) ?: return@mapNotNull null
                Step(
                    id = UUID.randomUUID().toString(),
                    title = step.title.limited(MAX_WORD),
                    text = text,
                    ingredientIds = step.ingredients.mapNotNull { lines.getOrNull(it)?.id }.distinct(),
                )
            }
        if (!found || (lines.isEmpty() && made.isEmpty())) return null
        return Recipe(
            id = "",
            name = title,
            description = description.limitedText(MAX_DESCRIPTION).orEmpty(),
            servings = servings?.takeIf { it > 0 && it <= MAX_SERVINGS } ?: 0.0,
            yieldText = yieldText.limited(MAX_WORD),
            prepTime = minutes(prepMinutes),
            cookTime = minutes(cookMinutes),
            totalTime = minutes(totalMinutes),
            ingredients = lines,
            steps = made,
            notes = notes.take(MAX_NOTES).mapNotNull { it.limitedText(MAX_STEP) }.map { RecipeNote(title = "", text = it) },
            categories = categories.take(MAX_ORGANIZERS).mapNotNull { it.limited(MAX_WORD) }.map(Organizer::new),
            tags = tags.take(MAX_ORGANIZERS).mapNotNull { it.limited(MAX_WORD) }.map(Organizer::new),
        )
    }

    private fun minutes(value: Int?): RecipeTime? = value?.takeIf { it in 1..MAX_MINUTES }?.let { RecipeTime(minutes = it) }

    companion object {
        val Reader =
            Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
                isLenient = true
            }

        /** Writes a recipe for an AI to rework: every field, as the answer has them. */
        val Writer = Json { encodeDefaults = true }

        /** [recipe] in the shape of an answer, as an AI is given a recipe to rework; its ingredients written as [locale] reads them. */
        fun of(recipe: Recipe, locale: Locale): AiRecipe {
            val places = recipe.ingredients.withIndex().associate { (index, ingredient) -> ingredient.id to index }
            return AiRecipe(
                found = true,
                name = recipe.name,
                description = recipe.description,
                servings = recipe.servings.takeIf { it > 0 },
                yieldText = recipe.yieldText,
                prepMinutes = recipe.prepTime?.minutes,
                cookMinutes = recipe.cookTime?.minutes,
                totalMinutes = recipe.totalTime?.minutes,
                ingredients =
                    recipe.ingredients.map { ingredient ->
                        AiIngredient(
                            section = ingredient.section,
                            quantity = ingredient.quantity.takeIf { it > 0 },
                            unit = ingredient.unit?.name,
                            food = ingredient.food?.name,
                            note = ingredient.note.ifEmpty { null },
                            text = IngredientLines.line(ingredient, locale),
                        )
                    },
                steps = recipe.steps.map { step -> AiStep(step.title, step.text, step.ingredientIds.mapNotNull(places::get)) },
                notes = recipe.notes.map { note -> listOf(note.title, note.text).filter(String::isNotBlank).joinToString("\n") },
                categories = recipe.categories.map { it.name },
                tags = recipe.tags.map { it.name },
            )
        }

        /**
         * The recipe an AI wrote as [answer]: JSON, perhaps in a fence of Markdown, as some write it
         * despite being asked not to; null where it found none.
         */
        fun read(answer: String): Recipe? {
            val json =
                answer
                    .trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
            val recipe =
                runCatching {
                    Reader.decodeFromString(
                        serializer(),
                        json,
                    )
                }.getOrElse { throw AromaError.AiFailed(Reason.Unreadable, it) }
            return recipe.toRecipe()
        }

        /** What the answer must look like, as JSON Schema: every field there, and nothing else. */
        val Schema: JsonObject =
            obj(
                "found" to type("boolean"),
                "name" to type("string"),
                "description" to type("string"),
                "servings" to nullable("number"),
                "yieldText" to nullable("string"),
                "prepMinutes" to nullable("integer"),
                "cookMinutes" to nullable("integer"),
                "totalMinutes" to nullable("integer"),
                "ingredients" to
                    array(
                        obj(
                            "section" to nullable("string"),
                            "quantity" to nullable("number"),
                            "unit" to nullable("string"),
                            "food" to nullable("string"),
                            "note" to nullable("string"),
                            "text" to type("string"),
                        ),
                    ),
                "steps" to array(obj("title" to nullable("string"), "text" to type("string"), "ingredients" to array(type("integer")))),
                "notes" to array(type("string")),
                "categories" to array(type("string")),
                "tags" to array(type("string")),
            )

        private fun type(name: String) = buildJsonObject { put("type", name) }

        /** A value of type [name] or none, in the form both Anthropic's and OpenAI's structured outputs take. */
        private fun nullable(name: String) =
            buildJsonObject {
                putJsonArray("anyOf") {
                    add(type(name))
                    add(type("null"))
                }
            }

        private fun array(items: JsonObject) =
            buildJsonObject {
                put("type", "array")
                put("items", items)
            }

        private fun obj(vararg fields: Pair<String, JsonObject>) =
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties") { fields.forEach { (name, schema) -> put(name, schema) } }
                put("required", JsonArray(fields.map { JsonPrimitive(it.first) }))
                put("additionalProperties", false)
            }

        private const val MAX_NAME = 200
        private const val MAX_WORD = 80
        private const val MAX_LINE = 300
        private const val MAX_STEP = 4_000
        private const val MAX_DESCRIPTION = 2_000
        private const val MAX_LINES = 150
        private const val MAX_NOTES = 20
        private const val MAX_ORGANIZERS = 10
        private const val MAX_QUANTITY = 100_000.0
        private const val MAX_SERVINGS = 1_000.0
        private const val MAX_MINUTES = 7 * 24 * 60
    }
}

@Serializable
internal data class AiIngredient(
    val section: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val food: String? = null,
    val note: String? = null,
    val text: String = "",
)

@Serializable
internal data class AiStep(val title: String? = null, val text: String = "", val ingredients: List<Int> = emptyList())

/** [this] on one line, without stray spaces, where it says anything and is no longer than [max]; else null. */
private fun String?.limited(max: Int): String? = this?.replace(Spaces, " ")?.trim()?.takeIf { it.isNotEmpty() && it.length <= max }

/** [this] with its lines, where it says anything and is no longer than [max]; else null. The importer tidies its spaces. */
private fun String?.limitedText(max: Int): String? = this?.trim()?.takeIf { it.isNotEmpty() && it.length <= max }

private val Spaces = Regex("""\s+""")
