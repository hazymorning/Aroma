package app.aroma.data.photo

import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.FileNotFoundException

/** Coil model for a recipe photo; see [PhotoFetcher]. */
data class PhotoRequest(val photo: Photo, val size: PhotoSize)

/** Serves a [PhotoRequest] from [store], which downloads photos missing on the device. */
class PhotoFetcher(private val request: PhotoRequest, private val store: PhotoStore) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val file = store.load(request.photo, request.size) ?: throw FileNotFoundException("No photo ${request.photo.id}")
        return SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), JPEG, DataSource.DISK)
    }

    class Factory(private val store: PhotoStore) : Fetcher.Factory<PhotoRequest> {
        override fun create(data: PhotoRequest, options: Options, imageLoader: ImageLoader): Fetcher = PhotoFetcher(data, store)
    }

    /** Keys by photo id and size; a replaced picture gets a new id, so it never hits a stale entry. */
    object Key : Keyer<PhotoRequest> {
        override fun key(data: PhotoRequest, options: Options): String = memoryKey(data.photo, data.size)
    }

    companion object {
        private const val JPEG = "image/jpeg"

        /** Lets screens show a cached smaller size as the placeholder. */
        fun memoryKey(photo: Photo, size: PhotoSize): String = "photo:${photo.id}:${size.name}"
    }
}
