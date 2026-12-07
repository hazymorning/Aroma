package app.aroma.ui.navigation

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

/** Wide enough for the longest name, "Wochenplan", at 130 % font size. */
internal val RailWidth = 104.dp

/** One tab's touch target; its pill and name sit centred in it. */
private val RailItemHeight = 64.dp

private val RailItemGap = Space.s8

/**
 * The tabs at the window's side, from 600 dp, where the page leaves room beside its column. On the page's paper,
 * without a shadow, since nothing scrolls beneath it. The tabs stand in the middle of the height, where a thumb
 * reaches them on a tablet held at its sides, and TalkBack reads them before the page.
 */
@Composable
internal fun TabRail(selected: Tab?, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, onReselect: (Tab) -> Unit = {}) {
    val colors = AromaTheme.colors
    val index = Tab.entries.indexOf(selected)
    val pillAt by animateFloatAsState(index.coerceAtLeast(0).toFloat(), Motion.state(), label = "railPill")
    Box(
        modifier
            .fillMaxHeight()
            .width(RailWidth)
            .background(colors.background)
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
                .drawBehind {
                    if (index < 0) return@drawBehind
                    val pill = Size(PillWidth.toPx(), PillHeight.toPx())
                    val slot = (RailItemHeight + RailItemGap).toPx()
                    val top = (RailItemHeight - TabFaceHeight).toPx() / 2
                    drawRoundRect(
                        colors.accentSoft,
                        Offset((size.width - pill.width) / 2, slot * pillAt + top),
                        pill,
                        CornerRadius(pill.height / 2),
                    )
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
                            .height(RailItemHeight),
                    arrangement = Arrangement.Center,
                )
            }
        }
    }
}
