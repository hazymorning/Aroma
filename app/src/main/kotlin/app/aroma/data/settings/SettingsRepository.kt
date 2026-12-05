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
import app.aroma.core.model.Staple
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.Locale

enum class ThemeMode { System, Light, Dark }

/** What parts the foods kept as at hand; no food's name holds a line break. */
private const val PANTRY_SEPARATOR = "\n"

/** As long as a name for a greeting gets; a longer one is a mistake, not a name. */
private const val MAX_NAME_LENGTH = 40

private val Spaces = Regex("""\s+""")

enum class AppLanguage(val tag: String?) { System(null), German("de"), English("en") }

/** Which ingredients a step shows in cook mode and on the recipe page: none, those it uses, or all to tick off. */
enum class IngredientsInSteps { None, Used, All }

data class AppSettings(
    /** The name Home greets the user by; it stays on the phone and in its backups. */
    val name: String? = null,
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val keepScreenOn: Boolean = true,
    /** Whether cooking mode shows the next step under the current one. */
    val showNextStep: Boolean = true,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val amountsInSteps: Boolean = false,
    /** Whether planning a dish goes on to offer its ingredients for the shopping list. */
    val offerShopping: Boolean = true,
    val lastShoppingList: String? = null,
    val importWithAi: Boolean = true,
    val translateImports: Boolean = false,
    val checkUpdatesAtStart: Boolean = false,
    val measureSystem: MeasureSystem = MeasureSystem.AsWritten,
    val homeSections: Set<HomeSection> = HomeSection.SHOWN_BY_DEFAULT,
    /** What always counts as there when the pantry holds what is at hand against the recipes. */
    val staples: Set<Staple> = Staple.DEFAULT,
    /** What the user said they have at hand, and on which day: it holds until that day ends. */
    val pantry: List<String> = emptyList(),
    val pantryDay: LocalDate? = null,
) {
    /** What the user said they have at hand on [today], in the order they said it. */
    fun pantryOn(today: LocalDate): List<String> = if (pantryDay == today) pantry else emptyList()
}

/**
 * What Home can show, in its order. The shopping list is left out until someone asks for it. A new section
 * shows for everyone, as the settings keep what is hidden, not what is shown.
 */
enum class HomeSection {
    Today,
    Week,
    Shopping,
    Pantry,
    Ideas,
    Quick,
    Newest,
    ;

    companion object {
        val HIDDEN_BY_DEFAULT: Set<HomeSection> = setOf(Shopping)
        val SHOWN_BY_DEFAULT: Set<HomeSection> = entries.toSet() - HIDDEN_BY_DEFAULT

        /** The sections there were while the settings kept the ones shown, up to Aroma 1.0. */
        val FIRST: Set<HomeSection> = setOf(Today, Week, Shopping, Ideas, Quick, Newest)
    }
}

class SettingsRepository(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        val name = stringPreferencesKey("name")
        val theme = stringPreferencesKey("theme")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val showNextStep = booleanPreferencesKey("show_next_step")
        val ingredientsInSteps = stringPreferencesKey("ingredients_in_steps_shown")

        /** The switch that showed all ingredients under every step, before there was a choice. */
        val allIngredientsInSteps = booleanPreferencesKey("ingredients_in_steps")
        val amountsInSteps = booleanPreferencesKey("amounts_in_steps")
        val offerShopping = booleanPreferencesKey("offer_shopping")
        val lastShoppingList = stringPreferencesKey("last_shopping_list")
        val importWithAi = booleanPreferencesKey("import_with_ai")
        val translateImports = booleanPreferencesKey("translate_imports")
        val checkUpdatesAtStart = booleanPreferencesKey("check_updates_at_start")
        val measureSystem = stringPreferencesKey("measure_system")

        /** The sections shown, as kept up to Aroma 1.0; what is hidden is kept since. */
        val shownHomeSections = stringSetPreferencesKey("home_sections")
        val hiddenHomeSections = stringSetPreferencesKey("home_sections_hidden")
        val staples = stringSetPreferencesKey("staples")
        val pantry = stringPreferencesKey("pantry")
        val pantryDay = stringPreferencesKey("pantry_day")

        /** The language chosen here, kept for [restoreLanguage]. */
        val language = stringPreferencesKey("language")
    }

    val settings: Flow<AppSettings> =
        dataStore.data.map { prefs ->
            AppSettings(
                name = prefs[Keys.name],
                themeMode = prefs[Keys.theme]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.System,
                dynamicColor = prefs[Keys.dynamicColor] ?: false,
                keepScreenOn = prefs[Keys.keepScreenOn] ?: true,
                showNextStep = prefs[Keys.showNextStep] ?: true,
                ingredientsInSteps =
                    IngredientsInSteps.entries.firstOrNull { it.name == prefs[Keys.ingredientsInSteps] }
                        ?: if (prefs[Keys.allIngredientsInSteps] == true) IngredientsInSteps.All else IngredientsInSteps.Used,
                amountsInSteps = prefs[Keys.amountsInSteps] ?: false,
                offerShopping = prefs[Keys.offerShopping] ?: true,
                lastShoppingList = prefs[Keys.lastShoppingList],
                importWithAi = prefs[Keys.importWithAi] ?: true,
                translateImports = prefs[Keys.translateImports] ?: false,
                checkUpdatesAtStart = prefs[Keys.checkUpdatesAtStart] ?: false,
                measureSystem = MeasureSystem.entries.firstOrNull { it.name == prefs[Keys.measureSystem] } ?: MeasureSystem.AsWritten,
                homeSections = homeSections(prefs),
                staples =
                    prefs[Keys.staples]?.mapNotNullTo(mutableSetOf()) { name -> Staple.entries.firstOrNull { it.name == name } }
                        ?: Staple.DEFAULT,
                pantry = prefs[Keys.pantry]?.split(PANTRY_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty(),
                pantryDay = prefs[Keys.pantryDay]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            )
        }

    /** Keeps [name] on one line; a blank one forgets it. */
    suspend fun setName(name: String) =
        dataStore.edit { prefs ->
            val kept = name.replace(Spaces, " ").trim().take(MAX_NAME_LENGTH)
            if (kept.isEmpty()) prefs.remove(Keys.name) else prefs[Keys.name] = kept
        }

    suspend fun setThemeMode(mode: ThemeMode) = dataStore.edit { it[Keys.theme] = mode.name }

    suspend fun setDynamicColor(enabled: Boolean) = dataStore.edit { it[Keys.dynamicColor] = enabled }

    suspend fun setKeepScreenOn(enabled: Boolean) = dataStore.edit { it[Keys.keepScreenOn] = enabled }

    suspend fun setShowNextStep(shown: Boolean) = dataStore.edit { it[Keys.showNextStep] = shown }

    suspend fun setIngredientsInSteps(shown: IngredientsInSteps) = dataStore.edit { it[Keys.ingredientsInSteps] = shown.name }

    suspend fun setAmountsInSteps(enabled: Boolean) = dataStore.edit { it[Keys.amountsInSteps] = enabled }

    suspend fun setOfferShopping(enabled: Boolean) = dataStore.edit { it[Keys.offerShopping] = enabled }

    suspend fun setCheckUpdatesAtStart(enabled: Boolean) = dataStore.edit { it[Keys.checkUpdatesAtStart] = enabled }

    suspend fun setMeasureSystem(system: MeasureSystem) = dataStore.edit { it[Keys.measureSystem] = system.name }

    suspend fun setHomeSection(section: HomeSection, shown: Boolean) =
        dataStore.edit { prefs ->
            val sections = homeSections(prefs).let { if (shown) it + section else it - section }
            prefs[Keys.hiddenHomeSections] = (HomeSection.entries - sections).mapTo(mutableSetOf()) { it.name }
            prefs.remove(Keys.shownHomeSections)
        }

    /**
     * The sections Home shows: all but the hidden ones. Where the shown ones are kept, as up to Aroma 1.0, those
     * of then that were not shown are the hidden ones, so a section added since shows.
     */
    private fun homeSections(prefs: Preferences): Set<HomeSection> {
        fun Set<String>.sections() = mapNotNullTo(mutableSetOf()) { name -> HomeSection.entries.firstOrNull { it.name == name } }
        val hidden =
            prefs[Keys.hiddenHomeSections]?.sections()
                ?: prefs[Keys.shownHomeSections]?.sections()?.let { shown -> HomeSection.FIRST - shown }
                ?: HomeSection.HIDDEN_BY_DEFAULT
        return HomeSection.entries.toSet() - hidden
    }

    suspend fun setStaples(staples: Set<Staple>) =
        dataStore.edit { prefs -> prefs[Keys.staples] = staples.mapTo(mutableSetOf()) { it.name } }

    /** Keeps what the user has at hand [today]; nothing to keep forgets it. */
    suspend fun setPantry(picks: List<String>, today: LocalDate) =
        dataStore.edit { prefs ->
            if (picks.isEmpty()) {
                prefs.remove(Keys.pantry)
                prefs.remove(Keys.pantryDay)
            } else {
                prefs[Keys.pantry] = picks.joinToString(PANTRY_SEPARATOR)
                prefs[Keys.pantryDay] = today.toString()
            }
        }

    /** Forgets what belonged to the data that was deleted, the name too; look and feel, and the way of cooking, stay as they are. */
    suspend fun forgetData() =
        dataStore.edit {
            it.remove(Keys.name)
            it.remove(Keys.lastShoppingList)
            it.remove(Keys.pantry)
            it.remove(Keys.pantryDay)
        }

    suspend fun setImportWithAi(enabled: Boolean) = dataStore.edit { it[Keys.importWithAi] = enabled }

    suspend fun setTranslateImports(enabled: Boolean) = dataStore.edit { it[Keys.translateImports] = enabled }

    suspend fun setLastShoppingList(id: String?) =
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.lastShoppingList) else prefs[Keys.lastShoppingList] = id
        }

    /** The app language is stored by AppCompat so it also applies before the first screen is drawn. */
    val language: AppLanguage
        get() {
            val tag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            return AppLanguage.entries.firstOrNull { it.tag != null && tag.startsWith(it.tag) } ?: AppLanguage.System
        }

    suspend fun setLanguage(language: AppLanguage) {
        val locales = language.tag?.let { LocaleListCompat.forLanguageTags(it) } ?: LocaleListCompat.getEmptyLocaleList()
        AppCompatDelegate.setApplicationLocales(locales)
        keepLanguage()
    }

    /**
     * Below Android 13, AppCompat reads the language chosen here from its storage only as a screen opens,
     * so widgets, workers and timer alarms, which often run without one, would speak the system's. Aroma
     * keeps the choice too, as it is made and as a screen opens, and hands it to AppCompat at start.
     */
    suspend fun keepLanguage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        dataStore.edit { if (tags.isEmpty()) it.remove(Keys.language) else it[Keys.language] = tags }
    }

    /** See [keepLanguage]. Read at once, as a widget or a timer's notification may be drawn right after. */
    fun restoreLanguage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || !AppCompatDelegate.getApplicationLocales().isEmpty) return
        val tags = runBlocking { dataStore.data.first()[Keys.language] } ?: return
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags))
    }
}

/**
 * This context in the language chosen in Aroma's settings. Before Android 13 only screens follow
 * that choice by themselves; notifications, built from the app's context, need this.
 */
fun Context.inAppLanguage(): Context {
    val locales = AppCompatDelegate.getApplicationLocales()
    if (locales.isEmpty || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return this
    val configuration = Configuration(resources.configuration).apply { setLocales(LocaleList.forLanguageTags(locales.toLanguageTags())) }
    return createConfigurationContext(configuration)
}

/** The languages chosen for Aroma in its settings, or else the system's, in the order they are preferred. */
fun appLocales(): List<Locale> {
    val chosen = AppCompatDelegate.getApplicationLocales()
    val locales = if (chosen.isEmpty) LocaleListCompat.getAdjustedDefault() else chosen
    return (0 until locales.size()).mapNotNull { locales[it] }
}
