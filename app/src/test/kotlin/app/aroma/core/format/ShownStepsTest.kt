package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ShownStepsTest {
    private fun line(text: String) = Ingredient(id = text, note = text)

    private fun shown(
        ingredients: List<Ingredient>,
        step: String,
        locale: Locale = Locale.GERMANY,
        measures: MeasureSystem = MeasureSystem.AsWritten,
        scale: Double = 1.0,
    ): ShownStep =
        Recipe(id = "r", name = "r", ingredients = ingredients, steps = listOf(Step(id = "s", text = step)))
            .shownSteps(measures, locale, amountsAt = scale)
            .single()

    private fun ShownStep.withAmounts(): String =
        amounts.foldRight(text.text) { amount, text ->
            text.replaceRange(amount.start, amount.end, amount.before + amount.line.measureText() + amount.then)
        }

    private fun assertReads(step: String, written: String, vararg lines: String, locale: Locale = Locale.GERMANY) =
        assertEquals(step, shown(lines.map(::line), written, locale).withAmounts())

    private fun assertUses(foods: List<String>, step: String, vararg lines: String, locale: Locale = Locale.GERMANY) =
        assertEquals(step, foods, shown(lines.map(::line), step, locale).uses.map(lines::get))

    @Test
    fun `a food behind a bracket or a comma is linked and gets its amount`() {
        assertReads("Stir in 2 cups flour.", "Stir in the flour.", "2 cups (250 g) flour", locale = Locale.US)
        assertReads("Add the beans (1 can beans).", "Add the beans.", "1 (14 oz) can beans", locale = Locale.US)
        assertReads("Salz (1 TL, gestr. Salz) zugeben.", "Salz zugeben.", "1 TL, gestr. Salz")
        val chicken = arrayOf("4 boneless, skinless chicken breasts", "6 bone-in, skin-on chicken thighs", "1 cup chicken broth")
        assertReads("Brown 4 chicken breasts.", "Brown the chicken breasts.", *chicken, locale = Locale.US)
        assertReads("Brown 6 chicken thighs.", "Brown the chicken thighs.", *chicken, locale = Locale.US)
    }

    @Test
    fun `a step with an amount of its own gets no second one`() {
        fun amounts(line: String, step: String, locale: Locale) = shown(listOf(line(line)), step, locale).amounts
        assertEquals(emptyList<StepAmount>(), amounts("100 ml Wasser", "Mit 3 EL kaltem Wasser verrühren.", Locale.GERMANY))
        assertEquals(emptyList<StepAmount>(), amounts("3 tbsp vegetable oil", "Heat 1 tbsp sunflower oil.", Locale.US))
    }

    @Test
    fun `the second food of a line is converted too`() {
        val steps = shown(listOf(line("2 Knoblauchzehen und 200 g Ingwer")), "Den Ingwer schälen.", measures = MeasureSystem.US)
        assertEquals("7 oz Ingwer schälen.", steps.withAmounts())
    }

    @Test
    fun `an adjective hides neither the amount nor its unit`() {
        assertReads("Die Tomaten (1 große Dose Tomaten) zugeben.", "Die Tomaten zugeben.", "1 große Dose Tomaten")
        assertReads("2 Zwiebeln hacken.", "Zwiebeln hacken.", "2 große Zwiebeln")
        assertReads("Add 1 tablespoon yeast.", "Add the yeast.", "1 tablespoon instant dry yeast", locale = Locale.US)
        assertReads("Add 2 cups cheddar.", "Add the cheddar.", "2 cups shredded sharp cheddar", locale = Locale.US)
    }

    @Test
    fun `oil and an egg count as food in German`() {
        assertReads("500 g Mehl, 1 Ei und 3 EL Öl verkneten.", "Mehl, Ei und Öl verkneten.", "500 g Mehl", "1 Ei", "3 EL Öl")
        assertUses(listOf("3 EL Öl"), "Das Öl in einer Pfanne erhitzen.", "500 g Mehl", "1 Ei", "3 EL Öl")
    }

    @Test
    fun `a count in another number follows its noun`() {
        assertReads("Die Zwiebeln (1) würfeln.", "Die Zwiebeln würfeln.", "1 Zwiebel")
        val eggs = Ingredient(id = "eggs", quantity = 2.0, food = IngredientFood("Ei", "Eier"))
        assertEquals("Eier (1) verquirlen.", shown(listOf(eggs), "Eier verquirlen.", scale = 0.5).withAmounts())
    }

    @Test
    fun `an amount follows the noun where the preposition holds the article`() =
        assertReads("2 Eier zum Mehl (500 g) geben.", "Die Eier zum Mehl geben.", "500 g Mehl", "2 Eier")

    @Test
    fun `slice is a verb before a food`() = assertReads("Slice 2 onions.", "Slice the onions.", "2 onions", locale = Locale.US)

    @Test
    fun `what a food is for and its note do not name it`() {
        assertUses(emptyList(), "Die Form fetten.", "1 EL Öl für die Form")
        val onion = Ingredient(id = "onion", quantity = 1.0, food = IngredientFood("Zwiebel", null), note = "in Ringe geschnitten")
        assertEquals(emptyList<Int>(), shown(listOf(onion), "Die Paprika in Ringe schneiden.").uses)
    }

    @Test
    fun `a time keeps its place when the oven's degrees in front of it are converted`() {
        val cake = Recipe(id = "r", name = "r", steps = listOf(Step(id = "s", text = "Bei 180 °C 25 Minuten backen.")))
        val step = cake.shownSteps(MeasureSystem.US, Locale.GERMANY, amountsAt = null).single()
        val time = step.durations.single()
        assertEquals("25${NARROW_NO_BREAK_SPACE}Minuten", step.text.text.substring(time.start, time.end))
    }
}
