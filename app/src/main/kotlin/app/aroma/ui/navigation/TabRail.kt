package app.aroma.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Space

internal val RailWidth = 104.dp
private val RailItemHeight = 64.dp
private val RailItemTop = (RailItemHeight - TabFaceHeight) / 2

private val RailItemGap = Space.s8

@Composable
internal fun TabRail(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, onReselect: (Tab) -> Unit = {}) {
    Box(
        modifier
            .fillMaxHeight()
            .width(RailWidth)
            .background(AromaTheme.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            // TalkBack reads the tabs before the page.
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .tabPill(selected) { place ->
                    Offset((size.width - PillWidth.toPx()) / 2, (RailItemHeight + RailItemGap).toPx() * place + RailItemTop.toPx())
                }.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(RailItemGap),
        ) {
            Tab.entries.forEach { tab ->
                TabItem(
                    tab = tab,
                    selected = tab == selected,
                    onSelect = onSelect,
                    onReselect = onReselect,
                    modifier = Modifier.fillMaxWidth().height(RailItemHeight).padding(top = RailItemTop),
                )
            }
        }
    }
}
