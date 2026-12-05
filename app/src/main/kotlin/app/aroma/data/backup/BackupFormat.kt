package app.aroma.data.backup

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.LinkedRecipe
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/*
 * Aroma's backup: a ZIP with a folder for each recipe, its recipe.json and its photo, full.jpg, as
 * Nextcloud Cookbook keeps recipes and other apps read them, and the rest of Aroma's data in one file
 * beside them. That file's name starts with a dot, which keeps it out of the way of an app that takes
 * every other folder with a JSON file in it for a recipe, as Mealie's import of Nextcloud Cookbook does.
 * Times are ISO 8601 instants, days ISO dates.
 */

internal object BackupFiles {
    /** The file of everything but the recipes, at the top of the backup. */
    const val INDEX = ".aroma.json"
    const val RECIPE = "recipe.json"
    const val PHOTO = "full.jpg"

    /** What a backup says it is, and the version of its format, counted up with every change a reader must know of. */
    const val FORMAT = "aroma-backup"
    const val VERSION = 1

    /** The JSON of a backup: written to be read by people too, read without fuss over what it does not know. */
    val Json =
        Json {
            prettyPrint = true
            explicitNulls = false
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
}

/** Everything but the recipes, and the folders of the recipes in their order. */
@Serializable
internal data class BackupIndex(
    val format: String,
    val version: Int,
    val app: String,
    val createdAt: String,
    val recipes: List<String> = emptyList(),
    val organizers: List<BackupOrganizer> = emptyList(),
    val cookbooks: List<BackupCookbook> = emptyList(),
    val plan: List<BackupMeal> = emptyList(),
    val aisles: List<BackupAisle> = emptyList(),
    val shoppingLists: List<BackupShoppingList> = emptyList(),
    val aisleMemory: List<BackupAisleMemory> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
)

/** A category, tag or tool; [type] is "category", "tag" or "tool". */
@Serializable
internal data class BackupOrganizer(
    val id: String,
    val type: String,
    val name: String,
    val updatedAt: String,
)

/** A cookbook. Its rule names categories and tags by their names; [recipes] are those a rule of Mealie's held, which Aroma cannot read. */
@Serializable
internal data class BackupCookbook(
    val id: String,
    val name: String,
    val description: String = "",
    val position: Int = 0,
    val rule: BackupRule = BackupRule(BackupRule.EVERYTHING),
    val recipes: List<String> = emptyList(),
    val updatedAt: String,
)

@Serializable
internal data class BackupRule(val kind: String, val conditions: List<BackupCondition> = emptyList()) {
    companion object {
        const val EVERYTHING = "everything"
        const val FILED = "filed"
        const val OWN = "own"
    }
}

/** [match] is "anyOf", "allOf" or "noneOf" of the categories or tags ([kind]) of these [names]. */
@Serializable
internal data class BackupCondition(val kind: String, val match: String, val names: List<String>)

/** A meal planned for a [day], of a recipe or of its own [title] and [note]. */
@Serializable
internal data class BackupMeal(
    val id: String,
    val day: String,
    val meal: String,
    val recipeId: String? = null,
    val title: String = "",
    val note: String = "",
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
internal data class BackupAisle(
    val id: String,
    val name: String,
    val position: Int,
    val updatedAt: String,
)

/** A shopping list, its [aisles] by id in the list's own order. */
@Serializable
internal data class BackupShoppingList(
    val id: String,
    val name: String,
    val aisles: List<String> = emptyList(),
    val items: List<BackupItem> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
internal data class BackupItem(
    val id: String,
    val position: Int,
    val checked: Boolean = false,
    val quantity: Double = 0.0,
    val unit: BackupUnit? = null,
    val food: BackupFood? = null,
    val note: String = "",
    val aisleId: String? = null,
    val recipes: List<BackupItemRecipe> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
internal data class BackupItemRecipe(val recipeId: String, val name: String)

/** The aisle something typed onto a list was filed under last, by what it is. */
@Serializable
internal data class BackupAisleMemory(val key: String, val aisleId: String)

@Serializable
internal data class BackupUnit(
    val name: String,
    val pluralName: String? = null,
    val abbreviation: String = "",
    val pluralAbbreviation: String? = null,
    val useAbbreviation: Boolean = false,
    val useFraction: Boolean = true,
    val standardQuantity: Double? = null,
    val standardUnit: String? = null,
)

@Serializable
internal data class BackupFood(val name: String, val pluralName: String? = null, val aisle: String? = null)

/**
 * The settings, without anything that unlocks a service: how the app looks and speaks, what Home
 * shows, how it cooks, imports and plans, and the AI without its key. Each is left as it is on the
 * phone where the backup does not say.
 */
@Serializable
internal data class BackupSettings(
    val name: String? = null,
    val theme: String? = null,
    val dynamicColor: Boolean? = null,
    val language: String? = null,
    val hiddenHomeSections: List<String>? = null,
    val keepScreenOn: Boolean? = null,
    val showNextStep: Boolean? = null,
    val ingredientsInSteps: String? = null,
    val amountsInSteps: Boolean? = null,
    val measures: String? = null,
    val offerShopping: Boolean? = null,
    val checkUpdatesAtStart: Boolean? = null,
    val importWithAi: Boolean? = null,
    val translateImports: Boolean? = null,
    val staples: List<String>? = null,
    val ai: BackupAi? = null,
)

/** The AI the user set up: its provider, address and model. The key is never part of a backup. */
@Serializable
internal data class BackupAi(val provider: String, val address: String, val model: String)

/** A recipe whole, as Aroma keeps it, in the "aroma" part of its recipe.json. */
@Serializable
internal data class BackupRecipe(
    val id: String,
    val name: String,
    val description: String = "",
    val servings: Double = 0.0,
    val yieldText: String? = null,
    val prepTime: BackupTime? = null,
    val cookTime: BackupTime? = null,
    val totalTime: BackupTime? = null,
    val rating: Double? = null,
    val favorite: Boolean = false,
    val lastCooked: String? = null,
    val cooked: List<BackupCooked> = emptyList(),
    val sourceUrl: String? = null,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val tools: List<String> = emptyList(),
    val ingredients: List<BackupIngredient> = emptyList(),
    val steps: List<BackupStep> = emptyList(),
    val notes: List<BackupNote> = emptyList(),
    val nutrition: Map<String, String> = emptyMap(),
    val photo: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    val userUpdatedAt: String,
)

@Serializable
internal data class BackupTime(val minutes: Int? = null, val text: String? = null)

@Serializable
internal data class BackupCooked(val id: String, val at: String)

@Serializable
internal data class BackupIngredient(
    val id: String,
    val section: String? = null,
    val quantity: Double = 0.0,
    val unit: BackupUnit? = null,
    val food: BackupFood? = null,
    val note: String = "",
    /** The name of the recipe the line stands for, as Mealie links one. */
    val linkedRecipe: String? = null,
)

private fun nutritionKind(name: String): NutritionKind? = NutritionKind.entries.firstOrNull { it.name == name }

/** A step, with the ids of the [ingredients] it uses. */
@Serializable
internal data class BackupStep(
    val id: String,
    val title: String? = null,
    val text: String,
    val ingredients: List<String> = emptyList(),
    val durationSeconds: Int? = null,
)

@Serializable
internal data class BackupNote(val title: String = "", val text: String = "")

internal fun Instant.iso(): String = toString()

internal fun Long.iso(): String = Instant.ofEpochMilli(this).toString()

/** The time [text] says, in milliseconds; null where it is no time. */
internal fun millisOf(text: String?): Long? = text?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

internal fun RecipeTime.backup() = BackupTime(minutes, text)

internal fun BackupTime.time(): RecipeTime? =
    RecipeTime(
        minutes?.takeIf {
            it > 0
        },
        text?.takeIf { it.isNotBlank() },
    ).takeUnless { it.isEmpty }

internal fun IngredientUnit.backup() =
    BackupUnit(name, pluralName, abbreviation, pluralAbbreviation, useAbbreviation, useFraction, standardQuantity, standardUnit)

internal fun BackupUnit.unit() =
    IngredientUnit(name, pluralName, abbreviation, pluralAbbreviation, useAbbreviation, useFraction, standardQuantity, standardUnit)

internal fun IngredientFood.backup() = BackupFood(name, pluralName, aisle)

internal fun BackupFood.food() = IngredientFood(name, pluralName, aisle)

/** [recipe] as a backup keeps it, with the times it was [cooked] and when the user last [touched][userUpdatedAt] it. */
internal fun backupOf(recipe: Recipe, cooked: List<BackupCooked>, userUpdatedAt: Long) =
    BackupRecipe(
        id = recipe.id,
        name = recipe.name,
        description = recipe.description,
        servings = recipe.servings,
        yieldText = recipe.yieldText,
        prepTime = recipe.prepTime?.backup(),
        cookTime = recipe.cookTime?.backup(),
        totalTime = recipe.totalTime?.backup(),
        rating = recipe.rating,
        favorite = recipe.isFavorite,
        lastCooked = recipe.lastCooked?.iso(),
        cooked = cooked,
        sourceUrl = recipe.sourceUrl,
        categories = recipe.categories.map { it.name },
        tags = recipe.tags.map { it.name },
        tools = recipe.tools.map { it.name },
        ingredients =
            recipe.ingredients.map {
                BackupIngredient(it.id, it.section, it.quantity, it.unit?.backup(), it.food?.backup(), it.note, it.linkedRecipe?.name)
            },
        steps = recipe.steps.map { BackupStep(it.id, it.title, it.text, it.ingredientIds, it.durationSeconds) },
        notes = recipe.notes.map { BackupNote(it.title, it.text) },
        nutrition = recipe.nutrition.associate { it.kind.name to it.value },
        photo = recipe.photo != null,
        createdAt = recipe.createdAt.iso(),
        updatedAt = recipe.updatedAt.iso(),
        userUpdatedAt = userUpdatedAt.iso(),
    )

/**
 * The recipe [backup] keeps, with [photo] where its photo could be read. Its categories, tags and
 * tools are named only; saving it files it under those of the same names.
 */
internal fun recipeOf(backup: BackupRecipe, photo: Photo?): Recipe =
    Recipe(
        id = backup.id,
        name = backup.name,
        description = backup.description,
        photo = photo,
        totalTime = backup.totalTime?.time(),
        prepTime = backup.prepTime?.time(),
        cookTime = backup.cookTime?.time(),
        servings = backup.servings.takeIf { it > 0 } ?: 0.0,
        yieldText = backup.yieldText,
        rating = backup.rating,
        isFavorite = backup.favorite,
        lastCooked = millisOf(backup.lastCooked)?.let(Instant::ofEpochMilli),
        categories = backup.categories.map(Organizer::new),
        tags = backup.tags.map(Organizer::new),
        tools = backup.tools.map(Organizer::new),
        sourceUrl = backup.sourceUrl,
        ingredients =
            backup.ingredients.map {
                Ingredient(it.id, it.section, it.quantity, it.unit?.unit(), it.food?.food(), it.note, it.linkedRecipe?.let(::LinkedRecipe))
            },
        steps = backup.steps.map { Step(it.id, it.title, it.text, it.ingredients, it.durationSeconds) },
        notes = backup.notes.map { RecipeNote(it.title, it.text) },
        nutrition = backup.nutrition.mapNotNull { (kind, value) -> nutritionKind(kind)?.let { NutritionValue(it, value) } },
        createdAt = millisOf(backup.createdAt)?.let(Instant::ofEpochMilli) ?: Instant.EPOCH,
        updatedAt = millisOf(backup.updatedAt)?.let(Instant::ofEpochMilli) ?: Instant.EPOCH,
    )
