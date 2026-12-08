package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow

val ButtonHeight: Dp = 48.dp

/** Fits inside a box. */
val CompactButtonHeight: Dp = 36.dp

/** How far a compact button's touch area reaches past its pill, above and below; spacing is measured from the pill. */
val CompactButtonReach: Dp = (TouchTarget - CompactButtonHeight) / 2

/** For cook mode, easier to hit from across the counter. */
val TallButtonHeight: Dp = 56.dp

/** Content alpha of a disabled control. */
internal const val DISABLED = 0.38f

/** A screen's main action; while [loading], a spinner replaces the label at the same width. */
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
    // Until it can act, it rests in the paper's own pressed tone rather than a grey wash of ink.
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
                transitionSpec = {
                    fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using
                        SizeTransform(clip = false) { _, _ -> Motion.state() }
                },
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

/**
 * The one button that floats: the library's way to add a recipe, in the bottom end corner of the page, which runs on
 * beneath it. An ink pill with a glyph and a word, tall as cook mode's buttons, it casts the shadow of what floats. It
 * keeps clear of the tab bar, and hides with it while the keyboard is up.
 */
@Composable
fun BoxScope.FloatingButton(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val above = if (LocalWindowLayout.current.floatingActions) PageMargin else Space.s16
    AnimatedVisibility(
        visible = !WindowInsets.isImeVisible,
        enter = fadeIn(Motion.edge()),
        exit = fadeOut(Motion.edge()),
        modifier =
            modifier
                .align(Alignment.BottomEnd)
                .padding(end = PageMargin, bottom = LocalBottomBarInset.current + above),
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

/** Room a page leaves at its end, so what ends it scrolls clear of a [FloatingButton] and the shadow it casts. */
val FloatingButtonRoom: Dp = TallButtonHeight + Space.s16 * 2

/** Action beside the main one. */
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

/** Cross-fades [label] with a spinner; the label stays laid out, so the button keeps its width. */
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
    // Width reaches the pill but height does not, so a compact pill stays 36 dp in a 48 dp target.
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
                    // Drawn, not composed, so the animated fill causes no recomposition.
                    .drawBehind { drawRect(fill()) }
                    .indication(interaction, if (onInk) PressTintOnInk else PressTint)
                    .padding(horizontal = if (height == CompactButtonHeight) Space.s16 else Space.s24, vertical = Space.s8),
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
            Icon(painterResource(it), contentDescription = null, tint = color, modifier = Modifier.size(Glyph.control))
            Spacer(Modifier.width(Space.s8))
        }
        Text(text, style = AromaTheme.type.label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailingIcon?.let {
            Spacer(Modifier.width(Space.s8))
            Icon(painterResource(it), contentDescription = null, tint = color, modifier = Modifier.size(Glyph.control))
        }
    }
}

/** The app's only spinner, shown in a button or in place of one while its action runs. */
@Composable
fun ButtonProgress(color: Color, modifier: Modifier = Modifier) {
    CircularProgressIndicator(strokeWidth = 1.5.dp, color = color, modifier = modifier.size(Glyph.control))
}

/** Accent text button aligned to the content edge; [inline] fits within a line of meta text. */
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
                // Inline, the touch target extends past the line without a min height that would push lines apart.
                .then(if (inline) Modifier else Modifier.heightIn(min = TouchTarget))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                // The press tint extends past the words on both sides while the words stay on the edge.
                .offset(x = -Space.s4)
                // A radius of half a line height keeps a wrapped second line's first letters unclipped.
                .clip(RoundedCornerShape(line / 2))
                .indication(interaction, PressTint)
                .padding(horizontal = Space.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let {
                Icon(painterResource(it), contentDescription = null, tint = accent, modifier = Modifier.size(Glyph.control))
                Spacer(Modifier.width(Space.s4))
            }
            Text(
                text,
                style = style,
                color = accent,
                maxLines = if (inline) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Where an icon button sits, which sets its circle's size and fill. */
enum class IconButtonPlace {
    /** On the page or in a box. */
    Content,

    Bar,

    /** On a light circle so it reads on any picture. */
    Photo,

    /** Cook mode's bar, next to the tall button. */
    TallBar,

    /** Bare glyph in a page header; the circle shows only while pressed. */
    Header,
}

/** [dot] flags a state such as an active filter; [confirmed] swaps the icon for a check. */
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
            // What holds the button sets the fill: a circle on a docked bar, none on a floating one.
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
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = Space.s4, end = Space.s4),
        ) {
            Box(
                Modifier
                    .size(DotSize)
                    .background(colors.accent, CircleShape),
            )
        }
    }
}

/** Circle diameter of an icon button on the page or on a photo. */
val IconCircle: Dp = 40.dp

/** Target overhang past the circle; end rows this much short of the margin to align the circle. */
val IconButtonReach: Dp = (TouchTarget - IconCircle) / 2

private val DotSize = 8.dp

/** Background alpha of an icon button's circle on a photo. */
private const val ON_PHOTO = 0.9f
