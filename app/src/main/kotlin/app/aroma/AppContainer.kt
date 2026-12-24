package app.aroma

import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiSettings
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.Backups
import app.aroma.data.backup.Documents
import app.aroma.data.formatDuration
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.RecipeReworker
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
import app.aroma.data.importer.browserUserAgent
import app.aroma.data.local.AromaDatabase
import app.aroma.data.photo.PhotoStore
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
import app.aroma.data.sync.mealie.MealieClientFactory
import app.aroma.data.sync.mealie.MealieConnection
import app.aroma.data.sync.mealie.MealieImports
import app.aroma.data.sync.mealie.MealieLegacyImport
import app.aroma.data.sync.mealie.MealieSync
import app.aroma.data.sync.mealie.SessionStore
import app.aroma.data.sync.mealie.SyncWords
import app.aroma.data.sync.mealie.backupScope
import app.aroma.data.update.Updates
import app.aroma.data.update.isAroma
import app.aroma.feature.editor.RecipeImports
import app.aroma.feature.editor.RecipeReworks
import app.aroma.feature.editor.forgetCameraPhotos
import app.aroma.timer.CookingTimers
import app.aroma.widget.Widgets
import app.aroma.widget.moveChosenLists
import coil3.SingletonImageLoader
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.TimeUnit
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
    val timers = CookingTimers(appContext, scope)
    val updates = Updates(web, BuildConfig.VERSION_NAME, appContext.cacheDir.resolve("update"), scope, appContext::isAroma)

    private val browserUserAgent by lazy { browserUserAgent(appContext) }
    private val mealieSession = SessionStore(dataStore, cipher)
    private val legacy = MealieLegacyImport(database, photos, appContext.cacheDir.resolve(LEGACY_IMAGES), clock)
    private val mealieClients: MealieClientFactory = MealieClientFactory(appUserAgent) { mealieConnection.credentials() }
    private val mealieConnection: MealieConnection = MealieConnection(mealieSession, mealieClients, deviceName = Build.MODEL)

    /** Text the sync writes into Mealie and into conflict copies, in the app's language. */
    private val syncWords =
        object : SyncWords {
            // Mealie gets a plain space where the app sets a narrow one.
            override fun duration(seconds: Int): String = words().formatDuration(seconds).replace(NARROW_NO_BREAK_SPACE, ' ')

            override fun madeThis(user: String): String = words().getString(R.string.sync_made_this, user)

            override fun otherVersion(name: String, day: LocalDate): String {
                val locale = words().configuration.locales[0]
                return words().getString(
                    R.string.sync_other_version,
                    name,
                    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day),
                )
            }
        }

    val mealieSync: MealieSync = MealieSync(appContext, mealieConnection, dataStore, database, recipes, photos, syncWords, scope, clock)

    /** Imports done by the Mealie server with its own scraper and AI. */
    private val mealieImports: MealieImports =
        MealieImports(mealieConnection, mealieSync, dataStore, database, recipes, photos, syncWords, scope, clock)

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
            withReplacement = mealieSync::withReplacement,
            mealieScope = { mealieConnection.session.value?.backupScope },
        )
    val autoBackups = AutoBackups(appContext, dataStore, database, backups, backupLog)
    val documents = Documents(appContext.contentResolver)

    private val mutableDataGeneration = MutableStateFlow(0)

    /** After all data is deleted every page starts anew, so nothing deleted stays in view. */
    val dataGeneration: StateFlow<Int> = mutableDataGeneration.asStateFlow()

    private val mutableIsReady = MutableStateFlow(false)

    /** Once the data of Aroma 1.1 is taken over, if there was any, and it is known whether Mealie is connected. */
    val isReady: StateFlow<Boolean> = mutableIsReady.asStateFlow()

    init {
        scope.launch {
            // If the data of Aroma 1.1 cannot be taken over, Aroma opens all the same and tries again at the next start.
            attempt { bringOverLegacy() }
            attempt { mealieConnection.restore() }
            attempt { mealieImports.start() }
            mutableIsReady.value = true
            mealieSync.start()
            attempt { legacy.copyPhotos(mealieSession.load()?.serverUrl) }
            attempt { photos.keepOnly(recipes.photoIds()) }
        }
    }

    suspend fun ready() {
        isReady.first { it }
    }

    private fun words() = appContext.inAppLanguage().resources

    /** Takes over what Aroma 1.1 kept of Mealie. The shopping lists chosen in the app and in widgets stay chosen. */
    private suspend fun bringOverLegacy() {
        val lists = legacy.run()?.lists ?: return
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
