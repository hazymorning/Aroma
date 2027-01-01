package app.aroma.feature.settings

import android.os.Build
import app.aroma.BuildConfig
import app.aroma.data.ai.AiSettings
import app.aroma.data.backup.BackupLog
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.sync.ServerSync
import app.aroma.data.update.UpdateState
import app.aroma.data.update.Updates
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val updates: Updates,
    ai: AiSettings,
    backups: BackupLog,
    sync: ServerSync,
    recipes: RecipeRepository,
    private val deleteEverything: suspend () -> Unit,
    known: AppSettings?,
) : AromaViewModel<Nothing>() {
    private val start =
        SettingsUiState(
            app = known ?: AppSettings(),
            dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            version = BuildConfig.VERSION_NAME,
        )

    val state: StateFlow<SettingsUiState> =
        combine(
            combine(settings.settings, settings.language, recipes.count()) { app, language, count ->
                start.copy(app = app, recipeCount = count, language = language)
            },
            updates.state,
            ai.state,
            backups.status,
            sync.status,
        ) { state, update, ai, backup, sync -> state.copy(update = update, ai = ai, backup = backup, sync = sync) }
            .whileShown(start)

    fun changeSettings(change: (AppSettings) -> AppSettings) = change { settings.change(change) }

    fun setLanguage(language: AppLanguage) = change { settings.setLanguage(language) }

    fun deleteAllData() = change { deleteEverything() }

    fun checkForUpdates() = updates.checkNow()

    fun installUpdate(update: UpdateState.Available) = updates.install(update)
}
