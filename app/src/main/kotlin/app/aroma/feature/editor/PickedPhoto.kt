// The platform ExifInterface reads orientation correctly from API 26, and androidx exifinterface is not a dependency.
@file:Suppress("ExifInterface")

package app.aroma.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.max

/** A picked photo, already downscaled for upload. */
class PickedPhoto(val bytes: ByteArray, val extension: String)

/** Downscales the photo to what a recipe page can show, so stored photos stay small. */
suspend fun readPickedPhoto(context: Context, uri: Uri): PickedPhoto? =
    withContext(Dispatchers.IO) {
        val out = ByteArrayOutputStream()
        if (scaleDown({ context.contentResolver.openInputStream(uri) }, out)) PickedPhoto(out.toByteArray(), "jpg") else null
    }

/** Like [readPickedPhoto] but writes to [target]; false when the photo cannot be read. */
suspend fun savePickedPhoto(context: Context, uri: Uri, target: File): Boolean =
    withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val saved =
            try {
                target.outputStream().use { scaleDown({ context.contentResolver.openInputStream(uri) }, it) }
            } catch (_: IOException) {
                false
            }
        if (!saved) target.delete()
        saved
    }

/**
 * Writes an upright JPEG at most [MAX_EDGE] on its longest side; false if unreadable.
 * Decodes with the largest power-of-two sample size that still covers [MAX_EDGE], so huge photos fit in memory.
 */
internal fun scaleDown(open: () -> InputStream?, out: OutputStream): Boolean {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return false
        var sample = 1
        while (longest / (sample * 2) >= MAX_EDGE) sample *= 2
        val decoded = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (decoded == null) return false
        val factor = MAX_EDGE.toFloat() / max(decoded.width, decoded.height)
        val transform = upright(open).apply { if (factor < 1f) postScale(factor, factor) }
        val photo = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        if (photo !== decoded) decoded.recycle()
        val written = photo.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        photo.recycle()
        return written
    } catch (_: IOException) {
        return false
    } catch (_: SecurityException) {
        return false
    }
}

/**
 * EXIF orientation as a mirror followed by a clockwise turn.
 * Decoding ignores the tag and the re-encoded JPEG drops it, so it must be baked into the pixels.
 */
private fun upright(open: () -> InputStream?): Matrix {
    val orientation =
        try {
            open()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (_: IOException) {
            null
        }
    val degrees =
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSVERSE -> 90f
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSPOSE -> 270f
            else -> 0f
        }
    val mirrored =
        orientation in
            setOf(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_TRANSVERSE,
            )
    return Matrix().apply {
        if (mirrored) postScale(-1f, 1f)
        postRotate(degrees)
    }
}

/** A writable cache uri for the camera app; the single file provider, declared for updates, serves it too. */
fun newCameraPhoto(context: Context): Uri {
    val file = File(context.cacheDir, "$CAMERA_FOLDER/${UUID.randomUUID()}.jpg").apply { parentFile?.mkdirs() }
    return FileProvider.getUriForFile(context, filesAuthority(context), file)
}

/** Deletes a camera photo Aroma owns; picked photos belong to other apps and are left alone. */
fun forgetCameraPhoto(context: Context, uri: Uri) {
    if (uri.authority == filesAuthority(context)) context.contentResolver.delete(uri, null, null)
}

/** Deletes all camera photos, as on sign-out. */
fun forgetCameraPhotos(context: Context) {
    File(context.cacheDir, CAMERA_FOLDER).deleteRecursively()
}

private fun filesAuthority(context: Context) = "${context.packageName}.updates"

private const val CAMERA_FOLDER = "camera"
private const val MAX_EDGE = 2048
private const val QUALITY = 85
