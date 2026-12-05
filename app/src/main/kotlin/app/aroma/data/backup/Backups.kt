package app.aroma.data.backup

import androidx.room.withTransaction
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.Staple
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSetup
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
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
import kotlinx.coroutines.ensureActive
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
    private val limits: BackupLimits = BackupLimits(),
) {
    private val dao = database.backup()
    private val writer = BackupWriter(database, recipes, photos, ::settingsOf, appVersion)

    /** Writes a backup of all the phone's data to [out], telling [onProgress] how far it is; how many recipes it holds. */
    suspend fun export(out: OutputStream, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int =
        withContext(Dispatchers.IO) { writer.write(out, clock.millis(), onProgress) }

    /** What the backup [open] reads holds, read without its photos. */
    suspend fun preview(open: () -> InputStream): BackupPreview =
        withContext(Dispatchers.IO) {
            val backup = open().use { BackupReader.read(it, limits) }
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
     * on the main thread as Android asks, after a restore that replaced all. Until the data is changed,
     * the restore can be stopped, and a failure takes the photos it brought away again. Once the data
     * changes, it goes to the end, and what the data then shows stays.
     */
    suspend fun restore(open: () -> InputStream, mode: RestoreMode): AppLanguage? =
        withContext(Dispatchers.IO) {
            val saved = mutableMapOf<String, Photo>()
            val (backup, shown) =
                try {
                    val backup =
                        open().use { input ->
                            BackupReader.read(input, limits) { folder, bytes ->
                                // Noted as soon as it is written, so a restore stopped right then takes it away too.
                                withContext(NonCancellable) { photos.save(bytes) }?.let { saved[folder] = it }
                                ensureActive()
                            }
                        }
                    val shown =
                        withContext(NonCancellable) {
                            database.withTransaction {
                                when (mode) {
                                    RestoreMode.Replace -> replace(backup, saved)
                                    RestoreMode.Merge -> merge(backup, saved)
                                }
                            }
                        }
                    backup to shown
                } catch (error: Throwable) {
                    withContext(NonCancellable) { saved.values.forEach { photos.delete(it) } }
                    throw error
                }
            withContext(NonCancellable) {
                saved.values.filter { it.id !in shown }.forEach { photos.delete(it) }
                if (mode == RestoreMode.Replace) {
                    photos.keepOnly(recipes.photoIds())
                    restoreSettings(backup.index.settings)
                } else {
                    null
                }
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
            recipes.restore(organizers.file(recipeOf(recipe, photo)), millisOf(recipe.userUpdatedAt) ?: 0L)
            dao.upsertCooked(cookedOf(recipe))
            photo?.let { shown += it.id }
        }
        restoreCookbooks(backup.index.cookbooks, organizers, merging = false)
        restorePlan(backup.index.plan, merging = false)
        restoreShopping(backup.index, merging = false)
        return shown
    }

    /**
     * The data along with what there is, the version of each thing changed last winning; the ids of
     * the photos recipes now show. A recipe's rating and whether it is saved come from the side the user
     * touched last; the last time it was cooked is the latest either side knows of.
     */
    private suspend fun merge(backup: ReadBackup, saved: Map<String, Photo>): Set<String> {
        val organizers = organizers(backup.index.organizers, merging = true)
        val shown = mutableSetOf<String>()
        val rows = database.recipes()
        for ((folder, recipe) in ordered(backup)) {
            val local = rows.recipe(recipe.id)
            val updatedAt = millisOf(recipe.updatedAt) ?: 0L
            val userUpdatedAt = millisOf(recipe.userUpdatedAt) ?: 0L
            val history = cookedOf(recipe)
            val lastCooked =
                listOfNotNull(
                    local?.lastCooked,
                    millisOf(recipe.lastCooked),
                    history.maxOfOrNull { it.cookedAt },
                    rows.cooked(recipe.id).maxOfOrNull { it.cookedAt },
                ).maxOrNull()
            val touched = maxOf(userUpdatedAt, local?.userUpdatedAt ?: 0L)
            val backupTouchedLast = local == null || userUpdatedAt > local.userUpdatedAt
            if (local == null || updatedAt > local.updatedAt) {
                // A photo the backup has but could not bring along leaves the phone's in its place.
                val photo = if (recipe.photo) saved[folder] ?: local?.photoId?.let(::Photo) else null
                val content = organizers.file(recipeOf(recipe, photo))
                val restored = if (backupTouchedLast) content else content.copy(rating = local.rating, isFavorite = local.favorite)
                recipes.restore(restored.copy(lastCooked = lastCooked?.let(Instant::ofEpochMilli)), touched)
                if (photo != null && photo == saved[folder]) shown += photo.id
            } else {
                if (backupTouchedLast) {
                    rows.setRating(recipe.id, recipe.rating, touched)
                    rows.setFavorite(recipe.id, recipe.favorite, touched)
                }
                if (lastCooked != local.lastCooked) rows.setLastCooked(recipe.id, lastCooked, touched)
            }
            dao.upsertCooked(history)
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
     * The backup's categories, tags and tools as there are now. One the phone has, by its id or else by
     * its name, takes its place, and takes the backup's name where that is newer and no other has it;
     * the others come with their ids, unless an id is taken.
     */
    private suspend fun organizers(backup: List<BackupOrganizer>, merging: Boolean): OrganizerNames {
        val there = if (merging) dao.organizers() else emptyList()
        val byId = there.associateBy { it.id }.toMutableMap()
        val byKey = there.associateBy { it.type to it.key }.toMutableMap()
        val found = mutableMapOf<Pair<OrganizerType, String>, Organizer>()
        val changed = mutableListOf<OrganizerEntity>()
        for (organizer in backup) {
            val type = organizerType(organizer.type) ?: continue
            val name = organizer.name.trim().takeIf { it.isNotEmpty() } ?: continue
            val key = nameKey(name)
            val updatedAt = millisOf(organizer.updatedAt) ?: clock.millis()
            val same = byId[organizer.id]?.takeIf { it.type == type }
            val kept =
                when {
                    same != null && same.key != key && updatedAt > same.updatedAt && (type to key) !in byKey -> {
                        byKey.remove(type to same.key)
                        same.copy(name = name, key = key, updatedAt = updatedAt).also { changed += it }
                    }

                    same != null -> {
                        same
                    }

                    else -> {
                        byKey[type to key] ?: OrganizerEntity(
                            organizer.id.takeIf { it.isNotBlank() && it !in byId } ?: UUID.randomUUID().toString(),
                            type,
                            name,
                            key,
                            updatedAt,
                        ).also { changed += it }
                    }
                }
            byId[kept.id] = kept
            byKey[type to kept.key] = kept
            found[type to key] = Organizer(kept.id, kept.name)
        }
        dao.upsertOrganizers(changed)
        return OrganizerNames(found)
    }

    /** The phone's categories, tags and tools by the type and the key of the name the backup knows them by. */
    private class OrganizerNames(private val byName: Map<Pair<OrganizerType, String>, Organizer>) {
        fun id(type: OrganizerType, name: String): String? = byName[type to nameKey(name)]?.id

        /** [recipe] filed under the phone's own of the names it has; a name the phone has none of is made. */
        fun file(recipe: Recipe): Recipe =
            recipe.copy(
                categories = recipe.categories.map { of(OrganizerType.Category, it) },
                tags = recipe.tags.map { of(OrganizerType.Tag, it) },
                tools = recipe.tools.map { of(OrganizerType.Tool, it) },
            )

        private fun of(type: OrganizerType, organizer: Organizer) = byName[type to nameKey(organizer.name)] ?: organizer
    }

    private suspend fun restoreCookbooks(books: List<BackupCookbook>, organizers: OrganizerNames, merging: Boolean) {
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
            // The backup's cookbook is the newer: it holds what it held then, no more.
            if (rule == CookbookRule.Own) database.cookbooks().setMembers(book.id, book.recipes.filter { it in recipeIds })
        }
    }

    /** The backup's [rule] with the categories and tags it names by their ids here; a name there is not, the rule leaves out. */
    private fun ruleOf(rule: BackupRule, organizers: OrganizerNames): CookbookRule =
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
                        FilingCondition(kind, match, condition.names.mapNotNull { organizers.id(type, it) })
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
        everyAisleOnEveryList()
        val remembered = if (merging) dao.aisleMemory().mapTo(mutableSetOf()) { it.key } else mutableSetOf()
        dao.upsertAisleMemory(
            index.aisleMemory.mapNotNull { memory ->
                val aisle = aisleIds[memory.aisleId] ?: return@mapNotNull null
                AisleMemoryEntity(memory.key, aisle).takeIf { remembered.add(memory.key) }
            },
        )
    }

    /** Every list has every aisle, as one made on the phone has: those a list lacks follow its own, in their order. */
    private suspend fun everyAisleOnEveryList() {
        val aisles = dao.aisles().sortedBy { it.position }.map { it.id }
        val byList = dao.listAisles().groupBy { it.listId }
        dao.upsertListAisles(
            dao.shoppingLists().flatMap { list ->
                val own = byList[list.id].orEmpty()
                val next = (own.maxOfOrNull { it.position } ?: -1) + 1
                aisles.filter { id -> own.none { it.aisleId == id } }.mapIndexed { index, id -> ListAisleEntity(list.id, id, next + index) }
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
        val ai = ai.state.first()
        return BackupSettings(
            name = app.name,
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
            ai = ai.takeIf { it.configured }?.setup?.let { BackupAi(it.provider.name, it.address, it.model) },
        )
    }

    /** Takes over the backup's settings, each it names; the language it was in, for the caller to set. */
    private suspend fun restoreSettings(backup: BackupSettings): AppLanguage? {
        backup.name?.let { settings.setName(it) }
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
