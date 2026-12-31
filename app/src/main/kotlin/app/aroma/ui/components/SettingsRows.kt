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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

/**
 * A row on a card or a page. One with a [chevron] leads to a page or a sheet, one that [acts] does something at once, and one
 * without [onClick] only tells. After a [value] stands a [trailing] sign, as close as the chevron would be. The lines between
 * rows are drawn by whoever lists them.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    acts: Boolean = false,
    chevron: Boolean = onClick != null && !acts,
    titleColor: Color = AromaTheme.colors.ink,
    descriptionColor: Color = AromaTheme.colors.inkSecondary,
    trailing: (@Composable () -> Unit)? = null,
) {
    val type = AromaTheme.type
    val tap = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .then(tap)
                .padding(horizontal = LocalRowInset.current, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            DecorativeIcon(icon, titleColor)
            Spacer(Modifier.width(Space.s16))
        }
        Column(Modifier.weight(1f)) {
            when {
                value != null -> TitleAndValue(title, titleColor, value)
                else -> Text(title, if (acts) type.button else type.body, color = titleColor)
            }
            if (description != null) Text(description, type.bodySmall, Modifier.padding(top = 1.dp), descriptionColor)
        }
        if (trailing != null) {
            Spacer(Modifier.width(if (value != null) Space.s8 else Space.s16))
            trailing()
        } else if (chevron) {
            Spacer(Modifier.width(Space.s8))
            Chevron()
        }
    }
}

/** At the end of a row that leads somewhere. */
@Composable
internal fun Chevron(modifier: Modifier = Modifier) =
    DecorativeIcon(
        R.drawable.ic_chevron_right,
        AromaTheme.colors.inkTertiary,
        modifier.onEndMargin(R.drawable.ic_chevron_right, Glyph.meta),
        Glyph.meta,
    )

/** The [value] gets what the [title] leaves of the line, and half of it where both are long. */
@Composable
private fun TitleAndValue(title: String, titleColor: Color, value: String) {
    Layout(
        content = {
            Text(title, AromaTheme.type.body, color = titleColor)
            Text(value, AromaTheme.type.bodySmall, textAlign = TextAlign.End)
        },
    ) { (name, choice), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val room = constraints.maxWidth - Space.s16.roundToPx()
        val end = choice.measure(loose.copy(maxWidth = maxOf(room - name.maxIntrinsicWidth(loose.maxHeight), room / 2)))
        val start = name.measure(loose.copy(maxWidth = room - end.width))
        val height = maxOf(start.height, end.height)
        layout(constraints.maxWidth, height) {
            start.placeRelative(0, (height - start.height) / 2)
            end.placeRelative(constraints.maxWidth - end.width, (height - end.height) / 2)
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
) {
    SettingsRow(
        title = title,
        icon = icon,
        description = description,
        modifier = modifier.checks(checked, role = Role.Switch) { onCheckedChange(!checked) },
        trailing = { AromaSwitch(checked) },
    )
}

/** The last row of a list that can hold one more. */
@Composable
internal fun AddRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight.oneLine)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = LocalRowInset.current, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(R.drawable.ic_add, AromaTheme.colors.ink)
        Spacer(Modifier.width(Space.s16))
        Text(title, AromaTheme.type.button)
    }
}
