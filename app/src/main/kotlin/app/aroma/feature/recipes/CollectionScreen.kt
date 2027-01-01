package app.aroma.feature.recipes

import androidx.annotation.Keep
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Photo
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.BalancedText
import app.aroma.ui.components.CardPage
import app.aroma.ui.components.Collage
import app.aroma.ui.components.CookbookWidth
import app.aroma.ui.components.DishFan
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HERO_LINES
import app.aroma.ui.components.HeadSkeleton
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.NothingFound
import app.aroma.ui.components.PhotoLeaves
import app.aroma.ui.components.PictureHead
import app.aroma.ui.components.ROW_COLLAGE
import app.aroma.ui.components.SignsOverPhoto
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.bottomOf
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.collapsesInto
import app.aroma.ui.components.deletedRes
import app.aroma.ui.components.headBelow
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.headOf
import app.aroma.ui.components.heroSizes
import app.aroma.ui.components.isAbove
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeCards
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.topBarInset
import app.aroma.ui.components.wholeWordStyle
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DishTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space

@Keep
enum class CollectionKind { Cookbook, Meal, Saved, Section }

data class CollectionActions(
    /** Null beside the collections, which stay in view. */
    val onBack: (() -> Unit)? = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onEdit: (() -> Unit)? = null,
    val onToggleHome: () -> Unit = {},
    val onAddRecipes: (() -> Unit)? = null,
    val onBrowse: (() -> Unit)? = null,
)

/** [onHome] is null for a collection that cannot have a section on Home, and [photosCome] says what its head will be while it loads. */
@Composable
internal fun CollectionScreen(
    kind: CollectionKind,
    name: String,
    description: String,
    state: CollectionUiState,
    actions: CollectionActions,
    onHome: Boolean? = null,
    photosCome: Boolean = false,
) {
    val list = rememberLazyListState()
    val header = rememberHeaderState(list)
    val window = LocalWindowLayout.current
    val photos =
        remember(state.recipes) {
            state.recipes
                .orEmpty()
                .mapNotNull { it.photo }
                .take(HEAD_PHOTOS)
        }
    val ofBook = kind == CollectionKind.Saved || kind == CollectionKind.Cookbook
    val loading = state.recipes == null
    // A book has its name at the foot of the photos from the start, so that it doesn't move once they are read.
    val onHead = ofBook && (if (loading) photosCome else photos.isNotEmpty()) && !window.tabsAtSide && !window.shortHeight
    val pictured = onHead && photos.isNotEmpty()
    val count =
        state.recipes
            ?.size
            ?.takeIf { it > 0 }
            ?.let { pluralStringResource(R.plurals.recipe_count, it, it) }
    val bar = topBarInset()
    val headGone = list.isAbove(bar + PhotoLeaves, HEADER_KEY)
    SignsOverPhoto(shown = pictured && !headGone)
    DishTheme(photos.firstOrNull().takeIf { ofBook }) {
        GlassPage(
            bars = {
                TopBar(
                    title = name,
                    titleShown = header.collapsed,
                    state = header,
                    columnWidth = PageMaxWidth,
                    onBack = actions.onBack,
                ) { HeadActions(onHome, actions) }
            },
            foot = navigationInset(),
            head = { if (onHead) headBelow(list.bottomOf(HEADER_KEY), bar) else headOf(list.scrolledBeneath()) },
            overPhoto = pictured && !headGone,
        ) {
            CardPage(list) { columns ->
                item(key = HEADER_KEY) {
                    val scrolled = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 0f }
                    if (onHead) {
                        BookHead(name, photos, count, description, header, scrolled)
                    } else {
                        PlainHead(name, photos.takeIf { ofBook }.orEmpty(), count, description, header, belowBar = actions.onBack != null)
                    }
                }
                when {
                    state.recipes == null -> {
                        recipeGridSkeletons(columns)
                    }

                    state.recipes.isNotEmpty() -> {
                        recipeCards(state.recipes, columns, actions.onOpenRecipe, actions.onRecipeMenu)
                    }

                    else -> {
                        item(key = "empty") {
                            NoRecipes(kind, state, actions, Modifier.animateOpenRow(this).clearOfBars().pageColumn())
                        }
                    }
                }
            }
        }
    }
}

private const val HEADER_KEY = "header"
private const val HEAD_PHOTOS = 3

@Composable
private fun RowScope.HeadActions(onHome: Boolean?, actions: CollectionActions) {
    if (onHome != null) {
        IconButton(
            if (onHome) R.drawable.ic_pin_filled else R.drawable.ic_pin,
            stringResource(if (onHome) R.string.home_remove else R.string.home_pin),
            actions.onToggleHome,
            place = IconButtonPlace.Header,
        )
    }
    if (actions.onEdit != null) {
        IconButton(R.drawable.ic_edit, stringResource(R.string.cookbook_edit), actions.onEdit, place = IconButtonPlace.Header)
    }
}

/** The photos of its newest recipes from edge to edge, with the name of the cookbook on them. */
@Composable
private fun BookHead(
    name: String,
    photos: List<Photo>,
    count: String?,
    description: String,
    header: HeaderState,
    scrolled: () -> Float,
) {
    val foot = if (AromaTheme.colors.isDark) 0.dp else Space.s24
    PictureHead(
        pictured = photos.isNotEmpty(),
        height = headHeight(BOOK_HEAD_SHARE),
        top = topBarInset() + Space.s32,
        bottom = foot,
        modifier = Modifier.padding(bottom = HeaderGap),
        scrolled = scrolled,
        picture = {
            val place = Modifier.matchParentSize()
            if (photos.isEmpty()) HeadSkeleton(place) else Collage(photos, name, place, RectangleShape)
        },
    ) {
        Column(Modifier.pageColumn(PageMaxWidth).padding(horizontal = PageMargin)) {
            BookWords(name, count, description, header)
        }
    }
}

private const val BOOK_HEAD_SHARE = 0.42f

@Composable
private fun ColumnScope.BookWords(name: String, count: String?, description: String, header: HeaderState) {
    BoxWithConstraints(Modifier.collapsesInto(header)) {
        BalancedText(name, wholeWordStyle(name, maxWidth, heroSizes(), HERO_LINES), Modifier.semantics { heading() })
    }
    // It has its line from the start, or the name would move up once the recipes are counted.
    Text(
        text = count.orEmpty(),
        style = AromaTheme.type.subtitle,
        modifier = Modifier.padding(top = Space.s4).then(if (count == null) Modifier.clearAndSetSemantics {} else Modifier),
    )
    if (description.isNotBlank()) {
        Text(description, AromaTheme.type.headnote, Modifier.widthIn(max = ReadingWidth).padding(top = Space.s12))
    }
}

/** Where the window has no room for photos behind the name, they stand on a card beside it. */
@Composable
private fun PlainHead(
    name: String,
    photos: List<Photo>,
    count: String?,
    description: String,
    header: HeaderState,
    belowBar: Boolean,
) {
    if (photos.isEmpty()) {
        LargeHeader(
            title = name,
            state = header,
            belowBar = belowBar,
            subtitle = count?.let { { Subtitle(it) } },
            modifier = Modifier.pageColumn(PageMaxWidth).padding(bottom = HeaderGap),
        )
        return
    }
    Row(
        Modifier
            .pageColumn(PageMaxWidth)
            .padding(start = PageMargin, end = PageMargin, top = topBarInset() + Space.s8, bottom = Space.s32),
        horizontalArrangement = Arrangement.spacedBy(Space.s24),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val width = if (LocalWindowLayout.current.shortHeight) CookbookWidth * SMALLER else CookbookWidth
        Collage(photos, name, Modifier.width(width).aspectRatio(ROW_COLLAGE))
        Column(Modifier.weight(1f)) { BookWords(name, count, description, header) }
    }
}

private const val SMALLER = 0.8f

@Composable
private fun NoRecipes(kind: CollectionKind, state: CollectionUiState, actions: CollectionActions, modifier: Modifier = Modifier) {
    val missing = state.missing
    when {
        missing != null -> {
            val refill = actions.onEdit.takeIf { state.canRefill }
            NothingFound(
                stringResource(missing.deletedRes()),
                modifier,
                actionLabel = stringResource(R.string.cookbook_edit).takeIf { refill != null },
                onAction = { refill?.invoke() },
            )
        }

        kind == CollectionKind.Saved -> {
            EmptyPage(
                picture = { DishFan(signs = listOf(R.drawable.ic_bookmark_filled)) },
                title = stringResource(R.string.saved_empty_title),
                text = stringResource(R.string.saved_empty_text),
                actionLabel = stringResource(R.string.home_to_recipes),
                onAction = actions.onBrowse,
                modifier = modifier,
            )
        }

        kind == CollectionKind.Cookbook -> {
            val add = actions.onAddRecipes
            EmptyPage(
                picture = { DishFan(signs = listOf(R.drawable.ic_recipes)) },
                title = stringResource(R.string.cookbook_empty_title),
                text = stringResource(R.string.cookbook_empty_text).takeIf { add != null },
                actionLabel = stringResource(R.string.cookbook_add_recipes).takeIf { add != null },
                actionIcon = R.drawable.ic_add,
                onAction = { add?.invoke() },
                modifier = modifier,
            )
        }

        else -> {
            NothingFound(
                stringResource(if (kind == CollectionKind.Meal) R.string.recipes_meal_empty_title else R.string.collection_empty),
                modifier,
            )
        }
    }
}
