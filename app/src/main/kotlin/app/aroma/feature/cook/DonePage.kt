package app.aroma.feature.cook

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.PhotoSize
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishImage
import app.aroma.ui.components.RatingChoice
import app.aroma.ui.components.Text
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.softEdges
import app.aroma.ui.components.wholeWordStyle
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.layeredShadow
import java.time.LocalDate

/** The dish, and the stars for it. Once it is marked as cooked, the day stands on its photo. */
@Composable
internal fun DonePage(state: CookUiState, actions: CookActions, photoBeside: Boolean) {
    // In a low window the stars are in view right away only if everything stands closer together.
    val low = LocalWindowLayout.current.shortHeight
    val edge = if (low) Space.s12 else StepPadding
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        Column(
            Modifier
                .fillMaxSize()
                .softEdges(edge, scroll)
                .verticalScroll(scroll)
                .aboveSystemBar()
                .padding(vertical = edge),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            if (!photoBeside) {
                if (low) {
                    CookedOn(state.cookedOn, Modifier.padding(bottom = Space.s16))
                } else {
                    ServedDish(state, minOf(width - PageMargin * 2, height * PHOTO_SHARE), Modifier.padding(bottom = Space.s32))
                }
            }
            Text(stringResource(R.string.cook_finished_title), AromaTheme.type.eyebrow)
            DishName(state.recipe?.name.orEmpty(), width - PageMargin * 2, Modifier.padding(top = Space.s4))
            TimesAndStars(state, actions, low)
            if (state.markError != null) {
                Text(
                    text = stringResource(state.markError.messageRes()),
                    style = AromaTheme.type.bodySmall,
                    color = AromaTheme.colors.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12).announcesChanges(),
                )
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

private const val PHOTO_SHARE = 0.48f

@Composable
private fun DishName(name: String, width: Dp, modifier: Modifier = Modifier) {
    val sizes = AromaTheme.type.let { listOf(it.displaySmall, it.feature) }
    Text(
        text = name,
        style = wholeWordStyle(name, width, sizes, lines = 2),
        textAlign = TextAlign.Center,
        modifier = modifier.padding(horizontal = PageMargin).semantics { heading() },
    )
}

/** The line for the count is empty until the dish is marked, and also if only an older date is known. A [low] window has no such line. */
@Composable
private fun TimesAndStars(state: CookUiState, actions: CookActions, low: Boolean) {
    val times = state.timesCooked
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (times > 0 || !low) {
            Text(
                text = if (times > 0) pluralStringResource(R.plurals.cook_times, times, times) else "",
                style = AromaTheme.type.subtitle,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Space.s4).announcesChanges(),
            )
        }
        RatingChoice(state.recipe?.rating, actions.onRate, Modifier.padding(top = if (low) Space.s8 else Space.s16), clearable = true)
    }
}

/** The photo of the dish, as large as the [room] lets it be. */
@Composable
internal fun ServedDish(state: CookUiState, room: Dp, modifier: Modifier = Modifier) {
    val shape = AromaTheme.shapes.large
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.size(minOf(LargestPhoto, room)).layeredShadow(AromaTheme.shadows.photo, shape)) {
            DishImage(state.recipe?.photo, state.recipe?.name.orEmpty(), PhotoSize.Full, Modifier.matchParentSize(), shape)
            CookedOn(state.cookedOn, Modifier.align(Alignment.BottomCenter).padding(Space.s16))
        }
    }
}

private val LargestPhoto = 340.dp

@Composable
private fun CookedOn(day: LocalDate?, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = day != null,
        enter = scaleIn(Motion.state(), initialScale = NOTE_FROM) + fadeIn(Motion.edge()),
        exit = fadeOut(Motion.edge()),
        modifier = modifier,
    ) {
        val date = day ?: return@AnimatedVisibility
        val locale = currentLocale()
        val words = remember(date, locale) { writtenDate(date, "MMMMd", locale) }
        Row(
            Modifier
                .background(Color.Black.copy(alpha = NOTE_GROUND), CircleShape)
                .padding(start = Space.s12, end = Space.s16, top = Space.s8, bottom = Space.s8),
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DecorativeIcon(R.drawable.ic_check, Color.White, size = Glyph.meta)
            Text(stringResource(R.string.cook_stamp) + SEPARATOR + words, AromaTheme.type.label, color = Color.White, maxLines = 1)
        }
    }
}

private const val NOTE_FROM = 0.9f
private const val NOTE_GROUND = 0.62f
