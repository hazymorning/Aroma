package app.aroma.data.backup

import app.aroma.core.format.webLinkOrNull
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.core.model.enumOrNull
import app.aroma.data.settings.HomeBlockRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/*
 * A backup is a ZIP in the layout of Nextcloud Cookbook, so other apps can import the recipes: a folder for each with
 * recipe.json and full.jpg. Everything else is in one dot-file, which Mealie's import does not take for a recipe.
 * Times are ISO 8601.
 */

internal object BackupFiles {
    const val INDEX = ".aroma.json"
    const val RECIPE = "recipe.json"
    const val MEALIE = ".aroma-mealie.json"
    const val PHOTO = "full.jpg"

    const val FORMAT = "aroma-backup"

    /** Goes up with every change an older Aroma could not read. */
    const val VERSION = 1

    val Json =
        Json {
            prettyPrint = true
            explicitNulls = false
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
}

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

/** [type] is "category", "tag" or "tool". */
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
    val unit: IngredientUnit? = null,
    val food: IngredientFood? = null,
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

/** No keys or passwords. What a backup leaves out stays as it is on the phone. */
@Serializable
internal data class BackupSettings(
    val name: String? = null,
    val theme: String? = null,
    val dynamicColor: Boolean? = null,
    val language: String? = null,
    /** For versions that could not move Home's sections yet; newer ones read [home]. */
    val hiddenHomeSections: List<String>? = null,
    val home: List<HomeBlockRecord>? = null,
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

/** The key never goes into a backup. */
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
    val prepTime: RecipeTime? = null,
    val cookTime: RecipeTime? = null,
    val totalTime: RecipeTime? = null,
    val rating: Double? = null,
    val favorite: Boolean = false,
    val lastCooked: String? = null,
    val cooked: List<BackupCooked> = emptyList(),
    val sourceUrl: String? = null,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val tools: List<String> = emptyList(),
    val ingredients: List<Ingredient> = emptyList(),
    val steps: List<Step> = emptyList(),
    val notes: List<RecipeNote> = emptyList(),
    val nutrition: Map<String, String> = emptyMap(),
    val photo: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    val userUpdatedAt: String,
)

@Serializable
internal data class BackupCooked(val id: String, val at: String)

internal fun Instant.iso(): String = toString()

internal fun Long.iso(): String = Instant.ofEpochMilli(this).toString()

internal fun millisOf(text: String?): Long? = text?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

private fun instantOf(text: String?): Instant? = millisOf(text)?.let(Instant::ofEpochMilli)

internal fun backupOf(recipe: Recipe, cooked: List<BackupCooked>, userUpdatedAt: Long) =
    BackupRecipe(
        id = recipe.id,
        name = recipe.name,
        description = recipe.description,
        servings = recipe.servings,
        yieldText = recipe.yieldText,
        prepTime = recipe.prepTime,
        cookTime = recipe.cookTime,
        totalTime = recipe.totalTime,
        rating = recipe.rating,
        favorite = recipe.isFavorite,
        lastCooked = recipe.lastCooked?.iso(),
        cooked = cooked,
        sourceUrl = recipe.sourceUrl,
        categories = recipe.categories.map { it.name },
        tags = recipe.tags.map { it.name },
        tools = recipe.tools.map { it.name },
        ingredients = recipe.ingredients,
        steps = recipe.steps,
        notes = recipe.notes,
        nutrition = recipe.nutrition.associate { it.kind.name to it.value },
        photo = recipe.photo != null,
        createdAt = recipe.createdAt.iso(),
        updatedAt = recipe.updatedAt.iso(),
        userUpdatedAt = userUpdatedAt.iso(),
    )

/** Categories, tags and tools come back by name only; saving the recipe finds the phone's own of that name. */
internal fun recipeOf(backup: BackupRecipe, photo: Photo?): Recipe =
    Recipe(
        id = backup.id,
        name = backup.name,
        description = backup.description,
        photo = photo,
        totalTime = backup.totalTime,
        prepTime = backup.prepTime,
        cookTime = backup.cookTime,
        servings = backup.servings.coerceAtLeast(0.0),
        yieldText = backup.yieldText,
        rating = backup.rating,
        isFavorite = backup.favorite,
        lastCooked = instantOf(backup.lastCooked),
        categories = backup.categories.map(Organizer::new),
        tags = backup.tags.map(Organizer::new),
        tools = backup.tools.map(Organizer::new),
        sourceUrl = backup.sourceUrl?.webLinkOrNull(),
        ingredients = backup.ingredients,
        steps = backup.steps,
        notes = backup.notes,
        nutrition = backup.nutrition.mapNotNull { (kind, value) -> enumOrNull<NutritionKind>(kind)?.let { NutritionValue(it, value) } },
        createdAt = instantOf(backup.createdAt) ?: Instant.EPOCH,
        updatedAt = instantOf(backup.updatedAt) ?: Instant.EPOCH,
    )
