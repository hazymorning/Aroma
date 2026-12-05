package app.aroma.data.backup

import androidx.room.withTransaction
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.Staple
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSetup
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.CookbookRecipeEntity
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.CookedEntity
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.ListAisleEntity
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.nameKey
import app.aroma.data.local.toColumns
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.HomeSection
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** What a backup holds, for a look before it is restored. */
data class BackupPreview(
    val createdAt: Instant?,
    val app: String,
    val recipes: Int,
    val cookbooks: Int,
    val meals: Int,
    val shoppingLists: Int,
)

/** How a backup comes back: in place of all there is, or along with it. */
enum class RestoreMode { Replace, Merge }

/**
 * Backups of everything Aroma keeps, in an open format (see [BackupFiles]), and their way back. A
 * restore reads the whole backup before it changes anything, and changes the data in one transaction:
 * it replaces all of it, settings included, or merges with what there is, where of two versions of a
 * thing the one changed last wins. Photos it brought that nothing shows in the end go again.
 */
class Backups(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val settings: SettingsRepository,
    private val ai: AiSettings,
    appVersion: String,
    private val clock: Clock = Clock.systemUTC(),
    /** Run in the transaction of a restore that replaces all, for what keeps track of the data that goes. */
    private val onReplaced: suspend () -> Unit = {},
) {
    private val dao = database.backup()
    private val writer = BackupWriter(dao, recipes, photos, ::settingsOf, appVersion)

    /** Writes a backup of all the phone's data to [out], telling [onProgress] how far it is; how many recipes it holds. */
    suspend fun export(out: OutputStream, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int =
        withContext(Dispatchers.IO) { writer.write(out, clock.millis(), onProgress) }

    /** What the backup [open] reads holds, read without its photos. */
    suspend fun preview(open: () -> InputStream): BackupPreview =
        withContext(Dispatchers.IO) {
            val backup = open().use { BackupReader.read(it) }
            val index = backup.index
            BackupPreview(
                createdAt = millisOf(index.createdAt)?.let(Instant::ofEpochMilli),
                app = index.app,
                recipes = backup.recipes.size,
                cookbooks = index.cookbooks.size,
                meals = index.plan.size,
                shoppingLists = index.shoppingLists.size,
            )
        }

    /**
     * Restores the backup [open] reads as [mode] says; the language it was in, which the caller sets
     * on the main thread as Android asks, after a restore that replaced all.
     */
    suspend fun restore(open: () -> InputStream, mode: RestoreMode): AppLanguage? =
        withContext(Dispatchers.IO) {
            val saved = mutableMapOf<String, Photo>()
            try {
                val backup =
                    open().use { input ->
                        BackupReader.read(input) { folder, bytes -> photos.save(bytes)?.let { saved[folder] = it } }
                    }
                val shown =
                    database.withTransaction {
                        when (mode) {
                            RestoreMode.Replace -> replace(backup, saved)
                            RestoreMode.Merge -> merge(backup, saved)
                        }
                    }
                saved.values.filter { it.id !in shown }.forEach { photos.delete(it) }
                if (mode == RestoreMode.Replace) {
                    photos.keepOnly(recipes.photoIds())
                    restoreSettings(backup.index.settings)
                } else {
                    null
                }
            } catch (error: Throwable) {
                withContext(NonCancellable) { saved.values.forEach { photos.delete(it) } }
                throw error
            }
        }

    /** All the data in place of all there is; the ids of the photos the recipes show. */
    private suspend fun replace(backup: ReadBackup, saved: Map<String, Photo>): Set<String> {
        dao.clearContent()
        onReplaced()
        val organizers = organizers(backup.index.organizers, merging = false)
        val shown = mutableSetOf<String>()
        for ((folder, recipe) in ordered(backup)) {
            val photo = saved[folder]?.takeIf { recipe.photo }
            recipes.restore(recipeOf(recipe, photo), millisOf(recipe.userUpdatedAt) ?: 0L)
            dao.upsertCooked(cookedOf(recipe))
            photo?.let { shown += it.id }
        }
        restoreCookbooks(backup.index.cookbooks, organizers, merging = false)
        restorePlan(backup.index.plan, merging = false)
        restoreShopping(backup.index, merging = false)
        return shown
    }

    /** The data along with what there is, the version of each thing changed last winning; the ids of the photos recipes now show. */
    private suspend fun merge(backup: ReadBackup, saved: Map<String, Photo>): Set<String> {
        val organizers = organizers(backup.index.organizers, merging = true)
        val shown = mutableSetOf<String>()
        val rows = database.recipes()
        for ((folder, recipe) in ordered(backup)) {
            val local = rows.recipe(recipe.id)
            val updatedAt = millisOf(recipe.updatedAt) ?: 0L
            val userUpdatedAt = millisOf(recipe.userUpdatedAt) ?: 0L
            if (local == null || updatedAt > local.updatedAt) {
                val photo = saved[folder]?.takeIf { recipe.photo }
                var restored = recipeOf(recipe, photo)
                // What the user did with the recipe is the newer of the two.
                if (local != null && local.userUpdatedAt > userUpdatedAt) {
                    restored =
                        restored.copy(
                            rating = local.rating,
                            isFavorite = local.favorite,
                            lastCooked = local.lastCooked?.let(Instant::ofEpochMilli),
                        )
                }
                recipes.restore(restored, maxOf(userUpdatedAt, local?.userUpdatedAt ?: 0L))
                photo?.let { shown += it.id }
            } else if (userUpdatedAt > local.userUpdatedAt) {
                rows.setRating(recipe.id, recipe.rating, userUpdatedAt)
                rows.setFavorite(recipe.id, recipe.favorite, userUpdatedAt)
                rows.setLastCooked(recipe.id, millisOf(recipe.lastCooked), userUpdatedAt)
            }
            dao.upsertCooked(cookedOf(recipe))
        }
        restoreCookbooks(backup.index.cookbooks, organizers, merging = true)
        restorePlan(backup.index.plan, merging = true)
        restoreShopping(backup.index, merging = true)
        return shown
    }

    /** The recipes in the order of the index, then any it does not name. */
    private fun ordered(backup: ReadBackup): List<Pair<String, BackupRecipe>> {
        val named = backup.index.recipes.mapNotNull { folder -> backup.recipes[folder]?.let { folder to it } }
        val rest = backup.recipes.filterKeys { it !in backup.index.recipes }.toList()
        return named + rest
    }

    private fun cookedOf(recipe: BackupRecipe): List<CookedEntity> =
        recipe.cooked.mapNotNull { cooked -> millisOf(cooked.at)?.let { CookedEntity(cooked.id, recipe.id, it) } }

    /**
     * The backup's categories, tags and tools as there are now: one of a name there is takes its
     * place, others come with their ids, unless an id is taken. The organizers there are, by type and name.
     */
    private suspend fun organizers(backup: List<BackupOrganizer>, merging: Boolean): Map<Pair<OrganizerType, String>, String> {
        val there = if (merging) dao.organizers() else emptyList()
        val byKey = there.associate { (it.type to it.key) to it.id }.toMutableMap()
        val ids = there.mapTo(mutableSetOf()) { it.id }
        val added = mutableListOf<OrganizerEntity>()
        for (organizer in backup) {
            val type = organizerType(organizer.type) ?: continue
            val name = organizer.name.trim().takeIf { it.isNotEmpty() } ?: continue
            val key = nameKey(name)
            if ((type to key) in byKey) continue
            val id = organizer.id.takeIf { it.isNotBlank() && ids.add(it) } ?: UUID.randomUUID().toString()
            added += OrganizerEntity(id, type, name, key, millisOf(organizer.updatedAt) ?: clock.millis())
            byKey[type to key] = id
        }
        dao.upsertOrganizers(added)
        return byKey
    }

    private suspend fun restoreCookbooks(
        books: List<BackupCookbook>,
        organizers: Map<Pair<OrganizerType, String>, String>,
        merging: Boolean,
    ) {
        val there = if (merging) dao.cookbooks().associateBy { it.id } else emptyMap()
        val names = there.values.mapTo(mutableSetOf()) { nameKey(it.name) }
        val recipeIds = database.recipes().ids().toSet()
        for (book in books) {
            val updatedAt = millisOf(book.updatedAt) ?: 0L
            val local = there[book.id]
            when {
                local != null && local.updatedAt >= updatedAt -> continue

                // Another cookbook of the same name is the same one, made again.
                local == null && nameKey(book.name) in names -> continue
            }
            val rule = ruleOf(book.rule, organizers)
            dao.upsertCookbooks(
                listOf(CookbookEntity(book.id, book.name, book.description, book.position, CookbookRules.write(rule), updatedAt)),
            )
            if (rule == CookbookRule.Own) {
                dao.upsertCookbookRecipes(book.recipes.filter { it in recipeIds }.map { CookbookRecipeEntity(book.id, it) })
            }
        }
    }

    /** The backup's [rule] with the categories and tags it names by their ids here; a name there is not, the rule leaves out. */
    private fun ruleOf(rule: BackupRule, organizers: Map<Pair<OrganizerType, String>, String>): CookbookRule =
        when (rule.kind) {
            BackupRule.EVERYTHING -> {
                CookbookRule.Everything
            }

            BackupRule.FILED -> {
                CookbookRule.Filed(
                    rule.conditions.mapNotNull { condition ->
                        val kind =
                            OrganizerKind.entries.firstOrNull { it.name.equals(condition.kind, ignoreCase = true) }
                                ?: return@mapNotNull null
                        val match =
                            FilingCondition.Match.entries.firstOrNull { it.name.equals(condition.match, ignoreCase = true) }
                                ?: return@mapNotNull null
                        val type = if (kind == OrganizerKind.Category) OrganizerType.Category else OrganizerType.Tag
                        FilingCondition(kind, match, condition.names.mapNotNull { organizers[type to nameKey(it)] })
                    },
                )
            }

            else -> {
                CookbookRule.Own
            }
        }

    private suspend fun restorePlan(plan: List<BackupMeal>, merging: Boolean) {
        val recipeIds = database.recipes().ids().toSet()
        val there = if (merging) dao.mealPlan().associateBy { it.id } else emptyMap()
        val rows =
            plan.mapNotNull { meal ->
                val updatedAt = millisOf(meal.updatedAt) ?: 0L
                if ((there[meal.id]?.updatedAt ?: Long.MIN_VALUE) >= updatedAt) return@mapNotNull null
                // A meal of a recipe the phone does not have keeps the recipe's place empty, or goes where it has no words of its own.
                val recipeId = meal.recipeId?.takeIf { it in recipeIds }
                if (recipeId == null && meal.title.isBlank()) return@mapNotNull null
                MealPlanEntity(
                    meal.id,
                    meal.day,
                    meal.meal,
                    recipeId,
                    meal.title,
                    meal.note,
                    millisOf(meal.createdAt) ?: updatedAt,
                    updatedAt,
                )
            }
        dao.upsertMealPlan(rows)
    }

    /** The aisles, lists and their items, and what aisle things were put in last. */
    private suspend fun restoreShopping(index: BackupIndex, merging: Boolean) {
        val aisleIds = aisles(index.aisles, merging)
        val there = if (merging) dao.shoppingLists().associateBy { it.id } else emptyMap()
        val items = if (merging) dao.shoppingItems().associateBy { it.id } else emptyMap()
        val itemIds = items.keys.toMutableSet()
        for (list in index.shoppingLists) {
            val updatedAt = millisOf(list.updatedAt) ?: 0L
            val local = there[list.id]
            if (local == null || updatedAt > local.updatedAt) {
                dao.upsertShoppingLists(listOf(ShoppingListEntity(list.id, list.name, millisOf(list.createdAt) ?: updatedAt, updatedAt)))
            }
            if (local == null) {
                val order = list.aisles.mapNotNull(aisleIds::get).distinct()
                dao.upsertListAisles(order.mapIndexed { position, aisle -> ListAisleEntity(list.id, aisle, position) })
            }
            val rows =
                list.items.mapNotNull { item ->
                    val changed = millisOf(item.updatedAt) ?: 0L
                    val kept = items[item.id]
                    if (kept != null && (kept.listId != list.id || kept.updatedAt >= changed)) return@mapNotNull null
                    if (kept == null && !itemIds.add(item.id)) return@mapNotNull null
                    ShoppingItemEntity(
                        id = item.id,
                        listId = list.id,
                        position = item.position,
                        checked = item.checked,
                        quantity = item.quantity,
                        unit = item.unit?.unit().toColumns(),
                        food = item.food?.food().toColumns(),
                        note = item.note,
                        aisleId = item.aisleId?.let(aisleIds::get),
                        createdAt = millisOf(item.createdAt) ?: changed,
                        updatedAt = changed,
                    )
                }
            dao.upsertShoppingItems(rows)
            val restored = rows.mapTo(mutableSetOf()) { it.id }
            dao.upsertItemRecipes(
                list.items.filter { it.id in restored }.flatMap { item ->
                    item.recipes.map { ItemRecipeEntity(item.id, it.recipeId, it.name) }
                },
            )
        }
        val remembered = if (merging) dao.aisleMemory().mapTo(mutableSetOf()) { it.key } else mutableSetOf()
        dao.upsertAisleMemory(
            index.aisleMemory.mapNotNull { memory ->
                val aisle = aisleIds[memory.aisleId] ?: return@mapNotNull null
                AisleMemoryEntity(memory.key, aisle).takeIf { remembered.add(memory.key) }
            },
        )
    }

    /** The backup's aisles as there are now, one of a name there is in its place: the id each has here, by its id in the backup. */
    private suspend fun aisles(backup: List<BackupAisle>, merging: Boolean): Map<String, String> {
        val there = if (merging) dao.aisles() else emptyList()
        val byKey = there.associate { it.key to it.id }.toMutableMap()
        val ids = there.mapTo(mutableSetOf()) { it.id }
        val added = mutableListOf<AisleEntity>()
        val map = mutableMapOf<String, String>()
        for (aisle in backup) {
            val name = aisle.name.trim().takeIf { it.isNotEmpty() } ?: continue
            val key = nameKey(name)
            val id =
                byKey[key] ?: (aisle.id.takeIf { it.isNotBlank() && ids.add(it) } ?: UUID.randomUUID().toString()).also { id ->
                    added += AisleEntity(id, name, key, aisle.position, millisOf(aisle.updatedAt) ?: clock.millis())
                    byKey[key] = id
                }
            map[aisle.id] = id
        }
        dao.upsertAisles(added)
        return map
    }

    /** The settings as a backup keeps them, without what unlocks a service. */
    private suspend fun settingsOf(): BackupSettings {
        val app = settings.settings.first()
        val setup = ai.state.first().setup
        return BackupSettings(
            theme = app.themeMode.name,
            dynamicColor = app.dynamicColor,
            language = settings.language.name,
            hiddenHomeSections = (HomeSection.entries - app.homeSections).map { it.name },
            keepScreenOn = app.keepScreenOn,
            showNextStep = app.showNextStep,
            ingredientsInSteps = app.ingredientsInSteps.name,
            amountsInSteps = app.amountsInSteps,
            measures = app.measureSystem.name,
            offerShopping = app.offerShopping,
            checkUpdatesAtStart = app.checkUpdatesAtStart,
            importWithAi = app.importWithAi,
            translateImports = app.translateImports,
            staples = app.staples.map { it.name },
            ai = BackupAi(setup.provider.name, setup.address, setup.model),
        )
    }

    /** Takes over the backup's settings, each it names; the language it was in, for the caller to set. */
    private suspend fun restoreSettings(backup: BackupSettings): AppLanguage? {
        backup.theme?.let { named(it, ThemeMode.entries) }?.let { settings.setThemeMode(it) }
        backup.dynamicColor?.let { settings.setDynamicColor(it) }
        backup.hiddenHomeSections?.let { hidden ->
            HomeSection.entries.forEach { section -> settings.setHomeSection(section, shown = section.name !in hidden) }
        }
        backup.keepScreenOn?.let { settings.setKeepScreenOn(it) }
        backup.showNextStep?.let { settings.setShowNextStep(it) }
        backup.ingredientsInSteps?.let { named(it, IngredientsInSteps.entries) }?.let { settings.setIngredientsInSteps(it) }
        backup.amountsInSteps?.let { settings.setAmountsInSteps(it) }
        backup.measures?.let { named(it, MeasureSystem.entries) }?.let { settings.setMeasureSystem(it) }
        backup.offerShopping?.let { settings.setOfferShopping(it) }
        backup.checkUpdatesAtStart?.let { settings.setCheckUpdatesAtStart(it) }
        backup.importWithAi?.let { settings.setImportWithAi(it) }
        backup.translateImports?.let { settings.setTranslateImports(it) }
        backup.staples?.let { names -> settings.setStaples(Staple.entries.filterTo(mutableSetOf()) { it.name in names }) }
        backup.ai?.let { saved ->
            val provider = named(saved.provider, AiProvider.entries) ?: return@let
            ai.save(AiSetup(provider, saved.address, saved.model))
        }
        return backup.language?.let { named(it, AppLanguage.entries) }
    }

    private fun organizerType(name: String): OrganizerType? = OrganizerType.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun <T : Enum<T>> named(name: String, entries: List<T>): T? =
        entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
}
