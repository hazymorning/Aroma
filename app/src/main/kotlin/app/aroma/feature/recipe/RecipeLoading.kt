package app.aroma.feature.recipe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.HeadSkeleton
import app.aroma.ui.components.Panes
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.showsLate
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

/** The page with its headings and lines in place, down to the edge of the window. The photo and the words are still missing. */
@Composable
internal fun RecipeLoading(panes: Panes?, hero: Boolean) {
    val cut = Modifier.showsLate().wrapContentHeight(Alignment.Top, unbounded = true)
    val underHead = Modifier.padding(top = topBarInset()).then(cut)
    if (panes != null) {
        TwoPanes(
            panes,
            start = {
                Column(underHead) {
                    if (!LocalWindowLayout.current.shortHeight) {
                        val place = Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = Space.s16)
                        Skeleton(place.photoSize(1f, headHeight(PANE_SHARE)), AromaTheme.shapes.large)
                    }
                    IngredientsSkeleton(Modifier.padding(top = Space.s32))
                }
            },
            end = {
                Column(underHead) {
                    AboutSkeleton(Modifier.padding(top = Space.s16))
                    StepsSkeleton(Modifier.padding(top = SectionGap))
                }
            },
        )
    } else {
        Column(if (hero) cut else underHead, horizontalAlignment = Alignment.CenterHorizontally) {
            if (hero) {
                Box(Modifier.fillMaxWidth().height(heroHeight(photo = true))) {
                    HeadSkeleton(Modifier.matchParentSize())
                    AboutSkeleton(Modifier.pageColumn().align(Alignment.BottomCenter).padding(bottom = Space.s24))
                }
            } else {
                AboutSkeleton(Modifier.pageColumn().padding(top = Space.s16))
            }
            IngredientsSkeleton(Modifier.pageColumn().padding(top = SectionGap))
            StepsSkeleton(Modifier.pageColumn().padding(top = SectionGap))
        }
    }
}

/** The name, and what stands below it. */
@Composable
private fun AboutSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = PageMargin)) {
        NameShares.forEach { Skeleton(Modifier.padding(vertical = Space.s4).fillMaxWidth(it).height(NameHeight), AromaTheme.shapes.round) }
        SkeletonLine(Modifier.padding(top = Space.s12).fillMaxWidth(META_SHARE))
    }
}

@Composable
private fun IngredientsSkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_ingredients))
        listOf(0.5f, 0.35f, 0.7f, 0.45f, 0.6f).forEachIndexed { index, share ->
            if (index > 0) Separator()
            Row(
                Modifier.fillMaxWidth().height(RowHeight.oneLine).padding(horizontal = PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(AmountColumnWidth)) { SkeletonLine(Modifier.width(AmountWidth)) }
                SkeletonLine(Modifier.fillMaxWidth(share))
            }
        }
    }
}

@Composable
private fun StepsSkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_steps))
        repeat(STEPS) {
            Column(Modifier.fillMaxWidth().padding(start = PageMargin + StepIndent, end = PageMargin, bottom = Space.s24)) {
                listOf(1f, 0.9f, 0.5f).forEach { SkeletonLine(Modifier.padding(vertical = Space.s8).fillMaxWidth(it)) }
            }
        }
    }
}

private val NameHeight = 30.dp
private val NameShares = listOf(0.8f, 0.5f)
private const val META_SHARE = 0.4f
private val AmountColumnWidth = 94.dp
private val AmountWidth = 48.dp
private val StepIndent = 38.dp
private const val STEPS = 3
