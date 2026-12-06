package app.aroma.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.ContentMaxWidth
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import kotlin.math.max

/**
 * Recipe cards, two columns on a phone and more on wider screens, or a list when [asRows].
 * Rows are keyed by all their cards, so a changed row fades instead of gliding with swapped cards.
 * While there are no recipes, [empty] takes the grid's place, given the width of a card.
 */
@Composable
fun RecipeGrid(
    recipes: List<RecipeSummary>,
    onOpen: (RecipeSummary) -> Unit,
    onLongPress: (RecipeSummary) -> Unit,
    state: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    asRows: Boolean = false,
    empty: (@Composable (cardWidth: Dp) -> Unit)? = null,
    header: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val room = minOf(maxWidth, ContentMaxWidth) - PageMargin * 2
        val columns = gridColumns(room)
        val cardWidth = (room - GridColumnGap * (columns - 1)) / columns
        val rows = remember(recipes, columns) { recipes.chunked(columns) }
        LazyColumn(state = state, contentPadding = contentPadding, horizontalAlignment = Alignment.CenterHorizontally) {
            header()
            if (recipes.isEmpty() && empty != null) {
                item(key = "empty") {
                    Box(
                        Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = PageMargin)
                            .animateRow(this),
                    ) { empty(cardWidth) }
                }
            }
            if (asRows) {
                itemsIndexed(recipes, key = { _, recipe -> "row-${recipe.id}" }, contentType = { _, _ -> "row" }) { index, recipe ->
                    RecipeRow(
                        recipe = recipe,
                        onClick = { onOpen(recipe) },
                        onLongClick = { onLongPress(recipe) },
                        modifier =
                            Modifier
                                .widthIn(max = ContentMaxWidth)
                                .fillMaxWidth()
                                .padding(horizontal = PageMargin)
                                .padding(top = if (index == 0) 0.dp else Space.s12)
                                .animateRow(this),
                    )
                }
            }
            if (!asRows) {
                itemsIndexed(rows, key = {
                    _,
                    row,
                    ->
                    row.joinToString(",", prefix = "cards-") { it.id }
                }, contentType = { _, _ -> "cards" }) {
                    index,
                    row,
                    ->
                    val lines = rememberTitleLines(row.map { it.name }, cardWidth)
                    Row(
                        Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = PageMargin)
                            .padding(top = if (index == 0) 0.dp else GridRowGap)
                            .animateRow(this),
                        horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
                    ) {
                        row.forEach { recipe ->
                            RecipeCard(
                                recipe = recipe,
                                onClick = { onOpen(recipe) },
                                onLongClick = { onLongPress(recipe) },
                                saved = recipe.isFavorite,
                                titleLines = lines,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** At least two columns, more while each card keeps [GridCardMinWidth]. */
private fun gridColumns(room: Dp): Int = max(2, ((room + GridColumnGap) / (GridCardMinWidth + GridColumnGap)).toInt())

private val GridCardMinWidth = 160.dp

/** Loading placeholders for one row of cards. */
@Composable
fun SkeletonCards(columns: Int, modifier: Modifier = Modifier) {
    Row(
        modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = PageMargin),
        horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
    ) {
        repeat(columns) {
            Column(Modifier.weight(1f)) {
                Skeleton(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(CARD_SKELETON),
                    shape = AromaTheme.shapes.cardImage,
                )
                SkeletonLine(
                    Modifier
                        .padding(top = Space.s12)
                        .fillMaxWidth(TITLE_SHARE),
                )
                SkeletonLine(
                    Modifier
                        .padding(top = Space.s8)
                        .fillMaxWidth(META_SHARE),
                )
                Spacer(Modifier.height(Space.s4))
            }
        }
    }
}

/** Loading rows matching [RecipeGrid]'s layout; they fade out under the arriving cards. */
fun LazyListScope.recipeGridSkeletons(rows: Int = 3) {
    items(rows, key = { "skeleton$it" }, contentType = { "skeleton" }) { index ->
        SkeletonCards(columns = 2, modifier = Modifier.skeletonRow(this).padding(top = if (index == 0) 0.dp else GridRowGap))
    }
}

private const val CARD_SKELETON = 4f / 5f
private const val TITLE_SHARE = 0.8f
private const val META_SHARE = 0.4f
