// From Android 8 on, the platform's ExifInterface reads a photo's orientation as well as androidx's,
// which is not among Aroma's libraries.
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
 * The picture [open] reads, upright as the camera was held and at most [maxEdge] on its longest side;
 * null where it cannot be read. It is decoded at the smallest power-of-two fraction of its size that
 * still covers [maxEdge], so a photo of many megapixels never fills the memory.
 */
internal fun decodeUpright(open: () -> InputStream?, maxEdge: Int): Bitmap? {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        // More pixels than any camera takes would take long to decode, however small the picture is read.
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

/** [this] at most [maxEdge] on its longest side; itself where it is that small already. */
internal fun Bitmap.scaledTo(maxEdge: Int): Bitmap {
    val factor = maxEdge.toFloat() / max(width, height)
    if (factor >= 1f) return this
    return scale((width * factor).toInt().coerceAtLeast(1), (height * factor).toInt().coerceAtLeast(1))
}

/** Writes [this] as a JPEG, which carries none of the metadata the picture came with, such as where it was taken. */
internal fun Bitmap.writeJpeg(out: OutputStream, quality: Int = QUALITY): Boolean = compress(Bitmap.CompressFormat.JPEG, quality, out)

/**
 * Turns a photo upright: cameras save what the sensor saw and note in the photo's EXIF data how
 * they were held, as a mirroring and then a turn clockwise. Decoding ignores the note, and the
 * JPEG written afterwards has none.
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

/** 16384 by 16384 pixels, beyond the largest camera's photos. */
private const val MAX_PIXELS = 16_384L * 16_384L
