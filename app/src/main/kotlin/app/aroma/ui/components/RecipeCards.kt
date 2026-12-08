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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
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
import app.aroma.ui.theme.CardCaptionTop
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize

/** Card photo aspect ratio; portrait, like a cookbook page. */
internal const val CARD_PHOTO = 4f / 5f

const val MIN_TITLE_LINES = 2
private const val MAX_TITLE_LINES = 3

/**
 * [titleLines] keeps the cards of a row equally tall; see [rememberTitleLines]. [onLongClick] gets the card's
 * bounds in the window, for a menu beside it.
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
    Column(modifier.clickableWithMenu(interaction, onClick, onLongClick, scales = true)) {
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
        CardCaption(recipe.name, titleLines.coerceIn(MIN_TITLE_LINES, MAX_TITLE_LINES)) { RecipeMetaLine(recipe) }
    }
}

/**
 * What stands under a card's photo: the [meta] first, in a line held even while it is empty, then the [title], so
 * the names of a row start on one line however long they are. [titleLines] keeps a row's cards equally tall.
 */
@Composable
private fun CardCaption(title: String, titleLines: Int = 1, color: Color = Color.Unspecified, meta: @Composable () -> Unit) {
    val metaLine =
        with(LocalDensity.current) {
            AromaTheme.type.meta.lineHeight
                .toDp()
        }
    Column(Modifier.padding(top = CardCaptionTop)) {
        Box(Modifier.heightIn(min = metaLine), contentAlignment = Alignment.CenterStart) { meta() }
        Text(
            text = title,
            style = AromaTheme.type.cardTitle,
            color = color,
            minLines = titleLines,
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = CaptionGap),
        )
    }
}

/** From a card's meta to its name, as from any small line above a title. */
private val CaptionGap: Dp = EyebrowGap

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
        CardCaption(title) { Text(text = meta, style = AromaTheme.type.meta) }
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
        CardCaption(cover.cookbook.name, titleLines.coerceIn(1, MAX_TITLE_LINES)) {
            MetaLine(items = listOf(count), icon = R.drawable.ic_recipes)
        }
    }
}

/**
 * A planned meal in a column of the week: photo, meta and name as on a [RecipeCard], with a wider photo, so a day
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
    Column(modifier.clickableWithMenu(interaction, onClick, onLongClick, scales = true)) {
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
        CardCaption(title, color = if (dimmed) colors.inkTertiary else colors.ink) {
            MetaLine(items = meta, color = if (dimmed) colors.inkTertiary else colors.inkSecondary, maxLines = ROW_META_LINES)
        }
    }
}

/** Photo aspect ratio of a [MealCard], wider than a card's. */
const val MEAL_PHOTO = 4f / 3f

/** Card width in a horizontal row; the third card is cut off at the edge to hint at more. */
val CarouselCardWidth: Dp = 148.dp

/** Halfway down the photo of a card in such a row, where arrows over the row stand. */
val CarouselPhotoMiddle: Dp = CarouselCardWidth / CARD_PHOTO / 2

/** Lines the longest of [names] needs at [width], so the cards of a row can be equally tall. */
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
    val tap = if (onClick != null) Modifier.clickableWithMenu(interaction, onClick, onLongClick, scales = false) else Modifier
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
                        fallbackIconSize = Glyph.control,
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
                end.place(x, text.height)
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
    val (meta, icon) = recipeMeta(recipe)
    RecipeRow(
        title = recipe.name,
        image = recipe.photo,
        onClick = onClick,
        meta = meta,
        metaIcon = icon,
        onLongClick = onLongClick,
        modifier = modifier,
        trailing = trailing,
    )
}

/** The recipe's time, or else its first category; renders nothing if neither exists. */
@Composable
fun RecipeMetaLine(recipe: RecipeSummary, modifier: Modifier = Modifier) {
    val (meta, icon) = recipeMeta(recipe)
    MetaLine(items = meta, icon = icon, modifier = modifier)
}

/** The recipe's time with a clock, or else its first category. */
@Composable
private fun recipeMeta(recipe: RecipeSummary): Pair<List<String>, Int?> {
    val time = recipeTime(recipe)
    return listOfNotNull(time ?: recipe.categories.firstOrNull()?.name) to if (time != null) R.drawable.ic_clock else null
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

/**
 * [onClick] on a tap; holding the item, or a right click, opens its menu through [onLongClick], with the item's
 * bounds in the window or the point clicked. With [scales], the item gives way to a press, as a card does.
 */
@Composable
private fun Modifier.clickableWithMenu(
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: ((IntRect?) -> Unit)?,
    scales: Boolean,
): Modifier {
    val anchor = rememberMenuAnchor()
    return menuAnchor(anchor)
        .then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
        .then(if (scales) Modifier.pressScale(interaction) else Modifier)
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onLongClickLabel = onLongClick?.let { stringResource(R.string.action_more) },
            onLongClick = onLongClick?.let { open -> { open(anchor.bounds()) } },
            onClick = onClick,
        )
}

/** Photo alpha of a dimmed row. */
private const val DIMMED_PHOTO = 0.6f

private const val ROW_META_LINES = 2

/** Min title width beside the action at 1x font scale; any narrower moves the action below. */
private val NameColumn = 136.dp
