package app.aroma.data.backup

import androidx.room.withTransaction
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.plain
import app.aroma.core.format.slug
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.toRecipe
import app.aroma.data.photo.PhotoStore
import app.aroma.data.sync.mealie.RestoredRecipeLink
import java.io.OutputStream
import java.time.Duration
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * A photo that is only on the server and does not come is left out. Its recipe still says that it has one, so merging the
 * backup keeps the photo on the phone.
 */
internal class BackupWriter(
    private val database: AromaDatabase,
    private val photos: PhotoStore,
    private val settings: suspend () -> BackupSettings,
    private val appVersion: String,
    private val mealieScope: () -> String?,
) {
    private val dao = database.backup()

    suspend fun write(out: OutputStream, now: Long, onProgress: (Int, Int) -> Unit): Int {
        val (rows, index) = database.withTransaction { dao.recipes().map { it.id to it.name } to index(now) }
        val folders = folders(rows)
        val load: suspend (Photo) -> ByteArray? = { photo ->
            photos.requireFull(photo) {}.readBytes()
        }
        val written = mutableListOf<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            rows.forEachIndexed { done, (id, _) ->
                val folder = folders.getValue(id)
                if (zip.recipe(id, folder, load)) written += folder
                onProgress(done + 1, rows.size)
            }
            val complete = index.copy(recipes = written, settings = settings())
            zip.json(BackupFiles.INDEX, BackupFiles.Json.encodeToString(BackupIndex.serializer(), complete))
        }
        return written.size
    }

    private suspend fun ZipOutputStream.recipe(id: String, folder: String, load: suspend (Photo) -> ByteArray?): Boolean {
        val dao = database.recipes()
        val (rows, cooked, restored) = database.withTransaction {
            val links = database.mealie()
            val restored = mealieScope()?.let { scope ->
                links.backupLink(id)?.let { RestoredRecipeLink(scope, it) }
            } ?: links.stagedRecipeLink(id)
            Triple(dao.rows(id), dao.cooked(id), restored)
        }
        val recipe = rows?.toRecipe() ?: return false
        val backup = backupOf(recipe, cooked.map { BackupCooked(it.id, it.cookedAt.iso()) }, rows.recipe.userUpdatedAt)
        val photo = recipe.photo?.let { load(it) }
        json("$folder/${BackupFiles.RECIPE}", recipeJson(recipe, backup, photo != null).toString())
        photo?.let { stored("$folder/${BackupFiles.PHOTO}", it) }
        if (restored != null && restored.link.complete && restored.link.photoId == recipe.photo?.id) {
            val compact = restored.copy(link = restored.link.copy(base = ""))
            json("$folder/${BackupFiles.MEALIE}", BackupFiles.Json.encodeToString(RestoredRecipeLink.serializer(), compact))
        }
        return true
    }

    private suspend fun index(now: Long): BackupIndex {
        val cookbooks = database.cookbooks()
        val shopping = database.shopping()
        val organizers = dao.organizers()
        val byId = organizers.associateBy { it.id }
        val members = cookbooks.members().groupBy({ it.cookbookId }, { it.recipeId })
        val listAisles = shopping.allListAisleRows().groupBy({ it.listId }, { it.aisleId })
        val items = dao.shoppingItems().groupBy { it.listId }
        val itemRecipes = dao.itemRecipes().groupBy { it.itemId }
        return BackupIndex(
            format = BackupFiles.FORMAT,
            version = BackupFiles.VERSION,
            app = appVersion,
            createdAt = now.iso(),
            organizers = organizers.map { BackupOrganizer(it.id, it.type.backupName(), it.name, it.updatedAt.iso()) },
            cookbooks =
                cookbooks.all().map { book ->
                    BackupCookbook(
                        id = book.id,
                        name = book.name,
                        description = book.description,
                        position = book.position,
                        rule = ruleOf(book.rule, byId),
                        recipes = members[book.id].orEmpty(),
                        updatedAt = book.updatedAt.iso(),
                    )
                },
            plan =
                dao.mealPlan().map {
                    BackupMeal(
                        id = it.id,
                        day = it.day.toString(),
                        meal = it.meal.name,
                        recipeId = it.recipeId,
                        title = it.title,
                        note = it.note,
                        createdAt = it.createdAt.iso(),
                        updatedAt = it.updatedAt.iso(),
                    )
                },
            aisles = shopping.aisles().map { BackupAisle(it.id, it.name, it.position, it.updatedAt.iso()) },
            shoppingLists =
                shopping.lists().map { list ->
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
                                    unit = item.unit,
                                    food = item.food,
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

    /** Another phone may know them by other ids. */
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

    private fun recipeJson(recipe: Recipe, backup: BackupRecipe, withPhoto: Boolean): JsonObject =
        buildJsonObject {
            put("@context", "https://schema.org")
            put("@type", "Recipe")
            put("name", recipe.name)
            if (recipe.description.isNotBlank()) put("description", recipe.description)
            if (withPhoto) put("image", BackupFiles.PHOTO)
            when {
                recipe.servings > 0 -> put("recipeYield", JsonUnquotedLiteral(recipe.servings.plain()))
                !recipe.yieldText.isNullOrBlank() -> put("recipeYield", recipe.yieldText)
            }
            recipe.prepTime?.duration()?.let { put("prepTime", it) }
            recipe.cookTime?.duration()?.let { put("cookTime", it) }
            recipe.totalTime?.duration()?.let { put("totalTime", it) }
            putJsonArray("recipeIngredient") { recipe.ingredients.forEach { add(IngredientLines.line(it)) } }
            putJsonArray("recipeInstructions") {
                recipe.steps.forEach { step ->
                    addJsonObject {
                        put("@type", "HowToStep")
                        step.title?.let { put("name", it) }
                        put("text", step.text)
                    }
                }
            }
            if (recipe.categories.isNotEmpty()) putJsonArray("recipeCategory") { recipe.categories.forEach { add(it.name) } }
            // One text for all tags, so a comma within a tag would split it.
            if (recipe.tags.isNotEmpty()) put("keywords", recipe.tags.joinToString(", ") { it.name.replace(Comma, " ").trim() })
            if (recipe.tools.isNotEmpty()) putJsonArray("tool") { recipe.tools.forEach { add(it.name) } }
            if (recipe.nutrition.isNotEmpty()) {
                putJsonObject("nutrition") {
                    put("@type", "NutritionInformation")
                    recipe.nutrition.forEach { put(it.kind.schemaName, it.value) }
                }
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
        val Comma = Regex("""\s*,\s*""")

        /** Recipes may share a name, so the folder's name ends with a part of the id. */
        fun folders(recipes: List<Pair<String, String>>): Map<String, String> {
            val taken = mutableSetOf<String>()
            return recipes.associate { (id, name) ->
                val plain = slug(name).take(MAX_FOLDER).trimEnd('-').ifEmpty { "recipe" }
                val base = "$plain-${id.filter(Char::isLetterOrDigit).take(ID_IN_FOLDER).lowercase(Locale.ROOT)}"
                var folder = base
                var count = 1
                while (!taken.add(folder)) folder = "$base-${++count}"
                id to folder
            }
        }

        fun RecipeTime.duration(): String? = minutes?.takeIf { it > 0 }?.let { Duration.ofMinutes(it.toLong()).toString() }

        fun Enum<*>.backupName(): String = name.replaceFirstChar { it.lowercase(Locale.ROOT) }
    }
}
