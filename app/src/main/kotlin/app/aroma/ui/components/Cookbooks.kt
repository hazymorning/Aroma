package app.aroma.ui.components

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.SavedCover
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space

/** Up to three photos of what is in a cookbook, the first of them large. */
@Composable
internal fun Collage(photos: List<Photo>, name: String, modifier: Modifier = Modifier, shape: Shape = AromaTheme.shapes.photo) {
    Box(modifier.clip(shape)) {
        if (photos.isEmpty()) {
            NoPhoto(name, Modifier.matchParentSize())
            return@Box
        }
        val part: @Composable (Photo, PhotoSize, Modifier) -> Unit = { photo, size, place ->
            RecipeImage(photo, size, place) { NoPhoto(name, Modifier.matchParentSize(), lettered = false) }
        }
        Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.spacedBy(CollageGap)) {
            part(photos.first(), PhotoSize.Full, Modifier.weight(2f).fillMaxHeight())
            if (photos.size > 1) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(CollageGap)) {
                    photos.drop(1).take(2).forEach { part(it, PhotoSize.Small, Modifier.weight(1f).fillMaxWidth()) }
                }
            }
        }
    }
}

private val CollageGap = 3.dp

/** A collection of recipes with its name. What is [saved] has its sign on the photos. */
@Composable
private fun CollectionCard(
    name: String,
    recipes: Int,
    photos: List<Photo>,
    ratio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    saved: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.clickableWithMenu(interaction, onClick, onLongClick = null, scales = true)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).pressTint(interaction, AromaTheme.shapes.photo)) {
            Collage(photos, name, Modifier.matchParentSize())
            if (saved) SavedMark(true, Modifier.align(Alignment.TopStart).padding(Space.s12).clearAndSetSemantics {})
        }
        Text(name, AromaTheme.type.cardTitle, Modifier.padding(top = CaptionTop), maxLines = 2)
        Text(pluralStringResource(R.plurals.recipe_count, recipes, recipes), AromaTheme.type.meta, maxLines = 1)
    }
}

/** The place of the next cookbook. */
@Composable
private fun NewCookbookCard(ratio: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.clickableWithMenu(interaction, onClick, onLongClick = null, scales = true)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .surface(AromaTheme.shapes.photo)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) { DecorativeIcon(R.drawable.ic_add, colors.inkSecondary, size = NewSign) }
        Text(
            text = stringResource(R.string.cookbook_new),
            style = AromaTheme.type.cardTitle,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = CaptionTop),
            maxLines = 2,
        )
    }
}

/** One of the cards in a row or a grid of cookbooks. */
internal class CookbookPlace(val key: String, val card: @Composable (Modifier) -> Unit)

/** In front what is [saved], then the cookbooks, and behind them the place of the next one. */
internal fun cookbookPlaces(
    covers: List<CookbookCover>,
    ratio: Float,
    onOpen: (CookbookCover) -> Unit,
    saved: SavedCover? = null,
    onOpenSaved: () -> Unit = {},
    onNew: (() -> Unit)? = null,
): List<CookbookPlace> =
    buildList {
        if (saved != null) {
            add(
                CookbookPlace("saved") {
                    CollectionCard(
                        stringResource(R.string.recipes_saved),
                        saved.recipeCount,
                        saved.photos,
                        ratio,
                        onOpenSaved,
                        it,
                        saved = true,
                    )
                },
            )
        }
        covers.forEach { cover ->
            add(
                CookbookPlace(cover.cookbook.id) {
                    CollectionCard(cover.cookbook.name, cover.recipeCount, cover.photos, ratio, { onOpen(cover) }, it)
                },
            )
        }
        if (onNew != null) add(CookbookPlace("new") { NewCookbookCard(ratio, onNew, it) })
    }

@Composable
internal fun CookbookRow(
    places: List<CookbookPlace>,
    modifier: Modifier = Modifier,
    inset: Dp = PageMargin,
    state: LazyListState = rememberLazyListState(),
) {
    Box(modifier) {
        Carousel(state, inset, GridColumnGap, middle = CookbookWidth / ROW_COLLAGE / 2) {
            items(places, key = { it.key }) { it.card(Modifier.width(CookbookWidth)) }
        }
    }
}

internal val CookbookWidth = 216.dp
private val NewSign = 30.dp

/** The shape of the photos in a row, and in a grid where the cards are narrower. */
internal const val ROW_COLLAGE = 216f / 140f
internal const val GRID_COLLAGE = 1.16f
