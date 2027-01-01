package app.aroma.feature.settings

import android.net.Uri
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.backup.AutoBackups
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.BackupStatus
import app.aroma.data.backup.Backups
import app.aroma.data.backup.Documents
import app.aroma.data.backup.RestoreMode
import app.aroma.data.toFileError
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface BackupWork {
    data class Exporting(val done: Int = 0, val total: Int = 0) : BackupWork

    data object Restoring : BackupWork
}

data class BackupUiState(
    val status: BackupStatus = BackupStatus(),
    val auto: AutoBackupState = AutoBackupState(),
    val work: BackupWork? = null,
    /** The backup picked, until the cook chooses how to restore it. */
    val preview: BackupPreview? = null,
)

sealed interface BackupEvent {
    data class Exported(val recipes: Int) : BackupEvent

    data object Restored : BackupEvent
}

class BackupViewModel(
    private val backups: Backups,
    private val autoBackups: AutoBackups,
    log: BackupLog,
    private val documents: Documents,
) : AromaViewModel<BackupEvent>() {
    private val work = MutableStateFlow<BackupWork?>(null)
    private val picked = MutableStateFlow<Pair<Uri, BackupPreview>?>(null)

    val state: StateFlow<BackupUiState> =
        combine(log.status, autoBackups.state, work, picked) { status, auto, work, picked ->
            BackupUiState(status, auto, work, picked?.second)
        }.whileShown(BackupUiState())

    fun export(uri: Uri) = start(BackupWork.Exporting()) { send(BackupEvent.Exported(write(uri))) }

    /** Deletes a file written only in part, as when the storage is full or the page is left. */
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

    fun pick(uri: Uri) = start(BackupWork.Restoring) { picked.value = uri to backups.preview { documents.read(uri) } }

    fun restore(mode: RestoreMode) {
        val (uri, _) = picked.value ?: return
        picked.value = null
        start(BackupWork.Restoring) {
            backups.restore({ documents.read(uri) }, mode)
            send(BackupEvent.Restored)
        }
    }

    fun dismissPreview() {
        picked.value = null
    }

    fun setFolder(uri: Uri) = change { autoBackups.setFolder(uri) }

    fun setInterval(interval: BackupInterval) = change { autoBackups.setInterval(interval) }

    /** One at a time: a second is ignored until the first is done. */
    private fun start(kind: BackupWork, block: suspend () -> Unit) {
        if (!work.compareAndSet(null, kind)) return
        change {
            try {
                block()
            } catch (error: IOException) {
                throw error.toFileError()
            } finally {
                work.value = null
            }
        }
    }
}
