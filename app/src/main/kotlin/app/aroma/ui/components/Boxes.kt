package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.Space

/** For states, actions or figures, not body text; controls inside get a lighter fill to stand out. */
@Composable
fun TonalBox(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    contentPadding: PaddingValues = PaddingValues(BoxPadding),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AromaTheme.colors
    val fill = AromaTheme.tonalFill
    val interaction = remember { MutableInteractionSource() }
    val tap =
        if (onClick != null) {
            Modifier
                .pressScale(interaction)
                .clip(AromaTheme.shapes.box)
                .clickable(
                    interactionSource = interaction,
                    indication = PressTint,
                    onClickLabel = onClickLabel,
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier.clip(AromaTheme.shapes.box)
        }
    Column(
        modifier
            .fillMaxWidth()
            .then(tap)
            .background(fill)
            .padding(contentPadding),
    ) {
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceInBox) { content() }
    }
}

/** An item's place in a box spanning several lazy-list items, which decides its rounded corners. */
enum class BoxPart(internal val isTop: Boolean, internal val isBottom: Boolean) {
    Whole(true, true),
    Top(true, false),
    Middle(false, false),
    Bottom(false, true),
    ;

    companion object {
        fun of(index: Int, count: Int): BoxPart =
            when {
                count == 1 -> Whole
                index == 0 -> Top
                index == count - 1 -> Bottom
                else -> Middle
            }
    }
}

/**
 * One lazy-list item's slice of a box spanning several items, without padding.
 * Pass [clip] false while its row is dragged, so the lifted row is not cut off.
 */
@Composable
fun TonalBoxPart(part: BoxPart, modifier: Modifier = Modifier, clip: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val top by animateDpAsState(if (part.isTop) Radius.box else 0.dp, cornerSpec(part.isTop), label = "topCorners")
    val bottom by animateDpAsState(if (part.isBottom) Radius.box else 0.dp, cornerSpec(part.isBottom), label = "bottomCorners")
    val shape =
        androidx.compose.foundation.shape
            .RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val fill = AromaTheme.tonalFill
    val inner = AromaTheme.colors.surfaceInBox
    Column(
        modifier
            .fillMaxWidth()
            .then(if (clip) Modifier.clip(shape).background(fill) else Modifier.background(fill, shape)),
    ) {
        CompositionLocalProvider(LocalTonalFill provides inner) { content() }
    }
}

/** Dragged row shape; corners round from the part's to a full box's as [lift] goes from 0 to 1. */
fun BoxPart.liftedShape(lift: Float): Shape {
    val top = if (isTop) Radius.box else lerp(0.dp, Radius.box, lift)
    val bottom = if (isBottom) Radius.box else lerp(0.dp, Radius.box, lift)
    return androidx.compose.foundation.shape
        .RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Rounding waits until a removed neighbour starts fading, so no notch shows; squaring starts at once. */
private fun cornerSpec(round: Boolean): FiniteAnimationSpec<Dp> =
    if (round) tween(Motion.STATE, delayMillis = Motion.EDGE, easing = Motion.Decelerate) else Motion.state()

/** Numbers in [meta] roll as they change; [chevron] marks a box that navigates. */
@Composable
fun BoxHeader(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    chevron: Boolean = false,
    titleColor: androidx.compose.ui.graphics.Color = AromaTheme.colors.ink,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = BoxHeaderHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = AromaTheme.type.label,
            color = titleColor,
            modifier =
                Modifier
                    .weight(1f)
                    .semantics { heading() },
        )
        if (meta != null) {
            Spacer(Modifier.width(Space.s12))
            RollingText(meta, style = AromaTheme.type.meta)
        }
        if (chevron) {
            Spacer(Modifier.width(Space.s4))
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = AromaTheme.colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

/** One meta line tall, so headers with and without a chevron match in height. */
private val BoxHeaderHeight = 24.dp

/** Heading above a group's box, as in settings and the shopping list. */
@Composable
fun GroupHead(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AromaTheme.type.label,
        color = AromaTheme.colors.inkSecondary,
        modifier = modifier.semantics { heading() },
    )
}

/** 1 px divider between rows in a box, inset to the row text; the app draws no other lines. */
@Composable
fun Separator(modifier: Modifier = Modifier, start: Dp = BoxPadding) {
    val color = AromaTheme.colors.separator
    Canvas(
        modifier
            .fillMaxWidth()
            .padding(start = start)
            .height(1.dp),
    ) {
        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1f)
    }
}

/** Decorative icon on a tonal circle showing what a box is about; not a button. */
@Composable
fun IconCircleMark(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.Box(
        modifier
            .size(IconCircle)
            .background(AromaTheme.tonalFill, androidx.compose.foundation.shape.CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = AromaTheme.colors.ink, modifier = Modifier.size(Glyph.control))
    }
}
