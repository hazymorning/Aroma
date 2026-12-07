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

/**
 * Material's window width classes. Aroma decides by the window it has, never by the device: a tablet beside
 * another app is as narrow as a phone, and a phone held sideways is wider than a tablet held upright.
 */
enum class WindowWidth {
    /** Under 600 dp: a phone held upright, a tablet shared with another app. */
    Compact,

    /** 600 to 839 dp: a tablet held upright, an unfolded foldable. */
    Medium,

    /** 840 to 1199 dp: a phone held sideways, a small tablet held sideways. */
    Expanded,

    /** 1200 to 1599 dp: a tablet held sideways, a laptop's window. */
    Large,

    /** From 1600 dp: a large desktop window. */
    ExtraLarge,
    ;

    companion object {
        fun of(width: Dp): WindowWidth =
            when {
                width < 600.dp -> Compact
                width < 840.dp -> Medium
                width < 1200.dp -> Expanded
                width < 1600.dp -> Large
                else -> ExtraLarge
            }
    }
}

/**
 * What the window's size means for every page. Holds classes rather than sizes, so it changes only where a
 * threshold is crossed, not with every step of a window being dragged wider.
 */
@Immutable
data class WindowLayout(val width: WindowWidth, val shortHeight: Boolean) {
    /** From 600 dp the tabs stand at the side, in room the page leaves beside its column anyway. */
    val tabsAtSide: Boolean get() = width >= WindowWidth.Medium

    /** A held item opens its actions as a menu beside it, not as a sheet at the bottom, far from the finger. */
    val anchoredMenus: Boolean get() = width >= WindowWidth.Medium

    /**
     * From 600 dp a page's actions float in its bottom corner, only as wide as their buttons, and the page shows
     * beside them. Narrower, a bar across the window gives the main button the most room for its words.
     */
    val floatingActions: Boolean get() = width >= WindowWidth.Medium

    /** From 840 dp a page with two kinds of content, such as ingredients and steps, shows them side by side. */
    val twoPanes: Boolean get() = width >= WindowWidth.Expanded

    /** A list beside what it opens, such as the shopping lists, also needs the height to show both. */
    val listBesideDetail: Boolean get() = twoPanes && !shortHeight

    /** From 1200 dp the library shows its collections beside the grid, and the plan its whole week. */
    val wide: Boolean get() = width >= WindowWidth.Large

    companion object {
        /** A phone held upright, until the window is measured. */
        val Phone = WindowLayout(WindowWidth.Compact, shortHeight = false)

        /** Under this height, as on a phone held sideways, there is no room for photos or bars across the page. */
        val ShortHeight: Dp = 480.dp

        fun of(width: Dp, height: Dp): WindowLayout = WindowLayout(WindowWidth.of(width), height < ShortHeight)
    }
}

val LocalWindowLayout = compositionLocalOf { WindowLayout.Phone }

/** The layout for the window this composition draws in; dragging the window recomposes only at a threshold. */
@Composable
internal fun rememberWindowLayout(): WindowLayout {
    val window = LocalWindowInfo.current
    val layout by remember(window) { derivedStateOf { window.containerDpSize.let { WindowLayout.of(it.width, it.height) } } }
    return layout
}
