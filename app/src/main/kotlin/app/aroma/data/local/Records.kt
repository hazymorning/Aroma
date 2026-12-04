package app.aroma.data.local

import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.readyMinutes
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.LinkedRecipe
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

/*
 * Between the tables and the domain: what a recipe, its lists and its rules look like as rows.
 */

internal fun TimeColumns?.toTime(): RecipeTime? = this?.let { RecipeTime(it.minutes, it.text) }?.takeUnless { it.isEmpty }

internal fun RecipeTime?.toColumns(): TimeColumns? = this?.takeUnless { it.isEmpty }?.let { TimeColumns(it.minutes, it.text) }

internal fun UnitColumns?.toUnit(): IngredientUnit? =
    this?.name?.let { name ->
        IngredientUnit(
            name = name,
            pluralName = pluralName,
            abbreviation = abbreviation.orEmpty(),
            pluralAbbreviation = pluralAbbreviation,
            useAbbreviation = useAbbreviation ?: false,
            useFraction = useFraction ?: true,
            standardQuantity = standardQuantity,
            standardUnit = standardUnit,
        )
    }

internal fun IngredientUnit?.toColumns(): UnitColumns? =
    this?.let {
        UnitColumns(
            name = it.name,
            pluralName = it.pluralName,
            abbreviation = it.abbreviation,
            pluralAbbreviation = it.pluralAbbreviation,
            useAbbreviation = it.useAbbreviation,
            useFraction = it.useFraction,
            standardQuantity = it.standardQuantity,
            standardUnit = it.standardUnit,
        )
    }

internal fun FoodColumns?.toFood(): IngredientFood? = this?.name?.let { IngredientFood(it, pluralName, aisle) }

internal fun IngredientFood?.toColumns(): FoodColumns? = this?.let { FoodColumns(it.name, it.pluralName, it.aisle) }

internal fun OrganizerEntity.toOrganizer() = Organizer(id, name)

/** The ids of the ingredients a step uses, as [StepEntity.ingredientIds] keeps them. */
private fun List<String>.joined(): String = joinToString(" ")

private fun String.ids(): List<String> = split(' ').filter { it.isNotEmpty() }

internal fun RecipeEntity.toSummary(categories: List<Organizer>, tags: List<Organizer>) =
    RecipeSummary(
        id = id,
        name = name,
        description = description,
        photo = photoId?.let(::Photo),
        totalTime = totalTime.toTime(),
        prepTime = prepTime.toTime(),
        cookTime = cookTime.toTime(),
        servings = servings,
        rating = rating,
        isFavorite = favorite,
        categories = categories,
        tags = tags,
    )

internal fun RecipeRows.toRecipe(): Recipe {
    val filed = organizers.groupBy { it.type }
    return Recipe(
        id = recipe.id,
        name = recipe.name,
        description = recipe.description,
        photo = recipe.photoId?.let(::Photo),
        totalTime = recipe.totalTime.toTime(),
        prepTime = recipe.prepTime.toTime(),
        cookTime = recipe.cookTime.toTime(),
        servings = recipe.servings,
        yieldText = recipe.yieldText,
        rating = recipe.rating,
        isFavorite = recipe.favorite,
        lastCooked = recipe.lastCooked?.let(Instant::ofEpochMilli),
        categories = filed[OrganizerType.Category].orEmpty().map { it.toOrganizer() },
        tags = filed[OrganizerType.Tag].orEmpty().map { it.toOrganizer() },
        tools = filed[OrganizerType.Tool].orEmpty().map { it.toOrganizer() },
        sourceUrl = recipe.sourceUrl,
        ingredients =
            ingredients.sortedBy { it.position }.map { row ->
                Ingredient(
                    id = row.id,
                    section = row.section,
                    quantity = row.quantity,
                    unit = row.unit.toUnit(),
                    food = row.food.toFood(),
                    note = row.note,
                    linkedRecipe = row.linkedRecipe?.let(::LinkedRecipe),
                )
            },
        steps =
            steps.sortedBy { it.position }.map { row ->
                Step(row.id, row.title, row.text, row.ingredientIds.ids(), row.durationSeconds)
            },
        notes = notes.sortedBy { it.position }.map { RecipeNote(it.title, it.text) },
        nutrition =
            nutrition
                .mapNotNull { row -> NutritionKind.entries.firstOrNull { it.name == row.kind }?.let { NutritionValue(it, row.value) } }
                .sortedBy { it.kind.ordinal },
        createdAt = Instant.ofEpochMilli(recipe.createdAt),
        updatedAt = Instant.ofEpochMilli(recipe.updatedAt),
    )
}

/**
 * [recipe] as rows, filed under [organizers], which are made already; its times as given, and how
 * long it takes all in worked out from them. [userUpdatedAt] is kept from the row it replaces.
 */
internal fun rowsOf(recipe: Recipe, organizers: List<OrganizerEntity>, userUpdatedAt: Long): RecipeRows {
    val id = recipe.id
    return RecipeRows(
        recipe =
            RecipeEntity(
                id = id,
                name = recipe.name,
                description = recipe.description,
                photoId = recipe.photo?.id,
                servings = recipe.servings,
                yieldText = recipe.yieldText,
                prepTime = recipe.prepTime.toColumns(),
                cookTime = recipe.cookTime.toColumns(),
                totalTime = recipe.totalTime.toColumns(),
                readyMinutes = readyMinutes(recipe.totalTime, recipe.prepTime, recipe.cookTime),
                rating = recipe.rating,
                favorite = recipe.isFavorite,
                lastCooked = recipe.lastCooked?.toEpochMilli(),
                sourceUrl = recipe.sourceUrl,
                createdAt = recipe.createdAt.toEpochMilli(),
                updatedAt = recipe.updatedAt.toEpochMilli(),
                userUpdatedAt = userUpdatedAt,
            ),
        ingredients =
            recipe.ingredients.mapIndexed { index, ingredient ->
                IngredientEntity(
                    recipeId = id,
                    position = index,
                    id = ingredient.id,
                    section = ingredient.section,
                    quantity = ingredient.quantity,
                    unit = ingredient.unit.toColumns(),
                    food = ingredient.food.toColumns(),
                    note = ingredient.note,
                    linkedRecipe = ingredient.linkedRecipe?.name,
                )
            },
        steps =
            recipe.steps.mapIndexed { index, step ->
                StepEntity(id, index, step.id, step.title, step.text, step.ingredientIds.joined(), step.durationSeconds)
            },
        notes = recipe.notes.mapIndexed { index, note -> NoteEntity(id, index, note.title, note.text) },
        nutrition = recipe.nutrition.distinctBy { it.kind }.map { NutritionEntity(id, it.kind.name, it.value) },
        organizers = organizers,
    )
}

/** The words of [recipe] the full-text search finds it by. */
internal fun searchRow(recipe: Recipe): RecipeSearchEntity {
    val ingredients = recipe.ingredients.map { IngredientFormatter.format(it, 1.0, Locale.ROOT).toPlainText() }
    val body =
        listOf(recipe.description) + ingredients + recipe.ingredients.mapNotNull { it.section } +
            recipe.steps.flatMap { listOfNotNull(it.title, it.text) } + recipe.notes.flatMap { listOf(it.title, it.text) } +
            (recipe.categories + recipe.tags + recipe.tools).map { it.name }
    return RecipeSearchEntity(recipe.id, recipe.name, body.filter { it.isNotBlank() }.joinToString("\n"), nameKey(recipe.name))
}

/** A name as names are compared: without case, accents or spaces around it, so "Pâtes " and "pates" are one. */
fun nameKey(name: String): String =
    Normalizer
        .normalize(name.trim().lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        .replace(Whitespace, " ")

private val Whitespace = Regex("""\s+""")

/** How [CookbookEntity.rule] keeps a cookbook's rule. */
object CookbookRules {
    private val json = Json { ignoreUnknownKeys = true }

    fun write(rule: CookbookRule): String = json.encodeToString(RuleRecord.serializer(), RuleRecord.of(rule))

    /** The rule [text] keeps; one that cannot be read any more holds what Mealie says, as no rule of Aroma's would. */
    fun read(text: String): CookbookRule =
        runCatching { json.decodeFromString(RuleRecord.serializer(), text).toRule() }.getOrDefault(CookbookRule.Own)

    @Serializable
    private data class RuleRecord(val kind: String, val conditions: List<ConditionRecord> = emptyList()) {
        fun toRule(): CookbookRule =
            when (kind) {
                EVERYTHING -> CookbookRule.Everything
                FILED -> CookbookRule.Filed(conditions.map { it.toCondition() })
                else -> CookbookRule.Own
            }

        companion object {
            fun of(rule: CookbookRule) =
                when (rule) {
                    CookbookRule.Everything -> RuleRecord(EVERYTHING)
                    is CookbookRule.Filed -> RuleRecord(FILED, rule.conditions.map(ConditionRecord::of))
                    CookbookRule.Own -> RuleRecord(OWN)
                }
        }
    }

    @Serializable
    private data class ConditionRecord(val kind: OrganizerKind, val match: FilingCondition.Match, val ids: List<String>) {
        fun toCondition() = FilingCondition(kind, match, ids)

        companion object {
            fun of(condition: FilingCondition) = ConditionRecord(condition.kind, condition.match, condition.organizerIds)
        }
    }

    private const val EVERYTHING = "everything"
    private const val FILED = "filed"
    private const val OWN = "own"
}
