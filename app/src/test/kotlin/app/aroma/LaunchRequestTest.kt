package app.aroma

import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LaunchRequestTest {
    @Test
    fun `a shared link is imported once, and not again when Aroma is opened from the recent apps`() {
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://example.com/soup")
        assertEquals(LaunchRequest.Import("https://example.com/soup"), LaunchRequest.from(share))
        assertNull(LaunchRequest.from(share.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test
    fun `styled text comes in like plain text`() {
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SpannableString("2 Eier"))
        assertEquals(LaunchRequest.Shared("2 Eier"), LaunchRequest.from(share))
    }

    @Test
    fun `a file path is no photo, since it could lead to Aroma's own files`() {
        val own = Uri.parse("file:///data/user/0/app.aroma/files/settings")
        assertNull(LaunchRequest.from(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, own)))
    }
}
