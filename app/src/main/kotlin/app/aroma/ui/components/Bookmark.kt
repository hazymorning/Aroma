package app.aroma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.Motion

/** On the photo of a recipe that is saved. */
@Composable
internal fun SavedMark(saved: Boolean, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.recipes_saved)
    AnimatedVisibility(
        visible = saved,
        modifier = modifier,
        enter = fadeIn(Motion.edge()) + scaleIn(Motion.state(), initialScale = MARK_FROM),
        exit = fadeOut(Motion.edge()) + scaleOut(Motion.edge(), targetScale = MARK_FROM),
    ) {
        Box(
            Modifier.size(MarkSize).background(PhotoSignGround, CircleShape).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { DecorativeIcon(R.drawable.ic_bookmark_filled, Color.White, size = MarkGlyph) }
    }
}

/** On light and on dark photos the white sign needs the same dark ground. */
internal val PhotoSignGround = Color.Black.copy(alpha = 0.42f)
private val MarkSize = 30.dp
private val MarkGlyph = 16.dp
private const val MARK_FROM = 0.7f
