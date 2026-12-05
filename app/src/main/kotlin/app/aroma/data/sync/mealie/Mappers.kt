package app.aroma.data.sync.mealie

import app.aroma.core.format.recipeTime
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.LinkedRecipe
import app.aroma.core.model.MealType
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/*
 * Mealie data to local models. Mealie ids never reach local data; callers map them to local ids.
 */

/** Prefers Mealie 3's seconds over the text of older servers and imports. */
internal fun timeOf(seconds: Int?, text: String?): RecipeTime? {
    if (seconds != null &&
        seconds > 0
    ) {
        return RecipeTime(minutes = ((seconds + SECONDS_PER_MINUTE / 2) / SECONDS_PER_MINUTE).coerceAtLeast(1))
    }
    return recipeTime(text)
}

/** Mealie 2.0 has no servings field; the count is the leading number of the yield text there. */
internal fun servingsFrom(servings: Double?, yieldText: String?): Double =
    servings ?: yieldText?.trim()?.let {
        LeadingNumber
            .find(it)
            ?.value
            ?.replace(',', '.')
            ?.toDoubleOrNull()
    } ?: 0.0

private val LeadingNumber = Regex("""^\d+(?:[.,]\d+)?""")

/** Joins the amount newer servers keep apart ("1" and "Blech") into one yield text. */
internal fun yieldTextOf(quantity: Double?, text: String?): String? {
    val written = text?.trim().orEmpty()
    val amount = quantity?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
    return listOfNotNull(amount, written.takeIf { it.isNotEmpty() }).joinToString(" ").takeIf { it.isNotEmpty() }
}

/** Parses Mealie timestamps with or without zone ("2026-11-24T18:30:00", "…Z", "…+00:00"); no zone means UTC. */
internal fun instantOf(value: String?): Instant? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC) }.getOrNull()
        ?: runCatching { LocalDate.parse(text.take(DATE_LENGTH)).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
}

/** The photo key, which changes with each photo; null if there is none (Mealie may send "false"). */
internal fun imageKey(image: String?): String? = image?.takeIf { it.isNotBlank() && it != "false" }

/** Maps Mealie organizers to local ones. */
internal fun interface OrganizerMap {
    fun of(kind: MealieKind, organizer: OrganizerDto): Organizer?
}

/** Content only; the caller adds rating, favorite and last cooked. */
internal fun RecipeDto.toRecipe(
    id: String,
    organizers: OrganizerMap,
    photo: Photo?,
    createdAt: Instant,
    updatedAt: Instant,
): Recipe =
    Recipe(
        id = id,
        name = name,
        description = description.orEmpty(),
        photo = photo,
        totalTime = timeOf(totalTimeSeconds, totalTime),
        prepTime = timeOf(prepTimeSeconds, prepTime),
        cookTime = timeOf(performTimeSeconds, performTime ?: cookTime),
        servings = servingsFrom(recipeServings, recipeYield),
        yieldText = yieldTextOf(recipeYieldQuantity, recipeYield),
        categories = recipeCategory.mapNotNull { organizers.of(MealieKind.Category, it) },
        tags = tags.mapNotNull { organizers.of(MealieKind.Tag, it) },
        tools = tools.mapNotNull { organizers.of(MealieKind.Tool, it) },
        sourceUrl = orgURL?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
        ingredients = recipeIngredient.map { it.toIngredient() },
        steps =
            recipeInstructions.orEmpty().mapNotNull { step ->
                step.text?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
                    Step(
                        id = step.id ?: UUID.randomUUID().toString(),
                        title = step.title?.trim()?.takeIf { it.isNotEmpty() },
                        text = text,
                        ingredientIds = step.ingredientReferences.mapNotNull { it.referenceId },
                        durationSeconds = step.durationSeconds?.takeIf { it > 0 },
                    )
                }
            },
        notes =
            notes.orEmpty().mapNotNull { note ->
                val text = note.text.orEmpty().trim()
                if (text.isEmpty() && note.title.isNullOrBlank()) null else RecipeNote(note.title.orEmpty().trim(), text)
            },
        // Kept regardless of Mealie's setting for showing nutrition.
        nutrition = nutrition?.toValues().orEmpty(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

/** Uses the reference id as the ingredient id, so steps keep pointing at it. */
internal fun IngredientDto.toIngredient(): Ingredient {
    val unit = unit?.toUnit()
    val food = food?.toFood()
    val parsed = unit != null || food != null
    return Ingredient(
        id = referenceId ?: UUID.randomUUID().toString(),
        section = title?.trim()?.takeIf { it.isNotEmpty() },
        quantity = quantity ?: 0.0,
        unit = unit,
        food = food,
        // An unparsed line is all in its note, or only in its display text.
        note =
            if (parsed) {
                note.orEmpty()
            } else {
                note?.takeIf { it.isNotBlank() } ?: display?.takeIf { it.isNotBlank() }
                    ?: originalText.orEmpty()
            },
        linkedRecipe = referencedRecipe?.name?.takeIf { it.isNotBlank() }?.let(::LinkedRecipe),
    )
}

internal fun UnitDto.toUnit(): IngredientUnit? =
    name.takeIf { it.isNotBlank() }?.let {
        IngredientUnit(
            name = it,
            pluralName = pluralName,
            abbreviation = abbreviation.orEmpty(),
            pluralAbbreviation = pluralAbbreviation,
            useAbbreviation = useAbbreviation,
            useFraction = fraction,
            standardQuantity = standardQuantity,
            standardUnit = standardUnit,
        )
    }

internal fun FoodDto.toFood(): IngredientFood? =
    name.takeIf { it.isNotBlank() }?.let { IngredientFood(it, pluralName, label?.name?.takeIf { label -> label.isNotBlank() }) }

private fun NutritionDto.toValues(): List<NutritionValue> =
    listOf(
        NutritionKind.Calories to calories,
        NutritionKind.Protein to proteinContent,
        NutritionKind.Fat to fatContent,
        NutritionKind.SaturatedFat to saturatedFatContent,
        NutritionKind.Carbohydrates to carbohydrateContent,
        NutritionKind.Sugar to sugarContent,
        NutritionKind.Fiber to fiberContent,
        NutritionKind.Sodium to sodiumContent,
        NutritionKind.Cholesterol to cholesterolContent,
    ).mapNotNull { (kind, value) -> value?.takeIf { it.isNotBlank() }?.let { NutritionValue(kind, it.trim()) } }

internal fun nutritionField(kind: NutritionKind): String =
    when (kind) {
        NutritionKind.Calories -> "calories"
        NutritionKind.Protein -> "proteinContent"
        NutritionKind.Fat -> "fatContent"
        NutritionKind.SaturatedFat -> "saturatedFatContent"
        NutritionKind.Carbohydrates -> "carbohydrateContent"
        NutritionKind.Sugar -> "sugarContent"
        NutritionKind.Fiber -> "fiberContent"
        NutritionKind.Sodium -> "sodiumContent"
        NutritionKind.Cholesterol -> "cholesterolContent"
    }

internal val NutritionFields: List<String> = NutritionKind.entries.map(::nutritionField)

internal fun mealTypeOf(value: String?): MealType =
    when (value) {
        "breakfast" -> MealType.Breakfast
        "lunch" -> MealType.Lunch
        "side" -> MealType.Side
        "snack" -> MealType.Snack
        "drink" -> MealType.Drink
        "dessert" -> MealType.Dessert
        else -> MealType.Dinner
    }

internal val MealType.mealieName: String
    get() =
        when (this) {
            MealType.Breakfast -> "breakfast"
            MealType.Lunch -> "lunch"
            MealType.Dinner -> "dinner"
            MealType.Side -> "side"
            MealType.Snack -> "snack"
            MealType.Drink -> "drink"
            MealType.Dessert -> "dessert"
        }

/** One parsed part of a cookbook filter; [joinedBy] links it to the previous part. */
internal data class RulePart(
    val attribute: String?,
    val operator: String?,
    val values: List<String>,
    val joinedBy: String? = null,
)

internal fun QueryFilterPartDto.toPart() =
    RulePart(
        attribute = attributeName,
        operator = relationalOperator,
        values =
            when (val found = value) {
                is JsonArray -> found.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> listOfNotNull(found.contentOrNull)
                else -> emptyList()
            },
        joinedBy = logicalOperator,
    )

/** Resolves a filter value, by Mealie id, slug or name, to a local category or tag id. */
internal fun interface RuleOrganizers {
    fun find(kind: OrganizerKind, key: String, value: String): String?
}

/**
 * An empty filter is [CookbookRule.Everything]. Only AND-joined category and tag conditions on known organizers become
 * [CookbookRule.Filed]; anything else, including a filter Mealie couldn't parse, is [CookbookRule.Own].
 */
internal fun cookbookRule(parts: List<RulePart>, written: String, organizers: RuleOrganizers): CookbookRule {
    if (parts.isEmpty()) return if (written.isBlank()) CookbookRule.Everything else CookbookRule.Own
    val conditions =
        parts.mapIndexed { index, part ->
            // OR can't be expressed as a filing rule.
            if (index > 0 && !part.joinedBy.equals("AND", ignoreCase = true)) return CookbookRule.Own
            condition(part, organizers) ?: return CookbookRule.Own
        }
    return CookbookRule.Filed(conditions)
}

private fun condition(part: RulePart, organizers: RuleOrganizers): FilingCondition? {
    val attribute = part.attribute?.trim()?.lowercase() ?: return null
    val kind =
        when (attribute.substringBefore('.')) {
            "recipe_category", "recipecategory" -> OrganizerKind.Category
            "tags" -> OrganizerKind.Tag
            else -> return null
        }
    val key = attribute.substringAfter('.', missingDelimiterValue = "").takeIf { it in RuleKeys } ?: return null
    val match =
        when (part.operator?.trim()?.uppercase()) {
            "IN", "IS", "=" -> FilingCondition.Match.AnyOf
            "CONTAINS ALL" -> FilingCondition.Match.AllOf
            "NOT IN", "IS NOT", "<>" -> FilingCondition.Match.NoneOf
            else -> return null
        }
    val values = part.values.filter { it.isNotBlank() }
    if (values.isEmpty()) return null
    val ids = values.map { organizers.find(kind, key, it.trim()) ?: return null }
    return FilingCondition(kind, match, ids.distinct())
}

private val RuleKeys = setOf("id", "slug", "name")

private const val SECONDS_PER_MINUTE = 60

/** Length of the date part, "2026-11-24". */
private const val DATE_LENGTH = 10
