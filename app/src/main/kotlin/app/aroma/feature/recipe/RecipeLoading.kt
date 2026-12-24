package app.aroma.feature.recipe

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LinesSkeleton
import app.aroma.ui.components.Panes
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.photoSize
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

@Composable
internal fun RecipeLoading(panes: Panes?, onBack: () -> Unit) {
    val withPhoto = !LocalWindowLayout.current.shortHeight
    if (panes != null) {
        val underHead = Modifier.windowInsetsPadding(WindowInsets.pageTop).padding(top = TopBarHeight + NavigationGap)
        TwoPanes(
            panes,
            start = {
                Column(underHead.padding(horizontal = PageMargin)) {
                    if (withPhoto) {
                        Skeleton(Modifier.padding(bottom = Space.s24).fillMaxWidth().aspectRatio(HERO_RATIO), shape = AromaTheme.shapes.box)
                    }
                    LinesSkeleton()
                }
            },
            end = { TextSkeleton(underHead) },
        )
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (withPhoto) {
                Skeleton(Modifier.photoSize(HERO_RATIO, heroMaxHeight()))
                TextSkeleton(Modifier.pageColumn().padding(top = Space.s24))
            } else {
                PageButtons(onBack, IconButtonPlace.Header)
                TextSkeleton(Modifier.pageColumn().padding(top = NavigationGap))
            }
        }
    }
}

private val TitleSkeletonHeight = 32.dp
private val FactsSkeletonHeight = 96.dp
private const val TITLE_SHARE = 0.8f
private const val BYLINE_SHARE = 0.5f

@Composable
private fun TextSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin)) {
        Skeleton(Modifier.fillMaxWidth(TITLE_SHARE).height(TitleSkeletonHeight), shape = AromaTheme.shapes.round)
        SkeletonLine(Modifier.padding(top = Space.s12).fillMaxWidth(BYLINE_SHARE))
        Skeleton(Modifier.padding(top = Space.s24).fillMaxWidth().height(FactsSkeletonHeight), shape = AromaTheme.shapes.box)
        LinesSkeleton(Modifier.padding(top = Space.s24))
    }
}
