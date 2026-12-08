package app.aroma.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.BackupStatus
import app.aroma.data.backup.Backups
import app.aroma.data.backup.Documents
import app.aroma.data.backup.RestoreMode
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface BackupWork {
    data class Exporting(val done: Int, val total: Int) : BackupWork

    data object Restoring : BackupWork
}

data class BackupUiState(
    /** The last backup, by hand or automatic, as the settings show it too. */
    val status: BackupStatus = BackupStatus(),
    val auto: AutoBackupState = AutoBackupState(),
    val work: BackupWork? = null,
    /** The picked backup, awaiting the user's choice of [RestoreMode]. */
    val preview: BackupPreview? = null,
)

/** One-off results of manual backup and restore. */
sealed interface BackupEvent {
    data class Exported(val recipes: Int) : BackupEvent

    data object Restored : BackupEvent

    data class Failed(val error: AromaError) : BackupEvent
}

/** Manual export, restore after a preview, and auto-backup settings; runs one job at a time. */
class BackupViewModel(
    private val backups: Backups,
    private val autoBackups: AutoBackups,
    log: BackupLog,
    private val documents: Documents,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val work = MutableStateFlow<BackupWork?>(null)
    private val preview = MutableStateFlow<Pair<Uri, BackupPreview>?>(null)
    private var running: Job? = null

    val state: StateFlow<BackupUiState> =
        combine(log.status, autoBackups.state, work, preview) { status, auto, work, preview ->
            BackupUiState(status, auto, work, preview?.second)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    private val outbox = Channel<BackupEvent>(Channel.BUFFERED)
    val events: Flow<BackupEvent> = outbox.receiveAsFlow()

    fun export(uri: Uri) =
        once {
            work.value = BackupWork.Exporting(0, 0)
            files { write(uri) }
                .onSuccess { outbox.send(BackupEvent.Exported(it)) }
                .onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }

    /** Deletes a partly written file, e.g. after a full disk or leaving the screen. */
    private suspend fun write(uri: Uri): Int =
        withContext(Dispatchers.IO) {
            var written = false
            try {
                documents
                    .write(uri)
                    .use { out -> backups.export(out) { done, total -> work.value = BackupWork.Exporting(done, total) } }
                    .also { written = true }
            } finally {
                if (!written) withContext(NonCancellable) { runCatching { documents.delete(uri) } }
            }
        }

    /** Reads a preview so the user can choose how to restore. */
    fun pick(uri: Uri) =
        once {
            work.value = BackupWork.Restoring
            files { backups.preview { documents.read(uri) } }
                .onSuccess { preview.value = uri to it }
                .onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }

    /** Restores the backup previewed by [pick]. */
    fun restore(mode: RestoreMode) {
        val (uri, _) = preview.value ?: return
        preview.value = null
        once {
            work.value = BackupWork.Restoring
            files { backups.restore({ documents.read(uri) }, mode) }
                .onSuccess { language ->
                    // setApplicationLocales must run on the main thread, which viewModelScope uses.
                    language?.let { settings.setLanguage(it) }
                    outbox.send(BackupEvent.Restored)
                }.onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }
    }

    fun dismissPreview() = preview.update { null }

    fun setFolder(uri: Uri) =
        viewModelScope.launch {
            attempt { autoBackups.setFolder(uri) }.onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }

    fun setInterval(interval: BackupInterval) = viewModelScope.launch { autoBackups.setInterval(interval) }

    /** Reports I/O errors as [AromaError.FileFailed] rather than as a failed connection. */
    private suspend fun <T> files(block: suspend () -> T): Result<T> =
        attempt {
            try {
                block()
            } catch (error: IOException) {
                throw AromaError.FileFailed(error)
            }
        }

    /** Ignored while another job runs; clears [work] when [block] ends. */
    private fun once(block: suspend () -> Unit) {
        if (running?.isActive == true) return
        running =
            viewModelScope.launch {
                try {
                    block()
                } finally {
                    work.value = null
                }
            }
    }
}
