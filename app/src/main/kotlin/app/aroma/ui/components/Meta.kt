package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.aroma.core.format.SEPARATOR
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Space

@Composable
fun MetaLine(
    items: List<String>,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    color: Color = AromaTheme.colors.inkSecondary,
    maxLines: Int = 1,
) {
    val text = items.filter { it.isNotBlank() }.joinToString(SEPARATOR)
    if (text.isEmpty()) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            DecorativeIcon(icon, color, size = Glyph.meta)
            Spacer(Modifier.width(Space.s4 + 2.dp))
        }
        Text(text, style = AromaTheme.type.meta, color = color, maxLines = maxLines)
    }
}
