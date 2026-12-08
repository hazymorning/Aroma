package app.aroma.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialCaptionTest {
    private val gnocchi =
        """
        Cremige Tomaten-Gnocchi 🍅 in nur 15 Minuten! Perfekt für den Feierabend 🙌

        Zutaten (2 Portionen):
        - 500 g Gnocchi
        - 250 g Kirschtomaten
        - 1 Knoblauchzehe
        - 100 ml Sahne
        - 30 g Parmesan
        - Basilikum, Salz, Pfeffer

        Zubereitung:
        1. Gnocchi in einer Pfanne mit etwas Öl goldbraun braten.
        2. Tomaten halbieren, Knoblauch hacken und 3 Minuten mitbraten.
        3. Sahne und Parmesan unterrühren, 2 Minuten köcheln lassen.
        4. Mit Salz, Pfeffer und Basilikum abschmecken.

        Speichert euch das Rezept! 💛
        #gnocchi #feierabendküche #pasta #rezept
        """.trimIndent()

    @Test
    fun `a structured German caption becomes a complete recipe`() {
        val recipe = SocialCaption.parse(gnocchi)
        assertEquals("Cremige Tomaten-Gnocchi in nur 15 Minuten", recipe.name)
        assertEquals("Perfekt für den Feierabend", recipe.description)
        assertEquals(
            listOf("500 g Gnocchi", "250 g Kirschtomaten", "1 Knoblauchzehe", "100 ml Sahne", "30 g Parmesan", "Basilikum, Salz, Pfeffer"),
            recipe.ingredients,
        )
        assertEquals(4, recipe.steps.size)
        assertEquals("Gnocchi in einer Pfanne mit etwas Öl goldbraun braten.", recipe.steps.first())
        assertEquals(2.0, recipe.servings)
        assertTrue(recipe.notes.isEmpty())
    }

    @Test
    fun `keycap numbers, emoji bullets and inline tips are understood`() {
        val recipe =
            SocialCaption.parse(
                """
                Garlic butter shrimp 🍤✨

                Ingredients
                🍤 400 g shrimp
                🧄 3 cloves garlic, minced
                🧈 2 tbsp butter

                Method
                1️⃣ Melt the butter over medium heat.
                2️⃣ Add garlic and cook for 1 minute.
                3️⃣ Add the shrimp and cook until pink,
                about 3 minutes.

                💡 Tip: Serve with crusty bread.
                Follow @shrimplover for more!
                """.trimIndent(),
            )
        assertEquals("Garlic butter shrimp", recipe.name)
        assertEquals(listOf("400 g shrimp", "3 cloves garlic, minced", "2 tbsp butter"), recipe.ingredients)
        assertEquals(
            listOf(
                "Melt the butter over medium heat.",
                "Add garlic and cook for 1 minute.",
                "Add the shrimp and cook until pink, about 3 minutes.",
            ),
            recipe.steps,
        )
        assertEquals(listOf("Serve with crusty bread."), recipe.notes)
        assertEquals("", recipe.description)
        // Without headers, emoji bullets still mark the ingredient list.
        val pesto = SocialCaption.parse("Schnelles Pesto 🌿\n▪️ 1 Bund Basilikum\n✔️ 100 ml Olivenöl 🌰\n1️⃣ Alles fein mixen ✅.")
        assertEquals(listOf("1 Bund Basilikum", "100 ml Olivenöl"), pesto.ingredients)
        assertEquals(listOf("Alles fein mixen."), pesto.steps)
    }

    @Test
    fun `prose without lists keeps its text in the description`() {
        val recipe =
            SocialCaption.parse(
                "Heute gibt es meine liebste Linsensuppe für kalte Tage. Rote Linsen mit Möhren und Kokosmilch, " +
                    "dazu frisches Brot. Ein Rezept, das jeder schafft! #suppe #herbst",
            )
        assertEquals("Heute gibt es meine liebste Linsensuppe für kalte Tage", recipe.name)
        assertEquals("Rote Linsen mit Möhren und Kokosmilch, dazu frisches Brot. Ein Rezept, das jeder schafft!", recipe.description)
        assertTrue(recipe.ingredients.isEmpty())
        assertTrue(recipe.steps.isEmpty())
    }
}
