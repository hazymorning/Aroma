package app.aroma.feature.recipe

import android.content.ClipData
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.core.format.SEPARATOR
import app.aroma.core.format.ShownStep
import app.aroma.core.format.totalTime
import app.aroma.core.format.webLinkOrNull
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.IngredientRowHeight
import app.aroma.ui.components.RatingStars
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.WorkProgress
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.ratingDescription
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.components.rememberRichText
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.tabular
import java.net.URI
import kotlinx.coroutines.launch

internal fun LazyListScope.recipeBody(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    titleTop: Dp,
    withIngredients: Boolean,
) {
    item(key = TITLE_KEY) {
        TitleBlock(recipe, actions.onOpenUrl, Modifier.pageColumn().padding(top = titleTop))
    }
    state.rework?.takeIf { it.outcome == null }?.let { job ->
        item(key = "rework") {
            Column(Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s24)) {
                WorkProgress(job.steps, job.startedAt, stringResource(R.string.recipe_rework_running), Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.recipe_rework_progress_hint),
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.padding(top = Space.s12),
                )
            }
        }
    }
    if (recipe.description.isNotBlank()) {
        item(key = "headnote") {
            Text(
                text = rememberRichText(recipe.description),
                style = AromaTheme.type.headnote,
                modifier = Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s16),
            )
        }
    }
    item(key = "facts") {
        Facts(recipe, Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s24))
    }
    if (withIngredients && recipe.ingredients.isNotEmpty()) {
        item(key = INGREDIENTS_KEY) {
            Ingredients(recipe, state, actions, rows, Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = SectionGap))
        }
    }
    if (state.steps.isNotEmpty()) {
        item(key = "stepsHead") {
            SectionTitle(stringResource(R.string.recipe_steps), Modifier.pageColumn().padding(top = SectionGap))
        }
        itemsIndexed(state.steps, key = { index, _ -> "step$index" }) { index, step ->
            StepItem(
                index = index,
                step = step,
                uses = if (state.ingredientsInSteps == IngredientsInSteps.None) emptyList() else step.uses.map { rows[it].line },
                checked = state.checkedIngredients,
                onToggle = actions.onToggleIngredient,
                modifier = Modifier.pageColumn().padding(top = if (index == 0) 0.dp else Space.s24),
            )
        }
    }
    if (recipe.notes.isNotEmpty()) {
        item(key = "notes") { Notes(recipe.notes, Modifier.pageColumn()) }
    }
    if (recipe.nutrition.isNotEmpty()) {
        item(key = "nutrition") { Nutrition(recipe.nutrition, Modifier.pageColumn()) }
    }
}

@Composable
private fun TitleBlock(recipe: Recipe, onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val photo = recipe.photo.takeIf { LocalWindowLayout.current.shortHeight }
    Row(modifier.padding(horizontal = PageMargin)) {
        Column(Modifier.weight(1f)) {
            Text(recipe.name, style = AromaTheme.type.recipeTitle, modifier = Modifier.semantics { heading() })
            Byline(recipe, onOpenUrl, Modifier.padding(top = SubtitleGap))
            recipe.rating?.let { Stars(it, Modifier.padding(top = Space.s8)) }
        }
        if (photo != null) {
            RecipeImage(
                image = photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier = Modifier.padding(start = Space.s16).width(TitlePhotoWidth).aspectRatio(HERO_RATIO),
            )
        }
    }
}

private val TitlePhotoWidth = 120.dp

/** For example "Backen · Weihnachten · Plätzchen · chefkoch.de". */
@Composable
private fun Byline(recipe: Recipe, onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val kinds = remember(recipe.organizers) { (recipe.categories.take(1) + recipe.tags.take(TAGS_SHOWN)).map { it.name } }
    val host = remember(recipe.sourceUrl) { recipe.sourceUrl?.let(::sourceHost) }
    if (kinds.isEmpty() && host == null) return
    FlowRow(modifier, itemVerticalAlignment = Alignment.CenterVertically) {
        if (kinds.isNotEmpty()) {
            Text(kinds.joinToString(SEPARATOR) + if (host != null) SEPARATOR else "", style = AromaTheme.type.subtitle)
        }
        if (host != null) SourceLink(host, onClick = { recipe.sourceUrl?.let(onOpenUrl) })
    }
}

private const val TAGS_SHOWN = 2

@Composable
private fun SourceLink(host: String, onClick: () -> Unit) {
    val accent = AromaTheme.colors.accent
    Row(
        Modifier
            .clip(AromaTheme.shapes.round)
            .clickable(onClickLabel = stringResource(R.string.recipe_open_source), role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(host, style = AromaTheme.type.subtitle, color = accent, maxLines = 1, softWrap = false)
        DecorativeIcon(R.drawable.ic_arrow_up_right, accent, Modifier.padding(start = Space.s4), size = Glyph.meta)
    }
}

/** Only a web page's host: a link to another scheme, such as intent: or market:, would open an app instead. */
private fun sourceHost(url: String): String? =
    url
        .webLinkOrNull()
        ?.let { link -> runCatching { URI(link).host }.getOrNull() }
        ?.removePrefix("www.")
        ?.ifBlank { null }

@Composable
private fun Stars(rating: Double, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val description = ratingDescription(rating)
    Row(modifier.clearAndSetSemantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
        RatingStars(rating)
        Text(
            text = remember(rating, locale) { "%.1f".format(locale, rating) },
            style = AromaTheme.type.meta,
            modifier = Modifier.padding(start = Space.s8),
        )
    }
}

private data class Fact(
    @param:DrawableRes val icon: Int,
    val value: String,
    val label: String,
)

@Composable
private fun Facts(recipe: Recipe, modifier: Modifier = Modifier) {
    val bakes = remember(recipe.name, recipe.categories, recipe.tags) { recipe.bakes() }
    val facts =
        listOfNotNull(
            recipeTimeText(recipe.prepTime)?.let { Fact(R.drawable.ic_utensils, it, stringResource(R.string.recipe_prep_time)) },
            recipeTimeText(recipe.cookTime)?.let {
                Fact(R.drawable.ic_flame, it, stringResource(if (bakes) R.string.recipe_bake_time else R.string.recipe_cook_time))
            },
            recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))?.let {
                Fact(R.drawable.ic_clock, it, stringResource(R.string.recipe_total_time))
            },
        )
    if (facts.isEmpty()) return
    TonalBox(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
            facts.forEach { fact ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    DecorativeIcon(fact.icon, AromaTheme.colors.inkSecondary)
                    Text(fact.value, style = AromaTheme.type.label.tabular(), modifier = Modifier.padding(top = Space.s8))
                    Text(fact.label, style = AromaTheme.type.meta)
                }
            }
        }
    }
}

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
    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.s8),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.recipe_ingredients),
                style = AromaTheme.type.section,
                modifier = Modifier.semantics { heading() },
            )
            ServingsStepper(recipe, state.scale, actions.onScaleChange)
        }
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            yields.line(state.scale, locale)?.let { Text(it + SEPARATOR, style = AromaTheme.type.meta) }
            TextAction(
                text = stringResource(R.string.measures_link, stringResource(state.measures.shortLabelRes())),
                onClick = { actions.onOpen(RecipeMenuSheet.Measures) },
                inline = true,
            )
        }
        IngredientList(
            rows = rows,
            checked = state.checkedIngredients,
            onToggle = actions.onToggleIngredient,
            modifier = Modifier.padding(top = SectionTitleGap),
        )
        if (recipe.tools.isNotEmpty()) Tools(recipe.tools)
    }
}

@Composable
private fun Tools(tools: List<Organizer>) {
    Column {
        Text(
            text = stringResource(R.string.recipe_tools),
            style = AromaTheme.type.groupLabel,
            modifier = Modifier.padding(top = Space.s24, bottom = Space.s8).semantics { heading() },
        )
        Text(text = tools.joinToString(", ") { it.name }, style = AromaTheme.type.body)
    }
}

private fun MeasureSystem.shortLabelRes(): Int =
    when (this) {
        MeasureSystem.AsWritten -> R.string.measures_short_as_written
        MeasureSystem.Metric -> R.string.measures_short_metric
        MeasureSystem.US -> R.string.measures_short_us
    }

@Composable
private fun StepItem(
    index: Int,
    step: ShownStep,
    uses: List<IngredientLine>,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val number = stringResource(R.string.editor_step, index + 1)
    Row(modifier.padding(horizontal = PageMargin)) {
        Text(
            text = (index + 1).toString(),
            style = AromaTheme.type.numeral,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.width(StepNumberWidth).alignByBaseline().semantics { contentDescription = number },
        )
        Column(Modifier.weight(1f).alignByBaseline()) {
            if (!step.step.title.isNullOrBlank()) {
                Text(step.step.title, style = AromaTheme.type.label, modifier = Modifier.padding(bottom = EyebrowGap))
            }
            Text(text = rememberStepText(step, checked, onToggle), style = AromaTheme.type.body)
            if (uses.isNotEmpty()) {
                Text(
                    text = uses.joinToString(SEPARATOR) { it.readable(NARROW_NO_BREAK_SPACE) },
                    style = AromaTheme.type.meta,
                    modifier = Modifier.padding(top = Space.s8),
                )
            }
        }
    }
}

private val StepNumberWidth = 40.dp

private const val COLLAPSED_NOTE_LINES = 4

@Composable
private fun Notes(notes: List<RecipeNote>, modifier: Modifier = Modifier) {
    val sectionTitle = stringResource(R.string.recipe_notes)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(modifier) {
        SectionTitle(sectionTitle, Modifier.padding(top = SectionGap))
        notes.forEachIndexed { index, note ->
            Column(Modifier.padding(start = PageMargin, end = PageMargin, top = if (index == 0) 0.dp else Space.s24)) {
                if (note.title.isNotBlank()) {
                    Text(
                        note.title,
                        style = AromaTheme.type.label,
                        modifier = Modifier.padding(bottom = EyebrowGap).semantics { heading() },
                    )
                }
                if (note.text.isNotBlank()) {
                    var expanded by rememberSaveable(note) { mutableStateOf(false) }
                    var canExpand by remember(note) { mutableStateOf(false) }
                    Text(
                        text = rememberRichText(note.text),
                        style = AromaTheme.type.body,
                        maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_NOTE_LINES,
                        onTextLayout = {
                            // Text measures the full note with Clip before drawing a shortened preview.
                            if (!expanded && it.layoutInput.overflow == TextOverflow.Clip) canExpand = it.hasVisualOverflow
                        },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
                        if (expanded || canExpand) {
                            TextAction(
                                text = stringResource(if (expanded) R.string.recipe_note_collapse else R.string.recipe_note_expand),
                                onClick = { expanded = !expanded },
                            )
                        }
                        TextAction(
                            text = stringResource(R.string.recipe_note_copy),
                            onClick = {
                                scope.launch {
                                    val label = note.title.ifBlank { sectionTitle }
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, note.text)))
                                }
                            },
                        )
                    }
                }
            }
        }
    }}

@Composable
private fun Nutrition(values: List<NutritionValue>, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_nutrition), Modifier.padding(top = SectionGap))
        values.forEach { value ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = IngredientRowHeight).padding(horizontal = PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = nutritionLabel(value.kind),
                    style = AromaTheme.type.body,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                val amount = value.value.trim()
                Text(
                    text = if (amount.toDoubleOrNull() != null) "$amount$NARROW_NO_BREAK_SPACE${value.kind.defaultUnit}" else amount,
                    style = AromaTheme.type.label.tabular(),
                )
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
