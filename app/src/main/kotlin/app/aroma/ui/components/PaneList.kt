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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

@Composable
internal fun SidePane(modifier: Modifier = Modifier, top: Dp = 0.dp, rows: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    Box(modifier.fillMaxHeight()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = top, bottom = LocalBottomBarInset.current + EndSpace),
            modifier = Modifier.fillMaxSize().selectableGroup(),
            content = rows,
        )
        StatusBarEdge(scrolled = list::scrolledBeneath)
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
        if (selected) colors.accentSoft else colors.accentSoft.copy(alpha = 0f),
        Motion.state(),
        label = "paneRow",
    )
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
        Text(name, style = AromaTheme.type.body, maxLines = 2, modifier = Modifier.weight(1f))
        if (count != null && count > 0) {
            Spacer(Modifier.width(Space.s12))
            Text(count.toString(), style = AromaTheme.type.meta)
        }
    }
}

@Composable
internal fun PaneAddRow(label: String, onClick: () -> Unit) {
    val accent = AromaTheme.colors.accent
    Row(
        Modifier.paneRow().clickable(role = Role.Button, onClick = onClick).padding(horizontal = BoxPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(R.drawable.ic_add, accent)
        Spacer(Modifier.width(Space.s12))
        Text(label, style = AromaTheme.type.label, color = accent)
    }
}

private fun Modifier.paneRow(): Modifier =
    padding(horizontal = PageMargin)
        .fillMaxWidth()
        .heightIn(min = RowHeight.oneLine)
        .clip(RoundedCornerShape(Radius.box))
