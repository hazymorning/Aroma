package app.aroma.data.backup

import app.aroma.data.AromaError
import app.aroma.data.local.MAX_ROW
import app.aroma.data.AromaError.BackupUnreadable.Reason
import app.aroma.data.sync.mealie.RestoredRecipeLink
import app.aroma.data.sync.mealie.checkedRecipeCard
import app.aroma.data.sync.mealie.json
import app.aroma.data.sync.mealie.text
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Only folder identities and compact links survive validation. */
internal class ReadBackup(
    val index: BackupIndex,
    val recipes: Map<String, String>,
    val links: Map<String, RestoredRecipeLink>,
    val digest: ByteArray,
)

/** Caps unpacked bytes (including skipped entries), individual records and retained metadata. */
data class BackupLimits(
    val entries: Int = 50_000,
    val index: Int = 16 * MB,
    val recipe: Int = 4 * MB,
    val row: Int = MAX_ROW,
    val photo: Int = 24 * MB,
    val json: Long = 64L * MB,
    val total: Long = 4L * 1024 * MB,
) {
    private companion object {
        const val MB = 1024 * 1024
    }
}

/**
 * Reads an untrusted backup: entry names are only map keys, never paths, and every read is size-capped.
 * Damage fails as [AromaError.BackupUnreadable]; I/O errors from the storage propagate unchanged.
 */
internal object BackupReader {
    /** Streams photos to [onPhoto] by folder; without it they are skipped, as for a preview. */
    suspend fun read(
        input: InputStream,
        limits: BackupLimits = BackupLimits(),
        onRecipe: (suspend (String, BackupRecipe) -> Unit)? = null,
        onPhoto: (suspend (folder: String, bytes: ByteArray) -> Unit)? = null,
    ): ReadBackup {
        var index: BackupIndex? = null
        val digest = MessageDigest.getInstance("SHA-256")
        val recipes = mutableMapOf<String, String>()
        val links = mutableMapOf<String, RestoredRecipeLink>()
        val recipeFolders = mutableSetOf<String>()
        val photoFolders = mutableSetOf<String>()
        var entries = 0
        var linkEntries = 0
        var json = 0L
        try {
            val stream = DigestInputStream(input.buffered(), digest)
            BoundedZip(stream, limits.total).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    currentCoroutineContext().ensureActive()
                    if (!entry.isDirectory && entry.name.endsWith("/${BackupFiles.MEALIE}")) {
                        if (++linkEntries > limits.entries) throw damaged()
                    } else if (++entries > limits.entries) {
                        throw damaged()
                    }
                    if (entry.isDirectory) continue
                    val parts =
                        entry.name
                            .replace('\\', '/')
                            .split('/')
                            .filter { it.isNotEmpty() }
                    json += entry.name.length * 2L
                    if (json > limits.json) throw damaged()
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
                            // A second recipe in one folder would make the photo ambiguous.
                            if (!recipeFolders.add(folder)) throw damaged()
                            val recipe = parseRecipe(zip.bounded(limits.recipe)) ?: continue
                            if (recipe.toString().toByteArray().size > limits.row) throw damaged()
                            json += recipe.id.length * 2L
                            if (json > limits.json) throw damaged()
                            recipes[folder] = recipe.id
                            onRecipe?.invoke(folder, recipe)
                        }

                        folder != null && file == BackupFiles.MEALIE && onPhoto != null -> {
                            val restored = decode(RestoredRecipeLink.serializer(), parse(zip.bounded(limits.recipe)) ?: throw damaged())
                            val link = restored.link.copy(base = "")
                            if (!link.complete || UUID.fromString(link.mealieId).toString() != link.mealieId) throw damaged()
                            if (restored.link.base.isNotEmpty()) {
                                val card = restored.link.base.json().checkedRecipeCard(link.mealieId, link.slug)
                                if (link.serverVersion != card.text("updatedAt")) throw damaged()
                            }
                            val compact = restored.copy(link = link)
                            json += BackupFiles.Json.encodeToString(RestoredRecipeLink.serializer(), compact).length * 2L
                            if (json > limits.json || links.put(folder, compact) != null) throw damaged()
                        }

                        folder != null && file == BackupFiles.PHOTO && onPhoto != null -> {
                            if (!photoFolders.add(folder)) throw damaged()
                            onPhoto(folder, zip.bounded(limits.photo))
                        }
                    }
                }
                // Include the central directory regardless of how much ZipInputStream read ahead.
                val tail = ByteArray(BUFFER)
                var remaining = limits.total
                while (true) {
                    val read = stream.read(tail)
                    if (read < 0) break
                    remaining -= read
                    if (remaining < 0) throw damaged()
                }
            }
        } catch (error: ZipException) {
            throw damaged(error)
        } catch (error: EOFException) {
            // A file ending mid-entry was truncated while being written.
            throw damaged(error)
        } catch (error: IllegalArgumentException) {
            // Thrown for an undecodable entry name.
            throw damaged(error)
        }
        // The index is written last, so Aroma recipes without one mean a truncated backup.
        val found = index ?: throw if (recipes.isEmpty()) AromaError.BackupUnreadable(Reason.NotABackup) else damaged()
        if (found.recipes.any { it !in recipes }) throw damaged()
        check(found, recipes.values, limits.row)
        if (links.any { (folder, restored) -> recipes[folder] != restored.link.localId }) throw damaged()
        if (links.values.map { it.link.mealieId }.toSet().size != links.size) throw damaged()
        return ReadBackup(found, recipes, links, digest.digest())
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

    /** Null for another app's recipe.json, which has no "aroma" part. */
    private fun parseRecipe(bytes: ByteArray): BackupRecipe? {
        val json = parse(bytes) ?: throw damaged()
        val own = json["aroma"] as? JsonObject ?: return null
        return decode(BackupRecipe.serializer(), own)
    }

    private fun parse(bytes: ByteArray): JsonObject? =
        try {
            BackupFiles.Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } catch (_: IllegalArgumentException) {
            // Includes SerializationException and .jsonObject on JSON that is not an object.
            null
        }

    private fun <T> decode(serializer: KSerializer<T>, json: JsonObject): T =
        try {
            BackupFiles.Json.decodeFromJsonElement(serializer, json)
        } catch (error: IllegalArgumentException) {
            throw damaged(error)
        }

    /** Rejects blank or duplicate ids and invalid days, which only a tampered or broken backup has. */
    private fun check(index: BackupIndex, recipes: Collection<String>, longest: Int) {
        fun unique(ids: List<String>) {
            if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) throw damaged()
        }
        unique(recipes.toList())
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

    /** Reads the current entry, failing as damaged beyond [max] bytes. */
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

    /** Caps total unpacked bytes at [most]; skipped entries are read too, so they count. */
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
