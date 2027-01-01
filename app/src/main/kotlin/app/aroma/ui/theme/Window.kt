package app.aroma.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class WindowWidth {
    Compact,
    Medium,
    Expanded,
    Large,
    ;

    companion object {
        fun of(width: Dp): WindowWidth =
            when {
                width < 600.dp -> Compact
                width < 840.dp -> Medium
                width < 1200.dp -> Expanded
                else -> Large
            }
    }
}

@Immutable
data class WindowLayout(val width: WindowWidth, val shortHeight: Boolean) {
    val tabsAtSide: Boolean get() = width >= WindowWidth.Medium
    val anchoredMenus: Boolean get() = width >= WindowWidth.Medium
    val twoPanes: Boolean get() = width >= WindowWidth.Expanded
    val listBesideDetail: Boolean get() = twoPanes && !shortHeight

    /** Whether the actions of a page stand in its head row. Everywhere else they have a bar at the bottom. */
    val actionsInHead: Boolean get() = twoPanes || (shortHeight && width >= WindowWidth.Medium)
    val wide: Boolean get() = width >= WindowWidth.Large

    companion object {
        val Phone = WindowLayout(WindowWidth.Compact, shortHeight = false)
        val ShortHeight: Dp = 480.dp

        fun of(width: Dp, height: Dp): WindowLayout = WindowLayout(WindowWidth.of(width), height < ShortHeight)
    }
}

val LocalWindowLayout = compositionLocalOf { WindowLayout.Phone }

@Composable
internal fun rememberWindowLayout(): WindowLayout {
    val window = LocalWindowInfo.current
    val layout by remember(window) { derivedStateOf { window.containerDpSize.let { WindowLayout.of(it.width, it.height) } } }
    return layout
}
