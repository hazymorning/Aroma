package app.aroma.feature.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.BuildConfig
import app.aroma.core.format.MeasureSystem
import app.aroma.data.ai.AiSettings
import app.aroma.data.backup.AutoBackups
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.HomeSection
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.ThemeMode
import app.aroma.data.sync.ServerSync
import app.aroma.data.update.UpdateState
import app.aroma.data.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The settings; [deleteAllData] removes everything the user keeps in Aroma, as its row offers. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val updates: Updates,
    ai: AiSettings,
    backups: AutoBackups,
    sync: ServerSync,
    recipes: RecipeRepository,
    private val deleteAllData: () -> Unit,
) : ViewModel() {
    private val language = MutableStateFlow(settings.language)

    val state: StateFlow<SettingsUiState> =
        combine(settings.settings, language, updates.state, ai.state, combine(backups.state, sync.status, recipes.count(), ::Triple)) {
            app,
            lang,
            update,
            aiState,
            (backup, status, count),
            ->
            SettingsUiState(
                name = app.name,
                recipeCount = count,
                themeMode = app.themeMode,
                dynamicColor = app.dynamicColor,
                dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                homeSections = app.homeSections,
                language = lang,
                keepScreenOn = app.keepScreenOn,
                showNextStep = app.showNextStep,
                ingredientsInSteps = app.ingredientsInSteps,
                amountsInSteps = app.amountsInSteps,
                measures = app.measureSystem,
                offerShopping = app.offerShopping,
                version = BuildConfig.VERSION_NAME,
                update = update,
                checkUpdatesAtStart = app.checkUpdatesAtStart,
                ai = aiState,
                backup = backup,
                sync = status,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setName(name: String) = viewModelScope.launch { settings.setName(name) }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settings.setDynamicColor(enabled) }

    fun setHomeSection(section: HomeSection, shown: Boolean) = viewModelScope.launch { settings.setHomeSection(section, shown) }

    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settings.setKeepScreenOn(enabled) }

    fun setShowNextStep(shown: Boolean) = viewModelScope.launch { settings.setShowNextStep(shown) }

    fun setIngredientsInSteps(shown: IngredientsInSteps) = viewModelScope.launch { settings.setIngredientsInSteps(shown) }

    fun setAmountsInSteps(enabled: Boolean) = viewModelScope.launch { settings.setAmountsInSteps(enabled) }

    fun setMeasures(system: MeasureSystem) = viewModelScope.launch { settings.setMeasureSystem(system) }

    fun setCheckUpdatesAtStart(enabled: Boolean) = viewModelScope.launch { settings.setCheckUpdatesAtStart(enabled) }

    fun setOfferShopping(enabled: Boolean) = viewModelScope.launch { settings.setOfferShopping(enabled) }

    fun checkForUpdates() = updates.checkNow()

    fun installUpdate(update: UpdateState.Available) = updates.install(update)

    fun setLanguage(value: AppLanguage) {
        language.value = value
        viewModelScope.launch { settings.setLanguage(value) }
    }

    fun deleteAll() = deleteAllData()
}
