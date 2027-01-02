package app.aroma.data.backup

import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.Staple
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.AromaError.BackupUnreadable
import app.aroma.data.AromaError.BackupUnreadable.Reason
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.ServerReading
import app.aroma.data.local.CookbookEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieQueuedChange
import app.aroma.data.local.MealieRecipeLink
import app.aroma.data.local.RecipeHead
import app.aroma.data.photo.RemotePhotos
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeLook
import app.aroma.data.settings.HomeOrder
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import app.aroma.data.settings.adding
import app.aroma.data.settings.changing
import app.aroma.data.settings.inOrder
import app.aroma.data.sync.mealie.Session
import app.aroma.data.sync.mealie.recipeHint
import app.aroma.data.sync.mealie.sameRecipes
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import app.aroma.testing.SteppingClock
import app.aroma.testing.jpeg
import app.aroma.testing.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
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

    private inner class Phone(name: String, limits: BackupLimits = BackupLimits(), server: RemotePhotos? = null) :
        LocalData(clock, { server }) {
        var syncsStopped = 0
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "$name.preferences_pb") }
        val settings = SettingsRepository(store)
        val ai = AiSettings(store, PlainCipher, flowOf(ServerReading()))
        val log = BackupLog(store)
        private val withoutSync: suspend (suspend () -> Unit) -> Unit = { replace ->
            syncsStopped++
            replace()
        }
        var session: Session? = null
        val backups = Backups(database, recipes, photos, settings, ai, log, "1.2.0", clock, withoutSync, limits) { session }

        fun export(): ByteArray = ByteArrayOutputStream().also { runBlocking { backups.export(it) } }.toByteArray()

        fun restore(backup: ByteArray, mode: RestoreMode) {
            val restoring = scope.async { backups.restore({ ByteArrayInputStream(backup) }, mode) }
            until { restoring.isCompleted }
            runBlocking { restoring.await() }
        }

        fun refusal(backup: ByteArray): Reason = assertThrows(BackupUnreadable::class.java) { restore(backup, RestoreMode.Merge) }.reason

        fun recipe(id: String): Recipe = checkNotNull(runBlocking { recipes.get(id) })

        fun soup(): Recipe = recipe(runBlocking { recipes.read(RecipeQuery(search = "Kartoffelsuppe")) }.single().id)

        fun list(): ShoppingList =
            runBlocking {
                val lists = database.shopping().lists()
                checkNotNull(shopping.list(lists.single().id).first())
            }

        fun chosen(): AppSettings = runBlocking { settings.settings.first() }

        fun status(): BackupStatus = runBlocking { log.status.first() }

        fun content(): List<List<Any>> =
            runBlocking {
                val dao = database.backup()
                val cookbooks = database.cookbooks()
                val shopping = database.shopping()
                val recipes = dao.recipes().map { it.id }
                listOf(
                    database
                        .recipes()
                        .recipes(recipes)
                        .sortedBy { it.id }
                        .map { it.copy(photoId = it.photoId?.let { "photo" }) },
                    recipes.map { recipe(it).copy(photo = null) },
                    database.recipes().allCooked(),
                    dao.organizers().sortedBy { it.id },
                    cookbooks.all(),
                    cookbooks.members(),
                    dao.mealPlan(),
                    shopping.lists(),
                    shopping.aisles(),
                    shopping.allListAisleRows(),
                    dao.shoppingItems(),
                    dao.itemRecipes().sortedBy { it.itemId },
                    dao.aisleMemory().sortedBy { it.key },
                )
            }
    }

    private fun Phone.fill(): String =
        runBlocking {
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
            val soup =
                recipes.add(
                    Recipe(
                        id = "",
                        name = "Kartoffelsuppe",
                        description = "Wie bei Oma.\n\nMit Liebe.",
                        photo = photos.save(jpeg()),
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
            recipes.rate(soup, 4)
            recipes.setFavorite(soup, true)
            recipes.cooked(soup)
            val bread = recipes.add(Recipe(id = "", name = "Brot", ingredients = IngredientLines.read(listOf("500 g Mehl"))))
            val soups = cookbooks.create("Suppen", "Warm", FilingChoice(categoryIds = recipe(soup).categories.map { it.id }))
            cookbooks.create("Für später", "", FilingChoice())
            val dao = database.cookbooks()
            dao.upsert(CookbookEntity("all", "Alles", "", 10, CookbookRule.Everything, clock.millis()))
            dao.upsert(CookbookEntity("mealie", "Von Mealie", "", 11, CookbookRule.Own, clock.millis()))
            dao.setMembers("mealie", listOf(bread))
            mealPlans.add(LocalDate.of(2026, 11, 24), Meal.Dinner, soup)
            mealPlans.add(LocalDate.of(2026, 11, 25), Meal.Lunch, null, title = "Reste", note = "vom Vortag")
            val list = shopping.createList("Wocheneinkauf")
            shopping.add(list, listOf("2 kg Kartoffeln"))
            shopping.addRecipe(list, recipe(bread), 1.0)
            val items = checkNotNull(shopping.list(list).first()).items
            shopping.editItem(list, items.first().id, null, shopping.createAisle("Bäckerei"))
            shopping.setChecked(list, listOf(items.last().id), checked = true)
            settings.change {
                it.copy(
                    name = "Mara",
                    themeMode = ThemeMode.Dark,
                    measureSystem = MeasureSystem.Metric,
                    staples = setOf(Staple.Salt, Staple.Water),
                )
            }
            settings.changeHome { home ->
                val added = home.adding(HomeKind.Shopping, list).adding(HomeKind.Cookbook, soups)
                val cookbook = added.last().id
                added
                    .inOrder(listOf(cookbook) + added.dropLast(1).map { it.id })
                    .changing(home.single { it.kind == HomeKind.Quick }.id) { it.copy(title = "Schnell", look = HomeLook.Grid) }
                    .changing(cookbook) { it.copy(order = HomeOrder.Daily, arranged = listOf(bread, soup)) }
            }
            ai.save(AI, key = SECRET)
            soup
        }

    @Test
    fun `a backup brings everything back as it was, on another phone`() {
        val soup = phone.fill()

        val backup = phone.export()
        other.restore(backup, RestoreMode.Replace)

        assertEquals(phone.content(), other.content())
        val photo = checkNotNull(other.recipe(soup).photo)
        assertNotNull(BitmapFactory.decodeFile(other.photos.file(photo, PhotoSize.Full).path))
        assertTrue(other.photos.has(photo, PhotoSize.Small))
        runBlocking {
            val before = phone.settings.settings.first()
            val settings = other.settings.settings.first()
            assertEquals("Mara", settings.name)
            assertEquals(ThemeMode.Dark, settings.themeMode)
            assertEquals(MeasureSystem.Metric, settings.measureSystem)
            assertEquals(before.home, settings.home)
            assertEquals(HomeKind.Cookbook, settings.home.first().kind)
            assertEquals(setOf(Staple.Salt, Staple.Water), settings.staples)
            val ai = other.ai.state.first()
            assertEquals(AI, ai.setup)
            assertFalse("a key never goes into a backup", ai.hasKey)
        }
        assertFalse(backup.decodeToString().contains(SECRET))
        assertFalse(entries(backup).values.any { it.decodeToString().contains(SECRET) })
    }

    @Test
    fun `a backup replaces all there was, and the photos nothing shows any more go`() {
        phone.fill()
        val old = runBlocking { other.recipes.add(Recipe(id = "", name = "Alt", photo = other.photos.save(jpeg()))) }
        val oldPhoto = checkNotNull(other.recipe(old).photo)
        File(other.photoFolder, oldPhoto.id).setLastModified(0)

        other.restore(phone.export(), RestoreMode.Replace)

        assertNull(runBlocking { other.recipes.get(old) })
        assertFalse(other.photos.has(oldPhoto, PhotoSize.Full))
        assertEquals(phone.content(), other.content())
    }

    @Test
    fun `a restored Mealie hint breaks ties on the original account without creating an active link`() {
        val soup = phone.fill()
        val session = Session("https://example.org", "secret", userId = "user", username = "cook")
        phone.session = session
        runBlocking {
            val link = MealieRecipeLink(soup, "remote", "soup", "1", 0, "{}", true, null, null, null, false)
            phone.database.mealie().upsertRecipeLink(link)
        }
        other.restore(phone.export(), RestoreMode.Replace)
        val links = other.database.mealie()
        val hint = runBlocking { links.links(MealieKind.RecipeHint).single() }
        assertTrue(runBlocking { links.recipeLinks().isEmpty() })
        assertEquals(soup, hint.localId)
        assertEquals(session.recipeHint("remote"), hint.mealieId)
        assertFalse(session.copy(userId = "other").recipeHint("remote") == hint.mealieId)
        val card = RecipeHead("remote", "Suppe", null)
        val ours = listOf(card.copy(id = "other"), card.copy(id = soup))
        val hints = mapOf(card.id to hint.localId)
        assertEquals(soup, sameRecipes(listOf(card), ours, hints)[card.id])
        assertTrue(sameRecipes(listOf(card.copy(name = "Brot")), ours, hints).isEmpty())
    }

    @Test
    fun `merged, the links to Mealie stay, and replaced, they are forgotten, so nothing that went counts as removed`() {
        phone.fill()
        val backup = phone.export()
        val soup = other.fill()
        val mealie = other.database.mealie()
        runBlocking {
            mealie.upsertRecipeLink(MealieRecipeLink(soup, "m1", "kartoffelsuppe", "1", 0, "{}", true, null, null, null, false))
            mealie.queue(listOf(MealieQueuedChange(listId = "l1", itemId = "i1", kind = "create", payload = "{}", createdAt = 0)))
        }

        other.restore(backup, RestoreMode.Merge)
        assertEquals(listOf(soup), runBlocking { mealie.recipeLinks().map { it.localId } })
        assertEquals("a sync may go on beside it", 0, other.syncsStopped)

        other.restore(backup, RestoreMode.Replace)
        assertEquals(emptyList<MealieRecipeLink>(), runBlocking { mealie.recipeLinks() })
        assertEquals(emptyList<MealieQueuedChange>(), runBlocking { mealie.queued() })
        assertEquals("a sync must not run beside it", 1, other.syncsStopped)
    }

    @Test
    fun `a backup as Aroma 1_6_0 wrote it brings everything back`() {
        phone.fill()
        val backup = checkNotNull(javaClass.getResourceAsStream("/aroma-1.6.0.zip")).use { it.readBytes() }

        other.restore(backup, RestoreMode.Replace)

        val soup = other.soup()
        assertEquals(phone.soup().withoutIds(), soup.withoutIds())
        assertTrue(other.photos.has(checkNotNull(soup.photo), PhotoSize.Small))
        runBlocking {
            assertEquals(cookbookNames(phone), cookbookNames(other))
            val cookbooks = other.database.cookbooks().all()
            val filed = cookbooks.single { it.name == "Suppen" }.rule as CookbookRule.Filed
            assertEquals(listOf(soup.categories.single().id), filed.conditions.single().organizerIds)
            val meals = other.mealPlans.read(LocalDate.of(2026, 11, 24), 2)
            assertEquals(listOf("Kartoffelsuppe" to Meal.Dinner, "Reste" to Meal.Lunch), meals.map { it.name to it.meal })
        }
        val items = other.list().items.map { Triple(it.note, it.checked, it.aisle?.name) }
        assertEquals(listOf(Triple("2 kg Kartoffeln", false, "Bäckerei"), Triple("500 g Mehl", true, null)), items)

        fun AppSettings.sections() = home.map { listOf(it.kind, it.title, it.look, it.order) }
        assertEquals(phone.chosen().sections(), other.chosen().sections())
        assertEquals(phone.chosen().copy(home = emptyList()), other.chosen().copy(home = emptyList()))
        assertEquals(AI, runBlocking { other.ai.state.first() }.setup)
    }

    private fun Recipe.withoutIds() =
        copy(
            id = "",
            photo = null,
            categories = categories.map { it.copy(id = "") },
            tags = tags.map { it.copy(id = "") },
            tools = tools.map { it.copy(id = "") },
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            lastCooked = Instant.EPOCH,
        )

    @Test
    fun `merged, an aisle and a tag come once under their new name and in their new place, and the search knows them`() {
        val soup = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        runBlocking {
            val list = phone.list()
            phone.shopping.renameAisle(list.aisles.first().id, "Gemüse")
            phone.shopping.orderAisles(list.id, list.aisles.reversed().map { it.id })
            val tag = phone.recipe(soup).tags.first()
            phone.organizers.rename(tag.id, "Kalte Tage")
        }

        other.restore(phone.export(), RestoreMode.Merge)

        assertEquals(phone.list(), other.list())
        assertEquals(phone.recipe(soup).tags, other.recipe(soup).tags)
        assertEquals(listOf(soup), runBlocking { other.recipes.read(RecipeQuery(search = "Kalte")).map { it.id } })
    }

    @Test
    fun `without room for the photos, all stays as it was`() {
        phone.fill()
        other.fill()
        val before = other.content()
        other.photoFolder.deleteRecursively()
        other.photoFolder.writeText("no folder, so nothing can be written into it")

        assertThrows(AromaError.FileFailed::class.java) { other.restore(phone.export(), RestoreMode.Replace) }

        assertEquals(before, other.content())
    }

    @Test
    fun `a server that does not answer is asked for one photo, not for each`() {
        val asked = mutableListOf<Photo>()
        val away =
            object : RemotePhotos {
                override suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray? {
                    asked += photo
                    return null
                }

                override suspend fun answers() = false
            }
        Phone("away", server = away).use { phone ->
            runBlocking { repeat(3) { phone.recipes.add(Recipe(id = "", name = "Suppe", photo = Photo("photo$it"))) } }

            other.restore(phone.export(), RestoreMode.Replace)

            assertEquals(1, asked.size)
            assertEquals(3, runBlocking { other.recipes.count().first() })
        }
    }

    @Test
    fun `long texts come back, and one the phone could not read again stops the backup`() {
        val text = "Rühren. ".repeat(80_000)
        val soup = runBlocking { phone.recipes.add(Recipe(id = "", name = "Suppe", steps = listOf(Step("s1", text = text)))) }
        val entries = entries(phone.export())

        other.restore(zip(entries), RestoreMode.Replace)
        val steps = other.recipe(soup).steps
        assertEquals(text, steps.single().text)

        val file = entries.keys.single(::isRecipe)
        val longer = entries.getValue(file).decodeToString().replace(text, "x".repeat(1_600_000))
        assertEquals(Reason.Damaged, other.refusal(zip(entries + (file to longer.toByteArray()))))
    }

    @Test
    fun `a backup cut short, or one whose index names a recipe it has not, is damaged and changes nothing`() {
        phone.fill()
        val backup = phone.export()
        val entries = entries(backup)
        other.fill()
        val before = other.content()

        assertEquals(Reason.Damaged, other.refusal(zip(entries - BackupFiles.INDEX)))
        assertEquals(Reason.Damaged, other.refusal(zip(entries - entries.keys.first(::isRecipe))))
        assertEquals(Reason.Damaged, other.refusal(backup.copyOf(backup.size / 2)))

        assertEquals(before, other.content())
    }

    @Test
    fun `what unpacks to more than a backup holds stops it, also what is passed over, and so does too much to keep`() {
        phone.fill()
        val entries = entries(phone.export())
        Phone("small", BackupLimits(total = 512 * 1024L, json = 64 * 1024L)).use { small ->
            val bomb = zip(entries + ("notes/readme.txt" to ByteArray(1024 * 1024)))
            assertTrue("a megabyte of nothing packs small", bomb.size < 256 * 1024)
            assertEquals(Reason.Damaged, small.refusal(bomb))

            val recipe = entries.getValue(entries.keys.first(::isRecipe))
            assertEquals(Reason.Damaged, small.refusal(zip(entries + (1..40).associate { "copy$it/recipe.json" to recipe })))

            assertEquals(emptyList<Any>(), small.content().flatten())
        }
    }

    @Test
    fun `merged, each thing comes in the version changed last, and nothing comes twice`() {
        val soup = phone.fill()
        other.restore(phone.export(), RestoreMode.Replace)
        runBlocking {
            val recipes = phone.recipes
            val bread = recipes.read(RecipeQuery()).first { it.name == "Brot" }.id
            other.recipes.update(other.recipe(soup).copy(name = "Kartoffelsuppe mit Speck"))
            other.recipes.add(Recipe(id = "", name = "Salat"))
            recipes.rate(soup, 5)
            recipes.update(phone.recipe(bread).copy(name = "Brot vom Bäcker"))
            phone.mealPlans.add(LocalDate.of(2026, 11, 26), Meal.Dinner, bread)
        }

        other.restore(phone.export(), RestoreMode.Merge)

        assertEquals("the rating given last", 5.0, other.recipe(soup).rating)
        runBlocking {
            val database = other.database
            val merged = database.backup()
            val sent = phone.database.backup()
            assertEquals(listOf("Brot vom Bäcker", "Kartoffelsuppe mit Speck", "Salat"), merged.recipes().map { it.name }.sorted())
            assertEquals(3, merged.mealPlan().size)
            assertEquals(cookbookNames(phone), cookbookNames(other))
            assertEquals(1, database.shopping().lists().size)
            assertEquals(sent.shoppingItems().size, merged.shoppingItems().size)
            val organizers = merged.organizers().map { it.type to it.key }
            assertEquals(organizers.distinct(), organizers)
            assertEquals(1, database.recipes().allCooked().size)
        }
    }

    @Test
    fun `merged from another phone that has the same under ids of its own, only what is new comes`() {
        phone.fill()
        other.fill()
        val before = other.content()

        other.restore(phone.export(), RestoreMode.Merge)
        assertEquals(before, other.content())

        runBlocking {
            val soup = phone.soup()
            phone.mealPlans.add(LocalDate.of(2026, 11, 26), Meal.Dinner, soup.id)
            phone.shopping.addRecipe(phone.list().id, soup, scale = 1.0)
            val bread = phone.recipes.read(RecipeQuery(search = "Brot")).first { it.name == "Brot" }
            phone.recipes.update(phone.recipe(bread.id).copy(ingredients = IngredientLines.read(listOf("600 g Mehl"))))
        }
        other.restore(phone.export(), RestoreMode.Merge)

        val soup = other.soup()
        runBlocking {
            val merged = other.database.backup()
            assertEquals("changed on one phone, both stay", listOf("Brot", "Brot", "Kartoffelsuppe"), merged.recipes().map { it.name })
            assertEquals(listOf(soup.id, null, soup.id), merged.mealPlan().map { it.recipeId })
            assertEquals(
                phone
                    .list()
                    .items
                    .map { it.note }
                    .sorted(),
                other
                    .list()
                    .items
                    .map { it.note }
                    .sorted(),
            )
            assertEquals(setOf(soup.id), merged.itemRecipes().filter { it.name == soup.name }.mapTo(mutableSetOf()) { it.recipeId })
        }
    }

    @Test
    fun `a backup made by hand is the last backup, with the time it holds, and a restore is none`() {
        phone.fill()
        assertEquals(BackupStatus(), phone.status())

        val backup = phone.export()
        other.restore(backup, RestoreMode.Replace)

        val made = runBlocking { other.backups.preview { ByteArrayInputStream(backup) } }.createdAt
        assertEquals(BackupStatus(last = made), phone.status())
        assertEquals(BackupStatus(), other.status())
    }

    @Test
    fun `the recipes are folders other apps read, recipe json as schema org has it, and the photo as full jpg`() {
        val soup = phone.fill()

        val entries = entries(phone.export())

        assertEquals(BackupFiles.INDEX, entries.keys.last())
        val outside = entries.keys.filter { it.endsWith(".json") && !it.startsWith(".") && !isRecipe(it) }
        assertTrue("no other JSON for an import to take for a recipe: $outside", outside.isEmpty())
        val file = entries.keys.single { isRecipe(it) && soup.take(8) in it }
        assertTrue(file.startsWith("kartoffelsuppe-"))
        val photo = entries.getValue(file.replace("recipe.json", "full.jpg"))
        assertNotNull(BitmapFactory.decodeByteArray(photo, 0, photo.size))
        val recipe = json(entries.getValue(file))

        fun text(key: String) = recipe.getValue(key).jsonPrimitive.content
        assertEquals("Recipe", text("@type"))
        assertEquals("Kartoffelsuppe", text("name"))
        assertEquals("full.jpg", text("image"))
        assertEquals("4", text("recipeYield"))
        assertEquals("PT15M", text("prepTime"))
        assertEquals("PT50M", text("totalTime"))
        assertEquals("Winter, vegetarisch", text("keywords"))
        assertEquals("https://example.com/suppe", text("url"))
        val ingredients = recipe.getValue("recipeIngredient").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("250 g Mehl", "1 Liter Brühe heiß", "Brot dazu"), ingredients)
        val step = recipe.getValue("recipeInstructions").jsonArray[1].jsonObject
        assertEquals("Mit Brühe ablöschen.", step.getValue("text").jsonPrimitive.content)
        assertTrue(recipe["aroma"] is JsonObject)
    }

    @Test
    fun `a file that is no backup, or one of a newer Aroma, says so and changes nothing`() {
        other.fill()
        val before = other.content()

        assertEquals(Reason.NotABackup, other.refusal("kein ZIP".toByteArray()))
        assertEquals(Reason.NotABackup, other.refusal(zip(mapOf("rezept/recipe.json" to "{}".toByteArray()))))
        assertEquals(Reason.NotABackup, other.refusal(zip(mapOf(BackupFiles.INDEX to """{"format":"other"}""".toByteArray()))))
        val newer = """{"format":"aroma-backup","version":${BackupFiles.VERSION + 1},"app":"9.0","createdAt":"2030-01-01T00:00:00Z"}"""
        assertEquals(Reason.Newer, other.refusal(zip(mapOf(BackupFiles.INDEX to newer.toByteArray()))))

        assertEquals(before, other.content())
    }

    @Test
    fun `names in a backup are no paths, and what is larger than a backup or a row of the database holds stops it`() {
        phone.fill()
        val entries = entries(phone.export())
        val file = entries.keys.first(::isRecipe)
        val name = file.substringBefore('/')

        other.restore(zip(entries - file + ("../../../$file" to entries.getValue(file))), RestoreMode.Replace)

        assertEquals(phone.content(), other.content())
        assertFalse(File(folder.root.parentFile, name).exists())
        assertFalse(File(other.photoFolder.parentFile, name).exists())

        val huge = ByteArray(5 * 1024 * 1024) { ' '.code.toByte() }
        assertEquals(
            Reason.Damaged,
            other.refusal(zip(mapOf(BackupFiles.INDEX to entries.getValue(BackupFiles.INDEX), "big/recipe.json" to huge))),
        )
        val index = entries.getValue(BackupFiles.INDEX).decodeToString()
        // The note of a planned dish, and the food whose aisle is remembered.
        listOf("vom Vortag", """"key": """").forEach { start ->
            val long = index.replaceFirst(start, start + "x".repeat(2_000_000))
            assertEquals(start, Reason.Damaged, other.refusal(zip(entries + (BackupFiles.INDEX to long.toByteArray()))))
        }
    }

    @Test
    fun `a backup of an Aroma that could only hide Home's sections brings back those it showed`() {
        val entries = entries(phone.export())
        val settings = Json.parseToJsonElement("""{"hiddenHomeSections": ["Week", "Quick"]}""")
        val index = JsonObject(json(entries.getValue(BackupFiles.INDEX)) + ("settings" to settings))

        other.restore(zip(entries + (BackupFiles.INDEX to index.toString().toByteArray())), RestoreMode.Replace)

        val restored = runBlocking { other.settings.settings.first() }
        assertEquals(HomeLayout.legacy(hidden = setOf("Week", "Quick"), shown = null), restored.home)
    }

    @Test
    fun `a backup made while Aroma is closed holds the language chosen in it`() {
        runBlocking { phone.store.edit { it[stringPreferencesKey("language")] = "de" } }

        val settings = json(entries(phone.export()).getValue(BackupFiles.INDEX)).getValue("settings").jsonObject
        assertEquals("German", settings.getValue("language").jsonPrimitive.content)
    }

    private suspend fun cookbookNames(phone: Phone): List<String> {
        val cookbooks = phone.database.cookbooks().all()
        return cookbooks.map { it.name }.sorted()
    }

    private fun isRecipe(entry: String): Boolean = entry.endsWith("/recipe.json")

    private fun json(file: ByteArray): JsonObject = Json.parseToJsonElement(file.decodeToString()).jsonObject

    private fun entries(backup: ByteArray): Map<String, ByteArray> =
        ZipInputStream(ByteArrayInputStream(backup)).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
        }

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
        return out.toByteArray()
    }

    private companion object {
        const val SECRET = "sk-secret-123"
        val AI = AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama3.2")
    }
}
