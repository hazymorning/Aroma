package app.aroma.data.ai

import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.onOneLine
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
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import java.util.UUID

/** A recipe as the AI gets it and gives it back. What no recipe would hold, such as a line as long as a page, is left out. */
@Serializable
internal class AiRecipe(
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
    /** Null without a name, or with neither ingredients nor steps. */
    private fun toRecipe(): Recipe? {
        val title = name.limited(MAX_NAME)
        val read = ingredients.take(MAX_LINES).map { it.toIngredient() }
        val lines = read.filterNotNull()
        val made = steps.take(MAX_LINES).mapNotNull { it.toStep(read) }
        if (!found || title == null || (lines.isEmpty() && made.isEmpty())) return null
        return Recipe(
            id = "",
            name = title,
            description = description.limitedText(MAX_DESCRIPTION).orEmpty(),
            servings = servings?.takeIf { it > 0 && it <= MAX_SERVINGS } ?: 0.0,
            yieldText = yieldText.limited(MAX_WORD),
            prepTime = time(prepMinutes),
            cookTime = time(cookMinutes),
            totalTime = time(totalMinutes),
            ingredients = lines.withHeadingsOnce({ it.section }) { it.copy(section = null) },
            steps = made.withHeadingsOnce({ it.title }) { it.copy(title = null) },
            notes = notes.take(MAX_NOTES).mapNotNull { it.limitedText(MAX_STEP) }.map { RecipeNote(text = it) },
            categories = organizers(categories),
            tags = organizers(tags),
        )
    }

    /** The AI names a heading on every line or step below it, Aroma only on the first. */
    private fun <T> List<T>.withHeadingsOnce(heading: (T) -> String?, plain: (T) -> T): List<T> =
        mapIndexed { index, line -> if (index > 0 && heading(line) == heading(get(index - 1))) plain(line) else line }

    private fun time(minutes: Int?): RecipeTime? = minutes?.takeIf { it in 1..MAX_MINUTES }?.let { RecipeTime(it) }

    private fun organizers(names: List<String>): List<Organizer> =
        names.take(MAX_ORGANIZERS).mapNotNull { it.limited(MAX_WORD) }.map(Organizer::new)

    companion object {
        private val Reader =
            Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
                isLenient = true
            }
        private val Writer = Json { encodeDefaults = true }

        fun read(answer: String): Recipe? =
            try {
                val json = answer.trim { it == '`' || it.isWhitespace() }.removePrefix("json")
                Reader.decodeFromString(serializer(), json).toRecipe()
            } catch (error: IllegalArgumentException) {
                throw AromaError.AiFailed(Reason.Unreadable, error)
            }

        fun write(recipe: Recipe): String = Writer.encodeToString(serializer(), of(recipe))

        private fun of(recipe: Recipe): AiRecipe {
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
                    recipe.ingredients
                        .runningReduce { before, line -> line.copy(section = line.section ?: before.section) }
                        .map(AiIngredient::of),
                steps = recipe.steps.map { step -> AiStep(step.title, step.text, step.ingredientIds.mapNotNull(places::get)) },
                notes = recipe.notes.map(RecipeNote::inOneText),
                categories = recipe.categories.map { it.name },
                tags = recipe.tags.map { it.name },
            )
        }
    }
}

/** Every line of a section names its [section]. [unit] and [food] are written as the recipe shows them. */
@Serializable
internal class AiIngredient(
    val section: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val food: String? = null,
    val note: String? = null,
    val text: String = "",
) {
    fun toIngredient(): Ingredient? {
        val line = text.limited(MAX_LINE) ?: return null
        val id = UUID.randomUUID().toString()
        val section = section.limited(MAX_WORD)
        val food = food.limited(MAX_WORD) ?: return Ingredient(id, section, note = line)
        return Ingredient(
            id = id,
            section = section,
            quantity = quantity?.takeIf { it > 0 && it <= MAX_QUANTITY } ?: 0.0,
            unit = unit.limited(MAX_WORD)?.let { IngredientUnit(it) },
            food = IngredientFood(food),
            note = note.limited(MAX_LINE).orEmpty(),
        )
    }

    companion object {
        fun of(ingredient: Ingredient): AiIngredient {
            val line = IngredientFormatter.format(ingredient, 1.0, Locale.ROOT)
            return AiIngredient(
                section = ingredient.section,
                quantity = ingredient.quantity.takeIf { it > 0 },
                unit = line.unit.takeIf { ingredient.unit != null },
                food = line.text.takeIf { ingredient.food != null },
                note = ingredient.note.ifEmpty { null },
                text = line.toPlainText(),
            )
        }
    }
}

@Serializable
internal class AiStep(val title: String? = null, val text: String = "", val ingredients: List<Int> = emptyList()) {
    fun toStep(lines: List<Ingredient?>): Step? {
        val text = text.limitedText(MAX_STEP) ?: return null
        val used = ingredients.mapNotNull { lines.getOrNull(it)?.id }.distinct()
        return Step(UUID.randomUUID().toString(), title.limited(MAX_WORD), text, used)
    }
}

/** The AI knows no titles of notes, so a title comes first in the text. */
internal fun RecipeNote.inOneText(): String = listOf(title, text).filter { it.isNotBlank() }.joinToString("\n")

private fun String?.limited(max: Int): String? = this?.onOneLine()?.limitedText(max)

private fun String.limitedText(max: Int): String? = trim().takeIf { it.isNotEmpty() && it.length <= max }

internal val AiRecipeSchema: JsonObject = schemaOf(AiRecipe.serializer().descriptor)

@OptIn(ExperimentalSerializationApi::class)
private fun schemaOf(type: SerialDescriptor): JsonObject {
    val name =
        when (type.kind) {
            StructureKind.CLASS -> "object"
            StructureKind.LIST -> "array"
            PrimitiveKind.STRING -> "string"
            PrimitiveKind.BOOLEAN -> "boolean"
            PrimitiveKind.INT -> "integer"
            PrimitiveKind.DOUBLE -> "number"
            else -> error("No schema for ${type.serialName}")
        }
    val schema =
        buildJsonObject {
            put("type", name)
            if (type.kind == StructureKind.LIST) put("items", schemaOf(type.getElementDescriptor(0)))
            if (type.kind == StructureKind.CLASS) {
                putJsonObject("properties") {
                    type.elementNames.zip(type.elementDescriptors).forEach { (name, field) -> put(name, schemaOf(field)) }
                }
                putJsonArray("required") { type.elementNames.forEach { add(it) } }
                put("additionalProperties", false)
            }
        }
    if (!type.isNullable) return schema
    return buildJsonObject {
        putJsonArray("anyOf") {
            add(schema)
            addJsonObject { put("type", "null") }
        }
    }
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
