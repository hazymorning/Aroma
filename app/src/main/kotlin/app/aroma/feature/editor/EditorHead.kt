package app.aroma.feature.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.HeadButton
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.LinesSkeleton
import app.aroma.ui.components.PageTextField
import app.aroma.ui.components.PhotoSignGround
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.surface
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space

/** The photo, and below it the name, a few words about the dish, and its servings and times. */
@Composable
internal fun EditorHead(state: EditorUiState, actions: EditorActions) {
    val form = state.form
    val change = actions.onChange
    val type = AromaTheme.type
    val focus = LocalFocusManager.current
    Column {
        PhotoPlace(form.photo, actions.onPickImage, Modifier.padding(horizontal = BarMargin))
        Column(Modifier.padding(horizontal = PageMargin)) {
            state.photoError?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
            PageTextField(
                value = form.name,
                onValueChange = { value -> change { it.copy(name = value) } },
                placeholder = stringResource(R.string.editor_name),
                style = type.displaySmall,
                modifier = Modifier.padding(top = Space.s16),
                onNext = { focus.moveFocus(FocusDirection.Down) },
            )
            PageTextField(
                value = form.description,
                onValueChange = { value -> change { it.copy(description = value) } },
                placeholder = stringResource(R.string.editor_description),
                style = type.headnote,
                modifier = Modifier.padding(top = Space.s4),
            )
            Figures(form, change)
        }
    }
}

/** The whole surface can be tapped to choose a photo or another one. */
@Composable
private fun PhotoPlace(photo: Photo?, onPick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val shape = AromaTheme.shapes.large
    val label = stringResource(if (photo == null) R.string.editor_pick_photo else R.string.editor_change_photo)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .height(photoHeight(photo != null))
            .surface(shape)
            .clickable(interaction, PressTint, role = Role.Button, onClick = onPick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (photo == null) {
            Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                DecorativeIcon(R.drawable.ic_add_photo_alternate, colors.inkSecondary, size = PhotoSign)
                Text(label, AromaTheme.type.label, Modifier.padding(top = Space.s12), color = colors.inkSecondary)
            }
        } else {
            RecipeImage(photo, PhotoSize.Full, Modifier.matchParentSize(), shape) {}
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(Space.s16)
                    .size(HeadButton)
                    .background(PhotoSignGround, CircleShape),
                contentAlignment = Alignment.Center,
            ) { DecorativeIcon(R.drawable.ic_photo_camera, Color.White) }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun photoHeight(chosen: Boolean): Dp =
    when {
        LocalWindowLayout.current.shortHeight -> LowPhoto
        chosen -> LargePhoto
        else -> EmptyPhoto
    }

private class Figure(
    @param:StringRes val label: Int,
    val value: String,
    val keyboard: KeyboardType = KeyboardType.Number,
    val minutes: Boolean = true,
    val change: EditorForm.(String) -> EditorForm,
)

/** In one row where their names have room, and two by two elsewhere. */
@Composable
private fun Figures(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit) {
    val figures =
        listOf(
            Figure(R.string.editor_servings, form.servings, KeyboardType.Decimal, minutes = false) { copy(servings = it) },
            Figure(R.string.editor_prep_minutes, form.prepMinutes) { copy(prepMinutes = it) },
            Figure(R.string.editor_cook_minutes, form.cookMinutes) { copy(cookMinutes = it) },
            Figure(R.string.editor_total_minutes, form.totalMinutes) { copy(totalMinutes = it) },
        )
    BoxWithConstraints(Modifier.padding(top = Space.s24)) {
        val inOneRow = FigureMinWidth * LocalDensity.current.fontScale * figures.size + FigureGap * (figures.size - 1)
        val columns = if (maxWidth >= inOneRow) figures.size else 2
        val width = (maxWidth - FigureGap * (columns - 1)) / columns
        // One layout for both, so that a field keeps the cursor when the window or the letters change.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.s20),
            maxItemsInEachRow = columns,
        ) {
            figures.forEach { figure ->
                FigureField(figure, { value -> change { figure.change(it, value) } }, Modifier.width(width))
            }
        }
    }
}

@Composable
private fun FigureField(figure: Figure, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(figure.label)
    val minutes = stringResource(R.string.editor_minutes)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LabeledTextField(
            value = figure.value,
            onValueChange = onChange,
            label = null,
            spokenName = if (figure.minutes) "$label, $minutes" else label,
            style = AromaTheme.type.numeral.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = figure.keyboard, imeAction = ImeAction.Next),
        )
        Column(Modifier.padding(top = Space.s8).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, AromaTheme.type.meta, color = AromaTheme.colors.ink, maxLines = 1)
            if (figure.minutes) Text(minutes, AromaTheme.type.dayName)
        }
    }
}

@Composable
internal fun EditorOutline() {
    Column(Modifier.padding(horizontal = PageMargin)) {
        Skeleton(Modifier.fillMaxWidth().height(photoHeight(chosen = true)), AromaTheme.shapes.large)
        SkeletonLine(Modifier.fillMaxWidth().padding(top = Space.s32))
        LinesSkeleton(Modifier.padding(top = Space.s48))
    }
}

private val LargePhoto = 240.dp
private val EmptyPhoto = 168.dp
private val LowPhoto = 128.dp
private val PhotoSign = 28.dp
private val FigureGap = Space.s12
private val FigureMinWidth = 80.dp
