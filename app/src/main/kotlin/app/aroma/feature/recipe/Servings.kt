package app.aroma.feature.recipe

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.core.format.Quantities
import app.aroma.core.model.Recipe
import app.aroma.ui.components.Stepper
import app.aroma.ui.theme.currentLocale
import java.util.Locale
import kotlin.math.roundToInt

/** Goes by whole servings, up to 99 or as many as the recipe makes. A recipe that gives none is halved or multiplied. */
@Composable
internal fun ServingsStepper(recipe: Recipe, scale: Double, onScaleChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val unit = remember(recipe.servings, recipe.yieldText) { RecipeYield(recipe.servings, recipe.yieldText).stepperUnit }
    val fewer = nextScale(recipe.servings, scale, -1)
    Stepper(
        label =
            if (recipe.servings > 0) {
                LocalResources.current.servingsText(recipe.servings * scale, locale, unit)
            } else {
                stringResource(R.string.recipe_multiplier, Quantities.display(scale, preferFraction = true, locale = locale).orEmpty())
            },
        onDecrease = { onScaleChange(fewer) },
        onIncrease = { onScaleChange(nextScale(recipe.servings, scale, +1)) },
        canDecrease = fewer < scale - ROUNDING,
        modifier = modifier,
    )
}

private fun nextScale(servings: Double, scale: Double, direction: Int): Double {
    if (servings > 0) {
        val now = (servings * scale).roundToInt()
        return (now + direction).coerceIn(1, maxOf(MOST_SERVINGS, servings.roundToInt(), now)) / servings
    }
    val index = Multipliers.indexOfFirst { it >= scale - ROUNDING }.takeIf { it >= 0 } ?: Multipliers.lastIndex
    return Multipliers[(index + direction).coerceIn(Multipliers.indices)]
}

private const val MOST_SERVINGS = 99
private val Multipliers = listOf(0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
private const val ROUNDING = 1e-6

/** "4 Portionen", or in the yield's own [unit], as in "1 Blech". */
internal fun Resources.servingsText(servings: Double, locale: Locale, unit: String? = null): String {
    val count = Quantities.display(servings, preferFraction = false, locale = locale).orEmpty()
    return if (unit != null) "$count$NARROW_NO_BREAK_SPACE$unit" else getQuantityString(R.plurals.servings, servings.roundToInt(), count)
}
