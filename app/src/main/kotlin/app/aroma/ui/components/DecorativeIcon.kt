package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.aroma.R
import app.aroma.ui.theme.Glyph

@Composable
internal fun DecorativeIcon(
    @DrawableRes icon: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = Glyph.control,
) = Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = modifier.size(size))

/** Moves a sign outwards by the empty rim of its drawing, so that its strokes stand on the margin. */
internal fun Modifier.onStartMargin(
    @DrawableRes icon: Int,
    size: Dp = Glyph.control,
): Modifier = offset(x = -size * rim(icon).start)

internal fun Modifier.onEndMargin(
    @DrawableRes icon: Int,
    size: Dp = Glyph.control,
): Modifier = offset(x = size * rim(icon).end)

private class Rim(val start: Float, val end: Float)

private fun rim(
    @DrawableRes icon: Int,
): Rim =
    when (icon) {
        R.drawable.ic_chevron_right -> Rim(9.5f / GRID, 7.75f / GRID)
        R.drawable.ic_chevron_left -> Rim(7.75f / GRID, 9.5f / GRID)
        R.drawable.ic_expand_more, R.drawable.ic_close -> Rim(5.75f / GRID, 5.75f / GRID)
        R.drawable.ic_arrow_up_right -> Rim(7f / GRID, 7f / GRID)
        R.drawable.ic_pause -> Rim(8.75f / GRID, 8.75f / GRID)
        R.drawable.ic_play_arrow -> Rim(7.5f / GRID, 5f / GRID)
        R.drawable.ic_drag_handle -> Rim(7.25f / GRID, 7.25f / GRID)
        R.drawable.ic_more_horiz -> Rim(4.75f / GRID, 4.75f / GRID)
        R.drawable.ic_visibility, R.drawable.ic_visibility_off -> Rim(2f / GRID, 2f / GRID)
        R.drawable.ic_error -> Rim(3f / GRID, 3f / GRID)
        R.drawable.ic_archive -> Rim(3.25f / GRID, 3.25f / GRID)
        else -> Rim(4.25f / GRID, 4.25f / GRID)
    }

/** The side of the square all signs are drawn in. */
private const val GRID = 24f
