package app.aroma.data.importer

import app.aroma.core.model.NutritionKind
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.text.Charsets.ISO_8859_1
import kotlin.text.Charsets.UTF_8

/** Recipes read from the structured data of recipe sites. */
class WebRecipesTest {
    /** Trimmed real pages; Chefkoch and Springlane block bots, so theirs are rebuilt. */
    private fun page(name: String, address: String = "https://www.example.com/$name"): WebPage =
        WebPage(checkNotNull(javaClass.getResource("/pages/$name.html")).readBytes(), UTF_8, address)

    private fun recipe(name: String): FoundRecipe = checkNotNull(WebRecipes.find(page(name))) { "no recipe found in $name" }

    private val Recipe.lines get() = ingredients.map { it.note }

    @Test
    fun `Chefkoch's method in one text becomes a step for each paragraph, its entities read`() {
        val found = recipe("chefkoch")
        val recipe = found.recipe

        assertEquals("Gemüse-Nudelpfanne mit Feta", recipe.name)
        assertTrue(recipe.description.startsWith("Gemüse-Nudelpfanne mit Feta & Kräutern"))
        assertEquals(listOf("250 g Nudeln (Penne)", "1 Zucchini", "1 Paprikaschote(n), rot"), recipe.lines.take(3))
        assertEquals("Salz und Pfeffer", recipe.lines.last())
        assertEquals(3, recipe.steps.size)
        assertEquals("Die Nudeln dazugeben, den Feta darüberbröseln und alles mit Salz & Pfeffer abschmecken.", recipe.steps.last().text)
        assertEquals(4.0, recipe.servings, 0.0)
        assertEquals("4 Portion(en)", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 15), recipe.prepTime)
        assertEquals(RecipeTime(minutes = 20), recipe.cookTime)
        assertEquals(RecipeTime(minutes = 35), recipe.totalTime)
        assertEquals(listOf("Hauptspeise"), recipe.categories.map { it.name })
        assertEquals(listOf("Hauptspeise", "Nudeln", "Gemüse", "Pasta", "Käse", "einfach", "schnell"), recipe.tags.map { it.name })
        assertEquals("512 kcal", recipe.nutrition.single { it.kind == NutritionKind.Calories }.value)
        assertEquals("https://img.chefkoch-cdn.de/rezepte/1234567/bilder/1/crop-960x640/gemuese-nudelpfanne-mit-feta.jpg", found.photoUrl)
        assertEquals("https://www.example.com/chefkoch", recipe.sourceUrl)
    }

    @Test
    fun `Springlane's recipe in a graph of the page keeps its sections as the titles of their first steps`() {
        val recipe = recipe("springlane").recipe

        assertEquals("Pilzrisotto", recipe.name)
        assertEquals("Cremiges Risotto mit braunen Champignons – mit Parmesan und frischer Petersilie.", recipe.description)
        assertEquals(5, recipe.steps.size)
        assertEquals(listOf("Vorbereiten", null, "Kochen", null, null), recipe.steps.map { it.title })
        assertEquals("½ Bund Petersilie", recipe.lines.last())
        assertEquals(4.0, recipe.servings, 0.0)
        assertEquals("4 Personen", recipe.yieldText)
        assertEquals(listOf("Hauptgericht"), recipe.categories.map { it.name })
        assertEquals(listOf("Risotto", "Pilze", "vegetarisch", "Italienisch"), recipe.tags.map { it.name })
    }

    @Test
    fun `a recipe in Microdata is read from the page's markup, its photo's address made whole`() {
        val found = checkNotNull(WebRecipes.find(page("microdata", address = "https://blog.example.com/apfelkuchen")))
        val recipe = found.recipe

        assertEquals("Omas Apfelkuchen", recipe.name)
        assertEquals("Ein einfacher Rührkuchen mit Äpfeln.", recipe.description)
        assertEquals(listOf("250 g Mehl", "150 g Zucker", "3 Eier", "4 Äpfel"), recipe.lines)
        assertEquals(3, recipe.steps.size)
        assertEquals("Den Ofen auf 180 °C vorheizen.", recipe.steps.first().text)
        assertEquals(12.0, recipe.servings, 0.0)
        assertEquals("12 Stücke", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 20), recipe.prepTime)
        assertEquals(RecipeTime(minutes = 45), recipe.cookTime)
        assertEquals(listOf("Kuchen"), recipe.categories.map { it.name })
        assertEquals("https://blog.example.com/bilder/apfelkuchen.jpg", found.photoUrl)
    }

    @Test
    fun `a page in the charset its server names is read in it`() {
        val html = """<script type="application/ld+json">{"@type":"Recipe","name":"Käsespätzle","recipeIngredient":["Käse"]}</script>"""
        val page = WebPage(html.toByteArray(ISO_8859_1), ISO_8859_1, "https://www.example.com/")

        assertEquals("Käsespätzle", WebRecipes.find(page)?.recipe?.name)
    }

    @Test
    fun `broken data, a recipe without a name, and one with neither ingredients nor steps are no recipe`() {
        listOf(
            """<script type="application/ld+json">{"@type":"Recipe","name":"Halb"""",
            """<script type="application/ld+json">{"@type":"Recipe","recipeIngredient":["Mehl"]}</script>""",
            """<script type="application/ld+json">{"@type":"Recipe","name":"Leer"}</script>""",
        ).forEach { html -> assertNull(html, WebRecipes.find(WebPage(html.toByteArray(), UTF_8, "https://www.example.com/"))) }
    }
}
