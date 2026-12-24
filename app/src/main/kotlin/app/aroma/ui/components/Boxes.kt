package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

@Composable
fun TonalBox(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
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
                .clickable(interactionSource = interaction, indication = PressTint, role = Role.Button, onClick = onClick)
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

@Composable
fun TonalBoxPart(part: BoxPart, modifier: Modifier = Modifier, clip: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val top by animateDpAsState(if (part.isTop) Radius.box else 0.dp, cornerSpec(part.isTop), label = "topCorners")
    val bottom by animateDpAsState(if (part.isBottom) Radius.box else 0.dp, cornerSpec(part.isBottom), label = "bottomCorners")
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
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

fun BoxPart.liftedShape(lift: Float): Shape {
    val top = if (isTop) Radius.box else lerp(0.dp, Radius.box, lift)
    val bottom = if (isBottom) Radius.box else lerp(0.dp, Radius.box, lift)
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

private fun cornerSpec(round: Boolean): FiniteAnimationSpec<Dp> = Motion.state(delayMillis = if (round) Motion.EDGE else 0)

@Composable
internal fun BoxHeader(title: String, meta: String? = null, padding: Dp = 0.dp, onClick: (() -> Unit)? = null) {
    val tap = if (onClick != null) Modifier.heightIn(min = TouchTarget).clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        Modifier
            .then(tap)
            .padding(horizontal = padding)
            .fillMaxWidth()
            .heightIn(min = BoxHeaderHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = AromaTheme.type.label,
            color = AromaTheme.colors.ink,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (meta != null) {
            Spacer(Modifier.width(Space.s12))
            RollingText(meta, style = AromaTheme.type.meta)
        }
        if (onClick != null) {
            Spacer(Modifier.width(Space.s4))
            DecorativeIcon(R.drawable.ic_chevron_right, AromaTheme.colors.inkSecondary)
        }
    }
}

private val BoxHeaderHeight = 24.dp

@Composable
fun GroupHead(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AromaTheme.type.label,
        color = AromaTheme.colors.inkSecondary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun SmallNote(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AromaTheme.type.bodySmall, modifier = modifier.padding(horizontal = PageMargin))

@Composable
internal fun Group(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = if (first) 0.dp else SectionGap)) {
        GroupHead(title, Modifier.padding(bottom = Space.s12))
        TonalBox(contentPadding = PaddingValues(), content = content)
    }
}

@Composable
fun Separator(modifier: Modifier = Modifier, start: Dp = BoxPadding) {
    val color = AromaTheme.colors.separator
    Canvas(modifier.fillMaxWidth().padding(start = start).height(1.dp)) {
        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1f)
    }
}

@Composable
internal fun IconCircleMark(
    @DrawableRes icon: Int,
) {
    Box(
        Modifier.size(IconCircle).background(AromaTheme.tonalFill, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        DecorativeIcon(icon, AromaTheme.colors.ink)
    }
}
