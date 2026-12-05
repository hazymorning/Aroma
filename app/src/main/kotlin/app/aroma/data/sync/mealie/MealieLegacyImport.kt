package app.aroma.data.sync.mealie

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.PantryFood
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.Staple
import app.aroma.data.local.AisleEntity
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.ItemRecipeEntity
import app.aroma.data.local.ListAisleEntity
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.OrganizerEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.PantryNeedsEntity
import app.aroma.data.local.ShoppingItemEntity
import app.aroma.data.local.ShoppingListEntity
import app.aroma.data.local.nameKey
import app.aroma.data.local.rowsOf
import app.aroma.data.local.searchRow
import app.aroma.data.local.toColumns
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.PantryRepository
import coil3.disk.DiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * One-time migration of Aroma 1.1's Mealie cache into local data, linked so the sync duplicates nothing. It runs in
 * one transaction that also drops the old tables, so an interrupted migration restarts cleanly.
 */
class MealieLegacyImport(
    private val database: AromaDatabase,
    private val photos: PhotoStore,
    /** Aroma 1.1's image loader cache. */
    private val imageCache: File,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Local list ids by Mealie id. */
    data class Result(val lists: Map<String, String>)

    /** Returns null if there was nothing to migrate. */
    suspend fun run(): Result? {
        if (LEGACY_TABLES.none { exists(it) }) return null
        return database.withTransaction {
            val db = database.openHelper.writableDatabase
            val result = Importer(db, clock.instant()).run()
            LEGACY_TABLES.forEach { db.execSQL("DROP TABLE IF EXISTS `$it`") }
            result
        }
    }

    private suspend fun exists(table: String): Boolean =
        withContext(Dispatchers.IO) {
            database.openHelper.readableDatabase
                .query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table))
                .use { it.moveToFirst() }
        }

    /** Copies 1.1's cached photos, then deletes the cache; resumes if interrupted. Missing photos load from Mealie later. */
    suspend fun copyPhotos(server: String?) {
        withContext(Dispatchers.IO) {
            if (!imageCache.isDirectory) return@withContext
            if (server != null) {
                val cache =
                    DiskCache
                        .Builder()
                        .directory(imageCache.toOkioPath())
                        .build()
                val recipes = database.recipes()
                for (link in database.mealie().recipeLinks()) {
                    val version = link.photoVersion ?: continue
                    val photo = recipes.recipe(link.localId)?.photoId?.let(::Photo) ?: continue
                    for ((size, renditions) in Renditions) {
                        if (photos.has(photo, size)) continue
                        val bytes =
                            renditions.firstNotNullOfOrNull { rendition ->
                                val url = "$server/api/media/recipes/${link.mealieId}/images/$rendition?version=$version"
                                cache.openSnapshot(url)?.use { snapshot -> FileSystem.SYSTEM.read(snapshot.data) { readByteArray() } }
                            } ?: continue
                        photos.put(photo, size, bytes)
                    }
                }
                cache.shutdown()
            }
            imageCache.deleteRecursively()
        }
    }

    /** Must run on the transaction's connection. */
    private inner class Importer(private val db: SupportSQLiteDatabase, private val now: Instant) {
        private val millis = now.toEpochMilli()
        private val cache: Map<String, String> =
            rows("SELECT `key`, json FROM legacy_cache").associate { it[0].orEmpty() to it[1].orEmpty() }
        private val organizers = mutableMapOf<Pair<MealieKind, String>, OrganizerEntity>()
        private val organizerSlugs = mutableMapOf<Pair<MealieKind, String>, OrganizerEntity>()
        private val recipeIds = mutableMapOf<String, String>()

        suspend fun run(): Result {
            importOrganizers()
            importRecipes()
            importCookbooks()
            importPlan()
            val lists = importShopping()
            return Result(lists)
        }

        private fun rows(sql: String): List<List<String?>> =
            db.query(sql).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
                    }
                }
            }

        private fun <T> cached(key: String, serializer: KSerializer<T>): T? =
            cache[key]?.let { runCatching { MealieJson.decodeFromString(serializer, it) }.getOrNull() }

        private fun <T> decode(json: String?, serializer: KSerializer<T>): T? =
            json?.let { runCatching { MealieJson.decodeFromString(serializer, it) }.getOrNull() }

        private suspend fun organizer(kind: MealieKind, dto: OrganizerDto): OrganizerEntity? {
            organizers[kind to dto.id]?.let { return it }
            val name = dto.name.trim().takeIf { it.isNotEmpty() } ?: return null
            val type =
                when (kind) {
                    MealieKind.Category -> OrganizerType.Category
                    MealieKind.Tag -> OrganizerType.Tag
                    else -> OrganizerType.Tool
                }
            val dao = database.organizers()
            val entity =
                dao.byKey(type, nameKey(name)) ?: OrganizerEntity(UUID.randomUUID().toString(), type, name, nameKey(name), millis).also {
                    dao.insert(it)
                    database.mealie().upsertLinks(listOf(MealieLink(kind, it.id, dto.id, millis, null)))
                }
            organizers[kind to dto.id] = entity
            if (dto.slug.isNotBlank()) organizerSlugs[kind to dto.slug] = entity
            return entity
        }

        private suspend fun importOrganizers() {
            val copy = cached(ORGANIZERS, OrganizersCopy.serializer()) ?: return
            copy.categories.forEach { organizer(MealieKind.Category, it) }
            copy.tags.forEach { organizer(MealieKind.Tag, it) }
        }

        /** Imports every recipe 1.1 cached, preferring full details over summaries. */
        private suspend fun importRecipes() {
            val details =
                rows("SELECT json FROM legacy_recipe_detail")
                    .mapNotNull { decode(it[0], RecipeDto.serializer())?.let { dto -> dto to it[0].orEmpty() } }
                    .associateBy { it.first.id }
            val summaries = mutableMapOf<String, Pair<RecipeSummaryDto, String>>()

            fun offer(summary: RecipeSummaryDto) {
                val known = summaries[summary.id]?.first
                if (known == null || (summary.updatedAt ?: "") > (known.updatedAt ?: "")) {
                    summaries[summary.id] = summary to MealieJson.encodeToString(RecipeSummaryDto.serializer(), summary)
                }
            }
            rows("SELECT json FROM legacy_recipe_summary").forEach { row -> decode(row[0], RecipeSummaryDto.serializer())?.let(::offer) }
            cache.keys.filter { it.startsWith("home:") }.forEach { key -> cached(key, SummariesSerializer)?.forEach(::offer) }
            cached(COVERS, ListSerializer(CookbookCoverCopy.serializer()))?.forEach { cover -> cover.cover?.let(::offer) }
            plans().forEach { entry -> entry.recipe?.let(::offer) }
            val pantry = cached(PANTRY, PantryCopy.serializer())
            pantry?.recipes?.forEach { offer(it.summary) }
            val ratings = cached(RATINGS, ListSerializer(RatingDto.serializer())).orEmpty().associateBy { it.recipeId }
            val needs =
                pantry
                    ?.takeIf { it.format == PantryRepository.FORMAT }
                    ?.recipes
                    ?.associate { it.summary.id to it.needs }
                    .orEmpty()

            val ids = details.keys + summaries.keys
            for (mealieId in ids) {
                val detail = details[mealieId]
                val summary = summaries[mealieId]
                val dto = detail?.first ?: decode(summary?.second, RecipeDto.serializer()) ?: continue
                val listed = summary?.first
                val id = UUID.randomUUID().toString()
                recipeIds[mealieId] = id
                val photoVersion = imageKey(dto.image)
                val photo = photoVersion?.let { Photo(UUID.randomUUID().toString()) }
                val created = instantOf(dto.createdAt ?: dto.dateAdded ?: listed?.createdAt ?: listed?.dateAdded) ?: now
                val content = dto.toFiledRecipe(id, photo, created)
                val rating = ratings[mealieId]
                val recipe =
                    content.copy(
                        rating = rating?.rating?.takeIf { it > 0 },
                        isFavorite = rating?.isFavorite == true,
                        lastCooked = instantOf(dto.lastMade ?: listed?.lastMade)?.takeIf { it.isAfter(EarliestMade) },
                    )
                write(recipe)
                database.mealie().upsertRecipeLinks(
                    listOf(
                        MealieRecipeLink(
                            localId = id,
                            mealieId = mealieId,
                            slug = dto.slug,
                            serverVersion = dto.updatedAt ?: listed?.updatedAt,
                            localVersion = millis,
                            base = detail?.second ?: summary?.second.orEmpty(),
                            complete = detail != null,
                            photoVersion = photoVersion,
                            photoId = photo?.id,
                            rating = recipe.rating,
                            favorite = recipe.isFavorite,
                        ),
                    ),
                )
                // Keep 1.1's pantry data for summary-only recipes until a sync loads them in full.
                if (detail == null) {
                    needs[mealieId]?.let { kept ->
                        val read = PantryRepository.write(kept.map { it.toNeed() })
                        database.recipes().upsertPantryNeeds(listOf(PantryNeedsEntity(id, PantryRepository.FORMAT, millis, read)))
                    }
                }
            }
        }

        /** Creates missing organizers first, since the recipe references them. */
        private suspend fun RecipeDto.toFiledRecipe(id: String, photo: Photo?, created: Instant): Recipe {
            (recipeCategory.map { MealieKind.Category to it } + tags.map { MealieKind.Tag to it } + tools.map { MealieKind.Tool to it })
                .forEach { (kind, dto) -> organizer(kind, dto) }
            val map = OrganizerMap { kind, organizer -> organizers[kind to organizer.id]?.let { Organizer(it.id, it.name) } }
            return toRecipe(id, map, photo, created, now)
        }

        private suspend fun write(recipe: Recipe) {
            val filed =
                (recipe.categories + recipe.tags + recipe.tools)
                    .mapNotNull { organizer -> database.organizers().get(organizer.id) }
                    .distinctBy { it.id }
            database.recipes().write(rowsOf(recipe, filed, millis), searchRow(recipe))
        }

        private suspend fun importCookbooks() {
            val covers = cached(COVERS, ListSerializer(CookbookCoverCopy.serializer())) ?: return
            val dao = database.cookbooks()
            val find =
                RuleOrganizers { kind, key, value ->
                    val mealieKind = if (kind == OrganizerKind.Category) MealieKind.Category else MealieKind.Tag
                    when (key) {
                        "id" -> {
                            organizers[mealieKind to value]?.id
                        }

                        "slug" -> {
                            organizerSlugs[mealieKind to value]?.id
                        }

                        else -> {
                            organizers.entries
                                .firstOrNull { (k, entity) -> k.first == mealieKind && entity.key == nameKey(value) }
                                ?.value
                                ?.id
                        }
                    }
                }
            covers.sortedBy { it.cookbook.position }.forEachIndexed { index, cover ->
                val book = cover.cookbook
                val id = UUID.randomUUID().toString()
                // Cached before 1.1 parsed filters: fall back to Mealie's member list.
                val rule =
                    book.queryFilter?.let { filter -> cookbookRule(filter.parts.map { it.toPart() }, book.queryFilterString, find) }
                        ?: CookbookRule.Own
                dao.upsert(CookbookEntity(id, book.name, book.description.orEmpty(), index, CookbookRules.write(rule), millis))
                val members =
                    cached("$COOKBOOK_RECIPES${book.id}", ListSerializer(String.serializer())).orEmpty().mapNotNull { recipeIds[it] }
                if (rule == CookbookRule.Own) dao.setMembers(id, members)
                val base = MealieJson.encodeToString(CookbookDto.serializer(), book)
                database.mealie().upsertLinks(listOf(MealieLink(MealieKind.Cookbook, id, book.id, millis, base)))
            }
        }

        /** Plan entries from all cached ranges, without duplicates. */
        private fun plans(): List<MealPlanEntryDto> {
            val entries = mutableListOf<MealPlanEntryDto>()
            cache.keys.filter { it.startsWith("mealplan:") }.forEach { key ->
                val list =
                    cached(key, PlanCopy.serializer())?.entries ?: cached(key, ListSerializer(MealPlanEntryDto.serializer())).orEmpty()
                entries += list
            }
            return entries.distinctBy { it.id }
        }

        private suspend fun importPlan() {
            val dao = database.mealPlan()
            for (entry in plans()) {
                val day = entry.date.take(DATE_LENGTH).takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: continue
                val recipe = entry.recipeId?.let { recipeIds[it] ?: continue }
                val id = UUID.randomUUID().toString()
                val type = mealTypeOf(entry.entryType).name
                dao.insert(MealPlanEntity(id, day, type, recipe, entry.title.orEmpty(), entry.text.orEmpty(), millis, millis))
                database.mealie().upsertLinks(listOf(MealieLink(MealieKind.Plan, id, entry.id.toString(), millis, null)))
            }
        }

        /** Imports lists, items, aisles, aisle memory and pending changes; returns local list ids by Mealie id. */
        private suspend fun importShopping(): Map<String, String> {
            val dao = database.shopping()
            val mealie = database.mealie()
            val summaries = cached(LISTS, ListSerializer(ShoppingListSummaryDto.serializer())).orEmpty()
            val raw =
                cache
                    .filterKeys { it.startsWith(LIST) }
                    .mapValues { (_, json) -> runCatching { MealieJson.parseToJsonElement(json).jsonObject }.getOrNull() }
            val kept =
                raw.values.filterNotNull().mapNotNull { json ->
                    runCatching { MealieJson.decodeFromJsonElement(ShoppingListDto.serializer(), json) to json }.getOrNull()
                }
            val names = summaries.associate { it.id to it.name.orEmpty() } + kept.associate { (list, _) -> list.id to list.name.orEmpty() }

            // One aisle per label across all lists, ordered as the first list has them.
            val aisles = mutableMapOf<String, AisleEntity>()

            fun aisle(label: LabelDto?): AisleEntity? {
                label ?: return null
                aisles[label.id]?.let { return it }
                val name = label.name.trim().takeIf { it.isNotEmpty() } ?: return null
                val existing = aisles.values.firstOrNull { it.key == nameKey(name) }
                val entity = existing ?: AisleEntity(UUID.randomUUID().toString(), name, nameKey(name), aisles.size, millis)
                aisles[label.id] = entity
                return entity
            }
            kept.forEach { (list, _) ->
                list.labelSettings
                    .sortedBy { it.position }
                    .forEach { setting -> aisle(setting.label ?: setting.labelId?.let { LabelDto(it) }) }
                list.listItems.forEach { aisle(it.label) }
            }
            val made = aisles.values.distinctBy { it.id }
            dao.insertAisles(made)
            val aisleLinks =
                aisles.entries.distinctBy { it.value.id }.map { (label, entity) ->
                    MealieLink(MealieKind.Aisle, entity.id, label, millis, null)
                }
            mealie.upsertLinks(aisleLinks)

            val listIds = mutableMapOf<String, String>()
            names.forEach { (mealieId, name) ->
                val id = UUID.randomUUID().toString()
                listIds[mealieId] = id
                dao.insertList(ShoppingListEntity(id, name, millis + listIds.size, millis))
            }
            for ((mealieId, id) in listIds) {
                val pair = kept.firstOrNull { it.first.id == mealieId }
                val list = pair?.first
                val order =
                    list
                        ?.labelSettings
                        ?.sortedBy { it.position }
                        ?.mapNotNull { setting -> aisles[setting.labelId ?: setting.label?.id]?.id }
                        .orEmpty()
                        .distinct()
                val rest = made.map { it.id }.filterNot { it in order }
                dao.insertListAisles((order + rest).mapIndexed { index, aisleId -> ListAisleEntity(id, aisleId, index) })
                val listBase = pair?.second?.let { JsonObject(it - "listItems").toString() }
                mealie.upsertLinks(listOf(MealieLink(MealieKind.List, id, mealieId, millis, listBase)))
                list ?: continue
                val recipeNames = list.recipeReferences.associate { it.recipeId to it.recipe?.name.orEmpty() }
                val rawItems =
                    pair.second["listItems"]
                        ?.jsonArray
                        ?.map { it.jsonObject }
                        .orEmpty()
                        .associateBy { it["id"]?.jsonPrimitive?.contentOrNull }
                for (item in list.listItems) {
                    val itemId = UUID.randomUUID().toString()
                    dao.insertItems(
                        listOf(
                            ShoppingItemEntity(
                                id = itemId,
                                listId = id,
                                position = item.position,
                                checked = item.checked,
                                quantity = item.quantity,
                                unit = item.unit?.toUnit().toColumns(),
                                food = item.food?.toFood().toColumns(),
                                note = item.note.orEmpty(),
                                aisleId = aisle(item.label)?.id,
                                createdAt = millis,
                                updatedAt = millis,
                            ),
                        ),
                    )
                    // A recipe known only by name gets a fresh id, so the item still shows it.
                    val forRecipes = item.recipeReferences.mapNotNull { it.recipeId }.distinct()
                    dao.insertItemRecipes(
                        forRecipes.map { recipe ->
                            val recipeId = recipeIds[recipe] ?: UUID.randomUUID().toString()
                            ItemRecipeEntity(itemId, recipeId, recipeNames[recipe].orEmpty())
                        },
                    )
                    val base = rawItems[item.id]?.toString() ?: "{}"
                    mealie.upsertItemLinks(listOf(MealieItemLink(itemId, id, item.id, millis, base)))
                }
            }

            cached(AISLES, MapSerializer(String.serializer(), String.serializer()))?.forEach { (key, label) ->
                aisles[label]?.let { dao.remember(AisleMemoryEntity(key, it.id)) }
            }
            val pending = rows("SELECT listId, itemId, kind, payload, createdAt FROM legacy_pending_change ORDER BY id")
            mealie.queue(
                pending.map { row ->
                    MealieQueuedChange(
                        listId = row[0].orEmpty(),
                        itemId = row[1].orEmpty(),
                        kind = row[2].orEmpty(),
                        payload = row[3].orEmpty(),
                        createdAt = row[4]?.toLongOrNull() ?: millis,
                    )
                },
            )
            return listIds
        }
    }

    /** 1.1's cached categories and tags. */
    @Serializable
    private data class OrganizersCopy(val categories: List<OrganizerDto> = emptyList(), val tags: List<OrganizerDto> = emptyList())

    /** 1.1's cached cookbook with its cover recipe. */
    @Serializable
    private data class CookbookCoverCopy(val cookbook: CookbookDto, val recipeCount: Int = 0, val cover: RecipeSummaryDto? = null)

    /** 1.1's cached plan from [start] to [end]. */
    @Serializable
    private data class PlanCopy(val start: String, val end: String, val entries: List<MealPlanEntryDto>)

    /** 1.1's pantry index. */
    @Serializable
    private data class PantryCopy(val format: Int, val recipes: List<PantryEntry>)

    @Serializable
    private data class PantryEntry(val summary: RecipeSummaryDto, val needs: List<NeedCopy>)

    @Serializable
    private data class NeedCopy(val label: String, val options: List<FoodCopy>, val optional: Boolean = false) {
        fun toNeed() = PantryNeed(label, options.map { it.toFood() }, optional)
    }

    @Serializable
    private data class FoodCopy(
        val label: String,
        val words: List<String>,
        val identity: List<String>,
        val staples: List<String> = emptyList(),
    ) {
        fun toFood() =
            PantryFood(
                label,
                words,
                identity,
                staples.mapNotNullTo(mutableSetOf()) { name -> Staple.entries.firstOrNull { it.name == name } },
            )
    }

    private companion object {
        val LEGACY_TABLES = listOf("legacy_recipe_summary", "legacy_recipe_detail", "legacy_cache", "legacy_pending_change")
        const val ORGANIZERS = "organizers"
        const val COVERS = "cookbook-covers"
        const val COOKBOOK_RECIPES = "cookbook-recipes:"
        const val RATINGS = "ratings"
        const val PANTRY = "pantry-index"
        const val LISTS = "shopping:lists"
        const val LIST = "shopping:list:"
        const val AISLES = "shopping:aisles"
        const val DATE_LENGTH = 10
        val SummariesSerializer = ListSerializer(RecipeSummaryDto.serializer())

        /** Mealie 3 dates never-made recipes before this. */
        val EarliestMade: Instant = Instant.parse("2000-01-01T00:00:00Z")

        /** Mealie renditions per local size, closest first. */
        val Renditions =
            mapOf(
                PhotoSize.Full to listOf("original.webp", "min-original.webp"),
                PhotoSize.Small to listOf("min-original.webp", "tiny-original.webp", "original.webp"),
            )
    }
}
