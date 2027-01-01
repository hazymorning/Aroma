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
        assertReads("Add the beans (1 can).", "Add the beans.", "1 (14 oz) can beans", locale = Locale.US)
        assertReads("Salz (1 TL, gestr.) zugeben.", "Salz zugeben.", "1 TL, gestr. Salz")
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
        assertReads("Die Tomaten (1 große Dose) zugeben.", "Die Tomaten zugeben.", "1 große Dose Tomaten")
        assertReads("2 Zwiebeln hacken.", "Zwiebeln hacken.", "2 große Zwiebeln")
        assertReads("Add 1 tablespoon yeast.", "Add the yeast.", "1 tablespoon instant dry yeast", locale = Locale.US)
        assertReads("Add 2 cups cheddar.", "Add the cheddar.", "2 cups shredded sharp cheddar", locale = Locale.US)
    }

    @Test
    fun `an amount in brackets leaves out what the word before it says`() {
        assertReads("Den Knoblauch (2 Zehen) hacken.", "Den Knoblauch hacken.", "2 Knoblauchzehen")
        assertReads("Die Paprika (2 rote Schoten) würfeln.", "Die Paprika würfeln.", "2 rote Paprikaschoten")
        assertReads("Add the garlic (2 cloves).", "Add the garlic.", "2 garlic cloves", locale = Locale.US)
        assertReads("Rote Paprika (2 Schoten) würfeln.", "Rote Paprika würfeln.", "2 rote Paprikaschoten")
        assertReads("Add the tomato (1 large can).", "Add the tomato.", "1 large can of tomatoes", locale = Locale.US)
        assertReads("Das Schwein (4 Schweinefilets) anbraten.", "Das Schwein anbraten.", "4 Schweinefilets")
        assertReads("Fry the pepper (1 red bell pepper).", "Fry the pepper.", "1 red bell pepper", locale = Locale.US)
        assertReads("Basilikum (2 Stängel) hacken.", "Basilikum hacken.", "2 Stängel Basilikum")
        assertReads("Chop the celery (2 stalks).", "Chop the celery.", "2 stalks celery", locale = Locale.US)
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
        assertEquals("25${NO_BREAK_SPACE}Minuten", step.text.text.substring(time.start, time.end))
    }

    @Test
    fun `a food in two parts of the list is the one of the part the step works on`() {
        val dough = listOf("250 g Mehl", "125 g Butter", "80 g Zucker", "1 Ei", "1 Prise Salz").map(::line)
        val cream = listOf("150 g Zucker", "3 Eigelb", "120 ml Zitronensaft", "2 EL Speisestärke", "60 g Butter").map(::line)
        val topping = listOf("3 Eiweiß", "100 g Puderzucker").map(::line)
        val finish = listOf("1 EL Puderzucker").map(::line)
        val parts = listOf("Teig" to dough, "Creme" to cream, "Baiser" to topping, "Zum Bestreuen" to finish)
        val recipe =
            Recipe(
                id = "r",
                name = "r",
                ingredients = parts.flatMap { (name, lines) -> listOf(lines.first().copy(section = name)) + lines.drop(1) },
                steps =
                    listOf(
                        "Mehl, Butter, Zucker, Ei und Salz verkneten.",
                        "Zucker, Eigelb, Zitronensaft und Stärke aufkochen, die Butter unterrühren.",
                        "Eiweiß steif schlagen und den Puderzucker einrieseln lassen.",
                        "Mit Puderzucker bestäuben.",
                    ).mapIndexed { index, text -> Step(id = "s$index", text = text) },
            )
        val uses =
            recipe.shownSteps(MeasureSystem.AsWritten, Locale.GERMANY, amountsAt = null).map { step ->
                step.uses.map { recipe.ingredients[it].note }
            }
        assertEquals(parts.map { (_, lines) -> lines.map { it.note } }, uses)
    }

    @Test
    fun `a timer is named after the one food its sentence cooks`() {
        fun timer(step: String, vararg lines: String, locale: Locale = Locale.GERMANY) =
            shown(lines.map(::line), step, locale).let { it.foodFor(it.durations.single()) }
        assertEquals("Nudeln", timer("Wasser aufkochen. Die Nudeln ca. 10 Minuten kochen. Reis abgießen.", "500 g Nudeln", "200 g Reis"))
        assertEquals("Reis", timer("20 Minuten den Reis quellen lassen.", "200 g Reis"))
        assertEquals("Reis", timer("Den Reis waschen und 20 Minuten kochen.", "200 g Reis"))
        assertEquals(null, timer("Zwiebeln in Öl 5 Minuten dünsten.", "2 Zwiebeln", "2 EL Öl"))
        assertEquals(null, timer("Den Teig 30 Minuten kalt stellen.", "250 g Mehl"))
        assertEquals(null, timer("Den Kuchen 45 Minuten backen und mit Puderzucker bestäuben.", "1 EL Puderzucker"))
        assertEquals(null, timer("Eine halbe Stunde köcheln lassen.", "1 halbe Zitrone"))
        assertEquals(null, timer("Mit Rotwein ablöschen und 2 Stunden schmoren.", "200 ml Rotwein"))
        assertEquals(null, timer("Den Speck herausnehmen und die Soße 5 Minuten einkochen.", "100 g Speck"))
        assertEquals("sweet potatoes", timer("Roast the sweet potatoes for 30 minutes.", "2 sweet potatoes", locale = Locale.US))
    }
}
