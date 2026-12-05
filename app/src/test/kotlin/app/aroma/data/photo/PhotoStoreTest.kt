package app.aroma.data.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.aroma.core.model.PhotoSize
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** The photos the phone keeps: of any camera, and nothing that only claims to be a picture of more pixels than any camera takes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `a picture of more pixels than any camera takes is no photo, a camera's picture is one`() =
        runBlocking {
            val store = PhotoStore(temp.newFolder("photos"))
            val claim = png(width = 20_000, height = 20_000)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(claim, 0, claim.size, bounds)
            assertEquals("the picture says how large it is", 20_000, bounds.outWidth)

            assertNull(store.save(claim))
            assertTrue(store.ids().isEmpty())

            val photo = store.save(jpeg())
            assertNotNull(photo)
            assertTrue(store.has(photo!!, PhotoSize.Full))
            assertTrue(store.has(photo, PhotoSize.Small))
        }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap
            .createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(COLOR) }
            .compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    /** The start of a PNG of [width] by [height] pixels: what it says of itself, and a first row of its pixels. */
    private fun png(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        val header =
            ByteArrayOutputStream().also { bytes ->
                DataOutputStream(bytes).apply {
                    writeInt(width)
                    writeInt(height)
                    write(byteArrayOf(BIT_DEPTH, TRUE_COLOR, 0, 0, 0))
                }
            }
        data.chunk("IHDR", header.toByteArray())
        val row = ByteArray(1 + width * RGB)
        val packed = ByteArray(row.size)
        val length =
            Deflater().run {
                setInput(row)
                finish()
                deflate(packed).also { end() }
            }
        data.chunk("IDAT", packed.copyOf(length))
        data.chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun DataOutputStream.chunk(type: String, body: ByteArray) {
        writeInt(body.size)
        val named = type.toByteArray() + body
        write(named)
        writeInt(CRC32().apply { update(named) }.value.toInt())
    }

    private companion object {
        const val WIDTH = 64
        const val HEIGHT = 48
        const val COLOR = 0xFFC8A165.toInt()
        const val QUALITY = 90
        const val BIT_DEPTH: Byte = 8
        const val TRUE_COLOR: Byte = 2
        const val RGB = 3
    }
}
