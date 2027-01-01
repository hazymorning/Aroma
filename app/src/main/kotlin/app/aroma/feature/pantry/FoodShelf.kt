package app.aroma.feature.pantry

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Staple
import app.aroma.ui.components.AddField
import app.aroma.ui.components.PillHeight
import app.aroma.ui.components.Pills
import app.aroma.ui.components.Segment
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.spokenList
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlin.math.roundToInt

@Composable
internal fun FoodField(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier) {
    AddField(
        value = state.query,
        onValueChange = actions.onQueryChange,
        placeholder = stringResource(R.string.pantry_search),
        onAdd = actions.onAdd,
        addLabel = stringResource(R.string.action_add),
        modifier = modifier,
        icon = R.drawable.ic_search,
    )
}

/** The foods to choose from, and below them what counts as always there. */
@Composable
internal fun FoodShelf(state: PantryUiState, actions: PantryActions, onChooseStaples: () -> Unit, modifier: Modifier = Modifier) {
    val shown =
        when {
            state.query.isNotBlank() -> ShelfPart.Typed
            state.isGathering -> ShelfPart.Gathering
            else -> ShelfPart.Offered
        }
    Column(modifier.fillMaxWidth()) {
        AnimatedContent(
            targetState = shown to state,
            contentKey = { it.first },
            transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) },
            label = "foods",
        ) { (foods, shelf) ->
            if (foods == ShelfPart.Typed && shelf.foods.isEmpty()) {
                NothingOffered(shelf, Modifier.padding(horizontal = PageMargin))
            } else {
                Pills {
                    shelf.foods.forEach { food ->
                        key(food.name) { Segment(food.name, food.chosen, onClick = { actions.onToggle(food.name) }) }
                    }
                    if (foods == ShelfPart.Gathering) {
                        // Pills will stand here once the recipes are read.
                        for (width in WidthsToCome) {
                            Box(Modifier.height(TouchTarget), contentAlignment = Alignment.Center) {
                                Skeleton(Modifier.size(width, PillHeight), CircleShape)
                            }
                        }
                    }
                }
            }
        }
        Staples(state.staples, onChooseStaples, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s20))
    }
}

private enum class ShelfPart { Offered, Gathering, Typed }

private val WidthsToCome = listOf(92.dp, 118.dp, 78.dp, 104.dp, 132.dp, 88.dp, 96.dp, 124.dp, 82.dp, 110.dp, 98.dp, 76.dp)

/** While recipes are still being read, it isn't known yet whether one of them uses the food. */
@Composable
private fun NothingOffered(state: PantryUiState, modifier: Modifier = Modifier) {
    val text = if (state.isTypedStaple) R.string.pantry_unknown_staple else R.string.pantry_unknown
    Text(
        text = if (state.isReading && !state.isTypedStaple) readingLine(state) else stringResource(text),
        style = AromaTheme.type.bodySmall,
        modifier = modifier.fillMaxWidth().padding(vertical = Space.s12).announcesChanges(),
    )
}

@Composable
private fun Staples(staples: Set<Staple>, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val names = Staple.entries.filter { it in staples }.map { stringResource(it.labelRes()) }
    val sentence =
        if (names.isEmpty()) {
            stringResource(R.string.pantry_staples_none)
        } else {
            pluralStringResource(R.plurals.pantry_staples, names.size, foodList(names, most = 3))
        }
    ActionBehind(sentence, modifier) {
        TextAction(stringResource(R.string.action_change), onChange, inline = true)
    }
}

/** The [action] stands behind the last word of the [sentence], whose lines leave room for it. */
@Composable
private fun ActionBehind(sentence: String, modifier: Modifier = Modifier, action: @Composable () -> Unit) {
    var set by remember { mutableStateOf<TextLayoutResult?>(null) }
    Layout(
        content = {
            Text(AnnotatedString(sentence), AromaTheme.type.meta, onTextLayout = { set = it })
            action()
        },
        modifier = modifier,
    ) { (words, behind), constraints ->
        val gap = Space.s4.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val link = behind.measure(loose)
        val text = words.measure(loose.copy(maxWidth = (constraints.maxWidth - gap - link.width).coerceAtLeast(0)))
        val last = set?.run { lineCount - 1 } ?: 0
        val x = gap + (set?.getLineRight(last)?.roundToInt() ?: text.width)
        val y = set?.getLineTop(last)?.roundToInt() ?: 0
        layout(constraints.maxWidth, maxOf(text.height, y + link.height)) {
            text.placeRelative(0, 0)
            link.placeRelative(x, y)
        }
    }
}

/** The [names] as a sentence lists them. Where there are more than [most], the last ones are only counted. */
@Composable
@ReadOnlyComposable
internal fun foodList(names: List<String>, most: Int): String {
    val more = names.size - most + 1
    return if (more > 1) {
        pluralStringResource(R.plurals.pantry_more, more, names.take(most - 1).joinToString(", "), more)
    } else {
        spokenList(names)
    }
}
