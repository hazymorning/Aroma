package app.aroma.data.photo

import android.graphics.BitmapFactory
import app.aroma.core.model.PhotoSize
import app.aroma.testing.jpeg
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

@RunWith(RobolectricTestRunner::class)
class PhotoStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `a picture of more pixels than any camera takes is no photo, a camera's picture is one`() =
        runBlocking {
            val folder = temp.newFolder("photos")
            val store = PhotoStore(folder)
            val claim = png(width = 20_000, height = 20_000)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(claim, 0, claim.size, bounds)
            assertEquals("the picture says how large it is", 20_000, bounds.outWidth)

            assertNull(store.save(claim))
            assertEquals(0, folder.list()!!.size)

            val photo = checkNotNull(store.save(jpeg()))
            assertTrue(store.has(photo, PhotoSize.Full))
            assertTrue(store.has(photo, PhotoSize.Small))
        }

    private fun png(width: Int, height: Int): ByteArray {
        val header =
            ByteBuffer
                .allocate(13)
                .putInt(width)
                .putInt(height)
                .put(BIT_DEPTH)
                .put(TRUE_COLOR)
        val row = ByteArrayOutputStream()
        DeflaterOutputStream(row).use { it.write(ByteArray(1 + width * 3)) }
        val picture = ByteArrayOutputStream()
        DataOutputStream(picture).run {
            write("\u0089PNG\r\n\u001A\n".toByteArray(Charsets.ISO_8859_1))
            chunk("IHDR", header.array())
            chunk("IDAT", row.toByteArray())
            chunk("IEND", ByteArray(0))
        }
        return picture.toByteArray()
    }

    private fun DataOutputStream.chunk(type: String, body: ByteArray) {
        val named = type.toByteArray() + body
        writeInt(body.size)
        write(named)
        writeInt(CRC32().apply { update(named) }.value.toInt())
    }

    private companion object {
        const val BIT_DEPTH: Byte = 8
        const val TRUE_COLOR: Byte = 2
    }
}
