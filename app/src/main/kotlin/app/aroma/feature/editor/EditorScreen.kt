package app.aroma.feature.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LinesSkeleton
import app.aroma.ui.components.MealPills
import app.aroma.ui.components.OrganizerPills
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.inViewAboveBar
import app.aroma.ui.components.named
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberSyncedText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.tabular

data class EditorUiState(
    val form: EditorForm = EditorForm(),
    val allCategories: List<Organizer> = emptyList(),
    val allTags: List<Organizer> = emptyList(),
    val isNew: Boolean = false,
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

@Composable
internal fun EditorScreen(state: EditorUiState, actions: EditorActions) {
    val scroll = rememberScrollState()
    val title = stringResource(if (state.isNew) R.string.editor_title_new else R.string.editor_title)
    LaunchedEffect(state.saveError) { if (state.saveError != null) scroll.animateScrollTo(0) }
    if (LocalWindowLayout.current.twoPanes) {
        EditorPanes(state, actions, title, scroll)
        return
    }
    DetailPage(title, actions.onBack, scroll = scroll, bottomBar = { SaveBar(state, actions.onSave) }) {
        WhenLoaded(
            state,
            actions.onRetry,
            outline = {
                PhotoSkeleton()
                LinesSkeleton(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24))
            },
        ) {
            SaveError(state.saveError)
            PhotoSection(state, actions.onPickImage)
            Spacer(Modifier.height(Space.s24))
            Basics(state.form, actions.onChange)
            MealSection(state, actions.onChange)
            IngredientsSection(state.form, actions.onChange)
            StepsSection(state.form, actions.onChange)
            NotesSection(state.form, actions.onChange)
            OrganizerSections(state, actions.onChange)
        }
    }
}

@Composable
private fun EditorPanes(state: EditorUiState, actions: EditorActions, title: String, scroll: ScrollState) {
    val header = rememberHeaderState()
    val rest = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = Panes.of(maxWidth)
        TwoPanes(
            panes,
            start = {
                Column(
                    Modifier
                        .fillMaxSize()
                        .imePadding()
                        .verticalScroll(scroll)
                        .navigationBarsPadding()
                        .padding(bottom = EndSpace),
                ) {
                    LargeHeader(title = title, state = header, navigation = { BackButton(actions.onBack) })
                    Spacer(Modifier.height(HeaderGap))
                    WhenLoaded(state, actions.onRetry, outline = { PhotoSkeleton() }) {
                        SaveError(state.saveError)
                        PhotoSection(state, actions.onPickImage)
                        IngredientsSection(state.form, actions.onChange, top = Space.s24)
                    }
                }
            },
            end = {
                val besideTitle = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight + NavigationGap
                val bar = actionBarInset()
                Column(
                    Modifier
                        .fillMaxSize()
                        .imePadding()
                        .verticalScroll(rest)
                        .inViewAboveBar(bar)
                        .padding(top = besideTitle, bottom = bar + EndSpace),
                ) {
                    WhenLoaded(state, onRetry = null, outline = { LinesSkeleton(Modifier.padding(horizontal = PageMargin)) }) {
                        Basics(state.form, actions.onChange)
                        MealSection(state, actions.onChange)
                        StepsSection(state.form, actions.onChange)
                        NotesSection(state.form, actions.onChange)
                        OrganizerSections(state, actions.onChange)
                    }
                }
            },
        )
        TopBar(
            title = title,
            collapsed = header.collapsed,
            columnWidth = panes.total,
            scrolled = { maxOf(scroll.value, rest.value).toFloat() },
            navigation = { BackButton(actions.onBack) },
        )
        Box(Modifier.align(Alignment.BottomCenter).imePadding()) { SaveBar(state, actions.onSave) }
    }
}

@Composable
private fun SaveBar(state: EditorUiState, onSave: () -> Unit) {
    BottomActionBar(
        primary = { width ->
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = onSave,
                enabled = !state.isLoading && state.form.name.isNotBlank(),
                loading = state.isSaving,
                modifier = width,
            )
        },
    )
}

@Composable
private fun WhenLoaded(state: EditorUiState, onRetry: (() -> Unit)?, outline: @Composable () -> Unit, form: @Composable () -> Unit) {
    when {
        state.isLoading -> outline()
        state.loadError == null -> form()
        onRetry != null -> ErrorState(state.loadError, onRetry = onRetry)
    }
}

@Composable
private fun PhotoSkeleton() {
    Skeleton(
        Modifier.padding(horizontal = PageMargin).fillMaxWidth().aspectRatio(PHOTO_RATIO),
        shape = AromaTheme.shapes.cardImage,
    )
}

@Composable
private fun SaveError(error: AromaError?) {
    error?.let { ErrorNote(it, Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s24)) }
}

@Composable
private fun PhotoSection(state: EditorUiState, onPick: () -> Unit) {
    Column(Modifier.padding(horizontal = PageMargin)) {
        Box(Modifier.fillMaxWidth().aspectRatio(PHOTO_RATIO).clip(AromaTheme.shapes.cardImage)) {
            if (state.form.photo == null) {
                NoPhoto(onPick)
            } else {
                RecipeImage(state.form.photo, PhotoSize.Small, modifier = Modifier.fillMaxSize(), shape = AromaTheme.shapes.cardImage)
                IconButton(
                    icon = R.drawable.ic_add_photo_alternate,
                    contentDescription = stringResource(R.string.editor_change_photo),
                    onClick = onPick,
                    place = IconButtonPlace.Photo,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Space.s8),
                )
            }
        }
        state.photoError?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    }
}

@Composable
private fun NoPhoto(onPick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(AromaTheme.colors.surface).clickable(role = Role.Button, onClick = onPick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DecorativeIcon(R.drawable.ic_plate, AromaTheme.colors.inkTertiary, size = Glyph.nav)
        Spacer(Modifier.height(Space.s12))
        Text(stringResource(R.string.editor_pick_photo), style = AromaTheme.type.label)
    }
}

@Composable
private fun Basics(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit) {
    Column(Modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(Space.s16)) {
        LabeledTextField(
            value = form.name,
            onValueChange = { value -> change { it.copy(name = value) } },
            label = stringResource(R.string.editor_name),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
        LabeledTextField(
            value = form.description,
            onValueChange = { value -> change { it.copy(description = value) } },
            label = stringResource(R.string.editor_description),
            singleLine = false,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        NumberFields {
            NumberField(R.string.editor_servings, form.servings, KeyboardType.Decimal) { value -> change { it.copy(servings = value) } }
            NumberField(R.string.editor_prep_minutes, form.prepMinutes) { value -> change { it.copy(prepMinutes = value) } }
        }
        NumberFields {
            NumberField(R.string.editor_cook_minutes, form.cookMinutes) { value -> change { it.copy(cookMinutes = value) } }
            NumberField(R.string.editor_total_minutes, form.totalMinutes) { value -> change { it.copy(totalMinutes = value) } }
        }
    }
}

@Composable
private fun NumberFields(fields: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s16), verticalAlignment = Alignment.Bottom, content = fields)
}

@Composable
private fun RowScope.NumberField(
    @StringRes label: Int,
    value: String,
    keyboard: KeyboardType = KeyboardType.Number,
    onChange: (String) -> Unit,
) {
    LabeledTextField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun MealSection(state: EditorUiState, change: ((EditorForm) -> EditorForm) -> Unit) {
    Column {
        SectionTitle(stringResource(R.string.organizers_meal), Modifier.padding(top = SectionGap))
        SmallNote(stringResource(R.string.organizers_meal_hint), Modifier.padding(bottom = Space.s4))
        MealPills(
            chosen = state.form.organizers.meals,
            onToggle = { meal, label -> change { it.toggle(meal, state.allCategories, label) } },
        )
    }
}

@Composable
private fun NotesSection(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit) {
    val notes = form.notes.orEmpty()
    if (notes.isEmpty()) return
    Column {
        SectionTitle(stringResource(R.string.recipe_notes), Modifier.padding(top = SectionGap))
        Column(Modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
            notes.forEachIndexed { index, note ->
                fun updateNote(update: (EditorNote) -> EditorNote) {
                    change { current ->
                        current.copy(notes = current.notes?.mapIndexed { i, entry -> if (i == index) update(entry) else entry })
                    }
                }

                LabeledTextField(
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    value = note.title,
                    onValueChange = { text -> updateNote { it.copy(title = text) } },
                    label = stringResource(R.string.recipe_note_title),
                )
                LabeledTextField(
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    value = note.text,
                    onValueChange = { text -> updateNote { it.copy(text = text) } },
                    label = stringResource(R.string.recipe_note_text),
                    singleLine = false,
                )
            }
        }
    }}

@Composable
private fun OrganizerSections(state: EditorUiState, change: ((EditorForm) -> EditorForm) -> Unit) {
    Column {
        SectionTitle(stringResource(R.string.recipes_categories), Modifier.padding(top = SectionGap))
        OrganizerPills(
            options = state.allCategories,
            selected = state.form.categories,
            onChange = { picked -> change { it.copy(categories = picked) } },
            typed = state.form.newCategory,
            onType = { typed -> change { it.copy(newCategory = typed) } },
            newLabel = stringResource(R.string.organizers_new_category),
        )
        SectionTitle(stringResource(R.string.recipes_tags), Modifier.padding(top = SectionGap))
        OrganizerPills(
            options = state.allTags,
            selected = state.form.tags,
            onChange = { picked -> change { it.copy(tags = picked) } },
            typed = state.form.newTag,
            onType = { typed -> change { it.copy(newTag = typed) } },
            newLabel = stringResource(R.string.organizers_new_tag),
        )
    }
}

@Composable
private fun IngredientsSection(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit, top: Dp = SectionGap) {
    Column {
        SectionTitle(stringResource(R.string.recipe_ingredients), Modifier.padding(top = top))
        SmallNote(stringResource(R.string.editor_ingredients_hint), Modifier.padding(bottom = Space.s12))
        EditableRows(EditedKind.Ingredient, form.ingredients) { edit -> change { it.copy(ingredients = edit(it.ingredients)) } }
    }
}

@Composable
private fun StepsSection(form: EditorForm, change: ((EditorForm) -> EditorForm) -> Unit) {
    Column {
        SectionTitle(stringResource(R.string.recipe_steps), Modifier.padding(top = SectionGap))
        EditableRows(EditedKind.Step, form.steps) { edit -> change { it.copy(steps = edit(it.steps)) } }
    }
}

private enum class EditedKind(
    @param:StringRes val row: Int,
    @param:StringRes val hint: Int,
    @param:StringRes val add: Int,
    @param:StringRes val remove: Int,
) {
    Ingredient(
        R.string.editor_ingredient,
        R.string.editor_ingredient_hint,
        R.string.editor_add_ingredient,
        R.string.editor_remove_ingredient,
    ),
    Step(R.string.editor_step, R.string.editor_step_hint, R.string.editor_add_step, R.string.editor_remove_step),
}

/** Next on the keyboard goes on to the ingredient below, and to a new one after the last. */
@Composable
private fun EditableRows(kind: EditedKind, rows: List<EditorRow>, change: ((List<EditorRow>) -> List<EditorRow>) -> Unit) {
    var focusOn by remember { mutableStateOf<String?>(null) }
    val add = {
        val new = EditorRow("")
        change { it + new }
        focusOn = new.id
    }
    TonalBox(Modifier.padding(horizontal = PageMargin), contentPadding = PaddingValues(vertical = Space.s4)) {
        RowsInMotion(rows.withIndex().toList(), key = { it.value.id }) { (index, row) ->
            val focus = remember { FocusRequester() }
            if (focusOn == row.id) {
                LaunchedEffect(Unit) {
                    focus.requestFocus()
                    focusOn = null
                }
            }
            Column {
                if (index > 0) Separator(start = if (kind == EditedKind.Step) BoxPadding + StepNumberWidth else BoxPadding)
                EditableRow(
                    kind,
                    index + 1,
                    row.text,
                    onTextChange = { text -> change { it.with(row, text, kind) } },
                    onNext = { rows.getOrNull(index + 1)?.let { focusOn = it.id } ?: add() },
                    onRemove = { change { now -> now.filterNot { it.id == row.id } } }.takeIf { rows.size > 1 },
                    focus,
                )
            }
        }
        TextAction(stringResource(kind.add), add, Modifier.padding(horizontal = BoxPadding), icon = R.drawable.ic_add)
    }
}

/** Several ingredients pasted at once get a row each. */
private fun List<EditorRow>.with(row: EditorRow, text: String, kind: EditedKind): List<EditorRow> {
    val lines = if (kind == EditedKind.Ingredient) text.lines() else listOf(text)
    val new = lines.drop(1).map { EditorRow(it) }
    return flatMap { if (it.id == row.id) listOf(it.copy(text = lines.first())) + new else listOf(it) }
}

@Composable
private fun EditableRow(
    kind: EditedKind,
    number: Int,
    text: String,
    onTextChange: (String) -> Unit,
    onNext: () -> Unit,
    onRemove: (() -> Unit)?,
    focus: FocusRequester,
) {
    val isStep = kind == EditedKind.Step
    val body = AromaTheme.type.body
    val field = rememberSyncedText(text, onTextChange, oneLine = !isStep)
    val style = if (IngredientLines.isHeading(text)) body.copy(fontWeight = FontWeight.Medium) else body
    Row(
        Modifier.fillMaxWidth().padding(start = BoxPadding, end = if (onRemove != null) Space.s4 else BoxPadding),
        verticalAlignment = Alignment.Top,
    ) {
        BasicTextField(
            state = field.field,
            modifier = Modifier.weight(1f).focusRequester(focus).named(stringResource(kind.row, number)),
            textStyle = style.copy(color = AromaTheme.colors.ink),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (isStep) ImeAction.Default else ImeAction.Next,
                ),
            onKeyboardAction = field.onKeyboardAction(onNext.takeUnless { isStep }),
            cursorBrush = SolidColor(AromaTheme.colors.accent),
            decorator = { input ->
                Row(Modifier.heightIn(min = RowHeight.oneLine).padding(vertical = Space.s16)) {
                    if (isStep) StepNumber(number)
                    Box(Modifier.weight(1f).alignByBaseline()) {
                        if (text.isEmpty()) Text(stringResource(kind.hint), style = body, color = AromaTheme.colors.inkSecondary)
                        input()
                    }
                }
            },
        )
        if (onRemove != null) {
            IconButton(R.drawable.ic_close, stringResource(kind.remove, number), onRemove, Modifier.padding(top = Space.s4))
        }
    }
}

@Composable
private fun RowScope.StepNumber(number: Int) {
    Text(
        text = number.toString(),
        style = AromaTheme.type.feature.tabular(),
        color = AromaTheme.colors.accent,
        modifier = Modifier.width(StepNumberWidth).alignByBaseline().clearAndSetSemantics {},
    )
}

private val StepNumberWidth = 40.dp

private const val PHOTO_RATIO = 4f / 3f
