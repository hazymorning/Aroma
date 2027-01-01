package app.aroma.ui.theme

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** The clock and the other signs of the system. They are light on a dark page, and on a photo or cover beneath them. */
@Stable
class SystemBars internal constructor(window: Window) {
    private val controller = WindowCompat.getInsetsController(window, window.decorView)

    /** Pages with a wish of their own, the newest last. While one page turns into another there are two. */
    private val pages = mutableListOf<Page>()

    /** What the page wishes, for the window of a sheet that lies over it and would set the signs anew. */
    internal val pageStatus: Boolean? get() = pages.lastOrNull()?.status

    internal var dark = false
        set(value) {
            field = value
            show()
        }

    internal class Page {
        var status: Boolean? = null
        var navigation = false
    }

    internal fun enter(page: Page) {
        if (page !in pages) pages += page
        show()
    }

    internal fun leave(page: Page) {
        if (pages.remove(page)) show()
    }

    internal fun show() {
        controller.isAppearanceLightStatusBars = !(pageStatus ?: dark)
        controller.isAppearanceLightNavigationBars = !dark && pages.lastOrNull()?.navigation != true
    }
}

val LocalSystemBars = staticCompositionLocalOf<SystemBars?> { null }

/**
 * Light signs for as long as this page is shown, because it is dark under the [status] bar or under the [navigation] bar.
 * Null leaves the status bar to the theme, and false asks for dark signs in the dark theme, too.
 */
@Composable
internal fun LightSigns(status: Boolean?, navigation: Boolean = false) {
    val bars = LocalSystemBars.current ?: return
    val page = remember { SystemBars.Page() }
    SideEffect {
        page.status = status
        page.navigation = navigation
        bars.show()
    }
    DisposableEffect(bars) {
        bars.enter(page)
        onDispose { bars.leave(page) }
    }
    LifecycleResumeEffect(bars) {
        bars.enter(page)
        onPauseOrDispose { bars.leave(page) }
    }
}
