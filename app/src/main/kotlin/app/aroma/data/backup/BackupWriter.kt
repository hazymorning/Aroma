package app.aroma.data.backup

import androidx.room.withTransaction
import app.aroma.core.format.IngredientLines
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.toFood
import app.aroma.data.local.toUnit
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the phone's data as a backup: a folder for each recipe, then [BackupFiles.INDEX] with the
 * rest. Photos the phone has not loaded yet are loaded where they can be, and left out where they
 * cannot; the recipe still says it has one.
 */
internal class BackupWriter(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val settings: suspend () -> BackupSettings,
    private val appVersion: String,
) {
    private val dao = database.backup()

    /**
     * Writes the backup to [out], telling [onProgress] how many recipes of how many are written; how
     * many recipes it holds. All but the recipes is read at once, as it is at the start, and each recipe
     * whole, with what the user did with it, when its turn comes. A recipe gone by then is left out, and
     * the index, written last, names the recipes written: a backup cut short has none, and says so.
     */
    suspend fun write(out: OutputStream, now: Long, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val (rows, index) = database.withTransaction { dao.recipes().map { it.id to it.name } to index(now) }
        val folders = folders(rows)
        val written = mutableListOf<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            rows.forEachIndexed { done, (id, _) ->
                currentCoroutineContext().ensureActive()
                val read =
                    database.withTransaction {
                        recipes.get(id)?.let { recipe ->
                            val history = database.recipes().cooked(id).map { BackupCooked(it.id, it.cookedAt.iso()) }
                            backupOf(recipe, history, database.recipes().recipe(id)?.userUpdatedAt ?: 0L).let { recipe to it }
                        }
                    }
                if (read != null) {
                    val (recipe, backup) = read
                    val folder = folders.getValue(id)
                    val photo =
                        recipe.photo
                            ?.let { photos.load(it, PhotoSize.Full) }
                            ?.takeIf { it.isFile }
                            ?.readBytes()
                    zip.json("$folder/${BackupFiles.RECIPE}", recipeJson(recipe, backup, photo != null).toString())
                    photo?.let { zip.stored("$folder/${BackupFiles.PHOTO}", it) }
                    written += folder
                }
                onProgress(done + 1, rows.size)
            }
            val complete = index.copy(recipes = written, settings = settings())
            zip.json(BackupFiles.INDEX, BackupFiles.Json.encodeToString(BackupIndex.serializer(), complete))
        }
        return written.size
    }

    /** Everything but the recipes, as it is now; read within a transaction, so it all fits together. */
    private suspend fun index(now: Long): BackupIndex {
        val organizers = dao.organizers()
        val byId = organizers.associateBy { it.id }
        val members = dao.cookbookRecipes().groupBy({ it.cookbookId }, { it.recipeId })
        val listAisles = dao.listAisles().groupBy({ it.listId }, { it.aisleId })
        val items = dao.shoppingItems().groupBy { it.listId }
        val itemRecipes = dao.itemRecipes().groupBy { it.itemId }
        return BackupIndex(
            format = BackupFiles.FORMAT,
            version = BackupFiles.VERSION,
            app = appVersion,
            createdAt = now.iso(),
            organizers = organizers.map { BackupOrganizer(it.id, it.type.backupName(), it.name, it.updatedAt.iso()) },
            cookbooks =
                dao.cookbooks().map { book ->
                    BackupCookbook(
                        id = book.id,
                        name = book.name,
                        description = book.description,
                        position = book.position,
                        rule = ruleOf(CookbookRules.read(book.rule), byId),
                        recipes = members[book.id].orEmpty(),
                        updatedAt = book.updatedAt.iso(),
                    )
                },
            plan =
                dao.mealPlan().map {
                    BackupMeal(
                        it.id,
                        it.day,
                        it.meal,
                        it.recipeId,
                        it.title,
                        it.note,
                        it.createdAt.iso(),
                        it.updatedAt.iso(),
                    )
                },
            aisles = dao.aisles().map { BackupAisle(it.id, it.name, it.position, it.updatedAt.iso()) },
            shoppingLists =
                dao.shoppingLists().map { list ->
                    BackupShoppingList(
                        id = list.id,
                        name = list.name,
                        aisles = listAisles[list.id].orEmpty(),
                        items =
                            items[list.id].orEmpty().map { item ->
                                BackupItem(
                                    id = item.id,
                                    position = item.position,
                                    checked = item.checked,
                                    quantity = item.quantity,
                                    unit = item.unit.toUnit()?.backup(),
                                    food = item.food.toFood()?.backup(),
                                    note = item.note,
                                    aisleId = item.aisleId,
                                    recipes = itemRecipes[item.id].orEmpty().map { BackupItemRecipe(it.recipeId, it.name) },
                                    createdAt = item.createdAt.iso(),
                                    updatedAt = item.updatedAt.iso(),
                                )
                            },
                        createdAt = list.createdAt.iso(),
                        updatedAt = list.updatedAt.iso(),
                    )
                },
            aisleMemory = dao.aisleMemory().map { BackupAisleMemory(it.key, it.aisleId) },
        )
    }

    /** [rule] with the categories and tags it names by their names, which mean the same on any phone. */
    private fun ruleOf(rule: CookbookRule, organizers: Map<String, OrganizerEntity>): BackupRule =
        when (rule) {
            CookbookRule.Everything -> {
                BackupRule(BackupRule.EVERYTHING)
            }

            CookbookRule.Own -> {
                BackupRule(BackupRule.OWN)
            }

            is CookbookRule.Filed -> {
                BackupRule(
                    BackupRule.FILED,
                    rule.conditions.map { condition ->
                        BackupCondition(
                            kind = condition.kind.backupName(),
                            match = condition.match.backupName(),
                            names = condition.organizerIds.mapNotNull { organizers[it]?.name },
                        )
                    },
                )
            }
        }

    /**
     * [recipe] in its recipe.json: schema.org's Recipe as other apps read it, the photo beside it, and
     * Aroma's own [backup] of it in its part of its own.
     */
    private fun recipeJson(recipe: Recipe, backup: BackupRecipe, withPhoto: Boolean): JsonObject =
        buildJsonObject {
            put("@context", "https://schema.org")
            put("@type", "Recipe")
            put("name", recipe.name)
            if (recipe.description.isNotBlank()) put("description", recipe.description)
            if (withPhoto) put("image", BackupFiles.PHOTO)
            when {
                recipe.servings > 0 -> put("recipeYield", number(recipe.servings))
                !recipe.yieldText.isNullOrBlank() -> put("recipeYield", recipe.yieldText)
            }
            recipe.prepTime?.duration()?.let { put("prepTime", it) }
            recipe.cookTime?.duration()?.let { put("cookTime", it) }
            recipe.totalTime?.duration()?.let { put("totalTime", it) }
            put(
                "recipeIngredient",
                buildJsonArray { recipe.ingredients.forEach { add(JsonPrimitive(IngredientLines.line(it, Locale.ROOT))) } },
            )
            put(
                "recipeInstructions",
                buildJsonArray {
                    recipe.steps.forEach { step ->
                        add(
                            buildJsonObject {
                                put("@type", "HowToStep")
                                step.title?.let { put("name", it) }
                                put("text", step.text)
                            },
                        )
                    }
                },
            )
            if (recipe.categories.isNotEmpty()) {
                put(
                    "recipeCategory",
                    buildJsonArray { recipe.categories.forEach { add(JsonPrimitive(it.name)) } },
                )
            }
            // Keywords are one text, split at its commas: a tag's own comma would split it in two.
            if (recipe.tags.isNotEmpty()) put("keywords", recipe.tags.joinToString(", ") { it.name.replace(Comma, " ").trim() })
            if (recipe.tools.isNotEmpty()) put("tool", buildJsonArray { recipe.tools.forEach { add(JsonPrimitive(it.name)) } })
            if (recipe.nutrition.isNotEmpty()) {
                put(
                    "nutrition",
                    buildJsonObject {
                        put("@type", "NutritionInformation")
                        recipe.nutrition.forEach { put(it.kind.schemaName(), it.value) }
                    },
                )
            }
            recipe.sourceUrl?.let { put("url", it) }
            put("dateCreated", recipe.createdAt.iso())
            put("dateModified", recipe.updatedAt.iso())
            put("aroma", BackupFiles.Json.encodeToJsonElement(BackupRecipe.serializer(), backup))
        }

    private fun ZipOutputStream.json(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray())
        closeEntry()
    }

    /** A photo as it is, as compressing a JPEG again gains nothing. */
    private fun ZipOutputStream.stored(name: String, bytes: ByteArray) {
        val entry =
            ZipEntry(name).apply {
                method = ZipEntry.STORED
                size = bytes.size.toLong()
                compressedSize = bytes.size.toLong()
                crc = CRC32().apply { update(bytes) }.value
            }
        putNextEntry(entry)
        write(bytes)
        closeEntry()
    }

    private companion object {
        const val MAX_FOLDER = 48
        const val ID_IN_FOLDER = 8
        val NotInFolder = Regex("""[^a-z0-9]+""")
        val Comma = Regex("""\s*,\s*""")
        val Marks = Regex("""\p{Mn}+""")

        /** A folder for each recipe: its name as a file name takes it, and enough of its id to keep two of a name apart. */
        fun folders(recipes: List<Pair<String, String>>): Map<String, String> {
            val taken = mutableSetOf<String>()
            return recipes.associate { (id, name) ->
                val plain =
                    Normalizer
                        .normalize(name.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
                        .replace(Marks, "")
                        .replace(NotInFolder, "-")
                        .trim('-')
                        .take(MAX_FOLDER)
                        .trimEnd('-')
                        .ifEmpty { "recipe" }
                val base = "$plain-${id.filter(Char::isLetterOrDigit).take(ID_IN_FOLDER).lowercase(Locale.ROOT)}"
                var folder = base
                var count = 1
                while (!taken.add(folder)) folder = "$base-${++count}"
                id to folder
            }
        }

        /** [value] as JSON, a whole number without its decimals. */
        fun number(value: Double): JsonPrimitive = if (value % 1.0 == 0.0) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

        /** The time as an ISO 8601 duration, as schema.org writes one; null where it has no minutes. */
        fun RecipeTime.duration(): String? =
            minutes?.takeIf { it > 0 }?.let { total ->
                val hours = total / MINUTES_PER_HOUR
                val minutes = total % MINUTES_PER_HOUR
                "PT" + (if (hours > 0) "${hours}H" else "") + (if (minutes > 0 || hours == 0) "${minutes}M" else "")
            }

        const val MINUTES_PER_HOUR = 60

        fun OrganizerKind.backupName(): String = name.lowercase(Locale.ROOT)

        fun FilingCondition.Match.backupName(): String = name.replaceFirstChar { it.lowercase(Locale.ROOT) }

        /** The name schema.org's NutritionInformation gives [this]. */
        fun NutritionKind.schemaName(): String =
            when (this) {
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

        /** The type of an organizer as a backup names it. */
        fun OrganizerType.backupName(): String = name.lowercase(Locale.ROOT)
    }
}
