package app.aroma.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardCaptionTop
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.Space
import kotlin.math.max

@Composable
internal fun CardPage(
    list: LazyListState,
    endSpace: Dp = EndSpace + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    content: LazyListScope.(columns: Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = CardGrid(minOf(maxWidth, PageMaxWidth)).columns
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(bottom = endSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
        ) { content(columns) }
    }
}

class CardGrid(width: Dp) {
    private val room = width - PageMargin * 2
    val columns: Int = max(2, ((room + GridColumnGap) / (GridCardMinWidth + GridColumnGap)).toInt())
    val cardWidth: Dp = (room - GridColumnGap * (columns - 1)) / columns
}

private val GridCardMinWidth = 160.dp

internal fun <T> LazyListScope.cardRows(items: List<T>, columns: Int, key: (T) -> String, card: @Composable RowScope.(T) -> Unit) {
    val rows = items.chunked(columns)
    itemsIndexed(rows, key = { _, row -> row.joinToString(",", transform = key) }, contentType = { _, _ -> "cards" }) { index, row ->
        Row(
            Modifier
                .pageColumn(PageMaxWidth)
                .padding(horizontal = PageMargin)
                .padding(top = if (index == 0) 0.dp else GridRowGap)
                .animateRow(this),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            row.forEach { card(it) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

internal fun LazyListScope.recipeCards(
    recipes: List<RecipeSummary>,
    columns: Int,
    onOpen: (RecipeSummary) -> Unit,
    onMenu: (RecipeSummary, IntRect?) -> Unit,
) = cardRows(recipes, columns, key = { it.id }) { recipe ->
    RecipeCard(
        recipe = recipe,
        onClick = { onOpen(recipe) },
        onLongClick = { onMenu(recipe, it) },
        saved = recipe.isFavorite,
        modifier = Modifier.weight(1f),
    )
}

internal fun LazyListScope.noCards(
    @StringRes text: Int,
    @StringRes action: Int,
    onAction: (() -> Unit)?,
) {
    item(key = "noCards$text") {
        EmptyState(
            text = stringResource(text),
            actionLabel = stringResource(action),
            onAction = onAction,
            modifier = Modifier.animateOpenRow(this).pageColumn(PageMaxWidth),
        )
    }
}

internal fun LazyListScope.recipeGridSkeletons(columns: Int) {
    items(SKELETON_ROWS, key = { "skeleton$it" }, contentType = { "skeleton" }) { index ->
        Row(
            Modifier
                .skeletonRow(this)
                .padding(top = if (index == 0) 0.dp else GridRowGap)
                .pageColumn(PageMaxWidth)
                .padding(horizontal = PageMargin),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            repeat(columns) { SkeletonCard(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SkeletonCard(modifier: Modifier = Modifier) {
    Column(modifier) {
        Skeleton(Modifier.fillMaxWidth().aspectRatio(CARD_PHOTO), shape = AromaTheme.shapes.cardImage)
        SkeletonLine(Modifier.padding(top = CardCaptionTop).fillMaxWidth(META_SHARE))
        SkeletonLine(Modifier.padding(top = Space.s12).fillMaxWidth(TITLE_SHARE))
        Spacer(Modifier.height(Space.s4))
    }
}

private const val SKELETON_ROWS = 3
private const val TITLE_SHARE = 0.8f
private const val META_SHARE = 0.4f
