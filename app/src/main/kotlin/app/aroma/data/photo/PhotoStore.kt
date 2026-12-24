package app.aroma.data.photo

import android.graphics.Bitmap
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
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

/** Source of photos missing on the device, such as a sync server. */
fun interface RemotePhotos {
    suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray?

    suspend fun fetchForSync(photo: Photo, size: PhotoSize, beforeFetch: () -> Unit): ByteArray? {
        beforeFetch()
        return fetch(photo, size)
    }
}

/**
 * Recipe photos in two sizes, kept in app files rather than the cache so Android never evicts them.
 * Each is re-encoded as JPEG to strip metadata such as location, and written atomically via rename.
 */
class PhotoStore(private val folder: File, private val remote: () -> RemotePhotos? = { null }) {
    private val fileLocks = ConcurrentHashMap<String, Mutex>()

    /** The path for [photo] in [size]; the file may not exist. */
    fun file(photo: Photo, size: PhotoSize): File = File(File(folder, photo.id), size.fileName)

    fun has(photo: Photo, size: PhotoSize): Boolean = file(photo, size).isFile

    /** Downloads a missing file from [remote] and keeps it; falls back to the other size. */
    suspend fun load(photo: Photo, size: PhotoSize): File? {
        val file = file(photo, size)
        if (file.isFile) return file
        val source = remote() ?: return other(photo, size)
        val result = loadWithResult(photo, size) { source.fetch(photo, size) }
        return if (result == PutResult.Saved) file else other(photo, size)
    }

    internal suspend fun requireFull(photo: Photo, beforeFetch: () -> Unit): File =
        when (loadWithResult(photo, PhotoSize.Full) { remote()?.fetchForSync(photo, PhotoSize.Full, beforeFetch) }) {
            PutResult.Saved -> file(photo, PhotoSize.Full)
            null, PutResult.Unreadable -> throw AromaError.PhotoUnreadable()
            PutResult.WriteFailed -> throw AromaError.FileFailed()
        }

    /** Concurrent requests for a missing size share its download and write. */
    internal suspend fun loadWithResult(photo: Photo, size: PhotoSize, fetch: suspend () -> ByteArray?): PutResult? =
        fileLock(photo, size).withLock {
            if (has(photo, size)) return@withLock PutResult.Saved
            val bytes = fetch() ?: return@withLock null
            putWithResult(photo, size, bytes)
        }

    private fun fileLock(photo: Photo, size: PhotoSize): Mutex = fileLocks.getOrPut("${photo.id}/${size.name}") { Mutex() }

    /** A small photo beats none, and a large one scales down. */
    private fun other(photo: Photo, size: PhotoSize): File? =
        PhotoSize.entries
            .filter { it != size }
            .map { file(photo, it) }
            .firstOrNull { it.isFile }

    /** Stores the picture as a new photo in both sizes; null if it cannot be decoded. */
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

    suspend fun save(bytes: ByteArray): Photo? = save { ByteArrayInputStream(bytes) }

    /** Stores a downloaded picture, re-encoded like every photo; false if it cannot be decoded or written. */
    suspend fun put(photo: Photo, size: PhotoSize, bytes: ByteArray): Boolean =
        fileLock(photo, size).withLock { putWithResult(photo, size, bytes) == PutResult.Saved }

    internal enum class PutResult { Saved, Unreadable, WriteFailed }

    private suspend fun putWithResult(photo: Photo, size: PhotoSize, bytes: ByteArray): PutResult =
        withContext(Dispatchers.IO) {
            val picture = decodeUpright({ ByteArrayInputStream(bytes) }, size.maxEdge) ?: return@withContext PutResult.Unreadable
            try {
                if (write(photo, size, picture)) PutResult.Saved else PutResult.WriteFailed
            } finally {
                picture.recycle()
            }
        }

    private fun write(photo: Photo, size: PhotoSize, picture: Bitmap): Boolean {
        val target = file(photo, size)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "${target.name}.part")
        return try {
            val written = part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, size.quality, it) }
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

    /** Deletes photos not in [kept], sparing recent ones that may belong to a recipe not saved yet. */
    suspend fun keepOnly(kept: Set<String>, now: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            folder
                .listFiles()
                ?.filter { it.name !in kept && now - it.lastModified() > RECENT_MILLIS }
                ?.forEach { it.deleteRecursively() }
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
    }

    suspend fun ids(): Set<String> = withContext(Dispatchers.IO) { folder.list()?.toSet().orEmpty() }
}

private val PhotoSize.fileName: String
    get() =
        when (this) {
            PhotoSize.Full -> "full.jpg"
            PhotoSize.Small -> "small.jpg"
        }

/** Longest side: sharp across a phone's full width, and on cards two to a row. */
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

/** Grace period for an unreferenced photo, whose recipe may not be saved yet. */
private const val RECENT_MILLIS = 60 * 60 * 1000L
