package app.aroma

import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiSettings
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.Backups
import app.aroma.data.backup.Documents
import app.aroma.data.cooking.CurrentCooking
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.RecipeReworker
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
import app.aroma.data.importer.browserUserAgent
import app.aroma.data.local.AromaDatabase
import app.aroma.data.photo.PhotoStore
import app.aroma.data.photo.PhotosAhead
import app.aroma.data.reminder.RatingReminder
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.PantryRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.secret.KeystoreCipher
import app.aroma.data.secret.SecretCipher
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.inAppLanguage
import app.aroma.data.settings.settingsFile
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.mealie.MealieConnection
import app.aroma.data.sync.mealie.MealieImports
import app.aroma.data.sync.mealie.MealieLegacyImport
import app.aroma.data.sync.mealie.MealieSync
import app.aroma.data.sync.mealie.SessionStore
import app.aroma.data.sync.mealie.SyncWords
import app.aroma.data.update.Updates
import app.aroma.data.update.isAroma
import app.aroma.feature.editor.RecipeImports
import app.aroma.feature.editor.RecipeReworks
import app.aroma.feature.editor.forgetCameraPhotos
import app.aroma.timer.CookingTimers
import app.aroma.widget.Widgets
import app.aroma.widget.moveChosenLists
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.time.Clock
import java.util.concurrent.TimeUnit

class AppContainer(
    context: Context,
    cipher: SecretCipher = KeystoreCipher(),
    private val database: AromaDatabase = AromaDatabase.open(context.applicationContext),
    clock: Clock = Clock.systemDefaultZone(),
    private val web: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build(),
) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dataStore = settingsFile(appContext)
    val settings = SettingsRepository(dataStore)
    val appSettings: StateFlow<AppSettings?> = settings.settings.stateIn(scope, SharingStarted.Eagerly, null)
    val ratingReminder = RatingReminder(dataStore)

    /** Some platforms serve a post to an app but not to a browser. */
    private val appUserAgent = "Aroma/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"

    val photos: PhotoStore = PhotoStore(appContext.filesDir.resolve(PHOTOS)) { mealieSync }
    val recipes = RecipeRepository(database, clock)
    val organizers = OrganizerRepository(database, clock)
    val cookbooks = CookbookRepository(database, clock)
    val mealPlans = MealPlanRepository(database, recipes, clock)
    val shopping =
        ShoppingRepository(
            database,
            defaultListName = { words().getString(R.string.home_shopping_list) },
            defaultAisles = { words().getStringArray(R.array.shopping_default_aisles).toList() },
            clock = clock,
        )
    val pantry = PantryRepository(database, recipes)
    val photosAhead = PhotosAhead(appContext, photos, recipes, cookbooks, mealPlans, shopping, settings, clock)
    val timers = CookingTimers(appContext, dataStore, clock, scope)
    val cooking = CurrentCooking(dataStore, recipes, clock, scope, timers::lastRingsIn)
    val updates = Updates(web, BuildConfig.VERSION_NAME, appContext.cacheDir.resolve("update"), scope, appContext::isAroma)

    private val browserUserAgent by lazy { browserUserAgent(appContext) }
    private val mealieSession = SessionStore(dataStore, cipher)
    private val mealieConnection = MealieConnection(mealieSession, appUserAgent, deviceName = Build.MODEL)
    private val legacy = MealieLegacyImport(database, recipes, photos, mealieSession, appContext.cacheDir.resolve(LEGACY_IMAGES), clock)

    val mealieSync: MealieSync =
        MealieSync(appContext, mealieConnection, dataStore, database, recipes, photos, SyncWords(::words), scope, clock)
    private val mealieImports: MealieImports = MealieImports(mealieConnection, mealieSync, dataStore, database, scope, clock)

    val sync: ServerSync get() = mealieSync

    val serverImports: ServerImports get() = mealieImports

    val aiSettings = AiSettings(dataStore, cipher, mealieImports.reading)
    val ai = Ai(aiSettings, web, mealieImports::ai)

    val imports =
        RecipeImports(
            appContext,
            scope,
            recipes,
            RecipeImporter(
                recipes,
                organizers,
                photos,
                pages = WebPages(web) { browserUserAgent },
                posts = SocialPosts(web, appUserAgent) { browserUserAgent },
                ai = ai::reader,
                server = mealieImports,
                aiAtServer = aiSettings::atServer,
                untitled = { words().getString(R.string.add_untitled) },
            ),
        )

    val reworks = RecipeReworks(appContext, RecipeReworker(recipes, organizers, ai::reader))
    val backupLog = BackupLog(dataStore)
    val backups =
        Backups(
            database,
            recipes,
            photos,
            settings,
            aiSettings,
            backupLog,
            BuildConfig.VERSION_NAME,
            clock,
            withoutSync = mealieSync::whileStopped,
            session = { mealieConnection.session.value },
        )
    val autoBackups = AutoBackups(appContext, dataStore, database, backups, backupLog)
    val documents = Documents(appContext.contentResolver)

    private val mutableDataGeneration = MutableStateFlow(0)

    /** After all data is deleted every page starts anew, so nothing deleted stays in view. */
    val dataGeneration: StateFlow<Int> = mutableDataGeneration.asStateFlow()

    private val mutableIsReady = MutableStateFlow(false)

    /** Once the data of Aroma 1.1 is taken over, if there was any, and it is known what is cooked and whether Mealie is connected. */
    val isReady: StateFlow<Boolean> = mutableIsReady.asStateFlow()

    private val mutableWelcomes = MutableStateFlow<Boolean?>(null)

    /** Whether the welcome shows, which it does once and only before the first recipe. */
    val welcomes: StateFlow<Boolean?> = mutableWelcomes.asStateFlow()

    fun begin() {
        mutableWelcomes.value = false
        scope.launch { attempt { settings.begin() } }
    }

    init {
        scope.launch {
            // If the data of Aroma 1.1 cannot be taken over, Aroma opens all the same and tries again at the next start.
            attempt { bringOverLegacy() }
            attempt { cooking.load() }
            attempt { timers.load(cooking.current.value?.recipeId) }
            attempt { mealieConnection.restore() }
            attempt { mealieImports.start() }
            attempt { if (isKnown() || recipes.count().first() > 0) begin() else mutableWelcomes.compareAndSet(null, true) }
            mutableIsReady.value = true
            mealieSync.start()
            attempt { if (legacy.copyPhotos()) Widgets.updateAll(appContext) }
            attempt { photos.keepOnly(recipes.photoIds()) }
        }
    }

    /** Whoever updates Aroma knows it already, also without a recipe. */
    private suspend fun isKnown(): Boolean =
        settings.hasBegun() ||
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).run { lastUpdateTime > firstInstallTime }

    suspend fun ready() {
        isReady.first { it }
    }

    private fun words() = appContext.inAppLanguage().resources

    /** Takes over what Aroma 1.1 kept of Mealie. The shopping lists chosen in the app and in widgets stay chosen. */
    private suspend fun bringOverLegacy() {
        val lists = legacy.run() ?: return
        val work = WorkManager.getInstance(appContext)
        LEGACY_WORK.forEach(work::cancelUniqueWork)
        settings.change { it.copy(lastShoppingList = lists[it.lastShoppingList] ?: it.lastShoppingList) }
        attempt { moveChosenLists(appContext, lists) }
        attempt { Widgets.updateAll(appContext) }
    }

    /**
     * Deletes all user data on the phone, also when the page is left meanwhile. Appearance, cooking settings and the
     * backups made so far stay, and so does everything in Mealie, which is disconnected before any recipe is deleted.
     * Whatever fails, the rest is deleted all the same.
     */
    suspend fun deleteAllData() =
        scope
            .async(Dispatchers.IO) {
                val steps =
                    listOf<suspend () -> Unit>(
                        // On a full phone, nothing can be written before the photos make room.
                        { photos.clear() },
                        { if (mealieConnection.session.value != null) mealieSync.disconnect(AfterDisconnect.RemoveData) },
                        { imports.cancelAll() },
                        { reworks.forgetAll() },
                        { cooking.forget() },
                        { timers.dismissAll() },
                        { database.clearAllTables() },
                        // More may have come from Mealie until it was disconnected.
                        { photos.clear() },
                        { forgetCameraPhotos(appContext) },
                        { settings.forgetData() },
                        { aiSettings.forget() },
                        { autoBackups.forget() },
                        { backupLog.forget() },
                        { ratingReminder.forget() },
                        { SingletonImageLoader.get(appContext).memoryCache?.clear() },
                        // The notifications show the names of recipes.
                        { NotificationManagerCompat.from(appContext).cancelAll() },
                    )
                steps.mapNotNull { step -> attempt { step() }.exceptionOrNull() }.firstOrNull()?.let { throw it }
                mutableDataGeneration.update { it + 1 }
            }.await()

    private companion object {
        const val PHOTOS = "photos"

        const val CONNECT_SECONDS = 10L
        const val READ_SECONDS = 30L

        const val LEGACY_IMAGES = "images"
        val LEGACY_WORK = listOf("offline-recipes", "widget-refresh", "shopping-sync")
    }
}
