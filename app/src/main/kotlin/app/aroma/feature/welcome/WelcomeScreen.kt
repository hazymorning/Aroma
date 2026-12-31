package app.aroma.feature.welcome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.AromaEmblem
import app.aroma.ui.components.GROWTH_SECONDS
import app.aroma.ui.components.MILLIS_PER_SECOND
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.emblemSize
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** Lies over the app until someone begins. */
@Composable
internal fun Welcome(visible: Boolean, onBegin: () -> Unit, onRestore: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = EnterTransition.None,
        exit = fadeOut(Motion.state()),
    ) { WelcomeScreen(onBegin, onRestore) }
}

/** The mark of the app opens as it does at the end of the settings, and below it stands what the app is for. */
@Composable
internal fun WelcomeScreen(onBegin: () -> Unit, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    val window = LocalWindowLayout.current
    val growth = remember { Animatable(0f) }
    LaunchedEffect(growth) {
        growth.animateTo(GROWTH_SECONDS, tween((GROWTH_SECONDS * MILLIS_PER_SECOND).toInt(), easing = LinearEasing))
    }
    // It takes the room it is given, and stays away where that is too little.
    val emblem: @Composable (room: Dp) -> Unit = { room ->
        val size = minOf(emblemSize(share = EMBLEM_SHARE, max = LargestEmblem), room)
        if (size >= SmallestEmblem) AromaEmblem(turning = true, growth = { growth.value }, Modifier.size(size))
    }
    // Nothing below it can be tapped.
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(AromaTheme.colors.background)
            .pointerInput(Unit) { detectTapGestures {} }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = PageMargin),
    ) {
        val height = maxHeight
        if (window.shortHeight && window.tabsAtSide) {
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(Space.s48, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                emblem(height)
                Column(Modifier.widthIn(max = WordsWidth).verticalScroll(rememberScrollState()), Arrangement.spacedBy(Space.s24)) {
                    Words(TextAlign.Start)
                    Ways(onBegin, onRestore)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) { emblem(maxHeight) }
                Words(TextAlign.Center, Modifier.widthIn(max = WordsWidth))
                val above = if (window.shortHeight) Space.s24 else Space.s40
                Ways(onBegin, onRestore, Modifier.widthIn(max = WordsWidth).padding(top = above, bottom = Space.s16))
                if (window.tabsAtSide) Spacer(Modifier.weight(SPACE_BELOW))
            }
        }
    }
}

@Composable
private fun Words(align: TextAlign, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(Space.s12)) {
        val type = AromaTheme.type
        val title = if (LocalWindowLayout.current.shortHeight) type.displaySmall else type.hero
        Text(stringResource(R.string.welcome_title), title, Modifier.fillMaxWidth().semantics { heading() }, textAlign = align)
        Text(stringResource(R.string.welcome_text), type.headnote, Modifier.fillMaxWidth(), textAlign = align)
    }
}

@Composable
private fun Ways(onBegin: () -> Unit, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(Space.s8), Alignment.CenterHorizontally) {
        PrimaryButton(stringResource(R.string.welcome_begin), onBegin, Modifier.fillMaxWidth())
        TextAction(stringResource(R.string.home_first_restore), onRestore)
    }
}

private const val EMBLEM_SHARE = 0.68f
private const val SPACE_BELOW = 0.4f
private val LargestEmblem = 300.dp
private val SmallestEmblem = 88.dp
private val WordsWidth = 420.dp
