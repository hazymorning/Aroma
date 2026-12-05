package app.aroma.data.importer

import app.aroma.core.model.NutritionKind
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.text.Charsets.ISO_8859_1
import kotlin.text.Charsets.UTF_8

/**
 * Recipes as popular German and English recipe sites describe them for search engines, from pages cut
 * down to their recipe data. Lecker, EatSmarter, Essen & Trinken, Kitchen Stories and BBC Good Food
 * are their own pages; Chefkoch, Springlane, Allrecipes and Serious Eats keep out machines like the
 * one these were gathered on, so their pages are built after the way each of them writes its data.
 */
class WebRecipesTest {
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
    fun `WP Recipe Maker's ingredient groups, which its data leaves out, title the ingredients they hold`() {
        val recipe = recipe("wprm").recipe

        assertEquals(8, recipe.ingredients.size)
        assertEquals("Für den Teig", recipe.ingredients[0].section)
        assertEquals("Zum Wälzen", recipe.ingredients[6].section)
        assertEquals(2, recipe.ingredients.count { it.section != null })
        assertEquals("280 g Mehl (Type 405)", recipe.lines.first())
    }

    @Test
    fun `a recipe whose data names no photo takes the one the page shows where it is shared`() {
        val html =
            """
            <html><head><meta property="og:image" content="/bilder/kipferl.jpg">
            <script type="application/ld+json">{"@type": "Recipe", "name": "Kipferl", "recipeIngredient": ["280 g Mehl"]}</script>
            </head></html>
            """.trimIndent()

        val found = WebRecipes.find(WebPage(html.toByteArray(), UTF_8, "https://www.example.com/kipferl/"))!!

        assertEquals("https://www.example.com/bilder/kipferl.jpg", found.photoUrl)
    }

    @Test
    fun `a recipe card whose groups hold other ingredients lends the recipe no titles`() {
        val html =
            page("wprm")
                .bytes
                .decodeToString()
                .replace("\"50 g Puderzucker\"]", "\"50 g Puderzucker\",\"1 Ei\"]")
        val recipe = WebRecipes.find(WebPage(html.toByteArray(), UTF_8, "https://www.example.com/"))!!.recipe

        assertEquals(9, recipe.ingredients.size)
        assertTrue(recipe.ingredients.all { it.section == null })
    }

    @Test
    fun `Allrecipes' list of one recipe of two types, its steps with markup, read as text`() {
        val found = recipe("allrecipes")
        val recipe = found.recipe

        assertEquals("Easy Banana Bread", recipe.name)
        assertEquals(7, recipe.ingredients.size)
        assertEquals("Preheat the oven to 350 degrees F (175 degrees C). Grease a 9x5-inch loaf pan.", recipe.steps.first().text)
        assertEquals("Combine flour, baking soda, and salt in a large bowl.", recipe.steps[1].text)
        assertEquals(10.0, recipe.servings, 0.0)
        assertEquals("1 loaf", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 75), recipe.totalTime)
        assertEquals(listOf("Breakfast", "Dessert"), recipe.categories.map { it.name })
        assertEquals(listOf("American"), recipe.tags.map { it.name })
        assertEquals("https://www.allrecipes.com/thmb/banana-bread-4x3.jpg", found.photoUrl)
        assertEquals(4, recipe.nutrition.size)
    }

    @Test
    fun `Serious Eats' recipe beside the page it is on, in sections of steps`() {
        val found = recipe("seriouseats")
        val recipe = found.recipe

        assertEquals("Weeknight Tomato Sauce", recipe.name)
        assertEquals(listOf("For the Sauce", null, "To Finish"), recipe.steps.map { it.title })
        assertEquals(4.0, recipe.servings, 0.0)
        assertEquals("4 servings", recipe.yieldText)
        assertEquals(listOf("tomato sauce", "pasta sauce", "weeknight", "Italian"), recipe.tags.map { it.name })
        assertEquals("https://www.seriouseats.com/thmb/tomato-sauce.jpg", found.photoUrl)
    }

    @Test
    fun `Lecker's steps come without their numbered names, and its keywords as tags`() {
        val recipe = recipe("lecker").recipe

        assertEquals("Kartoffel-Spinat-Lasagne Rezept", recipe.name)
        assertEquals(16, recipe.ingredients.size)
        assertTrue(recipe.steps.none { it.text.startsWith("Schritt") })
        assertEquals(8.0, recipe.servings, 0.0)
        assertEquals("8 Personen", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 120), recipe.totalTime)
        assertEquals(listOf("Hauptgericht"), recipe.categories.map { it.name })
        assertTrue("Vegetarisch" in recipe.tags.map { it.name })
    }

    @Test
    fun `EatSmarter's steps as plain texts and its categories as a list in one text`() {
        val recipe = recipe("eatsmarter").recipe

        assertEquals("Auberginen-Auflauf", recipe.name)
        assertEquals(8, recipe.ingredients.size)
        assertEquals("900 g Auberginen (3 Auberginen)", recipe.lines.first())
        assertEquals(7, recipe.steps.size)
        assertEquals(RecipeTime(minutes = 70), recipe.totalTime)
        assertEquals(listOf("Mittagessen", "Abendessen", "Hauptspeise"), recipe.categories.map { it.name })
        assertEquals(listOf("Italienische", "Mediterran"), recipe.tags.map { it.name })
    }

    @Test
    fun `Essen & Trinken's nutrition of only noughts is no nutrition`() {
        val found = recipe("essen-und-trinken")

        assertEquals("Tiramisu: Klassiker einfach selber machen", found.recipe.name)
        assertEquals(4, found.recipe.steps.size)
        assertTrue(found.recipe.nutrition.isEmpty())
        assertTrue(found.photoUrl!!.startsWith("https://image.essen-und-trinken.de/"))
    }

    @Test
    fun `Kitchen Stories' recipe among many things of a graph, with times over an hour`() {
        val recipe = recipe("kitchenstories").recipe

        assertEquals("Amerikanischer Streuselkuchen mit Zimt", recipe.name)
        assertEquals(14, recipe.ingredients.size)
        assertEquals(3, recipe.steps.size)
        assertEquals(12.0, recipe.servings, 0.0)
        assertEquals("12 Stück", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 110), recipe.totalTime)
        assertEquals(listOf("Nachspeise"), recipe.categories.map { it.name })
    }

    @Test
    fun `BBC Good Food's recipe with its nutrition in words`() {
        val found = recipe("bbcgoodfood")
        val recipe = found.recipe

        assertEquals("Easy chicken curry", recipe.name)
        assertEquals(11, recipe.ingredients.size)
        assertEquals(4, recipe.steps.size)
        assertEquals(RecipeTime(minutes = 5), recipe.prepTime)
        assertEquals(RecipeTime(minutes = 45), recipe.cookTime)
        assertEquals(listOf("Dinner", "Main course"), recipe.categories.map { it.name })
        assertEquals("354 calories", recipe.nutrition.single { it.kind == NutritionKind.Calories }.value)
        assertTrue(found.photoUrl!!.startsWith("https://images.production.immediate.co.uk/"))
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
    fun `a page that describes no recipe has none, and its words are read as a person sees them`() {
        val page = page("no-recipe")

        assertNull(WebRecipes.find(page))
        val text = WebRecipes.text(page)
        assertEquals(
            listOf(
                "Zehn Tipps für den Wochenmarkt",
                "Früh kommen lohnt sich: Dann ist die Auswahl am größten.",
                "Fragen Sie nach, woher das Gemüse kommt.",
                "Die meisten erzählen gern davon.",
                "Eigene Taschen mitnehmen",
                "Bargeld dabeihaben",
            ),
            text.lines(),
        )
        assertFalse("menus, footers and scripts are no part of it", "Impressum" in text || "tracking" in text || "Start" in text)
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

    @Test
    fun `of two blocks of data, the one with the recipe counts, and tags stay few and short`() {
        val keywords = "Ein Stichwort, das viel zu lang ist um als Tag zu taugen," + (1..20).joinToString(",") { "Stichwort $it" }
        val html =
            """<script type="application/ld+json">{"@type":"Organization","name":"Verlag"}</script>""" +
                """<script type="application/ld+json">{"@type":"Recipe","name":"Brot","recipeIngredient":["Mehl"],"keywords":"$keywords"}</script>"""

        val recipe = WebRecipes.find(WebPage(html.toByteArray(), UTF_8, "https://www.example.com/"))!!.recipe

        assertEquals("Brot", recipe.name)
        assertEquals(10, recipe.tags.size)
        assertTrue(recipe.tags.all { it.name.length <= 40 })
    }
}
