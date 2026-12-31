package app.aroma.data.settings

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.canBeBought
import app.aroma.core.format.onOneLine
import app.aroma.core.model.Recipe
import app.aroma.core.model.Staple
import app.aroma.core.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

enum class ThemeMode { System, Light, Dark }

private const val PANTRY_SEPARATOR = "\n"
private const val MAX_NAME_LENGTH = 40

enum class AppLanguage(val tag: String?) { System(null), German("de"), English("en") }

enum class IngredientsInSteps { None, Used, All }

data class AppSettings(
    /** For Home's greeting. It leaves the phone only in a backup. */
    val name: String? = null,
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val keepScreenOn: Boolean = true,
    val showNextStep: Boolean = true,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val amountsInSteps: Boolean = false,
    val offerShopping: Boolean = true,
    val lastShoppingList: String? = null,
    val importWithAi: Boolean = true,
    val translateImports: Boolean = false,
    val checkUpdatesAtStart: Boolean = false,
    val measureSystem: MeasureSystem = MeasureSystem.AsWritten,
    val home: List<HomeBlock> = HomeLayout.DEFAULT,
    val staples: Set<Staple> = Staple.DEFAULT,
    /** What was at hand on [pantryDay]. */
    val pantry: List<String> = emptyList(),
    val pantryDay: LocalDate? = null,
) {
    fun pantrySince(day: LocalDate): List<String> = if (pantryDay != null && pantryDay >= day) pantry else emptyList()
}

class SettingsRepository(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        val name = stringPreferencesKey("name")
        val theme = stringPreferencesKey("theme")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val showNextStep = booleanPreferencesKey("show_next_step")
        val ingredientsInSteps = stringPreferencesKey("ingredients_in_steps_shown")

        /** Before Aroma 1.0. */
        val allIngredientsInSteps = booleanPreferencesKey("ingredients_in_steps")
        val amountsInSteps = booleanPreferencesKey("amounts_in_steps")
        val offerShopping = booleanPreferencesKey("offer_shopping")
        val lastShoppingList = stringPreferencesKey("last_shopping_list")
        val importWithAi = booleanPreferencesKey("import_with_ai")
        val translateImports = booleanPreferencesKey("translate_imports")
        val checkUpdatesAtStart = booleanPreferencesKey("check_updates_at_start")
        val measureSystem = stringPreferencesKey("measure_system")

        /** Up to Aroma 1.0. */
        val shownHomeSections = stringSetPreferencesKey("home_sections")

        /** Up to Aroma 1.5. */
        val hiddenHomeSections = stringSetPreferencesKey("home_sections_hidden")
        val home = stringPreferencesKey("home_layout")
        val staples = stringSetPreferencesKey("staples")
        val pantry = stringPreferencesKey("pantry")
        val pantryDay = stringPreferencesKey("pantry_day")
        val language = stringPreferencesKey("language")
        val begun = booleanPreferencesKey("begun")
    }

    val settings: Flow<AppSettings> = dataStore.data.map(::read)

    private fun read(prefs: Preferences) =
        AppSettings(
            name = prefs[Keys.name],
            themeMode = enumOrNull<ThemeMode>(prefs[Keys.theme]) ?: ThemeMode.System,
            dynamicColor = prefs[Keys.dynamicColor] ?: false,
            keepScreenOn = prefs[Keys.keepScreenOn] ?: true,
            showNextStep = prefs[Keys.showNextStep] ?: true,
            ingredientsInSteps =
                enumOrNull<IngredientsInSteps>(prefs[Keys.ingredientsInSteps])
                    ?: if (prefs[Keys.allIngredientsInSteps] == true) IngredientsInSteps.All else IngredientsInSteps.Used,
            amountsInSteps = prefs[Keys.amountsInSteps] ?: false,
            offerShopping = prefs[Keys.offerShopping] ?: true,
            lastShoppingList = prefs[Keys.lastShoppingList],
            importWithAi = prefs[Keys.importWithAi] ?: true,
            translateImports = prefs[Keys.translateImports] ?: false,
            checkUpdatesAtStart = prefs[Keys.checkUpdatesAtStart] ?: false,
            measureSystem = enumOrNull<MeasureSystem>(prefs[Keys.measureSystem]) ?: MeasureSystem.AsWritten,
            home =
                prefs[Keys.home]?.let(HomeLayout::read)
                    ?: HomeLayout.legacy(prefs[Keys.hiddenHomeSections], prefs[Keys.shownHomeSections]),
            staples = prefs[Keys.staples]?.mapNotNullTo(mutableSetOf()) { enumOrNull<Staple>(it) } ?: Staple.DEFAULT,
            pantry = prefs[Keys.pantry]?.split(PANTRY_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty(),
            pantryDay = prefs[Keys.pantryDay]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )

    /** What was never changed keeps following the default. */
    suspend fun change(change: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val before = read(prefs)
            val after = change(before)

            fun <T> store(key: Preferences.Key<T>, value: (AppSettings) -> T?) {
                val changed = value(after)
                if (changed == value(before)) return
                if (changed == null) prefs.remove(key) else prefs[key] = changed
            }
            store(Keys.name) { it.name?.let(::nameOf) }
            store(Keys.theme) { it.themeMode.name }
            store(Keys.dynamicColor) { it.dynamicColor }
            store(Keys.keepScreenOn) { it.keepScreenOn }
            store(Keys.showNextStep) { it.showNextStep }
            store(Keys.ingredientsInSteps) { it.ingredientsInSteps.name }
            store(Keys.amountsInSteps) { it.amountsInSteps }
            store(Keys.offerShopping) { it.offerShopping }
            store(Keys.lastShoppingList) { it.lastShoppingList }
            store(Keys.importWithAi) { it.importWithAi }
            store(Keys.translateImports) { it.translateImports }
            store(Keys.checkUpdatesAtStart) { it.checkUpdatesAtStart }
            store(Keys.measureSystem) { it.measureSystem.name }
            store(Keys.home) { HomeLayout.write(it.home) }
            if (Keys.home in prefs) {
                prefs -= Keys.hiddenHomeSections
                prefs -= Keys.shownHomeSections
            }
            store(Keys.staples) { app -> app.staples.mapTo(mutableSetOf()) { it.name } }
            store(Keys.pantry) { app -> app.pantry.joinToString(PANTRY_SEPARATOR).ifEmpty { null } }
            store(Keys.pantryDay) { it.pantryDay?.toString() }
        }
    }

    private fun nameOf(text: String): String? = text.onOneLine().take(MAX_NAME_LENGTH).ifEmpty { null }

    /** Whether the ingredients of a recipe just planned are offered for a shopping list. */
    suspend fun offersToBuy(recipe: Recipe?): Boolean =
        settings.first().offerShopping && recipe?.ingredients.orEmpty().any { it.canBeBought }

    suspend fun changeHome(change: (List<HomeBlock>) -> List<HomeBlock>) = change { it.copy(home = change(it.home)) }

    suspend fun changePantry(since: LocalDate, change: (List<String>) -> List<String>) =
        change { app ->
            val foods = change(app.pantrySince(since))
            app.copy(pantry = foods, pantryDay = LocalDate.now().takeIf { foods.isNotEmpty() })
        }

    /**
     * Appearance and cooking preferences stay. Home loses the sections of cookbooks, categories and tags, and the others
     * forget their lists and recipes. Lists of its own stay, empty.
     */
    suspend fun forgetData() =
        change { app ->
            val home = app.home.filterNot { it.kind.sourced }.map { it.copy(source = null, arranged = emptyList()) }
            app.copy(name = null, lastShoppingList = null, pantry = emptyList(), pantryDay = null, home = home)
        }

    /** Whether the welcome was left once, or never needed. */
    suspend fun hasBegun(): Boolean = dataStore.data.first()[Keys.begun] == true

    suspend fun begin() {
        dataStore.edit { it[Keys.begun] = true }
    }

    val language: Flow<AppLanguage> =
        dataStore.data.map { prefs ->
            val tags = prefs[Keys.language].orEmpty()
            AppLanguage.entries.firstOrNull { it.tag != null && tags.startsWith(it.tag) } ?: AppLanguage.System
        }

    suspend fun setLanguage(language: AppLanguage) {
        withContext(Dispatchers.Main.immediate) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
        }
        keepLanguage()
    }

    /** The phone's settings can change the language too, so each start of the app looks which one it is. */
    suspend fun keepLanguage() {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        dataStore.edit { if (tags.isEmpty()) it.remove(Keys.language) else it[Keys.language] = tags }
    }

    fun restoreLanguage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || !AppCompatDelegate.getApplicationLocales().isEmpty) return
        val tags = runBlocking { dataStore.data.first()[Keys.language] } ?: return
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags))
    }
}

fun Context.inAppLanguage(): Context {
    val locales = AppCompatDelegate.getApplicationLocales()
    if (locales.isEmpty || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return this
    val configuration = Configuration(resources.configuration).apply { setLocales(LocaleList.forLanguageTags(locales.toLanguageTags())) }
    return createConfigurationContext(configuration)
}

fun appLocales(): List<Locale> {
    val chosen = AppCompatDelegate.getApplicationLocales()
    val locales = if (chosen.isEmpty) LocaleListCompat.getAdjustedDefault() else chosen
    return (0 until locales.size()).mapNotNull { locales[it] }
}
