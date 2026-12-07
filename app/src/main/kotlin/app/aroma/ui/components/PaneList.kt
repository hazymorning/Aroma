package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

/**
 * A row of a list beside the page, such as the shopping lists or the recipe collections, with an optional
 * [leading] picture and the [count] of what it holds. The [selected] row stands on sage, as the chosen tab does.
 */
@Composable
fun PaneRow(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val ground by animateColorAsState(if (selected) colors.accentSoft else Color.Transparent, Motion.state(), label = "paneRow")
    Row(
        modifier
            .paneRow()
            .background(ground)
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = BoxPadding, vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Space.s12))
        }
        Text(name, style = AromaTheme.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null && count > 0) {
            Spacer(Modifier.width(Space.s12))
            Text(count.toString(), style = AromaTheme.type.meta)
        }
    }
}

/** The last row of such a list, which starts another: a sage plus and its [label]. */
@Composable
fun PaneAddRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = AromaTheme.colors.accent
    Row(
        modifier
            .paneRow()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = BoxPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = accent, modifier = Modifier.size(Glyph.control))
        Spacer(Modifier.width(Space.s12))
        Text(label, style = AromaTheme.type.label, color = accent)
    }
}

/** On the page margin like a box, its words inset as in one. */
private fun Modifier.paneRow(): Modifier =
    padding(horizontal = PageMargin)
        .fillMaxWidth()
        .heightIn(min = RowHeight.oneLine)
        .clip(RoundedCornerShape(Radius.box))
