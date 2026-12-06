package app.aroma.testing

import android.os.Looper
import org.robolectric.Shadows.shadowOf
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Idles the main looper until [done], sleeping in between so background work and servers can proceed. */
internal fun until(done: () -> Boolean) {
    val deadline = TimeSource.Monotonic.markNow() + 10.seconds
    while (true) {
        shadowOf(Looper.getMainLooper()).idle()
        if (done()) return
        check(deadline.hasNotPassedNow()) { "Gave up waiting" }
        Thread.sleep(1)
    }
}
