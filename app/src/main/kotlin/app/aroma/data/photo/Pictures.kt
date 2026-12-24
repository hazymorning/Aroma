@file:Suppress("ExifInterface")

package app.aroma.data.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.core.graphics.scale
import java.io.InputStream
import kotlin.math.max

internal fun decodeUpright(open: () -> InputStream?, maxEdge: Int): Bitmap? {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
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
    } catch (_: Exception) {
        return null
    }
}

internal fun Bitmap.scaledTo(maxEdge: Int): Bitmap {
    val factor = maxEdge.toFloat() / max(width, height)
    if (factor >= 1f) return this
    return scale((width * factor).toInt().coerceAtLeast(1), (height * factor).toInt().coerceAtLeast(1))
}

private fun upright(open: () -> InputStream?): Matrix {
    val orientation =
        try {
            open()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (_: Exception) {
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

/** More than any camera takes. Opening such a picture would take too long. */
private const val MAX_PIXELS = 16_384L * 16_384L
