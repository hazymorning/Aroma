package app.aroma.feature.recipes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.SavedCover
import app.aroma.ui.components.Collage
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.SidePane
import app.aroma.ui.components.animateRow
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

@Composable
fun CollectionsPane(
    cookbooks: List<CookbookCover>,
    saved: SavedCover?,
    cookbook: String?,
    favoritesShown: Boolean,
    onShowAll: () -> Unit,
    onShowFavorites: () -> Unit,
    onShowCookbook: (CookbookCover) -> Unit,
    onNewCookbook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SidePane(modifier) {
        item(key = "header") { LargeHeader(stringResource(R.string.nav_recipes), Modifier.padding(bottom = HeaderGap)) }
        item(key = "all") {
            PaneRow(
                name = stringResource(R.string.recipes_all),
                selected = cookbook == null && !favoritesShown,
                onClick = onShowAll,
                leading = { PaneSign(R.drawable.ic_recipes) },
            )
        }
        item(key = "saved") {
            PaneRow(
                name = stringResource(R.string.recipes_saved),
                selected = favoritesShown,
                onClick = onShowFavorites,
                count = saved?.recipeCount,
                leading = { PaneSign(R.drawable.ic_bookmark) },
            )
        }
        if (cookbooks.isNotEmpty()) {
            item(key = "cookbooks") {
                GroupHead(
                    stringResource(R.string.recipes_cookbooks),
                    Modifier
                        .animateRow(this)
                        .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = Space.s8),
                )
            }
        }
        items(cookbooks, key = { it.cookbook.id }) { cover ->
            PaneRow(
                name = cover.cookbook.name,
                selected = cover.cookbook.id == cookbook,
                onClick = { onShowCookbook(cover) },
                count = cover.recipeCount,
                leading = { Collage(cover.photos.take(1), cover.cookbook.name, Modifier.size(PaneSignSize), AromaTheme.shapes.mini) },
                modifier = Modifier.animateRow(this),
            )
        }
        item(key = "new") { PaneAddRow(stringResource(R.string.cookbook_new), onNewCookbook, signWidth = PaneSignSize) }
    }
}

@Composable
private fun PaneSign(
    @DrawableRes icon: Int,
) = Box(Modifier.size(PaneSignSize), contentAlignment = Alignment.Center) {
    DecorativeIcon(icon, AromaTheme.colors.ink, size = Glyph.nav)
}

private val PaneSignSize = 40.dp
