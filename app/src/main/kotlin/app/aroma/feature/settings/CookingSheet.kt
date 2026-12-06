package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.Text
import app.aroma.ui.components.labelRes
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space

/** Multi-value settings offer their values as pills here, so no second sheet opens over this one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CookingSheet(state: SettingsUiState, actions: SettingsActions, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.settings_cooking), modifier = modifier) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = Space.s16),
        ) {
            SheetChoice(
                title = stringResource(R.string.measures_title),
                hint = stringResource(R.string.measures_hint),
                options = MeasureSystem.entries.map { stringResource(it.choiceLabelRes()) },
                selectedIndex = state.measures.ordinal,
                onSelect = { actions.onMeasuresChange(MeasureSystem.entries[it]) },
            )
            SheetChoice(
                title = stringResource(R.string.settings_ingredients_in_steps),
                hint = stringResource(R.string.settings_ingredients_in_steps_hint),
                options = IngredientsInSteps.entries.map { stringResource(it.labelRes()) },
                selectedIndex = state.ingredientsInSteps.ordinal,
                onSelect = { actions.onIngredientsInStepsChange(IngredientsInSteps.entries[it]) },
                modifier = Modifier.padding(top = Space.s12),
            )
            SwitchRow(
                title = stringResource(R.string.settings_amounts_in_steps),
                description = stringResource(R.string.settings_amounts_in_steps_hint),
                checked = state.amountsInSteps,
                onCheckedChange = actions.onAmountsInStepsChange,
                onSheet = true,
                // Matches the gap between the other settings.
                modifier = Modifier.padding(top = Space.s8),
            )
            SwitchRow(
                title = stringResource(R.string.settings_keep_screen_on),
                checked = state.keepScreenOn,
                onCheckedChange = actions.onKeepScreenOnChange,
                onSheet = true,
            )
            SwitchRow(
                title = stringResource(R.string.settings_next_step),
                checked = state.showNextStep,
                onCheckedChange = actions.onShowNextStepChange,
                onSheet = true,
            )
        }
    }
}

@Composable
private fun SheetChoice(
    title: String,
    hint: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(top = Space.s12)) {
        Column(
            Modifier
                .padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap)
                .semantics(mergeDescendants = true) {},
        ) {
            Text(title, style = AromaTheme.type.body)
            Text(hint, style = AromaTheme.type.bodySmall)
        }
        ChoicePills(options = options, selectedIndex = selectedIndex, onSelect = onSelect)
    }
}

/** Short labels, so the three pills fit one line. */
@StringRes
private fun MeasureSystem.choiceLabelRes(): Int =
    when (this) {
        MeasureSystem.AsWritten -> R.string.measures_as_written
        MeasureSystem.Metric -> R.string.settings_measures_metric
        MeasureSystem.US -> R.string.measures_short_us
    }
