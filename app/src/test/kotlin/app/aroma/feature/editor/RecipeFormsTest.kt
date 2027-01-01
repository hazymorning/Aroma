package app.aroma.feature.editor

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class RecipeFormsTest {
    private val stored =
        Recipe(
            id = "gnocchi",
            name = "Gnocchi",
            servings = 4.0,
            ingredients =
                listOf(
                    Ingredient("gnocchi", note = "500 g Gnocchi"),
                    Ingredient("butter", "Butter", 50.0, IngredientUnit("g"), IngredientFood("Butter"), note = "kalt"),
                ),
            steps =
                listOf(
                    Step("cook", title = "Kochen", text = "Gnocchi kochen.", ingredientIds = listOf("gnocchi")),
                    Step("fry", title = "Braten", text = "In Butter braten.", ingredientIds = listOf("butter")),
                ),
        )
    private val opened = stored.toForm(Locale.GERMANY)

    private val pie = stored.copy(ingredients = ingredients("Backpapier", "# Teig", "Mehl", "Butter", "# Belag", "Äpfel", "Zimt"))
    private val pieForm = pie.toForm(Locale.GERMANY)

    @Test
    fun `a corrected step keeps its title and its ingredients, also in another place`() {
        val form =
            opened.copy(
                ingredients = opened.ingredients.map { it.copy(text = it.text.replace("50 g Butter", "80 g Butter")) },
                steps = opened.steps.map { it.copy(text = it.text.replace("braten", "goldbraun braten")) }.reversed(),
            )

        val saved = stored.edited(opened, form, Locale.GERMANY)

        assertEquals(listOf(null to "500 g Gnocchi", "Butter" to "80 g Butter, kalt"), saved.ingredients.map { it.section to it.note })
        assertEquals(listOf("gnocchi", "butter"), saved.ingredients.map { it.id })
        assertEquals(listOf(stored.steps[1].copy(text = "In Butter goldbraun braten."), stored.steps[0]), saved.steps)
    }

    @Test
    fun `a category or tag still in its field is saved too`() {
        val form = opened.copy(newCategory = "Hauptgericht ", newTag = "schnell")

        val saved = stored.copy(tags = listOf(Organizer("1", "Schnell"))).edited(opened, form, Locale.GERMANY)

        assertEquals(listOf("Hauptgericht") to listOf("Schnell"), saved.categories.map { it.name } to saved.tags.map { it.name })
    }

    @Test
    fun `what the cook left alone stays as it came in meanwhile`() {
        val synced = stored.copy(servings = 6.0, ingredients = stored.ingredients + Ingredient("sage", note = "Salbei"))
        val form = opened.copy(name = "Gnocchi mit Salbei", ingredients = opened.ingredients + EditorRow(""))

        val saved = synced.edited(opened, form, Locale.GERMANY)

        assertEquals(synced.copy(name = "Gnocchi mit Salbei"), saved)
    }

    @Test
    fun `a recipe in parts opens with a heading over each and is saved as it was`() {
        assertEquals(listOf("Backpapier", "# Teig", "Mehl", "Butter", "# Belag", "Äpfel", "Zimt"), pieForm.ingredients.map(::written))

        assertEquals(pie, pie.edited(pieForm, pieForm, Locale.GERMANY))
        assertEquals(pie.ingredients, saved(pieForm.ingredients + EditorRow("Puderzucker")).dropLast(1))
    }

    @Test
    fun `a heading with nothing below it is dropped, and of two in a row the lower one counts`() {
        val rows = pieForm.ingredients.filterNot { it.text in listOf("Mehl", "Butter") } + EditorRow("Zum Servieren", heading = true)

        assertEquals(listOf(null to "Backpapier", "Belag" to "Äpfel", "Belag" to "Zimt"), parts(saved(rows)))
    }

    @Test
    fun `an ingredient belongs to the part it was moved to and stays the same one`() {
        val (flour, rest) = pieForm.ingredients.partition { it.text == "Mehl" }
        val top = rest.indexOfFirst { it.text == "Belag" } + 1

        val saved = saved(rest.take(top) + flour + rest.drop(top))

        assertEquals(
            listOf(null to "Backpapier", "Teig" to "Butter", "Belag" to "Mehl", "Belag" to "Äpfel", "Belag" to "Zimt"),
            parts(saved),
        )
        assertEquals(pie.ingredients.associate { it.note to it.id }, saved.associate { it.note to it.id })
    }

    @Test
    fun `a part can be renamed, and without its heading it joins the one above`() {
        val renamed = pieForm.ingredients.map { if (it.text == "Belag") it.copy(text = "Füllung") else it }
        assertEquals(listOf(null, "Teig", null, "Füllung", null), saved(renamed).map { it.section })

        val joined = pieForm.ingredients.filterNot { it.text == "Belag" }
        assertEquals(listOf(null, "Teig", null, null, null), saved(joined).map { it.section })
    }

    @Test
    fun `an ingredient that came with a # of its own is no heading and nothing gets lost`() {
        val sauce = stored.copy(ingredients = listOf("#10 can tomatoes", "1 onion").map { Ingredient(it, note = it) })
        val form = sauce.toForm(Locale.US)
        val rows = form.ingredients.map { it.copy(text = it.text.replace("1 onion", "2 onions")) }

        val saved = sauce.edited(form, form.copy(ingredients = rows), Locale.US)

        assertEquals(listOf(null to "#10 can tomatoes", null to "2 onions"), saved.ingredients.map { it.section to it.note })
    }

    @Test
    fun `a line that is typed or pasted with a # is a heading`() =
        listOf(
            "# Für die Soße" to "# Für die Soße",
            "#Teig" to "# Teig",
            "  ## Belag " to "# Belag",
            "500 g Mehl" to "500 g Mehl",
        ).forEach { (line, row) -> assertEquals(line, row, written(EditorRow.of(line))) }

    @Test
    fun `a # with nothing behind it is no heading and is not saved`() {
        val lone = EditorRow.of("#")

        assertEquals("#", written(lone))
        assertEquals(pie.ingredients, saved(pieForm.ingredients + lone))
    }

    @Test
    fun `a # typed before an ingredient makes it a heading, and once it is gone the same ingredient is back`() {
        val flour = pieForm.ingredients.first { it.text == "Mehl" }

        val heading = flour.corrected("# Mehl")

        assertTrue(heading.heading)
        assertEquals(flour, heading.corrected("Mehl"))
    }

    @Test
    fun `an ingredient with a # of its own stays one while it is corrected`() {
        val can = EditorRow("#10 can tomatoes")

        assertEquals(can.copy(text = "#10 cans tomatoes"), can.corrected("#10 cans tomatoes"))
    }

    @Test
    fun `a heading can be typed into an empty row letter by letter`() {
        val typed = listOf("#", "# ", "# T", "Te").fold(EditorRow("")) { row, line -> row.corrected(line) }

        assertEquals("# Te", written(typed))
    }

    private fun ingredients(vararg lines: String): List<Ingredient> = IngredientLines.read(lines.toList())

    private fun saved(rows: List<EditorRow>): List<Ingredient> =
        pie.edited(pieForm, pieForm.copy(ingredients = rows), Locale.GERMANY).ingredients

    private fun written(row: EditorRow): String = if (row.heading) "# ${row.text}" else row.text

    /** Each ingredient with the part it stands in. Only the first of a part carries its name. */
    private fun parts(ingredients: List<Ingredient>): List<Pair<String?, String>> =
        ingredients.runningFold(null as String? to "") { (part), next -> (next.section ?: part) to next.note }.drop(1)
}
