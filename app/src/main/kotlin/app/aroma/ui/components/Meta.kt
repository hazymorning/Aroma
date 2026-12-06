package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Space

/** Facts joined by [SEPARATOR]; renders nothing when all [items] are blank. */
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
            Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(Glyph.meta))
            Spacer(Modifier.width(Space.s4))
        }
        Text(text, style = AromaTheme.type.meta, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Middle dot separator; the no-break space before it stops a line from starting with the dot. */
const val SEPARATOR = "\u00A0· "
