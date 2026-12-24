package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null,
    titleColor: Color = AromaTheme.colors.ink,
    onSheet: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val tap = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier =
            modifier
                .padding(horizontal = if (onSheet) PageMargin - BoxPadding else 0.dp)
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .then(tap)
                .padding(horizontal = BoxPadding, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.heightIn(min = SwitchHeight), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    DecorativeIcon(icon, colors.inkSecondary)
                    Spacer(Modifier.width(Space.s16))
                }
                Text(title, style = AromaTheme.type.body, color = titleColor, modifier = Modifier.weight(1f))
                if (value != null) {
                    Spacer(Modifier.width(Space.s16))
                    Text(
                        value,
                        style = AromaTheme.type.meta,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = ValueWidth),
                    )
                }
                if (chevron && trailing == null) {
                    Spacer(Modifier.width(Space.s4))
                    DecorativeIcon(R.drawable.ic_chevron_right, colors.inkSecondary)
                }
            }
            if (description != null) {
                Text(
                    description,
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.padding(start = if (icon != null) Glyph.control + Space.s16 else 0.dp),
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Space.s16))
            trailing()
        }
    }
}

val SettingsTextEdge: Dp = BoxPadding + Glyph.control + Space.s16

private val ValueWidth = 160.dp

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
    onSheet: Boolean = false,
) {
    SettingsRow(
        title = title,
        icon = icon,
        description = description,
        onSheet = onSheet,
        modifier = modifier.checks(checked, role = Role.Switch) { onCheckedChange(!checked) },
        trailing = { AromaSwitch(checked) },
    )
}

@Composable
internal fun AddRow(title: String, onClick: () -> Unit, onSheet: Boolean = false) {
    SettingsRow(
        title = title,
        icon = R.drawable.ic_add,
        onClick = onClick,
        chevron = false,
        titleColor = AromaTheme.colors.accent,
        onSheet = onSheet,
    )
}
