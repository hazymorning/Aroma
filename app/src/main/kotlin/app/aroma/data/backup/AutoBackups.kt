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

/** How often Aroma backs up into the folder by itself. */
enum class BackupInterval(val days: Long) {
    Off(0),
    Daily(1),
    Weekly(7),
}

/**
 * Backing up by itself, as the settings show it: into which folder, how often, when last, and whether
 * the last try failed.
 */
data class AutoBackupState(
    val folder: String? = null,
    val folderName: String? = null,
    val interval: BackupInterval = BackupInterval.Off,
    val lastBackup: Instant? = null,
    val failed: Boolean = false,
)

/** A folder the user chose for backups: the backups in it by name, and room for one more. */
interface BackupFolder {
    /** The folder's name as the user knows it; null where it cannot be reached. */
    suspend fun name(): String?

    /** The names of the files in the folder. */
    suspend fun files(): List<String>

    /** Writes a new file [name] with what [write] writes. */
    suspend fun write(name: String, write: suspend (OutputStream) -> Unit)

    suspend fun delete(name: String)
}

/**
 * Backs up into a folder of the user's choice, daily or weekly, as background work: a backup with the
 * time in its name, and the last [KEEP] of them, the older ones removed. A phone without any data
 * makes no backup, so one that was emptied does not take the place of backups that still hold some.
 * A try that fails is noted for the settings to show, and told in a notification.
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

    /** Backs up into [folder] from now on, a folder the user picked, which Aroma keeps leave to write to; the one before is let go. */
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

    /** Plans the backups as the settings say: every so many days while there is a folder, none otherwise. */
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

    /** Backs up into the folder now; false where that failed, which is noted. */
    suspend fun backUp(): Boolean {
        val folder = state.first().folder?.let(folderOf) ?: return true
        val now = clock.millis()
        try {
            if (isEmpty()) return true
            folder.write(PREFIX + Names.format(Instant.ofEpochMilli(now).atZone(clock.zone)) + SUFFIX) { backups.export(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A folder's storage fails in its own ways: the folder or the leave to write to it taken away,
            // the app that kept it gone, a full disk.
            dataStore.edit { it[Keys.failed] = now }
            return false
        }
        dataStore.edit { it[Keys.last] = now }
        prune(folder)
        return true
    }

    /**
     * Removes the backups Aroma made by itself but the last [KEEP]; backups saved by hand, and other
     * files, stay. One that cannot be removed now goes after the next backup.
     */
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
            // The backup just made is whole; an old one more in the folder does no harm.
        }
    }

    /** Forgets the folder, and the leave to write to it, and stops backing up, as when all data is deleted; the backups made stay. */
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

        /** Names that sort as the backups were made. */
        val Names: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

        /** The names of the backups Aroma makes by itself; one saved by hand has the day only. */
        val Made = Regex("""aroma-backup-\d{4}-\d{2}-\d{2}-\d{4}\.zip""")
    }
}

/** Runs one backup into the folder. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AromaApplication).container
        container.ready()
        if (container.autoBackups.backUp()) {
            BackupNotifications.succeeded(applicationContext)
        } else {
            BackupNotifications.failed(applicationContext)
        }
        // A try that failed waits for the next turn: trying again at once would not reach the folder either.
        return Result.success()
    }
}

/** A folder the user picked through Android's file picker, kept by its address. */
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
            // A backup cut short is no backup, also where it was stopped.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, file) } }
            throw error
        }
    }

    override suspend fun delete(name: String) {
        val id = children().firstOrNull { it.second == name }?.first ?: return
        withContext(Dispatchers.IO) { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
    }

    /** The files in the folder, by their ids and names. */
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

/** The ZIP of a backup as the file pickers know it. */
const val BACKUP_TYPE = "application/zip"

/** How the backup to save is called first, with the day it is made. */
fun backupName(today: LocalDate): String = "aroma-backup-$today.zip"
