package app.aroma.feature.recipes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.CardPage
import app.aroma.ui.components.CookbookCard
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.cardRows
import app.aroma.ui.components.noCards
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMaxWidth

data class CookbooksActions(val onBack: () -> Unit = {}, val onOpen: (Cookbook) -> Unit = {}, val onNew: () -> Unit = {})

@Composable
internal fun CookbooksScreen(cookbooks: List<CookbookCover>?, actions: CookbooksActions) {
    val list = rememberLazyListState()
    val header = rememberHeaderState(list)
    val title = stringResource(R.string.recipes_cookbooks)
    val back: @Composable () -> Unit = { BackButton(actions.onBack) }
    val headActions: @Composable () -> Unit = {
        IconButton(R.drawable.ic_book_add, stringResource(R.string.cookbook_new), actions.onNew, place = IconButtonPlace.Header)
    }
    Box(Modifier.fillMaxSize()) {
        CardPage(list) { columns ->
            item(key = "header") {
                LargeHeader(
                    title = title,
                    state = header,
                    navigation = back,
                    actions = headActions,
                    modifier = Modifier.pageColumn(PageMaxWidth).padding(bottom = HeaderGap),
                )
            }
            when {
                cookbooks == null -> {
                    recipeGridSkeletons(columns)
                }

                cookbooks.isEmpty() -> {
                    noCards(R.string.cookbooks_none, R.string.cookbook_new, actions.onNew)
                }

                else -> {
                    cardRows(cookbooks, columns, key = { it.cookbook.id }) { cover ->
                        CookbookCard(cover, onClick = { actions.onOpen(cover.cookbook) }, titleLines = 1, Modifier.weight(1f))
                    }
                }
            }
        }
        TopBar(
            title = title,
            collapsed = header.collapsed,
            columnWidth = PageMaxWidth,
            scrolled = list::scrolledBeneath,
            navigation = back,
            actions = headActions,
        )
    }
}
