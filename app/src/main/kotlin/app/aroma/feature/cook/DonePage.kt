package app.aroma.feature.cook

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.RatingInput
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.inViewAboveBar
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

@Composable
internal fun DonePage(state: CookUiState, actions: CookActions, barRoom: Dp) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .inViewAboveBar(barRoom)
            .padding(start = PageMargin, end = PageMargin, top = Space.s32, bottom = Space.s32 + barRoom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        if (!LocalWindowLayout.current.shortHeight) {
            RecipeImage(
                image = state.recipe?.photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier = Modifier.size(DonePhotoSize),
            )
            Spacer(Modifier.height(Space.s32))
        }
        Text(text = stringResource(R.string.cook_finished_title), style = AromaTheme.type.display, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.s12))
        Text(
            text = stringResource(R.string.cook_rate_question),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Space.s16 - ratingTouchInset(DoneStarSize)))
        RatingInput(state.recipe?.rating, DoneStarSize, onRate = actions.onRate, clearable = true)
        Spacer(Modifier.height(Space.s32 - ratingTouchInset(DoneStarSize)))
        MarkCooked(state.markedCooked, state.markError, actions.onMarkCooked)
        Spacer(Modifier.weight(2f))
    }
}

private val DonePhotoSize = 112.dp
private val DoneStarSize = 32.dp

@Composable
private fun MarkCooked(marked: Boolean, error: AromaError?, onMark: () -> Unit) {
    AnimatedContent(
        targetState = marked,
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.state()) },
        contentAlignment = Alignment.Center,
        label = "markCooked",
    ) { done ->
        if (done) {
            Row(modifier = Modifier.heightIn(min = TouchTarget).announcesChanges(), verticalAlignment = Alignment.CenterVertically) {
                DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.accent)
                Spacer(Modifier.width(Space.s8))
                Text(stringResource(R.string.cook_marked), style = AromaTheme.type.label)
            }
        } else {
            SecondaryButton(stringResource(R.string.cook_mark_cooked), onMark, icon = R.drawable.ic_check)
        }
    }
    if (error != null) {
        Text(
            text = stringResource(error.messageRes()),
            style = AromaTheme.type.bodySmall,
            color = AromaTheme.colors.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Space.s8).announcesChanges(),
        )
    }
}
