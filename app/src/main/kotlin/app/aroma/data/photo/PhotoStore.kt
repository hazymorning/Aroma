package app.aroma.data.photo

import android.graphics.Bitmap
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.data.attempt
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

interface RemotePhotos {
    suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray?

    suspend fun answers(): Boolean
}

/** Kept until their recipe goes. Each is written anew, which leaves out what the camera noted in it, such as the place. */
class PhotoStore(private val folder: File, private val remote: () -> RemotePhotos? = { null }) {
    private val fetching = ConcurrentHashMap<String, Mutex>()

    fun file(photo: Photo, size: PhotoSize): File = File(File(folder, photo.id), size.rendition.fileName)

    fun has(photo: Photo, size: PhotoSize): Boolean = file(photo, size).isFile

    suspend fun canFetch(): Boolean = remote()?.answers() == true

    /** A photo in the other size beats none. */
    suspend fun load(photo: Photo, size: PhotoSize, fetch: Boolean = true): File? {
        if (fetch) attempt { download(photo, size) }
        return PhotoSize.entries
            .sortedBy { it != size }
            .map { file(photo, it) }
            .firstOrNull { it.isFile }
    }

    /** False if the server does not have the photo or does not answer. */
    suspend fun download(photo: Photo, size: PhotoSize): Boolean {
        if (has(photo, size)) return true
        val source = remote() ?: return false
        return fetching.getOrPut("${photo.id}/${size.name}") { Mutex() }.withLock {
            has(photo, size) || source.fetch(photo, size)?.let { put(photo, size, it) } == true
        }
    }

    suspend fun save(open: () -> InputStream?): Photo? =
        withContext(Dispatchers.IO) {
            val full = decodeUpright(open, PhotoSize.Full.rendition.maxEdge) ?: return@withContext null
            val small = full.scaledTo(PhotoSize.Small.rendition.maxEdge)
            val photo = Photo(UUID.randomUUID().toString())
            try {
                write(photo, PhotoSize.Full, full)
                write(photo, PhotoSize.Small, small)
                photo
            } catch (error: AromaError.FileFailed) {
                delete(photo)
                throw error
            } finally {
                small.recycle()
                full.recycle()
            }
        }

    suspend fun save(bytes: ByteArray): Photo? = save { ByteArrayInputStream(bytes) }

    suspend fun put(photo: Photo, size: PhotoSize, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            val picture = decodeUpright({ ByteArrayInputStream(bytes) }, size.rendition.maxEdge) ?: return@withContext false
            try {
                write(photo, size, picture)
                true
            } finally {
                picture.recycle()
            }
        }

    private fun write(photo: Photo, size: PhotoSize, picture: Bitmap) {
        val target = file(photo, size)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "${UUID.randomUUID()}.part")
        try {
            val written = part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, size.rendition.quality, it) }
            if (!written || !part.renameTo(target)) throw AromaError.DeviceFull()
        } catch (error: IOException) {
            throw AromaError.DeviceFull(error)
        } finally {
            part.delete()
        }
    }

    suspend fun delete(photo: Photo) {
        withContext(Dispatchers.IO) { File(folder, photo.id).deleteRecursively() }
    }

    /** A photo of the last day stays in any case, since the cook may still be writing its recipe. */
    suspend fun keepOnly(kept: Set<String>) {
        withContext(Dispatchers.IO) {
            val recent = System.currentTimeMillis() - DAY_MILLIS
            folder.listFiles()?.filter { it.name !in kept && it.lastModified() < recent }?.forEach { it.deleteRecursively() }
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
    }

    private companion object {
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}

private class Rendition(val fileName: String, val maxEdge: Int, val quality: Int)

private val PhotoSize.rendition: Rendition
    get() =
        when (this) {
            PhotoSize.Full -> Full
            PhotoSize.Small -> Small
        }

private val Full = Rendition("full.jpg", maxEdge = 1600, quality = 85)
private val Small = Rendition("small.jpg", maxEdge = 720, quality = 82)
