package app.aroma.testing

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

fun jpeg(color: Int = 0xFFC8A165.toInt()): ByteArray {
    val out = ByteArrayOutputStream()
    val picture = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
    picture.eraseColor(color)
    picture.compress(Bitmap.CompressFormat.JPEG, 90, out)
    return out.toByteArray()
}
