package app.aroma.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.layeredShadow
import java.util.Locale

@Composable
@ReadOnlyComposable
internal fun initialOf(name: String?): String? = initialOf(name, currentLocale())

internal fun initialOf(name: String?, locale: Locale): String? =
    name?.trim()?.takeIf { it.isNotEmpty() }?.let { it.substring(0, it.offsetByCodePoints(0, 1)).uppercase(locale) }

/** The first letter of a name in a circle, or a person while there is no name. */
@Composable
fun Monogram(
    name: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = AromaTheme.type.monogram,
    color: Color = AromaTheme.colors.ink,
) {
    val initial = initialOf(name)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (initial != null) Text(initial, style, color = color) else DecorativeIcon(R.drawable.ic_person, color)
    }
}

@Composable
internal fun ProfileButton(name: String?, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(TouchTarget)
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        val colors = headGlass()
        val button = Modifier.size(HeadButton).layeredShadow(AromaTheme.shadows.button, CircleShape).glass(CircleShape, colors)
        Monogram(name, button.indication(interaction, PressTint).clearAndSetSemantics {}, color = colors.ink)
    }
}
