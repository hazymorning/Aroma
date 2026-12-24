package app.aroma.data.sync.mealie

import app.aroma.core.format.plain
import app.aroma.core.format.recipeTime
import app.aroma.core.format.toNumberOrNull
import app.aroma.core.format.webLinkOrNull
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Meal
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.repository.type
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Mealie's recipe without its photo and rating, filed under what [organizer] knows of its categories, tags and tools. */
internal fun RecipeDto.toRecipe(id: String, organizer: (OrganizerDto) -> Organizer?): Recipe =
    Recipe(
        id = id,
        name = name,
        description = description.orEmpty(),
        totalTime = timeOf(totalTimeSeconds, totalTime),
        prepTime = timeOf(prepTimeSeconds, prepTime),
        cookTime = timeOf(performTimeSeconds, performTime ?: cookTime),
        servings = servingsOf(recipeServings, recipeYield),
        yieldText = yieldTextOf(recipeYieldQuantity, recipeYield),
        lastCooked = instantOf(lastMade)?.takeIf { it.isAfter(EarliestMade) },
        categories = recipeCategory.mapNotNull(organizer),
        tags = tags.mapNotNull(organizer),
        tools = tools.mapNotNull(organizer),
        sourceUrl = orgURL?.webLinkOrNull(),
        ingredients = recipeIngredient.map { it.toIngredient() },
        steps = recipeInstructions.orEmpty().mapNotNull { it.toStep() },
        notes = notes.orEmpty().map { RecipeNote(it.title.orEmpty().trim(), it.text.orEmpty().trim()) }.filter { it != RecipeNote() },
        nutrition =
            NutritionKind.entries.mapNotNull { kind ->
                nutrition?.text(kind.schemaName).trimmedOrNull()?.let { NutritionValue(kind, it) }
            },
    )

internal val RecipeDto.organizers: List<Pair<OrganizerType, OrganizerDto>>
    get() =
        recipeCategory.map { OrganizerType.Category to it } +
            tags.map { OrganizerType.Tag to it } +
            tools.map { OrganizerType.Tool to it }

/** In whole minutes. Older versions and imports have the time only as text. */
private fun timeOf(seconds: Int?, text: String?): RecipeTime? {
    if (seconds == null || seconds <= 0) return recipeTime(text)
    return RecipeTime(minutes = ((seconds + SECONDS_PER_MINUTE / 2) / SECONDS_PER_MINUTE).coerceAtLeast(1))
}

/** Mealie 2.0 has only the yield as text, such as "4 Portionen". */
private fun servingsOf(servings: Double?, yieldText: String?): Double =
    servings ?: LeadingNumber.find(yieldText.orEmpty().trim())?.value?.toNumberOrNull() ?: 0.0

private val LeadingNumber = Regex("""^\d+(?:[.,]\d+)?""")

/** Newer versions keep the "1" of "1 Blech" apart. */
private fun yieldTextOf(quantity: Double?, text: String?): String? =
    listOfNotNull(quantity?.takeIf { it > 0 }?.plain(), text.trimmedOrNull()).joinToString(" ").ifEmpty { null }

/** Reads "2026-11-24T18:30:00", "…Z", "…+00:00" and "2026-11-24". Mealie means UTC where it names no zone. */
internal fun instantOf(value: String?): Instant? {
    val text = value.trimmedOrNull() ?: return null
    return runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC) }.getOrNull()
        ?: runCatching { LocalDate.parse(text.take(DATE_LENGTH)).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
}

/** Mealie says of a recipe nobody made yet that it was made long before this. */
private val EarliestMade: Instant = Instant.parse("2000-01-01T00:00:00Z")

/** The key of a recipe's photo, which is new with every photo. Without one Mealie leaves it out or sends "false" or "no image". */
internal fun imageKey(image: String?): String? = image.trimmedOrNull()?.takeIf { it !in NoImage }

private val NoImage = setOf("false", "no image")

/**
 * Keeps Mealie's id, as its steps name their ingredients by it. A recipe used as an ingredient counts as its food. What
 * Mealie did not take apart stands in its note or, in older versions, only in the line it shows. Mealie 2.0 has the
 * amount 1 for each such line, and does not show it.
 */
internal fun IngredientDto.toIngredient(): Ingredient {
    val linked = referencedRecipe?.name?.takeIf { it.isNotBlank() }
    val unit = unit?.toUnit()
    val food = food?.toFood() ?: linked?.let { IngredientFood(it) }
    val inOnePiece = unit == null && food == null
    val quantity = quantity?.takeUnless { inOnePiece && disableAmount && it == 1.0 } ?: 0.0
    val note = if (inOnePiece && quantity == 0.0) listOf(note, display, originalText).firstOrNull { !it.isNullOrBlank() } else note
    return Ingredient(
        id = referenceId ?: UUID.randomUUID().toString(),
        section = title.trimmedOrNull(),
        quantity = quantity,
        unit = unit,
        food = food,
        note = note.orEmpty(),
        linkedRecipe = linked,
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

/** The aisles of a list by the ids of their labels, as they follow each other in the shop. */
internal val ShoppingListDto.labelOrder: List<String>
    get() = labelSettings.sortedBy { it.position }.mapNotNull { it.labelId }

internal fun ShoppingItemDto.toEntity(id: String, listId: String, aisleId: String?, now: Long): ShoppingItemEntity =
    ShoppingItemEntity(
        id = id,
        listId = listId,
        position = position,
        checked = checked,
        quantity = quantity,
        unit = unit?.toUnit(),
        food = food?.toFood(),
        note = note.orEmpty(),
        aisleId = aisleId,
        createdAt = now,
        updatedAt = now,
    )

private fun StepDto.toStep(): Step? =
    text.trimmedOrNull()?.let {
        Step(
            id = id ?: UUID.randomUUID().toString(),
            title = title.trimmedOrNull(),
            text = it,
            ingredientIds = ingredientReferences.mapNotNull { reference -> reference.referenceId },
            durationSeconds = durationSeconds?.takeIf { seconds -> seconds > 0 },
        )
    }

/** A meal Aroma does not know counts as dinner. */
internal fun mealOf(entryType: String?): Meal = Meal.entries.firstOrNull { it.mealieName == entryType } ?: Meal.Dinner

internal val Meal.mealieName: String get() = name.lowercase()

/**
 * What a cookbook collects by its filter. Without one it holds every recipe. Aroma can ask for categories and tags that
 * all have to fit; for any other filter the cookbook holds what Mealie finds with it ([CookbookRule.Own]).
 */
internal fun cookbookRule(book: CookbookDto, organizers: OrganizerLinks): CookbookRule {
    val parts = book.queryFilter?.parts.orEmpty()
    if (parts.isEmpty()) return if (book.queryFilterString.isBlank()) CookbookRule.Everything else CookbookRule.Own
    if (parts.drop(1).any { !it.logicalOperator.equals("AND", ignoreCase = true) }) return CookbookRule.Own
    return CookbookRule.Filed(parts.map { it.condition(organizers) ?: return CookbookRule.Own })
}

private fun QueryFilterPartDto.condition(organizers: OrganizerLinks): FilingCondition? {
    val field = attributeName.orEmpty().trim().lowercase()
    val kind =
        when (field.substringBefore('.')) {
            "recipe_category", "recipecategory" -> OrganizerKind.Category
            "tags" -> OrganizerKind.Tag
            else -> return null
        }
    val match =
        when (relationalOperator.orEmpty().trim().uppercase()) {
            "IN", "IS", "=" -> FilingCondition.Match.AnyOf
            "CONTAINS ALL" -> FilingCondition.Match.AllOf
            "NOT IN", "IS NOT", "<>" -> FilingCondition.Match.NoneOf
            else -> return null
        }
    val named = ((value as? JsonArray) ?: listOfNotNull(value)).mapNotNull { (it as? JsonPrimitive)?.contentOrNull.trimmedOrNull() }
    val key = field.substringAfter('.', "")
    val ids = named.map { organizers.find(kind.type, key, it)?.id ?: return null }.distinct()
    return if (ids.isEmpty()) null else FilingCondition(kind, match, ids)
}
