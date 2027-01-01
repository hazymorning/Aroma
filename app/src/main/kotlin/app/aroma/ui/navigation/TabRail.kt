package app.aroma.ui.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

internal val RailWidth = 104.dp
private val RailItemWidth = 80.dp
private val RailItemHeight = 62.dp
private val RailItemGap = Space.s8

/** Beside a page: the tabs, one below the other. */
@Composable
internal fun TabRail(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, onReselect: (Tab) -> Unit = {}) {
    val colors = AromaTheme.colors
    Column(
        modifier
            .fillMaxHeight()
            .width(RailWidth)
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .padding(vertical = Space.s12)
            // TalkBack reads the tabs before the page.
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            }.selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RailItemGap, Alignment.CenterVertically),
    ) {
        Tab.entries.forEach { tab ->
            val pill by animateFloatAsState(if (tab == selected) 1f else 0f, Motion.state(), label = "railPill")
            TabItem(
                tab = tab,
                selected = tab == selected,
                onSelect = onSelect,
                onReselect = onReselect,
                // In a very low window all of them get a little less.
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .size(RailItemWidth, RailItemHeight)
                        .clip(AromaTheme.shapes.thumbnail)
                        .drawBehind { drawRect(colors.raised, alpha = pill) },
            )
        }
    }
}
