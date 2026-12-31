package app.aroma.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space

/** A rounded surface for things that belong together. Rows on it begin nearer to its edge than they do on a page. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    held: HoldAction? = null,
    contentPadding: PaddingValues = PaddingValues(CardPadding),
    shape: Shape = AromaTheme.shapes.card,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressScale(interaction) else Modifier)
            .surface(shape)
            .then(
                if (onClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interaction,
                        indication = PressTint,
                        role = Role.Button,
                        onLongClickLabel = held?.label,
                        onLongClick = held?.onHold,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ).padding(contentPadding),
    ) {
        CompositionLocalProvider(LocalRowInset provides CardPadding) { content() }
    }
}

/** What cards and fields are made of: a little lighter than the page in the dark, a little darker by day. */
@Composable
@ReadOnlyComposable
internal fun Modifier.surface(shape: Shape, color: Color = AromaTheme.colors.surface, lit: () -> Float = { 1f }): Modifier =
    clip(shape).background(color).topLight(shape, AromaTheme.colors.highlight, lit)

/** The upper edge of a surface catches a little light. */
private fun Modifier.topLight(shape: Shape, highlight: Color, lit: () -> Float): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val light = Brush.verticalGradient(0f to highlight, 1f to highlight.copy(alpha = 0f), endY = TopLight.toPx())
        val line = Stroke(HairLine.toPx() * 2)
        onDrawWithContent {
            drawContent()
            drawOutline(outline, light, alpha = lit(), style = line)
        }
    }

private val TopLight = 20.dp

/** How far in a row begins: at the margin on a page, less on a card. */
internal val LocalRowInset = staticCompositionLocalOf { PageMargin }

/** Where the words of a row begin that has a sign in front of them. */
internal val besideSign: Dp
    @Composable @ReadOnlyComposable
    get() = LocalRowInset.current + Glyph.control + Space.s16

@Composable
fun GroupHead(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = AromaTheme.type.group, modifier = modifier.semantics { heading() })
}

@Composable
internal fun SmallNote(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AromaTheme.type.bodySmall, modifier = modifier.padding(horizontal = PageMargin))

/** Rows on a card, with what they are about above it. */
@Composable
internal fun Group(title: String?, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = if (first) 0.dp else GroupGap)) {
        if (title != null) {
            Text(
                text = title,
                style = AromaTheme.type.label,
                color = AromaTheme.colors.inkSecondary,
                modifier = Modifier.padding(start = BarMargin + CardPadding, end = PageMargin, bottom = Space.s8).semantics { heading() },
            )
        }
        Card(Modifier.padding(horizontal = BarMargin), contentPadding = PaddingValues(vertical = Space.s4), content = content)
    }
}

private val GroupGap = 28.dp

/** The line between two rows. It begins where their words do. */
@Composable
fun Separator(modifier: Modifier = Modifier, start: Dp = LocalRowInset.current, end: Dp = LocalRowInset.current) {
    val color = AromaTheme.colors.line
    Spacer(
        modifier
            .fillMaxWidth()
            .padding(start = start, end = end)
            .height(HairLine)
            .background(color),
    )
}

/** The same line, drawn at the top of a row that moves with others in a list. */
@Composable
internal fun Modifier.lineAbove(shown: Boolean, start: Dp = PageMargin, end: Dp = PageMargin): Modifier {
    if (!shown) return this
    val color = AromaTheme.colors.line
    return drawBehind {
        val from = (if (layoutDirection == LayoutDirection.Ltr) start else end).toPx()
        val width = size.width - (start + end).toPx()
        drawRect(color, Offset(from, 0f), Size(width, HairLine.toPx()))
    }
}
