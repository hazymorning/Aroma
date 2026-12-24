package app.aroma.data.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.aroma.appContainer
import app.aroma.core.model.enumOrNull
import app.aroma.data.attempt
import app.aroma.data.local.AromaDatabase
import app.aroma.data.onError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

enum class BackupInterval(val days: Long) {
    Off(0),
    Daily(1),
    Weekly(7),
}

data class AutoBackupState(val folder: String? = null, val folderName: String? = null, val interval: BackupInterval = BackupInterval.Off)

interface BackupFolder {
    suspend fun name(): String?

    suspend fun files(): List<String>

    suspend fun write(name: String, write: suspend (OutputStream) -> Unit)

    suspend fun delete(name: String)
}

/**
 * Keeps the newest [KEEP] backups in a folder of the user's choice. With no data there is none, or it would push out one
 * that holds some.
 */
class AutoBackups(
    private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val backups: Backups,
    private val log: BackupLog,
    private val folderOf: (String) -> BackupFolder = { DocumentFolder(context.contentResolver, it.toUri()) },
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private object Keys {
        val folder = stringPreferencesKey("backup_folder")
        val folderName = stringPreferencesKey("backup_folder_name")
        val interval = stringPreferencesKey("backup_interval")
    }

    val state: Flow<AutoBackupState> =
        dataStore.data.map { prefs ->
            AutoBackupState(
                folder = prefs[Keys.folder],
                folderName = prefs[Keys.folderName],
                interval = enumOrNull<BackupInterval>(prefs[Keys.interval]) ?: BackupInterval.Off,
            )
        }

    suspend fun setFolder(folder: Uri) {
        context.contentResolver.takePersistableUriPermission(folder, ACCESS)
        val before = dataStore.data.first()[Keys.folder]
        val name = folderOf(folder.toString()).name()
        dataStore.edit {
            it[Keys.folder] = folder.toString()
            if (name != null) it[Keys.folderName] = name else it.remove(Keys.folderName)
        }
        log.clearFailure()
        before?.takeIf { it != folder.toString() }?.let(::release)
        schedule()
    }

    suspend fun setInterval(interval: BackupInterval) {
        dataStore.edit { it[Keys.interval] = interval.name }
        schedule()
    }

    suspend fun schedule() {
        val state = state.first()
        val work = WorkManager.getInstance(context)
        if (state.folder == null || state.interval == BackupInterval.Off) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request =
            PeriodicWorkRequestBuilder<AutoBackupWorker>(state.interval.days, TimeUnit.DAYS)
                .setConstraints(
                    Constraints
                        .Builder()
                        .setRequiresBatteryNotLow(true)
                        .setRequiresStorageNotLow(true)
                        .build(),
                ).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    suspend fun backUp(): Boolean {
        val folder = state.first().folder?.let(folderOf) ?: return true
        val now = clock.instant()
        return attempt {
            if (database.backup().isEmpty()) return true
            folder.write(PREFIX + Names.format(now.atZone(clock.zone)) + SUFFIX) { backups.export(it) }
        }.onSuccess { attempt { prune(folder) } }.onError { log.failed(now.toEpochMilli()) }.isSuccess
    }

    /** Backups made by hand and other files in the folder stay. What cannot be deleted goes with the next backup. */
    private suspend fun prune(folder: BackupFolder) =
        folder
            .files()
            .filter(Made::matches)
            .sortedDescending()
            .drop(KEEP)
            .forEach { folder.delete(it) }

    suspend fun forget() {
        val folder = state.first().folder
        dataStore.edit { prefs -> listOf(Keys.folder, Keys.folderName, Keys.interval).forEach { prefs.remove(it) } }
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        folder?.let(::release)
    }

    private fun release(folder: String) {
        runCatching { context.contentResolver.releasePersistableUriPermission(folder.toUri(), ACCESS) }
    }

    private companion object {
        const val WORK = "auto-backup"
        const val KEEP = 5
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val Names: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

        val Made = Regex(PREFIX + """\d{4}-\d{2}-\d{2}-\d{4}""" + Regex.escape(SUFFIX))
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        if (container.autoBackups.backUp()) {
            BackupNotifications.succeeded(applicationContext)
        } else {
            BackupNotifications.failed(applicationContext)
        }
        // If one fails, the next is soon enough: trying again at once would meet the same problem.
        return Result.success()
    }
}

private class DocumentFolder(private val resolver: ContentResolver, private val tree: Uri) : BackupFolder {
    private val document = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override suspend fun name(): String? =
        withContext(Dispatchers.IO) {
            resolver.query(document, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }

    override suspend fun files(): List<String> = children().map { it.second }

    override suspend fun write(name: String, write: suspend (OutputStream) -> Unit) {
        val file =
            withContext(Dispatchers.IO) { DocumentsContract.createDocument(resolver, document, BACKUP_TYPE, name) }
                ?: throw IOException("No room for $name")
        try {
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(file, "w")?.use { write(it) } ?: throw IOException("Cannot write $name")
            }
        } catch (error: Exception) {
            // A backup cut short is of no use.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, file) } }
            throw error
        }
    }

    override suspend fun delete(name: String) {
        val id = children().firstOrNull { it.second == name }?.first ?: return
        withContext(Dispatchers.IO) { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
    }

    private suspend fun children(): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            resolver
                .query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
                }.orEmpty()
        }
}

const val BACKUP_TYPE = "application/zip"

private const val PREFIX = "aroma-backup-"
private const val SUFFIX = ".zip"

fun backupName(today: LocalDate): String = PREFIX + today + SUFFIX
