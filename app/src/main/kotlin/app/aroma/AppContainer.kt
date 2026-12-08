package app.aroma

import android.content.Context
import android.os.Build
import android.webkit.WebSettings
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.WorkManager
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiSettings
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.Backups
import app.aroma.data.backup.ContentDocuments
import app.aroma.data.backup.Documents
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.RecipeReworker
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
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
import app.aroma.data.settings.appLocales
import app.aroma.data.settings.inAppLanguage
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
import app.aroma.data.update.Updates
import app.aroma.feature.editor.RecipeImports
import app.aroma.feature.editor.RecipeReworks
import app.aroma.feature.editor.forgetCameraPhotos
import app.aroma.timer.CookingTimers
import app.aroma.ui.components.formatDuration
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Holds the app's long-lived objects. Tests replace [cipher], [database] and [web], and pass a [clock]
 * that gives records made in sequence distinct timestamps.
 */
class AppContainer(
    context: Context,
    cipher: SecretCipher = KeystoreCipher(),
    private val database: AromaDatabase = AromaDatabase.open(context.applicationContext),
    clock: Clock = Clock.systemUTC(),
    private val web: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build(),
) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // A corrupt file resets to empty instead of crashing every launch.
    private val dataStore =
        PreferenceDataStoreFactory.create(corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }) {
            appContext.preferencesDataStoreFile("aroma")
        }

    val settings = SettingsRepository(dataStore)

    /** Collected eagerly so the first frame has the right theme; null until read. */
    val appSettings: StateFlow<AppSettings?> = settings.settings.stateIn(scope, SharingStarted.Eagerly, null)
    val ratingReminder = RatingReminder(dataStore)

    /** For platforms whose embeds serve posts to apps but not to browsers. */
    private val appUserAgent = "Aroma/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"

    // Mealie recipe photos download lazily on first display.
    val photos: PhotoStore = PhotoStore(appContext.filesDir.resolve(PHOTOS)) { mealieSync }
    val recipes = RecipeRepository(database, clock)
    val organizers = OrganizerRepository(database, clock)
    val cookbooks = CookbookRepository(database, recipes, clock)
    val mealPlans = MealPlanRepository(database, recipes, clock)
    val shopping =
        ShoppingRepository(
            database,
            defaultListName = { words().getString(R.string.shopping_default_list) },
            defaultAisles = { words().getStringArray(R.array.shopping_default_aisles).toList() },
            clock = clock,
        )
    val pantry = PantryRepository(database, recipes)
    val timers = CookingTimers(appContext, scope)
    val updates = Updates(web, BuildConfig.VERSION_NAME, appContext.cacheDir.resolve("update"), scope, appContext::isAroma)

    /**
     * Chrome's user agent, since social platforms serve link previews to browsers. Chrome itself sends only its major
     * version, here the WebView's, and neither the phone nor its Android version, so sites cannot tell phones apart.
     */
    private val browserUserAgent by lazy {
        val webView =
            try {
                WebSettings.getDefaultUserAgent(appContext)
            } catch (_: RuntimeException) {
                // No WebView installed, or it is being updated.
                ""
            }
        val chrome = Regex("""Chrome/(\d+)""").find(webView)?.groupValues?.get(1) ?: FALLBACK_CHROME
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome.0.0.0 Mobile Safari/537.36"
    }

    private val legacy = MealieLegacyImport(database, photos, imageCache = appContext.cacheDir.resolve(LEGACY_IMAGES), clock = clock)
    private val mealieSession = SessionStore(dataStore, cipher)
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
    val ai = Ai(aiSettings, web, { appLocales().firstOrNull() ?: Locale.getDefault() }, mealieImports::ai)

    val imports =
        RecipeImports(
            appContext,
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

    /** When the last backup was made, by hand or automatically, as every screen shows it. */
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
            onReplaced = database.mealie()::forgetAll,
        )
    val autoBackups = AutoBackups(appContext, dataStore, database, backups, backupLog)
    val documents: Documents = ContentDocuments(appContext.contentResolver)

    private val mutableDataGeneration = MutableStateFlow(0)

    /** Increments when all data is deleted so every screen restarts on the empty data. */
    val dataGeneration: StateFlow<Int> = mutableDataGeneration.asStateFlow()

    private val deleting = Mutex()

    private val mutableIsReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = mutableIsReady.asStateFlow()

    /** Migrates Aroma 1.1 data first; a failure does not block startup and is retried next launch. */
    private val start =
        scope.async {
            attempt { bringOverLegacy() }
            mutableIsReady.value = true
        }

    suspend fun ready() = start.await()

    init {
        // Sweep orphaned photos, such as replaced ones.
        scope.launch {
            ready()
            attempt { photos.keepOnly(recipes.photoIds()) }
        }
        // Sync must start on the migrated data.
        scope.launch {
            ready()
            mealieSync.start()
            mealieImports.start()
        }
    }

    /** Resources in the in-app language, which the app context does not follow before Android 13. */
    private fun words() = appContext.inAppLanguage().resources

    /**
     * Imports 1.1's Mealie cache and cancels its now obsolete background work.
     * The shopping lists chosen in the app and in widgets are remapped to their new ids.
     */
    private suspend fun bringOverLegacy() {
        val result = legacy.run() ?: return
        val work = WorkManager.getInstance(appContext)
        LEGACY_WORK.forEach(work::cancelUniqueWork)
        settings.settings
            .first()
            .lastShoppingList
            ?.let { result.lists[it] }
            ?.let { settings.setLastShoppingList(it) }
        attempt { moveChosenLists(appContext, result.lists) }
        attempt { legacy.copyPhotos(mealieSession.load()?.serverUrl) }
        attempt { Widgets.updateAll(appContext) }
    }

    /** Deletes all user data on the device; appearance and cooking settings and existing backups stay. */
    fun deleteAllData() {
        scope.launch {
            deleting.withLock {
                ready()
                // Disconnect first so no sync run mistakes the emptied database for deletions to push to Mealie.
                if (mealieConnection.session.value != null) attempt { mealieSync.disconnect(AfterDisconnect.RemoveData) }
                imports.cancelAll()
                reworks.forgetAll()
                timers.dismissAll()
                withContext(Dispatchers.IO) {
                    database.clearAllTables()
                    photos.clear()
                    forgetCameraPhotos(appContext)
                }
                settings.forgetData()
                aiSettings.forget()
                autoBackups.forget()
                backupLog.forget()
                ratingReminder.clear()
                SingletonImageLoader.get(appContext).memoryCache?.clear()
                // Import and timer notifications show recipe names.
                NotificationManagerCompat.from(appContext).cancelAll()
                mutableDataGeneration.update { it + 1 }
            }
        }
    }

    private companion object {
        const val PHOTOS = "photos"

        /** A server that answers at all connects within seconds, even on a slow mobile network. */
        const val CONNECT_SECONDS = 10L
        const val READ_SECONDS = 30L

        /** 1.1's image loader cache directory. */
        const val LEGACY_IMAGES = "images"

        /** Unique work names from 1.1, cancelled after migration. */
        val LEGACY_WORK = listOf("offline-recipes", "widget-refresh", "shopping-sync")

        /** Chrome's major version when there is no WebView to ask. */
        const val FALLBACK_CHROME = "143"
    }
}

/** Compares package names only; the installer then verifies the signing key. */
@Suppress("DEPRECATION") // The Int-flags overload still works; its replacement needs Android 13.
private fun Context.isAroma(apk: File): Boolean = packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName == packageName
