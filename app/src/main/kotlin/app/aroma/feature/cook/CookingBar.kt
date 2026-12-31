package app.aroma.feature.cook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.formatDuration
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishImage
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.glass
import app.aroma.ui.components.pressScale
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DishTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import app.aroma.ui.theme.tabular

/** The dish being cooked, with its timer that matters next. [step], counted from 1, is the one a tap leads to. */
@Immutable
data class CookingBarUi(
    val recipeId: String,
    val name: String,
    val photo: Photo?,
    val step: Int,
    val steps: Int,
    val timer: CookTimerUi? = null,
)

data class CookingBarActions(val onOpen: () -> Unit = {}, val onEnd: () -> Unit = {}, val onStopTimer: (id: Long) -> Unit = {})

/**
 * The way back to the dish being cooked, over every tab. Once a timer has rung it says which one, and its button turns the
 * timer off instead of ending the cooking.
 */
@Composable
internal fun CookingBar(bar: CookingBarUi, actions: CookingBarActions, modifier: Modifier = Modifier) {
    val timer = bar.timer
    val rung = timer?.isFinished == true
    val shape = AromaTheme.shapes.menu
    val interaction = remember { MutableInteractionSource() }
    val goOn = stringResource(R.string.recipe_keep_cooking)
    DishTheme(bar.photo) {
        BoxWithConstraints(
            modifier
                .widthIn(max = WidestBar)
                .fillMaxWidth()
                .pressScale(interaction)
                .layeredShadow(AromaTheme.shadows.bar, shape)
                .glass(shape)
                .clickable(interaction, PressTint, role = Role.Button, onClickLabel = goOn, onClick = actions.onOpen)
                .height(cookingBarHeight())
                .padding(start = BarInset, end = if (rung) Space.s12 else Space.s4),
            contentAlignment = Alignment.Center,
        ) {
            val room = maxWidth / LocalDensity.current.fontScale
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (room >= RoomForPhoto) {
                    DishImage(bar.photo, bar.name, PhotoSize.Small, Modifier.padding(end = Space.s12).size(PhotoSide), PhotoShape)
                }
                DishAndStep(bar, rungFor = timer?.label?.takeIf { rung }, Modifier.weight(1f))
                if (timer != null && rung) {
                    val stop = { actions.onStopTimer(timer.id) }
                    PrimaryButton(stringResource(R.string.cook_timer_off), stop, Modifier.padding(start = Space.s12), compact = true)
                    return@Row
                }
                if (timer != null) NextTimer(timer, Modifier.padding(start = Space.s12))
                IconButton(R.drawable.ic_close, stringResource(R.string.cook_end), actions.onEnd, tint = AromaTheme.colors.inkSecondary)
            }
        }
    }
}

/** Below the name stands the step, or what the timer that has rung was for. */
@Composable
private fun DishAndStep(bar: CookingBarUi, rungFor: String?, modifier: Modifier = Modifier) {
    val type = AromaTheme.type
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        Column {
            Text(bar.name, type.cardTitle, maxLines = 1)
            if (rungFor != null) {
                val done = stringResource(R.string.action_done) + SEPARATOR + rungFor
                Text(done, type.meta.copy(fontWeight = FontWeight.SemiBold), color = AromaTheme.colors.accent, maxLines = 1)
            } else {
                StepOf(bar.step, bar.steps, room)
            }
        }
    }
}

/** Large letters and a long time can leave room for the number of the step only. */
@Composable
private fun StepOf(step: Int, steps: Int, room: Int) {
    val style = AromaTheme.type.meta
    val whole = stringResource(R.string.cook_step_of, step, steps)
    val fits = rememberTextMeasurer().measure(whole, style, softWrap = false).size.width <= room
    Text(
        text = if (fits) whole else stringResource(R.string.cook_step, step),
        style = style,
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(whole) },
        maxLines = 1,
    )
}

/** What is left of the timer. A paused one has the pause sign before it. */
@Composable
private fun NextTimer(timer: CookTimerUi, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val type = AromaTheme.type
    val paused = !timer.isRunning
    val left = "${timer.label}, ${LocalResources.current.formatDuration(timer.remainingSeconds.toInt())}"
    val words = if (paused) "$left, ${stringResource(R.string.cook_timer_paused)}" else left
    val sizes = remember(type) { listOf(type.numeral, type.numeralSmall).map { it.tabular() } }
    Row(modifier.clearAndSetSemantics { contentDescription = words }, verticalAlignment = Alignment.CenterVertically) {
        if (paused) DecorativeIcon(R.drawable.ic_pause, colors.inkSecondary, size = Glyph.meta)
        TimerTime(timer, if (paused) colors.inkSecondary else colors.accent, TimeRoom, sizes)
    }
}

private val WidestBar = 460.dp
private val BarInset = 10.dp
private val PhotoSide = 46.dp
private val PhotoShape = RoundedCornerShape(14.dp)
private val TimeRoom = 88.dp

/** In a bar that is narrow for the size of its letters, the words need the room of the photo. */
private val RoomForPhoto = 260.dp

/** The same for every dish, so that the pages can leave room for it. */
@Composable
@ReadOnlyComposable
internal fun cookingBarHeight(): Dp {
    val type = AromaTheme.type
    return with(LocalDensity.current) { lineOf(type.cardTitle) + lineOf(type.meta) } + AroundWords
}

private val AroundWords = 26.dp

/** The height a line really gets: with a large font setting Compose keeps it in proportion to its letters. */
private fun Density.lineOf(style: TextStyle): Dp = style.fontSize.toDp() * (style.lineHeight.value / style.fontSize.value)
