package app.aroma.feature.recipes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.PhotoSize
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** Room for a cookbook's cover and a name of two words beside it. */
val CollectionsWidth: Dp = 320.dp

/**
 * From 1200 dp the library's collections stand beside its grid: all recipes, the saved ones, and every cookbook
 * with its cover, then a way to start another. [cookbook] is the one shown, and [favoritesShown] whether the saved recipes are.
 */
@Composable
fun CollectionsPane(
    cookbooks: List<CookbookCover>,
    cookbook: String?,
    favoritesShown: Boolean,
    onShowAll: () -> Unit,
    onShowFavorites: () -> Unit,
    onShowCookbook: (Cookbook) -> Unit,
    onNewCookbook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    // The first row stands level with the title beside it.
    val top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + HeaderTop
    Box(modifier.fillMaxHeight()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = top, bottom = LocalBottomBarInset.current + EndSpace),
            modifier =
                Modifier
                    .fillMaxSize()
                    .selectableGroup(),
        ) {
            item(key = "all") {
                PaneRow(
                    name = stringResource(R.string.recipes_all),
                    selected = cookbook == null && !favoritesShown,
                    onClick = onShowAll,
                    leading = { Mark(R.drawable.ic_recipes) },
                )
            }
            item(key = "saved") {
                PaneRow(
                    name = stringResource(R.string.recipes_saved),
                    selected = cookbook == null && favoritesShown,
                    onClick = onShowFavorites,
                    leading = { Mark(R.drawable.ic_bookmark) },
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
                    onClick = { onShowCookbook(cover.cookbook) },
                    count = cover.recipeCount,
                    leading = {
                        RecipeImage(
                            image = cover.photo,
                            size = PhotoSize.Small,
                            shape = AromaTheme.shapes.thumbnail,
                            fallbackIcon = R.drawable.ic_recipes,
                            fallbackIconSize = Glyph.control,
                            modifier = Modifier.size(MarkSize),
                        )
                    },
                    modifier = Modifier.animateRow(this),
                )
            }
            item(key = "new") { PaneAddRow(stringResource(R.string.cookbook_new), onNewCookbook) }
        }
        StatusBarEdge(scrolled = list::scrolledBeneath)
    }
}

/** Stands where a cookbook has its cover, so all names start on one line. */
@Composable
private fun Mark(
    @DrawableRes icon: Int,
) {
    Box(
        Modifier
            .size(MarkSize)
            .clip(AromaTheme.shapes.thumbnail)
            .background(AromaTheme.tonalFill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = AromaTheme.colors.inkSecondary,
            modifier = Modifier.size(Glyph.control),
        )
    }
}

private val MarkSize = 40.dp
