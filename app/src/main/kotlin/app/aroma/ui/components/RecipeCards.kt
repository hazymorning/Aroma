package app.aroma.ui.components

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize

/** Card photo aspect ratio; portrait, like a cookbook page. */
private const val CARD_PHOTO = 4f / 5f

const val MIN_TITLE_LINES = 2
private const val MAX_TITLE_LINES = 3

/**
 * [titleLines] keeps the meta lines of cards in a row aligned; see [rememberTitleLines]. [onLongClick] gets the
 * card's bounds in the window, for a menu beside it.
 */
@Composable
fun RecipeCard(
    recipe: RecipeSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: ((IntRect?) -> Unit)? = null,
    saved: Boolean = false,
    titleLines: Int = MIN_TITLE_LINES,
) {
    val interaction = remember { MutableInteractionSource() }
    val anchor = rememberMenuAnchor()
    Column(
        modifier =
            modifier
                .menuAnchor(anchor)
                .then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
                .pressScale(interaction)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onLongClickLabel = onLongClick?.let { stringResource(R.string.action_more) },
                    onLongClick = onLongClick?.let { open -> { open(anchor.bounds()) } },
                    onClick = onClick,
                ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(CARD_PHOTO),
        ) {
            RecipeImage(
                image = recipe.photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier =
                    Modifier
                        .matchParentSize()
                        .indication(interaction, PressTint),
            )
            Ribbon(saved, Modifier.align(Alignment.TopEnd).padding(end = Space.s12), animated = true)
        }
        Spacer(Modifier.height(Space.s8))
        Text(
            text = recipe.name,
            style = AromaTheme.type.cardTitle,
            minLines = titleLines.coerceIn(MIN_TITLE_LINES, MAX_TITLE_LINES),
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        RecipeMetaLine(recipe, Modifier.padding(top = Space.s4))
    }
}

/**
 * Sized like [RecipeCard], where a card is still to come: a tonal place with a sage plus where the photo will be,
 * named and described in a card's own type.
 */
@Composable
fun SlotCard(title: String, meta: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier =
            modifier
                .pressScale(interaction)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(CARD_PHOTO)
                .clip(AromaTheme.shapes.cardImage)
                .background(AromaTheme.tonalFill)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = null,
                tint = AromaTheme.colors.accent,
                modifier = Modifier.size(Glyph.nav),
            )
        }
        Spacer(Modifier.height(Space.s8))
        Text(text = title, style = AromaTheme.type.cardTitle, maxLines = MAX_TITLE_LINES, overflow = TextOverflow.Ellipsis)
        Text(text = meta, style = AromaTheme.type.meta, modifier = Modifier.padding(top = Space.s4))
    }
}

/** Sized like [RecipeCard]; the book icon by the recipe count tells it apart from a recipe. */
@Composable
fun CookbookCard(cover: CookbookCover, onClick: () -> Unit, modifier: Modifier = Modifier, titleLines: Int = MIN_TITLE_LINES) {
    val interaction = remember { MutableInteractionSource() }
    val count = pluralStringResource(R.plurals.recipe_count, cover.recipeCount, cover.recipeCount)
    Column(
        modifier =
            modifier
                .pressScale(interaction)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
    ) {
        RecipeImage(
            image = cover.photo,
            size = PhotoSize.Small,
            shape = AromaTheme.shapes.cardImage,
            fallbackIcon = R.drawable.ic_recipes,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(CARD_PHOTO)
                    .indication(interaction, PressTint),
        )
        Spacer(Modifier.height(Space.s8))
        Text(
            text = cover.cookbook.name,
            style = AromaTheme.type.cardTitle,
            minLines = titleLines.coerceIn(1, MAX_TITLE_LINES),
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        MetaLine(items = listOf(count), icon = R.drawable.ic_recipes, modifier = Modifier.padding(top = Space.s4))
    }
}

/**
 * A planned meal in a column of the week: photo, name and meta as on a [RecipeCard], with a wider photo, so a day
 * of three meals still fits the window. [dimmed] marks a past day, and [onLongClick] gets the card's bounds in the
 * window, for a menu beside it.
 */
@Composable
fun MealCard(
    title: String,
    image: Photo?,
    meta: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: ((IntRect?) -> Unit)? = null,
    dimmed: Boolean = false,
    @DrawableRes fallbackIcon: Int = R.drawable.ic_plate,
) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val anchor = rememberMenuAnchor()
    Column(
        modifier =
            modifier
                .menuAnchor(anchor)
                .then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
                .pressScale(interaction)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onLongClickLabel = onLongClick?.let { stringResource(R.string.action_more) },
                    onLongClick = onLongClick?.let { open -> { open(anchor.bounds()) } },
                    onClick = onClick,
                ),
    ) {
        RecipeImage(
            image = image,
            size = PhotoSize.Small,
            shape = AromaTheme.shapes.cardImage,
            fallbackIcon = fallbackIcon,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(MEAL_PHOTO)
                    .alpha(if (dimmed) DIMMED_PHOTO else 1f)
                    .indication(interaction, PressTint),
        )
        Spacer(Modifier.height(Space.s8))
        Text(
            text = title,
            style = AromaTheme.type.cardTitle,
            color = if (dimmed) colors.inkTertiary else colors.ink,
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        MetaLine(
            items = meta,
            color = if (dimmed) colors.inkTertiary else colors.inkSecondary,
            maxLines = ROW_META_LINES,
            modifier = Modifier.padding(top = Space.s4),
        )
    }
}

private const val MEAL_PHOTO = 4f / 3f

/** Card width in a horizontal row; the third card is cut off at the edge to hint at more. */
val CarouselCardWidth: Dp = 148.dp

/** Halfway down the photo of a card in such a row, where arrows over the row stand. */
val CarouselPhotoMiddle: Dp = CarouselCardWidth / CARD_PHOTO / 2

/** Lines the longest of [names] needs at [width], so cards in a row can reserve equal title height. */
@Composable
fun rememberTitleLines(names: List<String>, width: Dp, least: Int = MIN_TITLE_LINES): Int {
    val measurer = rememberTextMeasurer()
    val style = AromaTheme.type.cardTitle
    val widthPx = with(LocalDensity.current) { width.roundToPx() }
    return remember(names, widthPx, style, least) {
        if (widthPx <= 0) return@remember least
        val widest = Constraints(maxWidth = widthPx)
        names
            .maxOfOrNull { name ->
                measurer.measure(name.breakable(), style, maxLines = MAX_TITLE_LINES, constraints = widest).lineCount
            }?.coerceIn(least, MAX_TITLE_LINES) ?: least
    }
}

/**
 * [dimmed] marks a past day; [trailing] moves below when it would squeeze the title too narrow. [onLongClick] gets
 * the row's bounds in the window, for a menu beside it.
 */
@Composable
fun RecipeRow(
    title: String,
    image: Photo?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    meta: List<String> = emptyList(),
    @DrawableRes metaIcon: Int? = null,
    onLongClick: ((IntRect?) -> Unit)? = null,
    dimmed: Boolean = false,
    thumbnail: Dp = ThumbnailSize,
    @DrawableRes fallbackIcon: Int = R.drawable.ic_plate,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val anchor = rememberMenuAnchor()
    val tap =
        if (onClick != null) {
            Modifier
                .menuAnchor(anchor)
                .then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onLongClickLabel = onLongClick?.let { stringResource(R.string.action_more) },
                    onLongClick = onLongClick?.let { open -> { open(anchor.bounds()) } },
                    onClick = onClick,
                )
        } else {
            Modifier
        }
    val fontScale = LocalDensity.current.fontScale
    Layout(
        contents =
            listOf(
                {
                    RecipeImage(
                        image = image,
                        size = PhotoSize.Small,
                        shape = AromaTheme.shapes.thumbnail,
                        fallbackIcon = fallbackIcon,
                        fallbackIconSize = FallbackGlyph,
                        modifier =
                            Modifier
                                .size(thumbnail)
                                .alpha(if (dimmed) DIMMED_PHOTO else 1f)
                                .indication(interaction, PressTint),
                    )
                },
                {
                    Column {
                        Text(
                            text = title,
                            style = AromaTheme.type.cardTitle,
                            color = if (dimmed) colors.inkTertiary else colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Allows a second line so large text does not cut the meta off.
                        MetaLine(
                            items = meta,
                            icon = metaIcon,
                            color = if (dimmed) colors.inkTertiary else colors.inkSecondary,
                            maxLines = ROW_META_LINES,
                            modifier = Modifier.padding(top = Space.s4),
                        )
                    }
                },
                { trailing?.invoke() },
            ),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = thumbnail)
                .then(tap),
    ) { (photo, words, action), constraints ->
        val gap = Space.s16.roundToPx()
        val picture = photo.first().measure(Constraints())
        val width = constraints.maxWidth
        val wordsWidth = (width - picture.width - gap).coerceAtLeast(0)
        val end = action.firstOrNull()?.measure(Constraints(maxWidth = wordsWidth))
        // The action goes below when beside it the title would be narrower than NameColumn.
        val besideWidth = wordsWidth - (end?.let { it.width + gap } ?: 0)
        val below = end != null && besideWidth < (NameColumn * fontScale).roundToPx()
        val text = words.first().measure(Constraints(maxWidth = if (end == null || below) wordsWidth else besideWidth))
        val height =
            maxOf(picture.height, if (below) text.height + end.height else maxOf(text.height, end?.height ?: 0))
                .coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            val x = picture.width + gap
            if (below) {
                picture.place(0, 0)
                text.place(x, 0)
                end?.place(x, text.height)
            } else {
                picture.place(0, (height - picture.height) / 2)
                text.place(x, (height - text.height) / 2)
                end?.place(width - end.width, (height - end.height) / 2)
            }
        }
    }
}

/** [RecipeRow] for a library recipe, showing its time or else its category. */
@Composable
fun RecipeRow(
    recipe: RecipeSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: ((IntRect?) -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val time = recipeTime(recipe)
    RecipeRow(
        title = recipe.name,
        image = recipe.photo,
        onClick = onClick,
        meta = listOfNotNull(time ?: recipe.categories.firstOrNull()?.name),
        metaIcon = if (time != null) R.drawable.ic_clock else null,
        onLongClick = onLongClick,
        modifier = modifier,
        trailing = trailing,
    )
}

/** The recipe's time, or else its first category; renders nothing if neither exists. */
@Composable
fun RecipeMetaLine(recipe: RecipeSummary, modifier: Modifier = Modifier) {
    val time = recipeTime(recipe)
    MetaLine(
        items = listOfNotNull(time ?: recipe.categories.firstOrNull()?.name),
        icon = if (time != null) R.drawable.ic_clock else null,
        modifier = modifier,
    )
}

/** Total time, or prep plus cook, or whichever of the two exists. */
@Composable
fun recipeTime(recipe: RecipeSummary): String? {
    val resources = LocalResources.current
    return remember(recipe, resources) { resources.recipeTime(recipe) }
}

fun Resources.recipeTime(recipe: RecipeSummary): String? =
    recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))
        ?: recipeTimeText(recipe.cookTime)
        ?: recipeTimeText(recipe.prepTime)

private val FallbackGlyph = 20.dp

/** Photo alpha of a dimmed row. */
private const val DIMMED_PHOTO = 0.6f

private const val ROW_META_LINES = 2

/** Min title width beside the action at 1x font scale; any narrower moves the action below. */
private val NameColumn = 136.dp
