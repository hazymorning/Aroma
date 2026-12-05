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
import java.io.EOFException
import java.io.InputStream
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** A backup as read: its index, and Aroma's part of each recipe.json, by the folder it is in. */
internal class ReadBackup(val index: BackupIndex, val recipes: Map<String, BackupRecipe>)

/**
 * How much a backup may hold. Every byte it unpacks counts against [total], also of what is passed
 * over; the JSON that is kept to be restored counts against [json], each file against its own most.
 */
data class BackupLimits(
    val entries: Int = 50_000,
    val index: Int = 16 * MB,
    val recipe: Int = 4 * MB,
    val photo: Int = 24 * MB,
    val json: Long = 64L * MB,
    val total: Long = 4L * 1024 * MB,
) {
    private companion object {
        const val MB = 1024 * 1024
    }
}

/**
 * Reads a backup, which comes from anywhere and is trusted in nothing. No name in it becomes a path:
 * a folder is only a key. Each file is read only up to the most such a file holds, and the backup no
 * further than the most a backup holds, so a file made to fill the phone stops early. A backup that
 * is broken, or misses a recipe its index names, says so, and nothing of it is kept; one that cannot
 * be read on, as when the file's storage stops answering, fails as a file.
 */
internal object BackupReader {
    /**
     * Reads [input]: the index, the recipes, and with [onPhoto] each photo, told by its folder, as
     * it comes. Without [onPhoto], photos are passed over, as for a look at the backup.
     */
    suspend fun read(
        input: InputStream,
        limits: BackupLimits = BackupLimits(),
        onPhoto: (suspend (folder: String, bytes: ByteArray) -> Unit)? = null,
    ): ReadBackup {
        var index: BackupIndex? = null
        val recipes = mutableMapOf<String, BackupRecipe>()
        val recipeFolders = mutableSetOf<String>()
        val photoFolders = mutableSetOf<String>()
        var entries = 0
        var json = 0L
        try {
            BoundedZip(input.buffered(), limits.total).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    currentCoroutineContext().ensureActive()
                    if (++entries > limits.entries) throw damaged()
                    if (entry.isDirectory) continue
                    val parts =
                        entry.name
                            .replace('\\', '/')
                            .split('/')
                            .filter { it.isNotEmpty() }
                    val file = parts.lastOrNull() ?: continue
                    val folder = parts.getOrNull(parts.size - 2)
                    when {
                        parts.size == 1 && file == BackupFiles.INDEX -> {
                            if (index != null) throw damaged()
                            val bytes = zip.bounded(limits.index)
                            json += bytes.size
                            if (json > limits.json) throw damaged()
                            index = parseIndex(bytes)
                        }

                        folder != null && file == BackupFiles.RECIPE -> {
                            // Two recipes in one folder would each be the other's photo's.
                            if (!recipeFolders.add(folder)) throw damaged()
                            val bytes = zip.bounded(limits.recipe)
                            json += bytes.size
                            if (json > limits.json) throw damaged()
                            parseRecipe(bytes)?.let { recipes[folder] = it }
                        }

                        folder != null && file == BackupFiles.PHOTO && onPhoto != null -> {
                            if (!photoFolders.add(folder)) throw damaged()
                            onPhoto(folder, zip.bounded(limits.photo))
                        }
                    }
                }
            }
        } catch (error: ZipException) {
            throw damaged(error)
        } catch (error: EOFException) {
            // A file that ends in the middle of an entry was cut short as it was written.
            throw damaged(error)
        } catch (error: IllegalArgumentException) {
            // A name in the ZIP that is no text.
            throw damaged(error)
        }
        // The index is written last, after the recipes it names: Aroma's recipes without it were cut short.
        val found = index ?: throw if (recipes.isEmpty()) AromaError.BackupUnreadable(Reason.NotABackup) else damaged()
        if (found.recipes.any { it !in recipes }) throw damaged()
        check(found, recipes.values)
        return ReadBackup(found, recipes)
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

    /**
     * What the data must be for the phone to keep it: an id for every thing, each id once, and days
     * that are days. A backup Aroma wrote always is; one that is not was changed or broken since.
     */
    private fun check(index: BackupIndex, recipes: Collection<BackupRecipe>) {
        fun unique(ids: List<String>) {
            if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) throw damaged()
        }
        unique(recipes.map { it.id })
        unique(index.organizers.map { it.id })
        unique(index.cookbooks.map { it.id })
        unique(index.plan.map { it.id })
        unique(index.aisles.map { it.id })
        unique(index.shoppingLists.map { it.id })
        unique(index.shoppingLists.flatMap { list -> list.items.map { it.id } })
        for (meal in index.plan) {
            try {
                LocalDate.parse(meal.day)
            } catch (error: DateTimeParseException) {
                throw damaged(error)
            }
        }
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

    /**
     * A ZIP that unpacks no more than [most] bytes in all. Passing over an entry reads it too, so what
     * is not kept counts as well.
     */
    private class BoundedZip(input: InputStream, private val most: Long) : ZipInputStream(input) {
        private var unpacked = 0L

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read > 0) {
                unpacked += read
                if (unpacked > most) throw damaged()
            }
            return read
        }
    }

    private fun damaged(cause: Throwable? = null) = AromaError.BackupUnreadable(Reason.Damaged, cause)

    private const val BUFFER = 64 * 1024
}
