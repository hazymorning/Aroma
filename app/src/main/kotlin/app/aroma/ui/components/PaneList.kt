package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

internal val SidePaneWidth: Dp = 320.dp

/** What the page beside it can show. */
@Composable
internal fun SidePane(modifier: Modifier = Modifier, rows: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    Box(modifier.fillMaxHeight()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            modifier = Modifier.fillMaxSize().selectableGroup(),
            content = rows,
        )
    }
}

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
    val ground by animateColorAsState(
        if (selected) colors.surface else colors.surface.copy(alpha = 0f),
        Motion.state(),
        label = "paneRow",
    )
    Row(
        modifier
            .clearOfBars(head = 0.dp)
            .paneRow()
            .background(ground)
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = Space.s12, vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Space.s12))
        }
        Text(name, style = AromaTheme.type.body, maxLines = 2, modifier = Modifier.weight(1f))
        if (count != null && count > 0) {
            Spacer(Modifier.width(Space.s12))
            Text(count.toString(), style = AromaTheme.type.meta)
        }
    }
}

/** Below rows with pictures the sign has their [signWidth], so that the words stand below the names. */
@Composable
internal fun PaneAddRow(label: String, onClick: () -> Unit, signWidth: Dp = Glyph.control) {
    val ink = AromaTheme.colors.ink
    Row(
        Modifier
            .clearOfBars(head = 0.dp)
            .paneRow()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(signWidth)) { DecorativeIcon(R.drawable.ic_add, ink, Modifier.onStartMargin(R.drawable.ic_add)) }
        Spacer(Modifier.width(Space.s12))
        Text(label, style = AromaTheme.type.button, color = ink)
    }
}

private fun Modifier.paneRow(): Modifier =
    padding(horizontal = PageMargin - Space.s12)
        .fillMaxWidth()
        .heightIn(min = RowHeight.oneLine)
        .clip(AromaTheme.shapes.field)
