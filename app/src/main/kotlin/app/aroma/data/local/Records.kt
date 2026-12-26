package app.aroma.data.local

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.onOneLine
import app.aroma.core.format.readyMinutes
import app.aroma.core.format.withoutAccents
import app.aroma.core.model.Ingredient
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.Step
import app.aroma.core.model.enumOrNull
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

internal fun OrganizerEntity.toOrganizer() = Organizer(id, name)

internal fun RecipeEntity.toSummary(filed: List<FilingRow>) =
    RecipeSummary(
        id = id,
        name = name,
        description = description,
        photo = photoId?.let(::Photo),
        totalTime = totalTime,
        prepTime = prepTime,
        cookTime = cookTime,
        isFavorite = favorite,
        categories = filed.filter { it.type == OrganizerType.Category }.map { it.organizer },
        tags = filed.filter { it.type == OrganizerType.Tag }.map { it.organizer },
    )

internal fun RecipeRows.toRecipe(): Recipe {
    val filed = organizers.groupBy { it.type }
    return Recipe(
        id = recipe.id,
        name = recipe.name,
        description = recipe.description,
        photo = recipe.photoId?.let(::Photo),
        totalTime = recipe.totalTime,
        prepTime = recipe.prepTime,
        cookTime = recipe.cookTime,
        servings = recipe.servings,
        yieldText = recipe.yieldText,
        rating = recipe.rating,
        isFavorite = recipe.favorite,
        lastCooked = recipe.lastCooked?.let(Instant::ofEpochMilli),
        categories = filed[OrganizerType.Category].orEmpty().map { it.toOrganizer() },
        tags = filed[OrganizerType.Tag].orEmpty().map { it.toOrganizer() },
        tools = filed[OrganizerType.Tool].orEmpty().map { it.toOrganizer() },
        sourceUrl = recipe.sourceUrl,
        ingredients = ingredients.map { it.toIngredient() },
        steps =
            steps.map { row ->
                Step(row.id, row.title, row.text, row.ingredientIds.split(' ').filter { it.isNotEmpty() }, row.durationSeconds)
            },
        notes = notes.map { RecipeNote(it.title, it.text) },
        nutrition =
            nutrition
                .mapNotNull { row -> enumOrNull<NutritionKind>(row.kind)?.let { NutritionValue(it, row.value) } }
                .sortedBy { it.kind.ordinal },
        createdAt = Instant.ofEpochMilli(recipe.createdAt),
        updatedAt = Instant.ofEpochMilli(recipe.updatedAt),
    )
}

internal fun IngredientEntity.toIngredient() = Ingredient(id, section, quantity, unit, food, note, linkedRecipe)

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
                prepTime = recipe.prepTime?.takeUnless { it.isEmpty },
                cookTime = recipe.cookTime?.takeUnless { it.isEmpty },
                totalTime = recipe.totalTime?.takeUnless { it.isEmpty },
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
                    unit = ingredient.unit,
                    food = ingredient.food,
                    note = ingredient.note,
                    linkedRecipe = ingredient.linkedRecipe,
                )
            },
        steps =
            recipe.steps.mapIndexed { index, step ->
                StepEntity(id, index, step.id, step.title, step.text, step.ingredientIds.joinToString(" "), step.durationSeconds)
            },
        notes = recipe.notes.mapIndexed { index, note -> NoteEntity(id, index, note.title, note.text) },
        nutrition = recipe.nutrition.distinctBy { it.kind }.map { NutritionEntity(id, it.kind.name, it.value) },
        organizers = organizers,
    )
}

internal fun searchRow(recipe: Recipe): RecipeSearchEntity {
    val ingredients = recipe.ingredients.map(IngredientLines::line)
    val body =
        listOf(recipe.description) + ingredients + recipe.ingredients.mapNotNull { it.section } +
            recipe.steps.flatMap { listOfNotNull(it.title, it.text) } + recipe.notes.flatMap { listOf(it.title, it.text) } +
            (recipe.categories + recipe.tags + recipe.tools).map { it.name }
    return RecipeSearchEntity(recipe.id, recipe.name, body.filter { it.isNotBlank() }.joinToString("\n"), nameKey(recipe.name))
}

/** What stands on the list. An item that has another id elsewhere is known by it. */
internal val ShoppingItemEntity.words: String
    get() = IngredientLines.line(ShoppingItem(id, listId, quantity, unit, food, note)).trim()

/** Within a minute it is the same meal, such as one that came back from Mealie or from another phone. */
internal fun CookedEntity.isSameMealAs(at: Long): Boolean = abs(cookedAt - at) < SAME_MEAL_MILLIS

private const val SAME_MEAL_MILLIS = 60_000L

/** Ignores case, accents and extra whitespace, so "Pâtes " and "pates" match. */
fun nameKey(name: String): String = name.lowercase(Locale.ROOT).withoutAccents().onOneLine()
