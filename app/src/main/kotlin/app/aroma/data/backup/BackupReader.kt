package app.aroma.data.backup

import app.aroma.data.AromaError
import app.aroma.data.AromaError.BackupUnreadable.Reason
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** A backup as read: its index, and Aroma's part of each recipe.json, by the folder it is in. */
internal class ReadBackup(val index: BackupIndex, val recipes: Map<String, BackupRecipe>)

/**
 * Reads a backup, which comes from anywhere and is trusted in nothing. No name in it becomes a path:
 * a folder is only a key. Each file is read only up to the most such a file holds, and the backup no
 * further than the most a backup holds, so a file made to fill the phone stops early; what is broken
 * says so, and nothing of it is kept.
 */
internal object BackupReader {
    /**
     * Reads [input]: the index, the recipes, and with [onPhoto] each photo, told by its folder, as
     * it comes. Without [onPhoto], photos are passed over, as for a look at the backup.
     */
    suspend fun read(input: InputStream, onPhoto: (suspend (folder: String, bytes: ByteArray) -> Unit)? = null): ReadBackup {
        var index: BackupIndex? = null
        val recipes = mutableMapOf<String, BackupRecipe>()
        var entries = 0
        var total = 0L
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    currentCoroutineContext().ensureActive()
                    if (++entries > MAX_ENTRIES) throw damaged()
                    if (entry.isDirectory) continue
                    val parts =
                        entry.name
                            .replace('\\', '/')
                            .split('/')
                            .filter { it.isNotEmpty() }
                    val file = parts.lastOrNull() ?: continue
                    val folder = parts.getOrNull(parts.size - 2)
                    when {
                        file == BackupFiles.INDEX -> {
                            val bytes = zip.bounded(MAX_INDEX_BYTES)
                            total += bytes.size
                            index = parseIndex(bytes)
                        }

                        folder != null && file == BackupFiles.RECIPE -> {
                            val bytes = zip.bounded(MAX_RECIPE_BYTES)
                            total += bytes.size
                            parseRecipe(bytes)?.let { recipes[folder] = it }
                        }

                        folder != null && file == BackupFiles.PHOTO && onPhoto != null -> {
                            val bytes = zip.bounded(MAX_PHOTO_BYTES)
                            total += bytes.size
                            onPhoto(folder, bytes)
                        }
                    }
                    if (total > MAX_TOTAL_BYTES) throw damaged()
                }
            }
        } catch (error: ZipException) {
            throw damaged(error)
        } catch (error: IOException) {
            throw damaged(error)
        }
        return ReadBackup(index ?: throw AromaError.BackupUnreadable(Reason.NotABackup), recipes)
    }

    private fun parseIndex(bytes: ByteArray): BackupIndex {
        val json = parse(bytes) ?: throw AromaError.BackupUnreadable(Reason.NotABackup)
        if ((json["format"] as? JsonPrimitive)?.content != BackupFiles.FORMAT) {
            throw AromaError.BackupUnreadable(Reason.NotABackup)
        }
        val index =
            try {
                BackupFiles.Json.decodeFromJsonElement(BackupIndex.serializer(), json)
            } catch (error: SerializationException) {
                throw damaged(error)
            } catch (error: IllegalArgumentException) {
                throw damaged(error)
            }
        if (index.version > BackupFiles.VERSION) throw AromaError.BackupUnreadable(Reason.Newer)
        return index
    }

    /** Aroma's part of a recipe.json; null for a recipe of another app, which has none. */
    private fun parseRecipe(bytes: ByteArray): BackupRecipe? {
        val json = parse(bytes) ?: throw damaged()
        val own = json["aroma"] as? JsonObject ?: return null
        return try {
            BackupFiles.Json.decodeFromJsonElement(BackupRecipe.serializer(), own)
        } catch (error: SerializationException) {
            throw damaged(error)
        } catch (error: IllegalArgumentException) {
            throw damaged(error)
        }
    }

    private fun parse(bytes: ByteArray): JsonObject? =
        try {
            BackupFiles.Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** The rest of the current entry, which may be no longer than [max]; a longer one is damage, not data. */
    private fun ZipInputStream.bounded(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            if (out.size() + read > max) throw damaged()
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun damaged(cause: Throwable? = null) = AromaError.BackupUnreadable(Reason.Damaged, cause)

    /** More entries than any phone's recipes, photos and lists make. */
    private const val MAX_ENTRIES = 50_000
    private const val MAX_INDEX_BYTES = 64 * 1024 * 1024
    private const val MAX_RECIPE_BYTES = 4 * 1024 * 1024
    private const val MAX_PHOTO_BYTES = 24 * 1024 * 1024

    /** As much as a backup of the largest collection unpacks to. */
    private const val MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024
    private const val BUFFER = 64 * 1024
}
