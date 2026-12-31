package app.aroma.ui.components

import android.content.res.Resources
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.UnitSpacing
import app.aroma.core.format.totalTime
import app.aroma.core.model.FoundLine
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.currentLocale
import java.text.DecimalFormatSymbols

/** The shape of a card's photo. In a low window it is wider than high, so that the name below it is in sight. */
internal val cardPhoto: Float
    @Composable @ReadOnlyComposable
    get() = if (LocalWindowLayout.current.shortHeight) LOW_CARD_PHOTO else CARD_PHOTO

private const val CARD_PHOTO = 5f / 6f
private const val LOW_CARD_PHOTO = 4f / 3f

internal const val MIN_TITLE_LINES = 1
private const val MAX_TITLE_LINES = 6

/**
 * The photo of a dish, and below it the name and how long it takes. Cards in one row keep room for the same [titleLines], and a
 * name that needs more has smaller letters.
 */
@Composable
fun RecipeCard(
    recipe: RecipeSummary,
    onClick: () -> Unit,
    onLongClick: (IntRect?) -> Unit,
    modifier: Modifier = Modifier,
    saved: Boolean = false,
    titleLines: Int? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val time = recipeTime(recipe) ?: recipe.categories.firstOrNull()?.name
    val type = AromaTheme.type
    val least = with(LocalDensity.current) { type.cardTitle.lineHeight.toDp() * (titleLines ?: 1) + type.meta.lineHeight.toDp() }
    Column(modifier.clickableWithMenu(interaction, onClick, onLongClick, scales = true)) {
        Box(Modifier.fillMaxWidth().aspectRatio(cardPhoto)) {
            DishImage(
                photo = recipe.photo,
                name = recipe.name,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.photo,
                modifier = Modifier.matchParentSize().pressTint(interaction, AromaTheme.shapes.photo),
            )
            SavedMark(saved, Modifier.align(Alignment.TopEnd).padding(Space.s12))
        }
        Column(Modifier.padding(top = CaptionTop).heightIn(min = least)) {
            if (titleLines == null) {
                Text(recipe.name, type.cardTitle, maxLines = MAX_TITLE_LINES)
            } else {
                BoxWithConstraints {
                    val style = wholeWordStyle(recipe.name, maxWidth, listOf(type.cardTitle, type.cardTitleSmall), titleLines)
                    Text(recipe.name, style, maxLines = titleLines)
                }
            }
            if (time != null) Text(time, type.meta, maxLines = 1)
        }
    }
}

internal val CaptionTop = 11.dp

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

@Composable
fun RecipeRow(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    meta: List<String> = emptyList(),
    onLongClick: ((IntRect?) -> Unit)? = null,
    foundBy: FoundLine? = null,
    dimmed: Boolean = false,
    pictureSize: Dp = ThumbnailSize,
    titleLines: Int = 4,
    metaLines: Int = ROW_META_LINES,
    trailing: (@Composable () -> Unit)? = null,
    picture: @Composable (Modifier) -> Unit,
) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val tap = if (onClick != null) Modifier.clickableWithMenu(interaction, onClick, onLongClick, scales = false) else Modifier
    val fontScale = LocalDensity.current.fontScale
    Layout(
        contents =
            listOf(
                {
                    val seen = Modifier.size(pictureSize).alpha(if (dimmed) DIMMED_PHOTO else 1f)
                    picture(seen.pressTint(interaction, AromaTheme.shapes.thumbnail))
                },
                {
                    Column {
                        Text(
                            text = title,
                            style = AromaTheme.type.cardTitle,
                            color = if (dimmed) colors.inkSecondary else colors.ink,
                            maxLines = titleLines,
                        )
                        val below = Modifier.padding(top = 2.dp)
                        if (foundBy != null) {
                            Text(quoted(foundBy), AromaTheme.type.meta, below, maxLines = metaLines)
                        } else {
                            MetaLine(items = meta, maxLines = metaLines, modifier = below)
                        }
                    }
                },
                { trailing?.invoke() },
            ),
        modifier = modifier.fillMaxWidth().heightIn(min = pictureSize).then(tap),
    ) { (photo, words, action), constraints ->
        val gap = Space.s16.roundToPx()
        val picture = photo.first().measure(Constraints())
        val width = constraints.maxWidth
        val wordsWidth = (width - picture.width - gap).coerceAtLeast(0)
        val end = action.firstOrNull()?.measure(Constraints(maxWidth = wordsWidth))
        val besideWidth = wordsWidth - (end?.let { it.width + gap } ?: 0)
        val below = end != null && besideWidth < (NameColumn * fontScale).roundToPx()
        val text = words.first().measure(Constraints(maxWidth = if (end == null || below) wordsWidth else besideWidth))
        val height =
            maxOf(picture.height, if (below) text.height + end.height else maxOf(text.height, end?.height ?: 0))
                .coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            val x = picture.width + gap
            if (below) {
                picture.placeRelative(0, 0)
                text.placeRelative(x, 0)
                end.placeRelative(x, text.height)
            } else {
                // Beside many lines the picture stands on the first of them, so that pictures below each other keep their step.
                picture.placeRelative(0, minOf((height - picture.height) / 2, PictureTop.roundToPx()))
                text.placeRelative(x, (height - text.height) / 2)
                end?.placeRelative(width - end.width, (height - end.height) / 2)
            }
        }
    }
}

@Composable
fun DishThumbnail(photo: Photo?, name: String, modifier: Modifier = Modifier, shape: Shape = AromaTheme.shapes.thumbnail) =
    DishImage(photo, name, PhotoSize.Small, modifier, shape)

@Composable
fun RecipeRow(
    recipe: RecipeSummary,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: ((IntRect?) -> Unit)? = null,
    foundBy: FoundLine? = null,
    trailing: (@Composable () -> Unit)? = null,
) = RecipeRow(
    title = recipe.name,
    onClick = onClick,
    meta = recipeMeta(recipe),
    foundBy = foundBy,
    onLongClick = onLongClick,
    modifier = modifier,
    trailing = trailing,
) { DishThumbnail(recipe.photo, recipe.name, it) }

/** The words that were searched for stand out from the rest of the line. */
@Composable
private fun quoted(line: FoundLine): AnnotatedString {
    val word = SpanStyle(AromaTheme.colors.ink, fontWeight = FontWeight.SemiBold)
    val comma = DecimalFormatSymbols.getInstance(currentLocale()).decimalSeparator
    return remember(line, word, comma) {
        buildAnnotatedString {
            append(UnitSpacing.apply(AmountInFront.replace(line.text) { it.value.replace('.', comma) }))
            line.words.forEach { addStyle(word, it.first, it.last + 1) }
        }
    }
}

/** What is searched has its amounts with a point in every language: "1.2 kg". */
private val AmountInFront = Regex("""^(?:\d+–)?\d+\.\d+(?:–\d+(?:\.\d+)?)?(?=\s)""")

@Composable
fun RecipeMetaLine(recipe: RecipeSummary, modifier: Modifier = Modifier) = MetaLine(recipeMeta(recipe), modifier)

/** The first category stands in for a time that is not known. */
@Composable
private fun recipeMeta(recipe: RecipeSummary): List<String> = listOfNotNull(recipeTime(recipe) ?: recipe.categories.firstOrNull()?.name)

@Composable
fun recipeTime(recipe: RecipeSummary): String? {
    val resources = LocalResources.current
    return remember(recipe, resources) { resources.recipeTime(recipe) }
}

/** The total time, or that for cooking or for preparing alone where no more is known. */
fun Resources.recipeTime(recipe: RecipeSummary): String? =
    recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))
        ?: recipeTimeText(recipe.cookTime)
        ?: recipeTimeText(recipe.prepTime)

@Composable
internal fun Modifier.clickableWithMenu(
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: ((IntRect?) -> Unit)?,
    scales: Boolean,
    onClickLabel: String? = null,
): Modifier {
    val anchor = rememberMenuAnchor()
    return menuAnchor(anchor)
        .then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
        .then(if (scales) Modifier.pressScale(interaction) else Modifier)
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClickLabel = onClickLabel,
            onLongClickLabel = onLongClick?.let { stringResource(R.string.action_more) },
            onLongClick = onLongClick?.let { open -> { open(anchor.bounds()) } },
            onClick = onClick,
        )
}

internal const val DIMMED_PHOTO = 0.6f

private const val ROW_META_LINES = 2

private val NameColumn = 136.dp
private val PictureTop = 4.dp

@Composable
fun SkeletonRow(modifier: Modifier = Modifier, size: Dp = ThumbnailSize) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s16), verticalAlignment = Alignment.CenterVertically) {
        Skeleton(Modifier.size(size), shape = AromaTheme.shapes.thumbnail)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
            SkeletonLine(Modifier.fillMaxWidth(0.7f))
            SkeletonLine(Modifier.fillMaxWidth(0.4f))
        }
    }
}
