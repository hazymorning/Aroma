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
import app.aroma.data.ai.Ai
import app.aroma.data.ai.AiSettings
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackups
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
 * Creates and holds the app's long-lived objects. A test's app replaces what only a phone has: the
 * Keystore behind [cipher], the file behind [database] and the internet behind [web]; and the
 * [clock] the data is kept by, so what a test makes one after another is apart in time.
 *
 * [web] is for what the user asks of the web: the pages they import, the AI and the update check. A
 * page that answers at all opens a connection within seconds, even over a slow mobile network.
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

    // A file that cannot be read any more starts over empty rather than crashing every start.
    private val dataStore =
        PreferenceDataStoreFactory.create(corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }) {
            appContext.preferencesDataStoreFile("aroma")
        }

    val settings = SettingsRepository(dataStore)

    /** The settings, held from the start, so the first frame already has the right theme; null until read. */
    val appSettings: StateFlow<AppSettings?> = settings.settings.stateIn(scope, SharingStarted.Eagerly, null)
    val ratingReminder = RatingReminder(dataStore)

    /** How Aroma names itself to a platform whose embed shows a post only to apps, not to browsers. */
    private val appUserAgent = "Aroma/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"

    // Photos of Mealie's recipes come from Mealie when they are first shown.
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

    /** The phone's own browser, as social media platforms show link previews to browsers. */
    private val browserUserAgent by lazy {
        try {
            WebSettings.getDefaultUserAgent(appContext)
        } catch (_: RuntimeException) {
            // No web view installed, or one being updated.
            System.getProperty("http.agent").orEmpty()
        }
    }

    private val legacy = MealieLegacyImport(database, photos, imageCache = appContext.cacheDir.resolve(LEGACY_IMAGES), clock = clock)
    private val mealieSession = SessionStore(dataStore, cipher)
    private val mealieClients: MealieClientFactory = MealieClientFactory(appUserAgent) { mealieConnection.credentials() }
    private val mealieConnection: MealieConnection = MealieConnection(mealieSession, mealieClients, deviceName = Build.MODEL)

    /** The words the sync writes into Mealie and into recipes it keeps apart, in the app's language. */
    private val syncWords =
        object : SyncWords {
            override fun duration(seconds: Int): String = words().formatDuration(seconds).replace(NARROW_SPACE, ' ')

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

    /** The sync with the user's Mealie, where one is connected. */
    val mealieSync: MealieSync = MealieSync(appContext, mealieConnection, dataStore, database, recipes, photos, { syncWords }, scope, clock)

    /** The recipes Mealie reads for the phone, with its own importer and its AI. */
    private val mealieImports: MealieImports =
        MealieImports(mealieConnection, mealieSync, dataStore, database, recipes, photos, { syncWords }, scope, clock)

    /** The server the phone keeps in step with, as the screens see it. */
    val sync: ServerSync get() = mealieSync

    /** What the server the phone keeps in step with reads for it. */
    val serverImports: ServerImports get() = mealieImports

    /** The AI the user set up, and its key, kept apart from the data. */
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

    val backups =
        Backups(database, recipes, photos, settings, aiSettings, BuildConfig.VERSION_NAME, clock, onReplaced = database.mealie()::forgetAll)
    val autoBackups = AutoBackups(appContext, dataStore, database, backups)
    val documents: Documents = ContentDocuments(appContext.contentResolver)

    private val generation = MutableStateFlow(0)

    /** Counts up as all data is deleted, so every screen starts over on the empty data. */
    val dataGeneration: StateFlow<Int> = generation.asStateFlow()

    private val deleting = Mutex()

    private val readiness = MutableStateFlow(false)

    /** Whether the data can be read; see [ready]. */
    val isReady: StateFlow<Boolean> = readiness.asStateFlow()

    /**
     * What must be done before the data is read: bringing over what Aroma 1.1 kept, once, after the
     * update. Should it fail, the app starts on what there is, and it is tried again at the next start.
     */
    private val start =
        scope.async {
            attempt { bringOverLegacy() }
            readiness.value = true
        }

    /** Waits until the data can be read. */
    suspend fun ready() = start.await()

    init {
        // Photos no recipe shows any more, as when one was replaced, go once the data is ready.
        scope.launch {
            ready()
            attempt { photos.keepOnly(recipes.photoIds()) }
        }
        // Keeping in step with Mealie starts on the data as it is after the update from 1.1.
        scope.launch {
            ready()
            mealieSync.start()
            mealieImports.start()
        }
    }

    /** The app's words, in the language chosen in it. */
    private fun words() = appContext.inAppLanguage().resources

    /**
     * Brings 1.1's copy of Mealie into the phone's data. Where it does, 1.1's background work goes:
     * there are no offline copies to refresh and no changes to send any more. The shopping list open
     * in the app, and the one each widget shows, are the same lists under their new ids.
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

    /**
     * Deletes everything Aroma keeps on the phone: recipes and their photos, cookbooks, plans and lists,
     * what is at hand, imports and their photos, timers, the AI and its key, backing up by itself, the
     * rating reminder, notifications and the images in memory. How the app looks and cooks stays as it
     * is set; the backups made stay where they are.
     */
    fun deleteAllData() {
        scope.launch { deleteAll() }
    }

    private suspend fun deleteAll() =
        deleting.withLock {
            ready()
            // Disconnected first: Mealie's data stays in Mealie, and no run takes the phone's empty data for removals to send.
            if (mealieConnection.session.value != null) attempt { mealieSync.disconnect(AfterDisconnect.KeepData) }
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
            ratingReminder.clear()
            SingletonImageLoader.get(appContext).memoryCache?.clear()
            // Import results and finished timers name the recipes.
            NotificationManagerCompat.from(appContext).cancelAll()
            generation.update { it + 1 }
        }

    private companion object {
        const val PHOTOS = "photos"
        const val CONNECT_SECONDS = 10L
        const val READ_SECONDS = 30L

        /** Where 1.1's image loader kept the photos it had shown. */
        const val LEGACY_IMAGES = "images"

        /** 1.1's background work: offline copies of the recipes, the widgets' refresh and sending shopping changes. */
        val LEGACY_WORK = listOf("offline-recipes", "widget-refresh", "shopping-sync")

        /** The narrow space between a number and its unit, which a time written into Mealie does without. */
        const val NARROW_SPACE = '\u202F'
    }
}

/** Whether [apk] is this app; Android's installer then checks that it carries the same signing key. */
@Suppress("DEPRECATION") // The flags as an Int still work; the replacement needs Android 13.
private fun Context.isAroma(apk: File): Boolean = packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName == packageName
