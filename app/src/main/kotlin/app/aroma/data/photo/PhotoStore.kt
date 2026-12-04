package app.aroma.data.photo

import android.graphics.Bitmap
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Where photos the phone does not have yet come from, such as a server it syncs with. */
fun interface RemotePhotos {
    /** The picture of [photo] in [size], or null where there is none to be had. */
    suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray?
}

/**
 * The photos of the phone's recipes, as files in the app's own storage, which Android never empties as
 * it empties a cache. Each photo is kept in two sizes, [PhotoSize.Full] for a recipe's page and
 * [PhotoSize.Small] for cards, rows and widgets, written anew from the picture as JPEGs, so nothing
 * it came with, such as where it was taken, stays with it. A file is written beside its place and
 * then moved into it, so a photo cut short never shows half. A photo the phone does not have in a size
 * comes from [remote] when it is first asked for, and is kept from then on.
 */
class PhotoStore(private val folder: File, private val remote: () -> RemotePhotos? = { null }) {
    private val fetching = ConcurrentHashMap<String, Mutex>()

    /** Where [photo] in [size] is kept, whether it is there or not. */
    fun file(photo: Photo, size: PhotoSize): File = File(File(folder, photo.id), size.fileName)

    fun has(photo: Photo, size: PhotoSize): Boolean = file(photo, size).isFile

    /** The file of [photo] in [size], fetched first where the phone does not have it; null where there is none to be had. */
    suspend fun load(photo: Photo, size: PhotoSize): File? {
        val file = file(photo, size)
        if (file.isFile) return file
        val source = remote() ?: return other(photo, size)
        // Two screens asking at once fetch it once.
        val lock = fetching.getOrPut("${photo.id}/${size.name}") { Mutex() }
        return lock.withLock {
            if (file.isFile) return@withLock file
            val bytes = source.fetch(photo, size) ?: return@withLock other(photo, size)
            if (put(photo, size, bytes)) file else other(photo, size)
        }
    }

    /** The other size of [photo], where only that one is there: a small photo beats none, and a large one shrinks. */
    private fun other(photo: Photo, size: PhotoSize): File? =
        PhotoSize.entries
            .filter { it != size }
            .map { file(photo, it) }
            .firstOrNull { it.isFile }

    /** Keeps the picture [open] reads as a new photo in both sizes; null where it is no picture that can be read. */
    suspend fun save(open: () -> InputStream?): Photo? =
        withContext(Dispatchers.IO) {
            val full = decodeUpright(open, PhotoSize.Full.maxEdge) ?: return@withContext null
            val small = full.scaledTo(PhotoSize.Small.maxEdge)
            val photo = Photo(UUID.randomUUID().toString())
            try {
                val written = write(photo, PhotoSize.Full, full) && write(photo, PhotoSize.Small, small)
                if (written) photo else null.also { delete(photo) }
            } finally {
                if (small !== full) small.recycle()
                full.recycle()
            }
        }

    /** Keeps [bytes], a picture, as a new photo; see [save]. */
    suspend fun save(bytes: ByteArray): Photo? = save { ByteArrayInputStream(bytes) }

    /**
     * Keeps [bytes], a picture of [photo] in [size] from elsewhere, written anew as every photo is;
     * false where it is no picture.
     */
    suspend fun put(photo: Photo, size: PhotoSize, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            val picture = decodeUpright({ ByteArrayInputStream(bytes) }, size.maxEdge) ?: return@withContext false
            try {
                write(photo, size, picture)
            } finally {
                picture.recycle()
            }
        }

    private fun write(photo: Photo, size: PhotoSize, picture: Bitmap): Boolean {
        val target = file(photo, size)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "${target.name}.part")
        return try {
            val written = part.outputStream().use { picture.writeJpeg(it, size.quality) }
            written && part.renameTo(target)
        } catch (_: IOException) {
            false
        } finally {
            part.delete()
        }
    }

    suspend fun delete(photo: Photo) {
        withContext(Dispatchers.IO) { File(folder, photo.id).deleteRecursively() }
    }

    /**
     * Removes every photo but the [kept] ones, by id: what no recipe shows any more. One saved within
     * the last hour stays, as it may be on its way into a recipe that is not saved yet.
     */
    suspend fun keepOnly(kept: Set<String>, now: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            folder
                .listFiles()
                ?.filter { it.name !in kept && now - it.lastModified() > RECENT_MILLIS }
                ?.forEach { it.deleteRecursively() }
        }
    }

    /** Removes every photo. */
    suspend fun clear() {
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
    }

    /** The ids of the photos kept. */
    suspend fun ids(): Set<String> = withContext(Dispatchers.IO) { folder.list()?.toSet().orEmpty() }
}

private val PhotoSize.fileName: String
    get() =
        when (this) {
            PhotoSize.Full -> "full.jpg"
            PhotoSize.Small -> "small.jpg"
        }

/** The longest side of a photo in this size: sharp on a phone's whole width, and on a card two to a row. */
internal val PhotoSize.maxEdge: Int
    get() =
        when (this) {
            PhotoSize.Full -> 1600
            PhotoSize.Small -> 720
        }

private val PhotoSize.quality: Int
    get() =
        when (this) {
            PhotoSize.Full -> 85
            PhotoSize.Small -> 82
        }

/** How long a photo stays without a recipe that shows it, while it may be on its way into one. */
private const val RECENT_MILLIS = 60 * 60 * 1000L
