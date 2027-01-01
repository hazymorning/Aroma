package app.aroma.feature.recipe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.core.format.SEPARATOR
import app.aroma.core.format.ShownStep
import app.aroma.core.format.UnitSpacing
import app.aroma.core.format.webLinkOrNull
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.Card
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.NamingText
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.WorkProgress
import app.aroma.ui.components.breakable
import app.aroma.ui.components.naming
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.components.pressTintAround
import app.aroma.ui.components.previousWordEnd
import app.aroma.ui.components.rememberRichText
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.net.URI
import java.time.ZoneId
import java.util.Locale

/**
 * Every part of the page takes its width from [column]. Where no photo has the name, it comes first and goes from there into the
 * [header]. Without its ingredients the page stands beside them.
 */
internal fun LazyListScope.recipeBody(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    column: Modifier,
    header: HeaderState?,
    withIngredients: Boolean,
) {
    val margins = column.padding(horizontal = PageMargin)
    if (header != null) {
        item(key = TITLE_KEY) { PlainName(recipe, header, margins.padding(top = Space.s16)) }
    }
    state.rework?.takeIf { it.outcome == null }?.let { job ->
        item(key = "rework") {
            Column(margins.padding(top = Space.s24)) {
                WorkProgress(job.steps, job.startedAt, stringResource(R.string.recipe_rework_running), Modifier.fillMaxWidth())
                Text(stringResource(R.string.recipe_rework_progress_hint), AromaTheme.type.bodySmall, Modifier.padding(top = Space.s12))
            }
        }
    }
    if (listOf(recipe.prepTime, recipe.cookTime, recipe.totalTime).any { it != null && !it.isEmpty }) {
        item(key = "times") { RecipeTimes(recipe, margins.padding(top = Space.s24)) }
    }
    if (recipe.description.isNotBlank()) {
        item(key = "headnote") { Headnote(recipe.description, margins.padding(top = Space.s24)) }
    }
    if (withIngredients && recipe.ingredients.isNotEmpty()) {
        item(key = INGREDIENTS_KEY) { Ingredients(recipe, state, actions, rows, column.padding(top = SectionGap)) }
    }
    if (state.steps.isNotEmpty()) {
        item(key = "stepsHead") { SectionTitle(stringResource(R.string.recipe_steps), column.padding(top = SectionGap), gap = 0.dp) }
        // The only step needs all that the list above it names.
        val listsUses = state.ingredientsInSteps != IngredientsInSteps.None && state.steps.size > 1
        itemsIndexed(state.steps, key = { index, _ -> "step$index" }) { index, step ->
            StepItem(
                index = index,
                last = state.steps.lastIndex,
                step = step,
                uses = remember(step, rows, listsUses) { if (listsUses) step.usesBesideText(rows).written(rows) else null },
                checked = state.checkedIngredients,
                onToggle = actions.onToggleIngredient,
                modifier = margins,
            )
        }
    }
    if (recipe.notes.isNotEmpty()) {
        item(key = "notes") { Notes(recipe.notes, column.padding(top = SectionGap)) }
    }
    if (recipe.nutrition.isNotEmpty()) {
        item(key = "nutrition") { Nutrition(recipe.nutrition, column.padding(top = SectionGap)) }
    }
    item(key = "record") { Record(recipe, state.timesCooked, actions.onOpenUrl, column.padding(top = SectionGap)) }
}

/**
 * The places of what the step needs and does not say itself. Where it has amounts in its text, an ingredient without one is left
 * out too, if the step names it.
 */
private fun ShownStep.usesBesideText(rows: List<IngredientRow>): List<Int> {
    val written = amounts.map { it.ingredient }.toSet()
    val named = mentions.map { it.ingredient }.toSet()
    return uses.filter { it !in written && (written.isEmpty() || it !in named || rows[it].line.hasMeasure) }
}

/** Set one after the other, so that a line ends only behind a dot. What is longer than a line breaks like any text. */
private fun List<Int>.written(rows: List<IngredientRow>): AnnotatedString =
    buildAnnotatedString {
        forEachIndexed { index, ingredient ->
            if (index > 0) append(SEPARATOR)
            val line = rows[ingredient].line.shown()
            naming(ingredient) { append(if (line.length <= UNBROKEN) line.replace(' ', NO_BREAK_SPACE) else line) }
        }
    }

private const val UNBROKEN = 28

/** What the recipe says about itself. More than [HEADNOTE_LINES] lines are folded until they are asked for. */
@Composable
private fun Headnote(description: String, modifier: Modifier = Modifier) {
    val style = AromaTheme.type.headnote
    val text = rememberRichText(description).breakable()
    val more = stringResource(R.string.recipe_read_more)
    val label = AromaTheme.type.label.toSpanStyle()
    val moreStyle = label.copy(color = AromaTheme.colors.ink, fontWeight = FontWeight.SemiBold)
    var open by rememberSaveable(description) { mutableStateOf(false) }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.animateContentSize(Motion.state())) {
        val width = constraints.maxWidth
        val folded =
            remember(text, width, style, moreStyle, more) {
                val whole = measurer.measure(text, style, constraints = Constraints(maxWidth = width))
                if (whole.lineCount <= HEADNOTE_LINES) return@remember null
                val end =
                    buildAnnotatedString {
                        append(ELLIPSIS)
                        withStyle(moreStyle) { append(more) }
                    }
                val room = width - measurer.measure(end, style).size.width
                val line = (whole.getLineTop(1) + whole.getLineBottom(1)) / 2
                val at = whole.getOffsetForPosition(Offset(room.toFloat(), line))
                val cut = whole.getLineStart(1).let { start -> previousWordEnd(text.text, at + 1, start) ?: start }
                val kept =
                    text.text
                        .substring(0, cut)
                        .trimEnd { !it.isLetterOrDigit() }
                        .length
                text.subSequence(0, kept) + end
            }
        if (folded == null || open) {
            Text(text, style)
        } else {
            val interaction = remember { MutableInteractionSource() }
            Text(
                folded,
                style,
                Modifier
                    .clickable(interaction, indication = null, role = Role.Button, onClick = { open = true })
                    .pressTintAround(interaction, AromaTheme.shapes.menu),
            )
        }
    }
}

private const val HEADNOTE_LINES = 2
private const val ELLIPSIS = "…\u00A0"

/** The name on the page itself, with a small photo beside it where the window is too low for a large one. */
@Composable
private fun PlainName(recipe: Recipe, header: HeaderState, modifier: Modifier = Modifier) {
    Row(modifier) {
        NameAndMeta(recipe, header, Modifier.weight(1f))
        if (LocalWindowLayout.current.shortHeight && recipe.photo != null) {
            DishThumbnail(recipe.photo, recipe.name, Modifier.padding(start = Space.s16).namePhoto(), AromaTheme.shapes.photo)
        }
    }
}

internal fun Modifier.namePhoto(): Modifier = width(NamePhotoWidth).aspectRatio(NAME_PHOTO)

private val NamePhotoWidth = 132.dp
private const val NAME_PHOTO = 4f / 3f

/** How often and when the dish was cooked, and the page it came from. */
@Composable
private fun Record(recipe: Recipe, timesCooked: Int, onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val host = remember(recipe.sourceUrl) { recipe.sourceUrl?.let(::sourceHost) }
    val cooked = remember(recipe.lastCooked) { recipe.lastCooked?.atZone(ZoneId.systemDefault())?.toLocalDate() }
    if (host == null && cooked == null) return
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_record))
        Card(Modifier.padding(horizontal = BarMargin), contentPadding = PaddingValues(vertical = Space.s4)) {
            if (cooked != null) {
                val locale = currentLocale()
                val day = remember(cooked, locale) { writtenDate(cooked, "MMMMdy", locale) }
                // Aroma does not know every time before it was there, so "once" may be wrong. The day says enough.
                val times = if (timesCooked > 1) pluralStringResource(R.plurals.recipe_times_cooked, timesCooked, timesCooked) else null
                SettingsRow(stringResource(R.string.sort_last_made), description = times, value = day)
            }
            if (host != null) {
                if (cooked != null) Separator()
                SettingsRow(
                    title = host,
                    description = stringResource(R.string.recipe_open_source),
                    onClick = { recipe.sourceUrl?.let(onOpenUrl) },
                    trailing = {
                        val arrow = R.drawable.ic_arrow_up_right
                        DecorativeIcon(arrow, AromaTheme.colors.inkSecondary, Modifier.onEndMargin(arrow))
                    },
                )
            }
        }
    }
}

/** Only a web page's host: a link to another scheme, such as intent: or market:, would open an app instead. */
internal fun sourceHost(url: String): String? =
    url
        .webLinkOrNull()
        ?.let { link -> runCatching { URI(link).host }.getOrNull() }
        ?.removePrefix("www.")
        ?.ifBlank { null }

@Composable
internal fun Ingredients(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val yields = remember(recipe.servings, recipe.yieldText) { RecipeYield(recipe.servings, recipe.yieldText) }
    val yieldLine = yields.line(state.scale, locale)
    val converted = state.measures != MeasureSystem.AsWritten
    val rescaled = state.scale != 1.0
    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = PageMargin),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.s8),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.recipe_ingredients),
                style = AromaTheme.type.section,
                modifier = Modifier.padding(end = Space.s16).semantics { heading() },
            )
            ServingsStepper(recipe, state.scale, actions.onScaleChange)
        }
        AnimatedVisibility(
            visible = yieldLine != null || converted || rescaled,
            enter = expandVertically(Motion.state()) + fadeIn(Motion.state()),
            exit = shrinkVertically(Motion.state()) + fadeOut(Motion.edge()),
        ) {
            FlowRow(
                Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s8),
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
                verticalArrangement = Arrangement.spacedBy(Space.s4),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                yieldLine?.let { Text(it, style = AromaTheme.type.meta) }
                if (rescaled) {
                    TextAction(backToWritten(recipe, yields, locale), onClick = { actions.onScaleChange(1.0) }, inline = true)
                }
                if (converted) {
                    TextAction(
                        text = stringResource(R.string.measures_link, stringResource(state.measures.shortLabelRes())),
                        onClick = { actions.onOpen(RecipeMenuSheet.Measures) },
                        inline = true,
                    )
                }
            }
        }
        IngredientList(rows, state.checkedIngredients, actions.onToggleIngredient, Modifier.padding(top = Space.s8))
        if (recipe.tools.isNotEmpty()) Tools(recipe.tools)
    }
}

/** "Zurück auf 4 Portionen" */
@Composable
@ReadOnlyComposable
private fun backToWritten(recipe: Recipe, yields: RecipeYield, locale: Locale): String =
    if (recipe.servings > 0) {
        stringResource(
            R.string.recipe_back_to_servings,
            LocalResources.current.servingsText(recipe.servings, locale, yields.stepperUnit),
        )
    } else {
        stringResource(R.string.recipe_back_to_amounts)
    }

@Composable
private fun Tools(tools: List<Organizer>) {
    Column(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24)) {
        GroupHead(stringResource(R.string.recipe_tools), Modifier.padding(bottom = Space.s4))
        Text(tools.joinToString(", ") { it.name }, AromaTheme.type.body, color = AromaTheme.colors.inkSecondary)
    }
}

private fun MeasureSystem.shortLabelRes(): Int =
    when (this) {
        MeasureSystem.AsWritten -> R.string.measures_short_as_written
        MeasureSystem.Metric -> R.string.measures_short_metric
        MeasureSystem.US -> R.string.measures_short_us
    }

/** The numbers stand in a column that is as wide as the [last] one needs. */
@Composable
private fun StepItem(
    index: Int,
    last: Int,
    step: ShownStep,
    uses: AnnotatedString?,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val number = stringResource(R.string.editor_step, index + 1)
    val style = AromaTheme.type.stepNumber
    val figures = (last + 1).toString().length
    val widest = rememberTextMeasurer().measure("0".repeat(figures), style).size.width
    Row(modifier.padding(top = StepGap)) {
        Text(
            text = (index + 1).toString(),
            style = style,
            modifier =
                Modifier
                    .width(with(LocalDensity.current) { widest.toDp() } + NumberGap)
                    .alignByBaseline()
                    .semantics { contentDescription = number },
        )
        Column(Modifier.weight(1f).alignByBaseline()) {
            if (!step.step.title.isNullOrBlank()) GroupHead(step.step.title, Modifier.padding(bottom = Space.s4))
            NamingText(rememberStepText(step, checked, onToggle), checked, AromaTheme.type.body)
            if (!uses.isNullOrEmpty()) NamingText(uses, checked, AromaTheme.type.meta, Modifier.padding(top = Space.s8))
        }
    }
}

private val StepGap = 22.dp
private val NumberGap = 18.dp

@Composable
private fun Notes(notes: List<RecipeNote>, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_notes))
        Card(Modifier.fillMaxWidth().padding(horizontal = BarMargin)) {
            notes.forEachIndexed { index, note ->
                if (index > 0) Spacer(Modifier.height(Space.s20))
                if (note.title.isNotBlank()) GroupHead(note.title, Modifier.padding(bottom = 2.dp))
                Text(rememberRichText(note.text), AromaTheme.type.body)
            }
        }
    }
}

@Composable
private fun Nutrition(values: List<NutritionValue>, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_nutrition))
        Card(Modifier.padding(horizontal = BarMargin), contentPadding = PaddingValues(vertical = Space.s4)) {
            values.forEachIndexed { index, value ->
                if (index > 0) Separator()
                val amount = value.value.trim()
                val written = if (amount.toDoubleOrNull() != null) UnitSpacing.join(amount, value.kind.defaultUnit) else amount
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CardPadding, vertical = Space.s12)
                        .semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(Space.s16),
                ) {
                    Text(nutritionLabel(value.kind), AromaTheme.type.body, Modifier.weight(1f).alignByBaseline())
                    val figures = AromaTheme.type.body.copy(fontWeight = FontWeight.SemiBold)
                    Text(written, figures, Modifier.alignByBaseline())
                }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun nutritionLabel(kind: NutritionKind): String =
    stringResource(
        when (kind) {
            NutritionKind.Calories -> R.string.nutrition_calories
            NutritionKind.Protein -> R.string.nutrition_protein
            NutritionKind.Fat -> R.string.nutrition_fat
            NutritionKind.SaturatedFat -> R.string.nutrition_saturated_fat
            NutritionKind.Carbohydrates -> R.string.nutrition_carbohydrates
            NutritionKind.Sugar -> R.string.nutrition_sugar
            NutritionKind.Fiber -> R.string.nutrition_fiber
            NutritionKind.Sodium -> R.string.nutrition_sodium
            NutritionKind.Cholesterol -> R.string.nutrition_cholesterol
        },
    )
