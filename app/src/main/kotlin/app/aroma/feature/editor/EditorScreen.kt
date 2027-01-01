package app.aroma.feature.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Organizer
import app.aroma.data.AromaError
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeadCircleIn
import app.aroma.ui.components.LinesSkeleton
import app.aroma.ui.components.MealPills
import app.aroma.ui.components.OrganizerPills
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.goneAtHead
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.DishAccent
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap

data class EditorUiState(
    val form: EditorForm = EditorForm(),
    val allCategories: List<Organizer> = emptyList(),
    val allTags: List<Organizer> = emptyList(),
    val isNew: Boolean = false,
    /** Whether something is written that is not saved yet. */
    val isChanged: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val loadError: AromaError? = null,
    val photoError: AromaError? = null,
    val saveError: AromaError? = null,
)

data class EditorActions(
    val onBack: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onChange: ((EditorForm) -> EditorForm) -> Unit = {},
    val onPickImage: () -> Unit = {},
    val onRetry: () -> Unit = {},
)

/** The page of the recipe itself, with every part of it to write on. */
@Composable
internal fun EditorScreen(state: EditorUiState, actions: EditorActions) = DishAccent(state.form.photo) { EditorPage(state, actions) }

@Composable
private fun EditorPage(state: EditorUiState, actions: EditorActions) {
    val scroll = rememberScrollState()
    val title = stringResource(if (state.isNew) R.string.editor_title_new else R.string.editor_title)
    LaunchedEffect(state.saveError) { if (state.saveError != null) scroll.animateScrollTo(0) }
    val window = LocalWindowLayout.current
    // A phone that is turned keeps its one column. In another layout the field would lose the cursor and the keyboard.
    if (window.listBesideDetail) {
        EditorPanes(state, actions, title, scroll)
        return
    }
    val bar: @Composable () -> Unit = { BottomActionBar(primary = { width -> SaveButton(state, actions.onSave, width) }) }
    DetailPage(
        title = title,
        onBack = actions.onBack,
        scroll = scroll,
        titleInBar = true,
        actions = { if (window.actionsInHead) SaveInHead(state, actions.onSave) },
        bottomBar = bar.takeUnless { window.actionsInHead },
    ) {
        WhenLoaded(state, actions.onRetry, outline = { EditorOutline() }) {
            SaveError(state.saveError)
            EditorHead(state, actions)
            IngredientRows(state.form, actions.onChange)
            StepRows(state.form, actions.onChange)
            Filing(state, actions.onChange)
        }
    }
}

@Composable
private fun EditorPanes(state: EditorUiState, actions: EditorActions, title: String, scroll: ScrollState) {
    val rest = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = Panes.of(maxWidth)
        GlassPage(
            bars = {
                TopBar(title, titleShown = true, columnWidth = panes.total, onBack = actions.onBack) { SaveInHead(state, actions.onSave) }
            },
            foot = navigationInset(),
        ) {
            TwoPanes(
                panes,
                start = {
                    Pane(scroll) {
                        WhenLoaded(state, actions.onRetry, outline = { EditorOutline() }) {
                            SaveError(state.saveError)
                            EditorHead(state, actions)
                            IngredientRows(state.form, actions.onChange)
                        }
                    }
                },
                end = {
                    Pane(rest) {
                        WhenLoaded(state, onRetry = null, outline = { LinesSkeleton(Modifier.padding(horizontal = PageMargin)) }) {
                            StepRows(state.form, actions.onChange, first = true)
                            Filing(state, actions.onChange)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun Pane(scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) {
    val top = topBarInset() + Space.s8
    Column(
        Modifier
            .fillMaxSize()
            .goneAtHead { scroll.value.toFloat() }
            .imePadding()
            .verticalScroll(scroll)
            .clearOfBars(foot = 0.dp)
            .navigationBarsPadding()
            .padding(top = top, bottom = EndSpace),
        content = content,
    )
}

@Composable
private fun SaveInHead(state: EditorUiState, onSave: () -> Unit) =
    SaveButton(state, onSave, Modifier.padding(end = HeadCircleIn), compact = true)

@Composable
private fun SaveButton(state: EditorUiState, onSave: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) =
    PrimaryButton(
        text = stringResource(R.string.action_save),
        onClick = onSave,
        enabled = !state.isLoading && state.form.name.isNotBlank(),
        loading = state.isSaving,
        compact = compact,
        modifier = modifier,
    )

@Composable
private fun WhenLoaded(state: EditorUiState, onRetry: (() -> Unit)?, outline: @Composable () -> Unit, form: @Composable () -> Unit) {
    when {
        state.isLoading -> outline()
        state.loadError == null -> form()
        onRetry != null -> ErrorState(state.loadError, onRetry = onRetry)
    }
}

@Composable
private fun SaveError(error: AromaError?) {
    error?.let { ErrorNote(it, Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s24)) }
}

/** Where the recipe belongs: its meals, categories and tags. */
@Composable
private fun Filing(state: EditorUiState, change: ((EditorForm) -> EditorForm) -> Unit) {
    val form = state.form
    Column(Modifier.padding(top = SectionGap), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
        Column {
            SectionTitle(stringResource(R.string.organizers_meal), gap = SubtitleGap)
            SmallNote(stringResource(R.string.organizers_meal_hint), Modifier.padding(bottom = Space.s12))
            MealPills(form.organizers.meals, onToggle = { meal, label -> change { it.toggle(meal, state.allCategories, label) } })
        }
        Column {
            SectionTitle(stringResource(R.string.recipes_categories))
            OrganizerPills(
                options = state.allCategories,
                selected = form.categories,
                onChange = { picked -> change { it.copy(categories = picked) } },
                typed = form.newCategory,
                onType = { typed -> change { it.copy(newCategory = typed) } },
                newLabel = stringResource(R.string.organizers_new_category),
            )
        }
        Column {
            SectionTitle(stringResource(R.string.recipes_tags))
            OrganizerPills(
                options = state.allTags,
                selected = form.tags,
                onChange = { picked -> change { it.copy(tags = picked) } },
                typed = form.newTag,
                onType = { typed -> change { it.copy(newTag = typed) } },
                newLabel = stringResource(R.string.organizers_new_tag),
            )
        }
    }
}
