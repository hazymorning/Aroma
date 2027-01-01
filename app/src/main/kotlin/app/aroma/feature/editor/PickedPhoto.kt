package app.aroma.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import app.aroma.data.AromaError
import app.aroma.data.photo.decodeUpright
import app.aroma.filesAuthority
import java.io.File
import java.io.IOException
import java.util.UUID

/** No larger than an AI needs to read it. */
fun savePickedPhoto(context: Context, uri: Uri, target: File) {
    val photo =
        try {
            decodeUpright({ context.contentResolver.openInputStream(uri) }, MAX_EDGE) ?: throw AromaError.PhotoUnreadable()
        } finally {
            forgetCameraPhoto(context, uri)
        }
    try {
        target.parentFile?.mkdirs()
        val saved = target.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        if (!saved) throw AromaError.DeviceFull()
    } catch (error: IOException) {
        throw AromaError.DeviceFull(error)
    } finally {
        photo.recycle()
    }
}

fun newCameraPhoto(context: Context): Uri {
    val file = File(context.cacheDir, "$CAMERA_FOLDER/${UUID.randomUUID()}.jpg").apply { parentFile?.mkdirs() }
    return FileProvider.getUriForFile(context, context.filesAuthority, file)
}

/** Photos picked elsewhere belong to other apps and stay. */
fun forgetCameraPhoto(context: Context, uri: Uri) {
    val isOwn = uri.authority == context.filesAuthority && uri.pathSegments.firstOrNull() == CAMERA_FOLDER
    if (isOwn) context.contentResolver.delete(uri, null, null)
}

fun forgetCameraPhotos(context: Context) {
    File(context.cacheDir, CAMERA_FOLDER).deleteRecursively()
}

private const val CAMERA_FOLDER = "camera"
private const val MAX_EDGE = 2048
private const val QUALITY = 85
