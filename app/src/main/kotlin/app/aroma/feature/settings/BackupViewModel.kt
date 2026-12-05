package app.aroma.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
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

/** Work on a backup under way: a backup being written, [done] recipes of [total], or one being restored. */
sealed interface BackupWork {
    data class Exporting(val done: Int, val total: Int) : BackupWork

    data object Restoring : BackupWork
}

data class BackupUiState(
    val auto: AutoBackupState = AutoBackupState(),
    val work: BackupWork? = null,
    /** A backup the user picked, to restore once they chose how. */
    val preview: BackupPreview? = null,
)

/** How a backup by hand ended, told once. */
sealed interface BackupEvent {
    data class Exported(val recipes: Int) : BackupEvent

    data object Restored : BackupEvent

    data class Failed(val error: AromaError) : BackupEvent
}

/**
 * The backup's settings: backing up by hand into a file the user picks, restoring from one after a
 * look at it, and backing up by itself into a folder. One piece of work at a time.
 */
class BackupViewModel(
    private val backups: Backups,
    private val autoBackups: AutoBackups,
    private val documents: Documents,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val work = MutableStateFlow<BackupWork?>(null)
    private val preview = MutableStateFlow<Pair<Uri, BackupPreview>?>(null)
    private var running: Job? = null

    val state: StateFlow<BackupUiState> =
        combine(autoBackups.state, work, preview) { auto, work, preview -> BackupUiState(auto, work, preview?.second) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    private val outbox = Channel<BackupEvent>(Channel.BUFFERED)
    val events: Flow<BackupEvent> = outbox.receiveAsFlow()

    /** Writes a backup into the file [uri] the user picked. */
    fun export(uri: Uri) =
        once {
            work.value = BackupWork.Exporting(0, 0)
            files { write(uri) }
                .onSuccess { outbox.send(BackupEvent.Exported(it)) }
                .onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }

    /** Writes the backup into [uri]; a file not written whole, as on a full disk or by leaving the page, is removed again. */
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

    /** Takes a look at the backup in the file [uri] the user picked, before it is restored. */
    fun pick(uri: Uri) =
        once {
            work.value = BackupWork.Restoring
            files { backups.preview { documents.read(uri) } }
                .onSuccess { preview.value = uri to it }
                .onFailure { outbox.send(BackupEvent.Failed(it.toAromaError())) }
        }

    /** Restores the backup looked at as [mode] says. */
    fun restore(mode: RestoreMode) {
        val (uri, _) = preview.value ?: return
        preview.value = null
        once {
            work.value = BackupWork.Restoring
            files { backups.restore({ documents.read(uri) }, mode) }
                .onSuccess { language ->
                    // Android sets the language of the app from its main thread only, which is this one.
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

    /** [block], a file that cannot be read or written told as that, not as a connection that failed. */
    private suspend fun <T> files(block: suspend () -> T): Result<T> =
        attempt {
            try {
                block()
            } catch (error: IOException) {
                throw AromaError.FileFailed(error)
            }
        }

    /** Runs [block] unless other work is under way, and marks the work done when it ends. */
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
