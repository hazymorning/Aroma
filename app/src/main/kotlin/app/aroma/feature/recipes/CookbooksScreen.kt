package app.aroma.feature.recipes

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.SavedCover
import app.aroma.ui.components.CardGrid
import app.aroma.ui.components.GRID_COLLAGE
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.cardRows
import app.aroma.ui.components.cookbookPlaces
import app.aroma.ui.components.headOf
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMaxWidth

data class CookbooksActions(
    val onBack: () -> Unit = {},
    val onOpen: (CookbookCover) -> Unit = {},
    val onOpenSaved: () -> Unit = {},
    val onNew: () -> Unit = {},
)

/** All cookbooks. The place of the next one is the last. */
@Composable
internal fun CookbooksScreen(cookbooks: List<CookbookCover>?, saved: SavedCover?, actions: CookbooksActions) {
    val list = rememberLazyListState()
    val header = rememberHeaderState(list)
    val title = stringResource(R.string.recipes_cookbooks)
    GlassPage(
        bars = { TopBar(title, header.collapsed, state = header, columnWidth = PageMaxWidth, onBack = actions.onBack) },
        foot = navigationInset(),
        head = { headOf(list.scrolledBeneath()) },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = CardGrid(minOf(maxWidth, PageMaxWidth)).cookbooks
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = EndSpace + navigationInset()),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header") {
                    LargeHeader(title, Modifier.pageColumn(PageMaxWidth).padding(bottom = HeaderGap), header, belowBar = true)
                }
                if (cookbooks != null) {
                    val shown = saved?.takeIf { it.recipeCount > 0 }
                    val places = cookbookPlaces(cookbooks, GRID_COLLAGE, actions.onOpen, shown, actions.onOpenSaved, actions.onNew)
                    cardRows(places, columns, key = { it.key }) { it.card(Modifier.weight(1f)) }
                }
            }
        }
    }
}
