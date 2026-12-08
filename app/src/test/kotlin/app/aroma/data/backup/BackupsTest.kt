package app.aroma.data.backup

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.LinkedRecipe
import app.aroma.core.model.MealType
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
import app.aroma.data.local.CookbookRules
import app.aroma.data.settings.HomeSection
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.mealie.MealieQueuedChange
import app.aroma.data.sync.mealie.MealieRecipeLink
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
import java.io.InputStream
import java.time.Instant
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
    private inner class Phone(name: String, limits: BackupLimits = BackupLimits()) : Closeable {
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
            Backups(data.database, data.recipes, data.photos, settings, ai, log, "1.2.0", clock, data.database.mealie()::forgetAll, limits)

        fun export(): ByteArray = ByteArrayOutputStream().also { runBlocking { backups.export(it) } }.toByteArray()

        fun restore(backup: ByteArray, mode: RestoreMode) = runBlocking { backups.restore({ ByteArrayInputStream(backup) }, mode) }

        /** All content tables, with each recipe photo reduced to whether it exists. */
        fun tables(): List<Any> =
            runBlocking {
                val dao = data.database.backup()
                listOf(
                    dao.recipes().map { it.copy(photoId = it.photoId?.let { "photo" }) },
                    dao.recipes().map { recipe -> data.recipes.get(recipe.id)!!.copy(photo = null) },
                    dao.cooked().sortedBy { it.id },
                    dao.organizers().sortedBy { it.id },
                    dao.cookbooks(),
                    dao.cookbookRecipes().sortedBy { it.recipeId },
                    dao.mealPlan(),
                    dao.shoppingLists(),
                    dao.aisles(),
                    dao.listAisles(),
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
                        ingredients = listOf(flour, stock, Ingredient("bread", note = "Brot dazu", linkedRecipe = LinkedRecipe("Brot"))),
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
            data.cookbooks.create("Suppen", "Warm", FilingChoice(categoryIds = listOf(known.categories.single().id)))
            data.cookbooks.create("Für später", "", FilingChoice())
            val cookbooks = data.database.cookbooks()
            cookbooks.upsert(CookbookEntity("all", "Alles", "", 10, CookbookRules.write(CookbookRule.Everything), clock.millis()))
            cookbooks.upsert(CookbookEntity("mealie", "Von Mealie", "", 11, CookbookRules.write(CookbookRule.Own), clock.millis()))
            cookbooks.setMembers("mealie", listOf(breadId))
            data.mealPlans.add(LocalDate.of(2026, 11, 24), MealType.Dinner, soupId)
            data.mealPlans.add(LocalDate.of(2026, 11, 25), MealType.Lunch, null, title = "Reste", note = "vom Vortag")
            val list = data.shopping.createList("Wocheneinkauf")
            data.shopping.add(list, "2 kg Kartoffeln")
            data.shopping.addRecipe(list, data.recipes.get(breadId)!!, 1.0)
            val items =
                data.shopping
                    .list(list)
                    .first()!!
                    .items
            val aisle = data.shopping.createAisle("Bäckerei")
            data.shopping.editItem(list, items.first().id, null, aisle)
            data.shopping.setChecked(list, listOf(items.last().id), checked = true)
            settings.setName("Mara")
            settings.setThemeMode(ThemeMode.Dark)
            settings.setMeasureSystem(MeasureSystem.Metric)
            settings.setHomeSection(HomeSection.Shopping, shown = true)
            settings.setStaples(setOf(Staple.Salt, Staple.Water))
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
            assertTrue(HomeSection.Shopping in settings.homeSections)
            assertEquals(setOf(Staple.Salt, Staple.Water), settings.staples)
            val ai = other.ai.state.first()
            assertEquals(AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama3.2"), ai.setup)
            assertFalse("a key never goes into a backup", ai.hasKey)
        }
        assertFalse(backup.decodeToString().contains(SECRET))
        assertFalse(entries(backup).values.any { it.decodeToString().contains(SECRET) })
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
    fun `a restore that cannot keep the settings once the data is in keeps every photo the data shows`() {
        val soupId = phone.fill()
        val backup = phone.export()
        other.store.full = true

        assertThrows(IOException::class.java) { other.restore(backup, RestoreMode.Replace) }

        val photo =
            runBlocking {
                other.data.recipes
                    .get(soupId)!!
                    .photo!!
            }
        assertTrue(other.data.photos.has(photo, PhotoSize.Full))
        assertTrue(other.data.photos.has(photo, PhotoSize.Small))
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
    fun `a backup with a meal on a day that is no day, or two recipes in one folder, is damaged`() {
        phone.fill()
        val entries = entries(phone.export()).toMutableMap()
        val index = entries.getValue(BackupFiles.INDEX).decodeToString()
        val badDay = entries + (BackupFiles.INDEX to index.replace("\"2026-11-24\"", "\"2026-11-2\"").toByteArray())
        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, zip(*badDay.toList().toTypedArray())))

        val recipe = entries.entries.first { it.key.endsWith("/recipe.json") }
        val twice = entries + ("again/${recipe.key}" to recipe.value)
        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, zip(*twice.toList().toTypedArray())))
        assertTrue(other.tables().all { (it as List<*>).isEmpty() })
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
    fun `a file that cannot be read on fails as a file, not as a damaged backup`() {
        phone.fill()
        val backup = phone.export()
        val broken =
            object : InputStream() {
                private val bytes = ByteArrayInputStream(backup, 0, backup.size / 2)

                override fun read(): Int = bytes.read().also { if (it < 0) throw IOException("The provider stopped answering") }
            }

        assertThrows(IOException::class.java) { runBlocking { other.backups.preview { broken } } }
    }

    @Test
    fun `merged, a category renamed since keeps its new name, and the recipes stay under it`() {
        val soupId = phone.fill()
        val backup = phone.export()
        runBlocking {
            val soup = phone.data.recipes.get(soupId)!!
            phone.data.organizers.rename(soup.categories.single().id, "Suppen")
        }

        phone.restore(backup, RestoreMode.Merge)

        val categories =
            runBlocking {
                phone.data.organizers
                    .organizers()
                    .first()
                    .categories
                    .map { it.name }
            }
        assertEquals(listOf("Suppen"), categories)
        assertEquals(
            listOf("Suppen"),
            runBlocking {
                phone.data.recipes
                    .get(soupId)!!
                    .categories
                    .map { it.name }
            },
        )
    }

    @Test
    fun `merged, the last time cooked is the latest either side knows, whoever touched the recipe last`() {
        val soupId = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        val cooked = Instant.parse("2026-12-04T19:00:00Z")
        runBlocking { phone.data.recipes.cooked(soupId, cooked) }
        runBlocking { other.data.recipes.rate(soupId, 2) }

        phone.restore(other.export(), RestoreMode.Merge)

        val soup = runBlocking { phone.data.recipes.get(soupId)!! }
        assertEquals(cooked, soup.lastCooked)
        assertEquals(2.0, soup.rating!!, 0.0)
    }

    @Test
    fun `merged, a newer recipe whose photo the backup could not bring keeps the phone's photo`() {
        val soupId = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        runBlocking {
            other.data.recipes.update(
                other.data.recipes
                    .get(soupId)!!
                    .copy(description = "Neu"),
            )
        }
        val withoutPhotos = entries(other.export()).filterKeys { !it.endsWith("/full.jpg") }
        val photo =
            runBlocking {
                phone.data.recipes
                    .get(soupId)!!
                    .photo
            }

        phone.restore(zip(*withoutPhotos.toList().toTypedArray()), RestoreMode.Merge)

        val soup = runBlocking { phone.data.recipes.get(soupId)!! }
        assertEquals("Neu", soup.description)
        assertEquals(photo, soup.photo)
        assertTrue(phone.data.photos.has(photo!!, PhotoSize.Full))
    }

    @Test
    fun `merged, every list has every aisle, and a cookbook of Mealie's holds what the newer one holds`() {
        val soupId = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        runBlocking {
            other.data.shopping.createAisle("Getränke")
            val book = other.data.database.cookbooks()
            book.upsert(CookbookEntity("mealie", "Von Mealie", "", 11, CookbookRules.write(CookbookRule.Own), clock.millis()))
            book.setMembers("mealie", listOf(soupId))
        }

        phone.restore(other.export(), RestoreMode.Merge)

        val dao = phone.data.database.backup()
        val aisles = runBlocking { dao.aisles() }.associate { it.id to it.name }
        val onList = runBlocking { dao.listAisles() }.map { aisles.getValue(it.aisleId) }
        assertTrue("Getränke" in onList)
        assertEquals(aisles.size, onList.size)
        assertEquals(listOf(soupId), runBlocking { dao.cookbookRecipes() }.filter { it.cookbookId == "mealie" }.map { it.recipeId })
    }

    @Test
    fun `a backup of a phone that never set up an AI leaves the AI of the phone it is restored on`() {
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot")) }
        val setup = AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama3.2")
        runBlocking { other.ai.save(setup, key = SECRET) }

        other.restore(phone.export(), RestoreMode.Replace)

        val ai = runBlocking { other.ai.state.first() }
        assertEquals(setup, ai.setup)
        assertTrue(ai.hasKey)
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
            phone.data.mealPlans.add(LocalDate.of(2026, 11, 26), MealType.Dinner, bread)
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
                    .backup()
                    .cookbooks()
                    .map { it.name }
                    .sorted(),
                dao.cookbooks().map { it.name }.sorted(),
            )
            assertEquals(1, dao.shoppingLists().size)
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
            assertEquals(1, dao.cooked().size)
        }
    }

    @Test
    fun `a look at a backup tells what it holds, without restoring anything`() {
        phone.fill()

        val preview = runBlocking { other.backups.preview { ByteArrayInputStream(phone.export()) } }

        assertEquals(2, preview.recipes)
        assertEquals(4, preview.cookbooks)
        assertEquals(2, preview.meals)
        assertEquals(1, preview.shoppingLists)
        assertEquals("1.2.0", preview.app)
        assertNotNull(preview.createdAt)
        assertTrue(other.tables().all { (it as List<*>).isEmpty() })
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
    fun `a backup is whole even when there is no room left to note it`() {
        phone.fill()
        phone.store.full = true

        val backup = phone.export()

        assertEquals(2, runBlocking { other.backups.preview { ByteArrayInputStream(backup) } }.recipes)
        assertEquals(BackupStatus(), runBlocking { phone.log.status.first() })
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
    fun `a backup with a broken recipe changes nothing, and keeps none of its photos`() {
        val backup =
            phone.run {
                fill()
                export()
            }
        val broken = entries(backup).toMutableMap()
        val folderOfPhoto = broken.keys.first { it.endsWith("/full.jpg") }.substringBefore('/')
        broken["$folderOfPhoto/recipe.json"] = """{"aroma":{"id":"x","name":5""".toByteArray()
        other.fill()
        val before = other.tables()
        val photosBefore = runBlocking { other.data.photos.ids() }

        assertEquals(AromaError.BackupUnreadable.Reason.Damaged, failure(other, zip(*broken.toList().toTypedArray()), RestoreMode.Replace))

        assertEquals(before, other.tables())
        assertEquals(photosBefore, runBlocking { other.data.photos.ids() })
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
    fun `a photo that is no picture leaves the recipe without one`() {
        val entries =
            entries(
                phone.run {
                    fill()
                    export()
                },
            ).toMutableMap()
        val photo = entries.keys.first { it.endsWith("/full.jpg") }
        entries[photo] = "kein Bild".toByteArray()

        other.restore(zip(*entries.toList().toTypedArray()), RestoreMode.Replace)

        assertTrue(
            runBlocking {
                other.data.database
                    .backup()
                    .recipes()
            }.all { it.photoId == null },
        )
        assertTrue(runBlocking { other.data.photos.ids() }.isEmpty())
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
