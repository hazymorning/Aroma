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

/** Wide enough for the longest name, "Wochenplan", at 130 % font size. */
internal val RailWidth = 104.dp

/** One tab's touch target; at 100 % font size its pill and name sit centred in it. */
private val RailItemHeight = 64.dp

/** Fixed, so a tab's pill stays where the rail draws the selection while a larger name grows down. */
private val RailItemTop = (RailItemHeight - TabFaceHeight) / 2

private val RailItemGap = Space.s8

/**
 * The tabs at the window's side, from 600 dp, where the page leaves room beside its column. On the page's paper,
 * without a shadow, since nothing scrolls beneath it. The tabs stand in the middle of the height, where a thumb
 * reaches them on a tablet held at its sides, and TalkBack reads them before the page.
 */
@Composable
internal fun TabRail(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, onReselect: (Tab) -> Unit = {}) {
    Box(
        modifier
            .fillMaxHeight()
            .width(RailWidth)
            .background(AromaTheme.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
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
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(RailItemHeight)
                            .padding(top = RailItemTop),
                )
            }
        }
    }
}
