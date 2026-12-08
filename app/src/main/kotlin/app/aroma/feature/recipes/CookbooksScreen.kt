package app.aroma.feature.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.CookbookCard
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.gridColumns
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberTitleLines
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth

data class CookbooksActions(val onBack: () -> Unit = {}, val onOpen: (Cookbook) -> Unit = {}, val onNew: () -> Unit = {})

/** The library's cookbooks by their covers, in the grid its recipes stand in; the head starts a new one. */
@Composable
fun CookbooksScreen(cookbooks: List<CookbookCover>?, actions: CookbooksActions, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    val header = rememberHeaderState()
    val title = stringResource(R.string.recipes_cookbooks)
    val back: @Composable () -> Unit = { BackButton(actions.onBack) }
    val headActions: @Composable () -> Unit = {
        IconButton(R.drawable.ic_book_add, stringResource(R.string.cookbook_new), actions.onNew, place = IconButtonPlace.Header)
    }
    Box(modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val room = minOf(maxWidth, PageMaxWidth) - PageMargin * 2
            val columns = gridColumns(room)
            val cardWidth = (room - GridColumnGap * (columns - 1)) / columns
            val rows = remember(cookbooks, columns) { cookbooks.orEmpty().chunked(columns) }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = EndSpace + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header") {
                    LargeHeader(
                        title = title,
                        state = header,
                        navigation = back,
                        actions = { headActions() },
                        modifier =
                            Modifier
                                .pageColumn(PageMaxWidth)
                                .padding(bottom = HeaderGap),
                    )
                }
                when {
                    cookbooks == null -> {
                        recipeGridSkeletons(columns)
                    }

                    cookbooks.isEmpty() -> {
                        item(key = "empty") {
                            EmptyState(
                                text = stringResource(R.string.cookbooks_none),
                                actionLabel = stringResource(R.string.cookbook_new),
                                onAction = actions.onNew,
                                modifier =
                                    Modifier
                                        .animateOpenRow(this)
                                        .pageColumn(PageMaxWidth),
                            )
                        }
                    }

                    else -> {
                        itemsIndexed(rows, key = { _, row -> row.joinToString(",", prefix = "books-") { it.cookbook.id } }) { index, row ->
                            // Names are usually short, so covers take only as many title lines as the longest needs.
                            val lines = rememberTitleLines(row.map { it.cookbook.name }, cardWidth, least = 1)
                            Row(
                                Modifier
                                    .pageColumn(PageMaxWidth)
                                    .padding(horizontal = PageMargin)
                                    .padding(top = if (index == 0) 0.dp else GridRowGap)
                                    .animateRow(this),
                                horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
                            ) {
                                row.forEach { cover ->
                                    CookbookCard(
                                        cover = cover,
                                        onClick = { actions.onOpen(cover.cookbook) },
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
        TopBar(
            title = title,
            collapsed = header.collapsed,
            raised = list.canScrollBackward,
            columnWidth = PageMaxWidth,
            scrolled = list::scrolledBeneath,
            navigation = back,
            actions = { headActions() },
        )
    }
}
