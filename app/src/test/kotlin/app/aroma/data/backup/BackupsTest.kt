package app.aroma.data.backup

import app.aroma.testing.until
import kotlinx.coroutines.async
import android.database.sqlite.SQLiteConstraintException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.withTransaction
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Meal
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Staple
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSetup
import app.aroma.data.local.CookbookEntity
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeLook
import app.aroma.data.settings.HomeOrder
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import app.aroma.data.settings.adding
import app.aroma.data.settings.addingList
import app.aroma.data.settings.changing
import app.aroma.data.ai.ServerReading
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.mealie.MealieQueuedChange
import app.aroma.data.sync.mealie.MealieRecipeLink
import app.aroma.data.sync.mealie.MealieSyncPass
import app.aroma.data.sync.mealie.SyncPhone
import app.aroma.data.sync.mealie.backupScope
import app.aroma.testing.FakeMealie
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Backups hold all data in an open format and restore it exactly, replacing or merging. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clock = SteppingClock()
    private val phone by lazy { Phone("phone") }
    private val other by lazy { Phone("other") }

    @After
    fun tearDown() {
        phone.close()
        other.close()
        scope.cancel()
    }

    /** A settings store whose writes can fail, as on a full disk. */
    private class Breakable(private val store: DataStore<Preferences>) : DataStore<Preferences> {
        @Volatile var full = false

        override val data: Flow<Preferences> = store.data

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (full) throw IOException("No room left")
            return store.updateData(transform)
        }
    }

    /** A simulated phone with its data, settings, AI, its log of backups and backups capped by [limits]. */
    private inner class Phone(
        name: String,
        limits: BackupLimits = BackupLimits(),
        afterReplacement: () -> Unit = {},
    ) : Closeable {
        val data = LocalData(clock)
        val store = Breakable(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "$name.preferences_pb") })
        val settings = SettingsRepository(store)
        val ai =
            AiSettings(
                PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "$name-ai.preferences_pb") },
                PlainCipher,
                flowOf(ServerReading()),
            )
        val log = BackupLog(store)
        val backups =
            Backups(
                data.database,
                data.recipes,
                data.photos,
                settings,
                ai,
                log,
                "1.2.0",
                clock,
                limits = limits,
                withReplacement = { onCommitted, replace ->
                    data.database.withTransaction { replace() }
                    onCommitted()
                    afterReplacement()
                },
            )

        fun export(): ByteArray = ByteArrayOutputStream().also { runBlocking { backups.export(it) } }.toByteArray()

        fun restore(backup: ByteArray, mode: RestoreMode) = runBlocking { backups.restoreBytes(backup, mode) }

        /** All content tables, with each recipe photo reduced to whether it exists. */
        fun tables(): List<Any> =
            runBlocking {
                val dao = data.database.backup()
                listOf(
                    data.database.recipes().recipes(dao.recipes().map { it.id }).map { it.copy(photoId = it.photoId?.let { "photo" }) },
                    dao.recipes().map { recipe -> data.recipes.get(recipe.id)!!.copy(photo = null) },
                    data.database.recipes().allCooked().sortedBy { it.id },
                    dao.organizers().sortedBy { it.id },
                    data.database.cookbooks().all(),
                    data.database.cookbooks().members().sortedBy { it.recipeId },
                    dao.mealPlan(),
                    data.database.shopping().lists(),
                    data.database.shopping().aisles(),
                    data.database.shopping().allListAisleRows(),
                    dao.shoppingItems(),
                    dao.itemRecipes().sortedBy { it.itemId },
                    dao.aisleMemory().sortedBy { it.key },
                )
            }

        override fun close() = data.close()
    }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap
            .createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888)
            .apply {
                eraseColor(PHOTO_COLOR)
            }.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    /** Fills in every kind of data a backup holds, down to the AI key; returns the soup's id. */
    private fun Phone.fill(): String =
        runBlocking {
            val photo = data.photos.save(jpeg())
            val flour =
                Ingredient(
                    "flour",
                    section = "Teig",
                    quantity = 250.0,
                    unit = IngredientUnit("g", abbreviation = "g"),
                    food = IngredientFood("Mehl"),
                )
            val stock =
                Ingredient(
                    "stock",
                    quantity = 1.0,
                    unit = IngredientUnit("Liter", pluralName = "Liter"),
                    food = IngredientFood("Brühe"),
                    note = "heiß",
                )
            val soupId =
                data.recipes.add(
                    Recipe(
                        id = "",
                        name = "Kartoffelsuppe",
                        description = "Wie bei Oma.\n\nMit Liebe.",
                        photo = photo,
                        prepTime = RecipeTime(minutes = 15),
                        cookTime = RecipeTime(text = "gut eine halbe Stunde"),
                        totalTime = RecipeTime(minutes = 50),
                        servings = 4.0,
                        yieldText = "1 Topf",
                        categories = listOf(Organizer.new("Suppe")),
                        tags = listOf(Organizer.new("Winter"), Organizer.new("vegetarisch")),
                        tools = listOf(Organizer.new("Topf")),
                        sourceUrl = "https://example.com/suppe",
                        ingredients = listOf(flour, stock, Ingredient("bread", note = "Brot dazu", linkedRecipe = "Brot")),
                        steps =
                            listOf(
                                Step(
                                    "s1",
                                    title = "Vorbereiten",
                                    text = "Mehl anschwitzen.",
                                    ingredientIds = listOf("flour"),
                                    durationSeconds = 120,
                                ),
                                Step("s2", text = "Mit Brühe ablöschen.", ingredientIds = listOf("stock")),
                            ),
                        notes = listOf(RecipeNote("Tipp", "Mit Speck.")),
                        nutrition = listOf(NutritionValue(NutritionKind.Calories, "320 kcal")),
                    ),
                )
            data.recipes.rate(soupId, 4)
            data.recipes.setFavorite(soupId, true)
            data.recipes.cooked(soupId)
            val breadId = data.recipes.add(Recipe(id = "", name = "Brot", ingredients = IngredientLines.read(listOf("500 g Mehl"))))
            val known = data.organizers.organizers().first()
            val soups = data.cookbooks.create("Suppen", "Warm", FilingChoice(categoryIds = listOf(known.categories.single().id)))
            data.cookbooks.create("Für später", "", FilingChoice())
            val cookbooks = data.database.cookbooks()
            cookbooks.upsert(CookbookEntity("all", "Alles", "", 10, CookbookRule.Everything, clock.millis()))
            cookbooks.upsert(CookbookEntity("mealie", "Von Mealie", "", 11, CookbookRule.Own, clock.millis()))
            cookbooks.setMembers("mealie", listOf(breadId))
            data.mealPlans.add(LocalDate.of(2026, 11, 24), Meal.Dinner, soupId)
            data.mealPlans.add(LocalDate.of(2026, 11, 25), Meal.Lunch, null, title = "Reste", note = "vom Vortag")
            val list = data.shopping.createList("Wocheneinkauf")
            data.shopping.add(list, listOf("2 kg Kartoffeln"))
            data.shopping.addRecipe(list, data.recipes.get(breadId)!!, 1.0)
            val items =
                data.shopping
                    .list(list)
                    .first()!!
                    .items
            val aisle = data.shopping.createAisle("Bäckerei")
            data.shopping.editItem(list, items.first().id, null, aisle)
            data.shopping.setChecked(list, listOf(items.last().id), checked = true)
            settings.change { it.copy(name = "Mara") }
            settings.change { it.copy(themeMode = ThemeMode.Dark) }
            settings.change { it.copy(measureSystem = MeasureSystem.Metric) }
            settings.changeHome { home ->
                home
                    .adding(HomeKind.Shopping, list)
                    .adding(HomeKind.Cookbook, soups)
                    .let { it.takeLast(1) + it.dropLast(1) }
                    .changing(home.single { it.kind == HomeKind.Quick }.id) { it.copy(title = "Schnell", look = HomeLook.Grid) }
                    .let { moved ->
                        moved.changing(moved.first().id) { it.copy(order = HomeOrder.Daily, arranged = listOf(breadId, soupId)) }
                    }
            }
            settings.change { it.copy(staples = setOf(Staple.Salt, Staple.Water)) }
            ai.save(AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama3.2"), key = SECRET)
            soupId
        }

    @Test
    fun `a backup brings everything back as it was, on another phone`() {
        val soupId = phone.fill()

        val backup = phone.export()
        other.restore(backup, RestoreMode.Replace)

        assertEquals(phone.tables(), other.tables())
        val photo =
            runBlocking {
                other.data.recipes
                    .get(soupId)!!
                    .photo!!
            }
        assertNotNull(
            BitmapFactory.decodeFile(
                other.data.photos
                    .file(photo, PhotoSize.Full)
                    .path,
            ),
        )
        assertTrue(other.data.photos.has(photo, PhotoSize.Small))
        runBlocking {
            val settings = other.settings.settings.first()
            assertEquals("Mara", settings.name)
            assertEquals(ThemeMode.Dark, settings.themeMode)
            assertEquals(MeasureSystem.Metric, settings.measureSystem)
            assertEquals(
                phone.settings.settings
                    .first()
                    .home,
                settings.home,
            )
            assertEquals(HomeKind.Cookbook, settings.home.first().kind)
            assertEquals(setOf(Staple.Salt, Staple.Water), settings.staples)
            val ai = other.ai.state.first()
            assertEquals(AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama3.2"), ai.setup)
            assertFalse("a key never goes into a backup", ai.hasKey)
        }
        assertFalse(backup.decodeToString().contains(SECRET))
        assertFalse(entries(backup).values.any { it.decodeToString().contains(SECRET) })
    }

    private fun Backups.restoreBytes(bytes: ByteArray, mode: RestoreMode) {
        val restoring = scope.async { restore({ ByteArrayInputStream(bytes) }, mode) }
        until { restoring.isCompleted }
        runBlocking { restoring.await() }
    }

    private fun SyncPhone.backups() = Backups(
        data.database, data.recipes, data.photos, phone.settings, phone.ai, phone.log, "1.2.0", clock,
        withReplacement = sync::withReplacement,
        mealieScope = { connection.session.value?.backupScope },
    )

    @Test
    fun `recipe payloads can exceed the metadata budget and a changed archive rolls back`() = runBlocking {
        val description = "Large recipe ".repeat(1000)
        repeat(12) { phone.data.recipes.add(Recipe(id = "", name = "Soup $it", description = description)) }
        val archive = phone.export()
        Phone("limited", BackupLimits(json = 64 * 1024L)).use { limited ->
            val preview = limited.backups.preview { ByteArrayInputStream(archive) }
            assertEquals(12, preview.recipes)
            limited.restore(archive, RestoreMode.Replace)
            assertEquals(12, limited.data.database.recipes().count())
        }

        other.data.recipes.add(Recipe(id = "", name = "Keep"))
        val before = other.tables()
        val changed = zip(*(entries(archive).toList() + ("extra" to byteArrayOf(1))).toTypedArray())
        var first = true
        assertThrows(AromaError.BackupUnreadable::class.java) {
            runBlocking {
                other.backups.restore({
                    ByteArrayInputStream(if (first) archive else changed).also { first = false }
                }, RestoreMode.Replace)
            }
        }
        assertEquals(before, other.tables())
    }

    @Test
    fun `a restored mismatch stays local and a shared page never overrides the recipe name`() = runBlocking {
        FakeMealie().use { mealie ->
            val url = "https://example.org/book"
            val soup = mealie.addRecipe("Soup", "orgURL" to url, "description" to "Mealie")
            mealie.addRecipe("Toast", "orgURL" to url)
            val id = phone.data.recipes.add(Recipe(id = "", name = "Soup", sourceUrl = url, description = "Local"))
            phone.data.recipes.add(Recipe(id = "", name = "Other", sourceUrl = url))
            val archive = phone.export()
            SyncPhone("restored", folder.root, scope, clock).use { target ->
                target.backups().restoreBytes(archive, RestoreMode.Replace)
                target.signIn(mealie.url, mealie.email, mealie.password)
                target.run()
                val links = target.data.database.mealie()
                assertNotNull(links.syncPass()!!.completedAt)
                assertEquals(id, links.recipeLinkOf(soup)!!.localId)
                assertEquals(3, target.data.database.recipes().count())
                assertEquals(1, links.unlinkedRecipes().size)
                assertFalse(mealie.requests.any { it.method != "GET" && it.path.startsWith("/api/recipes") })
            }
        }
    }

    @Test
    fun `a restored local recipe stays local until edited`() = runBlocking {
        phone.data.recipes.add(Recipe(id = "", name = "Local copy"))
        val archive = phone.export()
        other.backups.restoreBytes(archive, RestoreMode.Replace)
        val links = other.data.database.mealie()
        assertTrue(links.outgoingRecipesAfter(null, 1).isEmpty())
        val recipe = other.data.recipes.get(other.data.database.recipes().ids().single())!!
        other.data.recipes.update(recipe.copy(description = "edited"))
        assertEquals(listOf(recipe.id), links.outgoingRecipesAfter(null, 1))
    }

    @Test
    fun `restoring before sign in skips unchanged cards only on the original server`() = runBlocking {
        FakeMealie().use { mealie ->
            val soup = mealie.addRecipe("Soup")
            val toast = mealie.addRecipe("Toast")
            val out = ByteArrayOutputStream()
            SyncPhone("source", folder.root, scope, clock).use { source ->
                source.signIn(mealie.url, mealie.email, mealie.password)
                source.run()
                assertEquals(2, source.backups().export(out))
                val token = source.connection.session.value!!.token
                val exported = entries(out.toByteArray()).filterKeys { it.endsWith(BackupFiles.MEALIE) }
                assertEquals(2, exported.size)
                for (bytes in exported.values) {
                    val link = Json.parseToJsonElement(bytes.decodeToString()).jsonObject.getValue("link").jsonObject
                    assertFalse("base" in link)
                }
                assertFalse(entries(out.toByteArray()).values.any { it.decodeToString().contains(token) })
            }
            mealie.change(toast, "description" to "New description")
            val before = mealie.requests("GET", "/api/recipes/$soup").size
            SyncPhone("target", folder.root, scope, clock).use { target ->
                target.backups().restoreBytes(out.toByteArray(), RestoreMode.Replace)
                val links = target.data.database.mealie()
                assertTrue(links.recipeLinks().isEmpty())
                target.signIn(mealie.url, mealie.email, mealie.password)
                target.run()
                assertEquals(2, links.recipeLinks().size)
                assertEquals("New description", target.data.recipes.get(links.recipeLinkOf(toast)!!.localId)!!.description)
                assertEquals(before, mealie.requests("GET", "/api/recipes/$soup").size)
                val recipe = target.data.recipes.get(links.recipeLinkOf(soup)!!.localId)!!
                target.data.recipes.update(recipe.copy(description = "From phone"))
                target.run()
                assertEquals("From phone", mealie.recipe(soup)!!["description"]!!.jsonPrimitive.content)
            }
            FakeMealie().use { another ->
                another.addRecipe("Soup", id = soup)
                another.addRecipe("Toast", id = toast)
                SyncPhone("different", folder.root, scope, clock).use { target ->
                    target.backups().restoreBytes(out.toByteArray(), RestoreMode.Replace)
                    target.signIn(another.url, another.email, another.password)
                    target.run()
                    assertEquals(1, another.requests("GET", "/api/recipes/$soup").size)
                    assertEquals(2, target.data.database.mealie().recipeLinks().size)
                }
            }
        }
    }

    @Test
    fun `a scheduling failure after replacement keeps the restored data and settings`() {
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Suppe", photo = phone.data.photos.save(jpeg()))) }
        val expectedHome =
            runBlocking {
                phone.settings.change { it.copy(name = "Mara") }
                phone.settings.changeHome { it.addingList("Suppen", listOf(id)) }
                phone.settings.settings.first().home
            }
        val backup = phone.export()
        val message = "Could not schedule Mealie sync"

        Phone("replacement") {
            throw IOException(message)
        }.use { restored ->
            val error = assertThrows(IOException::class.java) { restored.restore(backup, RestoreMode.Replace) }
            assertEquals(message, error.message)
            val recipe = requireNotNull(runBlocking { restored.data.recipes.get(id) })
            assertEquals("Suppe", recipe.name)
            val photo = requireNotNull(recipe.photo)
            assertEquals(PhotoSize.entries.toList(), PhotoSize.entries.filter { restored.data.photos.has(photo, it) })
            val settings = runBlocking { restored.settings.settings.first() }
            assertEquals("Mara", settings.name)
            assertEquals(expectedHome, settings.home)
        }
    }

    @Test
    fun `a failed replacement commit keeps the old settings and photos`() {
        runBlocking {
            phone.settings.change { it.copy(name = "Mara") }
            phone.data.recipes.add(Recipe(id = "", name = "Suppe", photo = phone.data.photos.save(jpeg())))
        }
        val backup = phone.export()
        FakeMealie().use { mealie ->
            SyncPhone("failed-commit", folder.root, scope, clock).use { target ->
                target.signIn(mealie.url, mealie.email, mealie.password)
                val data = target.data
                val links = data.database.mealie()
                val session = checkNotNull(target.connection.session.value)
                val pass = MealieSyncPass(
                    id = "old-pass",
                    connectionId = checkNotNull(session.connectionId),
                    full = true,
                    phase = SyncPhase.Catalog.name,
                )
                val sql = data.database.openHelper.writableDatabase
                sql.execSQL("CREATE TABLE restore_guard (recipeId TEXT REFERENCES recipe(id) DEFERRABLE INITIALLY DEFERRED)")
                val oldPhoto = requireNotNull(runBlocking { data.photos.save(jpeg()) })
                runBlocking {
                    other.settings.change { it.copy(name = "Ada") }
                    links.saveSyncPass(pass)
                    data.recipes.add(Recipe(id = "", name = "Brot", photo = oldPhoto))
                }
                val backups = Backups(
                    data.database, data.recipes, data.photos, other.settings, other.ai, other.log, "1.2.0", clock,
                    withReplacement = { committed, replace ->
                        target.sync.withReplacement(committed) {
                            replace()
                            sql.execSQL("INSERT INTO restore_guard VALUES ('missing-recipe')")
                        }
                    },
                )

                assertThrows(SQLiteConstraintException::class.java) {
                    runBlocking { backups.restoreBytes(backup, RestoreMode.Replace) }
                }

                runBlocking {
                    assertEquals("Ada", other.settings.settings.first().name)
                    assertEquals(setOf(oldPhoto.id), data.photos.ids())
                    assertTrue(PhotoSize.entries.all { data.photos.has(oldPhoto, it) })
                }
            }
        }
    }

    @Test
    fun `a backup replaces all there was, and the photos nothing shows any more go`() {
        phone.fill()
        val old = runBlocking { other.data.recipes.add(Recipe(id = "", name = "Alt", photo = other.data.photos.save(jpeg()))) }
        val oldPhoto =
            runBlocking {
                other.data.recipes
                    .get(old)!!
                    .photo!!
            }
        File(other.data.photoFolder, oldPhoto.id).setLastModified(0)

        other.restore(phone.export(), RestoreMode.Replace)

        assertNull(runBlocking { other.data.recipes.get(old) })
        assertFalse(other.data.photos.has(oldPhoto, PhotoSize.Full))
        assertEquals(phone.tables(), other.tables())
    }

    @Test
    fun `merged, the links to Mealie stay, and replaced, they are forgotten, so nothing that went counts as removed`() {
        phone.fill()
        val backup = phone.export()
        val soupId = other.fill()
        val mealie = other.data.database.mealie()
        runBlocking {
            mealie.upsertRecipeLinks(listOf(MealieRecipeLink(soupId, "m1", "kartoffelsuppe", "1", 0, "{}", true, null, null, null, false)))
            mealie.queue(listOf(MealieQueuedChange(listId = "l1", itemId = "i1", kind = "create", payload = "{}", createdAt = 0)))
        }

        other.restore(backup, RestoreMode.Merge)
        assertEquals(listOf(soupId), runBlocking { mealie.recipeLinks().map { it.localId } })

        other.restore(backup, RestoreMode.Replace)
        assertEquals(emptyList<MealieRecipeLink>(), runBlocking { mealie.recipeLinks() })
        assertEquals(emptyList<MealieQueuedChange>(), runBlocking { mealie.queued() })
    }

    @Test
    fun `a backup cut short, or one whose index names a recipe it has not, is damaged and changes nothing`() {
        phone.fill()
        val entries = entries(phone.export())
        other.fill()
        val before = other.tables()

        val withoutIndex = entries.filterKeys { it != BackupFiles.INDEX }
        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, zip(*withoutIndex.toList().toTypedArray())))
        val oneMissing = entries.filterKeys { it != entries.keys.first { name -> name.endsWith("/recipe.json") } }
        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, zip(*oneMissing.toList().toTypedArray())))
        val cutShort = phone.export().let { it.copyOf(it.size / 2) }
        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, cutShort))

        assertEquals(before, other.tables())
    }

    @Test
    fun `what unpacks to more than a backup holds stops it, also what is passed over, and so does too much to keep`() {
        val small = Phone("small", BackupLimits(total = 512 * 1024L, json = 64 * 1024L))
        try {
            phone.fill()
            val entries = entries(phone.export())
            val padding = "notes/readme.txt" to ByteArray(1024 * 1024)
            val bomb = zip(*(entries + padding).toList().toTypedArray())
            assertTrue("a megabyte of nothing packs small", bomb.size < 256 * 1024)
            assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(small, bomb))

            val recipe = entries.entries.first { it.key.endsWith("/recipe.json") }
            val many = (1..40).map { "copy$it/recipe.json" to recipe.value }
            assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(small, zip(*(entries.toList() + many).toTypedArray())))
            assertTrue(small.tables().all { (it as List<*>).isEmpty() })
        } finally {
            small.close()
        }
    }

    @Test
    fun `merged, each thing comes in the version changed last, and nothing comes twice`() {
        val soupId = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        runBlocking {
            val bread =
                phone.data.recipes
                    .read(RecipeQuery())
                    .first { it.name == "Brot" }
                    .id
            // Both phones diverge: the other renames the soup, then this one rates it and renames the bread.
            other.data.recipes.update(
                other.data.recipes
                    .get(soupId)!!
                    .copy(name = "Kartoffelsuppe mit Speck"),
            )
            other.data.recipes.add(Recipe(id = "", name = "Salat"))
            phone.data.recipes.rate(soupId, 5)
            phone.data.recipes.update(
                phone.data.recipes
                    .get(bread)!!
                    .copy(name = "Brot vom Bäcker"),
            )
            phone.data.mealPlans.add(LocalDate.of(2026, 11, 26), Meal.Dinner, bread)
        }

        other.restore(phone.export(), RestoreMode.Merge)

        runBlocking {
            val names =
                other.data.database
                    .backup()
                    .recipes()
                    .map { it.name }
                    .sorted()
            assertEquals(listOf("Brot vom Bäcker", "Kartoffelsuppe mit Speck", "Salat"), names)
            assertEquals(
                "the rating given last",
                5.0,
                other.data.recipes
                    .get(soupId)!!
                    .rating,
            )
            val dao = other.data.database.backup()
            assertEquals(3, dao.mealPlan().size)
            assertEquals(
                phone.data.database
                    .cookbooks()
                    .all()
                    .map { it.name }
                    .sorted(),
                other.data.database.cookbooks().all().map { it.name }.sorted(),
            )
            assertEquals(1, other.data.database.shopping().lists().size)
            assertEquals(
                phone.data.database
                    .backup()
                    .shoppingItems()
                    .size,
                dao.shoppingItems().size,
            )
            assertEquals(
                dao.organizers().size,
                dao
                    .organizers()
                    .map { it.type to it.key }
                    .toSet()
                    .size,
            )
            assertEquals(1, other.data.database.recipes().allCooked().size)
        }
    }

    @Test
    fun `a backup made by hand is the last backup, with the time it holds, and a restore is none`() {
        phone.fill()
        assertEquals(BackupStatus(), runBlocking { phone.log.status.first() })

        val backup = phone.export()
        other.restore(backup, RestoreMode.Replace)

        val made = runBlocking { other.backups.preview { ByteArrayInputStream(backup) } }.createdAt
        assertEquals(BackupStatus(last = made), runBlocking { phone.log.status.first() })
        assertEquals(BackupStatus(), runBlocking { other.log.status.first() })
    }

    @Test
    fun `the recipes are folders other apps read, recipe json as schema org has it, and the photo as full jpg`() {
        val soupId = phone.fill()

        val entries = entries(phone.export())

        assertEquals(BackupFiles.INDEX, entries.keys.last())
        val outside = entries.keys.filter { it.endsWith(".json") && !it.startsWith(".") && !it.endsWith("/recipe.json") }
        assertTrue("no other JSON for an import to take for a recipe: $outside", outside.isEmpty())
        val soupFolder = entries.keys.single { it.endsWith("/recipe.json") && soupId.take(8) in it }.substringBefore('/')
        assertTrue(soupFolder.startsWith("kartoffelsuppe-"))
        assertNotNull(
            BitmapFactory.decodeByteArray(entries.getValue("$soupFolder/full.jpg"), 0, entries.getValue("$soupFolder/full.jpg").size),
        )
        val recipe = Json.parseToJsonElement(entries.getValue("$soupFolder/recipe.json").decodeToString()).jsonObject
        assertEquals("Recipe", recipe["@type"]!!.jsonPrimitive.content)
        assertEquals("Kartoffelsuppe", recipe["name"]!!.jsonPrimitive.content)
        assertEquals("full.jpg", recipe["image"]!!.jsonPrimitive.content)
        assertEquals("4", recipe["recipeYield"]!!.jsonPrimitive.content)
        assertEquals("PT15M", recipe["prepTime"]!!.jsonPrimitive.content)
        assertEquals("PT50M", recipe["totalTime"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("250 g Mehl", "1 Liter Brühe heiß", "Brot dazu"),
            recipe["recipeIngredient"]!!.jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        assertEquals(
            "Mit Brühe ablöschen.",
            recipe["recipeInstructions"]!!
                .jsonArray[1]
                .jsonObject["text"]!!
                .jsonPrimitive.content,
        )
        assertEquals("Winter, vegetarisch", recipe["keywords"]!!.jsonPrimitive.content)
        assertEquals("https://example.com/suppe", recipe["url"]!!.jsonPrimitive.content)
        assertTrue(recipe["aroma"] is JsonObject)
    }

    @Test
    fun `a file that is no backup, or one of a newer Aroma, says so and changes nothing`() {
        other.fill()
        val before = other.tables()

        assertEquals(AromaError.BackupUnreadable.Reason.NotABackup, failure(other, "kein ZIP".toByteArray()))
        assertEquals(AromaError.BackupUnreadable.Reason.NotABackup, failure(other, zip("rezept/recipe.json" to "{}".toByteArray())))
        assertEquals(
            AromaError.BackupUnreadable.Reason.NotABackup,
            failure(
                other,
                zip(BackupFiles.INDEX to """{"format":"other"}""".toByteArray()),
            ),
        )
        val newer = """{"format":"aroma-backup","version":${BackupFiles.VERSION + 1},"app":"9.0","createdAt":"2030-01-01T00:00:00Z"}"""
        assertEquals(AromaError.BackupUnreadable.Reason.Newer, failure(other, zip(BackupFiles.INDEX to newer.toByteArray())))
        assertEquals(before, other.tables())
    }

    @Test
    fun `names in a backup are no paths, and what is larger than a backup holds stops it`() {
        val entries =
            entries(
                phone.run {
                    fill()
                    export()
                },
            ).toMutableMap()
        val recipe = entries.entries.first { it.key.endsWith("/recipe.json") }
        val name = recipe.key.substringBefore('/')
        entries["../../../$name/recipe.json"] = recipe.value
        entries.remove(recipe.key)
        other.restore(zip(*entries.toList().toTypedArray()), RestoreMode.Replace)
        assertEquals(phone.tables(), other.tables())
        val root = folder.root.parentFile!!
        assertFalse(File(root, name).exists())
        assertFalse(File(other.data.photoFolder.parentFile, name).exists())

        val huge = ByteArray(5 * 1024 * 1024) { ' '.code.toByte() }
        assertEquals(
            AromaError.BackupUnreadable.Reason.Damaged,
            failure(other, zip(BackupFiles.INDEX to entries.getValue(BackupFiles.INDEX), "big/recipe.json" to huge)),
        )
    }

    @Test
    fun `a backup of an Aroma that could only hide Home's sections brings back those it showed`() {
        val entries = entries(phone.export()).toMutableMap()
        val index = Json.parseToJsonElement(entries.getValue(BackupFiles.INDEX).decodeToString()).jsonObject
        val settings = Json.parseToJsonElement("""{"hiddenHomeSections": ["Week", "Quick"]}""")
        entries[BackupFiles.INDEX] = JsonObject(index + ("settings" to settings)).toString().toByteArray()

        other.restore(zip(*entries.toList().toTypedArray()), RestoreMode.Replace)

        val home =
            runBlocking {
                other.settings.settings
                    .first()
                    .home
            }
        assertEquals(HomeLayout.legacy(hidden = setOf("Week", "Quick"), shown = null), home)
    }

    private fun failure(phone: Phone, backup: ByteArray, mode: RestoreMode = RestoreMode.Merge): AromaError.BackupUnreadable.Reason =
        assertThrows(AromaError.BackupUnreadable::class.java) { phone.restore(backup, mode) }.reason

    /** Zip entries of [backup] by name, in archive order. */
    private fun entries(backup: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(backup)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private companion object {
        const val SECRET = "sk-secret-123"
        const val PHOTO_WIDTH = 64
        const val PHOTO_HEIGHT = 48
        const val PHOTO_COLOR = 0xFFC8A165.toInt()
    }
}
