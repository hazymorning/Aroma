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
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.aroma.AromaApplication
import app.aroma.data.local.AromaDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

enum class BackupInterval(val days: Long) {
    Off(0),
    Daily(1),
    Weekly(7),
}

/** Automatic backup settings; [failed] means the latest attempt failed. */
data class AutoBackupState(
    val folder: String? = null,
    val folderName: String? = null,
    val interval: BackupInterval = BackupInterval.Off,
    val lastBackup: Instant? = null,
    val failed: Boolean = false,
)

/** A user-picked folder for automatic backups. */
interface BackupFolder {
    /** Display name; null if the folder is unreachable. */
    suspend fun name(): String?

    suspend fun files(): List<String>

    suspend fun write(name: String, write: suspend (OutputStream) -> Unit)

    suspend fun delete(name: String)
}

/**
 * Periodic backups into a user-picked folder, keeping the newest [KEEP].
 * An empty database is skipped so it cannot rotate out backups that hold data.
 */
class AutoBackups(
    private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val backups: Backups,
    private val folderOf: (String) -> BackupFolder = { DocumentFolder(context.contentResolver, it.toUri()) },
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private object Keys {
        val folder = stringPreferencesKey("backup_folder")
        val folderName = stringPreferencesKey("backup_folder_name")
        val interval = stringPreferencesKey("backup_interval")
        val last = longPreferencesKey("backup_last")
        val failed = longPreferencesKey("backup_failed")
    }

    val state: Flow<AutoBackupState> =
        dataStore.data.map { prefs ->
            val last = prefs[Keys.last]
            AutoBackupState(
                folder = prefs[Keys.folder],
                folderName = prefs[Keys.folderName],
                interval = BackupInterval.entries.firstOrNull { it.name == prefs[Keys.interval] } ?: BackupInterval.Off,
                lastBackup = last?.let(Instant::ofEpochMilli),
                failed = prefs[Keys.failed]?.let { it > (last ?: 0L) } ?: false,
            )
        }

    /** Takes a persistable grant on [folder] and releases the previous folder's grant. */
    suspend fun setFolder(folder: Uri) {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(folder, flags)
        val before = dataStore.data.first()[Keys.folder]
        val name = folderOf(folder.toString()).name()
        dataStore.edit {
            it[Keys.folder] = folder.toString()
            if (name != null) it[Keys.folderName] = name else it.remove(Keys.folderName)
            it.remove(Keys.failed)
        }
        before?.takeIf { it != folder.toString() }?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(old.toUri(), flags) }
        }
        schedule()
    }

    suspend fun setInterval(interval: BackupInterval) {
        dataStore.edit { it[Keys.interval] = interval.name }
        schedule()
    }

    /** Enqueues the periodic backup, or cancels it when no folder or interval is set. */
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

    /** Returns false if the backup failed; the failure is recorded for the settings screen. */
    suspend fun backUp(): Boolean {
        val folder = state.first().folder?.let(folderOf) ?: return true
        val now = clock.millis()
        try {
            if (isEmpty()) return true
            folder.write(PREFIX + Names.format(Instant.ofEpochMilli(now).atZone(clock.zone)) + SUFFIX) { backups.export(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Storage providers fail in many ways: revoked access, an uninstalled provider app, a full disk.
            dataStore.edit { it[Keys.failed] = now }
            return false
        }
        dataStore.edit { it[Keys.last] = now }
        prune(folder)
        return true
    }

    /** Deletes automatic backups beyond the newest [KEEP]; manual backups and other files stay. */
    private suspend fun prune(folder: BackupFolder) {
        try {
            folder
                .files()
                .filter { Made.matches(it) }
                .sortedDescending()
                .drop(KEEP)
                .forEach { folder.delete(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Best effort: the new backup is complete, and the next run deletes leftovers.
        }
    }

    /** Clears the settings, releases the folder grant and stops backups; existing backup files stay. */
    suspend fun forget() {
        val folder = state.first().folder
        dataStore.edit { prefs -> listOf(Keys.folder, Keys.folderName, Keys.interval, Keys.last, Keys.failed).forEach { prefs.remove(it) } }
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        folder?.let { uri ->
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.releasePersistableUriPermission(uri.toUri(), flags) }
        }
    }

    private suspend fun isEmpty(): Boolean =
        withContext(Dispatchers.IO) {
            val dao = database.backup()
            dao.recipes().isEmpty() && dao.mealPlan().isEmpty() && dao.shoppingLists().isEmpty()
        }

    private companion object {
        const val WORK = "auto-backup"
        const val KEEP = 5
        const val PREFIX = "aroma-backup-"
        const val SUFFIX = ".zip"

        /** Lexical order equals creation order, which [prune] relies on. */
        val Names: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

        /** Automatic backup names; manual ones carry only the date, so pruning skips them. */
        val Made = Regex("""aroma-backup-\d{4}-\d{2}-\d{2}-\d{4}\.zip""")
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AromaApplication).container
        container.ready()
        if (container.autoBackups.backUp()) {
            BackupNotifications.succeeded(applicationContext)
        } else {
            BackupNotifications.failed(applicationContext)
        }
        // A failure waits for the next period; an immediate retry would hit the same folder problem.
        return Result.success()
    }
}

/** [BackupFolder] on a Storage Access Framework tree URI. */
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
            // Remove the partial file, also on cancellation: a truncated backup is useless.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, file) } }
            throw error
        }
    }

    override suspend fun delete(name: String) {
        val id = children().firstOrNull { it.second == name }?.first ?: return
        withContext(Dispatchers.IO) { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
    }

    /** Children as (document id, display name) pairs. */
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

/** Default name for a manual backup; date-only, so pruning never matches it. */
fun backupName(today: LocalDate): String = "aroma-backup-$today.zip"
