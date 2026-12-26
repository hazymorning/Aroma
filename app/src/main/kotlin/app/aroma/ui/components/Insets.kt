package app.aroma.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable

val WindowInsets.Companion.pageTop: WindowInsets
    @Composable get() = safeDrawing.only(WindowInsetsSides.Top)
