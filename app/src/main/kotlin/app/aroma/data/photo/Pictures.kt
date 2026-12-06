// The platform ExifInterface reads orientation correctly since Android 8; androidx's is not a dependency.
@file:Suppress("ExifInterface")

package app.aroma.data.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.core.graphics.scale
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max

/**
 * Decodes upright and scaled to [maxEdge], or null if unreadable.
 * Subsamples by the largest power of two that still covers [maxEdge] so huge photos never exhaust memory.
 */
internal fun decodeUpright(open: () -> InputStream?, maxEdge: Int): Bitmap? {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        // Even subsampled, an image this large takes too long to decode.
        if (bounds.outWidth.toLong() * bounds.outHeight > MAX_PIXELS) return null
        var sample = 1
        while (longest / (sample * 2) >= maxEdge) sample *= 2
        val decoded = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (decoded == null) return null
        val factor = maxEdge.toFloat() / max(decoded.width, decoded.height)
        val transform = upright(open).apply { if (factor < 1f) postScale(factor, factor) }
        val picture = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        if (picture !== decoded) decoded.recycle()
        return picture
    } catch (_: IOException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
}

/** Returns this same bitmap when it already fits. */
internal fun Bitmap.scaledTo(maxEdge: Int): Bitmap {
    val factor = maxEdge.toFloat() / max(width, height)
    if (factor >= 1f) return this
    return scale((width * factor).toInt().coerceAtLeast(1), (height * factor).toInt().coerceAtLeast(1))
}

/** The JPEG carries none of the source metadata, such as location. */
internal fun Bitmap.writeJpeg(out: OutputStream, quality: Int = QUALITY): Boolean = compress(Bitmap.CompressFormat.JPEG, quality, out)

/**
 * Applies the EXIF orientation as a mirror followed by a clockwise turn.
 * Decoding ignores EXIF and the re-encoded JPEG drops it, so the pixels must be turned.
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

private const val QUALITY = 85

/** 16384 x 16384, beyond any camera's resolution. */
private const val MAX_PIXELS = 16_384L * 16_384L
