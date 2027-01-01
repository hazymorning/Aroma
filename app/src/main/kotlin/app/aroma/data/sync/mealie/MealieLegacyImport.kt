package app.aroma.data.sync.mealie

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.attempt
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.MealieItemLink
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.MealieQueuedChange
import app.aroma.data.local.MealieRecipeLink
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.nameKey
import app.aroma.data.local.toOrganizer
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.resolve
import coil3.disk.DiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

/**
 * Takes over what Aroma 1.1 kept of Mealie as the phone's own data, linked to Mealie so that the sync makes nothing twice.
 * It goes over all at once, together with the end of the old tables: an import that is cut short starts anew.
 */
class MealieLegacyImport(
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val sessions: SessionStore,
    private val oldPhotos: File,
    private val clock: Clock,
) {
    private val links = database.mealie()

    suspend fun run(): Map<String, String>? {
        if (!hasOldTables()) return null
        return database.withTransaction {
            val db = database.openHelper.writableDatabase
            val lists = Import(db).run()
            OldTables.forEach { db.execSQL("DROP TABLE `$it`") }
            lists
        }
    }

    private suspend fun hasOldTables(): Boolean =
        withContext(Dispatchers.IO) {
            val db = database.openHelper.readableDatabase
            db.query("SELECT 1 FROM sqlite_master WHERE name = 'legacy_cache'").use { it.moveToFirst() }
        }

    /**
     * Copies the photos 1.1 had loaded and deletes what it kept of them. Cut short, it goes on at the next call. A photo that
     * is not there is loaded from Mealie when it is shown. False if there was nothing to copy.
     */
    suspend fun copyPhotos(): Boolean =
        withContext(Dispatchers.IO) {
            if (!oldPhotos.isDirectory) return@withContext false
            sessions.load()?.let { copyPhotos(it.serverUrl) }
            oldPhotos.deleteRecursively()
        }

    private suspend fun copyPhotos(address: String) {
        val cache =
            DiskCache
                .Builder()
                .directory(oldPhotos.toOkioPath())
                .build()
        for (link in links.recipeLinks()) {
            val photo = link.photoId?.let(::Photo) ?: continue
            for ((size, names) in PhotoNames.filterKeys { !photos.has(photo, it) }) {
                val loaded =
                    names.firstNotNullOfOrNull { name ->
                        val url = "$address/api/media/recipes/${link.mealieId}/images/$name?version=${link.photoVersion}"
                        cache.openSnapshot(url)?.use { FileSystem.SYSTEM.read(it.data) { readByteArray() } }
                    }
                loaded?.let { attempt { photos.put(photo, size, it) } }
            }
        }
        cache.shutdown()
    }

    private inner class Import(private val db: SupportSQLiteDatabase) {
        private val now = clock.instant()
        private val millis = now.toEpochMilli()

        /** Without the pantry's index, which can be too large to read. The app makes its own from the recipes. */
        private val cache: Map<String, String> =
            rows("SELECT `key`, json FROM legacy_cache WHERE `key` != 'pantry-index'").associate { (key, json) -> key to json }

        private val cookbooks = cached("cookbook-covers", ListSerializer(CookbookCopy.serializer())).orEmpty()

        /** 1.1 kept the plan of several ranges of days, which overlap. */
        private val plan =
            cachedUnder("mealplan:")
                .flatMap { json ->
                    decoded(json, PlanCopy.serializer())?.entries ?: decoded(json, ListSerializer(MealCopy.serializer())).orEmpty()
                }.distinctBy { it.id }

        private val organizers = mutableMapOf<String, OrganizerLinks.Linked>()
        private val recipeIds = mutableMapOf<String, String>()

        suspend fun run(): Map<String, String> {
            addOrganizers()
            addRecipes()
            addCookbooks()
            addPlan()
            queueChanges()
            return addLists()
        }

        private fun rows(sql: String): List<List<String>> =
            db.query(sql).use { cursor ->
                buildList { while (cursor.moveToNext()) add(List(cursor.columnCount) { cursor.getString(it) }) }
            }

        private fun <T> cached(key: String, serializer: KSerializer<T>): T? = cache[key]?.let { decoded(it, serializer) }

        private fun cachedUnder(prefix: String): Collection<String> = cache.filterKeys { it.startsWith(prefix) }.values

        private fun <T> decoded(json: String, serializer: KSerializer<T>): T? =
            runCatching { MealieJson.decodeFromString(serializer, json) }.getOrNull()

        private suspend fun addOrganizers() {
            val copy = cached("organizers", OrganizersCopy.serializer()) ?: return
            copy.categories.forEach { addOrganizer(OrganizerType.Category, it) }
            copy.tags.forEach { addOrganizer(OrganizerType.Tag, it) }
        }

        /** Two names that only differ in case or accents are one on the phone, which goes with Mealie's first. */
        private suspend fun addOrganizer(type: OrganizerType, theirs: OrganizerDto) {
            if (theirs.id in organizers) return
            val here = database.organizers().resolve(type, listOf(Organizer.new(theirs.name)), millis).singleOrNull() ?: return
            if (links.link(type.kind, here.id) == null) links.upsertLink(MealieLink(type.kind, here.id, theirs.id, millis, null))
            organizers[theirs.id] = OrganizerLinks.Linked(type, here.toOrganizer(), theirs)
        }

        /** 1.1 had some recipes whole, and of the others only what its lists show. The sync adds what is missing. */
        private suspend fun addRecipes() {
            val whole =
                rows("SELECT json FROM legacy_recipe_detail")
                    .mapNotNull { (json) -> decoded(json, RecipeDto.serializer())?.let { it to json } }
                    .associateBy { (recipe) -> recipe.id }
            val listed =
                rows("SELECT json FROM legacy_recipe_summary").mapNotNull { (json) -> decoded(json, RecipeDto.serializer()) } +
                    cookbooks.mapNotNull { it.cover } +
                    plan.mapNotNull { it.recipe }
            val newest = listed.groupBy { it.id }.mapValues { (_, copies) -> copies.maxBy { it.updatedAt.orEmpty() } }
            val ratings = cached("ratings", ListSerializer(RatingDto.serializer())).orEmpty().associateBy { it.recipeId }
            for (mealieId in whole.keys + newest.keys) {
                val (recipe, base) =
                    whole[mealieId] ?: newest.getValue(mealieId).let { it to MealieJson.encodeToString(RecipeDto.serializer(), it) }
                addRecipe(recipe, base, complete = mealieId in whole, newest[mealieId], ratings[mealieId])
            }
        }

        private suspend fun addRecipe(
            theirs: RecipeDto,
            base: String,
            complete: Boolean,
            listed: RecipeDto?,
            rating: RatingDto?,
        ) {
            theirs.organizers.forEach { (type, organizer) -> addOrganizer(type, organizer) }
            val photoVersion = imageKey(theirs.image)
            val recipe =
                theirs.copy(lastMade = listed?.lastMade).toRecipe(UUID.randomUUID().toString()) { organizers[it.id]?.here }.copy(
                    photo = photoVersion?.let { Photo(UUID.randomUUID().toString()) },
                    rating = rating?.rating?.takeIf { it > 0 },
                    isFavorite = rating?.isFavorite == true,
                    createdAt = instantOf(listed?.createdAt ?: listed?.dateAdded) ?: now,
                    updatedAt = now,
                )
            recipeIds[theirs.id] = recipe.id
            recipes.write(recipe, userUpdatedAt = millis)
            links.upsertRecipeLink(
                MealieRecipeLink(
                    localId = recipe.id,
                    mealieId = theirs.id,
                    slug = theirs.slug,
                    serverVersion = theirs.updatedAt,
                    localVersion = millis,
                    base = base,
                    complete = complete,
                    photoVersion = photoVersion,
                    photoId = recipe.photo?.id,
                    rating = recipe.rating,
                    favorite = recipe.isFavorite,
                ),
            )
        }

        private suspend fun addCookbooks() {
            val dao = database.cookbooks()
            val known = OrganizerLinks(organizers.values)
            cookbooks.map { it.cookbook }.sortedBy { it.position }.forEachIndexed { position, book ->
                val id = UUID.randomUUID().toString()
                val rule = cookbookRule(book, known)
                dao.upsert(CookbookEntity(id, book.name, book.description.orEmpty(), position, rule, millis))
                if (rule == CookbookRule.Own) {
                    val held = cached("cookbook-recipes:${book.id}", ListSerializer(String.serializer())).orEmpty()
                    dao.setMembers(id, held.mapNotNull(recipeIds::get))
                }
                val base = MealieJson.encodeToString(CookbookDto.serializer(), book)
                links.upsertLink(MealieLink(MealieKind.Cookbook, id, book.id, millis, base))
            }
        }

        private suspend fun addPlan() {
            for (entry in plan) {
                val day = runCatching { LocalDate.parse(entry.date.take(DATE_LENGTH)) }.getOrNull() ?: continue
                val recipe = entry.recipeId?.let { recipeIds[it] ?: continue }
                val id = UUID.randomUUID().toString()
                val meal = mealOf(entry.entryType)
                val row = MealPlanEntity(id, day, meal, recipe, entry.title.orEmpty(), entry.text.orEmpty(), millis, millis)
                database.mealPlan().upsert(row)
                links.upsertLink(MealieLink(MealieKind.Plan, id, entry.id.toString(), millis, null))
            }
        }

        private suspend fun queueChanges() {
            val waiting = rows("SELECT listId, itemId, kind, payload, createdAt FROM legacy_pending_change ORDER BY id")
            links.queue(
                waiting.map { (list, item, kind, payload, at) ->
                    MealieQueuedChange(listId = list, itemId = item, kind = kind, payload = payload, createdAt = at.toLong())
                },
            )
        }

        /** Of a list that was never opened, 1.1 had only the name. */
        private suspend fun addLists(): Map<String, String> {
            val dao = database.shopping()
            val opened =
                cachedUnder("shopping:list:")
                    .mapNotNull { json -> decoded(json, ShoppingListDto.serializer())?.let { it to json.json() } }
                    .associateBy { (list) -> list.id }
            val aisles = addAisles(opened.values.map { (list) -> list })
            val listed = cached("shopping:lists", ListSerializer(ShoppingListDto.serializer())).orEmpty()
            val names = listed.associate { it.id to it.name } + opened.mapValues { (_, copy) -> copy.first.name }
            val ids = mutableMapOf<String, String>()
            for ((mealieId, name) in names) {
                val id = UUID.randomUUID().toString()
                dao.insertList(ShoppingListEntity(id, name.orEmpty(), createdAt = millis + ids.size, updatedAt = millis))
                ids[mealieId] = id
                val copy = opened[mealieId]
                val base = copy?.let { (_, json) -> JsonObject(json - "listItems").toString() }
                links.upsertLink(MealieLink(MealieKind.List, id, mealieId, millis, base))
                val order = copy?.first?.labelOrder.orEmpty()
                dao.orderAisles(id, order.mapNotNull(aisles::get))
                copy?.let { (list, json) -> addItems(id, list, json, aisles) }
            }
            return ids
        }

        /** Every list has the same aisles on the phone, and labels of the same name are one. */
        private suspend fun addAisles(lists: List<ShoppingListDto>): Map<String, String> {
            val dao = database.shopping()
            val labels =
                lists.flatMap { list ->
                    list.labelSettings.sortedBy { it.position }.mapNotNull { it.label } + list.listItems.mapNotNull { it.label }
                }
            val aisles = mutableMapOf<String, String>()
            for (label in labels.distinctBy { it.id }) {
                val name = label.name.trim().ifEmpty { continue }
                val same = dao.aisleByKey(nameKey(name))
                val aisle = same ?: dao.addAisle(name, millis)
                if (same == null) links.upsertLink(MealieLink(MealieKind.Aisle, aisle.id, label.id, millis, null))
                aisles[label.id] = aisle.id
            }
            val remembered = cached("shopping:aisles", MapSerializer(String.serializer(), String.serializer())).orEmpty()
            for ((item, label) in remembered) aisles[label]?.let { dao.remember(AisleMemoryEntity(item, it)) }
            return aisles
        }

        /** An item keeps the names of its recipes, also of those that are not on the phone. */
        private suspend fun addItems(listId: String, list: ShoppingListDto, json: JsonObject, aisles: Map<String, String>) {
            val dao = database.shopping()
            val names = list.recipeReferences.associate { it.recipeId to it.recipe?.name.orEmpty() }
            for ((item, base) in list.listItems zip json["listItems"].objects()) {
                val id = UUID.randomUUID().toString()
                dao.upsertItems(listOf(item.toEntity(id, listId, item.label?.let { aisles[it.id] }, millis)))
                val used = item.recipeReferences.mapNotNull { it.recipeId }.distinct()
                dao.upsertItemRecipes(
                    used.map { ItemRecipeEntity(id, recipeIds[it] ?: UUID.randomUUID().toString(), names[it].orEmpty()) },
                )
                links.upsertItemLink(MealieItemLink(id, listId, item.id, millis, base.toString()))
            }
        }
    }

    @Serializable
    private data class OrganizersCopy(val categories: List<OrganizerDto> = emptyList(), val tags: List<OrganizerDto> = emptyList())

    @Serializable
    private data class CookbookCopy(val cookbook: CookbookDto, val cover: RecipeDto? = null)

    @Serializable
    private data class PlanCopy(val entries: List<MealCopy>)

    @Serializable
    private data class MealCopy(
        val id: Int,
        val date: String,
        val entryType: String? = null,
        val title: String? = null,
        val text: String? = null,
        val recipeId: String? = null,
        val recipe: RecipeDto? = null,
    )

    private companion object {
        val OldTables = listOf("legacy_recipe_summary", "legacy_recipe_detail", "legacy_cache", "legacy_pending_change")

        /** What Mealie calls its versions of a photo that suit each size, the best first. */
        val PhotoNames =
            mapOf(
                PhotoSize.Full to listOf(ORIGINAL_PHOTO, SMALL_PHOTO),
                PhotoSize.Small to listOf(SMALL_PHOTO, "tiny-original.webp", ORIGINAL_PHOTO),
            )
    }
}
