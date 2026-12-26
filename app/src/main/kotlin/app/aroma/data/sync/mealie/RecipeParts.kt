package app.aroma.data.sync.mealie

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.pairedWith
import app.aroma.core.format.plain
import app.aroma.core.model.Ingredient
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * A change to one part never touches the others, so what each side changed elsewhere survives. Ingredients and steps are
 * one part, the [Method], because steps say which ingredients they use.
 */
internal enum class RecipePart { Name, Description, Times, Yield, Categories, Tags, Tools, Source, Method, Notes, Nutrition }

/** What only newer versions of Mealie store. Where one can't, the phone's value is no difference. */
internal class StoredFields(val servings: Boolean, val stepTimes: Boolean) {
    companion object {
        fun of(recipe: JsonObject) =
            StoredFields(
                servings = "recipeServings" in recipe,
                stepTimes = recipe["recipeInstructions"].objects().any { "durationSeconds" in it },
            )
    }
}

/**
 * The parts in which two recipes read differently. A category goes by the id Mealie gave it, so a new name is no
 * difference, nor is a category only the phone has.
 */
internal fun differing(one: Recipe, other: Recipe, stored: StoredFields, mealieId: (Organizer) -> String?): List<RecipePart> =
    RecipePart.entries.filter { one.content(it, stored, mealieId) != other.content(it, stored, mealieId) }

private fun Recipe.content(part: RecipePart, stored: StoredFields, mealieId: (Organizer) -> String?): Any? =
    when (part) {
        RecipePart.Name -> name.trim()
        RecipePart.Description -> description.trim()
        RecipePart.Times -> listOf(prepTime, cookTime, totalTime).map { it?.content() }
        RecipePart.Yield -> if (stored.servings) servings to yieldText.trimmedOrNull() else yieldLine()
        RecipePart.Categories -> categories.mapNotNullTo(mutableSetOf(), mealieId)
        RecipePart.Tags -> tags.mapNotNullTo(mutableSetOf(), mealieId)
        RecipePart.Tools -> tools.mapNotNullTo(mutableSetOf(), mealieId)
        RecipePart.Source -> sourceUrl.trimmedOrNull()
        RecipePart.Method -> ingredients.map { it.content() } to stepContents(stored)
        RecipePart.Notes -> writtenNotes()
        RecipePart.Nutrition -> writtenNutrition()
    }

private fun RecipeTime.content(): String? = minutes?.takeIf { it > 0 }?.let { "$it min" } ?: text.trimmedOrNull()

private fun Recipe.yieldLine(): String? = yieldText.trimmedOrNull() ?: servings.takeIf { it > 0 }?.plain()

private data class LineContent(val section: String?, val text: String)

private fun Ingredient.content() = LineContent(section.trimmedOrNull(), IngredientLines.line(this).trim())

private data class StepContent(
    val title: String?,
    val text: String,
    val ingredients: Set<Int>,
    val seconds: Int?,
)

private fun Recipe.stepContents(stored: StoredFields): List<StepContent> {
    val places = ingredients.withIndex().associate { (index, line) -> line.id to index }
    return steps.map { step ->
        StepContent(
            title = step.title.trimmedOrNull(),
            text = step.text.trim(),
            ingredients = step.ingredientIds.mapNotNull(places::get).toSet(),
            seconds = step.durationSeconds?.takeIf { stored.stepTimes && it > 0 },
        )
    }
}

private fun Recipe.writtenNotes(): List<RecipeNote> =
    notes.map { RecipeNote(it.title.trim(), it.text.trim()) }.filter { it != RecipeNote() }

private fun Recipe.writtenNutrition(): Map<NutritionKind, String> =
    nutrition.filter { it.value.isNotBlank() }.associate { it.kind to it.value.trim() }

/** Takes one [part] over from [other]. Categories only the phone has stay. */
internal fun Recipe.with(part: RecipePart, other: Recipe, mealieId: (Organizer) -> String?): Recipe {
    fun List<Organizer>.onlyHere() = filter { mealieId(it) == null }
    return when (part) {
        RecipePart.Name -> copy(name = other.name)
        RecipePart.Description -> copy(description = other.description)
        RecipePart.Times -> copy(prepTime = other.prepTime, cookTime = other.cookTime, totalTime = other.totalTime)
        RecipePart.Yield -> copy(servings = other.servings, yieldText = other.yieldText)
        RecipePart.Categories -> copy(categories = other.categories + categories.onlyHere())
        RecipePart.Tags -> copy(tags = other.tags + tags.onlyHere())
        RecipePart.Tools -> copy(tools = other.tools + tools.onlyHere())
        RecipePart.Source -> copy(sourceUrl = other.sourceUrl)
        RecipePart.Method -> copy(ingredients = keptLines(other.ingredients), steps = other.steps)
        RecipePart.Notes -> copy(notes = other.notes)
        RecipePart.Nutrition -> copy(nutrition = other.nutrition)
    }
}

/**
 * Mealie's lines. One that reads like a line of the phone stays the phone's, as Mealie only got it as text and no longer
 * knows amount, unit and food apart.
 */
private fun Recipe.keptLines(theirs: List<Ingredient>): List<Ingredient> =
    theirs.pairedWith(ingredients) { it.content() }.map { (line, own) -> own?.copy(id = line.id) ?: line }

/** Mealie's recipe with the lines of [here] where it still has the [agreed] ones, as Aroma 1.6 sent some amounts rounded. */
internal fun Recipe.withLinesOf(here: Recipe, agreed: Recipe): Recipe {
    if (here.ingredients.size != agreed.ingredients.size) return this
    val own = agreed.ingredients.zip(here.ingredients).toMap()
    val lines = ingredients.pairedWith(agreed.ingredients) { it.content() }
    return copy(ingredients = lines.map { (line, same) -> own[same]?.copy(id = line.id) ?: line })
}

/**
 * What is sent of [recipe]. An ingredient that still reads as in [base] goes back the way Mealie has it now, in [server].
 * Others go as text, since Mealie takes units and foods only by its own ids.
 */
internal class RecipePatch(
    private val recipe: Recipe,
    private val base: JsonObject,
    private val server: JsonObject,
    private val organizers: OrganizerLinks,
    private val words: SyncWords,
) {
    fun of(parts: Collection<RecipePart>): JsonObject =
        buildJsonObject {
            for (part in parts) {
                when (part) {
                    RecipePart.Name -> put("name", recipe.name.trim())
                    RecipePart.Description -> put("description", recipe.description.trim())
                    RecipePart.Times -> times()
                    RecipePart.Yield -> servings()
                    RecipePart.Categories -> put("recipeCategory", filing(recipe.categories))
                    RecipePart.Tags -> put("tags", filing(recipe.tags))
                    RecipePart.Tools -> put("tools", filing(recipe.tools))
                    RecipePart.Source -> put("orgURL", recipe.sourceUrl.trimmedOrNull())
                    RecipePart.Method -> method()
                    RecipePart.Notes -> put("notes", notes())
                    RecipePart.Nutrition -> put("nutrition", nutrition())
                }
            }
        }

    private fun JsonObjectBuilder.times() {
        for ((field, time) in listOf("prepTime" to recipe.prepTime, "performTime" to recipe.cookTime, "totalTime" to recipe.totalTime)) {
            val seconds = time?.minutes?.takeIf { it > 0 }?.let { it * SECONDS_PER_MINUTE }
            put(field, seconds?.let(words::duration) ?: time?.text.trimmedOrNull())
            put("${field}Seconds", seconds)
        }
    }

    private fun JsonObjectBuilder.servings() {
        if (StoredFields.of(server).servings) {
            put("recipeServings", recipe.servings.coerceAtLeast(0.0))
            put("recipeYieldQuantity", 0.0)
            put("recipeYield", recipe.yieldText.trimmedOrNull().orEmpty())
        } else {
            put("recipeYield", recipe.yieldLine().orEmpty())
        }
    }

    private fun filing(chosen: List<Organizer>) = JsonArray(chosen.mapNotNull(organizers::json))

    private fun JsonObjectBuilder.method() {
        val unused =
            base["recipeIngredient"].objects().groupByTo(mutableMapOf()) {
                MealieJson.decodeFromJsonElement(IngredientDto.serializer(), it).toIngredient().content()
            }
        val sent = mutableMapOf<String, String>()
        val lines =
            recipe.ingredients.map { ingredient ->
                val kept = unused[ingredient.content()]?.removeFirstOrNull()?.let(::current)
                val reference = kept?.text("referenceId") ?: UUID.randomUUID().toString()
                sent[ingredient.id] = reference
                kept ?: textLine(ingredient, reference)
            }
        put("recipeIngredient", JsonArray(lines))
        put("recipeInstructions", JsonArray(recipe.steps.map { step(it, sent) }))
    }

    /**
     * [line] as Mealie has it now, or null if something it names was deleted there. It then goes as text, which keeps the
     * words. A line that another program made may have a new id each time, and goes as it was if Mealie still has all it names.
     */
    private fun current(line: JsonObject): JsonObject? {
        val lines = server["recipeIngredient"].objects()
        val there = lines.singleOrNull { it.text("referenceId") == line.text("referenceId") } ?: line
        val known = lines.flatMap { it.namedById }.map { it.id }
        return there.takeIf { now -> now.namedById.count { it.id in known } >= line.namedById.size }
    }

    private fun textLine(ingredient: Ingredient, reference: String): JsonObject {
        val (section, text) = ingredient.content()
        return buildJsonObject {
            put("referenceId", reference)
            put("title", section)
            put("quantity", 0)
            put("note", text)
            put("originalText", text)
        }
    }

    /** A step whose words did not change keeps what Mealie knows about it beyond them, such as its summary. */
    private fun step(step: Step, references: Map<String, String>): JsonObject {
        val same =
            base["recipeInstructions"].objects().firstOrNull {
                it.text("text")?.trim() == step.text.trim() && it.text("title").orEmpty() == step.title.orEmpty()
            }
        val uses = step.ingredientIds.mapNotNull(references::get).distinct()
        return buildJsonObject {
            put("title", step.title.orEmpty())
            put("text", step.text)
            listOf("summary", "noteReferences").forEach { field -> same?.get(field)?.let { put(field, it) } }
            put("ingredientReferences", JsonArray(uses.map { reference -> buildJsonObject { put("referenceId", reference) } }))
            put("durationSeconds", step.durationSeconds?.takeIf { it > 0 })
        }
    }

    /** A note whose words did not change keeps its id, by which Mealie's steps name it. */
    private fun notes(): JsonArray {
        val known = base["notes"].objects().associateBy { RecipeNote(it.text("title").orEmpty().trim(), it.text("text").orEmpty().trim()) }
        return JsonArray(
            recipe.writtenNotes().map { note ->
                known[note] ?: buildJsonObject {
                    put("title", note.title)
                    put("text", note.text)
                }
            },
        )
    }

    /** Mealie knows more nutrition facts than Aroma. Those stay as they are. */
    private fun nutrition(): JsonObject {
        val values = recipe.writtenNutrition()
        return JsonObject(
            (base["nutrition"] as? JsonObject).orEmpty() + NutritionKind.entries.associate { it.schemaName to JsonPrimitive(values[it]) },
        )
    }
}

/** What a line of Mealie's ingredients names by its id. */
private val JsonObject.namedById: List<JsonObject>
    get() = listOf("unit", "food", "referencedRecipe").mapNotNull { this[it] as? JsonObject }

internal fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

internal fun JsonObject.text(field: String): String? = (this[field] as? JsonPrimitive)?.contentOrNull

internal fun String.json(): JsonObject = MealieJson.parseToJsonElement(this).jsonObject

internal fun String?.trimmedOrNull(): String? = this?.trim()?.ifEmpty { null }
