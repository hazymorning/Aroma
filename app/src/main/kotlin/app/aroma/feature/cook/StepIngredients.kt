package app.aroma.feature.cook

import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.IngredientRow

/** [indexes] are recipe positions, used to check ingredients off. */
internal data class StepIngredients(val rows: List<IngredientRow>, val indexes: List<Int>, val all: Boolean)

/** Only All keeps section headings; Used lists the step's ingredients flat. */
internal fun stepIngredients(rows: List<IngredientRow>, used: List<Int>, shown: IngredientsInSteps): StepIngredients =
    when (shown) {
        IngredientsInSteps.All -> {
            StepIngredients(rows, rows.indices.toList(), all = true)
        }

        IngredientsInSteps.Used -> {
            used.filter { it in rows.indices }.let {
                StepIngredients(
                    it.map { index ->
                        rows[index].copy(section = null)
                    },
                    it,
                    all = false,
                )
            }
        }

        IngredientsInSteps.None -> {
            StepIngredients(emptyList(), emptyList(), all = false)
        }
    }
