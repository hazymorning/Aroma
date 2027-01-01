package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.PressTintOnButton
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.delay

val ButtonHeight: Dp = 56.dp
private val CompactButtonHeight: Dp = 42.dp
val CompactButtonPadding: Dp = Space.s16

/** For a hand that is stirring or pushing a trolley. */
val TallButtonHeight: Dp = 64.dp
internal const val DISABLED = 0.38f

/** The one thing to do on a page. Where its [text] does not fit on one line, the button says it [short]. */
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
    short: String? = null,
) {
    val colors = AromaTheme.colors
    val usable = enabled && !loading
    val fill by animateColorAsState(if (enabled || loading) colors.button else colors.raised, Motion.state(), label = "fill")
    val content by animateColorAsState(if (enabled || loading) colors.onButton else colors.inkTertiary, Motion.state(), label = "content")
    ButtonFrame(
        onClick = onClick,
        enabled = usable,
        surface = { drawBehind { drawRect(fill) } },
        content = content,
        height = heightOf(compact, tall),
        press = PressTintOnButton,
        modifier = modifier,
    ) { tint ->
        Busy(loading, tint) {
            AnimatedContent(
                targetState = ButtonWords(text, short, icon, trailingIcon),
                transitionSpec = { fadeThrough() },
                contentAlignment = Alignment.Center,
                label = "primaryLabel",
            ) { words -> ButtonLabel(words.text, words.icon, tint, compact, words.trailingIcon, words.short) }
        }
    }
}

private data class ButtonWords(
    val text: String,
    val short: String?,
    @param:DrawableRes val icon: Int?,
    @param:DrawableRes val trailingIcon: Int?,
)

/** TalkBack reads out what is [spoken], for a [text] that is too short on its own. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    tall: Boolean = false,
    @DrawableRes icon: Int? = null,
    tint: Color = Color.Unspecified,
    spoken: String = text,
) {
    val colors = AromaTheme.colors
    ButtonFrame(
        onClick = onClick,
        enabled = enabled,
        surface = { background(colors.raised) },
        content = if (enabled) tint.takeOrElse { colors.ink } else colors.inkTertiary,
        height = heightOf(compact, tall),
        press = PressTint,
        modifier = modifier,
    ) { ink -> ButtonLabel(text, icon, ink, compact, spoken = spoken) }
}

private fun heightOf(compact: Boolean, tall: Boolean): Dp =
    when {
        compact -> CompactButtonHeight
        tall -> TallButtonHeight
        else -> ButtonHeight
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
    surface: Modifier.() -> Modifier,
    content: Color,
    height: Dp,
    press: IndicationNodeFactory,
    modifier: Modifier = Modifier,
    label: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .pressScale(interaction)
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
                    .surface()
                    .indication(interaction, press)
                    .padding(vertical = Space.s8)
                    .sides(if (height == CompactButtonHeight) CompactButtonPadding else ButtonPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) { label(content) }
    }
}

private val ButtonPadding = 24.dp
private val LeastButtonPadding = 14.dp

/** Room of [width] on both sides, and less where the words need it. */
private fun Modifier.sides(width: Dp): Modifier =
    layout { measurable, constraints ->
        val label = measurable.measure(constraints.copy(minWidth = 0).offset(horizontal = -LeastButtonPadding.roundToPx() * 2))
        val whole = constraints.constrainWidth(label.width + width.roundToPx() * 2)
        layout(whole, label.height) { label.placeRelative((whole - label.width) / 2, 0) }
    }

/** Where the room runs out, the signs give way before the words do. */
@Composable
private fun ButtonLabel(
    text: String,
    @DrawableRes icon: Int?,
    color: Color,
    compact: Boolean,
    @DrawableRes trailingIcon: Int? = null,
    short: String? = null,
    spoken: String = text,
) {
    val style = if (compact) AromaTheme.type.buttonSmall else AromaTheme.type.button
    Layout(
        contents =
            listOf(
                { icon?.let { DecorativeIcon(it, color) } },
                {
                    val aloud = Modifier.clearAndSetSemantics { contentDescription = spoken }
                    Text(text, style, if (spoken == text) Modifier else aloud, color, TextAlign.Center)
                    // Only the one that is shown is read out.
                    if (short != null) Text(short, style, aloud, color, TextAlign.Center)
                },
                { trailingIcon?.let { DecorativeIcon(it, color) } },
            ),
    ) { (leading, words, trailing), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val whole = words.first()
        val label = (if (whole.maxIntrinsicWidth(loose.maxHeight) <= loose.maxWidth) whole else words.last()).measure(loose)
        val gap = SignGap.roundToPx()
        var room = constraints.maxWidth - label.width
        val signs =
            listOf(leading, trailing).map { sign ->
                sign
                    .firstOrNull()
                    ?.measure(loose)
                    ?.takeIf { it.width + gap <= room }
                    ?.also { room -= it.width + gap }
            }
        val row = listOfNotNull(signs.first(), label, signs.last())
        val height = row.maxOf { it.height }
        layout(row.sumOf { it.width } + gap * (row.size - 1), height) {
            var x = 0
            row.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}

private val SignGap = 10.dp

@Composable
internal fun ButtonProgress(color: Color) {
    CircularProgressIndicator(strokeWidth = 2.dp, color = color, modifier = Modifier.size(Glyph.control))
}

@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    inline: Boolean = false,
    done: Boolean = false,
    spoken: String = text,
) {
    val ink = AromaTheme.colors.ink
    val interaction = remember { MutableInteractionSource() }
    val style = (if (inline) AromaTheme.type.meta else AromaTheme.type.label).copy(fontWeight = FontWeight.SemiBold)
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(
        modifier =
            modifier
                .then(if (inline) Modifier else Modifier.heightIn(min = TouchTarget))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.pressTintAround(interaction, RoundedCornerShape(line / 2)), verticalAlignment = Alignment.CenterVertically) {
            val sign = if (done) R.drawable.ic_check else icon
            if (sign != null) {
                DecorativeIcon(sign, ink, Modifier.onStartMargin(sign))
                Spacer(Modifier.width(Space.s4))
            }
            val aloud = if (spoken == text) Modifier else Modifier.clearAndSetSemantics { contentDescription = spoken }
            Text(text, style, aloud, ink, maxLines = if (inline) 1 else 2)
        }
    }
}

/** Where a round button stands says how large it is and what it is made of. */
enum class IconButtonPlace(internal val circle: Dp) {
    /** In a row or beside a title, without a ground of its own. */
    Content(IconCircle),

    /** On a surface, to count up or down. */
    Surface(36.dp),

    /** At the end of a field, to put in what was typed. */
    Field(CompactButtonHeight),
    Header(HeadButton),

    /** On a photo, whose colours nobody knows beforehand. */
    Photo(HeadButton),
    Bar(ButtonHeight),
    TallBar(TallButtonHeight),
}

/** Once it is [confirmed], a tick stands in the sign, where it had a plus before. */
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
    tint: Color = Color.Unspecified,
    repeats: Boolean = false,
) {
    val colors = if (place == IconButtonPlace.Header) headGlass() else AromaTheme.colors
    val surface =
        when (place) {
            IconButtonPlace.Content -> Modifier.clip(CircleShape)
            IconButtonPlace.Surface -> Modifier.clip(CircleShape).background(colors.raised)
            IconButtonPlace.Field -> Modifier.clip(CircleShape).background(colors.button)
            IconButtonPlace.Photo -> Modifier.clip(CircleShape).background(PhotoSignGround)
            else -> Modifier.layeredShadow(AromaTheme.shadows.button, CircleShape).glass(CircleShape, colors)
        }
    val interaction = remember { MutableInteractionSource() }
    val shown by animateFloatAsState(if (enabled) 1f else DISABLED, Motion.state(), label = "iconButton")
    val act = if (repeats) repeatedWhileHeld(interaction, enabled, onClick) else onClick
    Box(
        modifier =
            modifier
                .then(if (place == IconButtonPlace.Content) Modifier else Modifier.pressScale(interaction))
                .size(maxOf(TouchTarget, place.circle))
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = act),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(place.circle)
                .then(surface)
                .indication(interaction, if (place == IconButtonPlace.Field) PressTintOnButton else PressTint),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(if (confirmed) icon.done() else icon, animationSpec = Motion.state(), label = "iconButton") {
                Icon(
                    painterResource(it),
                    contentDescription = contentDescription,
                    tint =
                        when (place) {
                            IconButtonPlace.Field -> colors.onButton
                            IconButtonPlace.Photo -> Color.White
                            else -> tint.takeOrElse { colors.ink }
                        },
                    modifier = Modifier.size(Glyph.control).graphicsLayer { alpha = shown },
                )
            }
        }
        AnimatedVisibility(
            visible = dot,
            enter = fadeIn(Motion.edge()),
            exit = fadeOut(Motion.edge()),
            modifier = Modifier.align(Alignment.TopEnd).padding(DotInset),
        ) {
            Box(Modifier.size(DotSize).background(colors.accent, CircleShape))
        }
    }
}

@DrawableRes
private fun Int.done(): Int =
    when (this) {
        R.drawable.ic_calendar_add -> R.drawable.ic_calendar_done
        R.drawable.ic_basket_add -> R.drawable.ic_basket_done
        else -> R.drawable.ic_check
    }

/** Held down, a button does its thing again and again. Letting go then adds no further one. */
@Composable
private fun repeatedWhileHeld(interaction: InteractionSource, enabled: Boolean, onClick: () -> Unit): () -> Unit {
    val held by interaction.collectIsPressedAsState()
    val act by rememberUpdatedState(onClick)
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(held, enabled) {
        repeated = false
        if (!held || !enabled) return@LaunchedEffect
        delay(HELD_MILLIS)
        repeated = true
        while (true) {
            act()
            delay(REPEAT_MILLIS)
        }
    }
    return { if (repeated) repeated = false else act() }
}

private const val HELD_MILLIS = 450L
private const val REPEAT_MILLIS = 110L

private val IconCircle: Dp = 40.dp

/** The round buttons over a page. */
val HeadButton: Dp = 44.dp

private val DotSize = 8.dp
private val DotInset = 9.dp
