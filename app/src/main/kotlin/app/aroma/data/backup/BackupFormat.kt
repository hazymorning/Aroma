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
import app.aroma.core.model.enumOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/*
 * Backups use Nextcloud Cookbook's layout (a folder per recipe with recipe.json and full.jpg) so other apps can import them.
 * The index is a dot-file so Mealie's Nextcloud import does not take it for a recipe. Times are ISO 8601.
 */

internal object BackupFiles {
    /** All non-recipe data, at the ZIP root. */
    const val INDEX = ".aroma.json"
    const val RECIPE = "recipe.json"
    const val PHOTO = "full.jpg"

    /** Format marker; bump [VERSION] for every change a reader must know about. */
    const val FORMAT = "aroma-backup"
    const val VERSION = 1

    /** Pretty-printed for people; tolerant of unknown keys and invalid values on read. */
    val Json =
        Json {
            prettyPrint = true
            explicitNulls = false
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
}

/** Everything but the recipes; [recipes] lists the recipe folders in order. */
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

/** [rule] refers to organizers by name; [recipes] are the members of a Mealie rule Aroma cannot read. */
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

/** [match] is "anyOf", "allOf" or "noneOf"; [kind] says whether [names] are categories or tags. */
@Serializable
internal data class BackupCondition(val kind: String, val match: String, val names: List<String>)

/** A planned meal: a recipe, or a free-text [title] and [note]. */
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

/** [aisles] are aisle ids in this list's own order. */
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

/** The aisle last chosen for items with this [key]. */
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

/** Settings without credentials; a null field keeps the phone's value on restore. */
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

/** The AI setup without its key, which never goes into a backup. */
@Serializable
internal data class BackupAi(val provider: String, val address: String, val model: String)

/** Aroma's full recipe, stored under "aroma" in recipe.json beside the schema.org fields. */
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
    /** Name of the Mealie-linked recipe this line stands for. */
    val linkedRecipe: String? = null,
)

/** [ingredients] are the ids of the ingredients the step uses. */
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

/** Epoch millis of an ISO instant; null if [text] does not parse. */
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

/** Organizers come back by name only; saving the recipe resolves them to local organizers. */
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
        // Untrusted, so only a web link is kept.
        sourceUrl = backup.sourceUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
        ingredients =
            backup.ingredients.map {
                Ingredient(it.id, it.section, it.quantity, it.unit?.unit(), it.food?.food(), it.note, it.linkedRecipe?.let(::LinkedRecipe))
            },
        steps = backup.steps.map { Step(it.id, it.title, it.text, it.ingredients, it.durationSeconds) },
        notes = backup.notes.map { RecipeNote(it.title, it.text) },
        nutrition = backup.nutrition.mapNotNull { (kind, value) -> enumOrNull<NutritionKind>(kind)?.let { NutritionValue(it, value) } },
        createdAt = millisOf(backup.createdAt)?.let(Instant::ofEpochMilli) ?: Instant.EPOCH,
        updatedAt = millisOf(backup.updatedAt)?.let(Instant::ofEpochMilli) ?: Instant.EPOCH,
    )
