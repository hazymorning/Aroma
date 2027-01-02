package app.aroma.data.backup

import app.aroma.data.AromaError
import app.aroma.data.AromaError.BackupUnreadable.Reason
import app.aroma.data.local.MAX_ROW
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

internal class ReadBackup(val index: BackupIndex, val count: Int, val digest: ByteArray)

/**
 * A backup can come from anyone, so nothing in it may be larger than this. [total] is for all that is unpacked, [kept] for
 * the texts that stay in memory and [row] for the text of one database row.
 */
data class BackupLimits(
    val entries: Int = 200_000,
    val index: Int = 16 * MB,
    val recipe: Int = 4 * MB,
    val row: Int = MAX_ROW,
    val photo: Int = 24 * MB,
    val kept: Long = 64L * MB,
    val total: Long = 64L * 1024 * MB,
) {
    private companion object {
        const val MB = 1024 * 1024
    }
}

internal object BackupReader {
    /** Passes the recipes on one by one, as all of them may not fit into memory. In a backup of Aroma each comes before its photo. */
    suspend fun read(
        input: InputStream,
        limits: BackupLimits,
        onPhoto: (suspend (folder: String, bytes: ByteArray) -> Unit)? = null,
        onRecipe: suspend (folder: String, recipe: BackupRecipe) -> Unit = { _, _ -> },
    ): ReadBackup {
        var index: BackupIndex? = null
        val digest = MessageDigest.getInstance("SHA-256")
        val ids = mutableSetOf<String>()
        val valid = mutableSetOf<String>()
        val recipeFolders = mutableSetOf<String>()
        val photoFolders = mutableSetOf<String>()
        var entries = 0
        var kept = 0L

        fun keep(length: Int) {
            kept += length
            if (kept > limits.kept) throw damaged()
        }

        fun ZipInputStream.json(max: Int, folder: String = ""): ByteArray =
            bounded(max).also {
                // Only JSON and its folder are used on the second pass. ZIP read-ahead can vary between streams.
                digest.update("${folder.length}:$folder:${it.size}:".toByteArray())
                digest.update(it)
            }
        try {
            BoundedZip(input.buffered(), limits.total).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    currentCoroutineContext().ensureActive()
                    if (++entries > limits.entries) throw damaged()
                    keep(entry.name.length)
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
                            index = parseIndex(zip.json(limits.index).also { keep(it.size) })
                        }

                        folder != null && file == BackupFiles.RECIPE -> {
                            // A second recipe in one folder would make it unclear whose photo it holds.
                            if (!recipeFolders.add(folder)) throw damaged()
                            parseRecipe(zip.json(limits.recipe, folder))?.let { recipe ->
                                if (recipe.id.isBlank() || !ids.add(recipe.id)) throw damaged()
                                if (recipe.toString().toByteArray().size > limits.row) throw damaged()
                                keep(recipe.id.length + recipe.name.length)
                                valid += folder
                                onRecipe(folder, recipe)
                            }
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
            throw damaged(error)
        } catch (error: IllegalArgumentException) {
            throw damaged(error)
        }
        // The index is written last, so a backup of Aroma without one was cut short.
        val found = index ?: throw if (valid.isEmpty()) AromaError.BackupUnreadable(Reason.NotABackup) else damaged()
        if (found.recipes.any { it !in valid }) throw damaged()
        check(found, limits.row)
        return ReadBackup(found, valid.size, digest.digest())
    }

    private fun parseIndex(bytes: ByteArray): BackupIndex {
        val json = parse(bytes) ?: throw AromaError.BackupUnreadable(Reason.NotABackup)
        if ((json["format"] as? JsonPrimitive)?.content != BackupFiles.FORMAT) {
            throw AromaError.BackupUnreadable(Reason.NotABackup)
        }
        val index = decode(BackupIndex.serializer(), json)
        if (index.version > BackupFiles.VERSION) throw AromaError.BackupUnreadable(Reason.Newer)
        return index
    }

    /** Another app's recipe.json has no part for Aroma. */
    private fun parseRecipe(bytes: ByteArray): BackupRecipe? {
        val json = parse(bytes) ?: throw damaged()
        val own = json["aroma"] as? JsonObject ?: return null
        return decode(BackupRecipe.serializer(), own)
    }

    private fun parse(bytes: ByteArray): JsonObject? =
        try {
            BackupFiles.Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun <T> decode(serializer: KSerializer<T>, json: JsonObject): T =
        try {
            BackupFiles.Json.decodeFromJsonElement(serializer, json)
        } catch (error: IllegalArgumentException) {
            throw damaged(error)
        }

    /** Only a broken backup, or one that was tampered with, has such ids, days and texts. */
    private fun check(index: BackupIndex, longest: Int) {
        fun unique(ids: List<String>) {
            if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) throw damaged()
        }
        unique(index.organizers.map { it.id })
        unique(index.cookbooks.map { it.id })
        unique(index.plan.map { it.id })
        unique(index.aisles.map { it.id })
        unique(index.shoppingLists.map { it.id })
        unique(index.shoppingLists.flatMap { list -> list.items.map { it.id } })
        val lists = index.shoppingLists.flatMap { list -> list.items + list.copy(items = emptyList()) }
        val rows = index.organizers + index.cookbooks + index.plan + index.aisles + index.aisleMemory + lists
        if (rows.any { it.toString().toByteArray().size > longest }) throw damaged()
        for (meal in index.plan) {
            try {
                LocalDate.parse(meal.day)
            } catch (error: DateTimeParseException) {
                throw damaged(error)
            }
        }
    }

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
