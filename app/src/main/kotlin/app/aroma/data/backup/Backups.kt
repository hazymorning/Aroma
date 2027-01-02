package app.aroma.data.backup

import androidx.room.withTransaction
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.Staple
import app.aroma.data.AromaError
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSetup
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.CookedEntity
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.isSameMealAs
import app.aroma.data.local.nameKey
import app.aroma.data.local.searchRow
import app.aroma.data.local.words
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.type
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlin.enums.enumEntries

data class BackupPreview(
    val createdAt: Instant?,
    val recipes: Int,
    val cookbooks: Int,
    val meals: Int,
    val shoppingLists: Int,
)

/** [Replace] deletes everything on the phone first; [Merge] keeps whichever version changed last. */
enum class RestoreMode { Replace, Merge }

/** Backs up and restores everything but keys and the connection to a server. A backup that is damaged changes nothing. */
class Backups(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val settings: SettingsRepository,
    private val ai: AiSettings,
    private val log: BackupLog,
    appVersion: String,
    private val clock: Clock,
    private val withoutSync: suspend (replace: suspend () -> Unit) -> Unit,
    private val limits: BackupLimits = BackupLimits(),
) {
    private val dao = database.backup()
    private val shopping = database.shopping()
    private val writer = BackupWriter(database, photos, ::settingsOf, appVersion)

    suspend fun export(out: OutputStream, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int =
        withContext(Dispatchers.IO) {
            val begun = clock.millis()
            writer.write(out, begun, onProgress).also { log.made(begun) }
        }

    suspend fun preview(open: () -> InputStream): BackupPreview =
        withContext(Dispatchers.IO) {
            val backup = open().use { BackupReader.read(it, limits) }
            val index = backup.index
            BackupPreview(
                createdAt = millisOf(index.createdAt)?.let(Instant::ofEpochMilli),
                recipes = backup.count,
                cookbooks = index.cookbooks.size,
                meals = index.plan.size,
                shoppingLists = index.shoppingLists.size,
            )
        }

    suspend fun restore(open: () -> InputStream, mode: RestoreMode) =
        withContext(Dispatchers.IO) {
            val saved = mutableMapOf<String, Photo>()
            val new = mutableListOf<Traits>()
            try {
                val backup = open().use { read(it, mode, saved, new) }
                withContext(NonCancellable) {
                    if (mode == RestoreMode.Merge) {
                        takeIn(open, backup, saved, new)
                    } else {
                        withoutSync { replace(open, backup, saved) }
                        photos.keepOnly(recipes.photoIds())
                        restoreSettings(backup.index.settings)
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    val shown = recipes.photoIds()
                    saved.values.filter { it.id !in shown }.forEach { photos.delete(it) }
                }
            }
        }

    /** Checks the whole backup and saves the photos of what is newer in it. For a merge, [new] gets the recipes whose ids are not here. */
    private suspend fun read(
        input: InputStream,
        mode: RestoreMode,
        saved: MutableMap<String, Photo>,
        new: MutableList<Traits>,
    ): ReadBackup {
        val merging = mode == RestoreMode.Merge
        val here = if (merging) database.recipes().versions().associate { it.id to it.updatedAt } else emptyMap()
        val older = mutableSetOf<String>()
        return BackupReader.read(
            input,
            limits,
            onPhoto = { folder, bytes ->
                if (folder !in older) withContext(NonCancellable) { photos.save(bytes)?.let { saved[folder] = it } }
            },
            onRecipe = { folder, recipe ->
                if (!isNewer(recipe.updatedAt, here[recipe.id])) older += folder
                if (merging && recipe.id !in here) new += Traits(recipeOf(recipe, null), recipe.photo)
            },
        )
    }

    /** A sync that ran meanwhile, or found the old links later, would delete in Mealie what was only replaced here. */
    private suspend fun replace(open: () -> InputStream, backup: ReadBackup, saved: Map<String, Photo>) =
        database.withTransaction {
            dao.clearContent()
            database.mealie().forgetAll()
            takeIn(open, backup, saved, new = emptyList())
        }

    /** Reads the recipes a second time, now one by one into the database. If the file is another one by now, nothing changes. */
    private suspend fun takeIn(open: () -> InputStream, backup: ReadBackup, saved: Map<String, Photo>, new: List<Traits>) =
        database.withTransaction {
            val organizers = takeInOrganizers(backup.index.organizers)
            val same = sameHere(new)
            val again =
                open().use { input ->
                    BackupReader.read(input, limits) { folder, recipe -> takeIn(recipe, same[recipe.id], saved[folder], organizers) }
                }
            if (!again.digest.contentEquals(backup.digest)) throw AromaError.BackupUnreadable(AromaError.BackupUnreadable.Reason.Damaged)
            val recipeIds = database.recipes().ids().associateWith { it } + same
            takeInCookbooks(backup.index.cookbooks, organizers, recipeIds)
            takeInPlan(backup.index.plan, recipeIds)
            takeInShopping(backup.index, recipeIds)
        }

    /**
     * The ids here of recipes that the phone did not get from this backup but has in the same words, such as from the same
     * Mealie. One whose photo is missing here does not count.
     */
    private suspend fun sameHere(new: List<Traits>): Map<String, String> {
        val names = new.mapTo(mutableSetOf()) { it.name }
        val here =
            dao
                .recipes()
                .filter { nameKey(it.name) in names }
                .mapNotNull { row -> recipes.get(row.id)?.let { Traits(it, it.photo != null) } }
                .associateBy { it.words }
        return new
            .mapNotNull { recipe ->
                val same = here[recipe.words]?.takeIf { it.hasPhoto || !recipe.hasPhoto }
                same?.let { recipe.id to it.id }
            }.toMap()
    }

    /** What tells whether two recipes are the same. Of their [words] only a digest, as those of all recipes may not fit into memory. */
    private class Traits(recipe: Recipe, val hasPhoto: Boolean) {
        val id = recipe.id
        val name = nameKey(recipe.name)
        val words: ByteString

        init {
            val row = searchRow(recipe.copy(categories = emptyList(), tags = emptyList(), tools = emptyList()))
            val lines = (row.body.lines() + row.name + recipe.sourceUrl.orEmpty()).mapTo(sortedSetOf(), ::nameKey)
            words = lines.joinToString("\n").encodeUtf8().sha256()
        }
    }

    /**
     * The newer content counts, and one that has the [sameId] here keeps its own. Rating and favorite follow the phone they
     * were last set on, and the latest cooking counts.
     */
    private suspend fun takeIn(recipe: BackupRecipe, sameId: String?, photo: Photo?, organizers: OrganizerNames) {
        val rows = database.recipes()
        val id = sameId ?: recipe.id
        val local = rows.recipe(id)
        val userUpdatedAt = maxOf(millisOf(recipe.userUpdatedAt) ?: 0L, local?.userUpdatedAt ?: 0L)
        val (rating, favorite) =
            if (local == null || isNewer(recipe.userUpdatedAt, local.userUpdatedAt)) {
                recipe.rating to recipe.favorite
            } else {
                local.rating to local.favorite
            }
        val lastCooked = listOfNotNull(local?.lastCooked, millisOf(recipe.lastCooked)).maxOrNull()
        if (sameId == null && isNewer(recipe.updatedAt, local?.updatedAt)) {
            // The photo is missing from a backup made while its server was away.
            val shown = if (recipe.photo) photo ?: local?.photoId?.let(::Photo) else null
            val content = organizers.file(recipeOf(recipe, shown))
            recipes.write(
                content.copy(rating = rating, isFavorite = favorite, lastCooked = lastCooked?.let(Instant::ofEpochMilli)),
                userUpdatedAt,
            )
        } else {
            rows.setRating(id, rating, userUpdatedAt)
            rows.setFavorite(id, favorite, userUpdatedAt)
            rows.setLastCooked(id, lastCooked, userUpdatedAt)
        }
        val here = rows.cooked(id)
        val cooked = recipe.cooked.mapNotNull { cooked -> millisOf(cooked.at)?.let { CookedEntity(cooked.id, id, it) } }
        dao.upsertCooked(cooked.filter { one -> here.none { it.id != one.id && it.isSameMealAs(one.cookedAt) } })
    }

    private class Named(val id: String, name: String, val updatedAt: Long) {
        val name = name.trim()
        val key = nameKey(name)
    }

    /**
     * What the phone has for each of the backup's [names], found by id, else by name. A newer name from the backup is
     * taken unless another one has it already. What the phone lacks comes from the backup.
     */
    private fun matched(here: List<Named>, names: List<Named>): Map<Named, Named> {
        val byId = here.associateByTo(mutableMapOf()) { it.id }
        val byKey = here.associateByTo(mutableMapOf()) { it.key }
        return names.filter { it.key.isNotEmpty() }.associateWith { name ->
            val same = byId[name.id]
            val kept =
                when {
                    same == null -> byKey[name.key] ?: name
                    name.updatedAt > same.updatedAt && name.key !in byKey -> name.also { byKey.remove(same.key) }
                    else -> same
                }
            byId[kept.id] = kept
            byKey[kept.key] = kept
            kept
        }
    }

    private suspend fun takeInOrganizers(backup: List<BackupOrganizer>): OrganizerNames {
        val here = dao.organizers()
        val found = mutableMapOf<Pair<OrganizerType, String>, Organizer>()
        for (type in OrganizerType.entries) {
            val names = backup.filter { named<OrganizerType>(it.type) == type }.map { Named(it.id, it.name, millisOf(it.updatedAt) ?: 0L) }
            val matches = matched(here.filter { it.type == type }.map { Named(it.id, it.name, it.updatedAt) }, names)
            matches.forEach { (name, kept) -> found[type to name.key] = Organizer(kept.id, kept.name) }
            dao.upsertOrganizers(
                matches.filter { (name, kept) -> kept === name }.keys.map { OrganizerEntity(it.id, type, it.name, it.key, it.updatedAt) },
            )
        }
        val ids = here.mapTo(mutableSetOf()) { it.id }
        val renamed = dao.organizers().filter { now -> now.id in ids && now !in here }
        database.recipes().reindex(renamed.flatMap { database.organizers().recipeIds(it.id) }.distinct())
        return OrganizerNames(found)
    }

    private class OrganizerNames(private val byName: Map<Pair<OrganizerType, String>, Organizer>) {
        fun id(type: OrganizerType, name: String): String? = byName[type to nameKey(name)]?.id

        fun file(recipe: Recipe): Recipe =
            recipe.copy(
                categories = recipe.categories.map { of(OrganizerType.Category, it) },
                tags = recipe.tags.map { of(OrganizerType.Tag, it) },
                tools = recipe.tools.map { of(OrganizerType.Tool, it) },
            )

        private fun of(type: OrganizerType, organizer: Organizer) = byName[type to nameKey(organizer.name)] ?: organizer
    }

    /** One with the same name as one here, but not the same id, is the same cookbook created twice, so it is left out. */
    private suspend fun takeInCookbooks(books: List<BackupCookbook>, organizers: OrganizerNames, recipeIds: Map<String, String>) {
        val here = database.cookbooks().all()
        for (book in books) {
            val local = here.firstOrNull { it.id == book.id }
            if (local == null && here.any { nameKey(it.name) == nameKey(book.name) }) continue
            if (!isNewer(book.updatedAt, local?.updatedAt)) continue
            val rule = ruleOf(book.rule, organizers)
            database.cookbooks().upsert(
                CookbookEntity(book.id, book.name, book.description, book.position, rule, millisOf(book.updatedAt) ?: 0L),
            )
            if (rule == CookbookRule.Own) database.cookbooks().setMembers(book.id, book.recipes.mapNotNull(recipeIds::get).distinct())
        }
    }

    private fun ruleOf(rule: BackupRule, organizers: OrganizerNames): CookbookRule =
        when (rule.kind) {
            BackupRule.EVERYTHING -> {
                CookbookRule.Everything
            }

            BackupRule.FILED -> {
                CookbookRule.Filed(
                    rule.conditions.mapNotNull { condition ->
                        val kind = named<OrganizerKind>(condition.kind) ?: return@mapNotNull null
                        val match = named<FilingCondition.Match>(condition.match) ?: return@mapNotNull null
                        FilingCondition(kind, match, condition.names.mapNotNull { organizers.id(kind.type, it) })
                    },
                )
            }

            else -> {
                CookbookRule.Own
            }
        }

    /** A meal whose recipe is gone is only kept if it has a title of its own. One planned here just the same is left out. */
    private suspend fun takeInPlan(plan: List<BackupMeal>, recipeIds: Map<String, String>) {
        fun MealPlanEntity.planned() = copy(id = "", createdAt = 0, updatedAt = 0)
        val here = dao.mealPlan().associateBy { it.id }
        val planned = here.values.mapTo(mutableSetOf()) { it.planned() }
        val meals =
            plan.filter { isNewer(it.updatedAt, here[it.id]?.updatedAt) }.map { meal ->
                val updatedAt = millisOf(meal.updatedAt) ?: 0L
                MealPlanEntity(
                    id = meal.id,
                    day = LocalDate.parse(meal.day),
                    meal = named<Meal>(meal.meal) ?: Meal.Dinner,
                    recipeId = meal.recipeId?.let(recipeIds::get),
                    title = meal.title,
                    note = meal.note,
                    createdAt = millisOf(meal.createdAt) ?: updatedAt,
                    updatedAt = updatedAt,
                )
            }
        val new = meals.filter { it.recipeId != null || it.title.isNotBlank() }
        dao.upsertMealPlan(new.filter { it.id in here || it.planned() !in planned })
    }

    /**
     * A list of a name that the phone has already is the same one, and what is on it in the same words is left out. An item
     * that was moved to another list on the phone stays there.
     */
    private suspend fun takeInShopping(index: BackupIndex, recipeIds: Map<String, String>) {
        val aisles = takeInAisles(index.aisles)
        val lists = shopping.lists()
        val items = dao.shoppingItems().associateBy { it.id }
        val words = items.values.mapTo(mutableSetOf()) { it.listId to it.words }
        for (list in index.shoppingLists) {
            val known = lists.firstOrNull { it.id == list.id } ?: lists.firstOrNull { nameKey(it.name) == nameKey(list.name) }
            val listId = known?.id ?: list.id
            if (isNewer(list.updatedAt, known?.updatedAt)) {
                val updatedAt = millisOf(list.updatedAt) ?: 0L
                dao.upsertShoppingLists(listOf(ShoppingListEntity(listId, list.name, millisOf(list.createdAt) ?: updatedAt, updatedAt)))
                shopping.orderAisles(listId, list.aisles.mapNotNull(aisles::get))
            }
            val theirs =
                list.items.map { item ->
                    val updatedAt = millisOf(item.updatedAt) ?: 0L
                    ShoppingItemEntity(
                        id = item.id,
                        listId = listId,
                        position = item.position,
                        checked = item.checked,
                        quantity = item.quantity,
                        unit = item.unit,
                        food = item.food,
                        note = item.note,
                        aisleId = item.aisleId?.let(aisles::get),
                        createdAt = millisOf(item.createdAt) ?: updatedAt,
                        updatedAt = updatedAt,
                    )
                }
            val newer =
                theirs.filter { item ->
                    val here = items[item.id]
                    if (here == null) item.listId to item.words !in words else here.listId == listId && item.updatedAt > here.updatedAt
                }
            shopping.upsertItems(newer)
            val taken = newer.mapTo(mutableSetOf()) { it.id }
            shopping.upsertItemRecipes(
                list.items.filter { it.id in taken }.flatMap { item ->
                    item.recipes.map { ItemRecipeEntity(item.id, recipeIds[it.recipeId] ?: it.recipeId, it.name) }
                },
            )
        }
        shopping.completeAisles()
        val remembered = dao.aisleMemory().mapTo(mutableSetOf()) { it.key }
        dao.upsertAisleMemory(
            index.aisleMemory.filter { it.key !in remembered }.mapNotNull { memory ->
                aisles[memory.aisleId]?.let { AisleMemoryEntity(memory.key, it) }
            },
        )
    }

    private suspend fun takeInAisles(backup: List<BackupAisle>): Map<String, String> {
        val here = shopping.aisles()
        val matches =
            matched(
                here.map { Named(it.id, it.name, it.updatedAt) },
                backup.map { Named(it.id, it.name, millisOf(it.updatedAt) ?: 0L) },
            )
        val places = (backup.map { it.id to it.position } + here.map { it.id to it.position }).toMap()
        shopping.upsertAisles(
            matches.filter { (name, kept) -> kept === name }.keys.map {
                AisleEntity(it.id, it.name, it.key, places.getValue(it.id), it.updatedAt)
            },
        )
        return matches.entries.associate { (name, kept) -> name.id to kept.id }
    }

    private fun isNewer(updatedAt: String, here: Long?): Boolean = here == null || (millisOf(updatedAt) ?: 0L) > here

    private suspend fun settingsOf(): BackupSettings {
        val app = settings.settings.first()
        val ai = ai.state.first()
        return BackupSettings(
            name = app.name,
            theme = app.themeMode.name,
            dynamicColor = app.dynamicColor,
            language = settings.language.first().name,
            hiddenHomeSections = HomeLayout.hidden(app.home),
            home = app.home.map(HomeLayout::record),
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

    private suspend fun restoreSettings(backup: BackupSettings) {
        settings.change { app ->
            app.copy(
                name = backup.name ?: app.name,
                themeMode = named<ThemeMode>(backup.theme) ?: app.themeMode,
                dynamicColor = backup.dynamicColor ?: app.dynamicColor,
                home =
                    backup.home?.let(HomeLayout::blocks)
                        ?: backup.hiddenHomeSections?.let { HomeLayout.legacy(it.toSet(), null) }
                        ?: app.home,
                keepScreenOn = backup.keepScreenOn ?: app.keepScreenOn,
                showNextStep = backup.showNextStep ?: app.showNextStep,
                ingredientsInSteps = named<IngredientsInSteps>(backup.ingredientsInSteps) ?: app.ingredientsInSteps,
                amountsInSteps = backup.amountsInSteps ?: app.amountsInSteps,
                measureSystem = named<MeasureSystem>(backup.measures) ?: app.measureSystem,
                offerShopping = backup.offerShopping ?: app.offerShopping,
                checkUpdatesAtStart = backup.checkUpdatesAtStart ?: app.checkUpdatesAtStart,
                importWithAi = backup.importWithAi ?: app.importWithAi,
                translateImports = backup.translateImports ?: app.translateImports,
                staples = backup.staples?.let { names -> Staple.entries.filterTo(mutableSetOf()) { it.name in names } } ?: app.staples,
            )
        }
        backup.ai?.let { saved ->
            val provider = named<AiProvider>(saved.provider) ?: return@let
            // The settings show no address for Claude, so a backup cannot bring another one.
            val address = if (provider == AiProvider.Anthropic) AiSetup.ANTHROPIC else saved.address
            ai.save(AiSetup(provider, address, saved.model))
        }
        named<AppLanguage>(backup.language)?.let { settings.setLanguage(it) }
    }

    private inline fun <reified T : Enum<T>> named(name: String?): T? =
        enumEntries<T>().firstOrNull { it.name.equals(name, ignoreCase = true) }
}
