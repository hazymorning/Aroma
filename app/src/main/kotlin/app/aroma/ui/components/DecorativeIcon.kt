package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.aroma.ui.theme.Glyph

@Composable
internal fun DecorativeIcon(
    @DrawableRes icon: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = Glyph.control,
) = Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = modifier.size(size))
