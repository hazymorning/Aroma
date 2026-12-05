package app.aroma.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.TouchTarget
import kotlin.math.roundToInt

/** First code point of [name], uppercased for the current locale; null if blank. */
@Composable
private fun initialOf(name: String?): String? =
    name?.trim()?.takeIf { it.isNotEmpty() }?.let { it.substring(0, it.offsetByCodePoints(0, 1)).uppercase(currentLocale()) }

/** User's initial in a hairline circle, or a person icon without a name. */
@Composable
fun Monogram(name: String?, size: Dp, modifier: Modifier = Modifier, style: TextStyle = AromaTheme.type.monogram) {
    val colors = AromaTheme.colors
    val initial = initialOf(name)
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .border(1.dp, colors.ink.copy(alpha = if (colors.isDark) DARK_RING else LIGHT_RING), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (initial != null) {
            Text(
                initial,
                style = style,
                color = colors.ink,
                modifier = Modifier.offset { IntOffset(0, (style.fontSize.toPx() * CAP_DROP).roundToInt()) },
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_person),
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

/** Home's entry to settings, showing the user's [Monogram]. */
@Composable
fun ProfileButton(name: String?, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(TouchTarget)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Monogram(name, IconCircle, Modifier.indication(interaction, PressTint))
    }
}

/**
 * Newsreader's capitals stand 1340 of its 2000 units over the baseline, in a line from 1470 above it to 530
 * below, so their middle sits a tenth of the size above the line's. Lowered by that, they sit in the circle's.
 */
private const val CAP_DROP = 0.1f

/** Ring alpha: a little firmer than a separator so the circle reads. */
private const val LIGHT_RING = 0.18f
private const val DARK_RING = 0.24f
