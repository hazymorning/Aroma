package app.aroma.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable

/**
 * What a page keeps clear at the top of the window: the status bar, the caption bar of a desktop window, or a
 * camera cutout. A desktop window has no status bar, so [WindowInsets.Companion.statusBars] would leave the head
 * under its caption bar.
 */
val WindowInsets.Companion.pageTop: WindowInsets
    @Composable get() = safeDrawing.only(WindowInsetsSides.Top)
