package app.aroma.feature.recipes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.PhotoSize
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.SidePane
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.pageTop
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

val CollectionsWidth: Dp = 320.dp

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
    val top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + HeaderTop
    SidePane(modifier, top) {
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
}

@Composable
private fun Mark(
    @DrawableRes icon: Int,
) {
    Box(
        Modifier.size(MarkSize).clip(AromaTheme.shapes.thumbnail).background(AromaTheme.tonalFill),
        contentAlignment = Alignment.Center,
    ) {
        DecorativeIcon(icon, AromaTheme.colors.inkSecondary)
    }
}

private val MarkSize = 40.dp
