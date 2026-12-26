package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.PressTintOnInk
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow

val ButtonHeight: Dp = 48.dp
private val CompactButtonHeight: Dp = 36.dp
val CompactButtonPadding: Dp = Space.s16
val CompactButtonReach: Dp = (TouchTarget - CompactButtonHeight) / 2
val TallButtonHeight: Dp = 56.dp
internal const val DISABLED = 0.38f

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    compact: Boolean = false,
    tall: Boolean = false,
    @DrawableRes icon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
) {
    val colors = AromaTheme.colors
    val usable = enabled && !loading
    val fill by animateColorAsState(if (enabled || loading) colors.ink else colors.surfacePressed, Motion.state(), label = "fill")
    val content by animateColorAsState(if (enabled || loading) colors.onInk else colors.inkTertiary, Motion.state(), label = "content")
    ButtonFrame(
        onClick = onClick,
        enabled = usable,
        fill = { fill },
        content = content,
        height =
            if (compact) {
                CompactButtonHeight
            } else if (tall) {
                TallButtonHeight
            } else {
                ButtonHeight
            },
        onInk = true,
        modifier = modifier,
    ) { tint ->
        Busy(loading, tint) {
            AnimatedContent(
                targetState = ButtonWords(text, icon, trailingIcon),
                transitionSpec = { fadeThrough() },
                contentAlignment = Alignment.Center,
                label = "primaryLabel",
            ) { words -> ButtonLabel(words.text, words.icon, tint, trailingIcon = words.trailingIcon) }
        }
    }
}

private data class ButtonWords(
    val text: String,
    @param:DrawableRes val icon: Int?,
    @param:DrawableRes val trailingIcon: Int?,
)

@Composable
internal fun BoxScope.FloatingButton(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
) {
    val above = if (LocalWindowLayout.current.floatingActions) PageMargin else Space.s16
    AnimatedVisibility(
        visible = !WindowInsets.isImeVisible,
        enter = fadeIn(Motion.edge()),
        exit = fadeOut(Motion.edge()),
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = PageMargin, bottom = LocalBottomBarInset.current + above),
    ) {
        PrimaryButton(
            text = text,
            onClick = onClick,
            tall = true,
            icon = icon,
            modifier = Modifier.layeredShadow(AromaTheme.shadows.menu, CircleShape),
        )
    }
}

val FloatingButtonRoom: Dp = TallButtonHeight + Space.s16 * 2

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    val fill = AromaTheme.tonalFill
    ButtonFrame(
        onClick = onClick,
        enabled = true,
        fill = { fill },
        content = AromaTheme.colors.ink,
        height = if (compact) CompactButtonHeight else ButtonHeight,
        onInk = false,
        modifier = modifier,
    ) { tint -> ButtonLabel(text, icon, tint) }
}

@Composable
private fun Busy(loading: Boolean, tint: Color, label: @Composable () -> Unit) {
    val busy by animateFloatAsState(if (loading) 1f else 0f, Motion.edge(), label = "busy")
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { alpha = 1f - busy }) { label() }
        AnimatedVisibility(visible = loading, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) { ButtonProgress(tint) }
    }
}

@Composable
private fun ButtonFrame(
    onClick: () -> Unit,
    enabled: Boolean,
    fill: () -> Color,
    content: Color,
    height: Dp,
    onInk: Boolean,
    modifier: Modifier = Modifier,
    label: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .heightIn(min = maxOf(TouchTarget, height))
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        Row(
            modifier =
                Modifier
                    .wrapContentHeight()
                    .heightIn(min = height)
                    .clip(CircleShape)
                    .drawBehind { drawRect(fill()) }
                    .indication(interaction, if (onInk) PressTintOnInk else PressTint)
                    .padding(horizontal = if (height == CompactButtonHeight) CompactButtonPadding else Space.s24, vertical = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) { label(content) }
    }
}

@Composable
private fun ButtonLabel(
    text: String,
    @DrawableRes icon: Int?,
    color: Color,
    @DrawableRes trailingIcon: Int? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon?.let {
            DecorativeIcon(it, color)
            Spacer(Modifier.width(Space.s8))
        }
        Text(text, style = AromaTheme.type.label, color = color, maxLines = 1)
        trailingIcon?.let {
            Spacer(Modifier.width(Space.s8))
            DecorativeIcon(it, color)
        }
    }
}

@Composable
internal fun ButtonProgress(color: Color) {
    CircularProgressIndicator(strokeWidth = 1.5.dp, color = color, modifier = Modifier.size(Glyph.control))
}

@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    inline: Boolean = false,
) {
    val accent = AromaTheme.colors.accent
    val interaction = remember { MutableInteractionSource() }
    val style = if (inline) AromaTheme.type.meta else AromaTheme.type.label
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(
        modifier =
            modifier
                .then(if (inline) Modifier else Modifier.heightIn(min = TouchTarget))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .offset(x = -Space.s4)
                .clip(RoundedCornerShape(line / 2))
                .indication(interaction, PressTint)
                .padding(horizontal = Space.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let {
                DecorativeIcon(it, accent)
                Spacer(Modifier.width(Space.s4))
            }
            Text(text, style = style, color = accent, maxLines = if (inline) 1 else 2)
        }
    }
}

enum class IconButtonPlace {
    Content,
    Bar,
    Photo,
    TallBar,
    Header,
}

@Composable
fun IconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    place: IconButtonPlace = IconButtonPlace.Content,
    enabled: Boolean = true,
    dot: Boolean = false,
    confirmed: Boolean = false,
) {
    val colors = AromaTheme.colors
    val fill =
        when (place) {
            IconButtonPlace.Content, IconButtonPlace.Bar, IconButtonPlace.TallBar -> AromaTheme.tonalFill
            IconButtonPlace.Header -> Color.Transparent
            IconButtonPlace.Photo -> colors.background.copy(alpha = ON_PHOTO)
        }
    val circle =
        when (place) {
            IconButtonPlace.Bar -> TouchTarget
            IconButtonPlace.TallBar -> TallButtonHeight
            else -> IconCircle
        }
    val interaction = remember { MutableInteractionSource() }
    val shown by animateFloatAsState(if (enabled) 1f else DISABLED, Motion.state(), label = "iconButton")
    Box(
        modifier =
            modifier
                .size(maxOf(TouchTarget, circle))
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(circle)
                .clip(CircleShape)
                .background(fill)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            val glyph = if (confirmed) R.drawable.ic_check else icon
            Crossfade(glyph, animationSpec = Motion.state(), label = "iconButton") {
                Icon(
                    painterResource(it),
                    contentDescription = contentDescription,
                    tint = if (confirmed) colors.accent else colors.ink,
                    modifier =
                        Modifier
                            .size(if (place == IconButtonPlace.Header) Glyph.nav else Glyph.control)
                            .graphicsLayer { alpha = shown },
                )
            }
        }
        AnimatedVisibility(
            visible = dot,
            enter = fadeIn(Motion.edge()),
            exit = fadeOut(Motion.edge()),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = Space.s4, end = Space.s4),
        ) {
            Box(Modifier.size(DotSize).background(colors.accent, CircleShape))
        }
    }
}

val IconCircle: Dp = 40.dp
val IconButtonReach: Dp = (TouchTarget - IconCircle) / 2

private val DotSize = 8.dp
private const val ON_PHOTO = 0.9f
